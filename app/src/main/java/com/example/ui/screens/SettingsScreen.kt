package com.example.ui.screens

import android.Manifest
import android.os.Build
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.prefs.IdePreferences
import com.example.data.prefs.NeonAccentTheme
import com.example.project.ProjectScaffolder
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
import com.example.viewmodel.ChangeConfigDraft
import com.example.viewmodel.GeminiSetupState

@Composable
fun SettingsScreen(
  githubStatus: GitHubPublicStatus,
  hasGeminiKey: Boolean,
  prefs: IdePreferences,
  onOpenChangeConfig: () -> Unit,
  onOpenGeminiManager: () -> Unit,
  onUpdateEditorSettings: (Int, Boolean, Boolean, Boolean, Int) -> Unit,
  onUpdateThemeSettings: (NeonAccentTheme, Int) -> Unit,
  onUpdateBuildAndNotificationSettings: (Int, Boolean, Boolean) -> Unit,
  onClearVaultSecrets: () -> Unit,
  onShowMessage: (String) -> Unit,
) {
  val glass = LocalNebulaGlass.current
  val clipboard = LocalClipboardManager.current
  var showWorkflowYamlDialog by remember { mutableStateOf(false) }
  var showClearVaultConfirm by remember { mutableStateOf(false) }

  val notificationPermLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      onUpdateBuildAndNotificationSettings(
        prefs.autoPollBuildSeconds,
        prefs.autoDownloadApkOnSuccess,
        granted,
      )
      if (!granted) {
        onShowMessage("Notification permission denied")
      }
    }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // 1. GitHub Configuration (Zero secret exposure)
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.SettingsEthernet, contentDescription = null, tint = glass.secondaryNeon)
            Text("GitHub Configuration", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
          }

          // Requirement 4: Normal Settings show ONLY status indicators, never secret values
          StatusKeyValueRow(
            label = "GitHub",
            value = if (githubStatus.isConnected) "Connected" else "Not Configured",
            isOk = githubStatus.isConnected,
          )
          StatusKeyValueRow(
            label = "Repository",
            value = if (githubStatus.isRepositoryConfigured) "Configured" else "Not Configured",
            isOk = githubStatus.isRepositoryConfigured,
          )
          StatusKeyValueRow(
            label = "Workflow",
            value = if (githubStatus.isWorkflowConfigured) "Configured" else "Not Configured",
            isOk = githubStatus.isWorkflowConfigured,
          )
          StatusKeyValueRow(
            label = "Credentials",
            value = if (githubStatus.isCredentialsSecurelyStored) "Securely Stored" else "Not Stored",
            isOk = githubStatus.isCredentialsSecurelyStored,
          )

          if (githubStatus.tokenRotationRecommended) {
            Text(
              "Migrated from legacy storage. Rotating your GitHub token via CHANGE CONFIGURATION is recommended.",
              style = MaterialTheme.typography.labelSmall,
              color = AmberWarning,
            )
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
              onClick = onOpenChangeConfig,
              colors = ButtonDefaults.buttonColors(containerColor = glass.primaryNeon, contentColor = ObsidianBg),
              modifier = Modifier.testTag("change_configuration_button"),
            ) {
              Text("CHANGE CONFIGURATION", fontWeight = FontWeight.Bold)
            }
            OutlinedButton(onClick = { showWorkflowYamlDialog = true }) {
              Text("Workflow YAML")
            }
          }
        }
      }
    }

    // 2. Gemini API Configuration & Model Manager
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.SmartToy, contentDescription = null, tint = CyberCyan)
            Text("Gemini API & Model Manager", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
          }
          StatusKeyValueRow(
            label = "Gemini API Key",
            value = if (hasGeminiKey) "Securely Stored" else "Not Configured",
            isOk = hasGeminiKey,
          )
          StatusKeyValueRow(
            label = "General Coding Model",
            value = prefs.generalCodingModelId.ifBlank { "Not Selected" },
            isOk = prefs.generalCodingModelId.isNotBlank(),
          )
          StatusKeyValueRow(
            label = "Build Coding Model",
            value = prefs.buildCodingModelId.ifBlank { "Not Selected" },
            isOk = prefs.buildCodingModelId.isNotBlank(),
          )
          OutlinedButton(
            onClick = onOpenGeminiManager,
            modifier = Modifier.testTag("open_gemini_manager_button"),
          ) {
            Text("Open Gemini Model Manager")
          }
        }
      }
    }

    // 3. Editor Settings
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Code, contentDescription = null, tint = glass.primaryNeon)
            Text("Editor Settings", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
          }
          Text("Font Size: ${prefs.editorFontSizeSp}sp", color = TextSecondary)
          Slider(
            value = prefs.editorFontSizeSp.toFloat(),
            onValueChange = {
              onUpdateEditorSettings(
                it.toInt(),
                prefs.autoIndentEnabled,
                prefs.showLineNumbers,
                prefs.wordWrapEnabled,
                prefs.tabSize,
              )
            },
            valueRange = 10f..20f,
            steps = 9,
          )
          SettingToggleRow("Show Line Numbers", prefs.showLineNumbers) {
            onUpdateEditorSettings(prefs.editorFontSizeSp, prefs.autoIndentEnabled, it, prefs.wordWrapEnabled, prefs.tabSize)
          }
          SettingToggleRow("Auto Indentation", prefs.autoIndentEnabled) {
            onUpdateEditorSettings(prefs.editorFontSizeSp, it, prefs.showLineNumbers, prefs.wordWrapEnabled, prefs.tabSize)
          }
          SettingToggleRow("Word Wrap", prefs.wordWrapEnabled) {
            onUpdateEditorSettings(prefs.editorFontSizeSp, prefs.autoIndentEnabled, prefs.showLineNumbers, it, prefs.tabSize)
          }
        }
      }
    }

    // 4. Theme Settings
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Palette, contentDescription = null, tint = CyberCyan)
            Text("Theme Settings", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
          }
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NeonAccentTheme.entries.forEach { theme ->
              FilterChip(
                selected = prefs.accentTheme == theme,
                onClick = { onUpdateThemeSettings(theme, prefs.glassOpacityPercent) },
                label = { Text(theme.label.substringBefore(" &")) },
              )
            }
          }
          Text("Glass Panel Opacity: ${prefs.glassOpacityPercent}%", color = TextSecondary)
          Slider(
            value = prefs.glassOpacityPercent.toFloat(),
            onValueChange = { onUpdateThemeSettings(prefs.accentTheme, it.toInt()) },
            valueRange = 45f..95f,
          )
        }
      }
    }

    // 5. Build, Download & Notifications Settings
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Notifications, contentDescription = null, tint = glass.primaryNeon)
            Text("Build, Download & Notifications", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
          }
          Text("GitHub Actions Poll Interval: ${prefs.autoPollBuildSeconds}s", color = TextSecondary)
          Slider(
            value = prefs.autoPollBuildSeconds.toFloat(),
            onValueChange = {
              onUpdateBuildAndNotificationSettings(
                it.toInt(),
                prefs.autoDownloadApkOnSuccess,
                prefs.buildNotificationsEnabled,
              )
            },
            valueRange = 3f..20f,
          )
          SettingToggleRow("Auto-Download APK on Success", prefs.autoDownloadApkOnSuccess) {
            onUpdateBuildAndNotificationSettings(prefs.autoPollBuildSeconds, it, prefs.buildNotificationsEnabled)
          }
          SettingToggleRow("Build Completion Notifications", prefs.buildNotificationsEnabled) { enable ->
            if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
              notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
              onUpdateBuildAndNotificationSettings(prefs.autoPollBuildSeconds, prefs.autoDownloadApkOnSuccess, enable)
            }
          }
        }
      }
    }

    // 6. Security Settings
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Security, contentDescription = null, tint = NeonGreen)
            Text("Security Settings", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
          }
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Filled.VerifiedUser, contentDescription = null, tint = NeonGreen, modifier = Modifier.size(16.dp))
            Text(
              "Android Keystore AES-256-GCM authenticated encryption active.",
              style = MaterialTheme.typography.bodyMedium,
              color = TextSecondary,
            )
          }
          Text(
            "Tokens and API keys are never logged, backed up in plaintext, or displayed in Settings.",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
          )
          OutlinedButton(
            onClick = { showClearVaultConfirm = true },
            modifier = Modifier.testTag("clear_vault_button"),
          ) {
            Icon(Icons.Filled.DeleteForever, contentDescription = null, tint = CoralError, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Clear Encrypted Vault", color = CoralError)
          }
        }
      }
    }
  }

  if (showWorkflowYamlDialog) {
    val yaml = remember { ProjectScaffolder.generateGitHubActionsWorkflowYaml() }
    AlertDialog(
      onDismissRequest = { showWorkflowYamlDialog = false },
      title = { Text(".github/workflows/android-build.yml") },
      text = {
        Column(modifier = Modifier.height(300.dp).verticalScroll(rememberScrollState())) {
          Text(yaml, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.labelSmall)
        }
      },
      confirmButton = {
        Button(
          onClick = {
            clipboard.setText(AnnotatedString(yaml))
            showWorkflowYamlDialog = false
            onShowMessage("Copied workflow YAML template")
          },
        ) {
          Text("Copy YAML")
        }
      },
      dismissButton = { TextButton(onClick = { showWorkflowYamlDialog = false }) { Text("Close") } },
    )
  }

  if (showClearVaultConfirm) {
    AlertDialog(
      onDismissRequest = { showClearVaultConfirm = false },
      title = { Text("Clear Encrypted Credentials?") },
      text = { Text("This removes your encrypted GitHub configuration and Gemini API key from the Keystore vault.") },
      confirmButton = {
        Button(
          onClick = {
            showClearVaultConfirm = false
            onClearVaultSecrets()
          },
        ) {
          Text("Clear Vault")
        }
      },
      dismissButton = { TextButton(onClick = { showClearVaultConfirm = false }) { Text("Cancel") } },
    )
  }
}

@Composable
fun ChangeConfigurationDialog(
  draft: ChangeConfigDraft,
  onUpdateDraft: ((ChangeConfigDraft) -> ChangeConfigDraft) -> Unit,
  onTestConnection: () -> Unit,
  onValidateRepo: () -> Unit,
  onValidateWorkflow: () -> Unit,
  onSaveNewConfiguration: () -> Unit,
  onCancel: () -> Unit,
) {
  var showToken by remember { mutableStateOf(false) }
  var showAdvanced by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onCancel,
    title = { Text("CHANGE GITHUB CONFIGURATION") },
    text = {
      Column(
        modifier = Modifier.height(420.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          "Quick Setup: Enter your GitHub Token & Repository (owner/repo). Missing workflow YAML is auto-created on save.",
          style = MaterialTheme.typography.labelSmall,
          color = TextSecondary,
        )
        OutlinedTextField(
          value = draft.accessToken,
          onValueChange = { v -> onUpdateDraft { it.copy(accessToken = v) } },
          label = { Text("New GitHub Access Token") },
          placeholder = { Text("ghp_... or github_pat_...") },
          visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
          trailingIcon = {
            IconButton(onClick = { showToken = !showToken }) {
              Icon(
                if (showToken) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                contentDescription = "Toggle token visibility",
              )
            }
          },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("new_github_token_input"),
        )
        OutlinedTextField(
          value = draft.repositoryUri,
          onValueChange = { v -> onUpdateDraft { it.copy(repositoryUri = v) } },
          label = { Text("Repository (owner/repo or URL)") },
          placeholder = { Text("owner/repo or https://github.com/owner/repo") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("new_repo_uri_input"),
        )

        if (draft.owner.isNotBlank() && draft.repoName.isNotBlank()) {
          Surface(
            color = NeonGreen.copy(alpha = 0.12f),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = "Target: ${draft.owner}/${draft.repoName} • Branch: ${draft.branchName.ifBlank { "main" }} • Workflow: ${draft.workflowUri.ifBlank { "android-build.yml" }}",
              style = MaterialTheme.typography.labelSmall,
              color = NeonGreen,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            )
          }
        }

        TextButton(
          onClick = { showAdvanced = !showAdvanced },
          modifier = Modifier.testTag("toggle_advanced_github_fields"),
        ) {
          Text(if (showAdvanced) "Hide Advanced Fields" else "Advanced Fields (Owner, Branch, Storage, Workflow)")
        }

        if (showAdvanced) {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
              value = draft.owner,
              onValueChange = { v -> onUpdateDraft { it.copy(owner = v) } },
              label = { Text("Repository Owner") },
              singleLine = true,
              modifier = Modifier.weight(1f).testTag("new_repo_owner_input"),
            )
            OutlinedTextField(
              value = draft.repoName,
              onValueChange = { v -> onUpdateDraft { it.copy(repoName = v) } },
              label = { Text("Repository Name") },
              singleLine = true,
              modifier = Modifier.weight(1f).testTag("new_repo_name_input"),
            )
          }
          OutlinedTextField(
            value = draft.branchName,
            onValueChange = { v -> onUpdateDraft { it.copy(branchName = v) } },
            label = { Text("Branch Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("new_branch_input"),
          )
          OutlinedTextField(
            value = draft.storageUri,
            onValueChange = { v -> onUpdateDraft { it.copy(storageUri = v) } },
            label = { Text("New Repository Storage URI") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("new_storage_uri_input"),
          )
          OutlinedTextField(
            value = draft.workflowUri,
            onValueChange = { v -> onUpdateDraft { it.copy(workflowUri = v) } },
            label = { Text("New Workflow URI (e.g. android-build.yml)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("new_workflow_uri_input"),
          )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
          OutlinedButton(
            onClick = onTestConnection,
            enabled = !draft.isTestingConnection,
            modifier = Modifier.weight(1f).testTag("test_github_connection_button"),
          ) {
            Text("Test Conn.", style = MaterialTheme.typography.labelSmall)
          }
          OutlinedButton(
            onClick = onValidateRepo,
            enabled = !draft.isValidatingRepo,
            modifier = Modifier.weight(1f).testTag("validate_repo_button"),
          ) {
            Text("Validate Repo", style = MaterialTheme.typography.labelSmall)
          }
          OutlinedButton(
            onClick = onValidateWorkflow,
            enabled = !draft.isValidatingWorkflow,
            modifier = Modifier.weight(1f).testTag("validate_workflow_button"),
          ) {
            Text("Workflow", style = MaterialTheme.typography.labelSmall)
          }
        }

        draft.connectionMessage?.let {
          Text(it, style = MaterialTheme.typography.labelSmall, color = if (draft.connectionValid) NeonGreen else CoralError)
        }
        draft.repoMessage?.let {
          Text(it, style = MaterialTheme.typography.labelSmall, color = if (draft.repoValid) NeonGreen else CoralError)
        }
        draft.workflowMessage?.let {
          Text(it, style = MaterialTheme.typography.labelSmall, color = if (draft.workflowValid) NeonGreen else CoralError)
        }
        draft.errorMessage?.let {
          Text(it, style = MaterialTheme.typography.bodyMedium, color = CoralError)
        }
      }
    },
    confirmButton = {
      Button(
        onClick = onSaveNewConfiguration,
        enabled = !draft.isSaving,
        modifier = Modifier.testTag("save_new_config_button"),
      ) {
        Text(if (draft.isSaving) "Setting Up..." else "Save & Auto-Setup")
      }
    },
    dismissButton = {
      TextButton(onClick = onCancel, modifier = Modifier.testTag("cancel_change_config_button")) {
        Text("Cancel")
      }
    },
  )
}

@Composable
fun FirstLaunchGeminiDialog(
  geminiState: GeminiSetupState,
  onTestAndSave: (String, Boolean) -> Unit,
  onSkip: () -> Unit,
) {
  var keyInput by remember { mutableStateOf("") }
  var showKey by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onSkip,
    icon = { Icon(Icons.Filled.Key, contentDescription = null, tint = CyberCyan) },
    title = { Text("Configure Google Gemini API") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          "Connect your Gemini API key to enable automatic model discovery, free-tier & capability detection, AI Java coding, and automated build error fixing.",
          style = MaterialTheme.typography.bodyMedium,
          color = TextSecondary,
        )
        OutlinedTextField(
          value = keyInput,
          onValueChange = { keyInput = it },
          label = { Text("Google Gemini API Key") },
          visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
          trailingIcon = {
            IconButton(onClick = { showKey = !showKey }) {
              Icon(
                if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                contentDescription = "Toggle API key visibility",
              )
            }
          },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("first_launch_gemini_input"),
        )
        OutlinedButton(
          onClick = { onTestAndSave(keyInput, false) },
          enabled = !geminiState.isTesting,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(if (geminiState.isTesting) "Testing..." else "Test Connection & Discover Models")
        }
        geminiState.connectionMessage?.let { msg ->
          Text(
            msg,
            style = MaterialTheme.typography.labelSmall,
            color = if (geminiState.isError) CoralError else NeonGreen,
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onTestAndSave(keyInput, true) },
        enabled = !geminiState.isTesting && keyInput.isNotBlank(),
        modifier = Modifier.testTag("first_launch_save_gemini_button"),
      ) {
        Text("Save API Key")
      }
    },
    dismissButton = {
      TextButton(onClick = onSkip, modifier = Modifier.testTag("first_launch_skip_gemini_button")) {
        Text("Configure Later")
      }
    },
  )
}

@Composable
private fun StatusKeyValueRow(label: String, value: String, isOk: Boolean) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(label, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
    Surface(
      color = (if (isOk) NeonGreen else AmberWarning).copy(alpha = 0.15f),
      shape = RoundedCornerShape(6.dp),
    ) {
      Text(
        text = value,
        style = MaterialTheme.typography.labelSmall,
        color = if (isOk) NeonGreen else AmberWarning,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
      )
    }
  }
}

@Composable
private fun SettingToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(label, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
    Switch(checked = checked, onCheckedChange = onCheckedChange)
  }
}
