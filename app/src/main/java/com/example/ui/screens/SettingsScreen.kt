package com.example.ui.screens

import android.Manifest
import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.prefs.AppThemeMode
import com.example.data.prefs.EditorFontOption
import com.example.data.prefs.IdePreferences
import com.example.data.prefs.NeonAccentTheme
import com.example.data.prefs.SyntaxThemePreset
import com.example.project.ProjectScaffolder
import com.example.security.GitHubPublicStatus
import com.example.security.ReleaseSigningConfig
import com.example.ui.components.GlassSurfaceCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalNebulaGlass
import com.example.ui.theme.NeonGreen
import com.example.viewmodel.ChangeConfigDraft
import com.example.viewmodel.GeminiSetupState
import com.example.viewmodel.SdkCatalogState
import java.io.File

@Composable
fun SettingsScreen(
  githubStatus: GitHubPublicStatus,
  hasGeminiKey: Boolean,
  hasReleaseSigning: Boolean,
  prefs: IdePreferences,
  sdkCatalogState: SdkCatalogState,
  onOpenChangeConfig: () -> Unit,
  onOpenGeminiManager: () -> Unit,
  onRefreshSdkCatalog: () -> Unit,
  onUpdateEditorSettings: (
    fontSizeSp: Int,
    autoIndent: Boolean,
    showLineNumbers: Boolean,
    wordWrap: Boolean,
    tabSize: Int,
    fontOption: EditorFontOption?,
    syntaxThemePreset: SyntaxThemePreset?,
    autoSaveEnabled: Boolean?,
    autoSaveIntervalSeconds: Int?,
    codeFoldingEnabled: Boolean?,
  ) -> Unit,
  onUpdateThemeSettings: (NeonAccentTheme, Int, AppThemeMode?) -> Unit,
  onUpdateBuildAndNotificationSettings: (Int, Boolean, Boolean, Boolean?, String?) -> Unit,
  onSaveReleaseSigning: (ReleaseSigningConfig) -> Unit,
  onClearReleaseSigning: () -> Unit,
  onClearVaultSecrets: () -> Unit,
  onShowMessage: (String) -> Unit,
  workspaceFolderLabel: String = "",
  onPickWorkspaceFolder: () -> Unit = {},
  onClearWorkspaceFolder: () -> Unit = {},
) {
  val glass = LocalNebulaGlass.current
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  var showWorkflowYamlDialog by remember { mutableStateOf(false) }
  var showClearVaultConfirm by remember { mutableStateOf(false) }
  var showReleaseSigningDialog by remember { mutableStateOf(false) }
  var showAboutDialog by remember { mutableStateOf(false) }

  var cacheRefreshTick by remember { mutableStateOf(0) }
  val storageStats = remember(cacheRefreshTick) {
    val apksBytes = File(context.filesDir, "apks").walkTopDown().filter { it.isFile }.sumOf { it.length() }
    val backupsBytes = File(context.filesDir, "backups").walkTopDown().filter { it.isFile }.sumOf { it.length() }
    apksBytes to backupsBytes
  }

  val notificationPermLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      onUpdateBuildAndNotificationSettings(
        prefs.autoPollBuildSeconds,
        prefs.autoDownloadApkOnSuccess,
        granted,
        prefs.aiAssistBuildsEnabled,
        prefs.defaultBuildType,
      )
      if (!granted) onShowMessage("Notification permission denied")
    }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // 1. Appearance Settings (Dark / Light / System + Neon Accents + Glass Opacity)
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Palette, contentDescription = null, tint = glass.secondaryNeon)
            Text("Appearance & Theme", style = MaterialTheme.typography.titleLarge, color = glass.textPrimary)
          }
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppThemeMode.entries.forEach { mode ->
              FilterChip(
                selected = prefs.themeMode == mode,
                onClick = { onUpdateThemeSettings(prefs.accentTheme, prefs.glassOpacityPercent, mode) },
                label = { Text(mode.label) },
                modifier = Modifier.testTag("theme_mode_${mode.name}"),
              )
            }
          }
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            NeonAccentTheme.entries.forEach { theme ->
              FilterChip(
                selected = prefs.accentTheme == theme,
                onClick = { onUpdateThemeSettings(theme, prefs.glassOpacityPercent, prefs.themeMode) },
                label = { Text(theme.label.substringBefore(" &")) },
              )
            }
          }
          Text("Glass Panel Opacity: ${prefs.glassOpacityPercent}%", color = glass.textSecondary)
          Slider(
            value = prefs.glassOpacityPercent.toFloat(),
            onValueChange = { onUpdateThemeSettings(prefs.accentTheme, it.toInt(), prefs.themeMode) },
            valueRange = 45f..95f,
          )
        }
      }
    }

    // 2. Editor Settings (Font, Syntax Theme, Auto-Save, Folding)
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Code, contentDescription = null, tint = glass.primaryNeon)
            Text("Editor Settings", style = MaterialTheme.typography.titleLarge, color = glass.textPrimary)
          }
          Text("Editor Font", style = MaterialTheme.typography.labelSmall, color = glass.textMuted)
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            EditorFontOption.entries.forEach { fontOpt ->
              FilterChip(
                selected = prefs.editorFontOption == fontOpt,
                onClick = {
                  onUpdateEditorSettings(
                    prefs.editorFontSizeSp,
                    prefs.autoIndentEnabled,
                    prefs.showLineNumbers,
                    prefs.wordWrapEnabled,
                    prefs.tabSize,
                    fontOpt,
                    prefs.syntaxThemePreset,
                    prefs.autoSaveEnabled,
                    prefs.autoSaveIntervalSeconds,
                    prefs.codeFoldingEnabled,
                  )
                },
                label = { Text(fontOpt.label) },
              )
            }
          }
          Text("Syntax Highlighting Preset", style = MaterialTheme.typography.labelSmall, color = glass.textMuted)
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            SyntaxThemePreset.entries.forEach { st ->
              FilterChip(
                selected = prefs.syntaxThemePreset == st,
                onClick = {
                  onUpdateEditorSettings(
                    prefs.editorFontSizeSp,
                    prefs.autoIndentEnabled,
                    prefs.showLineNumbers,
                    prefs.wordWrapEnabled,
                    prefs.tabSize,
                    prefs.editorFontOption,
                    st,
                    prefs.autoSaveEnabled,
                    prefs.autoSaveIntervalSeconds,
                    prefs.codeFoldingEnabled,
                  )
                },
                label = { Text(st.label) },
              )
            }
          }
          Text("Font Size: ${prefs.editorFontSizeSp}sp", color = glass.textSecondary)
          Slider(
            value = prefs.editorFontSizeSp.toFloat(),
            onValueChange = {
              onUpdateEditorSettings(
                it.toInt(),
                prefs.autoIndentEnabled,
                prefs.showLineNumbers,
                prefs.wordWrapEnabled,
                prefs.tabSize,
                prefs.editorFontOption,
                prefs.syntaxThemePreset,
                prefs.autoSaveEnabled,
                prefs.autoSaveIntervalSeconds,
                prefs.codeFoldingEnabled,
              )
            },
            valueRange = 10f..20f,
            steps = 9,
          )
          SettingToggleRow("Show Line Numbers", prefs.showLineNumbers) {
            onUpdateEditorSettings(
              prefs.editorFontSizeSp, prefs.autoIndentEnabled, it, prefs.wordWrapEnabled, prefs.tabSize,
              prefs.editorFontOption, prefs.syntaxThemePreset, prefs.autoSaveEnabled, prefs.autoSaveIntervalSeconds, prefs.codeFoldingEnabled,
            )
          }
          SettingToggleRow("Auto Indentation", prefs.autoIndentEnabled) {
            onUpdateEditorSettings(
              prefs.editorFontSizeSp, it, prefs.showLineNumbers, prefs.wordWrapEnabled, prefs.tabSize,
              prefs.editorFontOption, prefs.syntaxThemePreset, prefs.autoSaveEnabled, prefs.autoSaveIntervalSeconds, prefs.codeFoldingEnabled,
            )
          }
          SettingToggleRow("Word Wrap", prefs.wordWrapEnabled) {
            onUpdateEditorSettings(
              prefs.editorFontSizeSp, prefs.autoIndentEnabled, prefs.showLineNumbers, it, prefs.tabSize,
              prefs.editorFontOption, prefs.syntaxThemePreset, prefs.autoSaveEnabled, prefs.autoSaveIntervalSeconds, prefs.codeFoldingEnabled,
            )
          }
          SettingToggleRow("Code Folding Outline", prefs.codeFoldingEnabled) {
            onUpdateEditorSettings(
              prefs.editorFontSizeSp, prefs.autoIndentEnabled, prefs.showLineNumbers, prefs.wordWrapEnabled, prefs.tabSize,
              prefs.editorFontOption, prefs.syntaxThemePreset, prefs.autoSaveEnabled, prefs.autoSaveIntervalSeconds, it,
            )
          }
          SettingToggleRow("Auto-Save Open Tabs", prefs.autoSaveEnabled) {
            onUpdateEditorSettings(
              prefs.editorFontSizeSp, prefs.autoIndentEnabled, prefs.showLineNumbers, prefs.wordWrapEnabled, prefs.tabSize,
              prefs.editorFontOption, prefs.syntaxThemePreset, it, prefs.autoSaveIntervalSeconds, prefs.codeFoldingEnabled,
            )
          }
        }
      }
    }

    // 3. GitHub Actions & Release Signing Configuration
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.SettingsEthernet, contentDescription = null, tint = glass.secondaryNeon)
            Text("GitHub & Release Signing", style = MaterialTheme.typography.titleLarge, color = glass.textPrimary)
          }
          StatusKeyValueRow("GitHub", if (githubStatus.isConnected) "Connected" else "Not Configured", githubStatus.isConnected)
          StatusKeyValueRow("Repository", if (githubStatus.isRepositoryConfigured) "Configured" else "Not Configured", githubStatus.isRepositoryConfigured)
          StatusKeyValueRow("Workflow", if (githubStatus.isWorkflowConfigured) "Configured" else "Not Configured", githubStatus.isWorkflowConfigured)
          StatusKeyValueRow("Release Signing", if (hasReleaseSigning) "Configured" else "Unsigned Release", hasReleaseSigning)

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
              onClick = onOpenChangeConfig,
              colors = ButtonDefaults.buttonColors(containerColor = glass.primaryNeon, contentColor = glass.onPrimaryAction),
              modifier = Modifier.testTag("change_configuration_button"),
            ) {
              Text("CHANGE CONFIGURATION", fontWeight = FontWeight.Bold)
            }
            OutlinedButton(onClick = { showReleaseSigningDialog = true }) {
              Icon(Icons.Filled.VpnKey, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Keystore")
            }
          }
          OutlinedButton(onClick = { showWorkflowYamlDialog = true }) {
            Text("Inspect GitHub Actions Workflow YAML")
          }
        }
      }
    }

    // 4. AI & Voice Settings
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.SmartToy, contentDescription = null, tint = glass.secondaryNeon)
            Text("AI Auto-Discovery Settings", style = MaterialTheme.typography.titleLarge, color = glass.textPrimary)
          }
          StatusKeyValueRow("API Key Vault", if (hasGeminiKey) "Stored" else "Optional / Manual Mode", hasGeminiKey)
          StatusKeyValueRow("Auto-Selected Model", prefs.generalCodingModelId.ifBlank { "Auto on connect" }, prefs.generalCodingModelId.isNotBlank())
          SettingToggleRow("Optional AI Pre-Build Check", prefs.aiAssistBuildsEnabled) {
            onUpdateBuildAndNotificationSettings(
              prefs.autoPollBuildSeconds,
              prefs.autoDownloadApkOnSuccess,
              prefs.buildNotificationsEnabled,
              it,
              prefs.defaultBuildType,
            )
          }
          OutlinedButton(onClick = onOpenGeminiManager, modifier = Modifier.testTag("open_gemini_manager_button")) {
            Text("Open AI Key & Auto-Discovery")
          }
        }
      }
    }

    // 5. Build, Notifications & SDK Sync
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Notifications, contentDescription = null, tint = glass.primaryNeon)
            Text("Build, Notifications & SDKs", style = MaterialTheme.typography.titleLarge, color = glass.textPrimary)
          }
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("debug", "release").forEach { v ->
              FilterChip(
                selected = prefs.defaultBuildType == v,
                onClick = {
                  onUpdateBuildAndNotificationSettings(
                    prefs.autoPollBuildSeconds,
                    prefs.autoDownloadApkOnSuccess,
                    prefs.buildNotificationsEnabled,
                    prefs.aiAssistBuildsEnabled,
                    v,
                  )
                },
                label = { Text("Default: ${v.uppercase()}") },
              )
            }
          }
          Text("Actions Poll Interval: ${prefs.autoPollBuildSeconds}s", color = glass.textSecondary)
          Slider(
            value = prefs.autoPollBuildSeconds.toFloat(),
            onValueChange = {
              onUpdateBuildAndNotificationSettings(
                it.toInt(),
                prefs.autoDownloadApkOnSuccess,
                prefs.buildNotificationsEnabled,
                prefs.aiAssistBuildsEnabled,
                prefs.defaultBuildType,
              )
            },
            valueRange = 3f..20f,
          )
          SettingToggleRow("Auto-Download APK on Success", prefs.autoDownloadApkOnSuccess) {
            onUpdateBuildAndNotificationSettings(
              prefs.autoPollBuildSeconds,
              it,
              prefs.buildNotificationsEnabled,
              prefs.aiAssistBuildsEnabled,
              prefs.defaultBuildType,
            )
          }
          SettingToggleRow("Build & AI Completion Notifications", prefs.buildNotificationsEnabled) { enable ->
            if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
              notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
              onUpdateBuildAndNotificationSettings(
                prefs.autoPollBuildSeconds,
                prefs.autoDownloadApkOnSuccess,
                enable,
                prefs.aiAssistBuildsEnabled,
                prefs.defaultBuildType,
              )
            }
          }
          OutlinedButton(onClick = onRefreshSdkCatalog, enabled = !sdkCatalogState.isRefreshing) {
            Icon(Icons.Filled.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Sync Android SDK Catalog (${sdkCatalogState.platforms.size})")
          }
        }
      }
    }

    // 6. Storage, Security & About
    item {
      GlassSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Security, contentDescription = null, tint = NeonGreen)
            Text("Storage, Security & About", style = MaterialTheme.typography.titleLarge, color = glass.textPrimary)
          }
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Filled.Storage, contentDescription = null, tint = glass.secondaryNeon, modifier = Modifier.size(16.dp))
            Text(
              "APKs: ${Formatter.formatShortFileSize(context, storageStats.first)} • Backups: ${Formatter.formatShortFileSize(context, storageStats.second)}",
              style = MaterialTheme.typography.bodyMedium,
              color = glass.textSecondary,
            )
          }
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Filled.VerifiedUser, contentDescription = null, tint = NeonGreen, modifier = Modifier.size(16.dp))
            Text(
              "Android Keystore AES-256-GCM authenticated encryption active.",
              style = MaterialTheme.typography.labelSmall,
              color = glass.textMuted,
            )
          }
          val appExternalPath = context.getExternalFilesDir("NebulaProjects")?.absolutePath ?: "Android/data/NebulaProjects"
          Text(
            "Projects Root: $appExternalPath",
            style = MaterialTheme.typography.labelSmall,
            color = glass.secondaryNeon,
          )
          if (workspaceFolderLabel.isNotBlank()) {
            Text(
              "Phone Shared Sync Folder: $workspaceFolderLabel",
              style = MaterialTheme.typography.labelSmall,
              color = NeonGreen,
            )
          }
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onPickWorkspaceFolder) {
              Text(if (workspaceFolderLabel.isBlank()) "Link Phone Folder" else "Change Phone Folder")
            }
            if (workspaceFolderLabel.isNotBlank()) {
              TextButton(onClick = onClearWorkspaceFolder) {
                Text("Unlink")
              }
            }
          }
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
              onClick = {
                File(context.filesDir, "apks").deleteRecursively()
                cacheRefreshTick++
                onShowMessage("Cleared downloaded APK cache")
              },
            ) {
              Text("Clear APK Cache")
            }
            OutlinedButton(onClick = { showAboutDialog = true }) {
              Icon(Icons.Filled.Info, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("About 3.0")
            }
          }
          OutlinedButton(
            onClick = { showClearVaultConfirm = true },
            modifier = Modifier.testTag("clear_vault_button"),
          ) {
            Icon(Icons.Filled.DeleteForever, contentDescription = null, tint = glass.errorColor, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Clear Encrypted Vault", color = glass.errorColor)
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
        Column(modifier = Modifier.height(320.dp).verticalScroll(rememberScrollState())) {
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
        ) { Text("Copy YAML") }
      },
      dismissButton = { TextButton(onClick = { showWorkflowYamlDialog = false }) { Text("Close") } },
    )
  }

  if (showReleaseSigningDialog) {
    var alias by remember { mutableStateOf("nebula-release") }
    var storePw by remember { mutableStateOf("") }
    var keyPw by remember { mutableStateOf("") }
    var ksBase64 by remember { mutableStateOf("") }
    AlertDialog(
      onDismissRequest = { showReleaseSigningDialog = false },
      title = { Text("Release Keystore Signing") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            "Stored encrypted inside Android Keystore vault. Never exposed in logs or plaintext backups.",
            style = MaterialTheme.typography.labelSmall,
            color = glass.textSecondary,
          )
          OutlinedTextField(value = alias, onValueChange = { alias = it }, label = { Text("Key Alias") }, singleLine = true)
          OutlinedTextField(
            value = storePw,
            onValueChange = { storePw = it },
            label = { Text("Keystore Password") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
          )
          OutlinedTextField(
            value = keyPw,
            onValueChange = { keyPw = it },
            label = { Text("Key Password") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
          )
          OutlinedTextField(
            value = ksBase64,
            onValueChange = { ksBase64 = it },
            label = { Text("Optional Keystore Base64") },
            maxLines = 2,
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            onSaveReleaseSigning(ReleaseSigningConfig(alias, storePw, keyPw, ksBase64))
            showReleaseSigningDialog = false
          },
          enabled = alias.isNotBlank() && storePw.isNotBlank(),
        ) { Text("Save") }
      },
      dismissButton = {
        Row {
          if (hasReleaseSigning) {
            TextButton(
              onClick = {
                onClearReleaseSigning()
                showReleaseSigningDialog = false
              },
            ) { Text("Clear", color = glass.errorColor) }
          }
          TextButton(onClick = { showReleaseSigningDialog = false }) { Text("Cancel") }
        }
      },
    )
  }

  if (showAboutDialog) {
    AlertDialog(
      onDismissRequest = { showAboutDialog = false },
      title = { Text("Nebula IDE 3.0") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Version: 3.0 (Android Kotlin & Java Studio)")
          Text("• Smart My Files Project & Source Code Uploader + Gson/JSON Tools")
          Text("• Multi-file Kotlin, Java, XML, Gradle & Asset Editor")
          Text("• Dynamic Android SDK Catalog & Adaptive App Icon Generator")
          Text("• GitHub-Only Cloud APK Builder (Debug & Release)")
          Text("• Smart AI Auto-Discovery, Streaming Coding, Diff Review & Voice Mode")
          Text("• Keystore AES-256-GCM Encrypted Secrets Vault")
        }
      },
      confirmButton = { TextButton(onClick = { showAboutDialog = false }) { Text("Close") } },
    )
  }

  if (showClearVaultConfirm) {
    AlertDialog(
      onDismissRequest = { showClearVaultConfirm = false },
      title = { Text("Clear Encrypted Credentials?") },
      text = { Text("This removes your encrypted GitHub configuration, AI keys, and signing credentials from Keystore vault.") },
      confirmButton = {
        Button(
          onClick = {
            showClearVaultConfirm = false
            onClearVaultSecrets()
          },
        ) { Text("Clear Vault") }
      },
      dismissButton = { TextButton(onClick = { showClearVaultConfirm = false }) { Text("Cancel") } },
    )
  }
}

@Composable
fun ChangeConfigurationDialog(
  draft: ChangeConfigDraft,
  onUpdateDraft: ((ChangeConfigDraft) -> ChangeConfigDraft) -> Unit,
  onFetchRepos: () -> Unit,
  onCreateNewRepo: (String, Boolean) -> Unit,
  onTestConnection: () -> Unit,
  onValidateRepo: () -> Unit,
  onValidateWorkflow: () -> Unit,
  onSaveNewConfiguration: () -> Unit,
  onCancel: () -> Unit,
) {
  val glass = LocalNebulaGlass.current
  var showToken by remember { mutableStateOf(false) }
  var showAdvanced by remember { mutableStateOf(false) }
  var showNewRepoForm by remember { mutableStateOf(false) }
  var createRepoName by remember { mutableStateOf("nebula-cloud-builder") }
  var createRepoPrivate by remember { mutableStateOf(true) }

  AlertDialog(
    onDismissRequest = onCancel,
    title = { Text("CHANGE GITHUB CONFIGURATION") },
    text = {
      Column(
        modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          "Enter your GitHub Token and pick/create a repository or enter owner/repo. Missing build workflow YAML is provisioned automatically.",
          style = MaterialTheme.typography.labelSmall,
          color = glass.textSecondary,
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

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
          OutlinedButton(
            onClick = onFetchRepos,
            enabled = !draft.isFetchingRepos && draft.accessToken.isNotBlank(),
            modifier = Modifier.weight(1f).testTag("load_my_repos_button"),
          ) {
            Text(if (draft.isFetchingRepos) "Loading..." else "Load My Repos", style = MaterialTheme.typography.labelSmall)
          }
          OutlinedButton(
            onClick = { showNewRepoForm = !showNewRepoForm },
            enabled = draft.accessToken.isNotBlank(),
            modifier = Modifier.weight(1f).testTag("toggle_create_repo_button"),
          ) {
            Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text("New Repo", style = MaterialTheme.typography.labelSmall)
          }
        }

        if (showNewRepoForm) {
          Surface(color = glass.cardBg.copy(alpha = 0.7f), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              OutlinedTextField(
                value = createRepoName,
                onValueChange = { createRepoName = it },
                label = { Text("New Repository Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
              )
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Checkbox(checked = createRepoPrivate, onCheckedChange = { createRepoPrivate = it })
                  Text("Private Repository", style = MaterialTheme.typography.labelSmall)
                }
                Button(
                  onClick = {
                    onCreateNewRepo(createRepoName.trim(), createRepoPrivate)
                    showNewRepoForm = false
                  },
                  enabled = !draft.isCreatingRepo && createRepoName.isNotBlank(),
                ) {
                  Text(if (draft.isCreatingRepo) "Creating..." else "Create")
                }
              }
            }
          }
        }

        if (draft.availableRepos.isNotEmpty()) {
          Column(modifier = Modifier.heightIn(max = 120.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            draft.availableRepos.take(15).forEach { repo ->
              Surface(
                color = if (draft.repoName == repo.name) glass.primaryNeon.copy(alpha = 0.16f) else glass.surfaceBg.copy(alpha = 0.7f),
                shape = RoundedCornerShape(8.dp),
                modifier =
                  Modifier.fillMaxWidth().clickable {
                    onUpdateDraft {
                      it.copy(
                        repositoryUri = repo.fullName,
                        owner = repo.owner,
                        repoName = repo.name,
                        branchName = repo.defaultBranch,
                        storageUri = "${repo.htmlUrl}/tree/${repo.defaultBranch}",
                      )
                    }
                  },
              ) {
                Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                  Text(repo.fullName, style = MaterialTheme.typography.labelSmall, color = glass.textPrimary)
                  Text(if (repo.isPrivate) "Private" else "Public", style = MaterialTheme.typography.labelSmall, color = glass.textMuted)
                }
              }
            }
          }
        }

        OutlinedTextField(
          value = draft.repositoryUri,
          onValueChange = { v -> onUpdateDraft { it.copy(repositoryUri = v) } },
          label = { Text("Repository (owner/repo or URL)") },
          placeholder = { Text("owner/repo or https://github.com/owner/repo") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("new_repo_uri_input"),
        )

        if (draft.owner.isNotBlank() && draft.repoName.isNotBlank()) {
          Surface(color = NeonGreen.copy(alpha = 0.12f), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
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
          ) { Text("Test Conn.", style = MaterialTheme.typography.labelSmall) }
          OutlinedButton(
            onClick = onValidateRepo,
            enabled = !draft.isValidatingRepo,
            modifier = Modifier.weight(1f).testTag("validate_repo_button"),
          ) { Text("Validate Repo", style = MaterialTheme.typography.labelSmall) }
          OutlinedButton(
            onClick = onValidateWorkflow,
            enabled = !draft.isValidatingWorkflow,
            modifier = Modifier.weight(1f).testTag("validate_workflow_button"),
          ) { Text("Workflow", style = MaterialTheme.typography.labelSmall) }
        }

        draft.connectionMessage?.let {
          Text(it, style = MaterialTheme.typography.labelSmall, color = if (draft.connectionValid) NeonGreen else glass.errorColor)
        }
        draft.repoMessage?.let {
          Text(it, style = MaterialTheme.typography.labelSmall, color = if (draft.repoValid) NeonGreen else glass.errorColor)
        }
        draft.workflowMessage?.let {
          Text(it, style = MaterialTheme.typography.labelSmall, color = if (draft.workflowValid) NeonGreen else glass.errorColor)
        }
        draft.errorMessage?.let {
          Text(it, style = MaterialTheme.typography.bodyMedium, color = glass.errorColor)
        }
      }
    },
    confirmButton = {
      Button(
        onClick = onSaveNewConfiguration,
        enabled = !draft.isSaving,
        modifier = Modifier.testTag("save_new_config_button"),
      ) { Text(if (draft.isSaving) "Setting Up..." else "Save & Auto-Setup") }
    },
    dismissButton = {
      TextButton(onClick = onCancel, modifier = Modifier.testTag("cancel_change_config_button")) { Text("Cancel") }
    },
  )
}

@Composable
fun FirstLaunchGeminiDialog(
  geminiState: GeminiSetupState,
  onTestAndSave: (String, Boolean) -> Unit,
  onSkip: () -> Unit,
) {
  val glass = LocalNebulaGlass.current
  var keyInput by remember { mutableStateOf("") }
  var showKey by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onSkip,
    icon = { Icon(Icons.Filled.Key, contentDescription = null, tint = glass.secondaryNeon) },
    title = { Text("Configure Optional AI Key") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          "Connect a Gemini, OpenRouter, or OpenAI-compatible API key to auto-discover free coding models. Nebula IDE also works 100% manually without AI.",
          style = MaterialTheme.typography.bodyMedium,
          color = glass.textSecondary,
        )
        OutlinedTextField(
          value = keyInput,
          onValueChange = { keyInput = it },
          label = { Text("API Key") },
          visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
          trailingIcon = {
            IconButton(onClick = { showKey = !showKey }) {
              Icon(if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, contentDescription = "Toggle API key visibility")
            }
          },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("first_launch_gemini_input"),
        )
        geminiState.connectionMessage?.let { msg ->
          Text(msg, style = MaterialTheme.typography.labelSmall, color = if (geminiState.isError) glass.errorColor else NeonGreen)
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onTestAndSave(keyInput, true) },
        enabled = !geminiState.isTesting && keyInput.isNotBlank(),
        modifier = Modifier.testTag("first_launch_save_gemini_button"),
      ) { Text("Save & Discover") }
    },
    dismissButton = {
      TextButton(onClick = onSkip, modifier = Modifier.testTag("first_launch_skip_gemini_button")) {
        Text("Skip (Manual Mode)")
      }
    },
  )
}

@Composable
private fun StatusKeyValueRow(label: String, value: String, isOk: Boolean) {
  val glass = LocalNebulaGlass.current
  val color = if (isOk) NeonGreen else glass.warningColor
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(label, style = MaterialTheme.typography.bodyMedium, color = glass.textSecondary)
    Surface(color = color.copy(alpha = 0.15f), shape = RoundedCornerShape(6.dp)) {
      Text(text = value, style = MaterialTheme.typography.labelSmall, color = color, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
    }
  }
}

@Composable
private fun SettingToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
  val glass = LocalNebulaGlass.current
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(label, style = MaterialTheme.typography.bodyMedium, color = glass.textPrimary)
    Switch(checked = checked, onCheckedChange = onCheckedChange)
  }
}
