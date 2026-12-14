package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.project.ProjectMode
import com.example.project.ProjectSummary
import com.example.ui.components.GlassSurfaceCard
import com.example.ui.theme.CoralError
import com.example.ui.theme.LocalNebulaGlass
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ProjectsScreen(
  projects: List<ProjectSummary>,
  activeProjectId: String?,
  searchQuery: String,
  onSearchChange: (String) -> Unit,
  onCreateProject: (String, String, ProjectMode) -> Unit,
  onOpenProject: (String) -> Unit,
  onRenameProject: (String, String) -> Unit,
  onDuplicateProject: (String) -> Unit,
  onDeleteProject: (String) -> Unit,
  onImportZip: (String, InputStream) -> Unit,
  onExportActiveZip: (OutputStream) -> Unit,
) {
  val context = LocalContext.current
  val glass = LocalNebulaGlass.current
  var showCreateDialog by remember { mutableStateOf(false) }
  var renameTarget by remember { mutableStateOf<ProjectSummary?>(null) }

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
            it.packageName.contains(searchQuery, ignoreCase = true)
        }
      }
    }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth().height(140.dp)) {
          Image(
            painter = painterResource(id = R.drawable.img_ide_hero),
            contentDescription = "Nebula IDE Workspace Banner",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)),
          )
          Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              "Android Java Workspace",
              style = MaterialTheme.typography.headlineMedium,
              color = TextPrimary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Button(
                onClick = { showCreateDialog = true },
                colors =
                  ButtonDefaults.buttonColors(
                    containerColor = glass.primaryNeon,
                    contentColor = ObsidianBg,
                  ),
                modifier = Modifier.testTag("new_project_button"),
              ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("New Project", fontWeight = FontWeight.Bold)
              }
              OutlinedButton(
                onClick = { importLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                modifier = Modifier.testTag("import_project_button"),
              ) {
                Icon(Icons.Filled.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Import ZIP")
              }
              OutlinedButton(
                onClick = {
                  val activeName = projects.firstOrNull { it.id == activeProjectId }?.name ?: "nebula_project"
                  exportLauncher.launch("$activeName.zip")
                },
                modifier = Modifier.testTag("export_project_button"),
              ) {
                Icon(Icons.Filled.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Export")
              }
            }
          }
        }
      }
    }

    item {
      OutlinedTextField(
        value = searchQuery,
        onValueChange = onSearchChange,
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Search projects") },
        label = { Text("Search recent & saved projects") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("project_search_input"),
      )
    }

    items(filtered, key = { it.id }) { proj ->
      val isActive = proj.id == activeProjectId
      GlassSurfaceCard(
        modifier = Modifier.fillMaxWidth(),
        accentBorder = if (isActive) glass.primaryNeon else null,
      ) {
        Column(modifier = Modifier.padding(14.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(proj.name, style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                if (isActive) {
                  Surface(
                    color = glass.primaryNeon.copy(alpha = 0.2f),
                    shape = RoundedCornerShape(6.dp),
                  ) {
                    Text(
                      "ACTIVE",
                      style = MaterialTheme.typography.labelSmall,
                      color = glass.primaryNeon,
                      modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                  }
                }
              }
              Text(proj.packageName, style = MaterialTheme.typography.labelSmall, color = glass.secondaryNeon)
              Text(
                "${proj.mode.label} • ${proj.fileCount} files • Updated ${formatTimestamp(proj.updatedAt)}",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
              )
            }
          }
          Spacer(Modifier.height(10.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Button(
              onClick = { onOpenProject(proj.id) },
              modifier = Modifier.testTag("open_project_${proj.id}"),
            ) {
              Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Open")
            }
            Row {
              IconButton(
                onClick = { renameTarget = proj },
                modifier = Modifier.minimumInteractiveComponentSize(),
              ) {
                Icon(Icons.Filled.DriveFileRenameOutline, contentDescription = "Rename project", tint = TextSecondary)
              }
              IconButton(
                onClick = { onDuplicateProject(proj.id) },
                modifier = Modifier.minimumInteractiveComponentSize(),
              ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = "Duplicate project", tint = TextSecondary)
              }
              IconButton(
                onClick = { onDeleteProject(proj.id) },
                modifier = Modifier.minimumInteractiveComponentSize(),
              ) {
                Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete project", tint = CoralError)
              }
            }
          }
        }
      }
    }
  }

  if (showCreateDialog) {
    CreateProjectDialog(
      onDismiss = { showCreateDialog = false },
      onCreate = { name, pkg, mode ->
        showCreateDialog = false
        onCreateProject(name, pkg, mode)
      },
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
          label = { Text("Project Name") },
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
}

@Composable
private fun CreateProjectDialog(
  onDismiss: () -> Unit,
  onCreate: (String, String, ProjectMode) -> Unit,
) {
  var name by remember { mutableStateOf("NebulaJavaApp") }
  var pkg by remember { mutableStateOf("com.nebula.javaapp") }
  var mode by remember { mutableStateOf(ProjectMode.SINGLE_JAVA) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Create Java Android Project") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("App Name") },
          singleLine = true,
          modifier = Modifier.testTag("create_project_name_input"),
        )
        OutlinedTextField(
          value = pkg,
          onValueChange = { pkg = it },
          label = { Text("Package Name") },
          singleLine = true,
          modifier = Modifier.testTag("create_project_package_input"),
        )
        Text("Development Mode", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          ProjectMode.entries.forEach { m ->
            FilterChip(
              selected = mode == m,
              onClick = { mode = m },
              label = { Text(if (m == ProjectMode.SINGLE_JAVA) "Single Java" else "Full Project") },
              modifier = Modifier.testTag("mode_${m.name}"),
            )
          }
        }
        Text(mode.description, style = MaterialTheme.typography.bodyMedium, color = TextMuted)
      }
    },
    confirmButton = {
      Button(
        onClick = { onCreate(name, pkg, mode) },
        modifier = Modifier.testTag("confirm_create_project_button"),
      ) {
        Text("Create")
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

private fun formatTimestamp(ms: Long): String {
  if (ms <= 0L) return "now"
  return SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(ms))
}
