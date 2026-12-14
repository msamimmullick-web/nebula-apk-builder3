package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.ai.AiCodingAction
import com.example.ai.DiscoveredGeminiModel
import com.example.ai.ModelTierStatus
import com.example.ai.ProposedFileChange
import com.example.data.prefs.IdePreferences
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
import com.example.viewmodel.AiAssistantState
import com.example.viewmodel.GeminiSetupState

@Composable
fun AiEngineScreen(
  hasGeminiKey: Boolean,
  prefs: IdePreferences,
  geminiState: GeminiSetupState,
  aiState: AiAssistantState,
  activeFilePath: String?,
  onTestAndSaveKey: (String, Boolean) -> Unit,
  onRefreshModels: () -> Unit,
  onProbeModelQuota: (String) -> Unit,
  onSelectGeneralModel: (String) -> Unit,
  onSelectBuildModel: (DiscoveredGeminiModel) -> Unit,
  onSelectAction: (AiCodingAction) -> Unit,
  onRunAiCoding: (String) -> Unit,
  onApplyProposedChanges: (List<ProposedFileChange>) -> Unit,
  onDiscardProposals: () -> Unit,
  initialSubTab: Int = 0,
) {
  var selectedSubTab by remember(initialSubTab) { mutableIntStateOf(initialSubTab) }
  val glass = LocalNebulaGlass.current

  Column(modifier = Modifier.fillMaxSize()) {
    TabRow(selectedTabIndex = selectedSubTab, containerColor = ObsidianBg.copy(alpha = 0.85f)) {
      Tab(
        selected = selectedSubTab == 0,
        onClick = { selectedSubTab = 0 },
        text = { Text("AI Coding Studio") },
      )
      Tab(
        selected = selectedSubTab == 1,
        onClick = { selectedSubTab = 1 },
        text = { Text("Gemini Models & API") },
      )
    }

    if (selectedSubTab == 0) {
      AiCodingTab(
        prefs = prefs,
        aiState = aiState,
        activeFilePath = activeFilePath,
        onSelectAction = onSelectAction,
        onRunAiCoding = onRunAiCoding,
        onApplyProposedChanges = onApplyProposedChanges,
        onDiscardProposals = onDiscardProposals,
      )
    } else {
      GeminiModelManagerTab(
        hasGeminiKey = hasGeminiKey,
        prefs = prefs,
        geminiState = geminiState,
        onTestAndSaveKey = onTestAndSaveKey,
        onRefreshModels = onRefreshModels,
        onProbeModelQuota = onProbeModelQuota,
        onSelectGeneralModel = onSelectGeneralModel,
        onSelectBuildModel = onSelectBuildModel,
      )
    }
  }
}

@Composable
private fun AiCodingTab(
  prefs: IdePreferences,
  aiState: AiAssistantState,
  activeFilePath: String?,
  onSelectAction: (AiCodingAction) -> Unit,
  onRunAiCoding: (String) -> Unit,
  onApplyProposedChanges: (List<ProposedFileChange>) -> Unit,
  onDiscardProposals: () -> Unit,
) {
  val glass = LocalNebulaGlass.current
  var promptInput by remember { mutableStateOf("") }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(14.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("ACTIVE GEMINI ROLE ASSIGNMENT", style = MaterialTheme.typography.labelMedium, color = glass.secondaryNeon)
          Text(
            "General Coding Model: ${prefs.generalCodingModelId.ifBlank { "Not Selected" }}",
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
          )
          Text(
            "Build Coding Model (Reserved for Builds/Fixes): ${prefs.buildCodingModelId.ifBlank { "Not Selected" }}",
            style = MaterialTheme.typography.labelSmall,
            color = if (prefs.buildCodingModelId.isNotBlank()) NeonGreen else AmberWarning,
          )
          Text(
            "Context File: ${activeFilePath ?: "Project-wide"}",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
          )
        }
      }
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        AiCodingAction.entries.forEach { action ->
          FilterChip(
            selected = aiState.selectedAction == action,
            onClick = { onSelectAction(action) },
            label = { Text(action.label) },
          )
        }
      }
    }

    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text(aiState.selectedAction.description, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
          OutlinedTextField(
            value = promptInput,
            onValueChange = { promptInput = it },
            label = { Text("Describe the Java/XML feature, fix, or question...") },
            minLines = 3,
            maxLines = 6,
            modifier = Modifier.fillMaxWidth().testTag("ai_prompt_input"),
          )
          Button(
            onClick = {
              val q = promptInput.ifBlank { aiState.selectedAction.description }
              onRunAiCoding(q)
            },
            enabled = !aiState.isRunning,
            modifier = Modifier.fillMaxWidth().testTag("run_ai_coding_button"),
          ) {
            if (aiState.isRunning) {
              CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
              Icon(Icons.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(6.dp))
            Text("Run ${aiState.selectedAction.label}")
          }
          aiState.errorMessage?.let { err ->
            Text(err, color = CoralError, style = MaterialTheme.typography.bodyMedium)
          }
        }
      }
    }

    aiState.lastResult?.let { result ->
      item {
        GlassSurfaceCard(modifier = Modifier.fillMaxWidth(), accentBorder = CyberCyan) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = CyberCyan, modifier = Modifier.size(18.dp))
                Text("Response (${result.modelUsed})", style = MaterialTheme.typography.titleMedium, color = CyberCyan)
              }
              Text(
                "${result.promptTokens}+${result.outputTokens} tok",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
              )
            }
            Text(result.explanationMarkdown, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)

            if (result.proposedChanges.isNotEmpty()) {
              Text("PROPOSED FILE CHANGES (REVIEW BEFORE APPLYING)", style = MaterialTheme.typography.labelMedium, color = NeonGreen)
              result.proposedChanges.forEach { change ->
                Surface(
                  color = ObsidianBg.copy(alpha = 0.7f),
                  shape = RoundedCornerShape(10.dp),
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(change.relativePath, style = MaterialTheme.typography.labelMedium, color = NeonGreen)
                    Text(change.summary, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    Text(
                      change.proposedContent.lines().take(12).joinToString("\n"),
                      fontFamily = JetBrainsMonoFontFamily,
                      style = MaterialTheme.typography.labelSmall,
                      color = TextPrimary,
                    )
                  }
                }
              }
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                  onClick = { onApplyProposedChanges(result.proposedChanges) },
                  modifier = Modifier.testTag("approve_ai_changes_button"),
                ) {
                  Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Approve & Apply")
                }
                OutlinedButton(onClick = onDiscardProposals) { Text("Discard") }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun GeminiModelManagerTab(
  hasGeminiKey: Boolean,
  prefs: IdePreferences,
  geminiState: GeminiSetupState,
  onTestAndSaveKey: (String, Boolean) -> Unit,
  onRefreshModels: () -> Unit,
  onProbeModelQuota: (String) -> Unit,
  onSelectGeneralModel: (String) -> Unit,
  onSelectBuildModel: (DiscoveredGeminiModel) -> Unit,
) {
  var apiKeyInput by remember { mutableStateOf("") }
  var showKey by remember { mutableStateOf(false) }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(14.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Gemini API Key Configuration Card
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Gemini API Key Configuration", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            Surface(
              color = (if (hasGeminiKey) NeonGreen else AmberWarning).copy(alpha = 0.16f),
              shape = RoundedCornerShape(6.dp),
            ) {
              Text(
                if (hasGeminiKey) "Securely Stored" else "Not Configured",
                style = MaterialTheme.typography.labelSmall,
                color = if (hasGeminiKey) NeonGreen else AmberWarning,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
              )
            }
          }

          OutlinedTextField(
            value = apiKeyInput,
            onValueChange = { apiKeyInput = it },
            label = { Text("Enter Google Gemini API Key") },
            leadingIcon = { Icon(Icons.Filled.Key, contentDescription = null) },
            trailingIcon = {
              IconButton(onClick = { showKey = !showKey }) {
                Icon(
                  imageVector = if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                  contentDescription = if (showKey) "Hide API Key" else "Show API Key",
                )
              }
            },
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("gemini_api_key_input"),
          )

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
              onClick = { onTestAndSaveKey(apiKeyInput, false) },
              enabled = !geminiState.isTesting,
              modifier = Modifier.testTag("test_gemini_connection_button"),
            ) {
              Text("Test Connection")
            }
            Button(
              onClick = {
                onTestAndSaveKey(apiKeyInput, true)
                apiKeyInput = ""
              },
              enabled = !geminiState.isTesting,
              modifier = Modifier.testTag("save_gemini_key_button"),
            ) {
              Text("Save API Key")
            }
          }

          geminiState.connectionMessage?.let { msg ->
            Text(
              text = msg,
              style = MaterialTheme.typography.bodyMedium,
              color = if (geminiState.isError) CoralError else NeonGreen,
            )
          }
        }
      }
    }

    // Quota Monitoring Card
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          val q = geminiState.quotaSnapshot
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Icon(Icons.Filled.Speed, contentDescription = null, tint = CyberCyan)
              Text("QUOTA MONITOR", style = MaterialTheme.typography.labelMedium, color = CyberCyan)
            }
            OutlinedButton(
              onClick = onRefreshModels,
              enabled = !geminiState.isRefreshingModels,
              modifier = Modifier.testTag("refresh_gemini_models_button"),
            ) {
              Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Model Refresh")
            }
          }
          Text(
            "Requests: ${q.totalRequests} (${q.successfulRequests} OK, ${q.rateLimitedCount} Rate-Limited/429)",
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
          )
          Text(
            "Session Tokens: ${q.promptTokensUsed} prompt / ${q.outputTokensUsed} output • Last latency: ${q.lastLatencyMs}ms",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
          )
        }
      }
    }

    // Discovered Models List
    items(geminiState.discoveredModels, key = { it.id }) { model ->
      val isGeneral = model.id == prefs.generalCodingModelId
      val isBuild = model.id == prefs.buildCodingModelId
      val tierColor =
        when (model.tierStatus) {
          ModelTierStatus.FREE_TIER_ELIGIBLE -> NeonGreen
          ModelTierStatus.PAID_OR_RESTRICTED -> AmberWarning
          ModelTierStatus.QUOTA_EXHAUSTED -> CoralError
          ModelTierStatus.UNVERIFIED -> CyberCyan
        }

      GlassSurfaceCard(
        modifier = Modifier.fillMaxWidth(),
        accentBorder = if (isBuild || isGeneral) NeonGreen else null,
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(model.displayName, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
              Text(model.id, style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
            Surface(color = tierColor.copy(alpha = 0.16f), shape = RoundedCornerShape(6.dp)) {
              Text(
                model.tierStatus.label,
                style = MaterialTheme.typography.labelSmall,
                color = tierColor,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
              )
            }
          }

          Text(
            "Capabilities: ${model.supportedGenerationMethods.joinToString(", ").ifBlank { "None" }}",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
          )
          Text(
            "Limits: ${model.inputTokenLimit} in / ${model.outputTokenLimit} out",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
          )

          Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            FilterChip(
              selected = isGeneral,
              enabled = model.isEligibleForGeneralRole,
              onClick = { onSelectGeneralModel(model.id) },
              label = { Text(if (isGeneral) "General Role ✓" else "Set General") },
            )
            FilterChip(
              selected = isBuild,
              enabled = model.isEligibleForBuildRole,
              onClick = { onSelectBuildModel(model) },
              label = { Text(if (isBuild) "Build Role ✓" else "Set Build Model") },
            )
            OutlinedButton(onClick = { onProbeModelQuota(model.id) }) {
              Text("Test Quota")
            }
          }
        }
      }
    }
  }
}
