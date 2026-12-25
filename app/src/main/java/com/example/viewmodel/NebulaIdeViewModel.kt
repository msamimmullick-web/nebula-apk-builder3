package com.example.viewmodel

import android.app.Application
import android.net.Uri
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiCodingAction
import com.example.ai.AiProviderClient
import com.example.ai.AiVoiceManager
import com.example.ai.ChangeKind
import com.example.ai.DiscoveredAiModel
import com.example.ai.DiscoveredGeminiModel
import com.example.ai.GeminiApiClient
import com.example.ai.GeminiCodingEngine
import com.example.ai.GeminiDiscoveryResult
import com.example.ai.GeminiGenerationResult
import com.example.ai.ModelTierStatus
import com.example.ai.ProposedFileChange
import com.example.data.db.BuildHistoryEntity
import com.example.data.db.BuildPresetEntity
import com.example.data.db.CodeSnippetEntity
import com.example.data.db.NebulaDatabase
import com.example.data.db.ProjectBackupEntity
import com.example.data.prefs.AppThemeMode
import com.example.data.prefs.EditorFontOption
import com.example.data.prefs.IdePreferences
import com.example.data.prefs.IdePreferencesRepository
import com.example.data.prefs.NeonAccentTheme
import com.example.data.prefs.SyntaxThemePreset
import com.example.github.BuildLogParser
import com.example.github.BuildMonitorStages
import com.example.github.BuildNotificationHelper
import com.example.github.BuildResultSummary
import com.example.github.GitHubApiClient
import com.example.github.GitHubValidationResult
import com.example.github.StageState
import com.example.network.NetworkHealthHelper
import com.example.project.AndroidProject
import com.example.project.FileLanguage
import com.example.project.GeneratedIconResources
import com.example.project.LauncherIconGenerator
import com.example.project.ProgrammingLanguage
import com.example.project.ProjectCreationConfig
import com.example.project.ProjectFile
import com.example.project.ProjectInsightsEngine
import com.example.project.ProjectMode
import com.example.project.ProjectRepository
import com.example.project.ProjectScaffolder
import com.example.project.ProjectSummary
import com.example.project.SafStorageSyncHelper
import com.example.project.SdkCatalogRepository
import com.example.project.SmartProjectImporter
import com.example.security.AiProviderKind
import com.example.security.ConfigSource
import com.example.security.GitHubConfig
import com.example.security.GitHubPublicStatus
import com.example.security.ReleaseSigningConfig
import com.example.security.SecureVaultRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

class NebulaIdeViewModel(application: Application) : AndroidViewModel(application) {

  private val vault = SecureVaultRepository(application)
  private val prefsRepo = IdePreferencesRepository(application)
  private val projectRepo = ProjectRepository(application)
  private val db = NebulaDatabase.getInstance(application)
  private val buildHistoryDao = db.buildHistoryDao()
  private val ideV2Dao = db.ideV2Dao()
  private val geminiClient = GeminiApiClient()
  private val aiProviderClient = AiProviderClient()
  private val geminiEngine = GeminiCodingEngine(geminiClient, aiProviderClient)
  private val githubClient = GitHubApiClient()
  private val sdkCatalogRepo = SdkCatalogRepository()
  private val voiceManager = AiVoiceManager(application)

  private val _uiState = MutableStateFlow(IdeUiState())
  val uiState: StateFlow<IdeUiState> = _uiState.asStateFlow()

  val preferences: StateFlow<IdePreferences> =
    prefsRepo.preferencesFlow.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5000),
      initialValue = IdePreferences(),
    )

  val projects: StateFlow<List<ProjectSummary>> = projectRepo.projects

  val buildHistory: StateFlow<List<BuildHistoryEntity>> =
    buildHistoryDao.observeAllBuilds().stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5000),
      initialValue = emptyList(),
    )

  val projectBackups: StateFlow<List<ProjectBackupEntity>> =
    ideV2Dao.observeAllBackups().stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5000),
      initialValue = emptyList(),
    )

  val codeSnippets: StateFlow<List<CodeSnippetEntity>> =
    ideV2Dao.observeAllSnippets().stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5000),
      initialValue = emptyList(),
    )

  val buildPresets: StateFlow<List<BuildPresetEntity>> =
    ideV2Dao.observeAllPresets().stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5000),
      initialValue = emptyList(),
    )

  val githubStatus: StateFlow<GitHubPublicStatus> = vault.githubStatus
  val hasGeminiKey: StateFlow<Boolean> = vault.hasGeminiKey
  val configuredAiProviders: StateFlow<Set<AiProviderKind>> = vault.configuredAiProviders
  val hasReleaseSigning: StateFlow<Boolean> = vault.hasReleaseSigning
  val discoveryNotice: StateFlow<String?> = vault.discoveryNotice

  private var buildMonitorJob: Job? = null
  private var aiCodingJob: Job? = null
  private var autoSaveJob: Job? = null
  private var diagnosticsJob: Job? = null
  private var insightsJob: Job? = null

  init {
    bootstrapApp()
    observeVoiceState()
    startAutoSaveLoop()
  }

  override fun onCleared() {
    super.onCleared()
    voiceManager.shutdown()
  }

  private fun observeVoiceState() {
    viewModelScope.launch {
      voiceManager.availableVoices.collect { voices ->
        _uiState.update { it.copy(voiceAvailableVoices = voices) }
      }
    }
    viewModelScope.launch {
      voiceManager.isSpeaking.collect { speaking ->
        _uiState.update { it.copy(isVoiceSpeaking = speaking) }
      }
    }
  }

  private fun startAutoSaveLoop() {
    autoSaveJob?.cancel()
    autoSaveJob =
      viewModelScope.launch {
        while (true) {
          val prefs = prefsRepo.preferencesFlow.first()
          delay((prefs.autoSaveIntervalSeconds.coerceIn(5, 120) * 1000L))
          if (prefs.autoSaveEnabled && _uiState.value.openTabs.any { it.isDirty }) {
            saveActiveProjectIfDirty()
          }
        }
      }
  }

  private fun bootstrapApp() {
    viewModelScope.launch {
      // Seed built-in snippets & build presets once cleanly
      if (ideV2Dao.countSnippets() == 0) {
        ideV2Dao.insertSnippets(ProjectInsightsEngine.defaultSnippets())
      }
      if (ideV2Dao.countPresets() == 0) {
        ideV2Dao.insertPresets(ProjectInsightsEngine.defaultPresets())
      }

      val discovery = vault.discoverAndMigrateExistingConfig()
      _uiState.update { it.copy(configDiscoveryResult = discovery) }

      projectRepo.refreshProjectList()
      val prefs = prefsRepo.preferencesFlow.first()
      val summaries = projectRepo.projects.value
      val targetId =
        prefs.activeProjectId.takeIf { id -> summaries.any { it.id == id } }
          ?: summaries.firstOrNull()?.id

      val workspaceUri = prefs.externalWorkspaceTreeUri.ifBlank { null }
      val loadedProject =
        if (targetId != null) {
          projectRepo.openProject(targetId, workspaceTreeUri = workspaceUri)
        } else {
          projectRepo.createProject(
            config =
              ProjectCreationConfig(
                name = "HelloNebula",
                packageName = "com.nebula.hello",
                applicationId = "com.nebula.hello",
                mode = ProjectMode.FULL_PROJECT,
              ),
            workspaceTreeUri = workspaceUri,
          )
        }
      loadedProject?.let { openProjectInEditor(it) }

      // Auto-discover AI models (using 24h cache when valid) if any API key is saved
      val savedKeys = vault.getAllAiProviderKeys()
      if (savedKeys.isNotEmpty()) {
        val (provider, key) = savedKeys.entries.first()
        discoverAiProviderModelsInternal(key, provider, bypassCache = false)
      }

      // Refresh Android SDK catalog quietly in background
      refreshSdkCatalog()
    }
  }

  // region Navigation & Notices
  fun consumePendingNotificationRoute(route: String?) {
    if (!route.isNullOrBlank()) {
      _uiState.update { it.copy(pendingNotificationRoute = route) }
    }
  }

  fun clearPendingNotificationRoute() {
    _uiState.update { it.copy(pendingNotificationRoute = null) }
  }

  fun showMessage(msg: String) {
    _uiState.update { it.copy(snackbarMessage = msg) }
  }

  fun clearMessage() {
    _uiState.update { it.copy(snackbarMessage = null) }
  }

  fun dismissDiscoveryNotice() {
    vault.dismissDiscoveryNotice()
  }

  fun dismissFirstLaunchGeminiDialog() {
    viewModelScope.launch {
      prefsRepo.dismissFirstLaunchGeminiPrompt()
      _uiState.update { it.copy(showFirstLaunchGeminiDialog = false) }
    }
  }

  fun reopenGeminiSetupDialog() {
    _uiState.update { it.copy(showFirstLaunchGeminiDialog = true) }
  }
  // endregion

  // region Dynamic Android SDK Catalog
  fun refreshSdkCatalog() {
    viewModelScope.launch {
      _uiState.update {
        it.copy(sdkCatalogState = it.sdkCatalogState.copy(isRefreshing = true))
      }
      val res = sdkCatalogRepo.fetchAvailableSdkCatalog()
      _uiState.update { state ->
        res.fold(
          onSuccess = { list ->
            state.copy(
              sdkCatalogState =
                SdkCatalogState(
                  platforms = list,
                  isRefreshing = false,
                  lastUpdatedNotice = "Synced ${list.size} Android SDK platforms from repository2-1.xml",
                ),
            )
          },
          onFailure = {
            state.copy(
              sdkCatalogState =
                state.sdkCatalogState.copy(
                  isRefreshing = false,
                  lastUpdatedNotice = "Offline SDK baseline loaded (API 21–36); GitHub Actions installs any missing target SDK automatically.",
                ),
            )
          },
        )
      }
    }
  }
  // endregion

  // region Project Management, Templates, Icon Apply & Backups
  fun createNewProject(name: String, packageName: String, mode: ProjectMode) {
    createConfiguredProject(
      config =
        ProjectCreationConfig(
          name = name,
          packageName = packageName,
          applicationId = packageName,
          mode = mode,
        ),
      iconResources = null,
    )
  }

  fun createConfiguredProject(
    config: ProjectCreationConfig,
    iconResources: GeneratedIconResources?,
  ) {
    viewModelScope.launch {
      saveActiveProjectIfDirty()
      val workspaceUri = preferences.value.externalWorkspaceTreeUri.ifBlank { null }
      val created = projectRepo.createProject(config, iconResources, workspaceTreeUri = workspaceUri)
      openProjectInEditor(created)
      showMessage(
        "Created ${created.name} (${created.programmingLanguage.label}, Compile ${created.compileSdk}, Folder ${created.folderName})",
      )
    }
  }

  fun applyIconToActiveProject(iconResources: GeneratedIconResources) {
    viewModelScope.launch {
      val current = _uiState.value.activeProject ?: return@launch
      val updated = withContext(Dispatchers.Default) { projectRepo.applyIconToProject(current, iconResources) }
      projectRepo.saveProject(updated, preferences.value.externalWorkspaceTreeUri.ifBlank { null })
      _uiState.update { it.copy(activeProject = updated) }
      refreshInsights(updated)
      showMessage("Updated launcher & adaptive mipmap icons for ${updated.name}")
    }
  }

  fun openProject(projectId: String) {
    viewModelScope.launch {
      saveActiveProjectIfDirty()
      val workspaceUri = preferences.value.externalWorkspaceTreeUri.ifBlank { null }
      val project = projectRepo.openProject(projectId, workspaceTreeUri = workspaceUri) ?: return@launch
      openProjectInEditor(project)
      showMessage("Opened ${project.name}")
    }
  }

  private suspend fun openProjectInEditor(project: AndroidProject) {
    prefsRepo.setActiveProjectId(project.id)
    val defaultFile =
      project.files.firstOrNull {
        it.relativePath.endsWith("MainActivity.kt") || it.relativePath.endsWith("MainActivity.java")
      } ?: project.files.firstOrNull { !it.isBinary }
    val tabs =
      if (defaultFile != null) {
        val initialDiags = withContext(Dispatchers.Default) { ProjectScaffolder.analyzeFile(defaultFile) }
        listOf(
          EditorTabState(
            relativePath = defaultFile.relativePath,
            content = defaultFile.content,
            diagnostics = initialDiags,
          ),
        )
      } else {
        emptyList()
      }
    _uiState.update {
      it.copy(
        activeProject = project,
        openTabs = tabs,
        activeTabPath = defaultFile?.relativePath,
        lastPreAiFilesSnapshot = null,
        aiState = it.aiState.copy(canUndoLastAiApply = false),
      )
    }
    refreshInsights(project)
  }

  private fun refreshInsights(project: AndroidProject) {
    insightsJob?.cancel()
    insightsJob =
      viewModelScope.launch(Dispatchers.Default) {
        val diags = ProjectInsightsEngine.runLiveDiagnostics(project)
        val health = ProjectInsightsEngine.computeHealthReport(project, precomputedDiagnostics = diags)
        val deps = ProjectInsightsEngine.inspectDependencies(project)
        val perms = ProjectInsightsEngine.inspectManifestPermissions(project)
        val symbols = ProjectInsightsEngine.extractProjectSymbols(project)
        val query = _uiState.value.insightsState.projectSearchQuery
        val hits =
          if (query.isNotBlank()) ProjectInsightsEngine.searchAcrossProject(project, query)
          else emptyList()
        _uiState.update { state ->
          if (state.activeProject?.id != project.id) return@update state
          state.copy(
            insightsState =
              state.insightsState.copy(
                diagnostics = diags,
                healthReport = health,
                dependencies = deps,
                permissions = perms,
                symbols = symbols,
                projectSearchHits = hits,
              ),
          )
        }
      }
  }

  fun saveActiveProject() {
    viewModelScope.launch {
      val saved = saveActiveProjectIfDirty()
      if (saved) showMessage("Project saved & synced to phone folder")
    }
  }

  private suspend fun saveActiveProjectIfDirty(): Boolean {
    val current = _uiState.value.activeProject ?: return false
    val updatedProject =
      withContext(Dispatchers.Default) {
        val tabsMap = _uiState.value.openTabs.associateBy { it.relativePath }
        val updatedFiles =
          current.files.map { f ->
            tabsMap[f.relativePath]?.let { tab ->
              if (f.isBinary) f else f.copy(content = tab.content)
            } ?: f
          }
        var proj = current.copy(files = updatedFiles)
        if (proj.mode == ProjectMode.SINGLE_JAVA) {
          proj = ProjectScaffolder.ensureSingleJavaSupportFiles(proj)
        }
        proj
      }
    projectRepo.saveProject(updatedProject, preferences.value.externalWorkspaceTreeUri.ifBlank { null })
    _uiState.update { state ->
      state.copy(
        activeProject = updatedProject,
        openTabs = state.openTabs.map { it.copy(isDirty = false) },
      )
    }
    refreshInsights(updatedProject)
    return true
  }

  fun syncActiveProjectWithStorage() {
    viewModelScope.launch {
      saveActiveProjectIfDirty()
      val current = _uiState.value.activeProject ?: return@launch
      val workspaceUri = preferences.value.externalWorkspaceTreeUri.ifBlank { null }
      val syncRes = projectRepo.syncProjectWithExternalStorage(current, workspaceTreeUri = workspaceUri)
      val synced = syncRes.project
      val updatedMap = synced.files.associateBy { it.relativePath }
      val refreshedTabs =
        withContext(Dispatchers.Default) {
          _uiState.value.openTabs.map { tab ->
            val diskFile = updatedMap[tab.relativePath]
            if (diskFile != null && !diskFile.isBinary && diskFile.content != tab.content) {
              tab.copy(
                content = diskFile.content,
                isDirty = false,
                diagnostics = ProjectScaffolder.analyzeFile(diskFile),
              )
            } else {
              tab.copy(isDirty = false)
            }
          }
        }
      _uiState.update {
        it.copy(
          activeProject = synced,
          openTabs = refreshedTabs,
        )
      }
      refreshInsights(synced)
      showMessage(
        if (syncRes.totalSynced > 0) "Synced ${syncRes.totalSynced} external file change(s) from ${synced.folderName}"
        else "Folder synced (${synced.folderName})",
      )
    }
  }

  fun updateActiveProjectSdks(minSdk: Int, compileSdk: Int, targetSdk: Int) {
    viewModelScope.launch {
      saveActiveProjectIfDirty()
      val current = _uiState.value.activeProject ?: return@launch
      val updated =
        withContext(Dispatchers.Default) {
          ProjectScaffolder.updateProjectGradleSdks(
            project = current,
            minSdk = minSdk,
            compileSdk = compileSdk,
            targetSdk = targetSdk,
          )
        }
      projectRepo.saveProject(updated, preferences.value.externalWorkspaceTreeUri.ifBlank { null })
      val fileMap = updated.files.associateBy { it.relativePath }
      _uiState.update { state ->
        state.copy(
          activeProject = updated,
          openTabs =
            state.openTabs.map { tab ->
              val updatedFile = fileMap[tab.relativePath]
              if (updatedFile != null && tab.content != updatedFile.content) {
                tab.copy(content = updatedFile.content, isDirty = false)
              } else {
                tab
              }
            },
        )
      }
      refreshInsights(updated)
      showMessage("Updated SDKs: Compile $compileSdk, Target $targetSdk, Min $minSdk")
    }
  }

  fun renameProject(projectId: String, newName: String) {
    viewModelScope.launch {
      val renamed = projectRepo.renameProject(projectId, newName) ?: return@launch
      if (_uiState.value.activeProject?.id == projectId) {
        _uiState.update { it.copy(activeProject = renamed) }
      }
      showMessage("Renamed to ${renamed.name}")
    }
  }

  fun duplicateProject(projectId: String) {
    viewModelScope.launch {
      val dup = projectRepo.duplicateProject(projectId) ?: return@launch
      showMessage("Duplicated as ${dup.name}")
    }
  }

  fun deleteProject(projectId: String) {
    viewModelScope.launch {
      val workspaceUri = preferences.value.externalWorkspaceTreeUri.ifBlank { null }
      projectRepo.deleteProject(projectId, workspaceTreeUri = workspaceUri)
      if (_uiState.value.activeProject?.id == projectId) {
        val next = projectRepo.projects.value.firstOrNull()
        if (next != null) {
          projectRepo.openProject(next.id, workspaceTreeUri = workspaceUri)?.let { openProjectInEditor(it) }
        } else {
          val fallback =
            projectRepo.createProject(
              ProjectCreationConfig(
                name = "HelloNebula",
                packageName = "com.nebula.hello",
                applicationId = "com.nebula.hello",
                mode = ProjectMode.FULL_PROJECT,
              ),
              workspaceTreeUri = workspaceUri,
            )
          openProjectInEditor(fallback)
        }
      }
      showMessage("Project deleted")
    }
  }

  fun createManualProjectBackup(label: String = "manual") {
    viewModelScope.launch {
      saveActiveProjectIfDirty()
      val project = _uiState.value.activeProject ?: return@launch
      val zip = projectRepo.createProjectBackupZip(project, label)
      ideV2Dao.insertBackup(
        ProjectBackupEntity(
          projectId = project.id,
          projectName = project.name,
          label = label,
          backupZipPath = zip.absolutePath,
          fileCount = project.files.size,
          sizeBytes = zip.length(),
          isAutoBackup = false,
        ),
      )
      showMessage("Backup saved (${project.files.size} files)")
    }
  }

  fun restoreProjectBackup(backup: ProjectBackupEntity) {
    viewModelScope.launch {
      val res = projectRepo.restoreProjectFromBackupZip(backup.projectId, File(backup.backupZipPath))
      res.onSuccess { restored ->
        openProjectInEditor(restored)
        showMessage("Restored backup: ${backup.label}")
      }.onFailure { err ->
        showMessage("Restore failed: ${err.message}")
      }
    }
  }

  fun importProjectZip(projectName: String, inputStream: InputStream) {
    viewModelScope.launch {
      val res = projectRepo.importProjectFromZip(projectName, inputStream)
      res.onSuccess { imported ->
        openProjectInEditor(imported)
        _uiState.update { it.copy(lastUploadedProjectId = imported.id) }
        showMessage("Imported ${imported.name} (${imported.files.size} files)")
      }.onFailure { err ->
        showMessage("Import failed: ${err.message}")
      }
    }
  }

  fun uploadProjectFromZipUri(uri: Uri) {
    viewModelScope.launch {
      saveActiveProjectIfDirty()
      val context = getApplication<Application>()
      val displayName =
        withContext(Dispatchers.IO) {
          SafStorageSyncHelper.resolveDisplayNameFromUri(context, uri, "UploadedApp.zip")
        }
      val totalBytes =
        withContext(Dispatchers.IO) {
          SafStorageSyncHelper.resolveFileSizeFromUri(context, uri)
        }
      val cleanProjectTitle = displayName.removeSuffix(".zip").ifBlank { "UploadedApp" }
      startUploadFlow(sourceLabel = "ZIP Archive • $displayName") { onProgress ->
        val stream =
          withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri) }
            ?: return@startUploadFlow Result.failure(IllegalStateException("Could not open selected ZIP file."))
        stream.use { inp ->
          projectRepo.importProjectFromZipWithProgress(
            projectName = cleanProjectTitle,
            inputStream = inp,
            estimatedTotalBytes = totalBytes,
            workspaceTreeUri = preferences.value.externalWorkspaceTreeUri.ifBlank { null },
            onProgress = onProgress,
          )
        }
      }
    }
  }

  fun uploadProjectFromFolderUri(treeUri: Uri) {
    viewModelScope.launch {
      saveActiveProjectIfDirty()
      val folderName =
        treeUri.lastPathSegment
          ?.substringAfterLast(':')
          ?.substringAfterLast('/')
          ?.ifBlank { "UploadedFolderApp" }
          ?: "UploadedFolderApp"
      startUploadFlow(sourceLabel = "My Files Folder • $folderName") { onProgress ->
        projectRepo.importProjectFromSafFolder(
          treeUri = treeUri,
          folderDisplayName = folderName,
          workspaceTreeUri = preferences.value.externalWorkspaceTreeUri.ifBlank { null },
          onProgress = onProgress,
        )
      }
    }
  }

  fun uploadSourceFilesFromUris(uris: List<Uri>) {
    if (uris.isEmpty()) return
    viewModelScope.launch {
      saveActiveProjectIfDirty()
      startUploadFlow(sourceLabel = "${uris.size} Selected Source File(s)") { onProgress ->
        projectRepo.importProjectFromSourceUris(
          uris = uris,
          workspaceTreeUri = preferences.value.externalWorkspaceTreeUri.ifBlank { null },
          onProgress = onProgress,
        )
      }
    }
  }

  private suspend fun startUploadFlow(
    sourceLabel: String,
    block: suspend (onProgress: (ProjectRepository.UploadProgressUpdate) -> Unit) -> Result<AndroidProject>,
  ) {
    _uiState.update {
      it.copy(
        uploadState =
          ProjectUploadState(
            isUploading = true,
            progress = 0.05f,
            stageLabel = "Preparing upload from My Files...",
            sourceLabel = sourceLabel,
          ),
      )
    }
    var lastBytes = 0L
    val result =
      block { update ->
        lastBytes = update.processedBytes.coerceAtLeast(lastBytes)
        _uiState.update {
          it.copy(
            uploadState =
              it.uploadState.copy(
                isUploading = true,
                progress = update.progress,
                processedFiles = update.processedFiles,
                totalFiles = update.totalFiles,
                processedBytes = update.processedBytes,
                totalBytes = update.totalBytes,
                currentFileName = update.currentFileName,
                stageLabel = update.stageLabel,
                sourceLabel = sourceLabel,
                isCompleted = false,
                errorMessage = null,
              ),
          )
        }
      }
    result
      .onSuccess { imported ->
        openProjectInEditor(imported)
        _uiState.update { state ->
          state.copy(
            lastUploadedProjectId = imported.id,
            uploadState =
              ProjectUploadState(
                isUploading = false,
                progress = 1f,
                processedFiles = imported.files.size,
                totalFiles = imported.files.size,
                processedBytes = lastBytes,
                totalBytes = lastBytes,
                currentFileName = imported.name,
                stageLabel = "Done! Added to Projects list",
                sourceLabel = sourceLabel,
                isCompleted = true,
                importedProject = imported,
              ),
          )
        }
        if (preferences.value.buildNotificationsEnabled) {
          BuildNotificationHelper.notifyProjectUploadCompleted(
            context = getApplication(),
            projectName = imported.name,
            fileCount = imported.files.size,
            languageLabel = imported.programmingLanguage.label,
          )
        }
        showMessage("Uploaded ${imported.name} (${imported.files.size} files) to Projects list")
      }
      .onFailure { err ->
        _uiState.update {
          it.copy(
            uploadState =
              it.uploadState.copy(
                isUploading = false,
                isCompleted = false,
                errorMessage = err.message ?: "Upload failed.",
                stageLabel = "Upload failed",
              ),
          )
        }
        showMessage("Upload failed: ${err.message}")
      }
  }

  fun resetUploadState() {
    _uiState.update { it.copy(uploadState = ProjectUploadState()) }
  }

  fun addGsonDependencyToProject(
    projectId: String,
    includeRetrofitConverter: Boolean = false,
  ) {
    viewModelScope.launch {
      if (_uiState.value.activeProject?.id == projectId) {
        saveActiveProjectIfDirty()
      }
      val workspaceUri = preferences.value.externalWorkspaceTreeUri.ifBlank { null }
      val res = projectRepo.addGsonDependencyToProject(projectId, includeRetrofitConverter, workspaceUri)
      res.onSuccess { (updated, added) ->
        syncUpdatedProjectIntoUiStateIfActive(updated)
        showMessage(
          if (added) "Added Gson (com.google.code.gson:gson:2.11.0) to ${updated.name}"
          else "Gson dependency is already present in ${updated.name}",
        )
      }.onFailure { err ->
        showMessage("Failed to add Gson: ${err.message}")
      }
    }
  }

  fun addJsonFileToProject(
    projectId: String,
    fileName: String,
    jsonContent: String,
    placeInAssets: Boolean = true,
  ) {
    viewModelScope.launch {
      if (_uiState.value.activeProject?.id == projectId) {
        saveActiveProjectIfDirty()
      }
      val workspaceUri = preferences.value.externalWorkspaceTreeUri.ifBlank { null }
      val res = projectRepo.addJsonFileToProject(projectId, fileName, jsonContent, placeInAssets, workspaceUri)
      res.onSuccess { updated ->
        syncUpdatedProjectIntoUiStateIfActive(updated)
        val cleanName = if (fileName.lowercase().endsWith(".json")) fileName else "$fileName.json"
        showMessage("Added $cleanName into ${updated.name}")
      }.onFailure { err ->
        showMessage("Failed to add JSON file: ${err.message}")
      }
    }
  }

  fun importJsonUriToProject(
    projectId: String,
    uri: Uri,
    placeInAssets: Boolean = true,
  ) {
    viewModelScope.launch {
      val context = getApplication<Application>()
      val payload =
        withContext(Dispatchers.IO) {
          val name = SafStorageSyncHelper.resolveDisplayNameFromUri(context, uri, "config.json")
          val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
          if (text == null) null else name to text
        }
      if (payload == null) {
        showMessage("Could not read selected JSON file.")
        return@launch
      }
      addJsonFileToProject(
        projectId = projectId,
        fileName = payload.first,
        jsonContent = payload.second,
        placeInAssets = placeInAssets,
      )
    }
  }

  private fun syncUpdatedProjectIntoUiStateIfActive(updated: AndroidProject) {
    if (_uiState.value.activeProject?.id == updated.id) {
      val fileMap = updated.files.associateBy { it.relativePath }
      _uiState.update { state ->
        state.copy(
          activeProject = updated,
          openTabs =
            state.openTabs.map { tab ->
              val updatedFile = fileMap[tab.relativePath]
              if (updatedFile != null && !updatedFile.isBinary && updatedFile.content != tab.content) {
                tab.copy(
                  content = updatedFile.content,
                  isDirty = false,
                  diagnostics = ProjectScaffolder.analyzeFile(updatedFile),
                )
              } else {
                tab
              }
            },
        )
      }
      refreshInsights(updated)
    }
    if (_uiState.value.uploadState.importedProject?.id == updated.id) {
      _uiState.update { state ->
        state.copy(uploadState = state.uploadState.copy(importedProject = updated))
      }
    }
  }

  fun exportActiveProjectZip(outputStream: OutputStream) {
    viewModelScope.launch {
      saveActiveProjectIfDirty()
      val project = _uiState.value.activeProject ?: return@launch
      projectRepo.exportProjectAsZip(project, outputStream)
      showMessage("Exported ${project.name}.zip")
    }
  }

  fun updateProjectSearchQuery(query: String) {
    _uiState.update { it.copy(projectSearchQuery = query) }
  }

  fun searchInsideActiveProject(query: String) {
    val project = _uiState.value.activeProject ?: return
    viewModelScope.launch(Dispatchers.Default) {
      val hits = ProjectInsightsEngine.searchAcrossProject(project, query)
      _uiState.update {
        it.copy(
          insightsState =
            it.insightsState.copy(
              projectSearchQuery = query,
              projectSearchHits = hits,
            ),
        )
      }
    }
  }

  fun inspectDownloadedApk(apkFile: File) {
    viewModelScope.launch(Dispatchers.IO) {
      val details = ProjectInsightsEngine.inspectApkArchive(getApplication(), apkFile)
      _uiState.update {
        it.copy(insightsState = it.insightsState.copy(inspectedApk = details))
      }
    }
  }

  fun loadProjectIconPreview(projectId: String): ByteArray? =
    projectRepo.loadProjectIconPreviewBytes(projectId)
  // endregion

  // region Multi-File IDE Editor & File Operations
  fun toggleFileExplorer(open: Boolean? = null) {
    _uiState.update { it.copy(isFileExplorerOpen = open ?: !it.isFileExplorerOpen) }
  }

  fun openFileTab(relativePath: String) {
    val project = _uiState.value.activeProject ?: return
    val file = project.files.firstOrNull { it.relativePath == relativePath } ?: return
    val recent =
      (listOf(relativePath) + _uiState.value.insightsState.recentFilePaths)
        .distinct()
        .take(12)
    val existingTab = _uiState.value.openTabs.firstOrNull { it.relativePath == relativePath }
    if (existingTab != null) {
      _uiState.update {
        it.copy(
          activeTabPath = relativePath,
          isFileExplorerOpen = false,
          insightsState = it.insightsState.copy(recentFilePaths = recent),
        )
      }
      return
    }
    val newTab =
      EditorTabState(
        relativePath = file.relativePath,
        content = file.content,
        diagnostics = emptyList(),
      )
    _uiState.update {
      it.copy(
        openTabs = it.openTabs + newTab,
        activeTabPath = file.relativePath,
        isFileExplorerOpen = false,
        insightsState = it.insightsState.copy(recentFilePaths = recent),
      )
    }
    viewModelScope.launch(Dispatchers.Default) {
      val diags = ProjectScaffolder.analyzeFile(file)
      _uiState.update { state ->
        state.copy(
          openTabs =
            state.openTabs.map { t ->
              if (t.relativePath == file.relativePath) t.copy(diagnostics = diags) else t
            },
        )
      }
    }
  }

  fun closeFileTab(relativePath: String) {
    _uiState.update { state ->
      val remaining = state.openTabs.filterNot { it.relativePath == relativePath }
      val nextActive =
        if (state.activeTabPath == relativePath) remaining.lastOrNull()?.relativePath
        else state.activeTabPath
      state.copy(openTabs = remaining, activeTabPath = nextActive)
    }
  }

  fun updateActiveTabContent(newContent: String, recordUndo: Boolean = true) {
    val activePath = _uiState.value.activeTabPath ?: return
    val project = _uiState.value.activeProject ?: return
    val fileTemplate = project.files.firstOrNull { it.relativePath == activePath } ?: return
    if (fileTemplate.isBinary) return

    _uiState.update { state ->
      val updatedTabs =
        state.openTabs.map { tab ->
          if (tab.relativePath != activePath) {
            tab
          } else if (tab.content == newContent) {
            tab
          } else {
            val maxUndo = if (newContent.length > 40_000 || tab.content.length > 40_000) 10 else 50
            val nextUndo =
              if (recordUndo) (tab.undoStack + tab.content).takeLast(maxUndo) else tab.undoStack
            tab.copy(
              content = newContent,
              isDirty = true,
              undoStack = nextUndo,
              redoStack = if (recordUndo) emptyList() else tab.redoStack,
            )
          }
        }
      val updatedProject =
        project.copy(
          files =
            project.files.map {
              if (it.relativePath == activePath) it.copy(content = newContent) else it
            },
        )
      state.copy(openTabs = updatedTabs, activeProject = updatedProject)
    }

    diagnosticsJob?.cancel()
    diagnosticsJob =
      viewModelScope.launch(Dispatchers.Default) {
        delay(420L)
        val diags = ProjectScaffolder.analyzeFile(fileTemplate.copy(content = newContent))
        _uiState.update { state ->
          state.copy(
            openTabs =
              state.openTabs.map { t ->
                if (t.relativePath == activePath && t.content == newContent) t.copy(diagnostics = diags) else t
              },
          )
        }
      }
  }

  fun insertSnippetIntoActiveTab(snippetCode: String) {
    val active = _uiState.value.activeTab ?: return
    val separator = if (active.content.endsWith("\n")) "" else "\n"
    updateActiveTabContent(active.content + separator + snippetCode + "\n")
    showMessage("Inserted snippet into ${active.relativePath.substringAfterLast('/')}")
  }

  fun undoActiveTab() {
    val active = _uiState.value.activeTab ?: return
    if (active.undoStack.isEmpty()) return
    val previous = active.undoStack.last()
    val project = _uiState.value.activeProject ?: return
    val fileTemplate = project.files.firstOrNull { it.relativePath == active.relativePath } ?: return

    _uiState.update { state ->
      val maxUndo = if (previous.length > 60_000) 15 else 50
      val updatedTabs =
        state.openTabs.map { tab ->
          if (tab.relativePath != active.relativePath) {
            tab
          } else {
            tab.copy(
              content = previous,
              isDirty = true,
              undoStack = tab.undoStack.dropLast(1),
              redoStack = (tab.redoStack + tab.content).takeLast(maxUndo),
            )
          }
        }
      val updatedProject =
        project.copy(
          files =
            project.files.map {
              if (it.relativePath == active.relativePath) it.copy(content = previous) else it
            },
        )
      state.copy(openTabs = updatedTabs, activeProject = updatedProject)
    }
    diagnosticsJob?.cancel()
    diagnosticsJob =
      viewModelScope.launch(Dispatchers.Default) {
        val diags = ProjectScaffolder.analyzeFile(fileTemplate.copy(content = previous))
        _uiState.update { state ->
          state.copy(
            openTabs = state.openTabs.map { t -> if (t.relativePath == active.relativePath) t.copy(diagnostics = diags) else t },
          )
        }
      }
  }

  fun redoActiveTab() {
    val active = _uiState.value.activeTab ?: return
    if (active.redoStack.isEmpty()) return
    val next = active.redoStack.last()
    val project = _uiState.value.activeProject ?: return
    val fileTemplate = project.files.firstOrNull { it.relativePath == active.relativePath } ?: return

    _uiState.update { state ->
      val maxUndo = if (next.length > 60_000) 15 else 50
      val updatedTabs =
        state.openTabs.map { tab ->
          if (tab.relativePath != active.relativePath) {
            tab
          } else {
            tab.copy(
              content = next,
              isDirty = true,
              undoStack = (tab.undoStack + tab.content).takeLast(maxUndo),
              redoStack = tab.redoStack.dropLast(1),
            )
          }
        }
      val updatedProject =
        project.copy(
          files =
            project.files.map {
              if (it.relativePath == active.relativePath) it.copy(content = next) else it
            },
        )
      state.copy(openTabs = updatedTabs, activeProject = updatedProject)
    }
    diagnosticsJob?.cancel()
    diagnosticsJob =
      viewModelScope.launch(Dispatchers.Default) {
        val diags = ProjectScaffolder.analyzeFile(fileTemplate.copy(content = next))
        _uiState.update { state ->
          state.copy(
            openTabs = state.openTabs.map { t -> if (t.relativePath == active.relativePath) t.copy(diagnostics = diags) else t },
          )
        }
      }
  }

  fun formatActiveTab() {
    val active = _uiState.value.activeTab ?: return
    val file =
      _uiState.value.activeProject?.files?.firstOrNull { it.relativePath == active.relativePath }
        ?: return
    if (file.isBinary) return
    viewModelScope.launch {
      val formatted =
        withContext(Dispatchers.Default) {
          ProjectScaffolder.formatCode(active.content, file.language, preferences.value.tabSize)
        }
      updateActiveTabContent(formatted)
      showMessage("Formatted ${file.fileName}")
    }
  }

  fun toggleFindReplaceBar(show: Boolean? = null) {
    _uiState.update { it.copy(showFindReplaceBar = show ?: !it.showFindReplaceBar) }
  }

  fun updateFindReplaceQueries(search: String, replace: String) {
    _uiState.update { it.copy(searchQuery = search, replaceQuery = replace) }
  }

  fun replaceAllInActiveTab() {
    val active = _uiState.value.activeTab ?: return
    val query = _uiState.value.searchQuery
    if (query.isEmpty()) return
    val replaced = active.content.replace(query, _uiState.value.replaceQuery, ignoreCase = false)
    updateActiveTabContent(replaced)
    showMessage("Replaced occurrences of '$query'")
  }

  fun createProjectFile(relativePath: String, initialContent: String) {
    viewModelScope.launch {
      val project = _uiState.value.activeProject ?: return@launch
      val cleanPath = relativePath.trim().trimStart('/')
      if (cleanPath.isBlank() || cleanPath.contains("..")) {
        showMessage("Invalid file path")
        return@launch
      }
      if (project.files.any { it.relativePath == cleanPath }) {
        openFileTab(cleanPath)
        return@launch
      }
      val newFile = ProjectFile(relativePath = cleanPath, content = initialContent)
      val updated = project.copy(files = (project.files + newFile).sortedBy { it.relativePath })
      projectRepo.saveProject(updated)
      _uiState.update { it.copy(activeProject = updated) }
      refreshInsights(updated)
      openFileTab(cleanPath)
      showMessage("Created $cleanPath")
    }
  }

  fun importBinaryAssetToProject(relativePath: String, bytes: ByteArray) {
    viewModelScope.launch {
      val project = _uiState.value.activeProject ?: return@launch
      val cleanPath = relativePath.trim().trimStart('/')
      if (cleanPath.isBlank() || cleanPath.contains("..")) return@launch
      val newFile =
        ProjectFile(
          relativePath = cleanPath,
          content = "[Binary Asset: ${bytes.size} bytes]",
          isBinary = true,
          base64Content = Base64.encodeToString(bytes, Base64.NO_WRAP),
        )
      val updatedFiles = project.files.filterNot { it.relativePath == cleanPath } + newFile
      val updated = project.copy(files = updatedFiles.sortedBy { it.relativePath })
      projectRepo.saveProject(updated)
      _uiState.update { it.copy(activeProject = updated) }
      refreshInsights(updated)
      showMessage("Imported asset: $cleanPath")
    }
  }

  fun renameOrMoveProjectFile(oldPath: String, newPath: String) {
    viewModelScope.launch {
      val project = _uiState.value.activeProject ?: return@launch
      val cleanNew = newPath.trim().trimStart('/')
      if (cleanNew.isBlank() || cleanNew.contains("..") || oldPath == cleanNew) return@launch
      if (project.files.any { it.relativePath == cleanNew }) {
        showMessage("Target path already exists")
        return@launch
      }
      val updatedFiles =
        project.files
          .map { if (it.relativePath == oldPath) it.copy(relativePath = cleanNew) else it }
          .sortedBy { it.relativePath }
      val updated = project.copy(files = updatedFiles)
      projectRepo.saveProject(updated)
      _uiState.update { state ->
        state.copy(
          activeProject = updated,
          openTabs =
            state.openTabs.map { t ->
              if (t.relativePath == oldPath) t.copy(relativePath = cleanNew) else t
            },
          activeTabPath = if (state.activeTabPath == oldPath) cleanNew else state.activeTabPath,
        )
      }
      refreshInsights(updated)
      showMessage("Moved to $cleanNew")
    }
  }

  fun duplicateProjectFile(relativePath: String) {
    viewModelScope.launch {
      val project = _uiState.value.activeProject ?: return@launch
      val src = project.files.firstOrNull { it.relativePath == relativePath } ?: return@launch
      val dir = relativePath.substringBeforeLast('/', "")
      val baseName = src.fileName.substringBeforeLast('.')
      val ext = src.fileName.substringAfterLast('.', "")
      val newName = if (ext.isNotBlank()) "${baseName}_copy.$ext" else "${baseName}_copy"
      val newPath = if (dir.isNotBlank()) "$dir/$newName" else newName
      createProjectFile(newPath, src.content)
    }
  }

  fun deleteProjectFile(relativePath: String) {
    viewModelScope.launch {
      val project = _uiState.value.activeProject ?: return@launch
      if (project.mode == ProjectMode.SINGLE_JAVA &&
        (relativePath.endsWith("MainActivity.java") || relativePath.endsWith("MainActivity.kt"))
      ) {
        showMessage("MainActivity is required in Single File Mode")
        return@launch
      }
      val updated = project.copy(files = project.files.filterNot { it.relativePath == relativePath })
      projectRepo.saveProject(updated)
      closeFileTab(relativePath)
      _uiState.update { it.copy(activeProject = updated) }
      refreshInsights(updated)
      showMessage("Deleted $relativePath")
    }
  }

  fun saveCustomSnippet(title: String, language: String, category: String, code: String) {
    viewModelScope.launch {
      if (title.isBlank() || code.isBlank()) return@launch
      ideV2Dao.insertSnippet(
        CodeSnippetEntity(
          title = title.trim(),
          language = language,
          category = category,
          code = code,
          description = "User saved snippet",
          isBuiltIn = false,
        ),
      )
      showMessage("Saved snippet: $title")
    }
  }
  // endregion

  // region GitHub Configuration, Repository Selector & Repo Creation
  fun openChangeConfigurationSheet() {
    _uiState.update {
      it.copy(
        showChangeConfigSheet = true,
        changeConfigDraft = ChangeConfigDraft(),
      )
    }
  }

  fun closeChangeConfigurationSheet() {
    _uiState.update {
      it.copy(
        showChangeConfigSheet = false,
        changeConfigDraft = ChangeConfigDraft(),
      )
    }
  }

  fun updateChangeConfigDraft(transform: (ChangeConfigDraft) -> ChangeConfigDraft) {
    _uiState.update { state ->
      val updated = transform(state.changeConfigDraft)
      val parsed =
        if (updated.repositoryUri != state.changeConfigDraft.repositoryUri) {
          GitHubConfig.parseOwnerAndRepo(updated.repositoryUri)
        } else {
          null
        }
      val withParsed =
        if (parsed != null) {
          val resolvedBranch = updated.branchName.ifBlank { "main" }
          val normalizedRepoUrl = "https://github.com/${parsed.first}/${parsed.second}"
          updated.copy(
            owner = parsed.first,
            repoName = parsed.second,
            storageUri = "$normalizedRepoUrl/tree/$resolvedBranch",
            workflowUri = updated.workflowUri.ifBlank { "android-build.yml" },
          )
        } else {
          updated
        }
      state.copy(changeConfigDraft = withParsed.copy(errorMessage = null))
    }
  }

  fun fetchDraftRepositories() {
    val token = _uiState.value.changeConfigDraft.accessToken.trim()
    if (token.isBlank()) {
      showMessage("Enter a GitHub Access Token first")
      return
    }
    viewModelScope.launch {
      _uiState.update {
        it.copy(changeConfigDraft = it.changeConfigDraft.copy(isFetchingRepos = true))
      }
      val res = githubClient.listUserRepositories(token)
      res.onSuccess { repos ->
        _uiState.update {
          it.copy(
            changeConfigDraft =
              it.changeConfigDraft.copy(
                isFetchingRepos = false,
                availableRepos = repos,
                connectionValid = true,
                connectionMessage = "Loaded ${repos.size} repositories",
              ),
          )
        }
      }.onFailure { err ->
        _uiState.update {
          it.copy(
            changeConfigDraft =
              it.changeConfigDraft.copy(
                isFetchingRepos = false,
                errorMessage = enrichNetworkFailureMessage(err.message, "GitHub"),
              ),
          )
        }
      }
    }
  }

  fun createNewGitHubRepoFromDraft(repoName: String, isPrivate: Boolean) {
    val token = _uiState.value.changeConfigDraft.accessToken.trim()
    if (token.isBlank()) {
      showMessage("Enter a GitHub Access Token first")
      return
    }
    viewModelScope.launch {
      _uiState.update {
        it.copy(changeConfigDraft = it.changeConfigDraft.copy(isCreatingRepo = true, errorMessage = null))
      }
      val res = githubClient.createRepository(token, repoName, isPrivate)
      res.onSuccess { created ->
        _uiState.update {
          it.copy(
            changeConfigDraft =
              it.changeConfigDraft.copy(
                isCreatingRepo = false,
                repositoryUri = created.fullName,
                owner = created.owner,
                repoName = created.name,
                branchName = created.defaultBranch,
                storageUri = "${created.htmlUrl}/tree/${created.defaultBranch}",
                repoValid = true,
                repoMessage = "Created ${created.fullName}",
              ),
          )
        }
      }.onFailure { err ->
        _uiState.update {
          it.copy(
            changeConfigDraft =
              it.changeConfigDraft.copy(
                isCreatingRepo = false,
                errorMessage = err.message,
              ),
          )
        }
      }
    }
  }

  fun testDraftGitHubConnection() {
    val draft = _uiState.value.changeConfigDraft
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          changeConfigDraft =
            it.changeConfigDraft.copy(isTestingConnection = true, connectionMessage = null),
        )
      }
      val res = githubClient.testTokenConnection(draft.accessToken)
      _uiState.update {
        when (res) {
          is GitHubValidationResult.Valid ->
            it.copy(
              changeConfigDraft =
                it.changeConfigDraft.copy(
                  isTestingConnection = false,
                  connectionValid = true,
                  connectionMessage = res.detail,
                ),
            )
          is GitHubValidationResult.Invalid ->
            it.copy(
              changeConfigDraft =
                it.changeConfigDraft.copy(
                  isTestingConnection = false,
                  connectionValid = false,
                  connectionMessage = enrichNetworkFailureMessage(res.reason, "GitHub"),
                ),
            )
        }
      }
    }
  }

  fun validateDraftRepository() {
    val draft = _uiState.value.changeConfigDraft
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          changeConfigDraft = it.changeConfigDraft.copy(isValidatingRepo = true, repoMessage = null),
        )
      }
      val res =
        githubClient.validateRepository(
          token = draft.accessToken,
          owner = draft.owner.trim(),
          repo = draft.repoName.trim(),
          branch = draft.branchName.trim().ifBlank { "main" },
        )
      _uiState.update {
        when (res) {
          is GitHubValidationResult.Valid ->
            it.copy(
              changeConfigDraft =
                it.changeConfigDraft.copy(
                  isValidatingRepo = false,
                  repoValid = true,
                  repoMessage = res.detail,
                ),
            )
          is GitHubValidationResult.Invalid ->
            it.copy(
              changeConfigDraft =
                it.changeConfigDraft.copy(
                  isValidatingRepo = false,
                  repoValid = false,
                  repoMessage = res.reason,
                ),
            )
        }
      }
    }
  }

  fun validateDraftWorkflow() {
    val draft = _uiState.value.changeConfigDraft
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          changeConfigDraft =
            it.changeConfigDraft.copy(isValidatingWorkflow = true, workflowMessage = null),
        )
      }
      val wfId = GitHubConfig(workflowUri = draft.workflowUri).workflowIdentifier
      val res =
        githubClient.validateWorkflow(
          token = draft.accessToken,
          owner = draft.owner.trim(),
          repo = draft.repoName.trim(),
          workflowIdentifier = wfId,
        )
      _uiState.update {
        when (res) {
          is GitHubValidationResult.Valid ->
            it.copy(
              changeConfigDraft =
                it.changeConfigDraft.copy(
                  isValidatingWorkflow = false,
                  workflowValid = true,
                  workflowMessage = res.detail,
                ),
            )
          is GitHubValidationResult.Invalid ->
            it.copy(
              changeConfigDraft =
                it.changeConfigDraft.copy(
                  isValidatingWorkflow = false,
                  workflowValid = false,
                  workflowMessage = res.reason,
                ),
            )
        }
      }
    }
  }

  fun saveValidatedNewGitHubConfiguration() {
    val draft = _uiState.value.changeConfigDraft
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          changeConfigDraft = it.changeConfigDraft.copy(isSaving = true, errorMessage = null),
        )
      }

      val tokenRes = githubClient.testTokenConnection(draft.accessToken)
      if (tokenRes is GitHubValidationResult.Invalid) {
        _uiState.update {
          it.copy(
            changeConfigDraft =
              it.changeConfigDraft.copy(
                isSaving = false,
                connectionValid = false,
                connectionMessage = tokenRes.reason,
                errorMessage = "Connection failed. Previous configuration preserved.",
              ),
          )
        }
        return@launch
      }

      val branch = draft.branchName.trim().ifBlank { "main" }
      val parsedFallback = GitHubConfig.parseOwnerAndRepo(draft.repositoryUri)
      val owner = draft.owner.trim().ifBlank { parsedFallback?.first.orEmpty() }
      val repo = draft.repoName.trim().ifBlank { parsedFallback?.second.orEmpty() }
      val workflowUri = draft.workflowUri.trim().ifBlank { "android-build.yml" }
      val workflowFileName = GitHubConfig(workflowUri = workflowUri).workflowIdentifier
      val activeProject = _uiState.value.activeProject

      val autoProvisionRes =
        githubClient.ensureRepoAndWorkflowReady(
          token = draft.accessToken,
          owner = owner,
          repo = repo,
          branch = branch,
          workflowFileName = workflowFileName,
          workflowYaml =
            ProjectScaffolder.generateGitHubActionsWorkflowYaml(
              defaultCompileSdk = activeProject?.compileSdk ?: 36,
              defaultGradleVersion = activeProject?.gradleVersion ?: "8.11.1",
            ),
        )
      if (autoProvisionRes is GitHubValidationResult.Invalid) {
        _uiState.update {
          it.copy(
            changeConfigDraft =
              it.changeConfigDraft.copy(
                isSaving = false,
                repoValid = false,
                repoMessage = autoProvisionRes.reason,
                errorMessage = "Repository setup failed. Previous configuration preserved.",
              ),
          )
        }
        return@launch
      }

      val repoRes = githubClient.validateRepository(draft.accessToken, owner, repo, branch)
      if (repoRes is GitHubValidationResult.Invalid) {
        _uiState.update {
          it.copy(
            changeConfigDraft =
              it.changeConfigDraft.copy(
                isSaving = false,
                repoValid = false,
                repoMessage = repoRes.reason,
                errorMessage = "Repository validation failed. Previous configuration preserved.",
              ),
          )
        }
        return@launch
      }

      val normalizedRepoUrl = "https://github.com/$owner/$repo"
      val candidate =
        GitHubConfig(
          personalAccessToken = draft.accessToken.trim(),
          repositoryUri = normalizedRepoUrl,
          repositoryOwner = owner,
          repositoryName = repo,
          branchName = branch,
          storageUri =
            draft.storageUri.trim().ifBlank { "$normalizedRepoUrl/tree/$branch" },
          workflowUri = workflowUri,
          source = ConfigSource.USER_CONFIGURED,
          lastValidatedEpochMs = System.currentTimeMillis(),
          tokenRotationRecommended = false,
        )

      val wfRes =
        githubClient.validateWorkflow(
          token = candidate.personalAccessToken,
          owner = owner,
          repo = repo,
          workflowIdentifier = candidate.workflowIdentifier,
        )
      if (wfRes is GitHubValidationResult.Invalid) {
        _uiState.update {
          it.copy(
            changeConfigDraft =
              it.changeConfigDraft.copy(
                isSaving = false,
                workflowValid = false,
                workflowMessage = wfRes.reason,
                errorMessage = "Workflow validation failed. Previous configuration preserved.",
              ),
          )
        }
        return@launch
      }

      vault.saveGitHubConfig(candidate)
      _uiState.update {
        it.copy(
          showChangeConfigSheet = false,
          changeConfigDraft = ChangeConfigDraft(),
        )
      }
      showMessage("GitHub connected & build workflow ready")
    }
  }
  // endregion

  // region AI Provider Auto-Discovery, Streaming Coding, Diff & Voice
  fun connectAiApiKeyWithAutoDiscovery(
    apiKeyInput: String,
    providerOverride: AiProviderKind? = null,
    saveAfterVerify: Boolean = true,
  ) {
    val clean = apiKeyInput.trim()
    if (clean.isBlank()) {
      _uiState.update {
        it.copy(
          geminiState =
            it.geminiState.copy(
              connectionMessage = "Enter a valid API key.",
              isError = true,
            ),
        )
      }
      return
    }
    val provider = providerOverride ?: AiProviderKind.detectFromKey(clean)
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          geminiState =
            it.geminiState.copy(
              isTesting = true,
              activeProvider = provider,
              connectionMessage = "Validating ${provider.label} key & discovering free coding models...",
              isError = false,
            ),
        )
      }

      val res =
        aiProviderClient.discoverAndAutoSelect(
          apiKey = clean,
          providerOverride = provider,
          customOpenAiBaseUrl = preferences.value.customOpenAiBaseUrl,
        )
      res
        .onSuccess { discovery ->
          if (saveAfterVerify) {
            vault.saveAiProviderKey(discovery.provider, clean)
            prefsRepo.dismissFirstLaunchGeminiPrompt()
          }
          geminiClient.clearSessionUnavailableModels()
          cacheGeminiDiscoveryIfNeeded(clean, discovery)
          applyAutoDiscoveryResult(discovery, loadedFromCache = false)
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(
              geminiState =
                it.geminiState.copy(
                  isTesting = false,
                  isRefreshingModels = false,
                  connectionMessage = enrichNetworkFailureMessage(err.message, provider.label),
                  isError = true,
                ),
            )
          }
        }
    }
  }

  fun testAndSaveGeminiApiKey(apiKeyInput: String, saveAfterTest: Boolean) {
    connectAiApiKeyWithAutoDiscovery(apiKeyInput, AiProviderKind.GOOGLE_GEMINI, saveAfterTest)
  }

  fun refreshGeminiModels(forceRefresh: Boolean = true) {
    viewModelScope.launch {
      val activeProvider = _uiState.value.geminiState.activeProvider
      val key =
        vault.getAiProviderKey(activeProvider)
          ?: vault.getAllAiProviderKeys().entries.firstOrNull()?.let { (k, v) ->
            _uiState.update { s -> s.copy(geminiState = s.geminiState.copy(activeProvider = k)) }
            v
          }
      if (key.isNullOrBlank()) {
        _uiState.update {
          it.copy(
            geminiState =
              it.geminiState.copy(
                connectionMessage = "Enter an API key first to discover models.",
                isError = true,
              ),
          )
        }
        return@launch
      }
      if (forceRefresh) {
        geminiClient.clearSessionUnavailableModels()
        prefsRepo.clearGeminiModelCache()
      }
      discoverAiProviderModelsInternal(key, _uiState.value.geminiState.activeProvider, bypassCache = forceRefresh)
    }
  }

  fun selectModelOverride(modelId: String) {
    viewModelScope.launch {
      prefsRepo.setManualModelOverride(modelId)
      val stateSnapshot = _uiState.value.geminiState
      val allModels = stateSnapshot.autoDiscoveredModels
      val chosen =
        if (modelId.isBlank()) {
          val lastWorking = preferences.value.lastWorkingGeminiModelId
          allModels.firstOrNull {
            it.id == lastWorking && !geminiClient.isModelUnavailableForSession(it.id)
          } ?: allModels.firstOrNull { !geminiClient.isModelUnavailableForSession(it.id) }
            ?: allModels.firstOrNull()
        } else {
          allModels.firstOrNull { it.id == modelId } ?: stateSnapshot.autoSelectedModel
        }
      chosen?.let { prefsRepo.setGeneralCodingModel(it.id) }
      _uiState.update { s ->
        s.copy(
          geminiState =
            s.geminiState.copy(
              manualModelOverrideId = modelId,
              autoSelectedModel = chosen,
              fallbackModels = allModels.filter { it.id != chosen?.id },
              activeStatusLine = chosen?.let { "Using ${it.id}" } ?: "",
              unavailableModelIds = geminiClient.getSessionUnavailableModels(),
            ),
        )
      }
      showMessage(
        if (modelId.isBlank()) "Model selection set to Automatic"
        else "Model override set to $modelId",
      )
    }
  }

  private suspend fun discoverAiProviderModelsInternal(
    apiKey: String,
    provider: AiProviderKind,
    bypassCache: Boolean = false,
  ) {
    val prefs = prefsRepo.preferencesFlow.first()
    val keyHash = sha256Short(apiKey)
    val now = System.currentTimeMillis()
    val cacheAge = now - prefs.cachedGeminiModelsTimestampMs

    if (!bypassCache &&
      provider == AiProviderKind.GOOGLE_GEMINI &&
      prefs.cachedGeminiKeyHash == keyHash &&
      cacheAge in 0 until IdePreferencesRepository.GEMINI_MODEL_CACHE_TTL_MS &&
      prefs.cachedGeminiModelsJson.isNotBlank()
    ) {
      val cachedGemini = DiscoveredGeminiModel.listFromJson(prefs.cachedGeminiModelsJson)
      if (cachedGemini.isNotEmpty()) {
        val rankedCached = GeminiApiClient.filterAndRankTextChatModels(cachedGemini)
        val mapped =
          rankedCached.map { m ->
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
        val discovery =
          com.example.ai.AiAutoDiscoveryResult(
            provider = AiProviderKind.GOOGLE_GEMINI,
            validKey = true,
            models = mapped,
            selectedModel = selected,
            fallbackModels = mapped.drop(1),
            statusMessage =
              selected?.let { "Loaded ${mapped.size} cached model(s). Using ${it.id}." }
                ?: "No text or chat models available in cache.",
            noFreeModelAvailable = selected == null,
            rawGeminiModels = rankedCached,
          )
        applyAutoDiscoveryResult(discovery, loadedFromCache = true, cacheTs = prefs.cachedGeminiModelsTimestampMs)
        return
      }
    }

    _uiState.update {
      it.copy(geminiState = it.geminiState.copy(isRefreshingModels = true, isError = false))
    }
    val autoRes =
      aiProviderClient.discoverAndAutoSelect(
        apiKey = apiKey,
        providerOverride = provider,
        customOpenAiBaseUrl = preferences.value.customOpenAiBaseUrl,
      )
    autoRes
      .onSuccess { discovery ->
        cacheGeminiDiscoveryIfNeeded(apiKey, discovery)
        applyAutoDiscoveryResult(discovery, loadedFromCache = false)
      }
      .onFailure { err ->
        _uiState.update {
          it.copy(
            geminiState =
              it.geminiState.copy(
                isRefreshingModels = false,
                connectionMessage = enrichNetworkFailureMessage(err.message, provider.label),
                isError = true,
              ),
          )
        }
      }
  }

  private suspend fun cacheGeminiDiscoveryIfNeeded(
    apiKey: String,
    discovery: com.example.ai.AiAutoDiscoveryResult,
  ) {
    if (discovery.provider == AiProviderKind.GOOGLE_GEMINI && discovery.rawGeminiModels.isNotEmpty()) {
      val json = DiscoveredGeminiModel.listToJson(discovery.rawGeminiModels)
      prefsRepo.saveGeminiModelCache(sha256Short(apiKey), json, System.currentTimeMillis())
    }
  }

  private fun sha256Short(value: String): String {
    return runCatching {
      val digest = MessageDigest.getInstance("SHA-256").digest(value.trim().toByteArray())
      digest.take(12).joinToString("") { "%02x".format(it) }
    }.getOrDefault("")
  }

  private suspend fun applyAutoDiscoveryResult(
    discovery: com.example.ai.AiAutoDiscoveryResult,
    loadedFromCache: Boolean = false,
    cacheTs: Long = System.currentTimeMillis(),
  ) {
    val prefs = prefsRepo.preferencesFlow.first()
    val geminiModels =
      if (discovery.provider == AiProviderKind.GOOGLE_GEMINI) {
        discovery.rawGeminiModels.ifEmpty {
          discovery.models.map { m ->
            DiscoveredGeminiModel(
              id = m.id,
              fullName = "models/${m.id}",
              displayName = m.displayName,
              description = m.pricingNote,
              version = "",
              supportedGenerationMethods = if (m.supportsCodeGeneration) listOf("generateContent") else emptyList(),
              inputTokenLimit = m.contextLength,
              outputTokenLimit = 8192,
              supportsContentGeneration = m.supportsCodeGeneration,
              isGeminiFamily = true,
              tierStatus = m.tierStatus,
              isPreview = m.isPreview,
              parsedVersion = m.parsedVersion,
              isUnavailableThisSession = geminiClient.isModelUnavailableForSession(m.id),
            )
          }
        }
      } else {
        emptyList()
      }

    // Honor manual override first; else last working model; else top-ranked available model.
    val effectiveSelected =
      discovery.models.firstOrNull {
        prefs.manualModelOverrideId.isNotBlank() &&
          it.id == prefs.manualModelOverrideId &&
          !geminiClient.isModelUnavailableForSession(it.id)
      } ?: discovery.models.firstOrNull {
        prefs.lastWorkingGeminiModelId.isNotBlank() &&
          it.id == prefs.lastWorkingGeminiModelId &&
          !geminiClient.isModelUnavailableForSession(it.id)
      } ?: discovery.models.firstOrNull { !geminiClient.isModelUnavailableForSession(it.id) }
        ?: discovery.selectedModel

    effectiveSelected?.let { chosen ->
      prefsRepo.setGeneralCodingModel(chosen.id)
      if (chosen.provider == AiProviderKind.GOOGLE_GEMINI) {
        prefsRepo.setBuildCodingModel(chosen.id)
      }
    }

    val remainingFallback = discovery.models.filter { it.id != effectiveSelected?.id }
    val statusLine = effectiveSelected?.let { "Using ${it.id}" } ?: ""

    _uiState.update {
      it.copy(
        showFirstLaunchGeminiDialog = false,
        geminiState =
          it.geminiState.copy(
            isTesting = false,
            isRefreshingModels = false,
            activeProvider = discovery.provider,
            autoDiscoveredModels = discovery.models,
            autoSelectedModel = effectiveSelected,
            fallbackModels = remainingFallback,
            noFreeModelReason = if (discovery.noFreeModelAvailable) discovery.statusMessage else null,
            lastDiscoveryResult = discovery,
            discoveredModels = geminiModels.ifEmpty { it.geminiState.discoveredModels },
            connectionMessage = discovery.statusMessage,
            isError = discovery.noFreeModelAvailable,
            activeStatusLine = statusLine,
            manualModelOverrideId = prefs.manualModelOverrideId,
            unavailableModelIds = geminiClient.getSessionUnavailableModels(),
            isUsingCachedModels = loadedFromCache,
            lastCacheUpdatedMs = cacheTs,
          ),
      )
    }
  }

  fun removeAiProviderKey(provider: AiProviderKind) {
    viewModelScope.launch {
      vault.clearAiProviderKey(provider)
      _uiState.update {
        it.copy(
          geminiState =
            it.geminiState.copy(
              autoDiscoveredModels = emptyList(),
              autoSelectedModel = null,
              fallbackModels = emptyList(),
              connectionMessage = "${provider.label} key removed from Keystore vault.",
              isError = false,
            ),
        )
      }
      showMessage("Removed ${provider.label} API key")
    }
  }

  fun probeModelQuota(modelId: String) {
    viewModelScope.launch {
      val key = vault.getGeminiApiKey() ?: return@launch
      val res = geminiClient.testModelQuota(key, modelId)
      _uiState.update { state ->
        val updatedModels =
          state.geminiState.discoveredModels.map { m ->
            if (m.id != modelId) m
            else when (res) {
              is GeminiGenerationResult.Success -> m
              is GeminiGenerationResult.Failure ->
                if (res.isQuotaExceeded) m.copy(tierStatus = ModelTierStatus.QUOTA_EXHAUSTED) else m
            }
          }
        val oldQ = state.geminiState.quotaSnapshot
        val newQ =
          when (res) {
            is GeminiGenerationResult.Success ->
              oldQ.copy(
                totalRequests = oldQ.totalRequests + 1,
                successfulRequests = oldQ.successfulRequests + 1,
                promptTokensUsed = oldQ.promptTokensUsed + res.promptTokens,
                outputTokensUsed = oldQ.outputTokensUsed + res.outputTokens,
                lastModelId = modelId,
                lastLatencyMs = res.latencyMs,
                lastErrorMessage = null,
              )
            is GeminiGenerationResult.Failure ->
              oldQ.copy(
                totalRequests = oldQ.totalRequests + 1,
                rateLimitedCount = oldQ.rateLimitedCount + if (res.isQuotaExceeded) 1 else 0,
                lastModelId = modelId,
                lastErrorMessage = res.message,
              )
          }
        state.copy(
          geminiState =
            state.geminiState.copy(
              discoveredModels = updatedModels,
              quotaSnapshot = newQ,
              connectionMessage =
                when (res) {
                  is GeminiGenerationResult.Success ->
                    "$modelId responded in ${res.latencyMs}ms (quota active)"
                  is GeminiGenerationResult.Failure -> "$modelId probe: ${res.message}"
                },
              isError = res is GeminiGenerationResult.Failure,
            ),
        )
      }
    }
  }

  fun selectGeneralCodingModel(modelId: String) {
    viewModelScope.launch {
      prefsRepo.setGeneralCodingModel(modelId)
      showMessage("Coding model switched to $modelId")
    }
  }

  fun selectBuildCodingModel(model: DiscoveredGeminiModel) {
    if (!model.isEligibleForBuildRole) {
      showMessage("${model.displayName} is not eligible for build analysis.")
      return
    }
    viewModelScope.launch {
      prefsRepo.setBuildCodingModel(model.id)
      showMessage("Build repair model set to ${model.id}")
    }
  }

  fun selectAiAction(action: AiCodingAction) {
    _uiState.update { it.copy(aiState = it.aiState.copy(selectedAction = action)) }
  }

  /**
   * Streams AI coding tokens live into UI state, detects active file being generated,
   * automatically falls back across free coding models if needed, runs Pre-Apply validation,
   * and cleanly stops streaming animation upon completion while keeping generated proposals.
   */
  fun runAiCodingPrompt(instruction: String) {
    val project = _uiState.value.activeProject ?: return
    aiCodingJob?.cancel()
    aiCodingJob =
      viewModelScope.launch {
        val provider = _uiState.value.geminiState.activeProvider
        val apiKey =
          vault.getAiProviderKey(provider)
            ?: vault.getAllAiProviderKeys().entries.firstOrNull()?.value
        if (apiKey.isNullOrBlank()) {
          _uiState.update {
            it.copy(
              aiState =
                it.aiState.copy(
                  errorMessage = "Enter your API key in AI Setup first (auto-discovers best free coding model).",
                ),
            )
          }
          return@launch
        }

        // Ensure models are discovered (cache-aware) if user hadn't refreshed yet
        if (_uiState.value.geminiState.autoSelectedModel == null &&
          _uiState.value.geminiState.autoDiscoveredModels.isEmpty()
        ) {
          discoverAiProviderModelsInternal(apiKey, provider, bypassCache = false)
        }

        val candidates = resolveCandidateModelOrder()

        if (candidates.isEmpty()) {
          _uiState.update {
            it.copy(
              aiState =
                it.aiState.copy(
                  errorMessage =
                    it.geminiState.noFreeModelReason
                      ?: "No available text or chat models left in this session. Tap Refresh models or check your API key.",
                ),
            )
          }
          return@launch
        }

        saveActiveProjectIfDirty()
        val action = _uiState.value.aiState.selectedAction
        _uiState.update {
          it.copy(
            aiState =
              it.aiState.copy(
                isRunning = true,
                isStreamingActive = true,
                streamingBuffer = "",
                streamingFilePath = null,
                streamingStageLabel = "Using ${candidates.first()}...",
                errorMessage = null,
              ),
          )
        }

        speakIfVoiceEnabled("Generating code for ${action.label}")

        var lastUiFlushMs = 0L
        val res =
          geminiEngine.runStreamingCodingTask(
            provider = provider,
            apiKey = apiKey,
            candidateModelIds = candidates,
            customBaseUrl = preferences.value.customOpenAiBaseUrl,
            action = action,
            userInstruction = instruction,
            project = _uiState.value.activeProject ?: project,
            activeFilePath = _uiState.value.activeTabPath,
            onModelAttempting = { activeModel ->
              _uiState.update { s ->
                s.copy(
                  aiState = s.aiState.copy(streamingStageLabel = "Using $activeModel..."),
                  geminiState =
                    s.geminiState.copy(
                      activeStatusLine = "Using $activeModel",
                      unavailableModelIds = geminiClient.getSessionUnavailableModels(),
                    ),
                )
              }
            },
            onStreamChunk = { partial, detectedFile ->
              val now = System.currentTimeMillis()
              if (now - lastUiFlushMs >= 90L || (detectedFile != null && detectedFile != _uiState.value.aiState.streamingFilePath)) {
                lastUiFlushMs = now
                _uiState.update { s ->
                  s.copy(
                    aiState =
                      s.aiState.copy(
                        streamingBuffer = partial,
                        streamingFilePath = detectedFile ?: s.aiState.streamingFilePath,
                        streamingStageLabel =
                          if (detectedFile != null) "Writing $detectedFile..."
                          else s.aiState.streamingStageLabel,
                      ),
                  )
                }
              }
            },
          )

        res
          .onSuccess { aiRes ->
            prefsRepo.setLastWorkingGeminiModel(aiRes.modelUsed)
            prefsRepo.setGeneralCodingModel(aiRes.modelUsed)
            _uiState.update { state ->
              val q = state.geminiState.quotaSnapshot
              val activeAiModel =
                state.geminiState.autoDiscoveredModels.firstOrNull { it.id == aiRes.modelUsed }
                  ?: state.geminiState.autoSelectedModel
              state.copy(
                aiState =
                  state.aiState.copy(
                    isRunning = false,
                    isStreamingActive = false,
                    streamingStageLabel = "",
                    lastResult = aiRes,
                  ),
                geminiState =
                  state.geminiState.copy(
                    autoSelectedModel = activeAiModel,
                    activeStatusLine = "Using ${aiRes.modelUsed}",
                    unavailableModelIds = geminiClient.getSessionUnavailableModels(),
                    quotaSnapshot =
                      q.copy(
                        totalRequests = q.totalRequests + 1,
                        successfulRequests = q.successfulRequests + 1,
                        promptTokensUsed = q.promptTokensUsed + aiRes.promptTokens,
                        outputTokensUsed = q.outputTokensUsed + aiRes.outputTokens,
                        lastModelId = aiRes.modelUsed,
                      ),
                  ),
              )
            }
            if (preferences.value.buildNotificationsEnabled && aiRes.proposedChanges.isNotEmpty()) {
              BuildNotificationHelper.notifyAiCodingCompleted(
                getApplication(),
                aiRes.proposedChanges.size,
              )
            }
            speakIfVoiceEnabled(
              aiRes.explanationMarkdown.ifBlank {
                "Code generation complete with ${aiRes.proposedChanges.size} file changes."
              },
            )
          }
          .onFailure { err ->
            val readableErr = enrichNetworkFailureMessage(err.message, provider.label)
            _uiState.update { state ->
              state.copy(
                aiState =
                  state.aiState.copy(
                    isRunning = false,
                    isStreamingActive = false,
                    streamingStageLabel = "",
                    errorMessage = readableErr,
                  ),
                geminiState =
                  state.geminiState.copy(
                    unavailableModelIds = geminiClient.getSessionUnavailableModels(),
                  ),
              )
            }
            speakIfVoiceEnabled("Code generation failed: $readableErr")
          }
      }
  }

  private fun resolveCandidateModelOrder(): List<String> {
    val stateSnapshot = _uiState.value.geminiState
    val prefs = preferences.value
    return buildList {
      val overrideId = prefs.manualModelOverrideId.ifBlank { stateSnapshot.manualModelOverrideId }
      if (overrideId.isNotBlank()) add(overrideId)
      if (prefs.lastWorkingGeminiModelId.isNotBlank()) add(prefs.lastWorkingGeminiModelId)
      stateSnapshot.autoSelectedModel?.id?.let { add(it) }
      if (prefs.generalCodingModelId.isNotBlank()) add(prefs.generalCodingModelId)
      stateSnapshot.fallbackModels.forEach { add(it.id) }
      stateSnapshot.autoDiscoveredModels
        .filter { it.supportsCodeGeneration }
        .forEach { add(it.id) }
    }
      .map { it.removePrefix("models/").trim() }
      .filter { it.isNotBlank() && !geminiClient.isModelUnavailableForSession(it) }
      .distinct()
  }

  fun cancelAiStreaming() {
    aiCodingJob?.cancel()
    _uiState.update {
      it.copy(
        aiState =
          it.aiState.copy(
            isRunning = false,
            isStreamingActive = false,
            streamingStageLabel = "Stopped by user",
          ),
      )
    }
  }

  fun applyProposedChanges(changes: List<ProposedFileChange>, clearAiResult: Boolean = true) {
    viewModelScope.launch {
      val project = _uiState.value.activeProject ?: return@launch
      if (changes.isEmpty()) return@launch

      // 1. Automatic pre-apply backup (Requirement 9)
      val previousSnapshot = project.files
      val backupZip = projectRepo.createProjectBackupZip(project, "pre_ai_apply")
      ideV2Dao.insertBackup(
        ProjectBackupEntity(
          projectId = project.id,
          projectName = project.name,
          label = "Auto-backup before AI apply",
          backupZipPath = backupZip.absolutePath,
          fileCount = project.files.size,
          sizeBytes = backupZip.length(),
          isAutoBackup = true,
        ),
      )

      // 2. Apply NEW / MODIFIED / DELETED changes
      val fileMap = project.files.associateBy { it.relativePath }.toMutableMap()
      for (change in changes) {
        if (change.kind == ChangeKind.DELETED) {
          fileMap.remove(change.relativePath)
        } else {
          fileMap[change.relativePath] =
            ProjectFile(
              relativePath = change.relativePath,
              content = change.proposedContent,
              isAutoManaged = false,
            )
        }
      }
      var updatedProject =
        project.copy(files = fileMap.values.sortedBy { it.relativePath })
      if (updatedProject.mode == ProjectMode.SINGLE_JAVA) {
        updatedProject = ProjectScaffolder.ensureSingleJavaSupportFiles(updatedProject)
      }
      updatedProject = ProjectScaffolder.ensureNetworkPermissionsIfUsed(updatedProject)
      projectRepo.saveProject(updatedProject)

      _uiState.update { state ->
        val deletedSet = changes.filter { it.kind == ChangeKind.DELETED }.map { it.relativePath }.toSet()
        val updatedTabs =
          state.openTabs
            .filterNot { it.relativePath in deletedSet }
            .map { tab ->
              val applied = changes.firstOrNull { it.relativePath == tab.relativePath }
              if (applied != null) {
                val f = ProjectFile(applied.relativePath, applied.proposedContent)
                tab.copy(
                  content = applied.proposedContent,
                  isDirty = false,
                  undoStack = (tab.undoStack + tab.content).takeLast(50),
                  redoStack = emptyList(),
                  diagnostics = ProjectScaffolder.analyzeFile(f),
                )
              } else {
                tab
              }
            }
        state.copy(
          activeProject = updatedProject,
          openTabs = updatedTabs,
          lastPreAiFilesSnapshot = previousSnapshot,
          aiState =
            state.aiState.copy(
              lastResult = if (clearAiResult) null else state.aiState.lastResult,
              canUndoLastAiApply = true,
            ),
        )
      }
      refreshInsights(updatedProject)
      changes.firstOrNull { it.kind != ChangeKind.DELETED }?.let { openFileTab(it.relativePath) }
      showMessage("Applied ${changes.size} file change(s) (backup saved)")
    }
  }

  fun undoLastAiAppliedChanges() {
    val snapshot = _uiState.value.lastPreAiFilesSnapshot ?: return
    val current = _uiState.value.activeProject ?: return
    viewModelScope.launch {
      val restored = current.copy(files = snapshot)
      projectRepo.saveProject(restored)
      openProjectInEditor(restored)
      showMessage("Reverted AI changes back to pre-apply snapshot")
    }
  }

  fun discardAiProposals() {
    _uiState.update { it.copy(aiState = it.aiState.copy(lastResult = null)) }
  }
  // endregion

  // region AI Voice Controls
  fun speakText(text: String) {
    val prefs = preferences.value
    voiceManager.speak(text, prefs.aiVoiceName, prefs.aiVoiceSpeed, prefs.aiVoiceVolume)
  }

  fun stopSpeaking() {
    voiceManager.stop()
  }

  private fun speakIfVoiceEnabled(text: String) {
    val prefs = preferences.value
    if (prefs.aiVoiceEnabled) {
      voiceManager.speak(text, prefs.aiVoiceName, prefs.aiVoiceSpeed, prefs.aiVoiceVolume)
    }
  }
  // endregion

  // region GitHub Cloud APK Build (Manual Mode Always Independent of AI!) & Error Center
  fun setSelectedBuildType(buildType: String) {
    _uiState.update {
      it.copy(buildState = it.buildState.copy(selectedBuildType = buildType.lowercase()))
    }
  }

  private fun enrichNetworkFailureMessage(raw: String?, serviceName: String): String {
    val msg = raw?.trim().orEmpty()
    if (NetworkHealthHelper.hasActiveInternetInterface(getApplication()) == false &&
      (msg.isBlank() ||
        msg.contains("network", ignoreCase = true) ||
        msg.contains("resolve", ignoreCase = true) ||
        msg.contains("timed out", ignoreCase = true) ||
        msg.contains("connect", ignoreCase = true) ||
        msg.contains("unable to reach", ignoreCase = true))
    ) {
      return "No internet connection detected on this device. Enable Wi-Fi or mobile data and try again."
    }
    return msg.ifBlank { "Unable to reach $serviceName. Check your connection and try again." }
  }

  fun runAndBuildApk(skipAiPrepCheck: Boolean = false) {
    buildMonitorJob?.cancel()
    buildMonitorJob =
      viewModelScope.launch {
        try {
        saveActiveProjectIfDirty()
        var project = _uiState.value.activeProject
        if (project == null) {
          showMessage("Open or create a project first.")
          return@launch
        }
        val workspaceUri = preferences.value.externalWorkspaceTreeUri.ifBlank { null }
        val syncRes = projectRepo.syncProjectWithExternalStorage(project, workspaceTreeUri = workspaceUri)
        if (syncRes.totalSynced > 0) {
          project = syncRes.project
          _uiState.update { it.copy(activeProject = project) }
        }
        if (project.mode == ProjectMode.SINGLE_JAVA) {
          project = withContext(Dispatchers.Default) { ProjectScaffolder.ensureSingleJavaSupportFiles(project) }
        }
        val withNetPerms =
          withContext(Dispatchers.Default) { ProjectScaffolder.ensureNetworkPermissionsIfUsed(project) }
        if (withNetPerms !== project) {
          project = withNetPerms
          projectRepo.saveProject(project, workspaceUri)
          _uiState.update { it.copy(activeProject = project) }
        } else if (project.mode == ProjectMode.SINGLE_JAVA) {
          projectRepo.saveProject(project, workspaceUri)
          _uiState.update { it.copy(activeProject = project) }
        }

        val buildType =
          _uiState.value.buildState.selectedBuildType.ifBlank { preferences.value.defaultBuildType }
        val startedAtMs = System.currentTimeMillis()

        // 1. Validate project structure & static diagnostics (works offline without AI!)
        val validationErrors = withContext(Dispatchers.Default) { ProjectScaffolder.validateProject(project) }
        if (validationErrors.isNotEmpty()) {
          val rawText = validationErrors.joinToString("\n")
          val parsed = BuildLogParser.parseBuildLogs(rawText, fallbackErrorMessage = rawText)
          _uiState.update {
            it.copy(
              buildState =
                BuildWorkflowState(
                  isBuilding = false,
                  selectedBuildType = buildType,
                  statusBanner = "Project Validation Failed",
                  errorMessage = rawText,
                  latestResult =
                    BuildResultSummary(
                      historyId = 0L,
                      runId = 0L,
                      projectName = project.name,
                      packageName = project.packageName,
                      versionName = project.versionName,
                      succeeded = false,
                      artifact = null,
                      localApkFilePath = null,
                      webRunUrl = "",
                      buildLogs = rawText,
                      buildType = buildType,
                      buildVariant = buildType,
                      startedAtMs = startedAtMs,
                      completedAtMs = System.currentTimeMillis(),
                      parsedErrors = parsed,
                    ),
                ),
            )
          }
          return@launch
        }

        // 2. Load encrypted GitHub Configuration (Required for GitHub-only build system)
        val ghConfig = vault.getGitHubConfig()
        if (ghConfig == null || !ghConfig.isComplete) {
          val msg =
            "Go to Settings -> GitHub Configuration -> CHANGE CONFIGURATION to connect your repository and workflow."
          _uiState.update {
            it.copy(
              buildState =
                BuildWorkflowState(
                  isBuilding = false,
                  selectedBuildType = buildType,
                  statusBanner = "GitHub Configuration Required",
                  errorMessage = msg,
                  latestResult =
                    BuildResultSummary(
                      historyId = 0L,
                      runId = 0L,
                      projectName = project.name,
                      packageName = project.packageName,
                      versionName = project.versionName,
                      succeeded = false,
                      artifact = null,
                      localApkFilePath = null,
                      webRunUrl = "",
                      buildLogs = msg,
                      buildType = buildType,
                      buildVariant = buildType,
                      startedAtMs = startedAtMs,
                      completedAtMs = System.currentTimeMillis(),
                      parsedErrors = BuildLogParser.parseBuildLogs(msg, fallbackErrorMessage = msg),
                    ),
                ),
            )
          }
          return@launch
        }

        // 3. OPTIONAL AI Pre-Build Check (ONLY if user explicitly enabled AI-assisted builds AND key exists)
        if (!skipAiPrepCheck && preferences.value.aiAssistBuildsEnabled) {
          val apiKey = vault.getGeminiApiKey()
          val orderedCandidates = resolveCandidateModelOrder()
          val buildModel =
            orderedCandidates.firstOrNull()?.let { cid ->
              _uiState.value.geminiState.discoveredModels.firstOrNull { it.id == cid }
            } ?: geminiEngine
              .validateBuildModelEligibility(
                preferences.value.buildCodingModelId,
                _uiState.value.geminiState.discoveredModels,
              )
              .getOrNull()
          if (!apiKey.isNullOrBlank() && buildModel != null) {
            _uiState.update {
              it.copy(
                buildState =
                  BuildWorkflowState(
                    isBuilding = true,
                    selectedBuildType = buildType,
                    buildStartedAtMs = startedAtMs,
                    statusBanner = "Optional AI pre-check (${buildModel.id})...",
                    stages = BuildMonitorStages(uploadStatus = StageState.IDLE),
                  ),
                geminiState = it.geminiState.copy(activeStatusLine = "Using ${buildModel.id}"),
              )
            }
            val prep =
              geminiEngine.prepareAndValidateBuildWithBuildModel(
                apiKey = apiKey,
                buildModel = buildModel,
                project = project,
                fallbackModelIds = orderedCandidates.filter { it != buildModel.id },
              ).getOrNull()
            if (prep != null) {
              prefsRepo.setLastWorkingGeminiModel(prep.modelUsed)
              _uiState.update { s ->
                s.copy(
                  geminiState =
                    s.geminiState.copy(
                      activeStatusLine = "Using ${prep.modelUsed}",
                      unavailableModelIds = geminiClient.getSessionUnavailableModels(),
                    ),
                )
              }
            }
            if (prep != null && prep.proposedChanges.isNotEmpty()) {
              _uiState.update {
                it.copy(
                  buildState =
                    BuildWorkflowState(
                      isBuilding = false,
                      selectedBuildType = buildType,
                      statusBanner = "AI Pre-Build Review: Approval Optional",
                      pendingPreBuildPrep = prep.proposedChanges,
                      pendingPreBuildExplanation = prep.explanationMarkdown,
                    ),
                )
              }
              return@launch
            }
          }
        }

        // 4. Ensure workflow supports dynamic SDK install + build_type + failure() annotations if possible
        githubClient.ensureRepoAndWorkflowReady(
          token = ghConfig.personalAccessToken,
          owner = ghConfig.repositoryOwner,
          repo = ghConfig.repositoryName,
          branch = ghConfig.branchName,
          workflowFileName = ghConfig.workflowIdentifier,
          workflowYaml =
            ProjectScaffolder.generateGitHubActionsWorkflowYaml(
              defaultCompileSdk = project.compileSdk,
              defaultGradleVersion = project.gradleVersion,
            ),
          forceUpdate = false,
        )

        if (preferences.value.buildNotificationsEnabled) {
          BuildNotificationHelper.notifyBuildStarted(getApplication(), project.name, buildType)
        }

        // 5. Isolate generated cloud project into subfolder when no explicit /tree/<branch>/path is set
        val cloudSubPath = resolveCloudProjectSubPath(project, ghConfig)
        _uiState.update {
          it.copy(
            buildState =
              BuildWorkflowState(
                isBuilding = true,
                selectedBuildType = buildType,
                buildStartedAtMs = startedAtMs,
                statusBanner = "Uploading ${project.files.size} files to ${ghConfig.repositoryOwner}/${ghConfig.repositoryName}/$cloudSubPath...",
                stages = BuildMonitorStages(uploadStatus = StageState.IN_PROGRESS),
              ),
          )
        }
        val commitRes =
          githubClient.uploadProjectCommit(
            config = ghConfig,
            files = project.files,
            commitMessage = "Nebula IDE 2.0 ($buildType): ${project.name} v${project.versionName}",
            subPathOverride = cloudSubPath,
          )
        if (commitRes.isFailure) {
          val msg =
            enrichNetworkFailureMessage(
              commitRes.exceptionOrNull()?.message,
              "GitHub",
            )
          _uiState.update {
            it.copy(
              buildState =
                BuildWorkflowState(
                  isBuilding = false,
                  selectedBuildType = buildType,
                  statusBanner = "Repository Upload Failed",
                  errorMessage = msg,
                  stages = BuildMonitorStages(uploadStatus = StageState.FAILED),
                  latestResult =
                    BuildResultSummary(
                      historyId = 0L,
                      runId = 0L,
                      projectName = project.name,
                      packageName = project.packageName,
                      versionName = project.versionName,
                      succeeded = false,
                      artifact = null,
                      localApkFilePath = null,
                      webRunUrl = "",
                      buildLogs = msg,
                      buildType = buildType,
                      buildVariant = buildType,
                      githubRepoFullName = "${ghConfig.repositoryOwner}/${ghConfig.repositoryName}",
                      workflowName = ghConfig.workflowIdentifier,
                      startedAtMs = startedAtMs,
                      completedAtMs = System.currentTimeMillis(),
                      parsedErrors = BuildLogParser.parseBuildLogs(msg, fallbackErrorMessage = msg),
                    ),
                ),
            )
          }
          return@launch
        }

        // 6. Trigger GitHub Actions Workflow with dynamic compileSdk & build_type
        val dispatchTime = System.currentTimeMillis()
        _uiState.update {
          it.copy(
            buildState =
              it.buildState.copy(
                statusBanner = "Triggering GitHub Actions (${buildType.uppercase()}, API ${project.compileSdk})...",
                stages =
                  BuildMonitorStages(
                    uploadStatus = StageState.COMPLETED,
                    workflowStatus = StageState.IN_PROGRESS,
                  ),
              ),
          )
        }
        val dispatchRes =
          githubClient.triggerWorkflowDispatch(
            config = ghConfig,
            projectName = project.name,
            compileSdk = project.compileSdk,
            buildType = buildType,
            projectPathOverride = cloudSubPath,
          )
        if (dispatchRes.isFailure) {
          val msg =
            enrichNetworkFailureMessage(
              dispatchRes.exceptionOrNull()?.message,
              "GitHub",
            )
          _uiState.update {
            it.copy(
              buildState =
                BuildWorkflowState(
                  isBuilding = false,
                  selectedBuildType = buildType,
                  statusBanner = "Workflow Dispatch Failed",
                  errorMessage = msg,
                  stages =
                    BuildMonitorStages(
                      uploadStatus = StageState.COMPLETED,
                      workflowStatus = StageState.FAILED,
                    ),
                  latestResult =
                    BuildResultSummary(
                      historyId = 0L,
                      runId = 0L,
                      projectName = project.name,
                      packageName = project.packageName,
                      versionName = project.versionName,
                      succeeded = false,
                      artifact = null,
                      localApkFilePath = null,
                      webRunUrl = "",
                      buildLogs = msg,
                      buildType = buildType,
                      buildVariant = buildType,
                      githubRepoFullName = "${ghConfig.repositoryOwner}/${ghConfig.repositoryName}",
                      workflowName = ghConfig.workflowIdentifier,
                      startedAtMs = startedAtMs,
                      completedAtMs = System.currentTimeMillis(),
                      parsedErrors = BuildLogParser.parseBuildLogs(msg, fallbackErrorMessage = msg),
                    ),
                ),
            )
          }
          return@launch
        }

        // 7. Locate run ID & poll real Actions steps
        var runId = 0L
        var attempts = 0
        while (runId == 0L && attempts < 20) {
          delay(3000L)
          attempts++
          val runSnap = githubClient.findLatestWorkflowRun(ghConfig, dispatchTime).getOrNull()
          if (runSnap != null) {
            runId = runSnap.runId
            val mapped = GitHubApiClient.mapRunSnapshotToMonitorStages(runSnap, uploadDone = true)
            _uiState.update {
              it.copy(
                buildState =
                  it.buildState.copy(
                    statusBanner =
                      "Run #${runSnap.runId}: ${runSnap.status} ${mapped.activeStepName}",
                    stages = mapped,
                  ),
              )
            }
          }
        }

        if (runId == 0L) {
          val msg =
            "GitHub Actions dispatch succeeded, but no active run appeared within 60s. Check your Actions tab."
          _uiState.update {
            it.copy(
              buildState =
                it.buildState.copy(
                  isBuilding = false,
                  statusBanner = "Workflow Run Not Detected",
                  errorMessage = msg,
                  latestResult =
                    BuildResultSummary(
                      historyId = 0L,
                      runId = 0L,
                      projectName = project.name,
                      packageName = project.packageName,
                      versionName = project.versionName,
                      succeeded = false,
                      artifact = null,
                      localApkFilePath = null,
                      webRunUrl = "",
                      buildLogs = msg,
                      buildType = buildType,
                      buildVariant = buildType,
                      githubRepoFullName = "${ghConfig.repositoryOwner}/${ghConfig.repositoryName}",
                      workflowName = ghConfig.workflowIdentifier,
                      startedAtMs = startedAtMs,
                      completedAtMs = System.currentTimeMillis(),
                      parsedErrors = BuildLogParser.parseBuildLogs(msg, fallbackErrorMessage = msg),
                    ),
                ),
            )
          }
          return@launch
        }

        val pollIntervalMs = (preferences.value.autoPollBuildSeconds.coerceIn(3, 30) * 1000L)
        var finalSnapshot = githubClient.getWorkflowRunDetails(ghConfig, runId).getOrNull()
        var pollCount = 0
        while (finalSnapshot != null && finalSnapshot.status != "completed" && pollCount < 160) {
          delay(pollIntervalMs)
          pollCount++
          finalSnapshot =
            githubClient.getWorkflowRunDetails(ghConfig, runId).getOrNull() ?: finalSnapshot
          val mapped =
            GitHubApiClient.mapRunSnapshotToMonitorStages(finalSnapshot, uploadDone = true)
          _uiState.update {
            it.copy(
              buildState =
                it.buildState.copy(
                  statusBanner =
                    if (mapped.activeStepName.isNotBlank()) "Running: ${mapped.activeStepName}"
                    else "GitHub Actions: ${finalSnapshot.status}",
                  stages = mapped,
                ),
            )
          }
        }

        if (finalSnapshot == null || finalSnapshot.status != "completed") {
          val msg = "Run #$runId is still running or timed out during monitoring on GitHub Actions."
          _uiState.update {
            it.copy(
              buildState =
                it.buildState.copy(
                  isBuilding = false,
                  statusBanner = "Build Monitoring Timed Out",
                  errorMessage = msg,
                  latestResult =
                    BuildResultSummary(
                      historyId = 0L,
                      runId = runId,
                      projectName = project.name,
                      packageName = project.packageName,
                      versionName = project.versionName,
                      succeeded = false,
                      artifact = null,
                      localApkFilePath = null,
                      webRunUrl = finalSnapshot?.htmlUrl.orEmpty(),
                      buildLogs = msg,
                      buildType = buildType,
                      buildVariant = buildType,
                      githubRepoFullName = "${ghConfig.repositoryOwner}/${ghConfig.repositoryName}",
                      workflowName = ghConfig.workflowIdentifier,
                      startedAtMs = startedAtMs,
                      completedAtMs = System.currentTimeMillis(),
                      parsedErrors = BuildLogParser.parseBuildLogs(msg, fallbackErrorMessage = msg),
                    ),
                ),
            )
          }
          return@launch
        }

        // 8. Fetch complete build logs, parse errors, and retrieve artifacts
        val completedAtMs = System.currentTimeMillis()
        val durationMs = (completedAtMs - startedAtMs).coerceAtLeast(0L)
        val succeeded = finalSnapshot.conclusion == "success"
        val logs =
          githubClient.fetchRunLogs(ghConfig, runId).getOrElse { err ->
            "Workflow run #$runId concluded with '${finalSnapshot.conclusion}'. Log archive fetch notice: ${err.message.orEmpty()}"
          }
        val parsedErrors =
          if (!succeeded) {
            BuildLogParser.parseBuildLogs(
              rawLogs = logs,
              fallbackErrorMessage = "GitHub Actions build failed (${finalSnapshot.conclusion}).",
            )
          } else {
            emptyList()
          }
        val artifacts =
          if (succeeded) {
            githubClient.fetchRunArtifacts(ghConfig, runId, finalSnapshot.htmlUrl).getOrDefault(emptyList())
          } else {
            emptyList()
          }
        val apkArtifact =
          artifacts.firstOrNull { it.name.contains("apk", ignoreCase = true) } ?: artifacts.firstOrNull()

        var downloadedLocalPath: String? = null
        if (succeeded && apkArtifact != null && preferences.value.autoDownloadApkOnSuccess) {
          val outDir = File(getApplication<Application>().filesDir, "apks")
          val dl =
            githubClient.downloadAndExtractApkArtifact(
              config = ghConfig,
              artifactId = apkArtifact.artifactId,
              outputDir = outDir,
              preferredFileName = "${project.name}-${project.versionName}-$buildType.apk",
            )
          downloadedLocalPath = dl.getOrNull()?.absolutePath
          downloadedLocalPath?.let { inspectDownloadedApk(File(it)) }
        }

        val repoFull = "${ghConfig.repositoryOwner}/${ghConfig.repositoryName}"
        val historyId =
          buildHistoryDao.insertBuild(
            BuildHistoryEntity(
              projectId = project.id,
              projectName = project.name,
              packageName = project.packageName,
              versionName = project.versionName,
              workflowRunId = runId,
              status = finalSnapshot.status,
              conclusion = finalSnapshot.conclusion,
              artifactId = apkArtifact?.artifactId ?: 0L,
              artifactName = apkArtifact?.name.orEmpty(),
              artifactSizeBytes = apkArtifact?.sizeInBytes ?: 0L,
              localApkPath = downloadedLocalPath.orEmpty(),
              webRunUrl = finalSnapshot.htmlUrl,
              logSummary = logs.takeLast(12000),
              buildType = buildType,
              buildVariant = buildType,
              githubRepoFullName = repoFull,
              workflowName = ghConfig.workflowIdentifier,
              startedAtMs = startedAtMs,
              completedAtMs = completedAtMs,
              durationMs = durationMs,
              parsedErrorsJson = BuildLogParser.toJson(parsedErrors),
            ),
          )

        val finalStages =
          GitHubApiClient.mapRunSnapshotToMonitorStages(finalSnapshot, uploadDone = true)
        val resultSummary =
          BuildResultSummary(
            historyId = historyId,
            runId = runId,
            projectName = project.name,
            packageName = project.packageName,
            versionName = project.versionName,
            succeeded = succeeded,
            artifact = apkArtifact,
            localApkFilePath = downloadedLocalPath,
            webRunUrl = finalSnapshot.htmlUrl,
            buildLogs = logs,
            buildType = buildType,
            buildVariant = buildType,
            githubRepoFullName = repoFull,
            workflowName = ghConfig.workflowIdentifier,
            startedAtMs = startedAtMs,
            completedAtMs = completedAtMs,
            durationMs = durationMs,
            parsedErrors = parsedErrors,
          )

        _uiState.update {
          it.copy(
            buildState =
              BuildWorkflowState(
                isBuilding = false,
                selectedBuildType = buildType,
                buildStartedAtMs = startedAtMs,
                statusBanner =
                  if (succeeded) "BUILD SUCCESSFUL" else "Build Failed (${finalSnapshot.conclusion})",
                stages = finalStages,
                latestResult = resultSummary,
                errorMessage =
                  if (!succeeded) {
                    parsedErrors.firstOrNull()?.let { first ->
                      "${first.category.label}: ${first.message}"
                    } ?: "GitHub Actions build failed. Inspect Error Center or Full Build Log."
                  } else {
                    null
                  },
              ),
          )
        }

        if (preferences.value.buildNotificationsEnabled) {
          BuildNotificationHelper.notifyBuildFinished(
            context = getApplication(),
            projectName = project.name,
            succeeded = succeeded,
            detail =
              if (succeeded) "APK ready (${buildType.uppercase()})"
              else "Build failed (${parsedErrors.size} parsed error(s))",
          )
        }
        speakIfVoiceEnabled(
          if (succeeded) "Build succeeded for ${project.name}. APK artifact is ready."
          else "Build failed for ${project.name}. ${parsedErrors.firstOrNull()?.message ?: ""}",
        )

        if (!succeeded && vault.getAllAiProviderKeys().isNotEmpty()) {
          launchFailureDiagnosisWithAi(silentIfUnavailable = true)
        }
        } catch (ce: CancellationException) {
          throw ce
        } catch (err: Exception) {
          val readable = enrichNetworkFailureMessage(err.message, "GitHub")
          _uiState.update {
            it.copy(
              buildState =
                it.buildState.copy(
                  isBuilding = false,
                  statusBanner = "Build Connection Interrupted",
                  errorMessage = readable,
                ),
            )
          }
        }
      }
  }

  private fun resolveCloudProjectSubPath(
    project: com.example.project.AndroidProject,
    ghConfig: com.example.security.GitHubConfig,
  ): String {
    val cleanedUri = ghConfig.storageUri.trim().trimEnd('/')
    val marker = "/tree/${ghConfig.branchName}/"
    val markerIdx = cleanedUri.indexOf(marker)
    val explicitSubPath =
      if (markerIdx >= 0) cleanedUri.substring(markerIdx + marker.length).trim('/') else ""
    if (explicitSubPath.isNotBlank()) return explicitSubPath

    val slug =
      project.name
        .lowercase()
        .replace(Regex("[^a-z0-9]+"), "_")
        .trim('_')
        .ifBlank { "app" }
    return "nebula_projects/$slug"
  }

  fun cancelBuildMonitor() {
    buildMonitorJob?.cancel()
    _uiState.update {
      it.copy(
        buildState =
          it.buildState.copy(
            isBuilding = false,
            statusBanner = "Build monitoring paused by user",
          ),
      )
    }
  }

  fun approvePreBuildPrepAndContinue() {
    val proposals = _uiState.value.buildState.pendingPreBuildPrep
    viewModelScope.launch {
      applyProposedChanges(proposals, clearAiResult = false)
      _uiState.update {
        it.copy(
          buildState =
            it.buildState.copy(
              pendingPreBuildPrep = emptyList(),
              pendingPreBuildExplanation = "",
            ),
        )
      }
      runAndBuildApk(skipAiPrepCheck = true)
    }
  }

  fun skipPreBuildPrepAndContinue() {
    _uiState.update {
      it.copy(
        buildState =
          it.buildState.copy(
            pendingPreBuildPrep = emptyList(),
            pendingPreBuildExplanation = "",
          ),
      )
    }
    runAndBuildApk(skipAiPrepCheck = true)
  }

  fun analyzeFailedBuildWithGeminiBuildModel() {
    launchFailureDiagnosisWithAi(silentIfUnavailable = false)
  }

  private fun launchFailureDiagnosisWithAi(silentIfUnavailable: Boolean) {
    val project = _uiState.value.activeProject ?: return
    val latest = _uiState.value.buildState.latestResult
    val rawLogs = latest?.buildLogs.orEmpty()
    val parsed = latest?.parsedErrors.orEmpty()
    val summaryPrefix =
      if (parsed.isNotEmpty()) {
        "PARSED MAIN ERRORS:\n" + BuildLogParser.formatAllErrorsForCopy(parsed) + "\n\n"
      } else {
        ""
      }
    val logsForAi =
      (summaryPrefix + rawLogs.takeLast(16000)).ifBlank {
        "No log archive returned from GitHub Actions."
      }

    viewModelScope.launch {
      val provider = _uiState.value.geminiState.activeProvider
      val key =
        vault.getAiProviderKey(provider) ?: vault.getAllAiProviderKeys().entries.firstOrNull()?.value
      if (key.isNullOrBlank()) {
        if (!silentIfUnavailable) {
          showMessage("Configure an AI API key in AI Studio to use AI Error Repair.")
        }
        return@launch
      }
      if (_uiState.value.geminiState.autoDiscoveredModels.isEmpty()) {
        discoverAiProviderModelsInternal(key, provider, bypassCache = false)
      }
      val candidates = resolveCandidateModelOrder()
      val primaryModelId = candidates.firstOrNull().orEmpty()
      if (primaryModelId.isBlank()) {
        if (!silentIfUnavailable) {
          showMessage("No available AI models in this session. Tap Refresh models in AI Studio.")
        }
        return@launch
      }

      _uiState.update {
        it.copy(buildState = it.buildState.copy(isAnalyzingFailure = true))
      }
      val analysisRes =
        geminiEngine.analyzeBuildFailureWithProvider(
          provider = provider,
          apiKey = key,
          modelId = primaryModelId,
          customBaseUrl = preferences.value.customOpenAiBaseUrl,
          project = project,
          buildLogs = logsForAi,
          fallbackModelIds = candidates.drop(1),
          onModelAttempting = { activeModel ->
            _uiState.update { s ->
              s.copy(
                geminiState =
                  s.geminiState.copy(
                    activeStatusLine = "Using $activeModel",
                    unavailableModelIds = geminiClient.getSessionUnavailableModels(),
                  ),
              )
            }
          },
        )
      analysisRes
        .onSuccess { res ->
          prefsRepo.setLastWorkingGeminiModel(res.modelUsed)
          prefsRepo.setBuildCodingModel(res.modelUsed)
          _uiState.update { s ->
            s.copy(
              buildState =
                s.buildState.copy(
                  isAnalyzingFailure = false,
                  pendingBuildFixes = res.proposedChanges,
                  pendingBuildFixExplanation = res.explanationMarkdown,
                ),
              geminiState =
                s.geminiState.copy(
                  activeStatusLine = "Using ${res.modelUsed}",
                  unavailableModelIds = geminiClient.getSessionUnavailableModels(),
                ),
            )
          }
          if (!silentIfUnavailable) {
            speakIfVoiceEnabled("Proposed ${res.proposedChanges.size} build fixes. Review before rebuilding.")
          }
        }
        .onFailure { err ->
          _uiState.update { s ->
            s.copy(
              buildState =
                s.buildState.copy(
                  isAnalyzingFailure = false,
                  pendingBuildFixExplanation =
                    if (s.buildState.pendingBuildFixExplanation.isBlank()) {
                      "AI diagnosis unavailable: ${err.message.orEmpty()}"
                    } else {
                      s.buildState.pendingBuildFixExplanation
                    },
                ),
              geminiState =
                s.geminiState.copy(
                  unavailableModelIds = geminiClient.getSessionUnavailableModels(),
                ),
            )
          }
        }
    }
  }

  fun approveBuildFixesAndRebuild() {
    val fixes = _uiState.value.buildState.pendingBuildFixes
    if (fixes.isEmpty()) return
    viewModelScope.launch {
      applyProposedChanges(fixes, clearAiResult = false)
      _uiState.update {
        it.copy(
          buildState =
            it.buildState.copy(
              pendingBuildFixes = emptyList(),
              pendingBuildFixExplanation = "",
            ),
        )
      }
      runAndBuildApk(skipAiPrepCheck = true)
    }
  }

  fun discardBuildFixes() {
    _uiState.update {
      it.copy(
        buildState =
          it.buildState.copy(
            pendingBuildFixes = emptyList(),
            pendingBuildFixExplanation = "",
          ),
      )
    }
  }

  fun downloadArtifact(
    historyId: Long,
    artifactId: Long,
    preferredName: String,
    onDownloaded: ((File) -> Unit)? = null,
  ) {
    viewModelScope.launch {
      val ghConfig = vault.getGitHubConfig()
      if (ghConfig == null || !ghConfig.isComplete) {
        showMessage("GitHub configuration is missing.")
        return@launch
      }
      _uiState.update {
        it.copy(
          buildState =
            it.buildState.copy(isDownloadingArtifactId = artifactId, downloadProgress = 0.05f),
        )
      }
      val outDir = File(getApplication<Application>().filesDir, "apks")
      val res =
        githubClient.downloadAndExtractApkArtifact(
          config = ghConfig,
          artifactId = artifactId,
          outputDir = outDir,
          preferredFileName = preferredName,
          onProgress = { prog ->
            _uiState.update { s ->
              s.copy(buildState = s.buildState.copy(downloadProgress = prog))
            }
          },
        )
      res
        .onSuccess { file ->
          buildHistoryDao.updateLocalApkPath(historyId, file.absolutePath)
          inspectDownloadedApk(file)
          _uiState.update { state ->
            val updatedLatest =
              if (state.buildState.latestResult?.historyId == historyId) {
                state.buildState.latestResult.copy(localApkFilePath = file.absolutePath)
              } else {
                state.buildState.latestResult
              }
            state.copy(
              buildState =
                state.buildState.copy(
                  isDownloadingArtifactId = null,
                  downloadProgress = 1f,
                  latestResult = updatedLatest,
                ),
            )
          }
          showMessage("Downloaded ${file.name}")
          onDownloaded?.invoke(file)
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(
              buildState =
                it.buildState.copy(isDownloadingArtifactId = null, downloadProgress = 0f),
            )
          }
          showMessage("Download failed: ${err.message}")
        }
    }
  }

  fun deleteBuildHistoryItem(id: Long) {
    viewModelScope.launch { buildHistoryDao.deleteById(id) }
  }
  // endregion

  // region Settings & Security
  fun updateEditorSettings(
    fontSizeSp: Int,
    autoIndent: Boolean,
    showLineNumbers: Boolean,
    wordWrap: Boolean,
    tabSize: Int,
    fontOption: EditorFontOption? = null,
    syntaxThemePreset: SyntaxThemePreset? = null,
    autoSaveEnabled: Boolean? = null,
    autoSaveIntervalSeconds: Int? = null,
    codeFoldingEnabled: Boolean? = null,
  ) {
    viewModelScope.launch {
      prefsRepo.updateEditorSettings(
        fontSizeSp,
        autoIndent,
        showLineNumbers,
        wordWrap,
        tabSize,
        fontOption,
        syntaxThemePreset,
        autoSaveEnabled,
        autoSaveIntervalSeconds,
        codeFoldingEnabled,
      )
    }
  }

  fun updateThemeSettings(
    accentTheme: NeonAccentTheme,
    glassOpacityPercent: Int,
    themeMode: AppThemeMode? = null,
  ) {
    viewModelScope.launch {
      prefsRepo.updateThemeSettings(accentTheme, glassOpacityPercent, themeMode)
    }
  }

  fun updateBuildAndNotificationSettings(
    pollSeconds: Int,
    autoDownloadApk: Boolean,
    notificationsEnabled: Boolean,
    aiAssistBuildsEnabled: Boolean? = null,
    defaultBuildType: String? = null,
  ) {
    viewModelScope.launch {
      prefsRepo.updateBuildAndNotificationSettings(
        pollSeconds,
        autoDownloadApk,
        notificationsEnabled,
        aiAssistBuildsEnabled,
        defaultBuildType,
      )
    }
  }

  fun updateVoiceSettings(enabled: Boolean, voiceName: String, speed: Float, volume: Float) {
    viewModelScope.launch {
      prefsRepo.updateVoiceSettings(enabled, voiceName, speed, volume)
    }
  }

  fun updateCustomOpenAiEndpoint(baseUrl: String, modelHint: String) {
    viewModelScope.launch { prefsRepo.updateCustomOpenAiEndpoint(baseUrl, modelHint) }
  }

  fun saveReleaseSigningConfig(config: ReleaseSigningConfig) {
    viewModelScope.launch {
      vault.saveReleaseSigningConfig(config)
      showMessage("Release signing keystore saved in Keystore vault")
    }
  }

  fun clearReleaseSigningConfig() {
    viewModelScope.launch {
      vault.clearReleaseSigningConfig()
      showMessage("Cleared release signing credentials")
    }
  }

  fun setExternalWorkspaceTree(treeUri: String, label: String) {
    viewModelScope.launch {
      prefsRepo.setExternalWorkspaceTree(treeUri, label)
      val current = _uiState.value.activeProject
      if (current != null && treeUri.isNotBlank()) {
        projectRepo.saveProject(current, workspaceTreeUri = treeUri)
      }
      showMessage(
        if (treeUri.isBlank()) "Unlinked shared phone storage folder"
        else "Linked phone storage folder: ${label.ifBlank { "Selected Folder" }}",
      )
    }
  }

  fun generateAiProjectBlueprintForCreation(
    ideaPrompt: String,
    preferredLanguage: ProgrammingLanguage,
    minSdk: Int,
    compileSdk: Int,
    targetSdk: Int,
  ) {
    if (ideaPrompt.isBlank()) return
    viewModelScope.launch {
      val provider = _uiState.value.geminiState.activeProvider
      val key =
        vault.getAiProviderKey(provider) ?: vault.getAllAiProviderKeys().entries.firstOrNull()?.value
      if (key.isNullOrBlank()) {
        _uiState.update {
          it.copy(
            aiProjectDraftState =
              AiProjectDraftState(
                isGenerating = false,
                errorMessage = "Configure an AI API key in AI Studio first.",
              ),
          )
        }
        return@launch
      }
      _uiState.update {
        it.copy(
          aiProjectDraftState =
            AiProjectDraftState(
              isGenerating = true,
              statusMessage = "Discovering AI models & designing project...",
            ),
        )
      }
      if (_uiState.value.geminiState.autoDiscoveredModels.isEmpty()) {
        discoverAiProviderModelsInternal(key, provider, bypassCache = false)
      }
      val candidates = resolveCandidateModelOrder()
      if (candidates.isEmpty()) {
        _uiState.update {
          it.copy(
            aiProjectDraftState =
              AiProjectDraftState(
                isGenerating = false,
                errorMessage = "No available AI model found. Refresh models in AI Studio.",
              ),
          )
        }
        return@launch
      }
      val blueprintRes =
        geminiEngine.generateSmartProjectBlueprint(
          provider = provider,
          apiKey = key,
          candidateModelIds = candidates,
          customBaseUrl = preferences.value.customOpenAiBaseUrl,
          ideaPrompt = ideaPrompt,
          preferredLanguage = preferredLanguage,
          minSdk = minSdk,
          compileSdk = compileSdk,
          targetSdk = targetSdk,
          onModelAttempting = { activeModel ->
            _uiState.update { s ->
              s.copy(
                geminiState = s.geminiState.copy(activeStatusLine = "Using $activeModel"),
                aiProjectDraftState =
                  s.aiProjectDraftState.copy(
                    statusMessage = "Using $activeModel to generate project files...",
                  ),
              )
            }
          },
        )
      blueprintRes
        .onSuccess { bp ->
          prefsRepo.setLastWorkingGeminiModel(bp.modelUsed)
          _uiState.update { s ->
            s.copy(
              geminiState = s.geminiState.copy(activeStatusLine = "Using ${bp.modelUsed}"),
              aiProjectDraftState =
                AiProjectDraftState(
                  isGenerating = false,
                  statusMessage = "Ready (${bp.modelUsed}): ${bp.summary}",
                  blueprint = bp,
                ),
            )
          }
        }
        .onFailure { err ->
          _uiState.update { s ->
            s.copy(
              aiProjectDraftState =
                AiProjectDraftState(
                  isGenerating = false,
                  errorMessage = err.message ?: "Failed to generate project blueprint.",
                ),
            )
          }
        }
    }
  }

  fun clearAiProjectBlueprint() {
    _uiState.update { it.copy(aiProjectDraftState = AiProjectDraftState()) }
  }

  fun clearAllVaultSecrets() {
    viewModelScope.launch {
      vault.clearGitHubConfig()
      vault.clearGeminiApiKey()
      vault.clearReleaseSigningConfig()
      _uiState.update {
        it.copy(
          geminiState = GeminiSetupState(),
          snackbarMessage = "Cleared all encrypted secrets from Keystore vault",
        )
      }
    }
  }
  // endregion
}
