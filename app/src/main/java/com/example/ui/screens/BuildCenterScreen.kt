package com.example.ui.screens

import android.content.Intent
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.data.db.BuildHistoryEntity
import com.example.github.StageState
import com.example.security.GitHubPublicStatus
import com.example.ui.components.GlassSurfaceCard
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.CoralError
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalNebulaGlass
import com.example.ui.theme.NeonGreen
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.viewmodel.BuildWorkflowState
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BuildCenterScreen(
  projectName: String?,
  buildModelId: String,
  githubStatus: GitHubPublicStatus,
  buildState: BuildWorkflowState,
  history: List<BuildHistoryEntity>,
  onRunBuild: () -> Unit,
  onCancelMonitor: () -> Unit,
  onApprovePreBuildPrep: () -> Unit,
  onSkipPreBuildPrep: () -> Unit,
  onAnalyzeFailure: () -> Unit,
  onApproveFixesAndRebuild: () -> Unit,
  onDiscardFixes: () -> Unit,
  onDownloadArtifact: (historyId: Long, artifactId: Long, preferredName: String, onDone: (File) -> Unit) -> Unit,
  onDeleteHistoryItem: (Long) -> Unit,
  onShowMessage: (String) -> Unit,
) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  val glass = LocalNebulaGlass.current

  var logsModalContent by remember { mutableStateOf<String?>(null) }
  var pendingSaveSourceFile by remember { mutableStateOf<File?>(null) }

  val saveApkLauncher =
    rememberLauncherForActivityResult(
      ActivityResultContracts.CreateDocument("application/vnd.android.package-archive"),
    ) { destUri: Uri? ->
      val src = pendingSaveSourceFile
      pendingSaveSourceFile = null
      if (destUri != null && src != null && src.exists()) {
        context.contentResolver.openOutputStream(destUri)?.use { out ->
          src.inputStream().use { inp -> inp.copyTo(out) }
        }
        onShowMessage("Saved APK to selected location")
      }
    }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Cloud Build Trigger Card
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("GitHub Cloud APK Builder", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
              Text(
                "Project: ${projectName ?: "None"}",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
              )
            }
            if (buildState.isBuilding) {
              OutlinedButton(onClick = onCancelMonitor) {
                Icon(Icons.Filled.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Stop Monitor")
              }
            } else {
              Button(
                onClick = onRunBuild,
                colors = ButtonDefaults.buttonColors(containerColor = glass.primaryNeon, contentColor = ObsidianBg),
                modifier = Modifier.testTag("build_center_run_button"),
              ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("RUN & BUILD APK", fontWeight = FontWeight.Bold)
              }
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReadinessBadge(
              label = if (buildModelId.isNotBlank()) "Build AI: $buildModelId" else "Build AI: Missing",
              ready = buildModelId.isNotBlank(),
            )
            ReadinessBadge(
              label = if (githubStatus.isConfigured) "GitHub: Ready" else "GitHub: Setup Needed",
              ready = githubStatus.isConfigured,
            )
          }

          Text(buildState.statusBanner, style = MaterialTheme.typography.titleMedium, color = glass.secondaryNeon)
          buildState.errorMessage?.let { err ->
            Text(err, style = MaterialTheme.typography.bodyMedium, color = CoralError)
          }
        }
      }
    }

    // Pre-build Gemini Build Model Approval Card
    if (buildState.pendingPreBuildPrep.isNotEmpty()) {
      item {
        GlassSurfaceCard(modifier = Modifier.fillMaxWidth(), accentBorder = AmberWarning) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Pre-Build Preparation Proposals", style = MaterialTheme.typography.titleLarge, color = AmberWarning)
            Text(buildState.pendingPreBuildExplanation, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            buildState.pendingPreBuildPrep.forEach { change ->
              Text("• ${change.relativePath}: ${change.summary}", style = MaterialTheme.typography.labelSmall, color = CyberCyan)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Button(onClick = onApprovePreBuildPrep, modifier = Modifier.testTag("approve_prebuild_button")) {
                Text("Approve & Build")
              }
              OutlinedButton(onClick = onSkipPreBuildPrep) { Text("Build As-Is") }
            }
          }
        }
      }
    }

    // Real 8-Stage Build Monitor
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("REAL-TIME BUILD MONITOR", style = MaterialTheme.typography.labelMedium, color = glass.secondaryNeon)
          val st = buildState.stages
          StageRow("1. Upload Status", st.uploadStatus)
          StageRow("2. Workflow Status", st.workflowStatus)
          StageRow("3. Dependency Installation", st.dependencyInstallation)
          StageRow("4. Java Compilation", st.javaCompilation)
          StageRow("5. Resource Processing", st.resourceProcessing)
          StageRow("6. APK Generation", st.apkGeneration)
          StageRow("7. Artifact Upload", st.artifactUpload)
          StageRow("8. Build Completion", st.buildCompletion)
        }
      }
    }

    // Latest Build Result (BUILD SUCCESSFUL or Failure + AI Fix Approval)
    buildState.latestResult?.let { result ->
      item {
        if (result.succeeded) {
          GlassSurfaceCard(modifier = Modifier.fillMaxWidth(), accentBorder = NeonGreen) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text("BUILD SUCCESSFUL", style = MaterialTheme.typography.headlineMedium, color = NeonGreen)
              val artifact = result.artifact
              val apkDisplayName =
                result.localApkFilePath?.substringAfterLast('/')
                  ?: "${artifact?.name ?: "app-debug"}.apk"
              val sizeLabel =
                artifact?.sizeInBytes?.let { Formatter.formatShortFileSize(context, it) } ?: "Unknown"

              Text("APK File Name: $apkDisplayName", color = TextPrimary)
              Text("APK Size: $sizeLabel", color = TextSecondary)
              Text("Version: ${result.versionName}", color = TextSecondary)
              Text("Package Name: ${result.packageName}", style = MaterialTheme.typography.labelSmall, color = CyberCyan)

              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (artifact != null) {
                  Button(
                    onClick = {
                      onDownloadArtifact(result.historyId, artifact.artifactId, apkDisplayName) {}
                    },
                    enabled = buildState.isDownloadingArtifactId != artifact.artifactId,
                    modifier = Modifier.testTag("download_apk_button"),
                  ) {
                    if (buildState.isDownloadingArtifactId == artifact.artifactId) {
                      CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                      Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text("Download APK")
                  }
                }
                result.localApkFilePath?.let { localPath ->
                  val f = File(localPath)
                  if (f.exists()) {
                    OutlinedButton(
                      onClick = {
                        pendingSaveSourceFile = f
                        saveApkLauncher.launch(f.name)
                      },
                    ) {
                      Icon(Icons.Filled.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(Modifier.width(4.dp))
                      Text("Save APK")
                    }
                  }
                }
              }

              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                  onClick = {
                    if (result.webRunUrl.isNotBlank()) {
                      clipboard.setText(AnnotatedString(result.webRunUrl))
                      onShowMessage("Copied GitHub Actions run link (no secrets exposed)")
                    }
                  },
                ) {
                  Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Copy Download Link")
                }
                OutlinedButton(onClick = { logsModalContent = result.buildLogs.ifBlank { "No logs returned." } }) {
                  Icon(Icons.Filled.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Build Logs")
                }
              }
            }
          }
        } else {
          GlassSurfaceCard(modifier = Modifier.fillMaxWidth(), accentBorder = CoralError) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
              Text("BUILD FAILED", style = MaterialTheme.typography.headlineMedium, color = CoralError)
              Text(
                "Actual GitHub Actions logs retrieved. Use your configured Gemini Build Coding Model to diagnose and propose source corrections.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
              )
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                  onClick = onAnalyzeFailure,
                  enabled = !buildState.isAnalyzingFailure,
                  modifier = Modifier.testTag("analyze_build_failure_button"),
                ) {
                  if (buildState.isAnalyzingFailure) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                  } else {
                    Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                  }
                  Spacer(Modifier.width(6.dp))
                  Text("Analyze & Fix with Gemini")
                }
                OutlinedButton(onClick = { logsModalContent = result.buildLogs.ifBlank { "No logs returned." } }) {
                  Icon(Icons.Filled.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Build Logs")
                }
              }
            }
          }
        }
      }
    }

    // Failure Fix Approval Card
    if (buildState.pendingBuildFixes.isNotEmpty()) {
      item {
        GlassSurfaceCard(modifier = Modifier.fillMaxWidth(), accentBorder = CyberCyan) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Proposed Build Error Corrections", style = MaterialTheme.typography.titleLarge, color = CyberCyan)
            Text(buildState.pendingBuildFixExplanation, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            buildState.pendingBuildFixes.forEach { fix ->
              Surface(
                color = ObsidianBg.copy(alpha = 0.6f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Column(modifier = Modifier.padding(10.dp)) {
                  Text(fix.relativePath, style = MaterialTheme.typography.labelMedium, color = NeonGreen)
                  Text(fix.summary, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                }
              }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Button(
                onClick = onApproveFixesAndRebuild,
                modifier = Modifier.testTag("approve_fixes_rebuild_button"),
              ) {
                Text("Approve & Trigger Rebuild")
              }
              OutlinedButton(onClick = onDiscardFixes) { Text("Discard") }
            }
          }
        }
      }
    }

    // Build History & APK Download Manager
    item {
      Text(
        "BUILD HISTORY & APK DOWNLOAD MANAGER",
        style = MaterialTheme.typography.labelMedium,
        color = glass.secondaryNeon,
        modifier = Modifier.padding(top = 6.dp),
      )
    }

    if (history.isEmpty()) {
      item {
        GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
          Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Build, contentDescription = null, tint = TextMuted)
            Spacer(Modifier.width(10.dp))
            Text("No cloud builds recorded yet.", color = TextSecondary)
          }
        }
      }
    } else {
      items(history, key = { it.id }) { item ->
        val isOk = item.conclusion == "success"
        GlassSurfaceCard(
          modifier = Modifier.fillMaxWidth(),
          accentBorder = if (isOk) NeonGreen.copy(alpha = 0.45f) else CoralError.copy(alpha = 0.45f),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  "${item.projectName} v${item.versionName}",
                  style = MaterialTheme.typography.titleMedium,
                  color = TextPrimary,
                )
                Text(
                  "${item.conclusion.uppercase()} • Run #${item.workflowRunId} • ${
                    SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(item.timestampMs))
                  }",
                  style = MaterialTheme.typography.labelSmall,
                  color = if (isOk) NeonGreen else CoralError,
                )
              }
              IconButton(onClick = { onDeleteHistoryItem(item.id) }) {
                Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete build record", tint = TextMuted)
              }
            }
            if (item.artifactName.isNotBlank()) {
              Text(
                "Artifact: ${item.artifactName} (${Formatter.formatShortFileSize(context, item.artifactSizeBytes)})",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
              )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              if (isOk && item.artifactId > 0L) {
                OutlinedButton(
                  onClick = {
                    onDownloadArtifact(
                      item.id,
                      item.artifactId,
                      "${item.projectName}-${item.versionName}.apk",
                    ) { downloaded ->
                      pendingSaveSourceFile = downloaded
                    }
                  },
                ) {
                  Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Download APK")
                }
              }
              val localFile = item.localApkPath.takeIf { it.isNotBlank() }?.let(::File)
              if (localFile != null && localFile.exists()) {
                OutlinedButton(
                  onClick = {
                    val uri =
                      FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        localFile,
                      )
                    val shareIntent =
                      Intent(Intent.ACTION_SEND).apply {
                        type = "application/vnd.android.package-archive"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                      }
                    context.startActivity(Intent.createChooser(shareIntent, "Share APK"))
                  },
                ) {
                  Text("Share APK")
                }
              }
              if (item.logSummary.isNotBlank()) {
                TextButton(onClick = { logsModalContent = item.logSummary }) { Text("Logs") }
              }
            }
          }
        }
      }
    }
  }

  logsModalContent?.let { logs ->
    AlertDialog(
      onDismissRequest = { logsModalContent = null },
      title = { Text("GitHub Actions Build Logs") },
      text = {
        Column(modifier = Modifier.height(340.dp).verticalScroll(rememberScrollState())) {
          Text(
            text = logs,
            fontFamily = JetBrainsMonoFontFamily,
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary,
          )
        }
      },
      confirmButton = { TextButton(onClick = { logsModalContent = null }) { Text("Close") } },
    )
  }
}

@Composable
private fun ReadinessBadge(label: String, ready: Boolean) {
  Surface(
    color = (if (ready) NeonGreen else AmberWarning).copy(alpha = 0.16f),
    shape = RoundedCornerShape(8.dp),
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = if (ready) NeonGreen else AmberWarning,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
    )
  }
}

@Composable
private fun StageRow(title: String, state: StageState) {
  val (icon, tint, label) =
    when (state) {
      StageState.IDLE -> Triple(Icons.Filled.RadioButtonUnchecked, TextMuted, "Waiting")
      StageState.IN_PROGRESS -> Triple(Icons.Filled.HourglassTop, CyberCyan, "Running")
      StageState.COMPLETED -> Triple(Icons.Filled.CheckCircle, NeonGreen, "Done")
      StageState.FAILED -> Triple(Icons.Filled.Error, CoralError, "Failed")
      StageState.SKIPPED -> Triple(Icons.Filled.RadioButtonUnchecked, TextMuted, "Skipped")
    }
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
      Text(title, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
    }
    Text(label, style = MaterialTheme.typography.labelSmall, color = tint)
  }
}
