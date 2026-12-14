package com.example.viewmodel

import com.example.ai.AiCodingAction
import com.example.ai.AiCodingResult
import com.example.ai.DiscoveredGeminiModel
import com.example.ai.ProposedFileChange
import com.example.ai.QuotaUsageSnapshot
import com.example.project.AndroidProject
import com.example.project.CodeDiagnostic
import com.example.github.BuildMonitorStages
import com.example.github.BuildResultSummary
import com.example.security.ConfigDiscoveryResult

data class EditorTabState(
  val relativePath: String,
  val content: String,
  val isDirty: Boolean = false,
  val undoStack: List<String> = emptyList(),
  val redoStack: List<String> = emptyList(),
  val diagnostics: List<CodeDiagnostic> = emptyList(),
)

data class ChangeConfigDraft(
  val accessToken: String = "",
  val repositoryUri: String = "",
  val storageUri: String = "",
  val workflowUri: String = "android-build.yml",
  val owner: String = "",
  val repoName: String = "",
  val branchName: String = "main",
  val isTestingConnection: Boolean = false,
  val isValidatingRepo: Boolean = false,
  val isValidatingWorkflow: Boolean = false,
  val isSaving: Boolean = false,
  val connectionValid: Boolean = false,
  val connectionMessage: String? = null,
  val repoValid: Boolean = false,
  val repoMessage: String? = null,
  val workflowValid: Boolean = false,
  val workflowMessage: String? = null,
  val errorMessage: String? = null,
)

data class GeminiSetupState(
  val isTesting: Boolean = false,
  val isRefreshingModels: Boolean = false,
  val connectionMessage: String? = null,
  val isError: Boolean = false,
  val discoveredModels: List<DiscoveredGeminiModel> = emptyList(),
  val quotaSnapshot: QuotaUsageSnapshot = QuotaUsageSnapshot(),
)

data class BuildWorkflowState(
  val isBuilding: Boolean = false,
  val isAnalyzingFailure: Boolean = false,
  val statusBanner: String = "Ready to build via GitHub Actions",
  val errorMessage: String? = null,
  val stages: BuildMonitorStages = BuildMonitorStages(),
  val latestResult: BuildResultSummary? = null,
  val pendingBuildFixes: List<ProposedFileChange> = emptyList(),
  val pendingBuildFixExplanation: String = "",
  val pendingPreBuildPrep: List<ProposedFileChange> = emptyList(),
  val pendingPreBuildExplanation: String = "",
  val isDownloadingArtifactId: Long? = null,
)

data class AiAssistantState(
  val isRunning: Boolean = false,
  val selectedAction: AiCodingAction = AiCodingAction.GENERATE_CODE,
  val lastResult: AiCodingResult? = null,
  val errorMessage: String? = null,
)

data class IdeUiState(
  val activeProject: AndroidProject? = null,
  val openTabs: List<EditorTabState> = emptyList(),
  val activeTabPath: String? = null,
  val isFileExplorerOpen: Boolean = false,
  val showFindReplaceBar: Boolean = false,
  val searchQuery: String = "",
  val replaceQuery: String = "",
  val projectSearchQuery: String = "",
  val showFirstLaunchGeminiDialog: Boolean = false,
  val showChangeConfigSheet: Boolean = false,
  val configDiscoveryResult: ConfigDiscoveryResult? = null,
  val changeConfigDraft: ChangeConfigDraft = ChangeConfigDraft(),
  val geminiState: GeminiSetupState = GeminiSetupState(),
  val buildState: BuildWorkflowState = BuildWorkflowState(),
  val aiState: AiAssistantState = AiAssistantState(),
  val snackbarMessage: String? = null,
) {
  val activeTab: EditorTabState?
    get() = openTabs.firstOrNull { it.relativePath == activeTabPath } ?: openTabs.firstOrNull()
}
