package com.example.github

enum class StageState {
  IDLE,
  IN_PROGRESS,
  COMPLETED,
  FAILED,
  SKIPPED,
}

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
)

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
)
