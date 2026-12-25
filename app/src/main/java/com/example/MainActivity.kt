package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.github.BuildNotificationHelper
import com.example.ui.components.NebulaAtmosphereBackground
import com.example.ui.screens.AiEngineScreen
import com.example.ui.screens.BuildCenterScreen
import com.example.ui.screens.ChangeConfigurationDialog
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.FirstLaunchGeminiDialog
import com.example.ui.screens.ProjectsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StudioEditorScreen
import com.example.ui.screens.UploadProjectScreen
import com.example.ui.theme.LocalNebulaGlass
import com.example.ui.theme.NebulaIdeTheme
import com.example.viewmodel.NebulaIdeViewModel
import kotlinx.coroutines.delay

const val ROUTE_DASHBOARD = "dashboard"
const val ROUTE_STUDIO = "studio"
const val ROUTE_PROJECTS = "projects"
const val ROUTE_UPLOAD = "upload"
const val ROUTE_BUILD = "build"
const val ROUTE_AI = "ai"
const val ROUTE_SETTINGS = "settings"

private data class NavDestination(
  val route: String,
  val label: String,
  val icon: ImageVector,
)

class MainActivity : ComponentActivity() {
  private var latestRouteExtra: String? by mutableStateOf(null)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    latestRouteExtra = intent?.getStringExtra(BuildNotificationHelper.EXTRA_NAV_ROUTE)
    setContent {
      val viewModel: NebulaIdeViewModel = viewModel()
      LaunchedEffect(latestRouteExtra) {
        latestRouteExtra?.let { route ->
          viewModel.consumePendingNotificationRoute(route)
          latestRouteExtra = null
        }
      }
      NebulaIdeApp(viewModel = viewModel)
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    latestRouteExtra = intent.getStringExtra(BuildNotificationHelper.EXTRA_NAV_ROUTE)
  }
}

@Composable
fun NebulaIdeApp(viewModel: NebulaIdeViewModel) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val prefs by viewModel.preferences.collectAsStateWithLifecycle()
  val projects by viewModel.projects.collectAsStateWithLifecycle()
  val buildHistory by viewModel.buildHistory.collectAsStateWithLifecycle()
  val backups by viewModel.projectBackups.collectAsStateWithLifecycle()
  val snippets by viewModel.codeSnippets.collectAsStateWithLifecycle()
  val presets by viewModel.buildPresets.collectAsStateWithLifecycle()
  val githubStatus by viewModel.githubStatus.collectAsStateWithLifecycle()
  val hasGeminiKey by viewModel.hasGeminiKey.collectAsStateWithLifecycle()
  val configuredProviders by viewModel.configuredAiProviders.collectAsStateWithLifecycle()
  val hasReleaseSigning by viewModel.hasReleaseSigning.collectAsStateWithLifecycle()
  val discoveryNotice by viewModel.discoveryNotice.collectAsStateWithLifecycle()

  val context = LocalContext.current
  val navController = rememberNavController()
  val backStackEntry by navController.currentBackStackEntryAsState()
  val currentRoute = backStackEntry?.destination?.route ?: ROUTE_DASHBOARD
  val snackbarHostState = remember { SnackbarHostState() }
  var aiInitialSubTab by remember { mutableIntStateOf(0) }
  var showSplashOverlay by remember { mutableStateOf(true) }

  val folderTreePickerLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
      uri?.let { treeUri ->
        runCatching {
          context.contentResolver.takePersistableUriPermission(
            treeUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
          )
        }
        val label =
          treeUri.lastPathSegment
            ?.substringAfterLast(':')
            ?.substringAfterLast('/')
            ?.ifBlank { treeUri.toString() }
            ?: treeUri.toString()
        viewModel.setExternalWorkspaceTree(treeUri.toString(), label)
      }
    }

  LaunchedEffect(Unit) {
    delay(650L)
    showSplashOverlay = false
  }

  LaunchedEffect(uiState.snackbarMessage) {
    uiState.snackbarMessage?.let { msg ->
      snackbarHostState.showSnackbar(msg)
      viewModel.clearMessage()
    }
  }

  val destinations =
    remember {
      listOf(
        NavDestination(ROUTE_DASHBOARD, "Home", Icons.Filled.Home),
        NavDestination(ROUTE_STUDIO, "Code", Icons.Filled.Code),
        NavDestination(ROUTE_PROJECTS, "Projects", Icons.Filled.FolderCopy),
        NavDestination(ROUTE_UPLOAD, "Upload", Icons.Filled.CloudUpload),
        NavDestination(ROUTE_BUILD, "Build", Icons.Filled.Build),
        NavDestination(ROUTE_AI, "AI", Icons.Filled.AutoAwesome),
        NavDestination(ROUTE_SETTINGS, "Settings", Icons.Filled.Settings),
      )
    }

  fun navigateTo(route: String) {
    if (currentRoute != route) {
      navController.navigate(route) {
        popUpTo(ROUTE_DASHBOARD) { saveState = true }
        launchSingleTop = true
        restoreState = true
      }
    }
  }

  LaunchedEffect(uiState.pendingNotificationRoute) {
    uiState.pendingNotificationRoute?.let { r ->
      when (r) {
        ROUTE_BUILD, "build" -> navigateTo(ROUTE_BUILD)
        ROUTE_AI, "ai" -> navigateTo(ROUTE_AI)
        ROUTE_PROJECTS, "projects" -> navigateTo(ROUTE_PROJECTS)
        ROUTE_UPLOAD, "upload" -> navigateTo(ROUTE_UPLOAD)
        ROUTE_STUDIO -> navigateTo(ROUTE_STUDIO)
      }
      viewModel.clearPendingNotificationRoute()
    }
  }

  NebulaIdeTheme(
    accentTheme = prefs.accentTheme,
    glassOpacityPercent = prefs.glassOpacityPercent,
    themeMode = prefs.themeMode,
  ) {
    val glass = LocalNebulaGlass.current
    NebulaAtmosphereBackground(modifier = Modifier.fillMaxSize()) {
      BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 720.dp

        Scaffold(
          containerColor = Color.Transparent,
          contentWindowInsets = WindowInsets.safeDrawing,
          snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
          bottomBar = {
            if (!isWide) {
              NavigationBar(containerColor = glass.surfaceBg.copy(alpha = 0.94f)) {
                destinations.forEach { dest ->
                  NavigationBarItem(
                    selected = currentRoute == dest.route,
                    onClick = { navigateTo(dest.route) },
                    icon = { Icon(dest.icon, contentDescription = dest.label) },
                    label = {
                      Text(
                        dest.label,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                      )
                    },
                    modifier = Modifier.testTag("nav_${dest.route}"),
                  )
                }
              }
            }
          },
        ) { innerPadding ->
          Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (isWide) {
              NavigationRail(
                containerColor = glass.surfaceBg.copy(alpha = 0.94f),
                modifier = Modifier.fillMaxHeight(),
              ) {
                destinations.forEach { dest ->
                  NavigationRailItem(
                    selected = currentRoute == dest.route,
                    onClick = { navigateTo(dest.route) },
                    icon = { Icon(dest.icon, contentDescription = dest.label) },
                    label = { Text(dest.label) },
                    modifier = Modifier.testTag("rail_${dest.route}"),
                  )
                }
              }
            }

            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
              discoveryNotice?.let { notice ->
                Surface(
                  color = glass.primaryNeon.copy(alpha = 0.14f),
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(notice, color = glass.secondaryNeon, modifier = Modifier.weight(1f))
                    TextButton(onClick = { viewModel.dismissDiscoveryNotice() }) { Text("Dismiss") }
                  }
                }
              }

              NavHost(
                navController = navController,
                startDestination = ROUTE_DASHBOARD,
                modifier = Modifier.weight(1f).fillMaxWidth(),
              ) {
                composable(ROUTE_DASHBOARD) {
                  DashboardScreen(
                    activeProject = uiState.activeProject,
                    healthReport = uiState.insightsState.healthReport,
                    projects = projects,
                    recentBuilds = buildHistory,
                    githubStatus = githubStatus,
                    hasAiKey = hasGeminiKey || configuredProviders.isNotEmpty(),
                    sdkCatalogState = uiState.sdkCatalogState,
                    presets = presets,
                    onLoadProjectIconPreview = { id -> viewModel.loadProjectIconPreview(id) },
                    onRefreshSdkCatalog = { viewModel.refreshSdkCatalog() },
                    onCreateConfiguredProject = { cfg, icon ->
                      viewModel.createConfiguredProject(cfg, icon)
                      navigateTo(ROUTE_STUDIO)
                    },
                    onOpenProject = { id ->
                      viewModel.openProject(id)
                      navigateTo(ROUTE_STUDIO)
                    },
                    onNavigateCode = { navigateTo(ROUTE_STUDIO) },
                    onNavigateBuild = { navigateTo(ROUTE_BUILD) },
                    onNavigateAi = {
                      aiInitialSubTab = 0
                      navigateTo(ROUTE_AI)
                    },
                    onNavigateProjects = { navigateTo(ROUTE_PROJECTS) },
                    onOpenGitHubConfig = { viewModel.openChangeConfigurationSheet() },
                    aiProjectDraftState = uiState.aiProjectDraftState,
                    workspaceFolderLabel = prefs.externalWorkspaceLabel,
                    onPickWorkspaceFolder = { folderTreePickerLauncher.launch(null) },
                    onGenerateAiProjectBlueprint = { idea, lang, minSdk, compSdk, targSdk ->
                      viewModel.generateAiProjectBlueprintForCreation(idea, lang, minSdk, compSdk, targSdk)
                    },
                    onClearAiProjectDraft = { viewModel.clearAiProjectBlueprint() },
                  )
                }

                composable(ROUTE_STUDIO) {
                  StudioEditorScreen(
                    uiState = uiState,
                    prefs = prefs,
                    snippets = snippets,
                    isWideScreen = isWide,
                    onToggleExplorer = { viewModel.toggleFileExplorer() },
                    onOpenFile = { viewModel.openFileTab(it) },
                    onCloseTab = { viewModel.closeFileTab(it) },
                    onUpdateCode = { viewModel.updateActiveTabContent(it) },
                    onUndo = { viewModel.undoActiveTab() },
                    onRedo = { viewModel.redoActiveTab() },
                    onFormat = { viewModel.formatActiveTab() },
                    onSave = { viewModel.saveActiveProject() },
                    onToggleFindReplace = { viewModel.toggleFindReplaceBar() },
                    onUpdateFindReplace = { s, r -> viewModel.updateFindReplaceQueries(s, r) },
                    onReplaceAll = { viewModel.replaceAllInActiveTab() },
                    onCreateFile = { path, content -> viewModel.createProjectFile(path, content) },
                    onImportBinaryAsset = { path, bytes -> viewModel.importBinaryAssetToProject(path, bytes) },
                    onRenameOrMoveFile = { old, new -> viewModel.renameOrMoveProjectFile(old, new) },
                    onDuplicateFile = { path -> viewModel.duplicateProjectFile(path) },
                    onDeleteFile = { path -> viewModel.deleteProjectFile(path) },
                    onSearchProject = { q -> viewModel.searchInsideActiveProject(q) },
                    onInsertSnippet = { code -> viewModel.insertSnippetIntoActiveTab(code) },
                    onSaveCustomSnippet = { t, l, c, code -> viewModel.saveCustomSnippet(t, l, c, code) },
                    onApplyIconToProject = { icon -> viewModel.applyIconToActiveProject(icon) },
                    onRunBuild = {
                      navigateTo(ROUTE_BUILD)
                      viewModel.runAndBuildApk()
                    },
                    onOpenAiAssist = {
                      aiInitialSubTab = 0
                      navigateTo(ROUTE_AI)
                    },
                    workspaceFolderLabel = prefs.externalWorkspaceLabel,
                    onSyncStorage = { viewModel.syncActiveProjectWithStorage() },
                    onUpdateProjectSdks = { min, compile, target ->
                      viewModel.updateActiveProjectSdks(min, compile, target)
                    },
                    onPickWorkspaceFolder = { folderTreePickerLauncher.launch(null) },
                    onAddGsonDependency = {
                      uiState.activeProject?.id?.let { id ->
                        viewModel.addGsonDependencyToProject(id)
                      }
                    },
                    onImportJsonUri = { uri ->
                      uiState.activeProject?.id?.let { id ->
                        viewModel.importJsonUriToProject(id, uri)
                      }
                    },
                  )
                }

                composable(ROUTE_PROJECTS) {
                  ProjectsScreen(
                    projects = projects,
                    backups = backups,
                    activeProjectId = uiState.activeProject?.id,
                    searchQuery = uiState.projectSearchQuery,
                    sdkCatalogState = uiState.sdkCatalogState,
                    presets = presets,
                    onLoadProjectIconPreview = { id -> viewModel.loadProjectIconPreview(id) },
                    onRefreshSdkCatalog = { viewModel.refreshSdkCatalog() },
                    onSearchChange = { viewModel.updateProjectSearchQuery(it) },
                    onCreateConfiguredProject = { cfg, icon ->
                      viewModel.createConfiguredProject(cfg, icon)
                      navigateTo(ROUTE_STUDIO)
                    },
                    onOpenProject = { id ->
                      viewModel.openProject(id)
                      navigateTo(ROUTE_STUDIO)
                    },
                    onRenameProject = { id, newName -> viewModel.renameProject(id, newName) },
                    onDuplicateProject = { id -> viewModel.duplicateProject(id) },
                    onDeleteProject = { id -> viewModel.deleteProject(id) },
                    onCreateBackup = { label -> viewModel.createManualProjectBackup(label) },
                    onRestoreBackup = { bk ->
                      viewModel.restoreProjectBackup(bk)
                      navigateTo(ROUTE_STUDIO)
                    },
                    onImportZip = { name, stream ->
                      viewModel.importProjectZip(name, stream)
                      navigateTo(ROUTE_STUDIO)
                    },
                    onExportActiveZip = { stream -> viewModel.exportActiveProjectZip(stream) },
                    hasAiKey = hasGeminiKey || configuredProviders.isNotEmpty(),
                    aiProjectDraftState = uiState.aiProjectDraftState,
                    workspaceFolderLabel = prefs.externalWorkspaceLabel,
                    lastUploadedProjectId = uiState.lastUploadedProjectId,
                    onPickWorkspaceFolder = { folderTreePickerLauncher.launch(null) },
                    onNavigateUpload = { navigateTo(ROUTE_UPLOAD) },
                    onAddGsonToProject = { id -> viewModel.addGsonDependencyToProject(id) },
                    onGenerateAiProjectBlueprint = { idea, lang, minSdk, compSdk, targSdk ->
                      viewModel.generateAiProjectBlueprintForCreation(idea, lang, minSdk, compSdk, targSdk)
                    },
                    onClearAiProjectDraft = { viewModel.clearAiProjectBlueprint() },
                  )
                }

                composable(ROUTE_UPLOAD) {
                  UploadProjectScreen(
                    uploadState = uiState.uploadState,
                    projects = projects,
                    activeProjectId = uiState.activeProject?.id,
                    lastUploadedProjectId = uiState.lastUploadedProjectId,
                    onUploadZipUri = { uri -> viewModel.uploadProjectFromZipUri(uri) },
                    onUploadFolderUri = { uri -> viewModel.uploadProjectFromFolderUri(uri) },
                    onUploadSourceFilesUris = { uris -> viewModel.uploadSourceFilesFromUris(uris) },
                    onResetUploadState = { viewModel.resetUploadState() },
                    onNavigateToProjects = { navigateTo(ROUTE_PROJECTS) },
                    onOpenProjectInEditor = { id ->
                      viewModel.openProject(id)
                      navigateTo(ROUTE_STUDIO)
                    },
                    onAddGsonDependency = { id, withConverter ->
                      viewModel.addGsonDependencyToProject(id, includeRetrofitConverter = withConverter)
                    },
                    onImportJsonUriToProject = { id, uri, inAssets ->
                      viewModel.importJsonUriToProject(id, uri, placeInAssets = inAssets)
                    },
                    onCreateJsonFileInProject = { id, fileName, jsonBody, inAssets ->
                      viewModel.addJsonFileToProject(id, fileName, jsonBody, placeInAssets = inAssets)
                    },
                  )
                }

                composable(ROUTE_BUILD) {
                  BuildCenterScreen(
                    projectName = uiState.activeProject?.name,
                    projectFiles = uiState.activeProject?.files.orEmpty(),
                    activeModelStatusLine = uiState.geminiState.activeStatusLine,
                    githubStatus = githubStatus,
                    buildState = uiState.buildState,
                    history = buildHistory,
                    inspectedApk = uiState.insightsState.inspectedApk,
                    onSelectBuildType = { viewModel.setSelectedBuildType(it) },
                    onRunBuild = { viewModel.runAndBuildApk() },
                    onCancelMonitor = { viewModel.cancelBuildMonitor() },
                    onApprovePreBuildPrep = { viewModel.approvePreBuildPrepAndContinue() },
                    onSkipPreBuildPrep = { viewModel.skipPreBuildPrepAndContinue() },
                    onAnalyzeFailure = { viewModel.analyzeFailedBuildWithGeminiBuildModel() },
                    onApproveFixesAndRebuild = { viewModel.approveBuildFixesAndRebuild() },
                    onDiscardFixes = { viewModel.discardBuildFixes() },
                    onInspectApkFile = { file -> viewModel.inspectDownloadedApk(file) },
                    onDownloadArtifact = { hId, aId, name, cb ->
                      viewModel.downloadArtifact(hId, aId, name, cb)
                    },
                    onDeleteHistoryItem = { id -> viewModel.deleteBuildHistoryItem(id) },
                    onShowMessage = { viewModel.showMessage(it) },
                  )
                }

                composable(ROUTE_AI) {
                  AiEngineScreen(
                    hasGeminiKey = hasGeminiKey,
                    configuredProviders = configuredProviders,
                    prefs = prefs,
                    activeProject = uiState.activeProject,
                    geminiState = uiState.geminiState,
                    aiState = uiState.aiState,
                    activeFilePath = uiState.activeTabPath,
                    availableVoices = uiState.voiceAvailableVoices,
                    isVoiceSpeaking = uiState.isVoiceSpeaking,
                    onConnectAiKeyAuto = { key, prov, save ->
                      viewModel.connectAiApiKeyWithAutoDiscovery(key, prov, save)
                    },
                    onRemoveProviderKey = { prov -> viewModel.removeAiProviderKey(prov) },
                    onRefreshModels = { viewModel.refreshGeminiModels(forceRefresh = true) },
                    onSelectModelOverride = { modelId -> viewModel.selectModelOverride(modelId) },
                    onSelectAction = { action -> viewModel.selectAiAction(action) },
                    onRunAiCoding = { prompt -> viewModel.runAiCodingPrompt(prompt) },
                    onCancelStreaming = { viewModel.cancelAiStreaming() },
                    onApplyProposedChanges = { changes ->
                      viewModel.applyProposedChanges(changes)
                      navigateTo(ROUTE_STUDIO)
                    },
                    onUndoLastAiApply = { viewModel.undoLastAiAppliedChanges() },
                    onDiscardProposals = { viewModel.discardAiProposals() },
                    onUpdateVoiceSettings = { en, name, spd, vol ->
                      viewModel.updateVoiceSettings(en, name, spd, vol)
                    },
                    onSpeakText = { viewModel.speakText(it) },
                    onStopSpeaking = { viewModel.stopSpeaking() },
                    onUpdateCustomOpenAiUrl = { url, hint -> viewModel.updateCustomOpenAiEndpoint(url, hint) },
                    initialSubTab = aiInitialSubTab,
                  )
                }

                composable(ROUTE_SETTINGS) {
                  SettingsScreen(
                    githubStatus = githubStatus,
                    hasGeminiKey = hasGeminiKey || configuredProviders.isNotEmpty(),
                    hasReleaseSigning = hasReleaseSigning,
                    prefs = prefs,
                    sdkCatalogState = uiState.sdkCatalogState,
                    onOpenChangeConfig = { viewModel.openChangeConfigurationSheet() },
                    onOpenGeminiManager = {
                      aiInitialSubTab = 1
                      navigateTo(ROUTE_AI)
                    },
                    onRefreshSdkCatalog = { viewModel.refreshSdkCatalog() },
                    onUpdateEditorSettings = { fs, ai, ln, ww, ts, fontOpt, syn, autoSave, autoSec, fold ->
                      viewModel.updateEditorSettings(fs, ai, ln, ww, ts, fontOpt, syn, autoSave, autoSec, fold)
                    },
                    onUpdateThemeSettings = { th, op, mode ->
                      viewModel.updateThemeSettings(th, op, mode)
                    },
                    onUpdateBuildAndNotificationSettings = { poll, autoDl, notif, aiBuild, buildType ->
                      viewModel.updateBuildAndNotificationSettings(poll, autoDl, notif, aiBuild, buildType)
                    },
                    onSaveReleaseSigning = { cfg -> viewModel.saveReleaseSigningConfig(cfg) },
                    onClearReleaseSigning = { viewModel.clearReleaseSigningConfig() },
                    onClearVaultSecrets = { viewModel.clearAllVaultSecrets() },
                    onShowMessage = { viewModel.showMessage(it) },
                    workspaceFolderLabel = prefs.externalWorkspaceLabel,
                    onPickWorkspaceFolder = { folderTreePickerLauncher.launch(null) },
                    onClearWorkspaceFolder = { viewModel.setExternalWorkspaceTree("", "") },
                  )
                }
              }
            }
          }
        }

        if (uiState.showFirstLaunchGeminiDialog) {
          FirstLaunchGeminiDialog(
            geminiState = uiState.geminiState,
            onTestAndSave = { key, save -> viewModel.connectAiApiKeyWithAutoDiscovery(key, null, save) },
            onSkip = { viewModel.dismissFirstLaunchGeminiDialog() },
          )
        }

        if (uiState.showChangeConfigSheet) {
          ChangeConfigurationDialog(
            draft = uiState.changeConfigDraft,
            onUpdateDraft = { transform -> viewModel.updateChangeConfigDraft(transform) },
            onFetchRepos = { viewModel.fetchDraftRepositories() },
            onCreateNewRepo = { name, isPriv -> viewModel.createNewGitHubRepoFromDraft(name, isPriv) },
            onTestConnection = { viewModel.testDraftGitHubConnection() },
            onValidateRepo = { viewModel.validateDraftRepository() },
            onValidateWorkflow = { viewModel.validateDraftWorkflow() },
            onSaveNewConfiguration = { viewModel.saveValidatedNewGitHubConfiguration() },
            onCancel = { viewModel.closeChangeConfigurationSheet() },
          )
        }

        AnimatedVisibility(
          visible = showSplashOverlay,
          enter = fadeIn(tween(150)),
          exit = fadeOut(tween(400)),
        ) {
          Box(
            modifier = Modifier.fillMaxSize().background(glass.canvasBg),
            contentAlignment = Alignment.Center,
          ) {
            Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Image(
                painter = painterResource(id = R.drawable.ic_nebula_foreground),
                contentDescription = "Nebula IDE Logo",
                modifier = Modifier.size(84.dp).clip(RoundedCornerShape(22.dp)),
              )
              Text(
                "NEBULA IDE 3.0",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = glass.primaryNeon,
              )
              Text(
                "Android Kotlin & Java Studio",
                style = MaterialTheme.typography.bodyMedium,
                color = glass.textSecondary,
              )
              Spacer(Modifier.height(4.dp))
              LinearProgressIndicator(
                color = glass.secondaryNeon,
                modifier = Modifier.size(width = 160.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)),
              )
            }
          }
        }
      }
    }
  }
}
