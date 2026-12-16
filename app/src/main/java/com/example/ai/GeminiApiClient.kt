package com.example.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.Collections
import java.util.concurrent.TimeUnit

sealed class GeminiDiscoveryResult {
  data class Success(val models: List<DiscoveredGeminiModel>) : GeminiDiscoveryResult()
  data class Failure(val message: String, val httpCode: Int? = null) : GeminiDiscoveryResult()
}

sealed class GeminiGenerationResult {
  data class Success(
    val text: String,
    val promptTokens: Int,
    val outputTokens: Int,
    val latencyMs: Long,
    val modelUsed: String = "",
  ) : GeminiGenerationResult()

  data class Failure(
    val message: String,
    val httpCode: Int? = null,
    val isQuotaExceeded: Boolean = false,
    val isModelUnavailable: Boolean = false,
  ) : GeminiGenerationResult()
}

class GeminiApiClient(
  private val httpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(12, TimeUnit.SECONDS)
      .readTimeout(45, TimeUnit.SECONDS)
      .writeTimeout(20, TimeUnit.SECONDS)
      .callTimeout(75, TimeUnit.SECONDS)
      .build(),
  private val baseUrl: String = OFFICIAL_BASE_URL,
) {

  private val sessionUnavailableModels: MutableSet<String> =
    Collections.synchronizedSet(mutableSetOf())

  fun markModelUnavailableForSession(modelId: String) {
    val clean = modelId.removePrefix("models/").trim().lowercase()
    if (clean.isNotBlank()) {
      sessionUnavailableModels.add(clean)
    }
  }

  fun isModelUnavailableForSession(modelId: String): Boolean {
    val clean = modelId.removePrefix("models/").trim().lowercase()
    return clean in sessionUnavailableModels
  }

  fun getSessionUnavailableModels(): Set<String> = sessionUnavailableModels.toSet()

  fun clearSessionUnavailableModels() {
    sessionUnavailableModels.clear()
  }

  suspend fun discoverModels(apiKey: String): GeminiDiscoveryResult =
    withContext(Dispatchers.IO) {
      val cleanKey = apiKey.trim()
      if (cleanKey.isBlank()) {
        return@withContext GeminiDiscoveryResult.Failure("Enter a valid Gemini API key first.")
      }
      try {
        val allModels = mutableListOf<DiscoveredGeminiModel>()
        var pageToken: String? = null
        var safetyPages = 0
        val encodedKey = URLEncoder.encode(cleanKey, "UTF-8")
        do {
          val urlBuilder = StringBuilder("$baseUrl/models?key=$encodedKey&pageSize=100")
          if (!pageToken.isNullOrBlank()) {
            urlBuilder.append("&pageToken=").append(URLEncoder.encode(pageToken, "UTF-8"))
          }
          val request =
            Request.Builder()
              .url(urlBuilder.toString())
              .get()
              .build()
          httpClient.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
              val msg = formatReadableHttpError(response.code, bodyStr, isDiscovery = true)
              return@withContext GeminiDiscoveryResult.Failure(msg, response.code)
            }
            val root = JSONObject(bodyStr)
            val arr = root.optJSONArray("models") ?: JSONArray()
            for (i in 0 until arr.length()) {
              val obj = arr.optJSONObject(i) ?: continue
              allModels.add(parseModel(obj))
            }
            pageToken = root.optString("nextPageToken", "").takeIf { it.isNotBlank() }
          }
          safetyPages++
        } while (pageToken != null && safetyPages < 20)

        val filtered = filterAndRankTextChatModels(allModels)
        if (filtered.isEmpty()) {
          return@withContext GeminiDiscoveryResult.Failure(
            message =
              "No text or chat Gemini models supporting generateContent were found for this API key.",
            httpCode = 200,
          )
        }
        GeminiDiscoveryResult.Success(filtered)
      } catch (e: Exception) {
        GeminiDiscoveryResult.Failure(formatReadableNetworkError(e))
      }
    }

  suspend fun testModelQuota(apiKey: String, modelId: String): GeminiGenerationResult =
    generateContent(
      apiKey = apiKey,
      modelId = modelId,
      systemInstruction = "Reply with OK only.",
      userPrompt = "Ping",
      maxOutputTokens = 8,
    )

  suspend fun generateContentWithFallback(
    apiKey: String,
    rankedModelIds: List<String>,
    systemInstruction: String,
    userPrompt: String,
    maxOutputTokens: Int = 8192,
    temperature: Double = 0.25,
    onAttemptingModel: (String) -> Unit = {},
  ): GeminiGenerationResult {
    val activeCandidates =
      rankedModelIds
        .map { it.removePrefix("models/").trim() }
        .filter { it.isNotBlank() && !isModelUnavailableForSession(it) }
        .distinct()

    if (activeCandidates.isEmpty()) {
      return GeminiGenerationResult.Failure(
        message =
          "No available text or chat models left in this session. Tap Refresh models or check your API key.",
        isModelUnavailable = true,
      )
    }

    var lastFailure: GeminiGenerationResult.Failure? = null
    for (candidate in activeCandidates) {
      onAttemptingModel(candidate)
      when (
        val res =
          generateContent(
            apiKey = apiKey,
            modelId = candidate,
            systemInstruction = systemInstruction,
            userPrompt = userPrompt,
            maxOutputTokens = maxOutputTokens,
            temperature = temperature,
          )
      ) {
        is GeminiGenerationResult.Success -> return res
        is GeminiGenerationResult.Failure -> {
          lastFailure = res
          if (!shouldFallbackOnFailure(res.httpCode, res.message, res.isQuotaExceeded)) {
            return res
          }
        }
      }
    }
    return lastFailure
      ?: GeminiGenerationResult.Failure("All discovered Gemini models failed to respond.")
  }

  suspend fun generateContent(
    apiKey: String,
    modelId: String,
    systemInstruction: String,
    userPrompt: String,
    maxOutputTokens: Int = 8192,
    temperature: Double = 0.25,
  ): GeminiGenerationResult =
    withContext(Dispatchers.IO) {
      val cleanKey = apiKey.trim()
      if (cleanKey.isBlank()) {
        return@withContext GeminiGenerationResult.Failure("Gemini API key is not configured.")
      }
      val normalizedModel = modelId.removePrefix("models/").trim()
      if (normalizedModel.isBlank()) {
        return@withContext GeminiGenerationResult.Failure("No Gemini model selected.")
      }

      val payload =
        JSONObject().apply {
          if (systemInstruction.isNotBlank()) {
            put(
              "systemInstruction",
              JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
              },
            )
          }
          put(
            "contents",
            JSONArray().put(
              JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))
              },
            ),
          )
          put(
            "generationConfig",
            JSONObject().apply {
              put("temperature", temperature)
              put("maxOutputTokens", maxOutputTokens)
            },
          )
        }

      val started = System.currentTimeMillis()
      val encodedKey = URLEncoder.encode(cleanKey, "UTF-8")
      try {
        val request =
          Request.Builder()
            .url("$baseUrl/models/$normalizedModel:generateContent?key=$encodedKey")
            .addHeader("x-goog-api-key", cleanKey)
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        httpClient.newCall(request).execute().use { response ->
          val latency = System.currentTimeMillis() - started
          val bodyStr = response.body?.string().orEmpty()
          if (!response.isSuccessful) {
            val readableMsg = formatReadableHttpError(response.code, bodyStr, isDiscovery = false)
            val unavailable = shouldFallbackOnFailure(response.code, bodyStr + " " + readableMsg, response.code == 429)
            if (unavailable) {
              markModelUnavailableForSession(normalizedModel)
            }
            val quotaHit = response.code == 429 || bodyStr.contains("quota", ignoreCase = true)
            return@withContext GeminiGenerationResult.Failure(
              message = readableMsg,
              httpCode = response.code,
              isQuotaExceeded = quotaHit,
              isModelUnavailable = unavailable,
            )
          }

          val root = JSONObject(bodyStr)
          val candidates = root.optJSONArray("candidates")
          val textBuilder = StringBuilder()
          if (candidates != null && candidates.length() > 0) {
            val content = candidates.optJSONObject(0)?.optJSONObject("content")
            val parts = content?.optJSONArray("parts")
            if (parts != null) {
              for (i in 0 until parts.length()) {
                val partText = parts.optJSONObject(i)?.optString("text", "").orEmpty()
                textBuilder.append(partText)
              }
            }
          }
          val usage = root.optJSONObject("usageMetadata")
          val promptTokens = usage?.optInt("promptTokenCount", 0) ?: 0
          val outputTokens = usage?.optInt("candidatesTokenCount", 0) ?: 0

          GeminiGenerationResult.Success(
            text = textBuilder.toString(),
            promptTokens = promptTokens,
            outputTokens = outputTokens,
            latencyMs = latency,
            modelUsed = normalizedModel,
          )
        }
      } catch (e: Exception) {
        GeminiGenerationResult.Failure(formatReadableNetworkError(e))
      }
    }

  private fun parseModel(obj: JSONObject): DiscoveredGeminiModel {
    val fullName = obj.optString("name", "")
    val id = fullName.removePrefix("models/").trim()
    val displayName = obj.optString("displayName", id).ifBlank { id }
    val description = obj.optString("description", "")
    val version = obj.optString("version", "")
    val methodsArr = obj.optJSONArray("supportedGenerationMethods") ?: JSONArray()
    val methods =
      buildList {
        for (i in 0 until methodsArr.length()) {
          val m = methodsArr.optString(i)
          if (m.isNotBlank()) add(m)
        }
      }
    val supportsGenerate = methods.any { it == "generateContent" }
    val isGemini = id.startsWith("gemini", ignoreCase = true)
    val preview = isPreviewModel(id, displayName, description)
    val parsedVersion = parseModelVersion(id, version)
    val tier = classifyModelTier(id, supportsGenerate, description)

    return DiscoveredGeminiModel(
      id = id,
      fullName = fullName,
      displayName = displayName,
      description = description,
      version = version,
      supportedGenerationMethods = methods,
      inputTokenLimit = obj.optInt("inputTokenLimit", 0),
      outputTokenLimit = obj.optInt("outputTokenLimit", 0),
      supportsContentGeneration = supportsGenerate,
      isGeminiFamily = isGemini,
      tierStatus = tier,
      isPreview = preview,
      parsedVersion = parsedVersion,
      isUnavailableThisSession = isModelUnavailableForSession(id),
    )
  }

  companion object {
    const val OFFICIAL_BASE_URL = "https://generativelanguage.googleapis.com/v1beta"

    fun filterAndRankTextChatModels(models: List<DiscoveredGeminiModel>): List<DiscoveredGeminiModel> {
      return models
        .filter { isTextOrChatCapable(it) }
        .sortedWith(
          compareBy<DiscoveredGeminiModel> { it.isPreview } // stable (false) before preview (true)
            .thenByDescending { it.parsedVersion } // newest major.minor.patch first
            .thenByDescending { it.isGeminiFamily }
            .thenByDescending {
              val lower = it.id.lowercase()
              when {
                lower.contains("flash") && !lower.contains("lite") && !lower.contains("thinking") -> 3
                lower.contains("flash") -> 2
                !lower.contains("pro") -> 1
                else -> 0
              }
            }
            .thenByDescending { it.outputTokenLimit }
            .thenByDescending { it.inputTokenLimit }
            .thenBy { it.id },
        )
    }

    /**
     * Keeps only models listing "generateContent" that are text/chat capable,
     * excluding embedding, TTS, image-only, audio-only, and specialized non-chat models
     * purely from API metadata (no hardcoded model names).
     */
    fun isTextOrChatCapable(model: DiscoveredGeminiModel): Boolean {
      if ("generateContent" !in model.supportedGenerationMethods) return false
      if (model.id.isBlank()) return false

      val idLower = model.id.lowercase()
      val nameLower = model.displayName.lowercase()
      val descLower = model.description.lowercase()

      // Exclude embedding, TTS, image-only, audio-only, video, music, robotics, computer-use, aqa
      val excludedIdTokens =
        listOf(
          "embedding",
          "embed-",
          "-embed",
          "aqa",
          "imagen",
          "veo",
          "lyria",
          "-tts",
          "tts-",
          "native-audio",
          "audio-only",
          "audio-generation",
          "-image",
          "image-generation",
          "robotics",
          "computer-use",
          "deep-research",
        )
      if (excludedIdTokens.any { idLower.contains(it) }) return false

      // Also guard against displayName / description stating audio-only / image-only / TTS / embedding
      val excludedDescPhrases =
        listOf(
          "text-to-speech",
          "audio-only",
          "image generation only",
          "generates images only",
          "text embedding",
          "embedding model",
        )
      if (excludedDescPhrases.any { descLower.contains(it) || nameLower.contains(it) }) return false

      if (model.outputTokenLimit == 0 && idLower.contains("image")) return false

      return true
    }

    fun isPreviewModel(id: String, displayName: String = "", description: String = ""): Boolean {
      val combined = "${id.lowercase()} ${displayName.lowercase()}"
      return Regex("""(^|[-_\s.])(preview|exp|experimental|alpha|beta|rc\d*)($|[-_\s.\d])""")
        .containsMatchIn(combined)
    }

    fun parseModelVersion(id: String, versionField: String = ""): ParsedModelVersion {
      // Strip trailing date / revision patterns such as -001, -20250205, -09-2025, -24b, -128k
      val sanitized =
        id.lowercase()
          .replace(Regex("""-(?:19|20)\d{2}(?:[-_]?\d{2}(?:[-_]?\d{2})?)?"""), "")
          .replace(Regex("""-\d{2}-(?:20\d{2})"""), "")
          .replace(Regex("""-\d{3}(?=$|-)"""), "")
          .replace(Regex("""\b\d+[bmkt]\b"""), "")

      val match = Regex("""(\d+)(?:\.(\d+))?(?:\.(\d+))?""").find(sanitized)
      if (match != null) {
        val maj = match.groupValues[1].toIntOrNull() ?: 0
        val min = match.groupValues[2].toIntOrNull() ?: 0
        val pat = match.groupValues[3].toIntOrNull() ?: 0
        if (maj in 1..99) {
          return ParsedModelVersion(maj, min, pat)
        }
      }

      val fallbackMatch = Regex("""(\d+)(?:\.(\d+))?(?:\.(\d+))?""").find(versionField)
      if (fallbackMatch != null) {
        val maj = fallbackMatch.groupValues[1].toIntOrNull() ?: 0
        val min = fallbackMatch.groupValues[2].toIntOrNull() ?: 0
        val pat = fallbackMatch.groupValues[3].toIntOrNull() ?: 0
        return ParsedModelVersion(maj, min, pat)
      }

      return ParsedModelVersion()
    }

    fun shouldFallbackOnFailure(
      httpCode: Int?,
      rawMessageOrBody: String,
      isQuotaExceeded: Boolean = false,
    ): Boolean {
      if (httpCode in setOf(403, 404, 429, 500, 502, 503)) return true
      if (isQuotaExceeded) return true
      val lower = rawMessageOrBody.lowercase()
      return lower.contains("no longer available") ||
        lower.contains("not found") ||
        lower.contains("deprecated") ||
        lower.contains("retired") ||
        lower.contains("quota") ||
        lower.contains("rate limit") ||
        lower.contains("resource_exhausted") ||
        lower.contains("permission denied") ||
        lower.contains("not permitted")
    }

    fun formatReadableHttpError(
      code: Int,
      rawBody: String,
      isDiscovery: Boolean,
    ): String {
      val apiMessage =
        try {
          JSONObject(rawBody)
            .optJSONObject("error")
            ?.optString("message", "")
            .orEmpty()
            .trim()
        } catch (_: Exception) {
          ""
        }.takeIf { !it.startsWith("{") && !it.startsWith("[") }.orEmpty()

      return when (code) {
        400 ->
          if (apiMessage.contains("key", ignoreCase = true) || isDiscovery) {
            "Invalid Gemini API key (HTTP 400). Check your key and try again."
          } else {
            "Request rejected by Gemini API (HTTP 400). ${apiMessage.ifBlank { "Verify your prompt or key." }}"
          }
        401, 403 ->
          "Access denied (HTTP $code). Your Gemini API key is invalid or does not have permission for this model."
        404 ->
          if (apiMessage.contains("no longer available", ignoreCase = true)) {
            "Model unavailable: no longer available for this API key (HTTP 404)."
          } else if (isDiscovery) {
            "Gemini model list endpoint was not found (HTTP 404)."
          } else {
            "Selected Gemini model was not found or is unavailable (HTTP 404)."
          }
        429 ->
          "Rate limit or quota reached (HTTP 429). Automatically trying next available model if one exists."
        in 500..599 ->
          "Gemini service temporarily unavailable (HTTP $code). Please try again shortly."
        else ->
          apiMessage.ifBlank { "Gemini API request failed (HTTP $code)." }
      }
    }

    fun formatReadableNetworkError(error: Throwable): String {
      return when (error) {
        is UnknownHostException ->
          "Network error: Unable to reach Gemini servers. Check your internet connection."
        is SocketTimeoutException ->
          "Network timeout: Gemini API took too long to respond. Please try again."
        is ConnectException ->
          "Connection failed: Could not connect to Gemini API."
        is IOException ->
          "Network error: ${error.message?.takeUnless { it.contains("{") } ?: "Unable to communicate with Gemini API."}"
        else ->
          error.message?.takeUnless { it.contains("{") } ?: "Unexpected error communicating with Gemini API."
      }
    }

    fun classifyModelTier(id: String, supportsGenerate: Boolean, description: String): ModelTierStatus {
      if (!supportsGenerate) return ModelTierStatus.PAID_OR_RESTRICTED
      val lower = id.lowercase()
      val descLower = description.lowercase()
      return when {
        lower.contains("imagen") ||
          lower.contains("veo") ||
          lower.contains("lyria") ||
          lower.contains("ultra") ||
          lower.contains("pro-image") ||
          lower.contains("deep-research") ||
          lower.contains("computer-use") ||
          descLower.contains("paid tier") ||
          descLower.contains("billing") -> ModelTierStatus.PAID_OR_RESTRICTED
        lower.contains("flash") && lower.contains("gemini") && !lower.contains("image") ->
          ModelTierStatus.FREE_TIER_ELIGIBLE
        lower.contains("gemini") ->
          ModelTierStatus.UNVERIFIED
        else -> ModelTierStatus.UNVERIFIED
      }
    }
  }
}
