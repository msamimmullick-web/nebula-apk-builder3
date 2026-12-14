package com.example.ai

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
) {
  val isEligibleForBuildRole: Boolean
    get() = isGeminiFamily && supportsContentGeneration && tierStatus != ModelTierStatus.QUOTA_EXHAUSTED

  val isEligibleForGeneralRole: Boolean
    get() = supportsContentGeneration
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
