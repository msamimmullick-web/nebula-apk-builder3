package com.example.ai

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
import java.util.concurrent.TimeUnit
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
)

data class AiAutoDiscoveryResult(
  val provider: AiProviderKind,
  val validKey: Boolean,
  val models: List<DiscoveredAiModel>,
  val selectedModel: DiscoveredAiModel?,
  val fallbackModels: List<DiscoveredAiModel>,
  val statusMessage: String,
  val noFreeModelAvailable: Boolean = false,
)

class AiProviderClient(
  private val httpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(25, TimeUnit.SECONDS)
      .readTimeout(120, TimeUnit.SECONDS)
      .writeTimeout(30, TimeUnit.SECONDS)
      .build(),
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
        val mapped =
          res.models.map { m ->
            val isCoding = m.supportsContentGeneration && m.isGeminiFamily
            val isFree = m.tierStatus == ModelTierStatus.FREE_TIER_ELIGIBLE && isCoding
            DiscoveredAiModel(
              id = m.id,
              displayName = m.displayName,
              provider = AiProviderKind.GOOGLE_GEMINI,
              supportsCodeGeneration = isCoding,
              tierStatus = m.tierStatus,
              isFreeAccessible = isFree,
              contextLength = m.inputTokenLimit,
              pricingNote =
                if (isFree) "Gemini API free-tier eligible"
                else m.tierStatus.label,
            )
          }
        val rankedFree = rankCodingModels(mapped.filter { it.isFreeAccessible && it.supportsCodeGeneration })
        val selected = rankedFree.firstOrNull()
        val noFree = selected == null
        val msg =
          if (selected != null) {
            "Connected to Google Gemini. Auto-selected best free coding model: ${selected.displayName} (${selected.id})."
          } else {
            "Connected to Google Gemini, but no verified free-tier coding model was reported for this key."
          }
        Result.success(
          AiAutoDiscoveryResult(
            provider = AiProviderKind.GOOGLE_GEMINI,
            validKey = true,
            models = mapped,
            selectedModel = selected,
            fallbackModels = rankedFree.drop(1),
            statusMessage = msg,
            noFreeModelAvailable = noFree,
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
      httpClient.newCall(req).execute().use { resp ->
        val body = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          return Result.failure(IllegalStateException("OpenRouter HTTP ${resp.code}: ${extractOpenAiErr(body)}"))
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
            ),
          )
        }
        val rankedFree = rankCodingModels(list.filter { it.isFreeAccessible && it.supportsCodeGeneration })
        val selected = rankedFree.firstOrNull()
        val msg =
          if (selected != null) {
            "Connected to OpenRouter (${list.size} models). Auto-selected free coding model: ${selected.id}."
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
      Result.failure(e)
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
      httpClient.newCall(req).execute().use { resp ->
        val body = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          return Result.failure(
            IllegalStateException("Provider HTTP ${resp.code}: ${extractOpenAiErr(body)}"),
          )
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
      Result.failure(e)
    }
  }

  /**
   * Streams coding output token-by-token using SSE (`streamGenerateContent?alt=sse` for Gemini
   * or `chat/completions` `stream: true` for OpenRouter/OpenAI-compatible providers).
   */
  suspend fun streamGenerate(
    provider: AiProviderKind,
    apiKey: String,
    modelId: String,
    systemInstruction: String,
    userPrompt: String,
    customOpenAiBaseUrl: String = "https://api.openai.com/v1",
    onChunk: (String) -> Unit,
  ): GeminiGenerationResult =
    withContext(Dispatchers.IO) {
      when (provider) {
        AiProviderKind.GOOGLE_GEMINI ->
          streamGeminiSse(apiKey, modelId, systemInstruction, userPrompt, onChunk)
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
    onChunk: (String) -> Unit,
  ): GeminiGenerationResult =
    suspendCancellableCoroutine { cont ->
      val normalizedModel = modelId.removePrefix("models/").trim()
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
              put("temperature", 0.2)
              put("maxOutputTokens", 8192)
            },
          )
        }

      val started = System.currentTimeMillis()
      val req =
        Request.Builder()
          .url("$geminiBaseUrl/models/$normalizedModel:streamGenerateContent?alt=sse")
          .addHeader("x-goog-api-key", apiKey.trim())
          .addHeader("Content-Type", "application/json")
          .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
          .build()

      val call = httpClient.newCall(req)
      cont.invokeOnCancellation { call.cancel() }

      try {
        call.execute().use { resp ->
          if (!resp.isSuccessful) {
            val errBody = resp.body?.string().orEmpty()
            val quota = resp.code == 429 || errBody.contains("quota", ignoreCase = true)
            cont.resume(
              GeminiGenerationResult.Failure(
                message = "Gemini HTTP ${resp.code}: ${extractGoogleErr(errBody)}",
                httpCode = resp.code,
                isQuotaExceeded = quota,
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
            ),
          )
        }
      } catch (e: Exception) {
        if (cont.isActive) {
          cont.resume(GeminiGenerationResult.Failure(e.message ?: "Streaming request failed."))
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

      val call = httpClient.newCall(req)
      cont.invokeOnCancellation { call.cancel() }

      try {
        call.execute().use { resp ->
          if (!resp.isSuccessful) {
            val errBody = resp.body?.string().orEmpty()
            val quota = resp.code == 429 || errBody.contains("rate", ignoreCase = true)
            cont.resume(
              GeminiGenerationResult.Failure(
                message = "HTTP ${resp.code}: ${extractOpenAiErr(errBody)}",
                httpCode = resp.code,
                isQuotaExceeded = quota,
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
            ),
          )
        }
      } catch (e: Exception) {
        if (cont.isActive) {
          cont.resume(GeminiGenerationResult.Failure(e.message ?: "Streaming request failed."))
        }
      }
    }

  private fun extractGoogleErr(body: String): String {
    return try {
      JSONObject(body).optJSONObject("error")?.optString("message", "").orEmpty().ifBlank { body.take(180) }
    } catch (_: Exception) {
      body.take(180)
    }
  }

  private fun extractOpenAiErr(body: String): String {
    return try {
      JSONObject(body).optJSONObject("error")?.optString("message", "").orEmpty().ifBlank { body.take(180) }
    } catch (_: Exception) {
      body.take(180)
    }
  }

  companion object {
    fun rankCodingModels(models: List<DiscoveredAiModel>): List<DiscoveredAiModel> {
      return models.sortedByDescending { m ->
        val id = m.id.lowercase()
        var score = 0
        if (m.isFreeAccessible) score += 100
        if (id.contains("2.5-flash")) score += 40
        else if (id.contains("2.0-flash") || id.contains("flash")) score += 30
        if (id.contains("coder") || id.contains("qwen") || id.contains("deepseek")) score += 25
        if (id.contains("lite")) score -= 5
        if (m.contextLength >= 100_000) score += 10
        score
      }
    }
  }
}
