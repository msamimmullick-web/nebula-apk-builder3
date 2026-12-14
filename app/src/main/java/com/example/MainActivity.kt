package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.components.NebulaAtmosphereBackground
import com.example.ui.screens.AiEngineScreen
import com.example.ui.screens.BuildCenterScreen
import com.example.ui.screens.ChangeConfigurationDialog
import com.example.ui.screens.FirstLaunchGeminiDialog
import com.example.ui.screens.ProjectsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StudioEditorScreen
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.DeepSpaceSurface
import com.example.ui.theme.NebulaIdeTheme
import com.example.ui.theme.NeonGreen
import com.example.ui.theme.ObsidianBg
import com.example.viewmodel.NebulaIdeViewModel

const val ROUTE_STUDIO = "studio"
const val ROUTE_PROJECTS = "projects"
const val ROUTE_BUILD = "build"
const val ROUTE_AI = "ai"
const val ROUTE_SETTINGS = "settings"

private data class NavDestination(
  val route: String,
  val label: String,
  val icon: ImageVector,
)

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      val viewModel: NebulaIdeViewModel = viewModel()
      NebulaIdeApp(viewModel = viewModel)
    }
  }
}

@Composable
fun NebulaIdeApp(viewModel: NebulaIdeViewModel) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val prefs by viewModel.preferences.collectAsStateWithLifecycle()
  val projects by viewModel.projects.collectAsStateWithLifecycle()
  val buildHistory by viewModel.buildHistory.collectAsStateWithLifecycle()
  val githubStatus by viewModel.githubStatus.collectAsStateWithLifecycle()
  val hasGeminiKey by viewModel.hasGeminiKey.collectAsStateWithLifecycle()
  val discoveryNotice by viewModel.discoveryNotice.collectAsStateWithLifecycle()

  val navController = rememberNavController()
  val backStackEntry by navController.currentBackStackEntryAsState()
  val currentRoute = backStackEntry?.destination?.route ?: ROUTE_STUDIO
  val snackbarHostState = remember { SnackbarHostState() }
  var aiInitialSubTab by remember { mutableIntStateOf(0) }

  LaunchedEffect(uiState.snackbarMessage) {
    uiState.snackbarMessage?.let { msg ->
      snackbarHostState.showSnackbar(msg)
      viewModel.clearMessage()
    }
  }

  val destinations =
    remember {
      listOf(
        NavDestination(ROUTE_STUDIO, "Studio", Icons.Filled.Code),
        NavDestination(ROUTE_PROJECTS, "Projects", Icons.Filled.FolderCopy),
        NavDestination(ROUTE_BUILD, "Build", Icons.Filled.Build),
        NavDestination(ROUTE_AI, "AI Engine", Icons.Filled.AutoAwesome),
        NavDestination(ROUTE_SETTINGS, "Settings", Icons.Filled.Settings),
      )
    }

  fun navigateTo(route: String) {
    if (currentRoute != route) {
      navController.navigate(route) {
        popUpTo(ROUTE_STUDIO) { saveState = true }
        launchSingleTop = true
        restoreState = true
      }
    }
  }

  NebulaIdeTheme(
    accentTheme = prefs.accentTheme,
    glassOpacityPercent = prefs.glassOpacityPercent,
  ) {
    NebulaAtmosphereBackground(modifier = Modifier.fillMaxSize()) {
      BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 720.dp

        Scaffold(
          containerColor = Color.Transparent,
          contentWindowInsets = WindowInsets.safeDrawing,
          snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
          bottomBar = {
            if (!isWide) {
              NavigationBar(containerColor = DeepSpaceSurface.copy(alpha = 0.92f)) {
                destinations.forEach { dest ->
                  NavigationBarItem(
                    selected = currentRoute == dest.route,
                    onClick = { navigateTo(dest.route) },
                    icon = { Icon(dest.icon, contentDescription = dest.label) },
                    label = { Text(dest.label) },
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
                containerColor = DeepSpaceSurface.copy(alpha = 0.92f),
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
                  color = NeonGreen.copy(alpha = 0.14f),
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(notice, color = CyberCyan, modifier = Modifier.weight(1f))
                    TextButton(onClick = { viewModel.dismissDiscoveryNotice() }) { Text("Dismiss") }
                  }
                }
              }

              NavHost(
                navController = navController,
                startDestination = ROUTE_STUDIO,
                modifier = Modifier.weight(1f).fillMaxWidth(),
              ) {
                composable(ROUTE_STUDIO) {
                  StudioEditorScreen(
                    uiState = uiState,
                    prefs = prefs,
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
                    onDeleteFile = { path -> viewModel.deleteProjectFile(path) },
                    onRunBuild = {
                      navigateTo(ROUTE_BUILD)
                      viewModel.runAndBuildApk()
                    },
                    onOpenAiAssist = {
                      aiInitialSubTab = 0
                      navigateTo(ROUTE_AI)
                    },
                  )
                }

                composable(ROUTE_PROJECTS) {
                  ProjectsScreen(
                    projects = projects,
                    activeProjectId = uiState.activeProject?.id,
                    searchQuery = uiState.projectSearchQuery,
                    onSearchChange = { viewModel.updateProjectSearchQuery(it) },
                    onCreateProject = { name, pkg, mode ->
                      viewModel.createNewProject(name, pkg, mode)
                      navigateTo(ROUTE_STUDIO)
                    },
                    onOpenProject = { id ->
                      viewModel.openProject(id)
                      navigateTo(ROUTE_STUDIO)
                    },
                    onRenameProject = { id, newName -> viewModel.renameProject(id, newName) },
                    onDuplicateProject = { id -> viewModel.duplicateProject(id) },
                    onDeleteProject = { id -> viewModel.deleteProject(id) },
                    onImportZip = { name, stream ->
                      viewModel.importProjectZip(name, stream)
                      navigateTo(ROUTE_STUDIO)
                    },
                    onExportActiveZip = { stream -> viewModel.exportActiveProjectZip(stream) },
                  )
                }

                composable(ROUTE_BUILD) {
                  BuildCenterScreen(
                    projectName = uiState.activeProject?.name,
                    buildModelId = prefs.buildCodingModelId,
                    githubStatus = githubStatus,
                    buildState = uiState.buildState,
                    history = buildHistory,
                    onRunBuild = { viewModel.runAndBuildApk() },
                    onCancelMonitor = { viewModel.cancelBuildMonitor() },
                    onApprovePreBuildPrep = { viewModel.approvePreBuildPrepAndContinue() },
                    onSkipPreBuildPrep = { viewModel.skipPreBuildPrepAndContinue() },
                    onAnalyzeFailure = { viewModel.analyzeFailedBuildWithGeminiBuildModel() },
                    onApproveFixesAndRebuild = { viewModel.approveBuildFixesAndRebuild() },
                    onDiscardFixes = { viewModel.discardBuildFixes() },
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
                    prefs = prefs,
                    geminiState = uiState.geminiState,
                    aiState = uiState.aiState,
                    activeFilePath = uiState.activeTabPath,
                    onTestAndSaveKey = { key, save -> viewModel.testAndSaveGeminiApiKey(key, save) },
                    onRefreshModels = { viewModel.refreshGeminiModels() },
                    onProbeModelQuota = { id -> viewModel.probeModelQuota(id) },
                    onSelectGeneralModel = { id -> viewModel.selectGeneralCodingModel(id) },
                    onSelectBuildModel = { model -> viewModel.selectBuildCodingModel(model) },
                    onSelectAction = { action -> viewModel.selectAiAction(action) },
                    onRunAiCoding = { prompt -> viewModel.runAiCodingPrompt(prompt) },
                    onApplyProposedChanges = { changes ->
                      viewModel.applyProposedChanges(changes)
                      navigateTo(ROUTE_STUDIO)
                    },
                    onDiscardProposals = { viewModel.discardAiProposals() },
                    initialSubTab = aiInitialSubTab,
                  )
                }

                composable(ROUTE_SETTINGS) {
                  SettingsScreen(
                    githubStatus = githubStatus,
                    hasGeminiKey = hasGeminiKey,
                    prefs = prefs,
                    onOpenChangeConfig = { viewModel.openChangeConfigurationSheet() },
                    onOpenGeminiManager = {
                      aiInitialSubTab = 1
                      navigateTo(ROUTE_AI)
                    },
                    onUpdateEditorSettings = { fs, ai, ln, ww, ts ->
                      viewModel.updateEditorSettings(fs, ai, ln, ww, ts)
                    },
                    onUpdateThemeSettings = { th, op -> viewModel.updateThemeSettings(th, op) },
                    onUpdateBuildAndNotificationSettings = { poll, autoDl, notif ->
                      viewModel.updateBuildAndNotificationSettings(poll, autoDl, notif)
                    },
                    onClearVaultSecrets = { viewModel.clearAllVaultSecrets() },
                    onShowMessage = { viewModel.showMessage(it) },
                  )
                }
              }
            }
          }
        }

        if (uiState.showFirstLaunchGeminiDialog) {
          FirstLaunchGeminiDialog(
            geminiState = uiState.geminiState,
            onTestAndSave = { key, save -> viewModel.testAndSaveGeminiApiKey(key, save) },
            onSkip = { viewModel.dismissFirstLaunchGeminiDialog() },
          )
        }

        if (uiState.showChangeConfigSheet) {
          ChangeConfigurationDialog(
            draft = uiState.changeConfigDraft,
            onUpdateDraft = { transform -> viewModel.updateChangeConfigDraft(transform) },
            onTestConnection = { viewModel.testDraftGitHubConnection() },
            onValidateRepo = { viewModel.validateDraftRepository() },
            onValidateWorkflow = { viewModel.validateDraftWorkflow() },
            onSaveNewConfiguration = { viewModel.saveValidatedNewGitHubConfiguration() },
            onCancel = { viewModel.closeChangeConfigurationSheet() },
          )
        }
      }
    }
  }
}
