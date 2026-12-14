package com.example.ai

import com.example.project.AndroidProject
import com.example.project.ProjectFile
import org.json.JSONArray
import org.json.JSONObject

class GeminiCodingEngine(
  private val geminiClient: GeminiApiClient,
) {

  /**
   * Enforces Requirement 6: Only an eligible, configured Gemini model may control
   * build-preparation and automated build-fixing workflows.
   */
  fun validateBuildModelEligibility(
    selectedBuildModelId: String,
    discoveredModels: List<DiscoveredGeminiModel>,
  ): Result<DiscoveredGeminiModel> {
    if (selectedBuildModelId.isBlank()) {
      return Result.failure(
        IllegalStateException(
          "No Gemini Build Coding Model is selected. Configure an eligible Gemini model in Model Manager before building.",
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
            "Selected Build Coding Model '$selectedBuildModelId' is not present in the verified Gemini API model catalog. Refresh models and choose an eligible Gemini model.",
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
    if (model.tierStatus == ModelTierStatus.QUOTA_EXHAUSTED) {
      return Result.failure(
        IllegalStateException(
          "Build Coding Model '${model.displayName}' currently has exhausted quota. Switch to another eligible Gemini model.",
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
        IllegalStateException("Select a General Coding Model in Gemini Model Manager first."),
      )
    }
    val contextDump = buildProjectContext(project, activeFilePath, maxChars = 24000)
    val systemPrompt =
      """
      You are an expert Android Java & XML IDE coding engine.
      Task: ${action.label} (${action.description}).
      CRITICAL RULES:
      1. Read the provided project files carefully before suggesting changes.
      2. Preserve existing working functionality unless fixing a defect.
      3. Target Java (Android SDK, AppCompat/AndroidX) and XML/Gradle/AndroidManifest.xml.
      4. Respond ONLY with a valid JSON object matching this schema:
      {
        "explanation": "Clear concise explanation of analysis or proposed changes.",
        "changes": [
          {
            "path": "relative/path/from/project/root",
            "summary": "1-line summary of change",
            "content": "Complete updated file content"
          }
        ]
      }
      If the task is purely informational (e.g., Explain Code or Analyze Project without edits), return "changes": [].
      """.trimIndent()

    val prompt =
      """
      Action: ${action.label}
      Active File: ${activeFilePath ?: "None"}
      User Request: $userInstruction

      === CURRENT PROJECT FILES (${project.name}, mode=${project.mode.name}) ===
      $contextDump
      """.trimIndent()

    return executeAndParse(
      apiKey = apiKey,
      modelId = modelId,
      role = GeminiModelRole.GENERAL_CODING,
      systemPrompt = systemPrompt,
      userPrompt = prompt,
      projectFiles = project.files,
    )
  }

  suspend fun prepareAndValidateBuildWithBuildModel(
    apiKey: String,
    buildModel: DiscoveredGeminiModel,
    project: AndroidProject,
  ): Result<AiCodingResult> {
    val contextDump = buildProjectContext(project, null, maxChars = 28000)
    val systemPrompt =
      """
      You are the authorized Gemini Build Coding Model preparing an Android Java project for Gradle compilation on GitHub Actions.
      Inspect AndroidManifest.xml, build.gradle files, Java sources, and XML resources for compilation blockers (missing imports, package mismatches, manifest activity mismatches, invalid Gradle syntax, or missing resources).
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
      Project: ${project.name} (${project.packageName}, mode=${project.mode.name})
      Inspect all files and report build readiness or required pre-build fixes:
      $contextDump
      """.trimIndent()

    return executeAndParse(
      apiKey = apiKey,
      modelId = buildModel.id,
      role = GeminiModelRole.BUILD_CODING,
      systemPrompt = systemPrompt,
      userPrompt = prompt,
      projectFiles = project.files,
    )
  }

  suspend fun analyzeBuildFailureAndProposeFixes(
    apiKey: String,
    buildModel: DiscoveredGeminiModel,
    project: AndroidProject,
    buildLogs: String,
  ): Result<AiCodingResult> {
    val contextDump = buildProjectContext(project, null, maxChars = 22000)
    val trimmedLogs =
      if (buildLogs.length > 14000) buildLogs.takeLast(14000) else buildLogs

    val systemPrompt =
      """
      You are the authorized Gemini Build Coding Model diagnosing a failed GitHub Actions Android Gradle APK build.
      Identify exact compilation, resource, manifest, or Gradle errors from the real build logs, and produce corrected source files.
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
      Project: ${project.name} (${project.packageName})
      === GITHUB ACTIONS BUILD LOGS ===
      $trimmedLogs

      === PROJECT SOURCE FILES ===
      $contextDump
      """.trimIndent()

    return executeAndParse(
      apiKey = apiKey,
      modelId = buildModel.id,
      role = GeminiModelRole.BUILD_CODING,
      systemPrompt = systemPrompt,
      userPrompt = prompt,
      projectFiles = project.files,
    )
  }

  private suspend fun executeAndParse(
    apiKey: String,
    modelId: String,
    role: GeminiModelRole,
    systemPrompt: String,
    userPrompt: String,
    projectFiles: List<ProjectFile>,
  ): Result<AiCodingResult> {
    return when (
      val res =
        geminiClient.generateContent(
          apiKey = apiKey,
          modelId = modelId,
          systemInstruction = systemPrompt,
          userPrompt = userPrompt,
        )
    ) {
      is GeminiGenerationResult.Failure -> Result.failure(IllegalStateException(res.message))
      is GeminiGenerationResult.Success -> {
        val parsed = parseAiResponse(res.text, projectFiles)
        Result.success(
          AiCodingResult(
            modelUsed = modelId,
            roleUsed = role,
            explanationMarkdown = parsed.first,
            proposedChanges = parsed.second,
            promptTokens = res.promptTokens,
            outputTokens = res.outputTokens,
          ),
        )
      }
    }
  }

  private fun parseAiResponse(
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
          val summary = item.optString("summary", "Update $path")
          if (path.isNotBlank() && content.isNotBlank()) {
            proposals.add(
              ProposedFileChange(
                relativePath = path,
                originalContent = existingMap[path]?.content,
                proposedContent = content,
                summary = summary,
              ),
            )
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
      project.files.sortedByDescending {
        when {
          it.relativePath == activeFilePath -> 3
          it.relativePath.endsWith(".java") -> 2
          it.relativePath.endsWith("AndroidManifest.xml") || it.relativePath.endsWith(".gradle") -> 1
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
