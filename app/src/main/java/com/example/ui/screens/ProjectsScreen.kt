package com.example.ui.screens

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.db.BuildPresetEntity
import com.example.data.db.ProjectBackupEntity
import com.example.project.GeneratedIconResources
import com.example.project.ProgrammingLanguage
import com.example.project.ProjectCreationConfig
import com.example.project.ProjectSummary
import com.example.ui.components.GlassSurfaceCard
import com.example.ui.components.ProjectIconThumbnail
import com.example.ui.theme.LocalNebulaGlass
import com.example.viewmodel.AiProjectDraftState
import com.example.viewmodel.SdkCatalogState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ProjectsScreen(
  projects: List<ProjectSummary>,
  backups: List<ProjectBackupEntity>,
  activeProjectId: String?,
  searchQuery: String,
  sdkCatalogState: SdkCatalogState,
  presets: List<BuildPresetEntity>,
  onLoadProjectIconPreview: (String) -> ByteArray?,
  onRefreshSdkCatalog: () -> Unit,
  onSearchChange: (String) -> Unit,
  onCreateConfiguredProject: (ProjectCreationConfig, GeneratedIconResources?) -> Unit,
  onOpenProject: (String) -> Unit,
  onRenameProject: (String, String) -> Unit,
  onDuplicateProject: (String) -> Unit,
  onDeleteProject: (String) -> Unit,
  onCreateBackup: (String) -> Unit,
  onRestoreBackup: (ProjectBackupEntity) -> Unit,
  onImportZip: (String, InputStream) -> Unit,
  onExportActiveZip: (OutputStream) -> Unit,
  hasAiKey: Boolean = false,
  aiProjectDraftState: AiProjectDraftState = AiProjectDraftState(),
  workspaceFolderLabel: String = "",
  lastUploadedProjectId: String? = null,
  onPickWorkspaceFolder: () -> Unit = {},
  onNavigateUpload: () -> Unit = {},
  onAddGsonToProject: (String) -> Unit = {},
  onGenerateAiProjectBlueprint: (String, ProgrammingLanguage, Int, Int, Int) -> Unit = { _, _, _, _, _ -> },
  onClearAiProjectDraft: () -> Unit = {},
) {
  val context = LocalContext.current
  val glass = LocalNebulaGlass.current
  var showCreateDialog by remember { mutableStateOf(false) }
  var renameTarget by remember { mutableStateOf<ProjectSummary?>(null) }
  var showBackupsDialog by remember { mutableStateOf(false) }

  val importLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
      uri?.let {
        context.contentResolver.openInputStream(it)?.use { stream ->
          val fileName = it.lastPathSegment?.substringAfterLast('/')?.removeSuffix(".zip") ?: "ImportedApp"
          onImportZip(fileName, stream)
        }
      }
    }

  val exportLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
      uri?.let {
        context.contentResolver.openOutputStream(it)?.use { stream ->
          onExportActiveZip(stream)
        }
      }
    }

  val filtered =
    remember(projects, searchQuery) {
      if (searchQuery.isBlank()) projects
      else {
        projects.filter {
          it.name.contains(searchQuery, ignoreCase = true) ||
            it.packageName.contains(searchQuery, ignoreCase = true) ||
            it.applicationId.contains(searchQuery, ignoreCase = true)
        }
      }
    }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Project Workspace", style = MaterialTheme.typography.headlineMedium, color = glass.textPrimary)
              Text(
                "${projects.size} Android projects • Multi-file Java/Kotlin IDE",
                style = MaterialTheme.typography.bodyMedium,
                color = glass.textSecondary,
              )
            }
            Button(
              onClick = { showCreateDialog = true },
              colors = ButtonDefaults.buttonColors(containerColor = glass.primaryNeon, contentColor = glass.onPrimaryAction),
              modifier = Modifier.testTag("new_project_button"),
            ) {
              Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text("New Project", fontWeight = FontWeight.Bold)
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
              onClick = onNavigateUpload,
              modifier = Modifier.weight(1f).testTag("projects_upload_shortcut_button"),
            ) {
              Icon(Icons.Filled.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Upload", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
            OutlinedButton(
              onClick = { importLauncher.launch(arrayOf("application/zip", "*/*")) },
              modifier = Modifier.weight(1f).testTag("import_zip_button"),
            ) {
              Text("ZIP", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
            OutlinedButton(
              onClick = { exportLauncher.launch("NebulaProject.zip") },
              modifier = Modifier.weight(1f).testTag("export_zip_button"),
            ) {
              Icon(Icons.Filled.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Export", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
            OutlinedButton(
              onClick = { showBackupsDialog = true },
              modifier = Modifier.weight(1f).testTag("backups_manager_button"),
            ) {
              Icon(Icons.Filled.Backup, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Backups", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
          }

          OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            label = { Text("Search projects by name, package, or ID") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("project_search_input"),
          )
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text =
                if (workspaceFolderLabel.isNotBlank()) "Phone Folder Sync: $workspaceFolderLabel"
                else "Per-project folder: Android/data/NebulaProjects",
              style = MaterialTheme.typography.labelSmall,
              color = glass.secondaryNeon,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onPickWorkspaceFolder, modifier = Modifier.testTag("pick_workspace_folder_button")) {
              Text("Pick Phone Folder", style = MaterialTheme.typography.labelSmall)
            }
          }
        }
      }
    }

    items(filtered, key = { it.id }) { proj ->
      val isActive = proj.id == activeProjectId
      val iconBytes by produceState<ByteArray?>(initialValue = null, key1 = proj.id, key2 = proj.updatedAt) {
        value = withContext(Dispatchers.IO) { onLoadProjectIconPreview(proj.id) }
      }
      GlassSurfaceCard(
        modifier = Modifier.fillMaxWidth().testTag("project_card_${proj.name}"),
        accentBorder = if (isActive) glass.primaryNeon else null,
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ProjectIconThumbnail(
              iconBytes = iconBytes,
              contentDescription = "${proj.name} app icon",
              modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)),
            )
            Column(modifier = Modifier.weight(1f)) {
              Text(proj.name, style = MaterialTheme.typography.titleLarge, color = glass.textPrimary)
              Text(proj.packageName, style = MaterialTheme.typography.bodyMedium, color = glass.secondaryNeon)
              Text(
                "${proj.programmingLanguage.label} • API ${proj.minSdk}–${proj.targetSdk} • ${proj.fileCount} files",
                style = MaterialTheme.typography.labelSmall,
                color = glass.textMuted,
              )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
              if (proj.id == lastUploadedProjectId) {
                Surface(
                  color = com.example.ui.theme.NeonGreen.copy(alpha = 0.16f),
                  shape = RoundedCornerShape(8.dp),
                ) {
                  Text(
                    "UPLOADED",
                    style = MaterialTheme.typography.labelSmall,
                    color = com.example.ui.theme.NeonGreen,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                  )
                }
              }
              if (isActive) {
                Surface(
                  color = glass.primaryNeon.copy(alpha = 0.16f),
                  shape = RoundedCornerShape(8.dp),
                ) {
                  Text(
                    "ACTIVE",
                    style = MaterialTheme.typography.labelSmall,
                    color = glass.primaryNeon,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                  )
                }
              }
            }
          }

          Text(
            "Updated ${SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(proj.updatedAt))}" +
              (if (proj.folderName.isNotBlank()) " • Folder: ${proj.folderName}" else "") +
              if (proj.hasCustomIcon) " • Custom Icon" else "",
            style = MaterialTheme.typography.labelSmall,
            color = glass.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )

          Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
              onClick = { onOpenProject(proj.id) },
              modifier = Modifier.weight(1f).testTag("open_project_${proj.name}"),
            ) {
              Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Open in Studio", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
              onClick = { onAddGsonToProject(proj.id) },
              modifier = Modifier.testTag("add_gson_project_${proj.name}"),
            ) {
              Text("+ Gson", style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
            IconButton(onClick = { renameTarget = proj }) {
              Icon(Icons.Filled.DriveFileRenameOutline, contentDescription = "Rename project", tint = glass.textSecondary)
            }
            IconButton(onClick = { onDuplicateProject(proj.id) }) {
              Icon(Icons.Filled.ContentCopy, contentDescription = "Duplicate project", tint = glass.secondaryNeon)
            }
            IconButton(onClick = { onDeleteProject(proj.id) }) {
              Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete project", tint = glass.errorColor)
            }
          }
        }
      }
    }
  }

  if (showCreateDialog) {
    CreateProjectDialog(
      sdkCatalogState = sdkCatalogState,
      presets = presets,
      onRefreshSdkCatalog = onRefreshSdkCatalog,
      onDismiss = {
        showCreateDialog = false
        onClearAiProjectDraft()
      },
      onCreateConfiguredProject = { cfg, icon ->
        showCreateDialog = false
        onClearAiProjectDraft()
        onCreateConfiguredProject(cfg, icon)
      },
      hasAiKey = hasAiKey,
      aiProjectDraftState = aiProjectDraftState,
      workspaceFolderLabel = workspaceFolderLabel,
      onPickWorkspaceFolder = onPickWorkspaceFolder,
      onGenerateAiBlueprint = onGenerateAiProjectBlueprint,
      onClearAiBlueprint = onClearAiProjectDraft,
    )
  }

  renameTarget?.let { target ->
    var newName by remember(target.id) { mutableStateOf(target.name) }
    AlertDialog(
      onDismissRequest = { renameTarget = null },
      title = { Text("Rename Project") },
      text = {
        OutlinedTextField(
          value = newName,
          onValueChange = { newName = it },
          label = { Text("New Project Name") },
          singleLine = true,
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onRenameProject(target.id, newName)
            renameTarget = null
          },
        ) {
          Text("Rename")
        }
      },
      dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } },
    )
  }

  if (showBackupsDialog) {
    var backupLabel by remember { mutableStateOf("snapshot_${System.currentTimeMillis() % 10000}") }
    AlertDialog(
      onDismissRequest = { showBackupsDialog = false },
      title = { Text("Project Backups & Restore") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
              value = backupLabel,
              onValueChange = { backupLabel = it },
              label = { Text("Backup Label") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
            Button(onClick = { onCreateBackup(backupLabel.ifBlank { "manual" }) }) {
              Text("Backup")
            }
          }
          if (backups.isEmpty()) {
            Text("No local project backups stored yet.", color = glass.textMuted)
          } else {
            LazyColumn(modifier = Modifier.height(260.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              items(backups, key = { it.id }) { bk ->
                Surface(
                  color = glass.cardBg.copy(alpha = 0.75f),
                  shape = RoundedCornerShape(10.dp),
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Column(modifier = Modifier.weight(1f)) {
                      Text("${bk.projectName} • ${bk.label}", style = MaterialTheme.typography.labelMedium, color = glass.textPrimary)
                      Text(
                        "${bk.fileCount} files • ${Formatter.formatShortFileSize(context, bk.sizeBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = glass.textMuted,
                      )
                    }
                    OutlinedButton(
                      onClick = {
                        onRestoreBackup(bk)
                        showBackupsDialog = false
                      },
                    ) {
                      Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(Modifier.width(4.dp))
                      Text("Restore")
                    }
                  }
                }
              }
            }
          }
        }
      },
      confirmButton = { TextButton(onClick = { showBackupsDialog = false }) { Text("Close") } },
    )
  }
}
