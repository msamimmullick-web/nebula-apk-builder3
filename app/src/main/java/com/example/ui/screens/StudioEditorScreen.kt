package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.FormatIndentIncrease
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.db.CodeSnippetEntity
import com.example.data.prefs.EditorFontOption
import com.example.data.prefs.IdePreferences
import com.example.project.DiagnosticSeverity
import com.example.project.FileLanguage
import com.example.project.GeneratedIconResources
import com.example.project.ProjectMode
import com.example.ui.components.GlassSurfaceCard
import com.example.ui.editor.BracketMatchInfo
import com.example.ui.editor.CodeEditorHelpers
import com.example.ui.editor.SyntaxHighlightVisualTransformation
import com.example.ui.editor.SyntaxPalette
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalNebulaGlass
import com.example.ui.theme.NeonGreen
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.viewmodel.IdeUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun StudioEditorScreen(
  uiState: IdeUiState,
  prefs: IdePreferences,
  snippets: List<CodeSnippetEntity>,
  isWideScreen: Boolean,
  onToggleExplorer: () -> Unit,
  onOpenFile: (String) -> Unit,
  onCloseTab: (String) -> Unit,
  onUpdateCode: (String) -> Unit,
  onUndo: () -> Unit,
  onRedo: () -> Unit,
  onFormat: () -> Unit,
  onSave: () -> Unit,
  onToggleFindReplace: () -> Unit,
  onUpdateFindReplace: (String, String) -> Unit,
  onReplaceAll: () -> Unit,
  onCreateFile: (String, String) -> Unit,
  onImportBinaryAsset: (String, ByteArray) -> Unit,
  onRenameOrMoveFile: (String, String) -> Unit,
  onDuplicateFile: (String) -> Unit,
  onDeleteFile: (String) -> Unit,
  onSearchProject: (String) -> Unit,
  onInsertSnippet: (String) -> Unit,
  onSaveCustomSnippet: (String, String, String, String) -> Unit,
  onApplyIconToProject: (GeneratedIconResources) -> Unit,
  onRunBuild: () -> Unit,
  onOpenAiAssist: () -> Unit,
  workspaceFolderLabel: String = "",
  onSyncStorage: () -> Unit = {},
  onUpdateProjectSdks: (Int, Int, Int) -> Unit = { _, _, _ -> },
  onPickWorkspaceFolder: () -> Unit = {},
  onAddGsonDependency: () -> Unit = {},
  onImportJsonUri: (android.net.Uri) -> Unit = {},
) {
  val glass = LocalNebulaGlass.current
  val context = LocalContext.current
  val project = uiState.activeProject
  val activeTab = uiState.activeTab
  var showCreateFileDialog by remember { mutableStateOf(false) }
  var renameTargetPath by remember { mutableStateOf<String?>(null) }
  var showInspectorDialog by remember { mutableStateOf(false) }
  var inspectorInitialTab by remember { mutableIntStateOf(0) }
  var showCodeFoldingOutline by remember { mutableStateOf(false) }

  val scope = rememberCoroutineScope()
  var tfv by remember(activeTab?.relativePath) {
    val content = activeTab?.content.orEmpty()
    mutableStateOf(TextFieldValue(content, TextRange(0)))
  }
  // Track the exact text this composable last dispatched to ViewModel so delayed echo updates never wipe keystrokes
  var lastDispatchedText by remember(activeTab?.relativePath) {
    mutableStateOf(activeTab?.content.orEmpty())
  }
  val latestTfv by rememberUpdatedState(tfv)
  val latestTab by rememberUpdatedState(activeTab)
  val latestOnUpdateCode by rememberUpdatedState(onUpdateCode)

  LaunchedEffect(activeTab?.relativePath, activeTab?.content) {
    val externalContent = activeTab?.content ?: return@LaunchedEffect
    if (externalContent != tfv.text && externalContent != lastDispatchedText) {
      lastDispatchedText = externalContent
      val safeSel = tfv.selection.start.coerceAtMost(externalContent.length)
      tfv = TextFieldValue(externalContent, TextRange(safeSel))
    }
  }

  LaunchedEffect(activeTab?.relativePath, tfv.text) {
    val tab = activeTab ?: return@LaunchedEffect
    if (tfv.text != tab.content && tfv.text != lastDispatchedText) {
      delay(300L)
      val toDispatch = tfv.text
      lastDispatchedText = toDispatch
      latestOnUpdateCode(toDispatch)
    }
  }

  DisposableEffect(activeTab?.relativePath) {
    onDispose {
      val tab = latestTab
      val currentText = latestTfv.text
      if (tab != null && currentText != tab.content && currentText != lastDispatchedText) {
        lastDispatchedText = currentText
        latestOnUpdateCode(currentText)
      }
    }
  }

  fun flushPendingEdit() {
    val tab = activeTab
    if (tab != null && tfv.text != tab.content && tfv.text != lastDispatchedText) {
      lastDispatchedText = tfv.text
      onUpdateCode(tfv.text)
    }
  }

  val assetPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
      uri?.let { picked ->
        scope.launch {
          val importedBytes =
            withContext(Dispatchers.IO) {
              runCatching { context.contentResolver.openInputStream(picked)?.use { it.readBytes() } }.getOrNull()
            } ?: return@launch
          val rawName =
            picked.lastPathSegment?.substringAfterLast('/')?.replace(Regex("[^A-Za-z0-9._-]"), "_")
              ?: "asset_${System.currentTimeMillis()}.bin"
          val cleanName = rawName.lowercase()
          val destPath =
            when {
              cleanName.endsWith(".png") || cleanName.endsWith(".jpg") || cleanName.endsWith(".webp") ->
                "app/src/main/res/drawable/$cleanName"
              cleanName.endsWith(".ttf") || cleanName.endsWith(".otf") ->
                "app/src/main/res/font/$cleanName"
              else -> "app/src/main/assets/$rawName"
            }
          onImportBinaryAsset(destPath, importedBytes)
        }
      }
    }

  if (!isWideScreen && uiState.isFileExplorerOpen) {
    BackHandler { onToggleExplorer() }
  }

  Column(modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp)) {
    // Top Studio Toolbar
    GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          modifier = Modifier.weight(1f),
        ) {
          IconButton(
            onClick = onToggleExplorer,
            modifier = Modifier.testTag("toggle_file_explorer_button"),
          ) {
            Icon(Icons.Filled.FolderOpen, contentDescription = "Toggle Project Files", tint = glass.secondaryNeon)
          }
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = project?.name ?: "No Project",
              style = MaterialTheme.typography.titleMedium,
              color = glass.textPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text =
                if (project != null) "${project.programmingLanguage.label} • Compile ${project.compileSdk} / Target ${project.targetSdk} • ${project.files.size} files"
                else "Create a project to start coding",
              style = MaterialTheme.typography.labelSmall,
              color = glass.primaryNeon,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.clickable(enabled = project != null) {
                inspectorInitialTab = 1
                showInspectorDialog = true
              },
            )
          }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
          IconButton(
            onClick = {
              inspectorInitialTab = 0
              showInspectorDialog = true
            },
            modifier = Modifier.testTag("open_inspector_button"),
          ) {
            Icon(Icons.Filled.HealthAndSafety, contentDescription = "Project Tools & Health", tint = glass.secondaryNeon)
          }
          IconButton(
            onClick = onOpenAiAssist,
            modifier = Modifier.testTag("toolbar_ai_assist_button"),
          ) {
            Icon(Icons.Filled.AutoAwesome, contentDescription = "AI Code Assist", tint = glass.primaryNeon)
          }
          Button(
            onClick = {
              flushPendingEdit()
              onRunBuild()
            },
            colors = ButtonDefaults.buttonColors(containerColor = glass.primaryNeon, contentColor = glass.onPrimaryAction),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.testTag("run_build_apk_button"),
          ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(3.dp))
            Text("Build", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
          }
        }
      }
    }

    Spacer(Modifier.height(6.dp))

    // Editor Control Bar (Undo, Redo, Find, Fold, Format, Save, Sync)
    Row(
      modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(
        onClick = {
          flushPendingEdit()
          onUndo()
        },
        enabled = activeTab?.undoStack?.isNotEmpty() == true,
      ) {
        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo", tint = glass.textPrimary)
      }
      IconButton(
        onClick = {
          flushPendingEdit()
          onRedo()
        },
        enabled = activeTab?.redoStack?.isNotEmpty() == true,
      ) {
        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo", tint = glass.textPrimary)
      }
      IconButton(onClick = onToggleFindReplace, modifier = Modifier.testTag("find_replace_button")) {
        Icon(Icons.Filled.Search, contentDescription = "Find & Replace", tint = glass.secondaryNeon)
      }
      if (prefs.codeFoldingEnabled) {
        IconButton(onClick = { showCodeFoldingOutline = !showCodeFoldingOutline }) {
          Icon(
            Icons.Filled.UnfoldLess,
            contentDescription = "Code Folding Regions",
            tint = if (showCodeFoldingOutline) glass.primaryNeon else glass.textSecondary,
          )
        }
      }
      IconButton(
        onClick = {
          flushPendingEdit()
          onFormat()
        },
      ) {
        Icon(Icons.AutoMirrored.Filled.FormatIndentIncrease, contentDescription = "Format Code", tint = glass.secondaryNeon)
      }
      OutlinedButton(
        onClick = {
          flushPendingEdit()
          onSave()
        },
        modifier = Modifier.testTag("save_project_button"),
      ) {
        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text("Save", style = MaterialTheme.typography.labelMedium)
      }
      OutlinedButton(
        onClick = {
          flushPendingEdit()
          onSyncStorage()
        },
        modifier = Modifier.testTag("sync_project_folder_button"),
      ) {
        Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(4.dp))
        Text("Sync", style = MaterialTheme.typography.labelMedium)
      }
      Spacer(Modifier.weight(1f))

      val errors = activeTab?.diagnostics?.count { it.severity == DiagnosticSeverity.ERROR } ?: 0
      val warnings = activeTab?.diagnostics?.count { it.severity == DiagnosticSeverity.WARNING } ?: 0
      if (errors > 0 || warnings > 0) {
        Surface(
          color = (if (errors > 0) glass.errorColor else glass.warningColor).copy(alpha = 0.16f),
          shape = RoundedCornerShape(8.dp),
          modifier = Modifier.clickable {
            inspectorInitialTab = 0
            showInspectorDialog = true
          },
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(
              if (errors > 0) Icons.Filled.ErrorOutline else Icons.Filled.WarningAmber,
              contentDescription = null,
              tint = if (errors > 0) glass.errorColor else glass.warningColor,
              modifier = Modifier.size(14.dp),
            )
            Text(
              "$errors err • $warnings warn",
              style = MaterialTheme.typography.labelSmall,
              color = glass.textPrimary,
            )
          }
        }
      }
    }

    AnimatedVisibility(visible = uiState.showFindReplaceBar) {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
              value = uiState.searchQuery,
              onValueChange = { onUpdateFindReplace(it, uiState.replaceQuery) },
              label = { Text("Find") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
              value = uiState.replaceQuery,
              onValueChange = { onUpdateFindReplace(uiState.searchQuery, it) },
              label = { Text("Replace") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
          }
          Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = onToggleFindReplace) { Text("Close") }
            Button(onClick = onReplaceAll) { Text("Replace All") }
          }
        }
      }
    }

    // Open File Tabs
    if (uiState.openTabs.isNotEmpty()) {
      LazyRow(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        items(uiState.openTabs, key = { it.relativePath }) { tab ->
          val isSelected = tab.relativePath == activeTab?.relativePath
          Surface(
            color = if (isSelected) glass.secondaryNeon.copy(alpha = 0.2f) else glass.cardBg.copy(alpha = 0.72f),
            shape = RoundedCornerShape(10.dp),
            modifier =
              Modifier
                .border(
                  1.dp,
                  if (isSelected) glass.secondaryNeon else glass.textMuted.copy(alpha = 0.25f),
                  RoundedCornerShape(10.dp),
                )
                .clickable {
                  flushPendingEdit()
                  onOpenFile(tab.relativePath)
                },
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(
                text = tab.relativePath.substringAfterLast('/') + if (tab.isDirty) " *" else "",
                style = MaterialTheme.typography.labelMedium,
                color = if (isSelected) glass.textPrimary else glass.textSecondary,
              )
              if (uiState.openTabs.size > 1) {
                Box(
                  modifier =
                    Modifier
                      .size(26.dp)
                      .clip(CircleShape)
                      .clickable {
                        flushPendingEdit()
                        onCloseTab(tab.relativePath)
                      },
                  contentAlignment = Alignment.Center,
                ) {
                  Icon(
                    Icons.Filled.Close,
                    contentDescription = "Close tab",
                    tint = glass.textMuted,
                    modifier = Modifier.size(16.dp),
                  )
                }
              }
            }
          }
        }
      }
    }

    // Main Multi-File Workspace (Explorer Sidebar + Code Canvas)
    Row(modifier = Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      if (isWideScreen || uiState.isFileExplorerOpen) {
        GlassSurfaceCard(
          modifier =
            if (isWideScreen) Modifier.width(260.dp).fillMaxHeight()
            else Modifier.fillMaxWidth().fillMaxHeight(),
        ) {
          FileExplorerPanel(
            project = project,
            recentPaths = uiState.insightsState.recentFilePaths,
            activePath = activeTab?.relativePath,
            onOpenFile = onOpenFile,
            onNewFileClick = { showCreateFileDialog = true },
            onImportBinaryClick = { assetPicker.launch(arrayOf("*/*")) },
            onRenameFileClick = { path -> renameTargetPath = path },
            onDuplicateFile = onDuplicateFile,
            onDeleteFile = onDeleteFile,
          )
        }
      }

      if (isWideScreen || !uiState.isFileExplorerOpen) {
        GlassSurfaceCard(modifier = Modifier.weight(1f).fillMaxHeight()) {
          if (activeTab == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
              Text("Select or create a source file to edit.", color = glass.textSecondary)
            }
          } else {
            val lang = FileLanguage.fromPath(activeTab.relativePath)
            val editorFont =
              when (prefs.editorFontOption) {
                EditorFontOption.JETBRAINS_MONO -> JetBrainsMonoFontFamily
                EditorFontOption.SPACE_GROTESK -> SpaceGroteskFontFamily
                EditorFontOption.SYSTEM_MONO -> FontFamily.Monospace
              }
            val syntaxPalette = remember(prefs.syntaxThemePreset, glass.isDark) {
              SyntaxPalette.forPreset(prefs.syntaxThemePreset, isLightSurface = !glass.isDark)
            }

            var bracketMatch by remember { mutableStateOf<BracketMatchInfo?>(null) }
            LaunchedEffect(tfv.text, tfv.selection.start) {
              if (tfv.text.length > 60_000) {
                bracketMatch = null
                return@LaunchedEffect
              }
              if (tfv.text.length > 4_000) delay(150L)
              bracketMatch =
                withContext(Dispatchers.Default) {
                  CodeEditorHelpers.findMatchingBracket(tfv.text, tfv.selection.start)
                }
            }

            var foldableRegions by remember { mutableStateOf(emptyList<com.example.ui.editor.FoldableRegion>()) }
            LaunchedEffect(tfv.text, showCodeFoldingOutline) {
              foldableRegions =
                if (!showCodeFoldingOutline || tfv.text.length > 150_000) emptyList()
                else withContext(Dispatchers.Default) { CodeEditorHelpers.findFoldableRegions(tfv.text) }
            }

            Column(modifier = Modifier.fillMaxSize()) {
              if (showCodeFoldingOutline && foldableRegions.isNotEmpty()) {
                Surface(
                  color = glass.surfaceBg.copy(alpha = 0.78f),
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  LazyRow(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    items(foldableRegions.take(15)) { reg ->
                      FilterChip(
                        selected = false,
                        onClick = {
                          val offset = CodeEditorHelpers.offsetForLine(tfv.text, reg.startLine)
                          tfv = tfv.copy(selection = TextRange(offset))
                        },
                        label = {
                          Text(
                            "L${reg.startLine}–${reg.endLine}: ${reg.headerPreview.take(18)}",
                            style = MaterialTheme.typography.labelSmall,
                          )
                        },
                      )
                    }
                  }
                }
              }

              Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                CodeCanvasEditor(
                  value = tfv,
                  language = lang,
                  fontFamily = editorFont,
                  palette = syntaxPalette,
                  prefs = prefs,
                  onValueChange = { next ->
                    tfv = next
                  },
                )
              }

              // Editor Footer Bar (Cursor position, Bracket matching, Language, Auto-save badge)
              Surface(color = glass.surfaceBg.copy(alpha = 0.8f), modifier = Modifier.fillMaxWidth()) {
                Row(
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  val cursorLine = remember(tfv.text, tfv.selection.start) {
                    CodeEditorHelpers.lineNumberAt(tfv.text, tfv.selection.start)
                  }
                  Text(
                    "Ln $cursorLine • ${lang.label}" +
                      (bracketMatch?.let { " • Match ${it.symbolPair} L${it.openLine}-${it.closeLine}" } ?: ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = glass.secondaryNeon,
                  )
                  Text(
                    if (prefs.autoSaveEnabled) "Auto-save ON" else "Manual Save",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (prefs.autoSaveEnabled) NeonGreen else glass.textMuted,
                  )
                }
              }
            }
          }
        }
      }
    }
  }

  if (showCreateFileDialog && project != null) {
    CreateProjectFileDialog(
      project = project,
      onDismiss = { showCreateFileDialog = false },
      onCreate = { path, content ->
        showCreateFileDialog = false
        onCreateFile(path, content)
      },
    )
  }

  renameTargetPath?.let { oldPath ->
    var newPath by remember(oldPath) { mutableStateOf(oldPath) }
    AlertDialog(
      onDismissRequest = { renameTargetPath = null },
      title = { Text("Rename or Move File") },
      text = {
        OutlinedTextField(
          value = newPath,
          onValueChange = { newPath = it },
          label = { Text("Target Relative Path") },
          singleLine = true,
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onRenameOrMoveFile(oldPath, newPath)
            renameTargetPath = null
          },
        ) {
          Text("Move / Rename")
        }
      },
      dismissButton = { TextButton(onClick = { renameTargetPath = null }) { Text("Cancel") } },
    )
  }

  if (showInspectorDialog) {
    ProjectInspectorDialog(
      project = project,
      insights = uiState.insightsState,
      snippets = snippets,
      initialTab = inspectorInitialTab,
      workspaceFolderLabel = workspaceFolderLabel,
      onSearchProject = onSearchProject,
      onOpenFile = onOpenFile,
      onInsertSnippet = onInsertSnippet,
      onSaveCustomSnippet = onSaveCustomSnippet,
      onApplyIconToProject = onApplyIconToProject,
      onUpdateProjectSdks = onUpdateProjectSdks,
      onSyncStorage = onSyncStorage,
      onPickWorkspaceFolder = onPickWorkspaceFolder,
      onAddGsonDependency = onAddGsonDependency,
      onImportJsonUri = onImportJsonUri,
      onDismiss = { showInspectorDialog = false },
    )
  }
}

@Composable
private fun FileExplorerPanel(
  project: com.example.project.AndroidProject?,
  recentPaths: List<String>,
  activePath: String?,
  onOpenFile: (String) -> Unit,
  onNewFileClick: () -> Unit,
  onImportBinaryClick: () -> Unit,
  onRenameFileClick: (String) -> Unit,
  onDuplicateFile: (String) -> Unit,
  onDeleteFile: (String) -> Unit,
) {
  val glass = LocalNebulaGlass.current
  var filter by remember { mutableStateOf("All") }
  val files = project?.files.orEmpty()
  val filtered =
    remember(files, filter) {
      when (filter) {
        "Kotlin" -> files.filter { it.language == FileLanguage.KOTLIN }
        "Java" -> files.filter { it.language == FileLanguage.JAVA }
        "XML" -> files.filter { it.language == FileLanguage.XML }
        "Gradle" -> files.filter { it.language == FileLanguage.GRADLE || it.language == FileLanguage.PROPERTIES }
        "Assets" -> files.filter { it.isBinary || it.language == FileLanguage.IMAGE }
        else -> files
      }
    }

  Column(modifier = Modifier.fillMaxSize().padding(10.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text("PROJECT FILES", style = MaterialTheme.typography.labelMedium, color = glass.secondaryNeon)
      Row {
        IconButton(onClick = onImportBinaryClick, modifier = Modifier.testTag("import_asset_button")) {
          Icon(Icons.Filled.FileUpload, contentDescription = "Import Asset / Resource", tint = glass.secondaryNeon)
        }
        IconButton(onClick = onNewFileClick, modifier = Modifier.testTag("create_file_button")) {
          Icon(Icons.Filled.Add, contentDescription = "New File", tint = glass.primaryNeon)
        }
      }
    }

    Row(
      modifier = Modifier.horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      listOf("All", "Kotlin", "Java", "XML", "Gradle", "Assets").forEach { tag ->
        FilterChip(
          selected = filter == tag,
          onClick = { filter = tag },
          label = { Text(tag, style = MaterialTheme.typography.labelSmall) },
        )
      }
    }

    if (recentPaths.isNotEmpty()) {
      LazyRow(
        modifier = Modifier.padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        items(recentPaths.take(4)) { path ->
          Surface(
            color = glass.primaryNeon.copy(alpha = 0.1f),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.clickable { onOpenFile(path) },
          ) {
            Text(
              path.substringAfterLast('/'),
              style = MaterialTheme.typography.labelSmall,
              color = glass.primaryNeon,
              modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
          }
        }
      }
    }

    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      items(filtered, key = { it.relativePath }) { f ->
        val isActive = f.relativePath == activePath
        Row(
          modifier =
            Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(8.dp))
              .background(if (isActive) glass.secondaryNeon.copy(alpha = 0.16f) else glass.surfaceBg.copy(alpha = 0.35f))
              .clickable { if (!f.isBinary) onOpenFile(f.relativePath) }
              .padding(horizontal = 8.dp, vertical = 7.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector = if (f.language == FileLanguage.JAVA || f.language == FileLanguage.KOTLIN) Icons.Filled.Code else Icons.Filled.Description,
            contentDescription = null,
            tint = if (isActive) glass.primaryNeon else glass.textSecondary,
            modifier = Modifier.size(16.dp),
          )
          Spacer(Modifier.width(6.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text(f.fileName, style = MaterialTheme.typography.bodyMedium, color = glass.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(f.relativePath.substringBeforeLast('/', ""), style = MaterialTheme.typography.labelSmall, color = glass.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
          }
          if (f.isAutoManaged && project?.mode == ProjectMode.SINGLE_JAVA) {
            Text("AUTO", style = MaterialTheme.typography.labelSmall, color = glass.textMuted)
          } else {
            IconButton(onClick = { onRenameFileClick(f.relativePath) }, modifier = Modifier.size(28.dp)) {
              Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = "Rename/Move ${f.fileName}", tint = glass.textMuted, modifier = Modifier.size(15.dp))
            }
            IconButton(onClick = { onDuplicateFile(f.relativePath) }, modifier = Modifier.size(28.dp)) {
              Icon(Icons.Filled.ContentCopy, contentDescription = "Duplicate ${f.fileName}", tint = glass.textMuted, modifier = Modifier.size(15.dp))
            }
            IconButton(onClick = { onDeleteFile(f.relativePath) }, modifier = Modifier.size(28.dp)) {
              Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete ${f.fileName}", tint = glass.errorColor, modifier = Modifier.size(15.dp))
            }
          }
        }
      }
    }
  }
}

@Composable
private fun CodeCanvasEditor(
  value: TextFieldValue,
  language: FileLanguage,
  fontFamily: FontFamily,
  palette: SyntaxPalette,
  prefs: IdePreferences,
  onValueChange: (TextFieldValue) -> Unit,
) {
  val glass = LocalNebulaGlass.current
  val verticalScroll = rememberScrollState()
  val horizontalScroll = rememberScrollState()
  val lineCount = remember(value.text) { CodeEditorHelpers.countLines(value.text) }
  val gutterText = remember(lineCount) {
    buildString(lineCount * 5) {
      for (i in 1..lineCount) {
        if (i > 1) append('\n')
        append(i)
      }
    }
  }
  val transformation = remember(language, palette) { SyntaxHighlightVisualTransformation(language, palette) }
  val focusRequester = remember { FocusRequester() }
  val tapInteraction = remember { MutableInteractionSource() }

  Row(
    modifier =
      Modifier
        .fillMaxSize()
        .background(glass.canvasBg.copy(alpha = 0.65f))
        .clickable(interactionSource = tapInteraction, indication = null) {
          focusRequester.requestFocus()
        }
        .verticalScroll(verticalScroll)
        .padding(vertical = 8.dp),
  ) {
    if (prefs.showLineNumbers) {
      Text(
        text = gutterText,
        style =
          TextStyle(
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = prefs.editorFontSizeSp.sp,
            lineHeight = (prefs.editorFontSizeSp + 6).sp,
            color = glass.textMuted,
          ),
        modifier = Modifier.padding(horizontal = 10.dp),
      )
    }

    val fieldModifier =
      Modifier
        .weight(1f)
        .fillMaxWidth()
        .focusRequester(focusRequester)
        .then(if (!prefs.wordWrapEnabled) Modifier.horizontalScroll(horizontalScroll) else Modifier)
        .padding(end = 12.dp)
        .testTag("code_editor_textfield")

    BasicTextField(
      value = value,
      minLines = 24,
      onValueChange = { updated ->
        if (prefs.autoIndentEnabled && updated.text.length == value.text.length + 1) {
          val cursor = updated.selection.start
          if (cursor > 0 && updated.text[cursor - 1] == '\n') {
            val prevLineStart = updated.text.lastIndexOf('\n', cursor - 2).let { if (it == -1) 0 else it + 1 }
            val prevLine = updated.text.substring(prevLineStart, cursor - 1)
            val baseIndent = prevLine.takeWhile { it == ' ' || it == '\t' }
            val extraIndent = if (prevLine.trimEnd().endsWith("{")) " ".repeat(prefs.tabSize) else ""
            val insert = baseIndent + extraIndent
            if (insert.isNotEmpty()) {
              val nextText = updated.text.substring(0, cursor) + insert + updated.text.substring(cursor)
              onValueChange(TextFieldValue(nextText, TextRange(cursor + insert.length)))
              return@BasicTextField
            }
          }
        }
        onValueChange(updated)
      },
      visualTransformation = transformation,
      textStyle =
        TextStyle(
          fontFamily = fontFamily,
          fontSize = prefs.editorFontSizeSp.sp,
          lineHeight = (prefs.editorFontSizeSp + 6).sp,
          color = palette.text,
        ),
      cursorBrush = SolidColor(glass.primaryNeon),
      modifier = fieldModifier,
    )
  }
}

@Composable
private fun CreateProjectFileDialog(
  project: com.example.project.AndroidProject,
  onDismiss: () -> Unit,
  onCreate: (String, String) -> Unit,
) {
  val pkgDir = project.packageName.replace('.', '/')
  var kind by remember { mutableStateOf("Kotlin Class") }
  var nameInput by remember { mutableStateOf("HelperUtils") }
  val glass = LocalNebulaGlass.current

  val previewPath =
    when (kind) {
      "Kotlin Class" -> "app/src/main/java/$pkgDir/${nameInput.trim().removeSuffix(".kt")}.kt"
      "Java Class" -> "app/src/main/java/$pkgDir/${nameInput.trim().removeSuffix(".java")}.java"
      "XML Layout" -> "app/src/main/res/layout/${nameInput.trim().lowercase().removeSuffix(".xml")}.xml"
      "Values XML" -> "app/src/main/res/values/${nameInput.trim().lowercase().removeSuffix(".xml")}.xml"
      "JSON" -> "app/src/main/assets/${nameInput.trim().lowercase().removeSuffix(".json")}.json"
      else -> nameInput.trim().ifBlank { "notes.txt" }
    }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Create Source or Resource File") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf("Kotlin Class", "Java Class", "XML Layout", "Values XML", "JSON", "Custom Path").forEach { option ->
            FilterChip(selected = kind == option, onClick = { kind = option }, label = { Text(option) })
          }
        }
        OutlinedTextField(
          value = nameInput,
          onValueChange = { nameInput = it },
          label = { Text(if (kind == "Custom Path") "Relative Path" else "File / Class Name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("new_file_name_input"),
        )
        Text("Target: $previewPath", style = MaterialTheme.typography.labelSmall, color = glass.secondaryNeon)
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val cleanClass = nameInput.trim().removeSuffix(".kt").removeSuffix(".java").ifBlank { "CustomClass" }
          val starter =
            when (kind) {
              "Kotlin Class" ->
                "package ${project.packageName}\n\nclass $cleanClass {\n    fun describe(): String = \"$cleanClass ready\"\n}\n"
              "Java Class" ->
                "package ${project.packageName};\n\npublic class $cleanClass {\n}\n"
              "XML Layout" ->
                "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n    android:layout_width=\"match_parent\"\n    android:layout_height=\"match_parent\"\n    android:orientation=\"vertical\"\n    android:padding=\"16dp\" />\n"
              "Values XML" ->
                "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n</resources>\n"
              "JSON" -> "{\n  \"name\": \"${project.name}\"\n}\n"
              else -> ""
            }
          onCreate(previewPath, starter)
        },
        modifier = Modifier.testTag("confirm_create_file_button"),
      ) {
        Text("Create")
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}
