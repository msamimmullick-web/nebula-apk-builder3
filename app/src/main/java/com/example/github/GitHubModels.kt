package com.example.github

enum class StageState {
  IDLE,
  IN_PROGRESS,
  COMPLETED,
  FAILED,
  SKIPPED,
}

enum class ErrorCategory(val label: String) {
  GRADLE("Gradle"),
  KOTLIN("Kotlin"),
  JAVA("Java"),
  XML("Resource / XML"),
  DEPENDENCY("Dependency"),
  SDK("Android SDK"),
  GITHUB_ACTIONS("GitHub Actions"),
  APK_PACKAGING("APK Packaging"),
  SIGNING("Signing"),
  API("AI / API"),
  NETWORK("Network"),
  OTHER("Build Error"),
}

data class CodeSnippetLine(
  val lineNumber: Int,
  val content: String,
  val isErrorLine: Boolean,
)

data class ParsedBuildError(
  val id: String,
  val category: ErrorCategory,
  val title: String,
  val message: String,
  val filePath: String? = null,
  val lineNumber: Int? = null,
  val columnNumber: Int? = null,
  val stageName: String = "",
  val timestamp: String = "",
  val fullDetail: String = "",
)

data class GitHubRepoSummary(
  val fullName: String,
  val owner: String,
  val name: String,
  val defaultBranch: String,
  val isPrivate: Boolean,
  val htmlUrl: String,
)

data class BuildMonitorStages(
  val uploadStatus: StageState = StageState.IDLE,
  val workflowStatus: StageState = StageState.IDLE,
  val dependencyInstallation: StageState = StageState.IDLE,
  val javaCompilation: StageState = StageState.IDLE,
  val resourceProcessing: StageState = StageState.IDLE,
  val apkGeneration: StageState = StageState.IDLE,
  val artifactUpload: StageState = StageState.IDLE,
  val buildCompletion: StageState = StageState.IDLE,
  val rawWorkflowStatus: String = "idle",
  val rawConclusion: String = "",
  val activeStepName: String = "",
  val sdkInstallState: StageState = StageState.IDLE,
) {
  val completedStagesCount: Int
    get() =
      listOf(
        uploadStatus,
        workflowStatus,
        dependencyInstallation,
        javaCompilation,
        resourceProcessing,
        apkGeneration,
        artifactUpload,
        buildCompletion,
      ).count { it == StageState.COMPLETED }

  val progressFraction: Float
    get() = (completedStagesCount / 8f).coerceIn(0f, 1f)
}

data class GitHubArtifactInfo(
  val artifactId: Long,
  val name: String,
  val sizeInBytes: Long,
  val expired: Boolean,
  val webRunUrl: String,
)

data class GitHubWorkflowStep(
  val name: String,
  val status: String,
  val conclusion: String,
  val number: Int,
)

data class GitHubRunSnapshot(
  val runId: Long,
  val status: String,
  val conclusion: String,
  val htmlUrl: String,
  val steps: List<GitHubWorkflowStep>,
  val createdAtIso: String = "",
  val updatedAtIso: String = "",
)

data class BuildResultSummary(
  val historyId: Long,
  val runId: Long,
  val projectName: String,
  val packageName: String,
  val versionName: String,
  val succeeded: Boolean,
  val artifact: GitHubArtifactInfo?,
  val localApkFilePath: String?,
  val webRunUrl: String,
  val buildLogs: String,
  val buildType: String = "debug",
  val buildVariant: String = "debug",
  val githubRepoFullName: String = "",
  val workflowName: String = "android-build.yml",
  val startedAtMs: Long = 0L,
  val completedAtMs: Long = 0L,
  val durationMs: Long = 0L,
  val parsedErrors: List<ParsedBuildError> = emptyList(),
)
