package com.example.ui.screens

import androidx.compose.animation.animateColor
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.ai.AiCodeValidator
import com.example.ai.AiCodingAction
import com.example.ai.ChangeKind
import com.example.ai.DiffLineType
import com.example.ai.ProposedFileChange
import com.example.ai.VoiceOption
import com.example.data.prefs.IdePreferences
import com.example.project.AndroidProject
import com.example.security.AiProviderKind
import com.example.ui.components.GlassSurfaceCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalNebulaGlass
import com.example.ui.theme.NeonGreen
import com.example.viewmodel.AiAssistantState
import com.example.viewmodel.GeminiSetupState

@Composable
fun AiEngineScreen(
  hasGeminiKey: Boolean,
  configuredProviders: Set<AiProviderKind>,
  prefs: IdePreferences,
  activeProject: AndroidProject?,
  geminiState: GeminiSetupState,
  aiState: AiAssistantState,
  activeFilePath: String?,
  availableVoices: List<VoiceOption>,
  isVoiceSpeaking: Boolean,
  onConnectAiKeyAuto: (key: String, providerOverride: AiProviderKind?, save: Boolean) -> Unit,
  onRemoveProviderKey: (AiProviderKind) -> Unit,
  onRefreshModels: () -> Unit,
  onSelectModelOverride: (String) -> Unit = {},
  onSelectAction: (AiCodingAction) -> Unit,
  onRunAiCoding: (String) -> Unit,
  onCancelStreaming: () -> Unit,
  onApplyProposedChanges: (List<ProposedFileChange>) -> Unit,
  onUndoLastAiApply: () -> Unit,
  onDiscardProposals: () -> Unit,
  onUpdateVoiceSettings: (Boolean, String, Float, Float) -> Unit,
  onSpeakText: (String) -> Unit,
  onStopSpeaking: () -> Unit,
  onUpdateCustomOpenAiUrl: (String, String) -> Unit,
  initialSubTab: Int = 0,
) {
  var selectedSubTab by remember(initialSubTab) { mutableIntStateOf(initialSubTab) }
  val glass = LocalNebulaGlass.current

  Column(modifier = Modifier.fillMaxSize()) {
    TabRow(selectedTabIndex = selectedSubTab, containerColor = glass.surfaceBg.copy(alpha = 0.88f)) {
      Tab(
        selected = selectedSubTab == 0,
        onClick = { selectedSubTab = 0 },
        text = { Text("AI Coding Studio") },
        modifier = Modifier.testTag("ai_studio_tab"),
      )
      Tab(
        selected = selectedSubTab == 1,
        onClick = { selectedSubTab = 1 },
        text = { Text("API & Auto-Discovery") },
        modifier = Modifier.testTag("ai_setup_tab"),
      )
    }

    if (selectedSubTab == 0) {
      AiCodingStudioTab(
        prefs = prefs,
        activeProject = activeProject,
        geminiState = geminiState,
        aiState = aiState,
        activeFilePath = activeFilePath,
        availableVoices = availableVoices,
        isVoiceSpeaking = isVoiceSpeaking,
        onOpenSetupTab = { selectedSubTab = 1 },
        onSelectModelOverride = onSelectModelOverride,
        onRefreshModels = onRefreshModels,
        onSelectAction = onSelectAction,
        onRunAiCoding = onRunAiCoding,
        onCancelStreaming = onCancelStreaming,
        onApplyProposedChanges = onApplyProposedChanges,
        onUndoLastAiApply = onUndoLastAiApply,
        onDiscardProposals = onDiscardProposals,
        onUpdateVoiceSettings = onUpdateVoiceSettings,
        onSpeakText = onSpeakText,
        onStopSpeaking = onStopSpeaking,
      )
    } else {
      AiAutoDiscoveryTab(
        hasAnyKey = hasGeminiKey || configuredProviders.isNotEmpty(),
        configuredProviders = configuredProviders,
        prefs = prefs,
        geminiState = geminiState,
        onConnectAiKeyAuto = onConnectAiKeyAuto,
        onRemoveProviderKey = onRemoveProviderKey,
        onRefreshModels = onRefreshModels,
        onSelectModelOverride = onSelectModelOverride,
        onUpdateCustomOpenAiUrl = onUpdateCustomOpenAiUrl,
      )
    }
  }
}

@Composable
private fun AiCodingStudioTab(
  prefs: IdePreferences,
  activeProject: AndroidProject?,
  geminiState: GeminiSetupState,
  aiState: AiAssistantState,
  activeFilePath: String?,
  availableVoices: List<VoiceOption>,
  isVoiceSpeaking: Boolean,
  onOpenSetupTab: () -> Unit,
  onSelectModelOverride: (String) -> Unit,
  onRefreshModels: () -> Unit,
  onSelectAction: (AiCodingAction) -> Unit,
  onRunAiCoding: (String) -> Unit,
  onCancelStreaming: () -> Unit,
  onApplyProposedChanges: (List<ProposedFileChange>) -> Unit,
  onUndoLastAiApply: () -> Unit,
  onDiscardProposals: () -> Unit,
  onUpdateVoiceSettings: (Boolean, String, Float, Float) -> Unit,
  onSpeakText: (String) -> Unit,
  onStopSpeaking: () -> Unit,
) {
  val glass = LocalNebulaGlass.current
  var promptInput by remember { mutableStateOf("") }
  var showVoicePanel by remember { mutableStateOf(false) }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // 1. Prompt Input & Active Model Status Line ("Using <model>")
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("AI Coding Workspace", style = MaterialTheme.typography.titleLarge, color = glass.textPrimary)
              val activeModelId =
                geminiState.autoSelectedModel?.id
                  ?: prefs.generalCodingModelId.ifBlank { "" }
              val statusLine =
                geminiState.activeStatusLine.ifBlank {
                  if (activeModelId.isNotBlank()) "Using $activeModelId"
                  else "Connect API key to discover models"
                }
              Text(
                text = statusLine,
                style = MaterialTheme.typography.labelSmall,
                color = if (activeModelId.isNotBlank()) glass.secondaryNeon else glass.warningColor,
                modifier = Modifier.testTag("active_model_status_line"),
              )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
              IconButton(
                onClick = { showVoicePanel = !showVoicePanel },
                modifier = Modifier.testTag("toggle_ai_voice_panel"),
              ) {
                Icon(
                  Icons.Filled.RecordVoiceOver,
                  contentDescription = "AI Voice Controls",
                  tint = if (prefs.aiVoiceEnabled) glass.primaryNeon else glass.textSecondary,
                )
              }
              if (aiState.canUndoLastAiApply) {
                OutlinedButton(
                  onClick = onUndoLastAiApply,
                  modifier = Modifier.testTag("undo_last_ai_apply_button"),
                ) {
                  Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Undo")
                }
              }
            }
          }

          if (geminiState.autoDiscoveredModels.isNotEmpty()) {
            ModelOverrideDropdownRow(
              geminiState = geminiState,
              selectedOverrideId = prefs.manualModelOverrideId,
              onSelectModelOverride = onSelectModelOverride,
              onRefreshModels = onRefreshModels,
            )
          }

          if (geminiState.autoSelectedModel == null && geminiState.noFreeModelReason != null) {
            Surface(
              color = glass.warningColor.copy(alpha = 0.14f),
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier.fillMaxWidth().clickable { onOpenSetupTab() },
            ) {
              Text(
                geminiState.noFreeModelReason,
                style = MaterialTheme.typography.labelSmall,
                color = glass.warningColor,
                modifier = Modifier.padding(10.dp),
              )
            }
          }

          Text(
            "Target: ${activeFilePath ?: activeProject?.name ?: "Project"} • Manual mode always remains available.",
            style = MaterialTheme.typography.labelSmall,
            color = glass.textMuted,
          )

          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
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

          OutlinedTextField(
            value = promptInput,
            onValueChange = { promptInput = it },
            label = { Text("Describe the feature, screen, refactor, or fix") },
            minLines = 3,
            maxLines = 6,
            modifier = Modifier.fillMaxWidth().testTag("ai_prompt_input"),
          )

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            if (aiState.isStreamingActive) {
              OutlinedButton(
                onClick = onCancelStreaming,
                modifier = Modifier.fillMaxWidth().testTag("stop_ai_streaming_button"),
              ) {
                Icon(Icons.Filled.Stop, contentDescription = null, tint = glass.errorColor, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Stop AI Generation", color = glass.errorColor)
              }
            } else {
              Button(
                onClick = {
                  onRunAiCoding(
                    promptInput.ifBlank {
                      "${aiState.selectedAction.label} for ${activeFilePath ?: "this project"}"
                    },
                  )
                },
                enabled = !aiState.isRunning,
                colors = ButtonDefaults.buttonColors(containerColor = glass.primaryNeon, contentColor = glass.onPrimaryAction),
                modifier = Modifier.fillMaxWidth().testTag("run_ai_coding_button"),
              ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Run ${aiState.selectedAction.label}", fontWeight = FontWeight.Bold)
              }
            }
          }

          aiState.errorMessage?.let { err ->
            Text(err, style = MaterialTheme.typography.bodyMedium, color = glass.errorColor)
          }
        }
      }
    }

    // Optional AI Voice Mode Controls
    if (showVoicePanel) {
      item {
        GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(
                  if (prefs.aiVoiceEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                  contentDescription = null,
                  tint = glass.secondaryNeon,
                )
                Text("Optional AI Voice Mode", style = MaterialTheme.typography.titleMedium, color = glass.textPrimary)
              }
              Switch(
                checked = prefs.aiVoiceEnabled,
                onCheckedChange = {
                  onUpdateVoiceSettings(it, prefs.aiVoiceName, prefs.aiVoiceSpeed, prefs.aiVoiceVolume)
                },
              )
            }
            if (availableVoices.isNotEmpty()) {
              Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                availableVoices.take(8).forEach { v ->
                  FilterChip(
                    selected = prefs.aiVoiceName == v.name,
                    onClick = {
                      onUpdateVoiceSettings(prefs.aiVoiceEnabled, v.name, prefs.aiVoiceSpeed, prefs.aiVoiceVolume)
                    },
                    label = { Text("${v.localeTag} (${v.name.take(14)})", style = MaterialTheme.typography.labelSmall) },
                  )
                }
              }
            }
            Text("Speed: ${"%.1f".format(prefs.aiVoiceSpeed)}x", style = MaterialTheme.typography.labelSmall, color = glass.textSecondary)
            Slider(
              value = prefs.aiVoiceSpeed,
              onValueChange = { onUpdateVoiceSettings(prefs.aiVoiceEnabled, prefs.aiVoiceName, it, prefs.aiVoiceVolume) },
              valueRange = 0.6f..1.8f,
            )
            Text("Volume: ${(prefs.aiVoiceVolume * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = glass.textSecondary)
            Slider(
              value = prefs.aiVoiceVolume,
              onValueChange = { onUpdateVoiceSettings(prefs.aiVoiceEnabled, prefs.aiVoiceName, prefs.aiVoiceSpeed, it) },
              valueRange = 0.2f..1.0f,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedButton(
                onClick = {
                  val summary = aiState.lastResult?.explanationMarkdown ?: "Nebula AI voice preview ready."
                  onSpeakText(summary)
                },
              ) {
                Text("Speak Output")
              }
              if (isVoiceSpeaking) {
                OutlinedButton(onClick = onStopSpeaking) {
                  Text("Stop Speaking")
                }
              }
            }
          }
        }
      }
    }

    // 2. Live Streaming Coding Canvas
    if (aiState.isStreamingActive) {
      item {
        val infiniteTransition = rememberInfiniteTransition(label = "ai_stream_pulse")
        val pulseBorder by infiniteTransition.animateColor(
          initialValue = glass.primaryNeon,
          targetValue = glass.secondaryNeon,
          animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
          label = "pulse_color",
        )
        GlassSurfaceCard(modifier = Modifier.fillMaxWidth().testTag("ai_live_stream_card"), accentBorder = pulseBorder, borderWidth = 2.dp) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = pulseBorder)
              Text(
                aiState.streamingStageLabel.ifBlank { "AI Streaming Code..." },
                style = MaterialTheme.typography.titleMedium,
                color = pulseBorder,
                fontWeight = FontWeight.SemiBold,
              )
            }
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = pulseBorder)
            aiState.streamingFilePath?.let { path ->
              Text("Active file: $path", style = MaterialTheme.typography.labelSmall, color = glass.primaryNeon)
            }
            Surface(
              color = glass.canvasBg.copy(alpha = 0.8f),
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp, max = 220.dp),
            ) {
              Column(modifier = Modifier.padding(10.dp).verticalScroll(rememberScrollState())) {
                Text(
                  text = aiState.streamingBuffer.takeLast(3200).ifBlank { "Waiting for tokens..." },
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

    // 3. AI Output & Selective Diff Review Card
    aiState.lastResult?.let { result ->
      item {
        AiChangeReviewCard(
          result = result,
          activeProject = activeProject,
          onApplyProposedChanges = onApplyProposedChanges,
          onDiscardProposals = onDiscardProposals,
          onSpeakSummary = { onSpeakText(result.explanationMarkdown) },
        )
      }
    }
  }
}

@Composable
private fun ModelOverrideDropdownRow(
  geminiState: GeminiSetupState,
  selectedOverrideId: String,
  onSelectModelOverride: (String) -> Unit,
  onRefreshModels: () -> Unit,
) {
  val glass = LocalNebulaGlass.current
  var dropdownExpanded by remember { mutableStateOf(false) }
  val labelText =
    if (selectedOverrideId.isBlank()) {
      "Model: Automatic (${geminiState.autoSelectedModel?.id ?: "Ranked"})"
    } else {
      "Model Override: $selectedOverrideId"
    }

  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(modifier = Modifier.weight(1f)) {
      OutlinedButton(
        onClick = { dropdownExpanded = true },
        modifier = Modifier.fillMaxWidth().testTag("model_override_dropdown"),
      ) {
        Text(
          text = labelText,
          style = MaterialTheme.typography.labelSmall,
          maxLines = 1,
          modifier = Modifier.weight(1f),
        )
        Icon(Icons.Filled.ArrowDropDown, contentDescription = "Choose model override")
      }
      DropdownMenu(
        expanded = dropdownExpanded,
        onDismissRequest = { dropdownExpanded = false },
      ) {
        DropdownMenuItem(
          text = {
            Text(
              "Automatic (Newest stable first)",
              fontWeight = if (selectedOverrideId.isBlank()) FontWeight.Bold else FontWeight.Normal,
              color = if (selectedOverrideId.isBlank()) glass.primaryNeon else glass.textPrimary,
            )
          },
          onClick = {
            dropdownExpanded = false
            onSelectModelOverride("")
          },
          modifier = Modifier.testTag("model_override_automatic"),
        )
        geminiState.autoDiscoveredModels
          .filter { it.supportsCodeGeneration }
          .forEach { m ->
            val isUnavail = m.id.lowercase() in geminiState.unavailableModelIds
            val suffix =
              when {
                isUnavail -> " (Unavailable)"
                m.isPreview -> " (Preview)"
                else -> " (Stable)"
              }
            DropdownMenuItem(
              text = {
                Column {
                  Text(
                    "${m.id}$suffix",
                    color = if (isUnavail) glass.errorColor else glass.textPrimary,
                    fontWeight = if (selectedOverrideId == m.id) FontWeight.Bold else FontWeight.Normal,
                  )
                  Text(m.displayName, style = MaterialTheme.typography.labelSmall, color = glass.textMuted)
                }
              },
              onClick = {
                dropdownExpanded = false
                onSelectModelOverride(m.id)
              },
            )
          }
      }
    }

    OutlinedButton(
      onClick = onRefreshModels,
      enabled = !geminiState.isRefreshingModels,
      modifier = Modifier.testTag("refresh_models_button"),
    ) {
      Icon(Icons.Filled.Refresh, contentDescription = "Refresh models", modifier = Modifier.size(16.dp))
      Spacer(Modifier.width(4.dp))
      Text("Refresh models", style = MaterialTheme.typography.labelSmall)
    }
  }
}

@Composable
private fun AiChangeReviewCard(
  result: com.example.ai.AiCodingResult,
  activeProject: AndroidProject?,
  onApplyProposedChanges: (List<ProposedFileChange>) -> Unit,
  onDiscardProposals: () -> Unit,
  onSpeakSummary: () -> Unit,
) {
  val glass = LocalNebulaGlass.current
  val selectionMap = remember(result) {
    mutableStateMapOf<String, Boolean>().apply {
      result.proposedChanges.forEach { put(it.relativePath, true) }
    }
  }
  val expandedDiffMap = remember(result) { mutableStateMapOf<String, Boolean>() }

  GlassSurfaceCard(modifier = Modifier.fillMaxWidth().testTag("ai_change_review_card"), accentBorder = glass.secondaryNeon) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("AI Change Review", style = MaterialTheme.typography.titleLarge, color = glass.secondaryNeon)
          Text(
            "Using ${result.modelUsed} • ${result.proposedChanges.size} file(s)",
            style = MaterialTheme.typography.labelSmall,
            color = glass.textMuted,
          )
        }
        IconButton(onClick = onSpeakSummary) {
          Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Read AI summary aloud", tint = glass.secondaryNeon)
        }
      }

      if (result.explanationMarkdown.isNotBlank()) {
        Text(result.explanationMarkdown, style = MaterialTheme.typography.bodyMedium, color = glass.textPrimary)
      }

      // Pre-Apply Validation Report
      result.validationReport?.let { valRep ->
        val totalIssues = valRep.errors.size + valRep.warnings.size
        if (!valRep.isReadyToApply || totalIssues > 0) {
          Surface(
            color = (if (!valRep.isReadyToApply) glass.errorColor else glass.warningColor).copy(alpha = 0.14f),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(
                  Icons.Filled.WarningAmber,
                  contentDescription = null,
                  tint = if (!valRep.isReadyToApply) glass.errorColor else glass.warningColor,
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  "Pre-Apply Validation ($totalIssues issue(s))",
                  style = MaterialTheme.typography.labelMedium,
                  color = glass.textPrimary,
                )
              }
              valRep.errors.take(3).forEach { err ->
                Text("Error: $err", style = MaterialTheme.typography.labelSmall, color = glass.errorColor)
              }
              valRep.warnings.take(3).forEach { warn ->
                Text("Warning: $warn", style = MaterialTheme.typography.labelSmall, color = glass.textSecondary)
              }
            }
          }
        }
      }

      val existingFiles = activeProject?.files?.associateBy { it.relativePath }.orEmpty()
      result.proposedChanges.forEach { change ->
        val isChecked = selectionMap[change.relativePath] ?: true
        val isExpanded = expandedDiffMap[change.relativePath] ?: false
        val kindColor =
          when (change.kind) {
            ChangeKind.NEW -> NeonGreen
            ChangeKind.MODIFIED -> glass.secondaryNeon
            ChangeKind.DELETED -> glass.errorColor
          }

        Surface(
          color = glass.surfaceBg.copy(alpha = 0.72f),
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Checkbox(
                checked = isChecked,
                onCheckedChange = { selectionMap[change.relativePath] = it },
              )
              Column(modifier = Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                  Surface(color = kindColor.copy(alpha = 0.18f), shape = RoundedCornerShape(4.dp)) {
                    Text(
                      change.kind.label,
                      style = MaterialTheme.typography.labelSmall,
                      color = kindColor,
                      modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                  }
                  Text(change.relativePath, style = MaterialTheme.typography.labelMedium, color = glass.textPrimary)
                }
                Text(change.summary, style = MaterialTheme.typography.labelSmall, color = glass.textSecondary)
              }
              IconButton(onClick = { expandedDiffMap[change.relativePath] = !isExpanded }) {
                Icon(
                  if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                  contentDescription = "Toggle diff preview",
                  tint = glass.secondaryNeon,
                )
              }
            }

            if (isExpanded) {
              val oldText = existingFiles[change.relativePath]?.content.orEmpty()
              val diffLines = remember(change.relativePath, oldText, change.proposedContent) {
                AiCodeValidator.computeLineDiff(oldText, change.proposedContent).take(60)
              }
              Column(
                modifier =
                  Modifier
                    .fillMaxWidth()
                    .background(glass.canvasBg.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
                    .padding(8.dp),
              ) {
                diffLines.forEach { d ->
                  val (prefix, color) =
                    when (d.type) {
                      DiffLineType.ADDED -> "+ " to NeonGreen
                      DiffLineType.REMOVED -> "- " to glass.errorColor
                      DiffLineType.CONTEXT -> "  " to glass.textMuted
                    }
                  Text(
                    text = "$prefix${d.text}",
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = color,
                  )
                }
              }
            }
          }
        }
      }

      if (result.proposedChanges.isNotEmpty()) {
        val selectedList = result.proposedChanges.filter { selectionMap[it.relativePath] == true }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          Button(
            onClick = { onApplyProposedChanges(result.proposedChanges) },
            colors = ButtonDefaults.buttonColors(containerColor = glass.primaryNeon, contentColor = glass.onPrimaryAction),
            modifier = Modifier.weight(1f).testTag("apply_all_ai_changes_button"),
          ) {
            Text("Apply All (${result.proposedChanges.size})")
          }
          OutlinedButton(
            onClick = { onApplyProposedChanges(selectedList) },
            enabled = selectedList.isNotEmpty(),
            modifier = Modifier.weight(1f).testTag("apply_selected_ai_changes_button"),
          ) {
            Text("Apply Selected (${selectedList.size})")
          }
          TextButton(onClick = onDiscardProposals) {
            Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(2.dp))
            Text("Reject")
          }
        }
      }
    }
  }
}

@Composable
private fun AiAutoDiscoveryTab(
  hasAnyKey: Boolean,
  configuredProviders: Set<AiProviderKind>,
  prefs: IdePreferences,
  geminiState: GeminiSetupState,
  onConnectAiKeyAuto: (key: String, providerOverride: AiProviderKind?, save: Boolean) -> Unit,
  onRemoveProviderKey: (AiProviderKind) -> Unit,
  onRefreshModels: () -> Unit,
  onSelectModelOverride: (String) -> Unit,
  onUpdateCustomOpenAiUrl: (String, String) -> Unit,
) {
  val glass = LocalNebulaGlass.current
  var keyInput by remember { mutableStateOf("") }
  var showKey by remember { mutableStateOf(false) }
  var selectedProviderOverride by remember { mutableStateOf<AiProviderKind?>(null) }
  var customBaseUrl by remember(prefs.customOpenAiBaseUrl) { mutableStateOf(prefs.customOpenAiBaseUrl) }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Key, contentDescription = null, tint = glass.secondaryNeon)
            Column {
              Text("Smart AI Key & Auto-Discovery", style = MaterialTheme.typography.titleLarge, color = glass.textPrimary)
              Text(
                "Enter your API key. Nebula discovers compatible text/chat models, ranks newest stable models first, caches them for 24 hours, and falls back automatically.",
                style = MaterialTheme.typography.labelSmall,
                color = glass.textSecondary,
              )
            }
          }

          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            FilterChip(
              selected = selectedProviderOverride == null,
              onClick = { selectedProviderOverride = null },
              label = { Text("Auto-Detect Provider") },
            )
            AiProviderKind.entries.forEach { prov ->
              FilterChip(
                selected = selectedProviderOverride == prov,
                onClick = { selectedProviderOverride = prov },
                label = { Text(prov.label) },
              )
            }
          }

          if (selectedProviderOverride == AiProviderKind.OPENAI_COMPATIBLE) {
            OutlinedTextField(
              value = customBaseUrl,
              onValueChange = {
                customBaseUrl = it
                onUpdateCustomOpenAiUrl(it, "")
              },
              label = { Text("Compatible Base URL (e.g. https://api.openai.com/v1)") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
          }

          OutlinedTextField(
            value = keyInput,
            onValueChange = { keyInput = it },
            label = { Text("Provider API Key (AIza..., sk-or-..., or compatible)") },
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
              IconButton(onClick = { showKey = !showKey }) {
                Icon(if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, contentDescription = "Toggle key visibility")
              }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("gemini_api_key_input"),
          )

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
              onClick = { onConnectAiKeyAuto(keyInput, selectedProviderOverride, true) },
              enabled = !geminiState.isTesting && keyInput.isNotBlank(),
              colors = ButtonDefaults.buttonColors(containerColor = glass.primaryNeon, contentColor = glass.onPrimaryAction),
              modifier = Modifier.weight(1f).testTag("save_gemini_key_button"),
            ) {
              Text(if (geminiState.isTesting) "Discovering..." else "Save & Auto-Discover")
            }
            OutlinedButton(
              onClick = onRefreshModels,
              enabled = hasAnyKey && !geminiState.isRefreshingModels,
              modifier = Modifier.testTag("setup_refresh_models_button"),
            ) {
              Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text(if (geminiState.isRefreshingModels) "Refreshing..." else "Refresh models")
            }
          }

          geminiState.connectionMessage?.let { msg ->
            Text(
              msg,
              style = MaterialTheme.typography.bodyMedium,
              color = if (geminiState.isError) glass.errorColor else NeonGreen,
              modifier = Modifier.testTag("ai_connection_message"),
            )
          }
        }
      }
    }

    // Stored Providers & Remove Key Controls
    if (configuredProviders.isNotEmpty()) {
      item {
        GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("ENCRYPTED PROVIDER KEYS", style = MaterialTheme.typography.labelMedium, color = glass.secondaryNeon)
            configuredProviders.forEach { prov ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = NeonGreen, modifier = Modifier.size(16.dp))
                  Text("${prov.label} (Encrypted in Keystore)", color = glass.textPrimary)
                }
                IconButton(onClick = { onRemoveProviderKey(prov) }) {
                  Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove ${prov.label} key", tint = glass.errorColor)
                }
              }
            }
          }
        }
      }
    }

    // Active Engine, Model Override Dropdown & Auto-Fallback Queue
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth(), accentBorder = glass.secondaryNeon) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("ACTIVE MODEL & FALLBACK ORDER", style = MaterialTheme.typography.labelMedium, color = glass.secondaryNeon)
          val selected = geminiState.autoSelectedModel
          if (selected != null) {
            Text(selected.displayName, style = MaterialTheme.typography.titleLarge, color = NeonGreen)
            Text(
              text = geminiState.activeStatusLine.ifBlank { "Using ${selected.id}" },
              style = MaterialTheme.typography.labelSmall,
              color = glass.secondaryNeon,
            )
            Text(
              "${selected.pricingNote}${if (geminiState.isUsingCachedModels) " • Loaded from 24h cache" else ""}",
              style = MaterialTheme.typography.labelSmall,
              color = glass.textSecondary,
            )
            if (geminiState.fallbackModels.isNotEmpty()) {
              Text(
                "Fallback Queue: ${geminiState.fallbackModels.joinToString { it.id }}",
                style = MaterialTheme.typography.labelSmall,
                color = glass.textMuted,
              )
            }
          } else {
            Text(
              geminiState.noFreeModelReason
                ?: "No verified text/chat coding model selected yet. Connect an API key to auto-discover.",
              style = MaterialTheme.typography.bodyMedium,
              color = glass.warningColor,
            )
          }

          if (geminiState.autoDiscoveredModels.isNotEmpty()) {
            ModelOverrideDropdownRow(
              geminiState = geminiState,
              selectedOverrideId = prefs.manualModelOverrideId,
              onSelectModelOverride = onSelectModelOverride,
              onRefreshModels = onRefreshModels,
            )
          }
        }
      }
    }

    if (geminiState.autoDiscoveredModels.isNotEmpty()) {
      item {
        Text(
          "RANKED COMPATIBLE MODELS (${geminiState.autoDiscoveredModels.size})",
          style = MaterialTheme.typography.labelMedium,
          color = glass.secondaryNeon,
        )
      }
      items(geminiState.autoDiscoveredModels.take(40), key = { "${it.provider.name}:${it.id}" }) { m ->
        val isUnavailable = m.id.lowercase() in geminiState.unavailableModelIds
        GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
          Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(m.displayName, style = MaterialTheme.typography.titleMedium, color = glass.textPrimary)
              Text("${m.id} • ${m.pricingNote}", style = MaterialTheme.typography.labelSmall, color = glass.textMuted)
            }
            val badgeText =
              when {
                isUnavailable -> "UNAVAILABLE"
                m.isPreview -> "PREVIEW"
                else -> "STABLE"
              }
            val badgeColor =
              when {
                isUnavailable -> glass.errorColor
                m.isPreview -> glass.warningColor
                else -> NeonGreen
              }
            Surface(
              color = badgeColor.copy(alpha = 0.16f),
              shape = RoundedCornerShape(6.dp),
            ) {
              Text(
                badgeText,
                style = MaterialTheme.typography.labelSmall,
                color = badgeColor,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
              )
            }
          }
        }
      }
    }
  }
}
