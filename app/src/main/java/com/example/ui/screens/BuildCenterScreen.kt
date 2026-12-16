package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import com.example.github.BuildLogParser
import com.example.github.ErrorCategory
import com.example.github.ParsedBuildError
import com.example.github.StageState
import com.example.project.ApkArchiveDetails
import com.example.project.ProjectFile
import com.example.security.GitHubPublicStatus
import com.example.ui.components.GlassSurfaceCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalNebulaGlass
import com.example.ui.theme.NeonGreen
import com.example.viewmodel.BuildWorkflowState
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BuildCenterScreen(
  projectName: String?,
  projectFiles: List<ProjectFile> = emptyList(),
  activeModelStatusLine: String = "",
  githubStatus: GitHubPublicStatus,
  buildState: BuildWorkflowState,
  history: List<BuildHistoryEntity>,
  inspectedApk: ApkArchiveDetails?,
  onSelectBuildType: (String) -> Unit,
  onRunBuild: () -> Unit,
  onCancelMonitor: () -> Unit,
  onApprovePreBuildPrep: () -> Unit,
  onSkipPreBuildPrep: () -> Unit,
  onAnalyzeFailure: () -> Unit,
  onApproveFixesAndRebuild: () -> Unit,
  onDiscardFixes: () -> Unit,
  onInspectApkFile: (File) -> Unit,
  onDownloadArtifact: (historyId: Long, artifactId: Long, preferredName: String, onDone: (File) -> Unit) -> Unit,
  onDeleteHistoryItem: (Long) -> Unit,
  onShowMessage: (String) -> Unit,
) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  val glass = LocalNebulaGlass.current

  var logsModalData by remember { mutableStateOf<Pair<String, List<ParsedBuildError>>?>(null) }
  var pendingSaveSourceFile by remember { mutableStateOf<File?>(null) }
  var showApkInfoDialog by remember { mutableStateOf(false) }
  var showComparisonDialog by remember { mutableStateOf(false) }
  var fullLogExpanded by remember { mutableStateOf(false) }

  var elapsedSec by remember { mutableLongStateOf(0L) }
  LaunchedEffect(buildState.isBuilding, buildState.buildStartedAtMs) {
    while (buildState.isBuilding && buildState.buildStartedAtMs > 0L) {
      elapsedSec = ((System.currentTimeMillis() - buildState.buildStartedAtMs) / 1000L).coerceAtLeast(0L)
      delay(1000L)
    }
  }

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
        onShowMessage("Saved APK to selected folder")
      }
    }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // 1. GitHub Cloud Build Trigger & Variant Card
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Cloud APK Build Center", style = MaterialTheme.typography.headlineMedium, color = glass.textPrimary)
              Text(
                "Project: ${projectName ?: "None"} • GitHub Actions",
                style = MaterialTheme.typography.bodyMedium,
                color = glass.textSecondary,
              )
              if (activeModelStatusLine.isNotBlank()) {
                Text(
                  text = activeModelStatusLine,
                  style = MaterialTheme.typography.labelSmall,
                  color = glass.secondaryNeon,
                  modifier = Modifier.testTag("build_center_ai_status_line"),
                )
              }
            }
            if (buildState.isBuilding) {
              OutlinedButton(onClick = onCancelMonitor) {
                Icon(Icons.Filled.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Stop")
              }
            } else {
              Button(
                onClick = onRunBuild,
                colors = ButtonDefaults.buttonColors(containerColor = glass.primaryNeon, contentColor = glass.onPrimaryAction),
                modifier = Modifier.testTag("build_center_run_button"),
              ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("BUILD APK", fontWeight = FontWeight.Bold)
              }
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("debug", "release").forEach { variant ->
              FilterChip(
                selected = buildState.selectedBuildType == variant,
                onClick = { onSelectBuildType(variant) },
                enabled = !buildState.isBuilding,
                label = { Text("${variant.uppercase()} APK") },
                modifier = Modifier.testTag("build_variant_$variant"),
              )
            }
            ReadinessBadge(
              label = if (githubStatus.isConfigured) "GitHub Ready" else "GitHub Setup Needed",
              ready = githubStatus.isConfigured,
            )
          }

          Text(
            if (buildState.isBuilding) "${buildState.statusBanner} (${elapsedSec}s)" else buildState.statusBanner,
            style = MaterialTheme.typography.titleMedium,
            color = glass.secondaryNeon,
          )
          LinearProgressIndicator(
            progress = { buildState.stages.progressFraction },
            modifier = Modifier.fillMaxWidth(),
            color = glass.primaryNeon,
          )
          buildState.errorMessage?.let { err ->
            Text(err, style = MaterialTheme.typography.bodyMedium, color = glass.errorColor)
          }
        }
      }
    }

    // Optional Pre-Build Review
    if (buildState.pendingPreBuildPrep.isNotEmpty()) {
      item {
        GlassSurfaceCard(modifier = Modifier.fillMaxWidth(), accentBorder = glass.warningColor) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Pre-Build Preparation Proposals", style = MaterialTheme.typography.titleLarge, color = glass.warningColor)
            Text(buildState.pendingPreBuildExplanation, style = MaterialTheme.typography.bodyMedium, color = glass.textPrimary)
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

    // 2. Real 8-Stage Build Monitor
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("REAL-TIME ACTIONS PIPELINE", style = MaterialTheme.typography.labelMedium, color = glass.secondaryNeon)
            Text("${(buildState.stages.progressFraction * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = glass.primaryNeon)
          }
          val st = buildState.stages
          StageRow("1. Upload Project Files", st.uploadStatus)
          StageRow("2. Workflow Dispatch", st.workflowStatus)
          StageRow("3. SDK & Dependency Setup", st.dependencyInstallation)
          StageRow("4. Source Compilation", st.javaCompilation)
          StageRow("5. Resource & Icon Linking", st.resourceProcessing)
          StageRow("6. APK Packaging", st.apkGeneration)
          StageRow("7. Artifact Upload", st.artifactUpload)
          StageRow("8. Completion", st.buildCompletion)
        }
      }
    }

    // 3. Latest Build Result -> APK Card OR Detailed Failure Error Cards + Expandable Full Log
    val failedResult = buildState.latestResult?.takeIf { !it.succeeded }
    val hasNonResultFailure = buildState.latestResult == null && !buildState.errorMessage.isNullOrBlank()
    val succeededResult = buildState.latestResult?.takeIf { it.succeeded }

    if (succeededResult != null) {
      item {
        val artifact = succeededResult.artifact
        val localFile = succeededResult.localApkFilePath?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
        val apkDisplayName =
          localFile?.name ?: "${succeededResult.projectName}-${succeededResult.versionName}-${succeededResult.buildVariant}.apk"
        val sizeLabel =
          (localFile?.length() ?: artifact?.sizeInBytes)?.let { Formatter.formatShortFileSize(context, it) } ?: "Unknown"

        GlassSurfaceCard(modifier = Modifier.fillMaxWidth().testTag("apk_output_card"), accentBorder = NeonGreen) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("BUILD SUCCESSFUL", style = MaterialTheme.typography.headlineMedium, color = NeonGreen)
            Text(
              "${succeededResult.githubRepoFullName} • ${succeededResult.workflowName} • Run #${succeededResult.runId}",
              style = MaterialTheme.typography.labelSmall,
              color = glass.secondaryNeon,
            )
            Text(
              "APK: $apkDisplayName ($sizeLabel) • ${succeededResult.buildVariant.uppercase()} • ${succeededResult.durationMs / 1000L}s",
              style = MaterialTheme.typography.bodyMedium,
              color = glass.textPrimary,
            )

            if (localFile != null) {
              Button(
                onClick = {
                  pendingSaveSourceFile = localFile
                  saveApkLauncher.launch(localFile.name)
                },
                colors = ButtonDefaults.buttonColors(containerColor = glass.primaryNeon, contentColor = glass.onPrimaryAction),
                modifier = Modifier.fillMaxWidth().testTag("save_apk_button"),
              ) {
                Icon(Icons.Filled.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save APK", fontWeight = FontWeight.Bold)
              }
            } else if (artifact != null) {
              Button(
                onClick = { onDownloadArtifact(succeededResult.historyId, artifact.artifactId, apkDisplayName) {} },
                enabled = buildState.isDownloadingArtifactId != artifact.artifactId,
                colors = ButtonDefaults.buttonColors(containerColor = glass.primaryNeon, contentColor = glass.onPrimaryAction),
                modifier = Modifier.fillMaxWidth().testTag("download_apk_button"),
              ) {
                if (buildState.isDownloadingArtifactId == artifact.artifactId) {
                  CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = glass.onPrimaryAction)
                  Spacer(Modifier.width(6.dp))
                  Text("Downloading ${(buildState.downloadProgress * 100).toInt()}%...")
                } else {
                  Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("Download APK", fontWeight = FontWeight.Bold)
                }
              }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
              OutlinedButton(
                onClick = {
                  val url =
                    succeededResult.webRunUrl.ifBlank {
                      "https://github.com/${succeededResult.githubRepoFullName}/actions/runs/${succeededResult.runId}"
                    }
                  clipboard.setText(AnnotatedString(url))
                  onShowMessage("Copied APK workflow run URL")
                },
                modifier = Modifier.weight(1f).testTag("copy_apk_url_button"),
              ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Copy APK URL", style = MaterialTheme.typography.labelSmall)
              }
              if (localFile != null) {
                OutlinedButton(
                  onClick = {
                    onInspectApkFile(localFile)
                    showApkInfoDialog = true
                  },
                  modifier = Modifier.weight(1f).testTag("inspect_apk_button"),
                ) {
                  Icon(Icons.Filled.Info, contentDescription = null, modifier = Modifier.size(15.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Inspect APK", style = MaterialTheme.typography.labelSmall)
                }
              }
              OutlinedButton(
                onClick = { logsModalData = succeededResult.buildLogs to succeededResult.parsedErrors },
                modifier = Modifier.weight(1f),
              ) {
                Icon(Icons.Filled.Terminal, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Logs", style = MaterialTheme.typography.labelSmall)
              }
            }
          }
        }
      }
    } else if (failedResult != null || hasNonResultFailure) {
      val rawLogsText =
        failedResult?.buildLogs?.ifBlank { buildState.errorMessage.orEmpty() }
          ?: buildState.errorMessage.orEmpty()
      val errorCards: List<ParsedBuildError> =
        failedResult?.parsedErrors?.takeIf { it.isNotEmpty() }
          ?: BuildLogParser.parseBuildLogs(
            rawLogs = rawLogsText,
            fallbackErrorMessage = buildState.errorMessage ?: "Build failed.",
          )

      item {
        GlassSurfaceCard(modifier = Modifier.fillMaxWidth().testTag("build_failed_card"), accentBorder = glass.errorColor) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text("BUILD FAILED", style = MaterialTheme.typography.headlineMedium, color = glass.errorColor)
              Text(
                "${errorCards.size} error(s)",
                style = MaterialTheme.typography.labelSmall,
                color = glass.errorColor,
              )
            }

            errorCards.forEachIndexed { idx, err ->
              BuildErrorLocationCard(
                index = idx,
                error = err,
                projectFiles = projectFiles,
                onCopyError = {
                  clipboard.setText(AnnotatedString(BuildLogParser.formatAllErrorsForCopy(listOf(err))))
                  onShowMessage("Copied error details")
                },
              )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
              Button(
                onClick = { logsModalData = rawLogsText to errorCards },
                modifier = Modifier.weight(1f).testTag("open_error_center_button"),
              ) {
                Icon(Icons.Filled.BugReport, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Error Center")
              }
              OutlinedButton(
                onClick = onAnalyzeFailure,
                enabled = !buildState.isAnalyzingFailure,
                modifier = Modifier.weight(1f).testTag("analyze_build_failure_button"),
              ) {
                if (buildState.isAnalyzingFailure) {
                  CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                  Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(4.dp))
                Text("AI Fix (Optional)")
              }
            }

            // Expandable Full Raw Build Log Section
            Surface(
              color = glass.canvasBg.copy(alpha = 0.72f),
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  TextButton(
                    onClick = { fullLogExpanded = !fullLogExpanded },
                    modifier = Modifier.testTag("expand_full_build_log_button"),
                  ) {
                    Icon(
                      if (fullLogExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                      contentDescription = if (fullLogExpanded) "Collapse full log" else "Expand full log",
                      tint = glass.secondaryNeon,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                      if (fullLogExpanded) "Hide Full Build Log" else "Show Full Build Log",
                      color = glass.secondaryNeon,
                    )
                  }
                  IconButton(
                    onClick = {
                      clipboard.setText(AnnotatedString(rawLogsText))
                      onShowMessage("Copied complete build log")
                    },
                  ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = "Copy full build log", modifier = Modifier.size(16.dp))
                  }
                }
                if (fullLogExpanded) {
                  Column(
                    modifier =
                      Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState())
                        .testTag("expandable_full_build_log_body"),
                  ) {
                    Text(
                      text = rawLogsText.ifBlank { "No workflow log lines captured." },
                      fontFamily = JetBrainsMonoFontFamily,
                      style = MaterialTheme.typography.labelSmall,
                      color = glass.textPrimary,
                    )
                  }
                }
              }
            }
          }
        }
      }
    }

    // Failure AI Root-Cause Diagnosis & Fix Proposals
    if (buildState.isAnalyzingFailure || buildState.pendingBuildFixExplanation.isNotBlank() || buildState.pendingBuildFixes.isNotEmpty()) {
      item {
        GlassSurfaceCard(modifier = Modifier.fillMaxWidth().testTag("ai_build_diagnosis_card"), accentBorder = glass.secondaryNeon) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text =
                  when {
                    buildState.isAnalyzingFailure -> "AI Diagnosing Main Build Error..."
                    buildState.pendingBuildFixes.isNotEmpty() -> "AI Root Cause & Proposed Repairs"
                    else -> "AI Root Cause Diagnosis"
                  },
                style = MaterialTheme.typography.titleLarge,
                color = glass.secondaryNeon,
              )
              if (buildState.isAnalyzingFailure) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = glass.secondaryNeon)
              }
            }
            if (buildState.pendingBuildFixExplanation.isNotBlank()) {
              Text(
                text = buildState.pendingBuildFixExplanation,
                style = MaterialTheme.typography.bodyMedium,
                color = glass.textPrimary,
                modifier = Modifier.testTag("ai_build_diagnosis_explanation"),
              )
            } else if (buildState.isAnalyzingFailure) {
              Text(
                text = "Scanning build logs to pinpoint the main failing error and solution...",
                style = MaterialTheme.typography.bodyMedium,
                color = glass.textSecondary,
              )
            }
            buildState.pendingBuildFixes.forEach { fix ->
              Text("• ${fix.relativePath}: ${fix.summary}", style = MaterialTheme.typography.labelSmall, color = NeonGreen)
            }
            if (!buildState.isAnalyzingFailure &&
              (buildState.pendingBuildFixes.isNotEmpty() || buildState.pendingBuildFixExplanation.isNotBlank())
            ) {
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (buildState.pendingBuildFixes.isNotEmpty()) {
                  Button(onClick = onApproveFixesAndRebuild, modifier = Modifier.testTag("approve_fixes_rebuild_button")) {
                    Text("Approve & Rebuild")
                  }
                }
                OutlinedButton(onClick = onDiscardFixes) {
                  Text(if (buildState.pendingBuildFixes.isNotEmpty()) "Discard" else "Dismiss")
                }
              }
            }
          }
        }
      }
    }

    // 4. Build History & Build Comparison Header
    item {
      Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("BUILD HISTORY (${history.size})", style = MaterialTheme.typography.labelMedium, color = glass.secondaryNeon)
        if (history.size >= 2) {
          TextButton(onClick = { showComparisonDialog = true }) {
            Icon(Icons.AutoMirrored.Filled.CompareArrows, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Compare Builds")
          }
        }
      }
    }

    if (history.isEmpty()) {
      item {
        GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
          Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Build, contentDescription = null, tint = glass.textMuted)
            Spacer(Modifier.width(10.dp))
            Text("No cloud builds recorded yet.", color = glass.textSecondary)
          }
        }
      }
    } else {
      items(history, key = { it.id }) { item ->
        val isOk = item.conclusion == "success"
        val localFile = item.localApkPath.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
        GlassSurfaceCard(
          modifier = Modifier.fillMaxWidth(),
          accentBorder = if (isOk) NeonGreen.copy(alpha = 0.45f) else glass.errorColor.copy(alpha = 0.45f),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("${item.projectName} v${item.versionName} (${item.buildVariant.uppercase()})", style = MaterialTheme.typography.titleMedium, color = glass.textPrimary)
                Text(
                  "${item.conclusion.uppercase()} • Run #${item.workflowRunId} • ${SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(item.timestampMs))}",
                  style = MaterialTheme.typography.labelSmall,
                  color = if (isOk) NeonGreen else glass.errorColor,
                )
              }
              IconButton(onClick = { onDeleteHistoryItem(item.id) }) {
                Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete build record", tint = glass.textMuted)
              }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              if (localFile != null) {
                Button(
                  onClick = {
                    pendingSaveSourceFile = localFile
                    saveApkLauncher.launch(localFile.name)
                  },
                ) {
                  Text("Save APK")
                }
                OutlinedButton(
                  onClick = {
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", localFile)
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                      type = "application/vnd.android.package-archive"
                      putExtra(Intent.EXTRA_STREAM, uri)
                      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Share APK"))
                  },
                ) {
                  Text("Share")
                }
              } else if (isOk && item.artifactId > 0L) {
                Button(
                  onClick = {
                    onDownloadArtifact(item.id, item.artifactId, "${item.projectName}-${item.versionName}.apk") {}
                  },
                ) {
                  Text("Download APK")
                }
              }
              if (item.logSummary.isNotBlank()) {
                val parsed = remember(item.id, item.parsedErrorsJson) {
                  BuildLogParser.fromJson(item.parsedErrorsJson).ifEmpty {
                    BuildLogParser.parseBuildLogs(item.logSummary)
                  }
                }
                TextButton(onClick = { logsModalData = item.logSummary to parsed }) { Text("Errors & Logs") }
              }
            }
          }
        }
      }
    }
  }

  // Error Center & Complete Build Logs Modal
  logsModalData?.let { (rawLogs, parsedErrors) ->
    AlertDialog(
      onDismissRequest = { logsModalData = null },
      title = { Text("Build Error Center & Workflow Logs") },
      text = {
        Column(
          modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
              onClick = {
                val formatted =
                  if (parsedErrors.isNotEmpty()) BuildLogParser.formatAllErrorsForCopy(parsedErrors)
                  else rawLogs
                clipboard.setText(AnnotatedString(formatted))
                onShowMessage("Copied all categorized build errors")
              },
              modifier = Modifier.weight(1f).testTag("copy_all_errors_button"),
            ) {
              Text("Copy All Errors", style = MaterialTheme.typography.labelSmall)
            }
            OutlinedButton(
              onClick = {
                clipboard.setText(AnnotatedString(BuildLogParser.extractStackTraces(rawLogs)))
                onShowMessage("Copied stack traces")
              },
              modifier = Modifier.weight(1f).testTag("copy_stack_trace_button"),
            ) {
              Text("Copy Trace", style = MaterialTheme.typography.labelSmall)
            }
            OutlinedButton(
              onClick = {
                clipboard.setText(AnnotatedString(rawLogs))
                onShowMessage("Copied complete GitHub workflow log")
              },
              modifier = Modifier.weight(1f).testTag("copy_full_log_button"),
            ) {
              Text("Copy Full Log", style = MaterialTheme.typography.labelSmall)
            }
          }

          if (parsedErrors.isNotEmpty()) {
            Text("Parsed Errors (${parsedErrors.size})", style = MaterialTheme.typography.labelMedium, color = glass.errorColor)
            parsedErrors.forEachIndexed { idx, err ->
              BuildErrorLocationCard(
                index = idx,
                error = err,
                projectFiles = projectFiles,
                onCopyError = {
                  clipboard.setText(AnnotatedString("${err.title}\n${err.message}\n${err.fullDetail}"))
                  onShowMessage("Copied error details")
                },
              )
            }
          }

          Text("GitHub Workflow Output", style = MaterialTheme.typography.labelMedium, color = glass.secondaryNeon)
          Surface(color = glass.canvasBg.copy(alpha = 0.85f), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
            Text(
              text = rawLogs.ifBlank { "No workflow log lines captured." },
              fontFamily = JetBrainsMonoFontFamily,
              style = MaterialTheme.typography.labelSmall,
              color = glass.textPrimary,
              modifier = Modifier.padding(8.dp),
            )
          }
        }
      },
      confirmButton = { TextButton(onClick = { logsModalData = null }) { Text("Close") } },
    )
  }

  // APK Archive Inspector Dialog
  if (showApkInfoDialog) {
    AlertDialog(
      onDismissRequest = { showApkInfoDialog = false },
      title = { Text("APK Archive Inspector") },
      text = {
        val info = inspectedApk
        if (info == null) {
          Text("Could not parse APK archive metadata.")
        } else {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("File: ${info.fileName}", style = MaterialTheme.typography.titleMedium)
            Text("Package: ${info.packageName}", color = glass.secondaryNeon)
            Text("Version: ${info.versionName} (code ${info.versionCode})")
            Text("SDKs: Min API ${info.minSdk} / Target API ${info.targetSdk}")
            Text("Size: ${Formatter.formatShortFileSize(context, info.fileSizeBytes)}")
            if (info.permissions.isNotEmpty()) {
              Text("Permissions (${info.permissions.size}):", style = MaterialTheme.typography.labelMedium, color = glass.primaryNeon)
              Column(modifier = Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState())) {
                info.permissions.forEach { p ->
                  Text("• $p", style = MaterialTheme.typography.labelSmall, color = glass.textSecondary)
                }
              }
            }
          }
        }
      },
      confirmButton = { TextButton(onClick = { showApkInfoDialog = false }) { Text("Close") } },
    )
  }

  // Build Comparison Dialog
  if (showComparisonDialog && history.size >= 2) {
    val latest = history[0]
    val prev = history[1]
    AlertDialog(
      onDismissRequest = { showComparisonDialog = false },
      title = { Text("Build Comparison") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Latest: #${latest.workflowRunId} (${latest.conclusion}) • ${latest.durationMs / 1000L}s • ${Formatter.formatShortFileSize(context, latest.artifactSizeBytes)}")
          Text("Previous: #${prev.workflowRunId} (${prev.conclusion}) • ${prev.durationMs / 1000L}s • ${Formatter.formatShortFileSize(context, prev.artifactSizeBytes)}")
          val sizeDelta = latest.artifactSizeBytes - prev.artifactSizeBytes
          Text(
            "Size Delta: ${if (sizeDelta >= 0) "+" else ""}$sizeDelta bytes",
            style = MaterialTheme.typography.labelMedium,
            color = glass.secondaryNeon,
          )
        }
      },
      confirmButton = { TextButton(onClick = { showComparisonDialog = false }) { Text("Close") } },
    )
  }
}

@Composable
fun BuildErrorLocationCard(
  index: Int,
  error: ParsedBuildError,
  projectFiles: List<ProjectFile>,
  onCopyError: () -> Unit,
) {
  val glass = LocalNebulaGlass.current
  val snippetLines =
    remember(error.filePath, error.lineNumber, projectFiles) {
      BuildLogParser.extractCodeSnippet(
        projectFiles = projectFiles,
        filePath = error.filePath,
        lineNumber = error.lineNumber,
        contextLines = 2,
      )
    }

  val fileName = error.filePath?.substringAfterLast('/')?.ifBlank { error.filePath }
  val lineText =
    error.lineNumber?.let { ln ->
      val colText = error.columnNumber?.let { c -> ":$c" }.orEmpty()
      "Line $ln$colText"
    }

  Surface(
    color = glass.errorColor.copy(alpha = 0.10f),
    shape = RoundedCornerShape(10.dp),
    modifier = Modifier.fillMaxWidth().testTag("build_error_card_$index"),
  ) {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = fileName ?: "${error.category.label} • ${error.stageName.ifBlank { error.title }}",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = glass.textPrimary,
          )
          if (!error.filePath.isNullOrBlank()) {
            Text(
              text = error.filePath,
              style = MaterialTheme.typography.labelSmall,
              color = glass.textMuted,
            )
          }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
          if (lineText != null) {
            Surface(
              color = glass.errorColor.copy(alpha = 0.22f),
              shape = RoundedCornerShape(6.dp),
            ) {
              Text(
                text = lineText,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = glass.errorColor,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
              )
            }
          }
          IconButton(onClick = onCopyError, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy error", tint = glass.textSecondary, modifier = Modifier.size(15.dp))
          }
        }
      }

      // Error message strictly in red
      Text(
        text = error.message.ifBlank { error.fullDetail.ifBlank { error.title } },
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Medium,
        color = glass.errorColor,
        modifier = Modifier.testTag("build_error_message_$index"),
      )

      // 2-before / 2-after code snippet with failing line highlighted in red
      if (snippetLines.isNotEmpty()) {
        Column(
          modifier =
            Modifier
              .fillMaxWidth()
              .background(glass.canvasBg.copy(alpha = 0.90f), RoundedCornerShape(8.dp))
              .padding(vertical = 6.dp)
              .testTag("build_error_snippet_$index"),
        ) {
          snippetLines.forEach { snippetLine ->
            val bgColor =
              if (snippetLine.isErrorLine) glass.errorColor.copy(alpha = 0.25f)
              else glass.canvasBg.copy(alpha = 0f)
            val textColor =
              if (snippetLine.isErrorLine) glass.errorColor
              else glass.textSecondary
            Row(
              modifier =
                Modifier
                  .fillMaxWidth()
                  .background(bgColor)
                  .padding(horizontal = 8.dp, vertical = 2.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = if (snippetLine.isErrorLine) "> ${snippetLine.lineNumber}" else "  ${snippetLine.lineNumber}",
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (snippetLine.isErrorLine) FontWeight.Bold else FontWeight.Normal,
                color = textColor,
                modifier = Modifier.width(44.dp),
              )
              Text(
                text = snippetLine.content,
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (snippetLine.isErrorLine) FontWeight.Bold else FontWeight.Normal,
                color = textColor,
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ReadinessBadge(label: String, ready: Boolean) {
  val glass = LocalNebulaGlass.current
  val color = if (ready) NeonGreen else glass.warningColor
  Surface(color = color.copy(alpha = 0.16f), shape = RoundedCornerShape(8.dp)) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = color,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
    )
  }
}

@Composable
private fun StageRow(title: String, state: StageState) {
  val glass = LocalNebulaGlass.current
  val (icon, tint, label) =
    when (state) {
      StageState.IDLE -> Triple(Icons.Filled.RadioButtonUnchecked, glass.textMuted, "Waiting")
      StageState.IN_PROGRESS -> Triple(Icons.Filled.HourglassTop, glass.secondaryNeon, "Running")
      StageState.COMPLETED -> Triple(Icons.Filled.CheckCircle, NeonGreen, "Done")
      StageState.FAILED -> Triple(Icons.Filled.Error, glass.errorColor, "Failed")
      StageState.SKIPPED -> Triple(Icons.Filled.RadioButtonUnchecked, glass.textMuted, "Skipped")
    }
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
      Text(title, style = MaterialTheme.typography.bodyMedium, color = glass.textPrimary)
    }
    Text(label, style = MaterialTheme.typography.labelSmall, color = tint)
  }
}
