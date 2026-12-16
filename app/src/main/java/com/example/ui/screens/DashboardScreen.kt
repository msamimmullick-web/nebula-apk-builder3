package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.db.BuildHistoryEntity
import com.example.data.db.BuildPresetEntity
import com.example.project.AndroidProject
import com.example.project.GeneratedIconResources
import com.example.project.ProgrammingLanguage
import com.example.project.ProjectCreationConfig
import com.example.project.ProjectHealthReport
import com.example.project.ProjectSummary
import com.example.security.GitHubPublicStatus
import com.example.ui.components.GlassSurfaceCard
import com.example.ui.components.ProjectIconThumbnail
import com.example.ui.theme.LocalNebulaGlass
import com.example.ui.theme.NeonGreen
import com.example.viewmodel.AiProjectDraftState
import com.example.viewmodel.SdkCatalogState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(
  activeProject: AndroidProject?,
  healthReport: ProjectHealthReport?,
  projects: List<ProjectSummary>,
  recentBuilds: List<BuildHistoryEntity>,
  githubStatus: GitHubPublicStatus,
  hasAiKey: Boolean,
  sdkCatalogState: SdkCatalogState,
  presets: List<BuildPresetEntity>,
  onLoadProjectIconPreview: (String) -> ByteArray?,
  onRefreshSdkCatalog: () -> Unit,
  onCreateConfiguredProject: (ProjectCreationConfig, GeneratedIconResources?) -> Unit,
  onOpenProject: (String) -> Unit,
  onNavigateCode: () -> Unit,
  onNavigateBuild: () -> Unit,
  onNavigateAi: () -> Unit,
  onNavigateProjects: () -> Unit,
  onOpenGitHubConfig: () -> Unit,
  aiProjectDraftState: AiProjectDraftState = AiProjectDraftState(),
  workspaceFolderLabel: String = "",
  onPickWorkspaceFolder: () -> Unit = {},
  onGenerateAiProjectBlueprint: (String, ProgrammingLanguage, Int, Int, Int) -> Unit = { _, _, _, _, _ -> },
  onClearAiProjectDraft: () -> Unit = {},
) {
  val glass = LocalNebulaGlass.current
  var showCreateWizard by remember { mutableStateOf(false) }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // 1. Studio Header + Primary Quick Actions
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                "Nebula IDE 2.0",
                style = MaterialTheme.typography.headlineLarge,
                color = glass.textPrimary,
              )
              Text(
                "Professional Android Kotlin & Java Studio",
                style = MaterialTheme.typography.bodyMedium,
                color = glass.textSecondary,
              )
            }
            Button(
              onClick = { showCreateWizard = true },
              colors = ButtonDefaults.buttonColors(containerColor = glass.primaryNeon, contentColor = glass.onPrimaryAction),
              modifier = Modifier.testTag("dashboard_create_project_button"),
            ) {
              Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text("New Project", fontWeight = FontWeight.Bold)
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Surface(
              color = (if (githubStatus.isConfigured) glass.primaryNeon else glass.warningColor).copy(alpha = 0.14f),
              shape = RoundedCornerShape(8.dp),
              modifier = Modifier.weight(1f).clickable { onOpenGitHubConfig() },
            ) {
              Text(
                text = if (githubStatus.isConfigured) "GitHub Cloud Ready" else "Connect GitHub Actions",
                style = MaterialTheme.typography.labelSmall,
                color = if (githubStatus.isConfigured) glass.primaryNeon else glass.warningColor,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              )
            }
            Surface(
              color = (if (hasAiKey) glass.secondaryNeon else glass.textMuted).copy(alpha = 0.14f),
              shape = RoundedCornerShape(8.dp),
              modifier = Modifier.weight(1f).clickable { onNavigateAi() },
            ) {
              Text(
                text = if (hasAiKey) "AI Auto-Discovery Ready" else "Manual Mode (AI Optional)",
                style = MaterialTheme.typography.labelSmall,
                color = if (hasAiKey) glass.secondaryNeon else glass.textSecondary,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              )
            }
          }
        }
      }
    }

    // 2. Active Workspace Hero & Deterministic Project Health Score
    if (activeProject != null) {
      item {
        val iconBytes by produceState<ByteArray?>(initialValue = null, key1 = activeProject.id, key2 = activeProject.updatedAt) {
          value = withContext(Dispatchers.IO) { onLoadProjectIconPreview(activeProject.id) }
        }
        GlassSurfaceCard(modifier = Modifier.fillMaxWidth(), accentBorder = glass.secondaryNeon) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              ProjectIconThumbnail(
                iconBytes = iconBytes,
                contentDescription = "${activeProject.name} icon",
                modifier = Modifier.size(54.dp).clip(RoundedCornerShape(14.dp)),
              )
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  activeProject.name,
                  style = MaterialTheme.typography.titleLarge,
                  color = glass.textPrimary,
                )
                Text(
                  "${activeProject.packageName} • ${activeProject.programmingLanguage.label}",
                  style = MaterialTheme.typography.bodyMedium,
                  color = glass.secondaryNeon,
                )
                Text(
                  "Target API ${activeProject.targetSdk} • Min ${activeProject.minSdk} • ${activeProject.files.size} files",
                  style = MaterialTheme.typography.labelSmall,
                  color = glass.textMuted,
                )
              }
            }

            healthReport?.let { report ->
              Surface(
                color = glass.surfaceBg.copy(alpha = 0.68f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                      Icon(Icons.Filled.HealthAndSafety, contentDescription = null, tint = glass.primaryNeon, modifier = Modifier.size(16.dp))
                      Text("Project Health Score", style = MaterialTheme.typography.labelMedium, color = glass.textPrimary)
                    }
                    val grade =
                      when {
                        report.score >= 90 -> "A+"
                        report.score >= 80 -> "A"
                        report.score >= 65 -> "B"
                        else -> "C"
                      }
                    Text(
                      "${report.score}/100 ($grade)",
                      style = MaterialTheme.typography.labelMedium,
                      color = glass.primaryNeon,
                      fontWeight = FontWeight.Bold,
                    )
                  }
                  LinearProgressIndicator(
                    progress = { (report.score / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                    color = glass.primaryNeon,
                  )
                  Text(
                    "${report.criteria.count { it.passed }}/${report.criteria.size} checks passed • ${report.errorCount} err • ${report.warningCount} warn",
                    style = MaterialTheme.typography.labelSmall,
                    color = glass.textSecondary,
                  )
                }
              }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
              Button(
                onClick = onNavigateCode,
                modifier = Modifier.weight(1f).testTag("dashboard_open_code_button"),
              ) {
                Icon(Icons.Filled.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Code")
              }
              OutlinedButton(
                onClick = onNavigateBuild,
                modifier = Modifier.weight(1f).testTag("dashboard_open_build_button"),
              ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Build APK")
              }
              OutlinedButton(
                onClick = onNavigateAi,
                modifier = Modifier.weight(1f).testTag("dashboard_open_ai_button"),
              ) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("AI Studio")
              }
            }
          }
        }
      }
    }

    // 3. Recent Projects Horizontal Cards
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("RECENT PROJECTS", style = MaterialTheme.typography.labelMedium, color = glass.secondaryNeon)
        TextButton(onClick = onNavigateProjects) { Text("View All (${projects.size})") }
      }

      LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(projects.take(6), key = { it.id }) { proj ->
          val iconBytes by produceState<ByteArray?>(initialValue = null, key1 = proj.id, key2 = proj.updatedAt) {
            value = withContext(Dispatchers.IO) { onLoadProjectIconPreview(proj.id) }
          }
          val lastBuild = recentBuilds.firstOrNull { it.projectId == proj.id }
          GlassSurfaceCard(
            modifier =
              Modifier
                .width(230.dp)
                .clickable {
                  onOpenProject(proj.id)
                  onNavigateCode()
                },
            accentBorder = if (proj.id == activeProject?.id) glass.primaryNeon else null,
          ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ProjectIconThumbnail(
                  iconBytes = iconBytes,
                  contentDescription = proj.name,
                  modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)),
                )
                Column(modifier = Modifier.weight(1f)) {
                  Text(proj.name, style = MaterialTheme.typography.titleMedium, color = glass.textPrimary, maxLines = 1)
                  Text(proj.programmingLanguage.label, style = MaterialTheme.typography.labelSmall, color = glass.secondaryNeon)
                }
              }
              Text(
                "API ${proj.targetSdk} • ${proj.fileCount} files",
                style = MaterialTheme.typography.labelSmall,
                color = glass.textMuted,
              )
              if (lastBuild != null) {
                val ok = lastBuild.conclusion == "success"
                Text(
                  "Last build: ${lastBuild.conclusion.uppercase()}",
                  style = MaterialTheme.typography.labelSmall,
                  color = if (ok) NeonGreen else glass.errorColor,
                )
              }
            }
          }
        }
      }
    }

    // 4. Recent Cloud Build Activity
    item {
      Text(
        "RECENT CLOUD BUILD ACTIVITY",
        style = MaterialTheme.typography.labelMedium,
        color = glass.secondaryNeon,
        modifier = Modifier.padding(top = 4.dp),
      )
    }

    if (recentBuilds.isEmpty()) {
      item {
        GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
          Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.History, contentDescription = null, tint = glass.textMuted)
            Spacer(Modifier.width(10.dp))
            Text("No cloud builds run yet. Open Build Center to compile your first APK.", color = glass.textSecondary)
          }
        }
      }
    } else {
      items(recentBuilds.take(5), key = { it.id }) { b ->
        val ok = b.conclusion == "success"
        GlassSurfaceCard(
          modifier = Modifier.fillMaxWidth().clickable { onNavigateBuild() },
          accentBorder = if (ok) NeonGreen.copy(alpha = 0.45f) else glass.errorColor.copy(alpha = 0.45f),
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Icon(
              if (ok) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
              contentDescription = null,
              tint = if (ok) NeonGreen else glass.errorColor,
            )
            Column(modifier = Modifier.weight(1f)) {
              Text("${b.projectName} (${b.buildVariant.uppercase()})", style = MaterialTheme.typography.titleMedium, color = glass.textPrimary)
              Text(
                "Run #${b.workflowRunId} • ${SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(b.timestampMs))}",
                style = MaterialTheme.typography.labelSmall,
                color = glass.textMuted,
              )
            }
            Icon(Icons.Filled.Build, contentDescription = null, tint = glass.secondaryNeon, modifier = Modifier.size(16.dp))
          }
        }
      }
    }
  }

  if (showCreateWizard) {
    CreateProjectDialog(
      sdkCatalogState = sdkCatalogState,
      presets = presets,
      onRefreshSdkCatalog = onRefreshSdkCatalog,
      onDismiss = {
        showCreateWizard = false
        onClearAiProjectDraft()
      },
      onCreateConfiguredProject = { config, icon ->
        showCreateWizard = false
        onClearAiProjectDraft()
        onCreateConfiguredProject(config, icon)
      },
      hasAiKey = hasAiKey,
      aiProjectDraftState = aiProjectDraftState,
      workspaceFolderLabel = workspaceFolderLabel,
      onPickWorkspaceFolder = onPickWorkspaceFolder,
      onGenerateAiBlueprint = onGenerateAiProjectBlueprint,
      onClearAiBlueprint = onClearAiProjectDraft,
    )
  }
}
