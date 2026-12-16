package com.example.ai

import com.example.network.NetworkHealthHelper
import com.example.security.AiProviderKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.URLEncoder
import kotlin.coroutines.resume

data class DiscoveredAiModel(
  val id: String,
  val displayName: String,
  val provider: AiProviderKind,
  val supportsCodeGeneration: Boolean,
  val tierStatus: ModelTierStatus,
  val isFreeAccessible: Boolean,
  val contextLength: Int = 0,
  val pricingNote: String = "",
  val isPreview: Boolean = false,
  val parsedVersion: ParsedModelVersion = ParsedModelVersion(),
)

data class AiAutoDiscoveryResult(
  val provider: AiProviderKind,
  val validKey: Boolean,
  val models: List<DiscoveredAiModel>,
  val selectedModel: DiscoveredAiModel?,
  val fallbackModels: List<DiscoveredAiModel>,
  val statusMessage: String,
  val noFreeModelAvailable: Boolean = false,
  val rawGeminiModels: List<DiscoveredGeminiModel> = emptyList(),
)

class AiProviderClient(
  private val httpClient: OkHttpClient =
    NetworkHealthHelper.buildResilientOkHttpClient(
      connectTimeoutSeconds = 25L,
      readTimeoutSeconds = 100L,
      writeTimeoutSeconds = 45L,
      callTimeoutSeconds = 150L,
    ),
  private val geminiBaseUrl: String = GeminiApiClient.OFFICIAL_BASE_URL,
  private val openRouterBaseUrl: String = "https://openrouter.ai/api/v1",
) {

  suspend fun discoverAndAutoSelect(
    apiKey: String,
    providerOverride: AiProviderKind? = null,
    customOpenAiBaseUrl: String = "https://api.openai.com/v1",
  ): Result<AiAutoDiscoveryResult> =
    withContext(Dispatchers.IO) {
      val cleanKey = apiKey.trim()
      if (cleanKey.isBlank()) {
        return@withContext Result.failure(IllegalArgumentException("API key cannot be empty."))
      }
      val provider = providerOverride ?: AiProviderKind.detectFromKey(cleanKey)
      when (provider) {
        AiProviderKind.GOOGLE_GEMINI -> discoverGemini(cleanKey)
        AiProviderKind.OPENROUTER -> discoverOpenRouter(cleanKey)
        AiProviderKind.OPENAI_COMPATIBLE -> discoverOpenAiCompatible(cleanKey, customOpenAiBaseUrl)
      }
    }

  private suspend fun discoverGemini(apiKey: String): Result<AiAutoDiscoveryResult> {
    val geminiClient = GeminiApiClient(httpClient = httpClient, baseUrl = geminiBaseUrl)
    return when (val res = geminiClient.discoverModels(apiKey)) {
      is GeminiDiscoveryResult.Failure -> Result.failure(IllegalStateException(res.message))
      is GeminiDiscoveryResult.Success -> {
        val rankedGemini = GeminiApiClient.filterAndRankTextChatModels(res.models)
        val mapped =
          rankedGemini.map { m ->
            val stability = if (m.isPreview) "Preview" else "Stable"
            DiscoveredAiModel(
              id = m.id,
              displayName = m.displayName,
              provider = AiProviderKind.GOOGLE_GEMINI,
              supportsCodeGeneration = m.supportsContentGeneration,
              tierStatus = m.tierStatus,
              isFreeAccessible = m.tierStatus != ModelTierStatus.PAID_OR_RESTRICTED,
              contextLength = m.inputTokenLimit,
              pricingNote = "$stability • ${m.tierStatus.label}",
              isPreview = m.isPreview,
              parsedVersion = m.parsedVersion,
            )
          }
        val selected = mapped.firstOrNull()
        val msg =
          if (selected != null) {
            "Discovered ${mapped.size} compatible model(s). Using ${selected.id}."
          } else {
            "No text or chat Gemini models supporting generateContent were found for this API key."
          }
        Result.success(
          AiAutoDiscoveryResult(
            provider = AiProviderKind.GOOGLE_GEMINI,
            validKey = true,
            models = mapped,
            selectedModel = selected,
            fallbackModels = mapped.drop(1),
            statusMessage = msg,
            noFreeModelAvailable = selected == null,
            rawGeminiModels = rankedGemini,
          ),
        )
      }
    }
  }

  private fun discoverOpenRouter(apiKey: String): Result<AiAutoDiscoveryResult> {
    return try {
      val req =
        Request.Builder()
          .url("$openRouterBaseUrl/models")
          .addHeader("Authorization", "Bearer $apiKey")
          .get()
          .build()
      NetworkHealthHelper.executeWithTransientRetry(httpClient, req).use { resp ->
        val body = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          val readable =
            when (resp.code) {
              400, 401, 403 -> "Invalid or unauthorized OpenRouter API key (HTTP ${resp.code})."
              429 -> "OpenRouter rate limit reached (HTTP 429). Try again shortly."
              else -> "OpenRouter HTTP ${resp.code}: ${extractOpenAiErr(body)}"
            }
          return Result.failure(IllegalStateException(readable))
        }
        val arr = JSONObject(body).optJSONArray("data") ?: JSONArray()
        val list = mutableListOf<DiscoveredAiModel>()
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          val id = obj.optString("id", "").trim()
          if (id.isBlank()) continue
          val name = obj.optString("name", id)
          val ctx = obj.optInt("context_length", 0)
          val pricing = obj.optJSONObject("pricing")
          val promptZero = pricing?.optString("prompt", "")?.toDoubleOrNull()?.let { it == 0.0 } ?: false
          val compZero = pricing?.optString("completion", "")?.toDoubleOrNull()?.let { it == 0.0 } ?: false
          val isFree = id.endsWith(":free") || (promptZero && compZero)
          val isCoding = !id.contains("embed", true) && !id.contains("whisper", true) && !id.contains("tts", true)
          list.add(
            DiscoveredAiModel(
              id = id,
              displayName = name,
              provider = AiProviderKind.OPENROUTER,
              supportsCodeGeneration = isCoding,
              tierStatus = if (isFree) ModelTierStatus.FREE_TIER_ELIGIBLE else ModelTierStatus.PAID_OR_RESTRICTED,
              isFreeAccessible = isFree,
              contextLength = ctx,
              pricingNote = if (isFree) "OpenRouter $0.00 / free route" else "Paid OpenRouter model",
              isPreview = GeminiApiClient.isPreviewModel(id, name),
              parsedVersion = GeminiApiClient.parseModelVersion(id),
            ),
          )
        }
        val rankedFree = rankCodingModels(list.filter { it.isFreeAccessible && it.supportsCodeGeneration })
        val selected = rankedFree.firstOrNull()
        val msg =
          if (selected != null) {
            "Connected to OpenRouter (${list.size} models). Using ${selected.id}."
          } else {
            "Connected to OpenRouter, but no free-tier (:free / zero-cost) coding models are currently listed."
          }
        Result.success(
          AiAutoDiscoveryResult(
            provider = AiProviderKind.OPENROUTER,
            validKey = true,
            models = list,
            selectedModel = selected,
            fallbackModels = rankedFree.drop(1),
            statusMessage = msg,
            noFreeModelAvailable = selected == null,
          ),
        )
      }
    } catch (e: Exception) {
      Result.failure(IllegalStateException(GeminiApiClient.formatReadableNetworkError(e)))
    }
  }

  private fun discoverOpenAiCompatible(
    apiKey: String,
    baseUrl: String,
  ): Result<AiAutoDiscoveryResult> {
    val cleanBase = baseUrl.trim().trimEnd('/').ifBlank { "https://api.openai.com/v1" }
    return try {
      val req =
        Request.Builder()
          .url("$cleanBase/models")
          .addHeader("Authorization", "Bearer $apiKey")
          .get()
          .build()
      NetworkHealthHelper.executeWithTransientRetry(httpClient, req).use { resp ->
        val body = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          val readable =
            when (resp.code) {
              400, 401, 403 -> "Invalid or unauthorized API key for endpoint (HTTP ${resp.code})."
              else -> "Provider HTTP ${resp.code}: ${extractOpenAiErr(body)}"
            }
          return Result.failure(IllegalStateException(readable))
        }
        val arr = JSONObject(body).optJSONArray("data") ?: JSONArray()
        val models =
          buildList {
            for (i in 0 until arr.length()) {
              val obj = arr.optJSONObject(i) ?: continue
              val id = obj.optString("id", "")
              if (id.isBlank()) continue
              val isCoding = !id.contains("embedding", true) && !id.contains("tts", true) && !id.contains("dall-e", true)
              add(
                DiscoveredAiModel(
                  id = id,
                  displayName = id,
                  provider = AiProviderKind.OPENAI_COMPATIBLE,
                  supportsCodeGeneration = isCoding,
                  tierStatus = ModelTierStatus.UNVERIFIED,
                  isFreeAccessible = false,
                  pricingNote = "Provider billing controlled by endpoint",
                  isPreview = GeminiApiClient.isPreviewModel(id),
                  parsedVersion = GeminiApiClient.parseModelVersion(id),
                ),
              )
            }
          }
        val msg =
          if (models.isNotEmpty()) {
            "Verified endpoint (${models.size} models). This provider does not advertise guaranteed free-tier coding models."
          } else {
            "Endpoint responded, but no models were returned."
          }
        Result.success(
          AiAutoDiscoveryResult(
            provider = AiProviderKind.OPENAI_COMPATIBLE,
            validKey = true,
            models = models,
            selectedModel = null,
            fallbackModels = emptyList(),
            statusMessage = msg,
            noFreeModelAvailable = true,
          ),
        )
      }
    } catch (e: Exception) {
      Result.failure(IllegalStateException(GeminiApiClient.formatReadableNetworkError(e)))
    }
  }

  /**
   * Streams coding output token-by-token using SSE (`streamGenerateContent?key=...&alt=sse` for Gemini
   * or `chat/completions` `stream: true` for OpenRouter/OpenAI-compatible providers).
   */
  suspend fun streamGenerate(
    provider: AiProviderKind,
    apiKey: String,
    modelId: String,
    systemInstruction: String,
    userPrompt: String,
    customOpenAiBaseUrl: String = "https://api.openai.com/v1",
    jsonMode: Boolean = false,
    onChunk: (String) -> Unit,
  ): GeminiGenerationResult =
    withContext(Dispatchers.IO) {
      when (provider) {
        AiProviderKind.GOOGLE_GEMINI -> {
          val first = streamGeminiSse(apiKey, modelId, systemInstruction, userPrompt, jsonMode = jsonMode, onChunk = onChunk)
          if (jsonMode && first is GeminiGenerationResult.Failure && first.httpCode == 400 &&
            first.message.contains("responseMimeType", ignoreCase = true)
          ) {
            streamGeminiSse(apiKey, modelId, systemInstruction, userPrompt, jsonMode = false, onChunk = onChunk)
          } else {
            first
          }
        }
        AiProviderKind.OPENROUTER ->
          streamOpenAiSse(openRouterBaseUrl, apiKey, modelId, systemInstruction, userPrompt, onChunk)
        AiProviderKind.OPENAI_COMPATIBLE ->
          streamOpenAiSse(customOpenAiBaseUrl, apiKey, modelId, systemInstruction, userPrompt, onChunk)
      }
    }

  private suspend fun streamGeminiSse(
    apiKey: String,
    modelId: String,
    systemInstruction: String,
    userPrompt: String,
    jsonMode: Boolean = false,
    onChunk: (String) -> Unit,
  ): GeminiGenerationResult =
    suspendCancellableCoroutine { cont ->
      val normalizedModel = modelId.removePrefix("models/").trim()
      val cleanKey = apiKey.trim()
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
              put("temperature", 0.15)
              put("maxOutputTokens", 8192)
              if (jsonMode) {
                put("responseMimeType", "application/json")
              }
            },
          )
        }

      val started = System.currentTimeMillis()
      val encodedKey = URLEncoder.encode(cleanKey, "UTF-8")
      val req =
        Request.Builder()
          .url("$geminiBaseUrl/models/$normalizedModel:streamGenerateContent?key=$encodedKey&alt=sse")
          .addHeader("x-goog-api-key", cleanKey)
          .addHeader("Content-Type", "application/json")
          .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
          .build()

      var attempt = 0
      while (attempt < 2 && cont.isActive) {
        attempt++
        val call = httpClient.newCall(req)
        cont.invokeOnCancellation { call.cancel() }
        try {
          call.execute().use { resp ->
          if (!resp.isSuccessful) {
            val errBody = resp.body?.string().orEmpty()
            val readable = GeminiApiClient.formatReadableHttpError(resp.code, errBody, isDiscovery = false)
            val unavailable = GeminiApiClient.shouldFallbackOnFailure(resp.code, errBody + " " + readable, resp.code == 429)
            val quota = resp.code == 429 || errBody.contains("quota", ignoreCase = true)
            cont.resume(
              GeminiGenerationResult.Failure(
                message = readable,
                httpCode = resp.code,
                isQuotaExceeded = quota,
                isModelUnavailable = unavailable,
              ),
            )
            return@suspendCancellableCoroutine
          }
          val body = resp.body
          if (body == null) {
            cont.resume(GeminiGenerationResult.Failure("Empty streaming response from Gemini."))
            return@suspendCancellableCoroutine
          }
          val fullText = StringBuilder()
          var promptTokens = 0
          var outputTokens = 0
          BufferedReader(InputStreamReader(body.byteStream(), Charsets.UTF_8)).use { reader ->
            var line: String?
            while (reader.readLine().also { line = it } != null) {
              val raw = line ?: continue
              if (!raw.startsWith("data:")) continue
              val data = raw.removePrefix("data:").trim()
              if (data.isBlank() || data == "[DONE]") continue
              try {
                val root = JSONObject(data)
                val parts =
                  root.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                if (parts != null) {
                  for (i in 0 until parts.length()) {
                    val t = parts.optJSONObject(i)?.optString("text", "").orEmpty()
                    if (t.isNotEmpty()) {
                      fullText.append(t)
                      onChunk(t)
                    }
                  }
                }
                root.optJSONObject("usageMetadata")?.let { u ->
                  promptTokens = u.optInt("promptTokenCount", promptTokens)
                  outputTokens = u.optInt("candidatesTokenCount", outputTokens)
                }
              } catch (_: Exception) {
                // Skip partial malformed SSE heartbeat
              }
            }
          }
          cont.resume(
            GeminiGenerationResult.Success(
              text = fullText.toString(),
              promptTokens = promptTokens,
              outputTokens = outputTokens,
              latencyMs = System.currentTimeMillis() - started,
              modelUsed = normalizedModel,
            ),
          )
          return@suspendCancellableCoroutine
        }
      } catch (e: Exception) {
        val canRetry =
          attempt < 2 &&
            cont.isActive &&
            NetworkHealthHelper.isTransientNetworkError(e)
        if (canRetry) {
          try {
            Thread.sleep(450L)
          } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            if (cont.isActive) {
              cont.resume(GeminiGenerationResult.Failure(GeminiApiClient.formatReadableNetworkError(e)))
            }
            return@suspendCancellableCoroutine
          }
          continue
        }
        if (cont.isActive) {
          cont.resume(GeminiGenerationResult.Failure(GeminiApiClient.formatReadableNetworkError(e)))
        }
        return@suspendCancellableCoroutine
      }
      }
    }

  private suspend fun streamOpenAiSse(
    baseUrl: String,
    apiKey: String,
    modelId: String,
    systemInstruction: String,
    userPrompt: String,
    onChunk: (String) -> Unit,
  ): GeminiGenerationResult =
    suspendCancellableCoroutine { cont ->
      val cleanBase = baseUrl.trim().trimEnd('/')
      val messages =
        JSONArray().apply {
          if (systemInstruction.isNotBlank()) {
            put(JSONObject().put("role", "system").put("content", systemInstruction))
          }
          put(JSONObject().put("role", "user").put("content", userPrompt))
        }
      val payload =
        JSONObject().apply {
          put("model", modelId)
          put("messages", messages)
          put("stream", true)
          put("temperature", 0.2)
        }

      val started = System.currentTimeMillis()
      val req =
        Request.Builder()
          .url("$cleanBase/chat/completions")
          .addHeader("Authorization", "Bearer ${apiKey.trim()}")
          .addHeader("Content-Type", "application/json")
          .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
          .build()

      var attempt = 0
      while (attempt < 2 && cont.isActive) {
        attempt++
        val call = httpClient.newCall(req)
        cont.invokeOnCancellation { call.cancel() }
        try {
          call.execute().use { resp ->
          if (!resp.isSuccessful) {
            val errBody = resp.body?.string().orEmpty()
            val unavailable = GeminiApiClient.shouldFallbackOnFailure(resp.code, errBody, resp.code == 429)
            val quota = resp.code == 429 || errBody.contains("rate", ignoreCase = true)
            cont.resume(
              GeminiGenerationResult.Failure(
                message = "Provider HTTP ${resp.code}: ${extractOpenAiErr(errBody)}",
                httpCode = resp.code,
                isQuotaExceeded = quota,
                isModelUnavailable = unavailable,
              ),
            )
            return@suspendCancellableCoroutine
          }
          val body = resp.body
          if (body == null) {
            cont.resume(GeminiGenerationResult.Failure("Empty streaming response."))
            return@suspendCancellableCoroutine
          }
          val fullText = StringBuilder()
          BufferedReader(InputStreamReader(body.byteStream(), Charsets.UTF_8)).use { reader ->
            var line: String?
            while (reader.readLine().also { line = it } != null) {
              val raw = line ?: continue
              if (!raw.startsWith("data:")) continue
              val data = raw.removePrefix("data:").trim()
              if (data.isBlank() || data == "[DONE]") continue
              try {
                val root = JSONObject(data)
                val delta =
                  root.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("delta")
                    ?.optString("content", "")
                    .orEmpty()
                if (delta.isNotEmpty()) {
                  fullText.append(delta)
                  onChunk(delta)
                }
              } catch (_: Exception) {
                // Skip comment or heartbeat frames
              }
            }
          }
          cont.resume(
            GeminiGenerationResult.Success(
              text = fullText.toString(),
              promptTokens = 0,
              outputTokens = 0,
              latencyMs = System.currentTimeMillis() - started,
              modelUsed = modelId,
            ),
          )
          return@suspendCancellableCoroutine
        }
      } catch (e: Exception) {
        val canRetry =
          attempt < 2 &&
            cont.isActive &&
            NetworkHealthHelper.isTransientNetworkError(e)
        if (canRetry) {
          try {
            Thread.sleep(450L)
          } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            if (cont.isActive) {
              cont.resume(GeminiGenerationResult.Failure(GeminiApiClient.formatReadableNetworkError(e)))
            }
            return@suspendCancellableCoroutine
          }
          continue
        }
        if (cont.isActive) {
          cont.resume(GeminiGenerationResult.Failure(GeminiApiClient.formatReadableNetworkError(e)))
        }
        return@suspendCancellableCoroutine
      }
      }
    }

  private fun extractOpenAiErr(body: String): String {
    return try {
      JSONObject(body)
        .optJSONObject("error")
        ?.optString("message", "")
        .orEmpty()
        .ifBlank { "Request could not be completed." }
    } catch (_: Exception) {
      "Request could not be completed."
    }
  }

  companion object {
    fun rankCodingModels(models: List<DiscoveredAiModel>): List<DiscoveredAiModel> {
      return models.sortedWith(
        compareBy<DiscoveredAiModel> { !it.isFreeAccessible }
          .thenBy { it.isPreview }
          .thenByDescending { it.parsedVersion }
          .thenByDescending {
            val id = it.id.lowercase()
            (if (id.contains("coder") || id.contains("qwen") || id.contains("deepseek")) 2 else 0) +
              (if (it.contextLength >= 100_000) 1 else 0)
          }
          .thenBy { it.id },
      )
    }
  }
}
