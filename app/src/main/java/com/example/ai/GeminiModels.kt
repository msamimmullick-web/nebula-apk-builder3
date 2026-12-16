package com.example.ai

import com.example.project.ProgrammingLanguage
import com.example.project.ProjectFile
import com.example.project.ProjectTemplate
import org.json.JSONArray
import org.json.JSONObject

enum class ModelTierStatus(val label: String) {
  FREE_TIER_ELIGIBLE("Free-Tier Eligible"),
  PAID_OR_RESTRICTED("Paid / Tiered Quota"),
  QUOTA_EXHAUSTED("Quota Exhausted (429)"),
  UNVERIFIED("Tier Unverified"),
}

enum class GeminiModelRole(val title: String, val subtitle: String) {
  GENERAL_CODING(
    title = "General Coding Model",
    subtitle = "Kotlin/Java generation, code explanation, AI chat, XML & UI layout drafting",
  ),
  BUILD_CODING(
    title = "Gemini Build Coding Model",
    subtitle = "Build preparation, compilation error analysis & automated source fixes",
  ),
}

enum class AiCodingAction(val label: String, val description: String) {
  GENERATE_CODE("Generate Code", "Write new Kotlin/Java classes, methods, or Android components"),
  FIX_ERRORS("Fix Errors", "Diagnose and repair Kotlin/Java/XML/Gradle issues in active files"),
  EXPLAIN_CODE("Explain Code", "Walk through architecture, lifecycle, and logic line by line"),
  IMPROVE_CODE("Improve Code", "Refactor for readability, null safety, and Android performance"),
  CREATE_UI("Create UI", "Design Material Android XML layout and wire Activity view bindings"),
  GENERATE_XML("Generate XML", "Generate AndroidManifest, layouts, colors, strings, or Gradle XML"),
  ADD_FEATURES("Add Features", "Extend the current project with a requested Android capability"),
  ANALYZE_PROJECT("Analyze Project", "Audit full project structure, manifest, and build readiness"),
}

enum class ChangeKind(val label: String) {
  NEW("NEW"),
  MODIFIED("MODIFIED"),
  DELETED("DELETED"),
}

data class ParsedModelVersion(
  val major: Int = 0,
  val minor: Int = 0,
  val patch: Int = 0,
) : Comparable<ParsedModelVersion> {
  override fun compareTo(other: ParsedModelVersion): Int =
    compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })
}

data class DiscoveredGeminiModel(
  val id: String,
  val fullName: String,
  val displayName: String,
  val description: String,
  val version: String,
  val supportedGenerationMethods: List<String>,
  val inputTokenLimit: Int,
  val outputTokenLimit: Int,
  val supportsContentGeneration: Boolean,
  val isGeminiFamily: Boolean,
  val tierStatus: ModelTierStatus,
  val isPreview: Boolean = false,
  val parsedVersion: ParsedModelVersion = ParsedModelVersion(),
  val isUnavailableThisSession: Boolean = false,
) {
  val isEligibleForBuildRole: Boolean
    get() =
      isGeminiFamily &&
        supportsContentGeneration &&
        tierStatus != ModelTierStatus.QUOTA_EXHAUSTED &&
        !isUnavailableThisSession

  val isEligibleForGeneralRole: Boolean
    get() = supportsContentGeneration && !isUnavailableThisSession

  companion object {
    fun listToJson(models: List<DiscoveredGeminiModel>): String {
      val arr = JSONArray()
      models.forEach { m ->
        arr.put(
          JSONObject().apply {
            put("id", m.id)
            put("fullName", m.fullName)
            put("displayName", m.displayName)
            put("description", m.description)
            put("version", m.version)
            put("supportedGenerationMethods", JSONArray(m.supportedGenerationMethods))
            put("inputTokenLimit", m.inputTokenLimit)
            put("outputTokenLimit", m.outputTokenLimit)
            put("supportsContentGeneration", m.supportsContentGeneration)
            put("isGeminiFamily", m.isGeminiFamily)
            put("tierStatus", m.tierStatus.name)
            put("isPreview", m.isPreview)
            put("vMajor", m.parsedVersion.major)
            put("vMinor", m.parsedVersion.minor)
            put("vPatch", m.parsedVersion.patch)
          },
        )
      }
      return arr.toString()
    }

    fun listFromJson(json: String): List<DiscoveredGeminiModel> {
      if (json.isBlank()) return emptyList()
      return try {
        val arr = JSONArray(json)
        buildList {
          for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val methodsArr = obj.optJSONArray("supportedGenerationMethods") ?: JSONArray()
            val methods =
              buildList {
                for (j in 0 until methodsArr.length()) {
                  val s = methodsArr.optString(j)
                  if (s.isNotBlank()) add(s)
                }
              }
            val tier =
              runCatching { ModelTierStatus.valueOf(obj.optString("tierStatus")) }
                .getOrDefault(ModelTierStatus.UNVERIFIED)
            add(
              DiscoveredGeminiModel(
                id = obj.optString("id", ""),
                fullName = obj.optString("fullName", ""),
                displayName = obj.optString("displayName", ""),
                description = obj.optString("description", ""),
                version = obj.optString("version", ""),
                supportedGenerationMethods = methods,
                inputTokenLimit = obj.optInt("inputTokenLimit", 0),
                outputTokenLimit = obj.optInt("outputTokenLimit", 0),
                supportsContentGeneration = obj.optBoolean("supportsContentGeneration", false),
                isGeminiFamily = obj.optBoolean("isGeminiFamily", true),
                tierStatus = tier,
                isPreview = obj.optBoolean("isPreview", false),
                parsedVersion =
                  ParsedModelVersion(
                    major = obj.optInt("vMajor", 0),
                    minor = obj.optInt("vMinor", 0),
                    patch = obj.optInt("vPatch", 0),
                  ),
              ),
            )
          }
        }.filter { it.id.isNotBlank() }
      } catch (_: Exception) {
        emptyList()
      }
    }
  }
}

data class QuotaUsageSnapshot(
  val totalRequests: Int = 0,
  val successfulRequests: Int = 0,
  val rateLimitedCount: Int = 0,
  val promptTokensUsed: Int = 0,
  val outputTokensUsed: Int = 0,
  val lastModelId: String = "",
  val lastLatencyMs: Long = 0L,
  val lastErrorMessage: String? = null,
)

data class ProposedFileChange(
  val relativePath: String,
  val originalContent: String?,
  val proposedContent: String,
  val summary: String,
  val kind: ChangeKind =
    if (originalContent == null) ChangeKind.NEW else ChangeKind.MODIFIED,
)

data class AiCodingResult(
  val modelUsed: String,
  val roleUsed: GeminiModelRole,
  val explanationMarkdown: String,
  val proposedChanges: List<ProposedFileChange>,
  val promptTokens: Int = 0,
  val outputTokens: Int = 0,
  val validationReport: ValidatedChangeReport? = null,
)

data class AiProjectBlueprint(
  val name: String,
  val packageName: String,
  val applicationId: String,
  val language: ProgrammingLanguage,
  val template: ProjectTemplate,
  val description: String,
  val minSdk: Int,
  val compileSdk: Int,
  val targetSdk: Int,
  val summary: String,
  val initialFiles: List<ProjectFile>,
  val modelUsed: String,
)
