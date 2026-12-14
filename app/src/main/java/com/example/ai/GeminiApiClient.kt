package com.example.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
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
  ) : GeminiGenerationResult()

  data class Failure(
    val message: String,
    val httpCode: Int? = null,
    val isQuotaExceeded: Boolean = false,
  ) : GeminiGenerationResult()
}

class GeminiApiClient(
  private val httpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(25, TimeUnit.SECONDS)
      .readTimeout(90, TimeUnit.SECONDS)
      .writeTimeout(30, TimeUnit.SECONDS)
      .build(),
  private val baseUrl: String = OFFICIAL_BASE_URL,
) {

  suspend fun discoverModels(apiKey: String): GeminiDiscoveryResult =
    withContext(Dispatchers.IO) {
      val cleanKey = apiKey.trim()
      if (cleanKey.isBlank()) {
        return@withContext GeminiDiscoveryResult.Failure("Gemini API key is empty.")
      }
      try {
        val allModels = mutableListOf<DiscoveredGeminiModel>()
        var pageToken: String? = null
        var safetyPages = 0
        do {
          val urlBuilder = StringBuilder("$baseUrl/models?pageSize=100")
          if (!pageToken.isNullOrBlank()) {
            urlBuilder.append("&pageToken=").append(pageToken)
          }
          val request =
            Request.Builder()
              .url(urlBuilder.toString())
              .addHeader("x-goog-api-key", cleanKey)
              .get()
              .build()
          httpClient.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
              val msg = parseGoogleErrorMessage(bodyStr, response.code)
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
        } while (pageToken != null && safetyPages < 5)

        val sorted =
          allModels.sortedWith(
            compareByDescending<DiscoveredGeminiModel> { it.supportsContentGeneration }
              .thenByDescending { it.isGeminiFamily }
              .thenBy { it.tierStatus != ModelTierStatus.FREE_TIER_ELIGIBLE }
              .thenBy { it.displayName },
          )
        GeminiDiscoveryResult.Success(sorted)
      } catch (e: Exception) {
        GeminiDiscoveryResult.Failure(e.message ?: "Network error while discovering Gemini models.")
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
      try {
        val request =
          Request.Builder()
            .url("$baseUrl/models/$normalizedModel:generateContent")
            .addHeader("x-goog-api-key", cleanKey)
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        httpClient.newCall(request).execute().use { response ->
          val latency = System.currentTimeMillis() - started
          val bodyStr = response.body?.string().orEmpty()
          if (!response.isSuccessful) {
            val msg = parseGoogleErrorMessage(bodyStr, response.code)
            val quotaHit = response.code == 429 || msg.contains("quota", ignoreCase = true)
            return@withContext GeminiGenerationResult.Failure(
              message = msg,
              httpCode = response.code,
              isQuotaExceeded = quotaHit,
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
          )
        }
      } catch (e: Exception) {
        GeminiGenerationResult.Failure(e.message ?: "Failed calling Gemini API.")
      }
    }

  private fun parseModel(obj: JSONObject): DiscoveredGeminiModel {
    val fullName = obj.optString("name", "")
    val id = fullName.removePrefix("models/")
    val displayName = obj.optString("displayName", id).ifBlank { id }
    val description = obj.optString("description", "")
    val version = obj.optString("version", "")
    val methodsArr = obj.optJSONArray("supportedGenerationMethods") ?: JSONArray()
    val methods = buildList {
      for (i in 0 until methodsArr.length()) {
        val m = methodsArr.optString(i)
        if (m.isNotBlank()) add(m)
      }
    }
    val supportsGenerate = methods.any { it == "generateContent" || it == "streamGenerateContent" }
    val isGemini = id.startsWith("gemini", ignoreCase = true)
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
    )
  }

  private fun parseGoogleErrorMessage(body: String, code: Int): String {
    return try {
      val root = JSONObject(body)
      val err = root.optJSONObject("error")
      val msg = err?.optString("message", "").orEmpty()
      if (msg.isNotBlank()) "HTTP $code: $msg" else "HTTP $code from Gemini API"
    } catch (_: Exception) {
      "HTTP $code from Gemini API"
    }
  }

  companion object {
    const val OFFICIAL_BASE_URL = "https://generativelanguage.googleapis.com/v1beta"

    /**
     * Conservative free-tier classification: never assumes all models are free.
     * Experimental/ultra/pro-image/robotics/veo/imagen/paid-only models are flagged as
     * Paid / Tiered or Unverified unless known to have Gemini API free tier, and live
     * quota probing updates status dynamically on 429 responses.
     */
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
        lower.contains("gemini") && lower.contains("pro") ->
          ModelTierStatus.UNVERIFIED
        else -> ModelTierStatus.UNVERIFIED
      }
    }
  }
}
