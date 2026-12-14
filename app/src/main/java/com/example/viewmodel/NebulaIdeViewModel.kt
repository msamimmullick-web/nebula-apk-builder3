package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiCodingAction
import com.example.ai.DiscoveredGeminiModel
import com.example.ai.GeminiApiClient
import com.example.ai.GeminiCodingEngine
import com.example.ai.GeminiDiscoveryResult
import com.example.ai.GeminiGenerationResult
import com.example.ai.ModelTierStatus
import com.example.ai.ProposedFileChange
import com.example.data.db.BuildHistoryEntity
import com.example.data.db.NebulaDatabase
import com.example.data.prefs.IdePreferences
import com.example.data.prefs.IdePreferencesRepository
import com.example.data.prefs.NeonAccentTheme
import com.example.github.BuildMonitorStages
import com.example.github.BuildNotificationHelper
import com.example.github.BuildResultSummary
import com.example.github.GitHubApiClient
import com.example.github.GitHubArtifactInfo
import com.example.github.GitHubValidationResult
import com.example.github.StageState
import com.example.project.AndroidProject
import com.example.project.ProjectFile
import com.example.project.ProjectMode
import com.example.project.ProjectRepository
import com.example.project.ProjectScaffolder
import com.example.project.ProjectSummary
import com.example.security.ConfigDiscoveryResult
import com.example.security.ConfigSource
import com.example.security.GitHubConfig
import com.example.security.GitHubPublicStatus
import com.example.security.SecureVaultRepository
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
import java.io.File
import java.io.InputStream
import java.io.OutputStream

class NebulaIdeViewModel(application: Application) : AndroidViewModel(application) {

  private val vault = SecureVaultRepository(application)
  private val prefsRepo = IdePreferencesRepository(application)
  private val projectRepo = ProjectRepository(application)
  private val buildHistoryDao = NebulaDatabase.getInstance(application).buildHistoryDao()
  private val geminiClient = GeminiApiClient()
  private val geminiEngine = GeminiCodingEngine(geminiClient)
  private val githubClient = GitHubApiClient()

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

  val githubStatus: StateFlow<GitHubPublicStatus> = vault.githubStatus
  val hasGeminiKey: StateFlow<Boolean> = vault.hasGeminiKey
  val discoveryNotice: StateFlow<String?> = vault.discoveryNotice

  private var buildMonitorJob: Job? = null

  init {
    bootstrapApp()
  }

  private fun bootstrapApp() {
    viewModelScope.launch {
      // 1. Inspect and migrate any accessible legacy GitHub APK Builder configuration
      val discovery = vault.discoverAndMigrateExistingConfig()
      _uiState.update { it.copy(configDiscoveryResult = discovery) }

      // 2. Load projects or create clean starter Java project
      projectRepo.refreshProjectList()
      val prefs = prefsRepo.preferencesFlow.first()
      val summaries = projectRepo.projects.value
      val targetId =
        prefs.activeProjectId.takeIf { id -> summaries.any { it.id == id } }
          ?: summaries.firstOrNull()?.id

      val loadedProject =
        if (targetId != null) {
          projectRepo.openProject(targetId)
        } else {
          projectRepo.createProject(
            name = "HelloNebula",
            packageName = "com.nebula.hello",
            mode = ProjectMode.SINGLE_JAVA,
          )
        }
      loadedProject?.let { openProjectInEditor(it) }

      // 3. Check Gemini API Key & auto-discover models if already stored
      val savedGeminiKey = vault.getGeminiApiKey()
      if (savedGeminiKey.isNullOrBlank()) {
        if (!prefs.firstLaunchGeminiPromptDismissed) {
          _uiState.update { it.copy(showFirstLaunchGeminiDialog = true) }
        }
      } else {
        refreshGeminiModelsInternal(savedGeminiKey)
      }
    }
  }

  // region Snackbar & Notices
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

  // region Project Management
  fun createNewProject(name: String, packageName: String, mode: ProjectMode) {
    viewModelScope.launch {
      saveActiveProjectIfDirty()
      val created = projectRepo.createProject(name, packageName, mode)
      openProjectInEditor(created)
      showMessage("Created ${mode.label}: ${created.name}")
    }
  }

  fun openProject(projectId: String) {
    viewModelScope.launch {
      saveActiveProjectIfDirty()
      val project = projectRepo.openProject(projectId) ?: return@launch
      openProjectInEditor(project)
      showMessage("Opened ${project.name}")
    }
  }

  private suspend fun openProjectInEditor(project: AndroidProject) {
    prefsRepo.setActiveProjectId(project.id)
    val defaultFile =
      project.files.firstOrNull { it.relativePath.endsWith("MainActivity.java") }
        ?: project.files.firstOrNull()
    val tabs =
      if (defaultFile != null) {
        listOf(
          EditorTabState(
            relativePath = defaultFile.relativePath,
            content = defaultFile.content,
            diagnostics = ProjectScaffolder.analyzeFile(defaultFile),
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
      )
    }
  }

  fun saveActiveProject() {
    viewModelScope.launch {
      val saved = saveActiveProjectIfDirty()
      if (saved) showMessage("Project saved")
    }
  }

  private suspend fun saveActiveProjectIfDirty(): Boolean {
    val current = _uiState.value.activeProject ?: return false
    val tabsMap = _uiState.value.openTabs.associateBy { it.relativePath }
    val updatedFiles =
      current.files.map { f ->
        tabsMap[f.relativePath]?.let { tab -> f.copy(content = tab.content) } ?: f
      }
    var updatedProject = current.copy(files = updatedFiles)
    if (updatedProject.mode == ProjectMode.SINGLE_JAVA) {
      updatedProject = ProjectScaffolder.ensureSingleJavaSupportFiles(updatedProject)
    }
    projectRepo.saveProject(updatedProject)
    _uiState.update { state ->
      state.copy(
        activeProject = updatedProject,
        openTabs = state.openTabs.map { it.copy(isDirty = false) },
      )
    }
    return true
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
      projectRepo.deleteProject(projectId)
      if (_uiState.value.activeProject?.id == projectId) {
        val next = projectRepo.projects.value.firstOrNull()
        if (next != null) {
          projectRepo.openProject(next.id)?.let { openProjectInEditor(it) }
        } else {
          val fallback =
            projectRepo.createProject("HelloNebula", "com.nebula.hello", ProjectMode.SINGLE_JAVA)
          openProjectInEditor(fallback)
        }
      }
      showMessage("Project deleted")
    }
  }

  fun importProjectZip(projectName: String, inputStream: InputStream) {
    viewModelScope.launch {
      val res = projectRepo.importProjectFromZip(projectName, inputStream)
      res.onSuccess { imported ->
        openProjectInEditor(imported)
        showMessage("Imported ${imported.name} (${imported.files.size} files)")
      }.onFailure { err ->
        showMessage("Import failed: ${err.message}")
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
  // endregion

  // region Editor & File Explorer
  fun toggleFileExplorer(open: Boolean? = null) {
    _uiState.update { it.copy(isFileExplorerOpen = open ?: !it.isFileExplorerOpen) }
  }

  fun openFileTab(relativePath: String) {
    val project = _uiState.value.activeProject ?: return
    val existingTab = _uiState.value.openTabs.firstOrNull { it.relativePath == relativePath }
    if (existingTab != null) {
      _uiState.update { it.copy(activeTabPath = relativePath, isFileExplorerOpen = false) }
      return
    }
    val file = project.files.firstOrNull { it.relativePath == relativePath } ?: return
    val newTab =
      EditorTabState(
        relativePath = file.relativePath,
        content = file.content,
        diagnostics = ProjectScaffolder.analyzeFile(file),
      )
    _uiState.update {
      it.copy(
        openTabs = it.openTabs + newTab,
        activeTabPath = file.relativePath,
        isFileExplorerOpen = false,
      )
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

    _uiState.update { state ->
      val updatedTabs =
        state.openTabs.map { tab ->
          if (tab.relativePath != activePath) {
            tab
          } else if (tab.content == newContent) {
            tab
          } else {
            val nextUndo =
              if (recordUndo) (tab.undoStack + tab.content).takeLast(40) else tab.undoStack
            val diags = ProjectScaffolder.analyzeFile(fileTemplate.copy(content = newContent))
            tab.copy(
              content = newContent,
              isDirty = true,
              undoStack = nextUndo,
              redoStack = if (recordUndo) emptyList() else tab.redoStack,
              diagnostics = diags,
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
  }

  fun undoActiveTab() {
    val active = _uiState.value.activeTab ?: return
    if (active.undoStack.isEmpty()) return
    val previous = active.undoStack.last()
    val project = _uiState.value.activeProject ?: return
    val fileTemplate = project.files.firstOrNull { it.relativePath == active.relativePath } ?: return

    _uiState.update { state ->
      val updatedTabs =
        state.openTabs.map { tab ->
          if (tab.relativePath != active.relativePath) {
            tab
          } else {
            tab.copy(
              content = previous,
              isDirty = true,
              undoStack = tab.undoStack.dropLast(1),
              redoStack = (tab.redoStack + tab.content).takeLast(40),
              diagnostics = ProjectScaffolder.analyzeFile(fileTemplate.copy(content = previous)),
            )
          }
        }
      state.copy(openTabs = updatedTabs)
    }
  }

  fun redoActiveTab() {
    val active = _uiState.value.activeTab ?: return
    if (active.redoStack.isEmpty()) return
    val next = active.redoStack.last()
    val project = _uiState.value.activeProject ?: return
    val fileTemplate = project.files.firstOrNull { it.relativePath == active.relativePath } ?: return

    _uiState.update { state ->
      val updatedTabs =
        state.openTabs.map { tab ->
          if (tab.relativePath != active.relativePath) {
            tab
          } else {
            tab.copy(
              content = next,
              isDirty = true,
              undoStack = (tab.undoStack + tab.content).takeLast(40),
              redoStack = tab.redoStack.dropLast(1),
              diagnostics = ProjectScaffolder.analyzeFile(fileTemplate.copy(content = next)),
            )
          }
        }
      state.copy(openTabs = updatedTabs)
    }
  }

  fun formatActiveTab() {
    val active = _uiState.value.activeTab ?: return
    val file =
      _uiState.value.activeProject?.files?.firstOrNull { it.relativePath == active.relativePath }
        ?: return
    val formatted = ProjectScaffolder.formatCode(active.content, file.language, preferences.value.tabSize)
    updateActiveTabContent(formatted)
    showMessage("Formatted ${file.fileName}")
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
      openFileTab(cleanPath)
      showMessage("Created $cleanPath")
    }
  }

  fun deleteProjectFile(relativePath: String) {
    viewModelScope.launch {
      val project = _uiState.value.activeProject ?: return@launch
      if (project.mode == ProjectMode.SINGLE_JAVA && relativePath.endsWith("MainActivity.java")) {
        showMessage("MainActivity.java is required in Single Java Mode")
        return@launch
      }
      val updated = project.copy(files = project.files.filterNot { it.relativePath == relativePath })
      projectRepo.saveProject(updated)
      closeFileTab(relativePath)
      _uiState.update { it.copy(activeProject = updated) }
      showMessage("Deleted $relativePath")
    }
  }
  // endregion

  // region GitHub Configuration & Atomic Replacement
  fun openChangeConfigurationSheet() {
    // Requirement 4: Never prefill or show previous secret values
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
      // Auto-parse owner & repo if user enters owner/repo shorthand or full GitHub URI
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
      state.copy(
        changeConfigDraft =
          withParsed.copy(
            errorMessage = null,
          ),
      )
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
                  connectionMessage = res.reason,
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
      val wfId =
        GitHubConfig(workflowUri = draft.workflowUri).workflowIdentifier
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

  /**
   * Validates token, repository, and workflow first; ONLY replaces active encrypted config
   * if all validations pass. Preserves previous working configuration on any failure.
   */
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

      // Auto-provision .github/workflows/android-build.yml (and branch if repo is empty)
      val autoProvisionRes =
        githubClient.ensureRepoAndWorkflowReady(
          token = draft.accessToken,
          owner = owner,
          repo = repo,
          branch = branch,
          workflowFileName = workflowFileName,
          workflowYaml = ProjectScaffolder.generateGitHubActionsWorkflowYaml(),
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
      showMessage("GitHub connected & build workflow ready!")
    }
  }
  // endregion

  // region Gemini API Configuration & Model Discovery
  fun testAndSaveGeminiApiKey(apiKeyInput: String, saveAfterTest: Boolean) {
    val clean = apiKeyInput.trim()
    if (clean.isBlank()) {
      _uiState.update {
        it.copy(
          geminiState =
            it.geminiState.copy(
              connectionMessage = "Enter a valid Gemini API key.",
              isError = true,
            ),
        )
      }
      return
    }
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          geminiState =
            it.geminiState.copy(
              isTesting = true,
              connectionMessage = "Discovering accessible Gemini models...",
              isError = false,
            ),
        )
      }
      when (val res = geminiClient.discoverModels(clean)) {
        is GeminiDiscoveryResult.Failure -> {
          _uiState.update {
            it.copy(
              geminiState =
                it.geminiState.copy(
                  isTesting = false,
                  connectionMessage = res.message,
                  isError = true,
                ),
            )
          }
        }
        is GeminiDiscoveryResult.Success -> {
          if (saveAfterTest) {
            vault.saveGeminiApiKey(clean)
            prefsRepo.dismissFirstLaunchGeminiPrompt()
          }
          applyDiscoveredModels(res.models, saved = saveAfterTest)
        }
      }
    }
  }

  fun refreshGeminiModels() {
    viewModelScope.launch {
      val key = vault.getGeminiApiKey()
      if (key.isNullOrBlank()) {
        _uiState.update {
          it.copy(
            geminiState =
              it.geminiState.copy(
                connectionMessage = "Save a Gemini API key first to discover models.",
                isError = true,
              ),
          )
        }
        return@launch
      }
      refreshGeminiModelsInternal(key)
    }
  }

  private suspend fun refreshGeminiModelsInternal(apiKey: String) {
    _uiState.update {
      it.copy(geminiState = it.geminiState.copy(isRefreshingModels = true, isError = false))
    }
    when (val res = geminiClient.discoverModels(apiKey)) {
      is GeminiDiscoveryResult.Failure -> {
        _uiState.update {
          it.copy(
            geminiState =
              it.geminiState.copy(
                isRefreshingModels = false,
                connectionMessage = res.message,
                isError = true,
              ),
          )
        }
      }
      is GeminiDiscoveryResult.Success -> applyDiscoveredModels(res.models, saved = false)
    }
  }

  private suspend fun applyDiscoveredModels(
    models: List<DiscoveredGeminiModel>,
    saved: Boolean,
  ) {
    val genCount = models.count { it.supportsContentGeneration }
    val currentPrefs = prefsRepo.preferencesFlow.first()
    // Auto-select sensible defaults only if none selected yet
    if (currentPrefs.generalCodingModelId.isBlank()) {
      models.firstOrNull { it.isEligibleForGeneralRole }?.let {
        prefsRepo.setGeneralCodingModel(it.id)
      }
    }
    if (currentPrefs.buildCodingModelId.isBlank()) {
      models
        .firstOrNull { it.isEligibleForBuildRole && it.tierStatus == ModelTierStatus.FREE_TIER_ELIGIBLE }
        ?.let { prefsRepo.setBuildCodingModel(it.id) }
        ?: models.firstOrNull { it.isEligibleForBuildRole }?.let {
          prefsRepo.setBuildCodingModel(it.id)
        }
    }

    val statusText =
      if (saved) {
        "API key encrypted in Keystore. Discovered $genCount content-generation models."
      } else {
        "Discovered ${models.size} models ($genCount support generateContent)."
      }
    _uiState.update {
      it.copy(
        showFirstLaunchGeminiDialog = if (saved) false else it.showFirstLaunchGeminiDialog,
        geminiState =
          it.geminiState.copy(
            isTesting = false,
            isRefreshingModels = false,
            discoveredModels = models,
            connectionMessage = statusText,
            isError = false,
          ),
      )
    }
  }

  fun probeModelQuota(modelId: String) {
    viewModelScope.launch {
      val key = vault.getGeminiApiKey() ?: return@launch
      val res = geminiClient.testModelQuota(key, modelId)
      _uiState.update { state ->
        val updatedModels =
          state.geminiState.discoveredModels.map { m ->
            if (m.id != modelId) {
              m
            } else {
              when (res) {
                is GeminiGenerationResult.Success -> m
                is GeminiGenerationResult.Failure ->
                  if (res.isQuotaExceeded) m.copy(tierStatus = ModelTierStatus.QUOTA_EXHAUSTED)
                  else m
              }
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
      showMessage("General Coding Model set to $modelId")
    }
  }

  fun selectBuildCodingModel(model: DiscoveredGeminiModel) {
    if (!model.isEligibleForBuildRole) {
      showMessage("${model.displayName} is not eligible for the Gemini Build Coding Model role.")
      return
    }
    viewModelScope.launch {
      prefsRepo.setBuildCodingModel(model.id)
      showMessage("Gemini Build Coding Model set to ${model.id}")
    }
  }
  // endregion

  // region AI Coding Assistant (General Coding Role)
  fun selectAiAction(action: AiCodingAction) {
    _uiState.update { it.copy(aiState = it.aiState.copy(selectedAction = action)) }
  }

  fun runAiCodingPrompt(instruction: String) {
    val project = _uiState.value.activeProject ?: return
    val modelId = preferences.value.generalCodingModelId
    viewModelScope.launch {
      val apiKey = vault.getGeminiApiKey()
      if (apiKey.isNullOrBlank()) {
        _uiState.update {
          it.copy(
            aiState =
              it.aiState.copy(errorMessage = "Configure your Gemini API Key first."),
          )
        }
        return@launch
      }
      saveActiveProjectIfDirty()
      _uiState.update { it.copy(aiState = it.aiState.copy(isRunning = true, errorMessage = null)) }
      val result =
        geminiEngine.runGeneralCodingTask(
          apiKey = apiKey,
          modelId = modelId,
          action = _uiState.value.aiState.selectedAction,
          userInstruction = instruction,
          project = _uiState.value.activeProject ?: project,
          activeFilePath = _uiState.value.activeTabPath,
        )
      result
        .onSuccess { aiRes ->
          _uiState.update { state ->
            val q = state.geminiState.quotaSnapshot
            state.copy(
              aiState = state.aiState.copy(isRunning = false, lastResult = aiRes),
              geminiState =
                state.geminiState.copy(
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
        }
        .onFailure { err ->
          _uiState.update { state ->
            state.copy(
              aiState = state.aiState.copy(isRunning = false, errorMessage = err.message),
            )
          }
        }
    }
  }

  fun applyProposedChanges(changes: List<ProposedFileChange>, clearAiResult: Boolean = true) {
    viewModelScope.launch {
      val project = _uiState.value.activeProject ?: return@launch
      val fileMap = project.files.associateBy { it.relativePath }.toMutableMap()
      for (change in changes) {
        fileMap[change.relativePath] =
          ProjectFile(
            relativePath = change.relativePath,
            content = change.proposedContent,
            isAutoManaged = false,
          )
      }
      var updatedProject =
        project.copy(files = fileMap.values.sortedBy { it.relativePath })
      if (updatedProject.mode == ProjectMode.SINGLE_JAVA) {
        updatedProject = ProjectScaffolder.ensureSingleJavaSupportFiles(updatedProject)
      }
      projectRepo.saveProject(updatedProject)

      _uiState.update { state ->
        val updatedTabs =
          state.openTabs.map { tab ->
            val applied = changes.firstOrNull { it.relativePath == tab.relativePath }
            if (applied != null) {
              val f = ProjectFile(applied.relativePath, applied.proposedContent)
              tab.copy(
                content = applied.proposedContent,
                isDirty = false,
                undoStack = (tab.undoStack + tab.content).takeLast(40),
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
          aiState =
            if (clearAiResult) state.aiState.copy(lastResult = null) else state.aiState,
        )
      }
      changes.firstOrNull()?.let { openFileTab(it.relativePath) }
      showMessage("Applied ${changes.size} file change(s)")
    }
  }

  fun discardAiProposals() {
    _uiState.update { it.copy(aiState = it.aiState.copy(lastResult = null)) }
  }
  // endregion

  // region GitHub Cloud APK Build & Error Fixing (Build Coding Role)
  fun runAndBuildApk(skipAiPrepCheck: Boolean = false) {
    buildMonitorJob?.cancel()
    buildMonitorJob =
      viewModelScope.launch {
        saveActiveProjectIfDirty()
        var project = _uiState.value.activeProject
        if (project == null) {
          showMessage("Open or create a project first.")
          return@launch
        }
        if (project.mode == ProjectMode.SINGLE_JAVA) {
          project = ProjectScaffolder.ensureSingleJavaSupportFiles(project)
          projectRepo.saveProject(project)
          _uiState.update { it.copy(activeProject = project) }
        }

        // 1. Validate project structure & static diagnostics
        val validationErrors = ProjectScaffolder.validateProject(project)
        if (validationErrors.isNotEmpty()) {
          _uiState.update {
            it.copy(
              buildState =
                BuildWorkflowState(
                  isBuilding = false,
                  statusBanner = "Project Validation Failed",
                  errorMessage = validationErrors.joinToString("\n"),
                ),
            )
          }
          return@launch
        }

        // 2. Enforce Requirement 6: Check Gemini Build Coding Model eligibility
        val buildModelRes =
          geminiEngine.validateBuildModelEligibility(
            selectedBuildModelId = preferences.value.buildCodingModelId,
            discoveredModels = _uiState.value.geminiState.discoveredModels,
          )
        val buildModel =
          buildModelRes.getOrElse { err ->
            _uiState.update {
              it.copy(
                buildState =
                  BuildWorkflowState(
                    isBuilding = false,
                    statusBanner = "Build Stopped: Gemini Build Coding Model Required",
                    errorMessage = err.message,
                  ),
              )
            }
            return@launch
          }

        val apiKey = vault.getGeminiApiKey()
        if (apiKey.isNullOrBlank()) {
          _uiState.update {
            it.copy(
              buildState =
                BuildWorkflowState(
                  isBuilding = false,
                  statusBanner = "Gemini API Key Missing",
                  errorMessage = "Configure your Gemini API Key before running build preparation.",
                ),
            )
          }
          return@launch
        }

        // 3. Load encrypted GitHub Configuration
        val ghConfig = vault.getGitHubConfig()
        if (ghConfig == null || !ghConfig.isComplete) {
          _uiState.update {
            it.copy(
              buildState =
                BuildWorkflowState(
                  isBuilding = false,
                  statusBanner = "GitHub Configuration Required",
                  errorMessage =
                    "Go to Settings -> GitHub Configuration -> CHANGE CONFIGURATION to connect your repository and workflow.",
                ),
            )
          }
          return@launch
        }

        // 4. Gemini Build Coding Model Pre-Build Preparation
        if (!skipAiPrepCheck) {
          _uiState.update {
            it.copy(
              buildState =
                BuildWorkflowState(
                  isBuilding = true,
                  statusBanner = "Gemini Build Model (${buildModel.id}) analyzing project...",
                  stages = BuildMonitorStages(uploadStatus = StageState.IDLE),
                ),
            )
          }
          val prepRes = geminiEngine.prepareAndValidateBuildWithBuildModel(apiKey, buildModel, project)
          val prep = prepRes.getOrNull()
          if (prep != null && prep.proposedChanges.isNotEmpty()) {
            _uiState.update {
              it.copy(
                buildState =
                  BuildWorkflowState(
                    isBuilding = false,
                    statusBanner = "Build Preparation: Approval Required",
                    pendingPreBuildPrep = prep.proposedChanges,
                    pendingPreBuildExplanation = prep.explanationMarkdown,
                  ),
              )
            }
            return@launch
          }
        }

        // 5. Upload project to GitHub Repository URI
        _uiState.update {
          it.copy(
            buildState =
              BuildWorkflowState(
                isBuilding = true,
                statusBanner = "Uploading ${project.files.size} project files to GitHub...",
                stages = BuildMonitorStages(uploadStatus = StageState.IN_PROGRESS),
              ),
          )
        }
        val commitRes =
          githubClient.uploadProjectCommit(
            config = ghConfig,
            files = project.files,
            commitMessage = "Nebula IDE build: ${project.name} v${project.versionName}",
          )
        if (commitRes.isFailure) {
          _uiState.update {
            it.copy(
              buildState =
                BuildWorkflowState(
                  isBuilding = false,
                  statusBanner = "Repository Upload Failed",
                  errorMessage = commitRes.exceptionOrNull()?.message,
                  stages = BuildMonitorStages(uploadStatus = StageState.FAILED),
                ),
            )
          }
          return@launch
        }

        // 6. Trigger GitHub Actions Workflow
        val dispatchTime = System.currentTimeMillis()
        _uiState.update {
          it.copy(
            buildState =
              it.buildState.copy(
                statusBanner = "Triggering GitHub Actions workflow...",
                stages =
                  BuildMonitorStages(
                    uploadStatus = StageState.COMPLETED,
                    workflowStatus = StageState.IN_PROGRESS,
                  ),
              ),
          )
        }
        val dispatchRes = githubClient.triggerWorkflowDispatch(ghConfig, project.name)
        if (dispatchRes.isFailure) {
          _uiState.update {
            it.copy(
              buildState =
                BuildWorkflowState(
                  isBuilding = false,
                  statusBanner = "Workflow Dispatch Failed",
                  errorMessage = dispatchRes.exceptionOrNull()?.message,
                  stages =
                    BuildMonitorStages(
                      uploadStatus = StageState.COMPLETED,
                      workflowStatus = StageState.FAILED,
                    ),
                ),
            )
          }
          return@launch
        }

        // 7. Locate newly created run ID & poll real status
        var runId = 0L
        var attempts = 0
        while (runId == 0L && attempts < 18) {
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
                      "Workflow #${runSnap.runId}: ${runSnap.status} ${mapped.activeStepName}",
                    stages = mapped,
                  ),
              )
            }
          }
        }

        if (runId == 0L) {
          _uiState.update {
            it.copy(
              buildState =
                it.buildState.copy(
                  isBuilding = false,
                  statusBanner = "Workflow Run Not Detected",
                  errorMessage =
                    "GitHub Actions run was dispatched, but no active run appeared within 54s. Check your repository Actions tab.",
                ),
            )
          }
          return@launch
        }

        val pollIntervalMs = (preferences.value.autoPollBuildSeconds.coerceIn(3, 30) * 1000L)
        var finalSnapshot = githubClient.getWorkflowRunDetails(ghConfig, runId).getOrNull()
        var pollCount = 0
        while (finalSnapshot != null && finalSnapshot.status != "completed" && pollCount < 140) {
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
                    if (mapped.activeStepName.isNotBlank()) {
                      "Running: ${mapped.activeStepName}"
                    } else {
                      "GitHub Actions: ${finalSnapshot.status}"
                    },
                  stages = mapped,
                ),
            )
          }
        }

        if (finalSnapshot == null || finalSnapshot.status != "completed") {
          _uiState.update {
            it.copy(
              buildState =
                it.buildState.copy(
                  isBuilding = false,
                  statusBanner = "Build Monitoring Timed Out",
                  errorMessage = "Run #$runId is still running on GitHub Actions.",
                ),
            )
          }
          return@launch
        }

        // 8. Fetch real logs & artifacts on completion
        val succeeded = finalSnapshot.conclusion == "success"
        val logs = githubClient.fetchRunLogs(ghConfig, runId).getOrElse { "" }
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
              preferredFileName = "${project.name}-${project.versionName}.apk",
            )
          downloadedLocalPath = dl.getOrNull()?.absolutePath
        }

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
              logSummary = logs.takeLast(8000),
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
          )

        _uiState.update {
          it.copy(
            buildState =
              BuildWorkflowState(
                isBuilding = false,
                statusBanner =
                  if (succeeded) "BUILD SUCCESSFUL" else "Build Failed (${finalSnapshot.conclusion})",
                stages = finalStages,
                latestResult = resultSummary,
                errorMessage =
                  if (!succeeded) "GitHub Actions build failed. Use Gemini Build Model to inspect logs and propose fixes."
                  else null,
              ),
          )
        }

        if (preferences.value.buildNotificationsEnabled) {
          BuildNotificationHelper.notifyBuildFinished(
            context = getApplication(),
            projectName = project.name,
            succeeded = succeeded,
            detail =
              if (succeeded) "APK artifact ready for download"
              else "Build failed (${finalSnapshot.conclusion})",
          )
        }
      }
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
    val project = _uiState.value.activeProject ?: return
    val logs = _uiState.value.buildState.latestResult?.buildLogs.orEmpty()
    viewModelScope.launch {
      val buildModelRes =
        geminiEngine.validateBuildModelEligibility(
          selectedBuildModelId = preferences.value.buildCodingModelId,
          discoveredModels = _uiState.value.geminiState.discoveredModels,
        )
      val buildModel =
        buildModelRes.getOrElse { err ->
          showMessage(err.message ?: "Eligible Gemini Build Coding Model required.")
          return@launch
        }
      val apiKey = vault.getGeminiApiKey()
      if (apiKey.isNullOrBlank()) {
        showMessage("Gemini API key required.")
        return@launch
      }

      _uiState.update {
        it.copy(buildState = it.buildState.copy(isAnalyzingFailure = true, errorMessage = null))
      }
      val analysisRes =
        geminiEngine.analyzeBuildFailureAndProposeFixes(
          apiKey = apiKey,
          buildModel = buildModel,
          project = project,
          buildLogs = logs.ifBlank { "No log archive returned from GitHub Actions." },
        )
      analysisRes
        .onSuccess { res ->
          _uiState.update {
            it.copy(
              buildState =
                it.buildState.copy(
                  isAnalyzingFailure = false,
                  pendingBuildFixes = res.proposedChanges,
                  pendingBuildFixExplanation = res.explanationMarkdown,
                ),
            )
          }
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(
              buildState =
                it.buildState.copy(
                  isAnalyzingFailure = false,
                  errorMessage = err.message,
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
        it.copy(buildState = it.buildState.copy(isDownloadingArtifactId = artifactId))
      }
      val outDir = File(getApplication<Application>().filesDir, "apks")
      val res =
        githubClient.downloadAndExtractApkArtifact(
          config = ghConfig,
          artifactId = artifactId,
          outputDir = outDir,
          preferredFileName = preferredName,
        )
      res
        .onSuccess { file ->
          buildHistoryDao.updateLocalApkPath(historyId, file.absolutePath)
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
                  latestResult = updatedLatest,
                ),
            )
          }
          showMessage("Downloaded ${file.name}")
          onDownloaded?.invoke(file)
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(buildState = it.buildState.copy(isDownloadingArtifactId = null))
          }
          showMessage("Download failed: ${err.message}")
        }
    }
  }

  fun deleteBuildHistoryItem(id: Long) {
    viewModelScope.launch { buildHistoryDao.deleteById(id) }
  }
  // endregion

  // region Settings
  fun updateEditorSettings(
    fontSizeSp: Int,
    autoIndent: Boolean,
    showLineNumbers: Boolean,
    wordWrap: Boolean,
    tabSize: Int,
  ) {
    viewModelScope.launch {
      prefsRepo.updateEditorSettings(fontSizeSp, autoIndent, showLineNumbers, wordWrap, tabSize)
    }
  }

  fun updateThemeSettings(accentTheme: NeonAccentTheme, glassOpacityPercent: Int) {
    viewModelScope.launch { prefsRepo.updateThemeSettings(accentTheme, glassOpacityPercent) }
  }

  fun updateBuildAndNotificationSettings(
    pollSeconds: Int,
    autoDownloadApk: Boolean,
    notificationsEnabled: Boolean,
  ) {
    viewModelScope.launch {
      prefsRepo.updateBuildAndNotificationSettings(pollSeconds, autoDownloadApk, notificationsEnabled)
    }
  }

  fun clearAllVaultSecrets() {
    viewModelScope.launch {
      vault.clearGitHubConfig()
      vault.clearGeminiApiKey()
      _uiState.update {
        it.copy(
          geminiState = GeminiSetupState(),
          snackbarMessage = "Cleared encrypted GitHub & Gemini credentials from Keystore vault",
        )
      }
    }
  }
  // endregion
}
