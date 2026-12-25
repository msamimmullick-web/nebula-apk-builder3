package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.db.CodeSnippetEntity
import com.example.project.AndroidProject
import com.example.project.DiagnosticSeverity
import com.example.project.GeneratedIconResources
import com.example.project.LauncherIconGenerator
import com.example.project.SdkCatalogRepository
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalNebulaGlass
import com.example.ui.theme.NeonGreen
import com.example.viewmodel.ProjectInsightsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ProjectInspectorDialog(
  project: AndroidProject?,
  insights: ProjectInsightsState,
  snippets: List<CodeSnippetEntity>,
  onSearchProject: (String) -> Unit,
  onOpenFile: (String) -> Unit,
  onInsertSnippet: (String) -> Unit,
  onSaveCustomSnippet: (title: String, language: String, category: String, code: String) -> Unit,
  onApplyIconToProject: (GeneratedIconResources) -> Unit,
  onDismiss: () -> Unit,
  initialTab: Int = 0,
  workspaceFolderLabel: String = "",
  onUpdateProjectSdks: (Int, Int, Int) -> Unit = { _, _, _ -> },
  onSyncStorage: () -> Unit = {},
  onPickWorkspaceFolder: () -> Unit = {},
  onAddGsonDependency: () -> Unit = {},
  onImportJsonUri: (Uri) -> Unit = {},
) {
  val glass = LocalNebulaGlass.current
  val context = LocalContext.current
  var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 5)) }
  var searchQuery by remember { mutableStateOf(insights.projectSearchQuery) }
  var newSnippetTitle by remember { mutableStateOf("") }
  var newSnippetCode by remember { mutableStateOf("") }

  val scope = rememberCoroutineScope()
  var uploadedIconBytes by remember { mutableStateOf<ByteArray?>(null) }
  var iconLoadError by remember { mutableStateOf<String?>(null) }
  val generatedPreview by
    produceState<GeneratedIconResources?>(initialValue = null, uploadedIconBytes) {
      value =
        uploadedIconBytes?.let { bytes ->
          withContext(Dispatchers.Default) {
            LauncherIconGenerator.generateFromPngBytes(bytes)
          }
        }
    }
  val iconPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
      uri?.let { picked ->
        scope.launch {
          val bytes =
            withContext(Dispatchers.IO) {
              runCatching { context.contentResolver.openInputStream(picked)?.use { it.readBytes() } }.getOrNull()
            }
          if (bytes != null && bytes.isNotEmpty()) {
            iconLoadError = null
            uploadedIconBytes = bytes
          } else {
            iconLoadError = "Could not read selected image."
          }
        }
      }
    }
  val jsonImportPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
      uri?.let { onImportJsonUri(it) }
    }

  val tabTitles = listOf("Health & Lint", "SDK & Folder", "Search & Symbols", "Deps & Perms", "Snippets", "App Icon")

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Project Studio Tools", style = MaterialTheme.typography.titleLarge)
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          tabTitles.forEachIndexed { idx, label ->
            FilterChip(
              selected = selectedTab == idx,
              onClick = { selectedTab = idx },
              label = { Text(label, style = MaterialTheme.typography.labelSmall) },
              modifier = Modifier.testTag("inspector_tab_$idx"),
            )
          }
        }
      }
    },
    text = {
      Column(modifier = Modifier.fillMaxWidth().heightIn(min = 260.dp, max = 440.dp)) {
        when (selectedTab) {
          0 -> {
            // Health & Live Project Diagnostics
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              insights.healthReport?.let { report ->
                item {
                  Surface(
                    color = glass.cardBg.copy(alpha = 0.8f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                  ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                      val grade =
                        when {
                          report.score >= 90 -> "A+"
                          report.score >= 80 -> "A"
                          report.score >= 65 -> "B"
                          else -> "C"
                        }
                      Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                      ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                          Icon(Icons.Filled.HealthAndSafety, contentDescription = null, tint = glass.primaryNeon)
                          Text("Health Score: ${report.score}/100 ($grade)", fontWeight = FontWeight.Bold)
                        }
                        Text("${report.criteria.count { it.passed }}/${report.criteria.size} passed", style = MaterialTheme.typography.labelSmall, color = glass.textMuted)
                      }
                      LinearProgressIndicator(
                        progress = { (report.score / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        color = glass.primaryNeon,
                      )
                      Text(
                        "Errors: ${report.errorCount} • Warnings: ${report.warningCount} • Files: ${project?.files?.size ?: 0}",
                        style = MaterialTheme.typography.labelSmall,
                        color = glass.textMuted,
                      )
                      report.criteria.forEach { c ->
                        Text(
                          "${if (c.passed) "[OK]" else "[!]"} ${c.label}: ${c.detail}",
                          style = MaterialTheme.typography.labelSmall,
                          color = if (c.passed) NeonGreen else glass.warningColor,
                        )
                      }
                    }
                  }
                }
              }

              if (insights.diagnostics.isEmpty()) {
                item {
                  Text("No static errors or warnings detected across project files.", color = NeonGreen)
                }
              } else {
                items(insights.diagnostics) { diagItem ->
                  val color =
                    if (diagItem.severity == DiagnosticSeverity.ERROR) glass.errorColor else glass.warningColor
                  Surface(
                    color = color.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(8.dp),
                    modifier =
                      Modifier.fillMaxWidth().clickable {
                        onOpenFile(diagItem.filePath)
                        onDismiss()
                      },
                  ) {
                    Row(
                      modifier = Modifier.padding(8.dp),
                      horizontalArrangement = Arrangement.spacedBy(6.dp),
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
                      Column {
                        Text("${diagItem.filePath}:${diagItem.line}", style = MaterialTheme.typography.labelMedium, color = color)
                        Text(diagItem.message, style = MaterialTheme.typography.labelSmall, color = glass.textPrimary)
                      }
                    }
                  }
                }
              }
            }
          }

          1 -> {
            // SDK Customization (Compile / Target / Min SDK) & Phone Storage Sync
            var minText by remember(project?.id, project?.minSdk) { mutableStateOf((project?.minSdk ?: 24).toString()) }
            var compileText by remember(project?.id, project?.compileSdk) { mutableStateOf((project?.compileSdk ?: 36).toString()) }
            var targetText by remember(project?.id, project?.targetSdk) { mutableStateOf((project?.targetSdk ?: 36).toString()) }
            val minVal = minText.toIntOrNull() ?: (project?.minSdk ?: 24)
            val compileVal = compileText.toIntOrNull() ?: (project?.compileSdk ?: 36)
            val targetVal = targetText.toIntOrNull() ?: (project?.targetSdk ?: 36)
            val sdkNotes = SdkCatalogRepository.validateSdkCombination(minVal, compileVal, targetVal)
            val hasSdkError = sdkNotes.any { it.isError }

            Column(
              modifier = Modifier.verticalScroll(rememberScrollState()),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Text("Custom Compile / Target / Min SDK", style = MaterialTheme.typography.titleMedium, color = glass.secondaryNeon)
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
              ) {
                OutlinedButton(onClick = { compileText = (compileVal - 1).coerceAtLeast(21).toString() }) {
                  Icon(Icons.Filled.Remove, contentDescription = "Decrease Compile SDK", modifier = Modifier.size(16.dp))
                }
                OutlinedTextField(
                  value = compileText,
                  onValueChange = { compileText = it.filter { c -> c.isDigit() } },
                  label = { Text("Compile SDK") },
                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                  singleLine = true,
                  modifier = Modifier.weight(1f).testTag("inspector_compile_sdk_input"),
                )
                OutlinedButton(onClick = { compileText = (compileVal + 1).coerceAtMost(45).toString() }) {
                  Icon(Icons.Filled.Add, contentDescription = "Increase Compile SDK", modifier = Modifier.size(16.dp))
                }
              }
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                  value = minText,
                  onValueChange = { minText = it.filter { c -> c.isDigit() } },
                  label = { Text("Min SDK") },
                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                  singleLine = true,
                  modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                  value = targetText,
                  onValueChange = { targetText = it.filter { c -> c.isDigit() } },
                  label = { Text("Target SDK") },
                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                  singleLine = true,
                  modifier = Modifier.weight(1f),
                )
              }
              sdkNotes.forEach { n ->
                Text(
                  n.message,
                  style = MaterialTheme.typography.labelSmall,
                  color = if (n.isError) glass.errorColor else glass.warningColor,
                )
              }
              Button(
                onClick = {
                  onUpdateProjectSdks(minVal, compileVal, targetVal)
                  onDismiss()
                },
                enabled = project != null && !hasSdkError,
                modifier = Modifier.fillMaxWidth().testTag("apply_project_sdks_button"),
              ) {
                Text("Apply SDKs to Gradle Config")
              }

              Surface(
                color = glass.cardBg.copy(alpha = 0.72f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = glass.primaryNeon, modifier = Modifier.size(16.dp))
                    Text("Dedicated Phone Storage Folder", style = MaterialTheme.typography.labelMedium, color = glass.textPrimary)
                  }
                  Text(
                    project?.projectLocation?.ifBlank { "NebulaProjects/${project.folderName}" } ?: "No open project",
                    style = MaterialTheme.typography.labelSmall,
                    color = glass.secondaryNeon,
                  )
                  if (workspaceFolderLabel.isNotBlank()) {
                    Text(
                      "Linked Phone Folder: $workspaceFolderLabel/${project?.folderName.orEmpty()}",
                      style = MaterialTheme.typography.labelSmall,
                      color = NeonGreen,
                    )
                  }
                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                      onClick = {
                        onSyncStorage()
                        onDismiss()
                      },
                      enabled = project != null,
                      modifier = Modifier.weight(1f),
                    ) {
                      Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(15.dp))
                      Spacer(Modifier.width(4.dp))
                      Text("Sync Folder")
                    }
                    OutlinedButton(onClick = onPickWorkspaceFolder, modifier = Modifier.weight(1f)) {
                      Text("Pick Root")
                    }
                  }
                }
              }
            }
          }

          2 -> {
            // Cross-File Search & Symbol Navigator
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                  value = searchQuery,
                  onValueChange = {
                    searchQuery = it
                    onSearchProject(it)
                  },
                  leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                  label = { Text("Search across project files") },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth().testTag("cross_file_search_input"),
                )
              }

              LazyColumn(modifier = Modifier.height(320.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (searchQuery.isNotBlank()) {
                  item {
                    Text(
                      "Matches (${insights.projectSearchHits.size})",
                      style = MaterialTheme.typography.labelMedium,
                      color = glass.secondaryNeon,
                    )
                  }
                  items(insights.projectSearchHits) { hit ->
                    Surface(
                      color = glass.cardBg.copy(alpha = 0.7f),
                      shape = RoundedCornerShape(8.dp),
                      modifier =
                        Modifier.fillMaxWidth().clickable {
                          onOpenFile(hit.filePath)
                          onDismiss()
                        },
                    ) {
                      Column(modifier = Modifier.padding(8.dp)) {
                        Text("${hit.filePath}:${hit.line}", style = MaterialTheme.typography.labelSmall, color = glass.primaryNeon)
                        Text(hit.lineText, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.labelSmall, color = glass.textPrimary)
                      }
                    }
                  }
                } else {
                  item {
                    Text(
                      "Project Symbols (${insights.symbols.size})",
                      style = MaterialTheme.typography.labelMedium,
                      color = glass.secondaryNeon,
                    )
                  }
                  items(insights.symbols.take(60)) { sym ->
                    Surface(
                      color = glass.cardBg.copy(alpha = 0.68f),
                      shape = RoundedCornerShape(8.dp),
                      modifier =
                        Modifier.fillMaxWidth().clickable {
                          onOpenFile(sym.filePath)
                          onDismiss()
                        },
                    ) {
                      Row(
                        modifier = Modifier.padding(8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                      ) {
                        Column(modifier = Modifier.weight(1f)) {
                          Text("${sym.kind}: ${sym.name}", style = MaterialTheme.typography.labelMedium, color = glass.textPrimary)
                          Text("${sym.filePath}:${sym.line}", style = MaterialTheme.typography.labelSmall, color = glass.textMuted)
                        }
                        Icon(Icons.Filled.Code, contentDescription = null, tint = glass.secondaryNeon, modifier = Modifier.size(16.dp))
                      }
                    }
                  }
                }
              }
            }
          }

          3 -> {
            // Gradle Dependency Inspector & Manifest Permissions Inspector
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              item {
                Row(
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Button(
                    onClick = onAddGsonDependency,
                    enabled = project != null,
                    modifier = Modifier.weight(1f).testTag("inspector_add_gson_button"),
                  ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add Gson", maxLines = 1)
                  }
                  OutlinedButton(
                    onClick = { jsonImportPicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                    enabled = project != null,
                    modifier = Modifier.weight(1f).testTag("inspector_import_json_button"),
                  ) {
                    Text("+ Import .json", maxLines = 1)
                  }
                }
              }
              item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  Icon(Icons.Filled.Extension, contentDescription = null, tint = glass.secondaryNeon, modifier = Modifier.size(16.dp))
                  Text("Gradle Dependencies (${insights.dependencies.size})", style = MaterialTheme.typography.labelMedium, color = glass.secondaryNeon)
                }
              }
              if (insights.dependencies.isEmpty()) {
                item { Text("No external dependencies declared in app/build.gradle.", style = MaterialTheme.typography.labelSmall, color = glass.textMuted) }
              } else {
                items(insights.dependencies) { dep ->
                  Surface(color = glass.cardBg.copy(alpha = 0.7f), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(8.dp)) {
                      Text(dep.coordinate, style = MaterialTheme.typography.labelMedium, color = glass.textPrimary)
                      Text("${dep.configuration} • ${dep.filePath}:${dep.line}", style = MaterialTheme.typography.labelSmall, color = glass.textMuted)
                    }
                  }
                }
              }

              item {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  Icon(Icons.Filled.Shield, contentDescription = null, tint = glass.primaryNeon, modifier = Modifier.size(16.dp))
                  Text("Manifest Permissions (${insights.permissions.size})", style = MaterialTheme.typography.labelMedium, color = glass.primaryNeon)
                }
              }
              if (insights.permissions.isEmpty()) {
                item { Text("No uses-permission entries in AndroidManifest.xml.", style = MaterialTheme.typography.labelSmall, color = glass.textMuted) }
              } else {
                items(insights.permissions) { perm ->
                  Surface(color = glass.cardBg.copy(alpha = 0.7f), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(8.dp)) {
                      Text("${perm.permissionName} (${perm.protectionLevel})", style = MaterialTheme.typography.labelMedium, color = glass.textPrimary)
                      Text(perm.description, style = MaterialTheme.typography.labelSmall, color = glass.textMuted)
                    }
                  }
                }
              }
            }
          }

          4 -> {
            // Code Snippets Library
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              items(snippets, key = { it.id }) { sn ->
                Surface(color = glass.cardBg.copy(alpha = 0.75f), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                  Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.SpaceBetween,
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Column(modifier = Modifier.weight(1f)) {
                        Text(sn.title, style = MaterialTheme.typography.labelMedium, color = glass.textPrimary)
                        Text("${sn.language} • ${sn.category}", style = MaterialTheme.typography.labelSmall, color = glass.secondaryNeon)
                      }
                      Button(
                        onClick = {
                          onInsertSnippet(sn.code)
                          onDismiss()
                        },
                        modifier = Modifier.testTag("insert_snippet_${sn.id}"),
                      ) {
                        Text("Insert")
                      }
                    }
                    Text(
                      sn.code.lines().take(3).joinToString("\n"),
                      fontFamily = JetBrainsMonoFontFamily,
                      style = MaterialTheme.typography.labelSmall,
                      color = glass.textMuted,
                    )
                  }
                }
              }

              item {
                Text("Save Custom Snippet", style = MaterialTheme.typography.labelMedium, color = glass.primaryNeon)
                OutlinedTextField(
                  value = newSnippetTitle,
                  onValueChange = { newSnippetTitle = it },
                  label = { Text("Snippet Title") },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                  value = newSnippetCode,
                  onValueChange = { newSnippetCode = it },
                  label = { Text("Code") },
                  maxLines = 4,
                  modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                  onClick = {
                    if (newSnippetTitle.isNotBlank() && newSnippetCode.isNotBlank()) {
                      onSaveCustomSnippet(newSnippetTitle, project?.programmingLanguage?.label ?: "Kotlin", "Custom", newSnippetCode)
                      newSnippetTitle = ""
                      newSnippetCode = ""
                    }
                  },
                ) {
                  Text("Save Snippet")
                }
              }
            }
          }

          else -> {
            // App Icon Updater for existing project
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
              Text(
                "Replace or configure adaptive + round launcher mipmap icons for ${project?.name ?: "this project"}.",
                style = MaterialTheme.typography.bodyMedium,
                color = glass.textSecondary,
              )
              OutlinedButton(
                onClick = {
                  iconPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
              ) {
                Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Select Image")
              }
              iconLoadError?.let { err ->
                Text(err, style = MaterialTheme.typography.labelSmall, color = glass.errorColor)
              }
              generatedPreview?.let { res ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                  Image(
                    bitmap = res.previewBitmap.asImageBitmap(),
                    contentDescription = "Square preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)),
                  )
                  Image(
                    bitmap = res.previewBitmap.asImageBitmap(),
                    contentDescription = "Round preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(56.dp).clip(CircleShape),
                  )
                  Button(
                    onClick = {
                      onApplyIconToProject(res)
                      onDismiss()
                    },
                  ) {
                    Text("Apply Icons")
                  }
                }
              }
            }
          }
        }
      }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
  )
}
