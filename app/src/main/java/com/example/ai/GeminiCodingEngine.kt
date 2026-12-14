package com.example.ai

import com.example.project.AndroidProject
import com.example.project.ProjectFile
import com.example.security.AiProviderKind
import org.json.JSONArray
import org.json.JSONObject

class GeminiCodingEngine(
  private val geminiClient: GeminiApiClient,
  private val aiProviderClient: AiProviderClient = AiProviderClient(),
) {

  fun validateBuildModelEligibility(
    selectedBuildModelId: String,
    discoveredModels: List<DiscoveredGeminiModel>,
  ): Result<DiscoveredGeminiModel> {
    if (selectedBuildModelId.isBlank()) {
      return Result.failure(
        IllegalStateException(
          "No Gemini Build Coding Model is selected. Configure an eligible Gemini model before AI build assist.",
        ),
      )
    }
    val model =
      discoveredModels.firstOrNull {
        it.id.equals(selectedBuildModelId, ignoreCase = true) ||
          it.fullName.equals(selectedBuildModelId, ignoreCase = true)
      }
        ?: return Result.failure(
          IllegalStateException(
            "Selected Build Coding Model '$selectedBuildModelId' is not present in the verified Gemini API model catalog.",
          ),
        )

    if (!model.isGeminiFamily) {
      return Result.failure(
        IllegalStateException(
          "Model '${model.displayName}' is not a Gemini model and cannot control build preparation or automated build fixing.",
        ),
      )
    }
    if (!model.supportsContentGeneration) {
      return Result.failure(
        IllegalStateException(
          "Model '${model.displayName}' does not support generateContent.",
        ),
      )
    }
    if (model.tierStatus == ModelTierStatus.QUOTA_EXHAUSTED || geminiClient.isModelUnavailableForSession(model.id)) {
      return Result.failure(
        IllegalStateException(
          "Build Coding Model '${model.displayName}' is currently unavailable or exhausted in this session.",
        ),
      )
    }
    return Result.success(model)
  }

  suspend fun runGeneralCodingTask(
    apiKey: String,
    modelId: String,
    action: AiCodingAction,
    userInstruction: String,
    project: AndroidProject,
    activeFilePath: String?,
  ): Result<AiCodingResult> {
    if (modelId.isBlank()) {
      return Result.failure(
        IllegalStateException("Select or auto-discover a coding model first."),
      )
    }
    val contextDump = buildProjectContext(project, activeFilePath, maxChars = 24000)
    val systemPrompt = buildCodingSystemPrompt(project, action)
    val prompt = buildCodingUserPrompt(action, activeFilePath, userInstruction, project, contextDump)

    return executeWithFallback(
      apiKey = apiKey,
      candidateModelIds = listOf(modelId),
      role = GeminiModelRole.GENERAL_CODING,
      systemPrompt = systemPrompt,
      userPrompt = prompt,
      project = project,
    )
  }

  /**
   * Multi-provider SSE streaming coding workflow with automatic fallback across ranked
   * models when 404, "no longer available", 429, or 403 occurs, and pre-present validation.
   */
  suspend fun runStreamingCodingTask(
    provider: AiProviderKind,
    apiKey: String,
    candidateModelIds: List<String>,
    customBaseUrl: String,
    action: AiCodingAction,
    userInstruction: String,
    project: AndroidProject,
    activeFilePath: String?,
    onModelAttempting: (String) -> Unit = {},
    onStreamChunk: (accumulatedText: String, detectedFile: String?) -> Unit,
  ): Result<AiCodingResult> {
    val activeCandidates =
      candidateModelIds
        .map { it.removePrefix("models/").trim() }
        .filter { it.isNotBlank() && !geminiClient.isModelUnavailableForSession(it) }
        .distinct()

    if (activeCandidates.isEmpty()) {
      return Result.failure(
        IllegalStateException("No coding-capable model is available. Connect or refresh your API key in AI Setup."),
      )
    }
    val contextDump = buildProjectContext(project, activeFilePath, maxChars = 26000)
    val systemPrompt = buildCodingSystemPrompt(project, action)
    val userPrompt = buildCodingUserPrompt(action, activeFilePath, userInstruction, project, contextDump)

    var lastFailure = "Model request failed."
    for (modelId in activeCandidates) {
      onModelAttempting(modelId)
      val accumulated = StringBuilder()
      val streamRes =
        aiProviderClient.streamGenerate(
          provider = provider,
          apiKey = apiKey,
          modelId = modelId,
          systemInstruction = systemPrompt,
          userPrompt = userPrompt,
          customOpenAiBaseUrl = customBaseUrl,
          onChunk = { chunk ->
            accumulated.append(chunk)
            val full = accumulated.toString()
            val detectedFile =
              Regex(""""path"\s*:\s*"([^"]+)"""").findAll(full).lastOrNull()?.groupValues?.get(1)
            onStreamChunk(full, detectedFile)
          },
        )
      when (streamRes) {
        is GeminiGenerationResult.Success -> {
          val parsed = parseAiResponse(streamRes.text, project.files)
          val validation = AiCodeValidator.validateProposedChanges(project, parsed.second)
          return Result.success(
            AiCodingResult(
              modelUsed = streamRes.modelUsed.ifBlank { modelId },
              roleUsed = GeminiModelRole.GENERAL_CODING,
              explanationMarkdown = parsed.first,
              proposedChanges = parsed.second,
              promptTokens = streamRes.promptTokens,
              outputTokens = streamRes.outputTokens,
              validationReport = validation,
            ),
          )
        }
        is GeminiGenerationResult.Failure -> {
          lastFailure = streamRes.message
          val shouldTryNext =
            streamRes.isModelUnavailable ||
              GeminiApiClient.shouldFallbackOnFailure(
                httpCode = streamRes.httpCode,
                rawMessageOrBody = streamRes.message,
                isQuotaExceeded = streamRes.isQuotaExceeded,
              )
          if (shouldTryNext) {
            geminiClient.markModelUnavailableForSession(modelId)
          } else {
            break
          }
        }
      }
    }
    return Result.failure(IllegalStateException(lastFailure))
  }

  suspend fun prepareAndValidateBuildWithBuildModel(
    apiKey: String,
    buildModel: DiscoveredGeminiModel,
    project: AndroidProject,
    fallbackModelIds: List<String> = emptyList(),
  ): Result<AiCodingResult> {
    val contextDump = buildProjectContext(project, null, maxChars = 28000)
    val systemPrompt =
      """
      You are the authorized Gemini Build Coding Model preparing an Android Kotlin/Java project for Gradle compilation on GitHub Actions.
      Inspect AndroidManifest.xml, build.gradle files, Kotlin/Java sources, and XML resources for compilation blockers.
      If the project is already valid and build-ready, return "changes": [] and explain readiness.
      Respond ONLY with valid JSON:
      {
        "explanation": "Build readiness assessment.",
        "changes": [
          {
            "path": "relative/path",
            "summary": "Brief fix summary",
            "content": "Full corrected file content"
          }
        ]
      }
      """.trimIndent()

    val prompt =
      """
      Project: ${project.name} (${project.packageName}, lang=${project.programmingLanguage.label}, minSdk=${project.minSdk}, compileSdk=${project.compileSdk}, targetSdk=${project.targetSdk})
      Inspect all files and report build readiness or required pre-build fixes:
      $contextDump
      """.trimIndent()

    return executeWithFallback(
      apiKey = apiKey,
      candidateModelIds = listOf(buildModel.id) + fallbackModelIds,
      role = GeminiModelRole.BUILD_CODING,
      systemPrompt = systemPrompt,
      userPrompt = prompt,
      project = project,
    )
  }

  suspend fun analyzeBuildFailureAndProposeFixes(
    apiKey: String,
    buildModel: DiscoveredGeminiModel,
    project: AndroidProject,
    buildLogs: String,
    fallbackModelIds: List<String> = emptyList(),
  ): Result<AiCodingResult> {
    val contextDump = buildProjectContext(project, null, maxChars = 22000)
    val trimmedLogs =
      if (buildLogs.length > 14000) buildLogs.takeLast(14000) else buildLogs

    val systemPrompt =
      """
      You are an Android Build Diagnosis Engine analyzing a failed GitHub Actions Android Gradle APK build.
      Identify exact compilation, Kotlin/Java, resource, manifest, SDK, or Gradle errors from the real build logs, and produce corrected source files.
      Preserve existing working functionality.
      Respond ONLY with valid JSON:
      {
        "explanation": "Root cause analysis referencing exact compiler/Gradle errors.",
        "changes": [
          {
            "path": "relative/path",
            "summary": "Brief description of the fix",
            "content": "Full corrected file content"
          }
        ]
      }
      """.trimIndent()

    val prompt =
      """
      Project: ${project.name} (${project.packageName}, compileSdk=${project.compileSdk})
      === GITHUB ACTIONS BUILD LOGS ===
      $trimmedLogs

      === PROJECT SOURCE FILES ===
      $contextDump
      """.trimIndent()

    return executeWithFallback(
      apiKey = apiKey,
      candidateModelIds = listOf(buildModel.id) + fallbackModelIds,
      role = GeminiModelRole.BUILD_CODING,
      systemPrompt = systemPrompt,
      userPrompt = prompt,
      project = project,
    )
  }

  suspend fun analyzeBuildFailureWithProvider(
    provider: AiProviderKind,
    apiKey: String,
    modelId: String,
    customBaseUrl: String,
    project: AndroidProject,
    buildLogs: String,
    fallbackModelIds: List<String> = emptyList(),
    onModelAttempting: (String) -> Unit = {},
  ): Result<AiCodingResult> {
    val candidates =
      (listOf(modelId) + fallbackModelIds)
        .map { it.removePrefix("models/").trim() }
        .filter { it.isNotBlank() && !geminiClient.isModelUnavailableForSession(it) }
        .distinct()
    if (candidates.isEmpty()) {
      return Result.failure(
        IllegalStateException("No available AI models in this session. Refresh models in AI Setup."),
      )
    }

    val contextDump = buildProjectContext(project, null, maxChars = 22000)
    val trimmedLogs =
      if (buildLogs.length > 14000) buildLogs.takeLast(14000) else buildLogs

    val systemPrompt =
      """
      You are an expert Android Build Engineer diagnosing a failed Gradle APK build.
      Identify exact compiler, resource, manifest, dependency, or SDK errors and return valid corrected files.
      Respond ONLY with valid JSON:
      {
        "explanation": "Root cause analysis referencing exact log lines.",
        "changes": [
          {
            "path": "relative/path",
            "summary": "1-line fix summary",
            "content": "Complete fixed file content"
          }
        ]
      }
      """.trimIndent()

    val userPrompt =
      """
      Project: ${project.name} (${project.packageName}, compileSdk=${project.compileSdk}, targetSdk=${project.targetSdk})
      === BUILD LOGS ===
      $trimmedLogs

      === PROJECT FILES ===
      $contextDump
      """.trimIndent()

    var lastFailure = "Failed to analyze build logs."
    for (candidate in candidates) {
      onModelAttempting(candidate)
      when (
        val res =
          aiProviderClient.streamGenerate(
            provider = provider,
            apiKey = apiKey,
            modelId = candidate,
            systemInstruction = systemPrompt,
            userPrompt = userPrompt,
            customOpenAiBaseUrl = customBaseUrl,
            onChunk = {},
          )
      ) {
        is GeminiGenerationResult.Success -> {
          val parsed = parseAiResponse(res.text, project.files)
          val validation = AiCodeValidator.validateProposedChanges(project, parsed.second)
          return Result.success(
            AiCodingResult(
              modelUsed = res.modelUsed.ifBlank { candidate },
              roleUsed = GeminiModelRole.BUILD_CODING,
              explanationMarkdown = parsed.first,
              proposedChanges = parsed.second,
              promptTokens = res.promptTokens,
              outputTokens = res.outputTokens,
              validationReport = validation,
            ),
          )
        }
        is GeminiGenerationResult.Failure -> {
          lastFailure = res.message
          val shouldTryNext =
            res.isModelUnavailable ||
              GeminiApiClient.shouldFallbackOnFailure(
                httpCode = res.httpCode,
                rawMessageOrBody = res.message,
                isQuotaExceeded = res.isQuotaExceeded,
              )
          if (shouldTryNext) {
            geminiClient.markModelUnavailableForSession(candidate)
          } else {
            break
          }
        }
      }
    }
    return Result.failure(IllegalStateException(lastFailure))
  }

  private fun buildCodingSystemPrompt(project: AndroidProject, action: AiCodingAction): String =
    """
    You are an expert Android Studio IDE coding engine targeting ${project.programmingLanguage.label} + Android XML + Gradle.
    Task: ${action.label} (${action.description}).
    CRITICAL RULES:
    1. Inspect existing project files, package '${project.packageName}', compileSdk ${project.compileSdk}, targetSdk ${project.targetSdk}, and minSdk ${project.minSdk}.
    2. Never leave placeholders, stub TODOs, broken imports, or undefined XML resource references.
    3. Preserve existing working functionality unless fixing a defect.
    4. Respond ONLY with a valid JSON object matching this schema:
    {
      "explanation": "Clear concise explanation of analysis or proposed changes.",
      "changes": [
        {
          "path": "relative/path/from/project/root",
          "action": "create_or_update",
          "summary": "1-line summary of change",
          "content": "Complete updated file content"
        }
      ]
    }
    To delete an obsolete file, set "action": "delete" and "content": "".
    If purely informational (Explain / Analyze), return "changes": [].
    """.trimIndent()

  private fun buildCodingUserPrompt(
    action: AiCodingAction,
    activeFilePath: String?,
    userInstruction: String,
    project: AndroidProject,
    contextDump: String,
  ): String =
    """
    Action: ${action.label}
    Active File: ${activeFilePath ?: "None"}
    User Request: $userInstruction

    === CURRENT PROJECT FILES (${project.name}, lang=${project.programmingLanguage.label}, mode=${project.mode.name}) ===
    $contextDump
    """.trimIndent()

  private suspend fun executeWithFallback(
    apiKey: String,
    candidateModelIds: List<String>,
    role: GeminiModelRole,
    systemPrompt: String,
    userPrompt: String,
    project: AndroidProject,
  ): Result<AiCodingResult> {
    return when (
      val res =
        geminiClient.generateContentWithFallback(
          apiKey = apiKey,
          rankedModelIds = candidateModelIds,
          systemInstruction = systemPrompt,
          userPrompt = userPrompt,
        )
    ) {
      is GeminiGenerationResult.Failure -> Result.failure(IllegalStateException(res.message))
      is GeminiGenerationResult.Success -> {
        val parsed = parseAiResponse(res.text, project.files)
        val validation = AiCodeValidator.validateProposedChanges(project, parsed.second)
        Result.success(
          AiCodingResult(
            modelUsed = res.modelUsed.ifBlank { candidateModelIds.firstOrNull().orEmpty() },
            roleUsed = role,
            explanationMarkdown = parsed.first,
            proposedChanges = parsed.second,
            promptTokens = res.promptTokens,
            outputTokens = res.outputTokens,
            validationReport = validation,
          ),
        )
      }
    }
  }

  fun parseAiResponse(
    rawText: String,
    existingFiles: List<ProjectFile>,
  ): Pair<String, List<ProposedFileChange>> {
    val cleaned =
      rawText
        .trim()
        .removePrefix("```json")
        .removePrefix("```")
        .removeSuffix("```")
        .trim()

    val jsonStart = cleaned.indexOf('{')
    val jsonEnd = cleaned.lastIndexOf('}')
    if (jsonStart >= 0 && jsonEnd > jsonStart) {
      val slice = cleaned.substring(jsonStart, jsonEnd + 1)
      try {
        val root = JSONObject(slice)
        val explanation = root.optString("explanation", "").ifBlank { "Analysis complete." }
        val changesArr = root.optJSONArray("changes") ?: JSONArray()
        val existingMap = existingFiles.associateBy { it.relativePath }
        val proposals = mutableListOf<ProposedFileChange>()
        for (i in 0 until changesArr.length()) {
          val item = changesArr.optJSONObject(i) ?: continue
          val path = item.optString("path", "").trim().trimStart('/')
          val content = item.optString("content", "")
          val actionFlag = item.optString("action", "").lowercase()
          val summary = item.optString("summary", "Update $path")
          if (path.isNotBlank()) {
            val orig = existingMap[path]?.content
            if (actionFlag == "delete") {
              proposals.add(
                ProposedFileChange(
                  relativePath = path,
                  originalContent = orig,
                  proposedContent = "",
                  summary = summary.ifBlank { "Delete $path" },
                  kind = ChangeKind.DELETED,
                ),
              )
            } else if (content.isNotBlank()) {
              proposals.add(
                ProposedFileChange(
                  relativePath = path,
                  originalContent = orig,
                  proposedContent = content,
                  summary = summary,
                  kind = if (orig == null) ChangeKind.NEW else ChangeKind.MODIFIED,
                ),
              )
            }
          }
        }
        return explanation to proposals
      } catch (_: Exception) {
        // Fall through to plain markdown output if model returned unstructured text
      }
    }
    return rawText to emptyList()
  }

  private fun buildProjectContext(
    project: AndroidProject,
    activeFilePath: String?,
    maxChars: Int,
  ): String {
    val orderedFiles =
      project.files
        .filterNot { it.isBinary }
        .sortedByDescending {
          when {
            it.relativePath == activeFilePath -> 3
            it.relativePath.endsWith(".kt") || it.relativePath.endsWith(".java") -> 2
            it.relativePath.endsWith("AndroidManifest.xml") || it.relativePath.contains(".gradle") -> 1
            else -> 0
          }
        }
    val sb = StringBuilder()
    for (file in orderedFiles) {
      val block = "\n--- FILE: ${file.relativePath} ---\n${file.content}\n"
      if (sb.length + block.length > maxChars) {
        sb.append("\n--- TRUNCATED REMAINING FILES (${orderedFiles.size} total) ---\n")
        break
      }
      sb.append(block)
    }
    return sb.toString()
  }
}
