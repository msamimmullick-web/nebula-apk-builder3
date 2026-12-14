package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatIndentIncrease
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.prefs.IdePreferences
import com.example.project.DiagnosticSeverity
import com.example.project.FileLanguage
import com.example.project.ProjectMode
import com.example.ui.components.GlassSurfaceCard
import com.example.ui.editor.SyntaxHighlightVisualTransformation
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.DeepSpaceSurface
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalNebulaGlass
import com.example.ui.theme.NeonGreen
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.viewmodel.IdeUiState

@Composable
fun StudioEditorScreen(
  uiState: IdeUiState,
  prefs: IdePreferences,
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
  onDeleteFile: (String) -> Unit,
  onRunBuild: () -> Unit,
  onOpenAiAssist: () -> Unit,
) {
  val glass = LocalNebulaGlass.current
  val project = uiState.activeProject
  val activeTab = uiState.activeTab
  var showCreateFileDialog by remember { mutableStateOf(false) }

  if (!isWideScreen && uiState.isFileExplorerOpen) {
    BackHandler { onToggleExplorer() }
  }

  Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
    // Top IDE Header Bar
    GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
      Column(modifier = Modifier.padding(12.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
          ) {
            IconButton(
              onClick = onToggleExplorer,
              modifier = Modifier.testTag("toggle_explorer_button").minimumInteractiveComponentSize(),
            ) {
              Icon(
                imageVector = Icons.Filled.FolderOpen,
                contentDescription = "Toggle File Explorer",
                tint = glass.secondaryNeon,
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = project?.name ?: "No Project",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Surface(
                  color = glass.primaryNeon.copy(alpha = 0.16f),
                  shape = RoundedCornerShape(6.dp),
                ) {
                  Text(
                    text =
                      if (project?.mode == ProjectMode.SINGLE_JAVA) "Single Java" else "Full Project",
                    style = MaterialTheme.typography.labelSmall,
                    color = glass.primaryNeon,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                  )
                }
                Text(
                  text = project?.packageName.orEmpty(),
                  style = MaterialTheme.typography.labelSmall,
                  color = TextMuted,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(
              onClick = onOpenAiAssist,
              modifier = Modifier.testTag("studio_ai_assist_button").minimumInteractiveComponentSize(),
            ) {
              Icon(
                imageVector = Icons.Filled.AutoAwesome,
                contentDescription = "AI Assist",
                tint = CyberCyan,
              )
            }
            Button(
              onClick = onRunBuild,
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = glass.primaryNeon,
                  contentColor = ObsidianBg,
                ),
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
              modifier = Modifier.testTag("run_build_apk_button").minimumInteractiveComponentSize(),
            ) {
              Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(Modifier.width(4.dp))
              Text(
                text = "RUN & BUILD APK",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
              )
            }
          }
        }

        Spacer(Modifier.height(8.dp))

        // Editor Action Toolbar
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          EditorActionPill("Save", Icons.Filled.Save, onSave, "save_file_button")
          EditorActionPill(
            "Undo",
            Icons.AutoMirrored.Filled.Undo,
            onUndo,
            "undo_button",
            enabled = (activeTab?.undoStack?.isNotEmpty() == true),
          )
          EditorActionPill(
            "Redo",
            Icons.AutoMirrored.Filled.Redo,
            onRedo,
            "redo_button",
            enabled = (activeTab?.redoStack?.isNotEmpty() == true),
          )
          EditorActionPill(
            "Format",
            Icons.AutoMirrored.Filled.FormatIndentIncrease,
            onFormat,
            "format_code_button",
          )
          EditorActionPill("Find", Icons.Filled.Search, onToggleFindReplace, "find_replace_button")
          if (project?.mode == ProjectMode.FULL_PROJECT) {
            EditorActionPill(
              "New File",
              Icons.Filled.Add,
              { showCreateFileDialog = true },
              "new_file_button",
            )
          }
        }
      }
    }

    // Find & Replace Bar
    AnimatedVisibility(visible = uiState.showFindReplaceBar) {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(10.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          OutlinedTextField(
            value = uiState.searchQuery,
            onValueChange = { onUpdateFindReplace(it, uiState.replaceQuery) },
            label = { Text("Find") },
            singleLine = true,
            modifier = Modifier.weight(1f).testTag("find_input"),
          )
          OutlinedTextField(
            value = uiState.replaceQuery,
            onValueChange = { onUpdateFindReplace(uiState.searchQuery, it) },
            label = { Text("Replace") },
            singleLine = true,
            modifier = Modifier.weight(1f).testTag("replace_input"),
          )
          Button(
            onClick = onReplaceAll,
            modifier = Modifier.testTag("replace_all_button"),
          ) {
            Text("Replace")
          }
        }
      }
    }

    Spacer(Modifier.height(8.dp))

    // Main Split Workspace (File Explorer + Code Editor)
    Row(modifier = Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      if (isWideScreen || uiState.isFileExplorerOpen) {
        GlassSurfaceCard(
          modifier =
            if (isWideScreen) Modifier.width(240.dp).fillMaxHeight()
            else Modifier.fillMaxWidth().fillMaxHeight(),
        ) {
          FileExplorerPanel(
            projectFiles = project?.files.orEmpty(),
            activePath = activeTab?.relativePath,
            isSingleJavaMode = project?.mode == ProjectMode.SINGLE_JAVA,
            onOpenFile = onOpenFile,
            onCreateFile = { showCreateFileDialog = true },
            onDeleteFile = onDeleteFile,
          )
        }
      }

      if (isWideScreen || !uiState.isFileExplorerOpen) {
        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
          // Open File Tabs
          if (uiState.openTabs.isNotEmpty()) {
            LazyRow(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            ) {
              items(uiState.openTabs, key = { it.relativePath }) { tab ->
                val isSelected = tab.relativePath == activeTab?.relativePath
                val borderColor =
                  if (isSelected) glass.secondaryNeon else TextMuted.copy(alpha = 0.25f)
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  modifier =
                    Modifier
                      .clip(RoundedCornerShape(10.dp))
                      .background(
                        if (isSelected) glass.secondaryNeon.copy(alpha = 0.14f)
                        else DeepSpaceSurface.copy(alpha = 0.7f),
                      )
                      .border(1.dp, borderColor, RoundedCornerShape(10.dp))
                      .clickable { onOpenFile(tab.relativePath) }
                      .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
                      .testTag("tab_${tab.relativePath}"),
                ) {
                  Icon(
                    imageVector = Icons.Filled.Code,
                    contentDescription = null,
                    tint = if (isSelected) glass.primaryNeon else TextSecondary,
                    modifier = Modifier.size(14.dp),
                  )
                  Spacer(Modifier.width(6.dp))
                  Text(
                    text = tab.relativePath.substringAfterLast('/') + if (tab.isDirty) " •" else "",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isSelected) TextPrimary else TextSecondary,
                  )
                  IconButton(
                    onClick = { onCloseTab(tab.relativePath) },
                    modifier = Modifier.size(28.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Filled.Close,
                      contentDescription = "Close tab",
                      tint = TextMuted,
                      modifier = Modifier.size(14.dp),
                    )
                  }
                }
              }
            }
          }

          // Code Canvas
          GlassSurfaceCard(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (activeTab == null) {
              Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                  Icon(
                    imageVector = Icons.Filled.Description,
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier.size(40.dp),
                  )
                  Spacer(Modifier.height(8.dp))
                  Text("Open a Java, XML, or Gradle file from Explorer", color = TextSecondary)
                }
              }
            } else {
              val language = remember(activeTab.relativePath) { FileLanguage.fromPath(activeTab.relativePath) }
              val visualTransformation = remember(language) { SyntaxHighlightVisualTransformation(language) }

              var textFieldValue by remember(activeTab.relativePath, activeTab.content) {
                mutableStateOf(
                  TextFieldValue(
                    text = activeTab.content,
                    selection = TextRange(activeTab.content.length),
                  ),
                )
              }

              Column(modifier = Modifier.fillMaxSize()) {
                val verticalScroll = rememberScrollState()
                val horizontalScroll = rememberScrollState()
                val lineCount = remember(textFieldValue.text) { textFieldValue.text.lines().size.coerceAtLeast(1) }

                Row(
                  modifier =
                    Modifier
                      .weight(1f)
                      .fillMaxWidth()
                      .verticalScroll(verticalScroll)
                      .padding(8.dp),
                ) {
                  if (prefs.showLineNumbers) {
                    val gutterText =
                      remember(lineCount) { (1..lineCount).joinToString("\n") { it.toString() } }
                    Text(
                      text = gutterText,
                      style =
                        TextStyle(
                          fontFamily = JetBrainsMonoFontFamily,
                          fontSize = prefs.editorFontSizeSp.sp,
                          lineHeight = (prefs.editorFontSizeSp + 7).sp,
                          color = TextMuted,
                        ),
                      modifier = Modifier.padding(end = 10.dp),
                    )
                  }

                  val editorMod =
                    if (prefs.wordWrapEnabled) {
                      Modifier.weight(1f).fillMaxWidth()
                    } else {
                      Modifier.weight(1f).horizontalScroll(horizontalScroll).widthIn(min = 600.dp)
                    }

                  BasicTextField(
                    value = textFieldValue,
                    onValueChange = { incoming ->
                      val processed =
                        if (prefs.autoIndentEnabled && incoming.text.length == textFieldValue.text.length + 1) {
                          applyAutoIndentIfNewline(textFieldValue, incoming, prefs.tabSize)
                        } else {
                          incoming
                        }
                      textFieldValue = processed
                      if (processed.text != activeTab.content) {
                        onUpdateCode(processed.text)
                      }
                    },
                    visualTransformation = visualTransformation,
                    textStyle =
                      TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = prefs.editorFontSizeSp.sp,
                        lineHeight = (prefs.editorFontSizeSp + 7).sp,
                        color = TextPrimary,
                      ),
                    cursorBrush = SolidColor(glass.primaryNeon),
                    modifier = editorMod.testTag("code_editor_field"),
                  )
                }

                // Quick Java Symbol Bar
                Row(
                  modifier =
                    Modifier
                      .fillMaxWidth()
                      .background(ObsidianBg.copy(alpha = 0.75f))
                      .horizontalScroll(rememberScrollState())
                      .padding(horizontal = 8.dp, vertical = 4.dp),
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  val symbols = listOf("{", "}", "(", ")", ";", "=", "->", "\"\"", "    ")
                  symbols.forEach { sym ->
                    val label = if (sym == "    ") "TAB" else sym
                    Surface(
                      color = DeepSpaceSurface,
                      shape = RoundedCornerShape(6.dp),
                      modifier =
                        Modifier
                          .clickable {
                            val sel = textFieldValue.selection
                            val nextText =
                              textFieldValue.text.replaceRange(sel.min, sel.max, sym)
                            val cursor = sel.min + sym.length
                            textFieldValue =
                              TextFieldValue(nextText, TextRange(cursor))
                            onUpdateCode(nextText)
                          },
                    ) {
                      Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = glass.secondaryNeon,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                      )
                    }
                  }
                }

                // Diagnostics Strip
                val diags = activeTab.diagnostics
                if (diags.isNotEmpty()) {
                  val top = diags.first()
                  val isErr = diags.any { it.severity == DiagnosticSeverity.ERROR }
                  Row(
                    modifier =
                      Modifier
                        .fillMaxWidth()
                        .background(
                          (if (isErr) CoralError else AmberWarning).copy(alpha = 0.14f),
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Icon(
                      imageVector =
                        if (isErr) Icons.Filled.ErrorOutline else Icons.Filled.WarningAmber,
                      contentDescription = null,
                      tint = if (isErr) CoralError else AmberWarning,
                      modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                      text = "Line ${top.line}: ${top.message} (${diags.size} total)",
                      style = MaterialTheme.typography.labelSmall,
                      color = TextPrimary,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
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
      packageName = project.packageName,
      onDismiss = { showCreateFileDialog = false },
      onCreate = { path, content ->
        showCreateFileDialog = false
        onCreateFile(path, content)
      },
    )
  }
}

private fun applyAutoIndentIfNewline(
  oldValue: TextFieldValue,
  newValue: TextFieldValue,
  tabSize: Int,
): TextFieldValue {
  val cursor = newValue.selection.start
  if (cursor <= 0 || newValue.text.getOrNull(cursor - 1) != '\n') return newValue
  val beforeNewline = newValue.text.substring(0, cursor - 1)
  val prevLine = beforeNewline.substringAfterLast('\n')
  val baseIndent = prevLine.takeWhile { it == ' ' || it == '\t' }
  val extraIndent =
    if (prevLine.trimEnd().endsWith("{") || prevLine.trimEnd().endsWith(">")) {
      if (prevLine.trimEnd().endsWith("/>")) "" else " ".repeat(tabSize)
    } else {
      ""
    }
  val inserted = baseIndent + extraIndent
  if (inserted.isEmpty()) return newValue
  val updated = newValue.text.substring(0, cursor) + inserted + newValue.text.substring(cursor)
  return TextFieldValue(text = updated, selection = TextRange(cursor + inserted.length))
}

@Composable
private fun EditorActionPill(
  label: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  onClick: () -> Unit,
  tag: String,
  enabled: Boolean = true,
) {
  FilterChip(
    selected = false,
    enabled = enabled,
    onClick = onClick,
    label = { Text(label, style = MaterialTheme.typography.labelMedium) },
    leadingIcon = {
      Icon(icon, contentDescription = label, modifier = Modifier.size(16.dp))
    },
    modifier = Modifier.testTag(tag),
  )
}

@Composable
private fun FileExplorerPanel(
  projectFiles: List<com.example.project.ProjectFile>,
  activePath: String?,
  isSingleJavaMode: Boolean,
  onOpenFile: (String) -> Unit,
  onCreateFile: () -> Unit,
  onDeleteFile: (String) -> Unit,
) {
  val glass = LocalNebulaGlass.current
  Column(modifier = Modifier.fillMaxSize().padding(10.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text("PROJECT EXPLORER", style = MaterialTheme.typography.labelMedium, color = glass.secondaryNeon)
      if (!isSingleJavaMode) {
        IconButton(onClick = onCreateFile, modifier = Modifier.size(32.dp)) {
          Icon(Icons.Filled.Add, contentDescription = "Add File", tint = glass.primaryNeon)
        }
      }
    }
    if (isSingleJavaMode) {
      Text(
        "Single Java Mode: support files auto-generated on build",
        style = MaterialTheme.typography.labelSmall,
        color = TextMuted,
        modifier = Modifier.padding(bottom = 6.dp),
      )
    }
    LazyColumn(
      modifier = Modifier.weight(1f),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      items(projectFiles, key = { it.relativePath }) { file ->
        val selected = file.relativePath == activePath
        Row(
          modifier =
            Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(8.dp))
              .background(
                if (selected) glass.primaryNeon.copy(alpha = 0.14f) else ObsidianBg.copy(alpha = 0.35f),
              )
              .clickable { onOpenFile(file.relativePath) }
              .padding(horizontal = 8.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = file.fileName,
              style = MaterialTheme.typography.bodyMedium,
              color = if (selected) glass.primaryNeon else TextPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = file.relativePath,
              style = MaterialTheme.typography.labelSmall,
              color = TextMuted,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          if (!isSingleJavaMode) {
            IconButton(
              onClick = { onDeleteFile(file.relativePath) },
              modifier = Modifier.size(28.dp),
            ) {
              Icon(
                Icons.Filled.DeleteOutline,
                contentDescription = "Delete file",
                tint = TextMuted,
                modifier = Modifier.size(16.dp),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun CreateProjectFileDialog(
  packageName: String,
  onDismiss: () -> Unit,
  onCreate: (String, String) -> Unit,
) {
  val pkgDir = packageName.replace('.', '/')
  var fileType by remember { mutableStateOf("Java Class") }
  var nameInput by remember { mutableStateOf("HelperActivity") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Create Project File") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf("Java Class", "XML Layout", "Custom Path").forEach { type ->
            FilterChip(
              selected = fileType == type,
              onClick = { fileType = type },
              label = { Text(type) },
            )
          }
        }
        OutlinedTextField(
          value = nameInput,
          onValueChange = { nameInput = it },
          label = {
            Text(
              when (fileType) {
                "Java Class" -> "Class Name (e.g. SecondActivity)"
                "XML Layout" -> "Layout Name (e.g. activity_second)"
                else -> "Relative Path (e.g. app/src/main/res/values/dimens.xml)"
              },
            )
          },
          singleLine = true,
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val clean = nameInput.trim()
          if (clean.isNotBlank()) {
            when (fileType) {
              "Java Class" -> {
                val cls = clean.removeSuffix(".java")
                onCreate(
                  "app/src/main/java/$pkgDir/$cls.java",
                  "package $packageName;\n\npublic class $cls {\n}\n",
                )
              }
              "XML Layout" -> {
                val lay = clean.removeSuffix(".xml").lowercase()
                onCreate(
                  "app/src/main/res/layout/$lay.xml",
                  "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n    android:layout_width=\"match_parent\"\n    android:layout_height=\"match_parent\"\n    android:orientation=\"vertical\" />\n",
                )
              }
              else -> onCreate(clean, "")
            }
          }
        },
      ) {
        Text("Create")
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}
