package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.project.ProjectSummary
import com.example.ui.components.GlassSurfaceCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalNebulaGlass
import com.example.ui.theme.NeonGreen
import com.example.viewmodel.ProjectUploadState

@Composable
fun UploadProjectScreen(
  uploadState: ProjectUploadState,
  projects: List<ProjectSummary>,
  activeProjectId: String?,
  lastUploadedProjectId: String?,
  onUploadZipUri: (Uri) -> Unit,
  onUploadFolderUri: (Uri) -> Unit,
  onUploadSourceFilesUris: (List<Uri>) -> Unit,
  onResetUploadState: () -> Unit,
  onNavigateToProjects: () -> Unit,
  onOpenProjectInEditor: (String) -> Unit,
  onAddGsonDependency: (projectId: String, includeRetrofitConverter: Boolean) -> Unit,
  onImportJsonUriToProject: (projectId: String, uri: Uri, placeInAssets: Boolean) -> Unit,
  onCreateJsonFileInProject: (projectId: String, fileName: String, jsonContent: String, placeInAssets: Boolean) -> Unit,
) {
  val context = LocalContext.current
  val glass = LocalNebulaGlass.current

  var pendingUploadTrigger by remember { mutableStateOf<(() -> Unit)?>(null) }
  var selectedTargetProjectId by remember(projects, activeProjectId, lastUploadedProjectId) {
    mutableStateOf(
      lastUploadedProjectId?.takeIf { id -> projects.any { it.id == id } }
        ?: activeProjectId?.takeIf { id -> projects.any { it.id == id } }
        ?: projects.firstOrNull()?.id,
    )
  }
  var includeRetrofitConverter by remember { mutableStateOf(false) }
  var placeJsonInAssets by remember { mutableStateOf(true) }
  var showCreateJsonDialog by remember { mutableStateOf(false) }

  LaunchedEffect(lastUploadedProjectId) {
    if (!lastUploadedProjectId.isNullOrBlank() && projects.any { it.id == lastUploadedProjectId }) {
      selectedTargetProjectId = lastUploadedProjectId
    }
  }

  val notificationPermLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
      pendingUploadTrigger?.invoke()
      pendingUploadTrigger = null
    }

  fun runWithOptionalNotificationPermission(action: () -> Unit) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) {
      pendingUploadTrigger = action
      notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
      action()
    }
  }

  val zipPickerLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
      uri?.let { onUploadZipUri(it) }
    }

  val folderPickerLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
      uri?.let { treeUri ->
        runCatching {
          context.contentResolver.takePersistableUriPermission(
            treeUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION,
          )
        }
        onUploadFolderUri(treeUri)
      }
    }

  val multiFilePickerLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
      if (uris.isNotEmpty()) {
        onUploadSourceFilesUris(uris)
      }
    }

  val jsonFilePickerLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
      val targetId = selectedTargetProjectId ?: return@rememberLauncherForActivityResult
      uri?.let { onImportJsonUriToProject(targetId, it, placeJsonInAssets) }
    }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Box(
              modifier =
                Modifier
                  .size(44.dp)
                  .clip(RoundedCornerShape(12.dp))
                  .background(glass.primaryNeon.copy(alpha = 0.16f)),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                Icons.Filled.CloudUpload,
                contentDescription = "Upload project or source files",
                tint = glass.primaryNeon,
                modifier = Modifier.size(24.dp),
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                "Upload Project & Source Code",
                style = MaterialTheme.typography.headlineSmall,
                color = glass.textPrimary,
                fontWeight = FontWeight.Bold,
              )
              Text(
                "Pick any project folder, ZIP archive, or source files from My Files — Nebula auto-reads package, language, SDK & adds it to your Projects list.",
                style = MaterialTheme.typography.bodySmall,
                color = glass.textSecondary,
              )
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
              onClick = {
                runWithOptionalNotificationPermission {
                  folderPickerLauncher.launch(null)
                }
              },
              enabled = !uploadState.isUploading,
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = glass.primaryNeon,
                  contentColor = glass.onPrimaryAction,
                ),
              modifier = Modifier.weight(1f).testTag("upload_folder_button"),
            ) {
              Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Folder", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
            }

            Button(
              onClick = {
                runWithOptionalNotificationPermission {
                  zipPickerLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*"))
                }
              },
              enabled = !uploadState.isUploading,
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = glass.secondaryNeon,
                  contentColor = glass.onPrimaryAction,
                ),
              modifier = Modifier.weight(1f).testTag("upload_zip_button"),
            ) {
              Icon(Icons.Filled.Archive, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("ZIP File", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
            }
          }

          OutlinedButton(
            onClick = {
              runWithOptionalNotificationPermission {
                multiFilePickerLauncher.launch(arrayOf("*/*"))
              }
            },
            enabled = !uploadState.isUploading,
            modifier = Modifier.fillMaxWidth().testTag("upload_source_files_button"),
          ) {
            Icon(Icons.Filled.Description, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
              "Upload Source Files (.java, .kt, .xml, .json, .gradle) from My Files",
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }

    if (uploadState.isUploading || uploadState.isCompleted || uploadState.errorMessage != null) {
      item {
        val animatedProgress by
          animateFloatAsState(
            targetValue = uploadState.progress.coerceIn(0f, 1f),
            animationSpec = tween(durationMillis = 360),
            label = "upload_progress",
          )
        val infiniteTransition = rememberInfiniteTransition(label = "upload_pulse")
        val pulseScale by
          infiniteTransition.animateFloat(
            initialValue = 0.94f,
            targetValue = 1.08f,
            animationSpec = infiniteRepeatable(animation = tween(750), repeatMode = RepeatMode.Reverse),
            label = "pulse_scale",
          )
        val percent = (animatedProgress * 100f).toInt().coerceIn(0, 100)

        GlassSurfaceCard(
          modifier = Modifier.fillMaxWidth().testTag("upload_progress_card"),
          accentBorder =
            when {
              uploadState.errorMessage != null -> glass.errorColor
              uploadState.isCompleted -> NeonGreen
              else -> glass.primaryNeon
            },
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              when {
                uploadState.errorMessage != null -> {
                  Icon(
                    Icons.Filled.ErrorOutline,
                    contentDescription = "Upload error",
                    tint = glass.errorColor,
                    modifier = Modifier.size(36.dp),
                  )
                }
                uploadState.isCompleted -> {
                  AnimatedVisibility(
                    visible = true,
                    enter = fadeIn() + scaleIn(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
                  ) {
                    Icon(
                      Icons.Filled.CheckCircle,
                      contentDescription = "Upload complete",
                      tint = NeonGreen,
                      modifier = Modifier.size(38.dp),
                    )
                  }
                }
                else -> {
                  Box(contentAlignment = Alignment.Center, modifier = Modifier.size(44.dp)) {
                    CircularProgressIndicator(
                      progress = { animatedProgress.coerceAtLeast(0.08f) },
                      color = glass.primaryNeon,
                      trackColor = glass.textMuted.copy(alpha = 0.28f),
                      strokeWidth = 3.5.dp,
                      modifier = Modifier.fillMaxSize().scale(pulseScale),
                    )
                    Text(
                      "$percent%",
                      style = MaterialTheme.typography.labelSmall,
                      color = glass.primaryNeon,
                      fontWeight = FontWeight.Bold,
                    )
                  }
                }
              }

              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text =
                    when {
                      uploadState.errorMessage != null -> "Upload Failed"
                      uploadState.isCompleted -> "Upload Complete • Notification Sent"
                      else -> "Uploading & Parsing Project..."
                    },
                  style = MaterialTheme.typography.titleMedium,
                  color =
                    when {
                      uploadState.errorMessage != null -> glass.errorColor
                      uploadState.isCompleted -> NeonGreen
                      else -> glass.textPrimary
                    },
                  fontWeight = FontWeight.Bold,
                )
                if (uploadState.sourceLabel.isNotBlank()) {
                  Text(
                    uploadState.sourceLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = glass.secondaryNeon,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
            }

            LinearProgressIndicator(
              progress = { animatedProgress },
              color =
                when {
                  uploadState.errorMessage != null -> glass.errorColor
                  uploadState.isCompleted -> NeonGreen
                  else -> glass.primaryNeon
                },
              trackColor = glass.textMuted.copy(alpha = 0.28f),
              modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
            )

            Text(
              text = uploadState.errorMessage ?: uploadState.stageLabel,
              style = MaterialTheme.typography.bodySmall,
              color = if (uploadState.errorMessage != null) glass.errorColor else glass.textSecondary,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )

            if (uploadState.processedFiles > 0 || uploadState.processedBytes > 0L) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  "Files: ${uploadState.processedFiles}" +
                    if (uploadState.totalFiles > uploadState.processedFiles) " / ${uploadState.totalFiles}" else "",
                  style = MaterialTheme.typography.labelSmall,
                  color = glass.textMuted,
                )
                Text(
                  "Size: ${Formatter.formatShortFileSize(context, uploadState.processedBytes)}",
                  style = MaterialTheme.typography.labelSmall,
                  color = glass.textMuted,
                )
              }
            }

            val imported = uploadState.importedProject
            if (uploadState.isCompleted && imported != null) {
              Surface(
                color = glass.surfaceBg.copy(alpha = 0.65f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, NeonGreen.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Text(
                    imported.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = glass.textPrimary,
                    fontWeight = FontWeight.Bold,
                  )
                  Text(
                    "Package: ${imported.packageName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = glass.secondaryNeon,
                  )
                  Text(
                    "${imported.programmingLanguage.label} • ${imported.mode.label} • API ${imported.minSdk}–${imported.compileSdk} • ${imported.files.size} files",
                    style = MaterialTheme.typography.labelSmall,
                    color = glass.textSecondary,
                  )
                }
              }

              Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                  onClick = onNavigateToProjects,
                  colors =
                    ButtonDefaults.buttonColors(
                      containerColor = NeonGreen,
                      contentColor = glass.onPrimaryAction,
                    ),
                  modifier = Modifier.weight(1f).testTag("upload_done_projects_button"),
                ) {
                  Icon(Icons.Filled.FolderCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Projects List", fontWeight = FontWeight.Bold, maxLines = 1)
                }
                OutlinedButton(
                  onClick = { onOpenProjectInEditor(imported.id) },
                  modifier = Modifier.weight(1f).testTag("upload_done_editor_button"),
                ) {
                  Icon(Icons.Filled.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Open Code", maxLines = 1)
                }
                OutlinedButton(
                  onClick = onResetUploadState,
                  modifier = Modifier.testTag("upload_reset_button"),
                ) {
                  Icon(Icons.Filled.Refresh, contentDescription = "Reset upload status", modifier = Modifier.size(16.dp))
                }
              }
            }
          }
        }
      }
    }

    item {
      val selectedProject = projects.firstOrNull { it.id == selectedTargetProjectId }
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.DataObject, contentDescription = null, tint = glass.secondaryNeon)
            Column(modifier = Modifier.weight(1f)) {
              Text(
                "Add Gson & JSON to Any Project",
                style = MaterialTheme.typography.titleMedium,
                color = glass.textPrimary,
                fontWeight = FontWeight.Bold,
              )
              Text(
                "Add com.google.code.gson:gson:2.11.0 or import .json / google-services.json into any project below.",
                style = MaterialTheme.typography.bodySmall,
                color = glass.textSecondary,
              )
            }
          }

          if (projects.isEmpty()) {
            Text(
              "No projects available yet. Upload or create a project first.",
              style = MaterialTheme.typography.bodySmall,
              color = glass.textMuted,
            )
          } else {
            Text(
              "Target Project:",
              style = MaterialTheme.typography.labelMedium,
              color = glass.secondaryNeon,
            )
            Row(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            ) {
              projects.forEach { proj ->
                val isSelected = proj.id == selectedTargetProjectId
                FilterChip(
                  selected = isSelected,
                  onClick = { selectedTargetProjectId = proj.id },
                  label = {
                    Text(
                      if (proj.id == lastUploadedProjectId) "${proj.name} (New)" else proj.name,
                      maxLines = 1,
                    )
                  },
                  modifier = Modifier.testTag("gson_target_${proj.name}"),
                )
              }
            }

            selectedProject?.let { target ->
              Text(
                "Selected: ${target.name} (${target.packageName}) • ${target.fileCount} files",
                style = MaterialTheme.typography.labelSmall,
                color = glass.textMuted,
              )
            }

            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier =
                Modifier
                  .fillMaxWidth()
                  .clickable { includeRetrofitConverter = !includeRetrofitConverter },
            ) {
              Checkbox(
                checked = includeRetrofitConverter,
                onCheckedChange = { includeRetrofitConverter = it },
              )
              Text(
                "Also add Retrofit Gson Converter (converter-gson:2.11.0)",
                style = MaterialTheme.typography.bodySmall,
                color = glass.textSecondary,
              )
            }

            Button(
              onClick = {
                selectedTargetProjectId?.let { id ->
                  onAddGsonDependency(id, includeRetrofitConverter)
                }
              },
              enabled = selectedTargetProjectId != null,
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = glass.primaryNeon,
                  contentColor = glass.onPrimaryAction,
                ),
              modifier = Modifier.fillMaxWidth().testTag("add_gson_library_button"),
            ) {
              Icon(Icons.Filled.LibraryAdd, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text("Add Gson Library (2.11.0)", fontWeight = FontWeight.Bold)
            }

            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier =
                Modifier
                  .fillMaxWidth()
                  .clickable { placeJsonInAssets = !placeJsonInAssets },
            ) {
              Checkbox(
                checked = placeJsonInAssets,
                onCheckedChange = { placeJsonInAssets = it },
              )
              Text(
                "Save .json in app/src/main/assets (google-services.json always -> app/)",
                style = MaterialTheme.typography.bodySmall,
                color = glass.textSecondary,
              )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
              OutlinedButton(
                onClick = {
                  jsonFilePickerLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
                enabled = selectedTargetProjectId != null,
                modifier = Modifier.weight(1f).testTag("import_json_file_button"),
              ) {
                Icon(Icons.Filled.DataObject, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Import .json", maxLines = 1)
              }

              OutlinedButton(
                onClick = { showCreateJsonDialog = true },
                enabled = selectedTargetProjectId != null,
                modifier = Modifier.weight(1f).testTag("create_json_file_button"),
              ) {
                Icon(Icons.Filled.AddCircleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Create JSON", maxLines = 1)
              }
            }
          }
        }
      }
    }
  }

  if (showCreateJsonDialog && selectedTargetProjectId != null) {
    val targetProj = projects.firstOrNull { it.id == selectedTargetProjectId }
    var jsonFileName by remember(selectedTargetProjectId) { mutableStateOf("config.json") }
    var jsonBody by remember(selectedTargetProjectId) {
      mutableStateOf(
        """
        {
          "appName": "${targetProj?.name ?: "NebulaApp"}",
          "packageName": "${targetProj?.packageName ?: "com.nebula.app"}",
          "gsonEnabled": true,
          "items": [
            { "id": 1, "title": "Sample Entry" }
          ]
        }
        """.trimIndent(),
      )
    }

    AlertDialog(
      onDismissRequest = { showCreateJsonDialog = false },
      title = { Text("Add JSON File to ${targetProj?.name ?: "Project"}") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = jsonFileName,
            onValueChange = { jsonFileName = it },
            label = { Text("File name (e.g. data.json or google-services.json)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("custom_json_filename_input"),
          )
          OutlinedTextField(
            value = jsonBody,
            onValueChange = { jsonBody = it },
            label = { Text("JSON Content") },
            minLines = 6,
            maxLines = 10,
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
            modifier = Modifier.fillMaxWidth().testTag("custom_json_body_input"),
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            selectedTargetProjectId?.let { id ->
              onCreateJsonFileInProject(id, jsonFileName, jsonBody, placeJsonInAssets)
            }
            showCreateJsonDialog = false
          },
          modifier = Modifier.testTag("confirm_create_json_button"),
        ) {
          Text("Save JSON")
        }
      },
      dismissButton = {
        TextButton(onClick = { showCreateJsonDialog = false }) { Text("Cancel") }
      },
    )
  }
}
