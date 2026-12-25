package com.example.viewmodel

import com.example.ai.AiAutoDiscoveryResult
import com.example.ai.AiCodingAction
import com.example.ai.AiCodingResult
import com.example.ai.AiProjectBlueprint
import com.example.ai.DiscoveredAiModel
import com.example.ai.DiscoveredGeminiModel
import com.example.ai.ProposedFileChange
import com.example.ai.QuotaUsageSnapshot
import com.example.ai.VoiceOption
import com.example.github.BuildMonitorStages
import com.example.github.BuildResultSummary
import com.example.github.GitHubRepoSummary
import com.example.project.AndroidProject
import com.example.project.AndroidSdkPlatform
import com.example.project.ApkArchiveDetails
import com.example.project.CodeDiagnostic
import com.example.project.GradleDependencyEntry
import com.example.project.ManifestPermissionEntry
import com.example.project.ProjectDiagnosticItem
import com.example.project.ProjectFile
import com.example.project.ProjectHealthReport
import com.example.project.ProjectSearchHit
import com.example.project.ProjectSymbol
import com.example.project.SdkCatalogRepository
import com.example.security.AiProviderKind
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
  val isFetchingRepos: Boolean = false,
  val isCreatingRepo: Boolean = false,
  val availableRepos: List<GitHubRepoSummary> = emptyList(),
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
  // 2.0 Unified Auto-Discovery & Fallback
  val activeProvider: AiProviderKind = AiProviderKind.GOOGLE_GEMINI,
  val autoDiscoveredModels: List<DiscoveredAiModel> = emptyList(),
  val autoSelectedModel: DiscoveredAiModel? = null,
  val fallbackModels: List<DiscoveredAiModel> = emptyList(),
  val noFreeModelReason: String? = null,
  val lastDiscoveryResult: AiAutoDiscoveryResult? = null,
  val activeStatusLine: String = "",
  val manualModelOverrideId: String = "",
  val unavailableModelIds: Set<String> = emptySet(),
  val isUsingCachedModels: Boolean = false,
  val lastCacheUpdatedMs: Long = 0L,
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
  val downloadProgress: Float = 0f,
  val selectedBuildType: String = "debug",
  val buildStartedAtMs: Long = 0L,
)

data class AiAssistantState(
  val isRunning: Boolean = false,
  val isStreamingActive: Boolean = false,
  val streamingBuffer: String = "",
  val streamingFilePath: String? = null,
  val streamingStageLabel: String = "",
  val selectedAction: AiCodingAction = AiCodingAction.GENERATE_CODE,
  val lastResult: AiCodingResult? = null,
  val errorMessage: String? = null,
  val canUndoLastAiApply: Boolean = false,
)

data class ProjectInsightsState(
  val diagnostics: List<ProjectDiagnosticItem> = emptyList(),
  val healthReport: ProjectHealthReport? = null,
  val dependencies: List<GradleDependencyEntry> = emptyList(),
  val permissions: List<ManifestPermissionEntry> = emptyList(),
  val symbols: List<ProjectSymbol> = emptyList(),
  val projectSearchHits: List<ProjectSearchHit> = emptyList(),
  val projectSearchQuery: String = "",
  val recentFilePaths: List<String> = emptyList(),
  val inspectedApk: ApkArchiveDetails? = null,
)

data class SdkCatalogState(
  val platforms: List<AndroidSdkPlatform> = SdkCatalogRepository.baselineSdkCatalog(),
  val isRefreshing: Boolean = false,
  val lastUpdatedNotice: String = "Offline SDK baseline loaded (API 21–37)",
)

data class AiProjectDraftState(
  val isGenerating: Boolean = false,
  val statusMessage: String = "",
  val errorMessage: String? = null,
  val blueprint: AiProjectBlueprint? = null,
)

data class ProjectUploadState(
  val isUploading: Boolean = false,
  val progress: Float = 0f,
  val processedFiles: Int = 0,
  val totalFiles: Int = 0,
  val processedBytes: Long = 0L,
  val totalBytes: Long = 0L,
  val currentFileName: String = "",
  val stageLabel: String = "",
  val sourceLabel: String = "",
  val isCompleted: Boolean = false,
  val importedProject: AndroidProject? = null,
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
  val insightsState: ProjectInsightsState = ProjectInsightsState(),
  val sdkCatalogState: SdkCatalogState = SdkCatalogState(),
  val aiProjectDraftState: AiProjectDraftState = AiProjectDraftState(),
  val uploadState: ProjectUploadState = ProjectUploadState(),
  val lastUploadedProjectId: String? = null,
  val voiceAvailableVoices: List<VoiceOption> = emptyList(),
  val isVoiceSpeaking: Boolean = false,
  val lastPreAiFilesSnapshot: List<ProjectFile>? = null,
  val pendingNotificationRoute: String? = null,
  val snackbarMessage: String? = null,
) {
  val activeTab: EditorTabState?
    get() = openTabs.firstOrNull { it.relativePath == activeTabPath } ?: openTabs.firstOrNull()
}
