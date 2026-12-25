package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.db.BuildPresetEntity
import com.example.project.AndroidSdkPlatform
import com.example.project.GeneratedIconResources
import com.example.project.LauncherIconGenerator
import com.example.project.ProgrammingLanguage
import com.example.project.ProjectCreationConfig
import com.example.project.ProjectFile
import com.example.project.ProjectMode
import com.example.project.ProjectTemplate
import com.example.project.SdkCatalogRepository
import com.example.ui.theme.LocalNebulaGlass
import com.example.ui.theme.NeonGreen
import com.example.viewmodel.AiProjectDraftState
import com.example.viewmodel.SdkCatalogState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun CreateProjectDialog(
  sdkCatalogState: SdkCatalogState,
  presets: List<BuildPresetEntity>,
  onRefreshSdkCatalog: () -> Unit,
  onDismiss: () -> Unit,
  onCreateConfiguredProject: (ProjectCreationConfig, GeneratedIconResources?) -> Unit,
  hasAiKey: Boolean = false,
  aiProjectDraftState: AiProjectDraftState = AiProjectDraftState(),
  workspaceFolderLabel: String = "",
  onPickWorkspaceFolder: () -> Unit = {},
  onGenerateAiBlueprint: (idea: String, language: ProgrammingLanguage, minSdk: Int, compileSdk: Int, targetSdk: Int) -> Unit = { _, _, _, _, _ -> },
  onClearAiBlueprint: () -> Unit = {},
) {
  val context = LocalContext.current
  val glass = LocalNebulaGlass.current

  var name by remember { mutableStateOf("MyNebulaApp") }
  var packageName by remember { mutableStateOf("com.nebula.myapp") }
  var applicationId by remember { mutableStateOf("com.nebula.myapp") }
  var appIdManuallyEdited by remember { mutableStateOf(false) }
  var projectLocation by remember { mutableStateOf("internal/nebula_projects") }
  var language by remember { mutableStateOf(ProgrammingLanguage.KOTLIN) }
  var template by remember { mutableStateOf(ProjectTemplate.KOTLIN_APP) }
  var mode by remember { mutableStateOf(ProjectMode.FULL_PROJECT) }

  var minSdk by remember { mutableIntStateOf(24) }
  var compileSdk by remember { mutableIntStateOf(36) }
  var targetSdk by remember { mutableIntStateOf(36) }
  var useCustomCompileSdk by remember { mutableStateOf(false) }
  var customCompileSdkText by remember { mutableStateOf("36") }
  var useCustomTargetSdk by remember { mutableStateOf(false) }
  var customTargetSdkText by remember { mutableStateOf("36") }
  var sdkSelectorTarget by remember { mutableStateOf<String?>(null) } // "min" | "compile" | "target"
  var sdkSearchQuery by remember { mutableStateOf("") }

  var aiIdeaPrompt by remember { mutableStateOf("") }
  var aiGeneratedFiles by remember { mutableStateOf<List<ProjectFile>>(emptyList()) }

  var gradleVersion by remember { mutableStateOf("8.11.1") }
  var agpVersion by remember { mutableStateOf("8.8.2") }
  var javaVersion by remember { mutableStateOf("17") }
  var kotlinVersion by remember { mutableStateOf("2.1.10") }
  var buildConfig by remember { mutableStateOf("debug") }
  var versionName by remember { mutableStateOf("1.0.0") }
  var versionCodeText by remember { mutableStateOf("1") }
  var description by remember { mutableStateOf("Android application crafted in Nebula IDE 2.0") }
  var includeInternetPermission by remember { mutableStateOf(true) }
  var allowCleartextTraffic by remember { mutableStateOf(false) }
  var showToolchainSection by remember { mutableStateOf(false) }

  LaunchedEffect(aiProjectDraftState.blueprint) {
    val bp = aiProjectDraftState.blueprint ?: return@LaunchedEffect
    name = bp.name
    packageName = bp.packageName
    if (!appIdManuallyEdited) applicationId = bp.applicationId
    language = bp.language
    template = bp.template
    description = bp.description
    minSdk = bp.minSdk
    compileSdk = bp.compileSdk
    customCompileSdkText = bp.compileSdk.toString()
    targetSdk = bp.targetSdk
    customTargetSdkText = bp.targetSdk.toString()
    aiGeneratedFiles = bp.initialFiles
  }

  // App Icon Upload & Generator State
  val scope = rememberCoroutineScope()
  var rawIconBytes by remember { mutableStateOf<ByteArray?>(null) }
  var iconBgHex by remember { mutableStateOf("#0A0F1D") }
  var iconZoom by remember { mutableFloatStateOf(1.0f) }
  var iconLoadError by remember { mutableStateOf<String?>(null) }

  val generatedIcon by
    produceState<GeneratedIconResources?>(initialValue = null, rawIconBytes, iconBgHex, iconZoom) {
      value =
        rawIconBytes?.let { bytes ->
          withContext(Dispatchers.Default) {
            LauncherIconGenerator.generateFromPngBytes(
              imageBytes = bytes,
              backgroundColorHex = iconBgHex,
              zoomFactor = iconZoom,
            )
          }
        }
    }

  val iconPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
      uri?.let { picked ->
        scope.launch {
          val bytes =
            withContext(Dispatchers.IO) {
              runCatching { context.contentResolver.openInputStream(picked)?.use { it.readBytes() } }.getOrNull()
            }
          if (bytes != null && bytes.isNotEmpty()) {
            iconLoadError = null
            rawIconBytes = bytes
          } else {
            iconLoadError = "Could not read selected image."
          }
        }
      }
    }

  val resolvedCompileSdk =
    if (useCustomCompileSdk) (customCompileSdkText.toIntOrNull() ?: compileSdk) else compileSdk
  val resolvedTargetSdk =
    if (useCustomTargetSdk) (customTargetSdkText.toIntOrNull() ?: targetSdk) else targetSdk
  val sdkWarnings =
    remember(minSdk, resolvedCompileSdk, resolvedTargetSdk) {
      SdkCatalogRepository.validateSdkCombination(minSdk, resolvedCompileSdk, resolvedTargetSdk)
    }
  val hasSdkBlockingError = sdkWarnings.any { it.isError }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Column {
        Text("Create Android Project", style = MaterialTheme.typography.titleLarge)
        Text(
          "AI Architect, custom Compile SDK, folder sync & templates",
          style = MaterialTheme.typography.labelSmall,
          color = glass.textSecondary,
        )
      }
    },
    text = {
      Column(
        modifier = Modifier.heightIn(max = 540.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        // AI Smart Project Architect Card
        Surface(
          color = (if (hasAiKey) glass.secondaryNeon else glass.cardBg).copy(alpha = if (hasAiKey) 0.12f else 0.72f),
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth().border(1.dp, glass.secondaryNeon.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
        ) {
          Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = glass.primaryNeon, modifier = Modifier.size(16.dp))
              Text("AI Smart Project Architect", style = MaterialTheme.typography.titleMedium, color = glass.textPrimary)
            }
            Text(
              if (hasAiKey) "Describe what app to build and AI will configure settings and write working starter files."
              else "Connect an AI key in AI Studio to auto-scaffold apps from your description.",
              style = MaterialTheme.typography.labelSmall,
              color = glass.textSecondary,
            )
            OutlinedTextField(
              value = aiIdeaPrompt,
              onValueChange = { aiIdeaPrompt = it },
              label = { Text("Describe your app idea (optional)") },
              placeholder = { Text("e.g. Offline expense tracker with dark cards and summary") },
              maxLines = 2,
              modifier = Modifier.fillMaxWidth().testTag("ai_project_idea_input"),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
              Button(
                onClick = {
                  onGenerateAiBlueprint(aiIdeaPrompt, language, minSdk, resolvedCompileSdk, resolvedTargetSdk)
                },
                enabled = hasAiKey && aiIdeaPrompt.isNotBlank() && !aiProjectDraftState.isGenerating,
                modifier = Modifier.testTag("ai_generate_blueprint_button"),
              ) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (aiProjectDraftState.isGenerating) "Building Blueprint..." else "Auto-Build with AI")
              }
              if (aiGeneratedFiles.isNotEmpty()) {
                TextButton(
                  onClick = {
                    aiGeneratedFiles = emptyList()
                    onClearAiBlueprint()
                  },
                ) {
                  Text("Clear (${aiGeneratedFiles.size} files)")
                }
              }
            }
            if (aiProjectDraftState.isGenerating) {
              LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = glass.primaryNeon)
            }
            if (aiProjectDraftState.statusMessage.isNotBlank()) {
              Text(aiProjectDraftState.statusMessage, style = MaterialTheme.typography.labelSmall, color = NeonGreen)
            }
            aiProjectDraftState.errorMessage?.let { err ->
              Text(err, style = MaterialTheme.typography.labelSmall, color = glass.errorColor)
            }
          }
        }
        // Optional Quick Build Preset Loader
        if (presets.isNotEmpty()) {
          Text("Quick Build Presets", style = MaterialTheme.typography.labelMedium, color = glass.secondaryNeon)
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            presets.forEach { preset ->
              FilterChip(
                selected = gradleVersion == preset.gradleVersion && compileSdk == preset.compileSdk && buildConfig == preset.buildType,
                onClick = {
                  minSdk = preset.minSdk
                  compileSdk = preset.compileSdk
                  customCompileSdkText = preset.compileSdk.toString()
                  targetSdk = preset.targetSdk
                  customTargetSdkText = preset.targetSdk.toString()
                  gradleVersion = preset.gradleVersion
                  agpVersion = preset.agpVersion
                  javaVersion = preset.javaVersion
                  kotlinVersion = preset.kotlinVersion
                  buildConfig = preset.buildType
                },
                label = { Text(preset.name, style = MaterialTheme.typography.labelSmall) },
              )
            }
          }
        }

        // Core Identity Fields
        OutlinedTextField(
          value = name,
          onValueChange = { next ->
            name = next
            val sanitized = next.lowercase().replace(Regex("[^a-z0-9]"), "")
            if (sanitized.isNotBlank()) {
              packageName = "com.nebula.$sanitized"
              if (!appIdManuallyEdited) {
                applicationId = packageName
              }
            }
          },
          label = { Text("Project Name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("create_project_name_input"),
        )
        OutlinedTextField(
          value = packageName,
          onValueChange = { next ->
            packageName = next
            if (!appIdManuallyEdited) applicationId = next
          },
          label = { Text("Package Name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("create_project_pkg_input"),
        )
        OutlinedTextField(
          value = applicationId,
          onValueChange = {
            appIdManuallyEdited = true
            applicationId = it
          },
          label = { Text("Application ID") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("create_project_appid_input"),
        )
        val folderPreview =
          name.trim().replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_', '.').ifBlank { "NebulaProject" }
        Surface(
          color = glass.surfaceBg.copy(alpha = 0.65f),
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = glass.secondaryNeon, modifier = Modifier.size(16.dp))
              Column {
                Text(
                  "Dedicated Folder: NebulaProjects/$folderPreview",
                  style = MaterialTheme.typography.labelSmall,
                  color = glass.textPrimary,
                )
                if (workspaceFolderLabel.isNotBlank()) {
                  Text(
                    "Phone Sync Root: $workspaceFolderLabel/$folderPreview",
                    style = MaterialTheme.typography.labelSmall,
                    color = NeonGreen,
                  )
                }
              }
            }
            TextButton(onClick = onPickWorkspaceFolder) {
              Text("Pick Folder", style = MaterialTheme.typography.labelSmall)
            }
          }
        }

        // Language & Mode
        Text("Programming Language", style = MaterialTheme.typography.labelMedium, color = glass.secondaryNeon)
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          ProgrammingLanguage.entries.forEach { lang ->
            FilterChip(
              selected = language == lang,
              onClick = {
                language = lang
                if (lang == ProgrammingLanguage.JAVA && template == ProjectTemplate.KOTLIN_APP) {
                  template = ProjectTemplate.JAVA_APP
                } else if (lang == ProgrammingLanguage.KOTLIN && template == ProjectTemplate.JAVA_APP) {
                  template = ProjectTemplate.KOTLIN_APP
                }
              },
              label = { Text(lang.label) },
              modifier = Modifier.testTag("lang_chip_${lang.name}"),
            )
          }
        }

        Text("Workspace Mode", style = MaterialTheme.typography.labelMedium, color = glass.secondaryNeon)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          ProjectMode.entries.forEach { m ->
            FilterChip(
              selected = mode == m,
              onClick = { mode = m },
              label = { Text(m.label) },
              modifier = Modifier.testTag("mode_chip_${m.name}"),
            )
          }
        }

        // Templates
        Text("Project Template", style = MaterialTheme.typography.labelMedium, color = glass.secondaryNeon)
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          ProjectTemplate.entries.forEach { tpl ->
            FilterChip(
              selected = template == tpl,
              onClick = {
                template = tpl
                if (tpl == ProjectTemplate.WEBVIEW_APP || tpl == ProjectTemplate.API_CLIENT) {
                  includeInternetPermission = true
                }
              },
              label = { Text(tpl.label) },
              modifier = Modifier.testTag("template_chip_${tpl.name}"),
            )
          }
        }
        Text(
          template.subtitle,
          style = MaterialTheme.typography.labelSmall,
          color = glass.textMuted,
        )

        // Internet & Network Permissions Section
        Surface(
          color = glass.cardBg.copy(alpha = 0.7f),
          shape = RoundedCornerShape(12.dp),
          modifier =
            Modifier
              .fillMaxWidth()
              .border(
                1.dp,
                if (includeInternetPermission) glass.primaryNeon.copy(alpha = 0.35f)
                else glass.textMuted.copy(alpha = 0.2f),
                RoundedCornerShape(12.dp),
              ),
        ) {
          Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(
                Icons.Filled.Language,
                contentDescription = null,
                tint = if (includeInternetPermission) glass.primaryNeon else glass.textMuted,
                modifier = Modifier.size(16.dp),
              )
              Text("Internet & Network Permissions", style = MaterialTheme.typography.titleMedium, color = glass.textPrimary)
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("Include Internet Permission", style = MaterialTheme.typography.bodyMedium, color = glass.textPrimary)
                Text(
                  "Adds INTERNET & ACCESS_NETWORK_STATE to AndroidManifest.xml (auto-added for WebView/HTTP).",
                  style = MaterialTheme.typography.labelSmall,
                  color = glass.textMuted,
                )
              }
              Switch(
                checked = includeInternetPermission,
                onCheckedChange = { includeInternetPermission = it },
                modifier = Modifier.testTag("create_project_internet_perm_switch"),
              )
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("Allow HTTP (Cleartext) URLs", style = MaterialTheme.typography.bodyMedium, color = glass.textPrimary)
                Text(
                  "Enables http:// endpoints & local servers in WebView/API requests.",
                  style = MaterialTheme.typography.labelSmall,
                  color = glass.textMuted,
                )
              }
              Switch(
                checked = allowCleartextTraffic,
                onCheckedChange = { allowCleartextTraffic = it },
                modifier = Modifier.testTag("create_project_cleartext_switch"),
              )
            }
          }
        }

        // Android SDK Selection Section
        Surface(
          color = glass.cardBg.copy(alpha = 0.7f),
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("Android SDK Selection", style = MaterialTheme.typography.titleMedium, color = glass.textPrimary)
                Text(
                  sdkCatalogState.lastUpdatedNotice,
                  style = MaterialTheme.typography.labelSmall,
                  color = glass.textMuted,
                )
              }
              IconButton(
                onClick = onRefreshSdkCatalog,
                enabled = !sdkCatalogState.isRefreshing,
                modifier = Modifier.testTag("refresh_sdk_catalog_button"),
              ) {
                Icon(Icons.Filled.Refresh, contentDescription = "Sync Android SDK catalog", tint = glass.secondaryNeon)
              }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
              OutlinedButton(
                onClick = { sdkSelectorTarget = if (sdkSelectorTarget == "min") null else "min" },
                modifier = Modifier.weight(1f).testTag("select_min_sdk_button"),
              ) {
                Text("Min: $minSdk", style = MaterialTheme.typography.labelSmall)
              }
              OutlinedButton(
                onClick = {
                  if (!useCustomCompileSdk) {
                    sdkSelectorTarget = if (sdkSelectorTarget == "compile") null else "compile"
                  }
                },
                enabled = !useCustomCompileSdk,
                modifier = Modifier.weight(1f).testTag("select_compile_sdk_button"),
              ) {
                Text("Compile: $resolvedCompileSdk", style = MaterialTheme.typography.labelSmall)
              }
              OutlinedButton(
                onClick = {
                  if (!useCustomTargetSdk) {
                    sdkSelectorTarget = if (sdkSelectorTarget == "target") null else "target"
                  }
                },
                enabled = !useCustomTargetSdk,
                modifier = Modifier.weight(1f).testTag("select_target_sdk_button"),
              ) {
                Text("Target: $resolvedTargetSdk", style = MaterialTheme.typography.labelSmall)
              }
            }

            // Quick Compile SDK Stepper (- / +)
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text("Compile SDK Level ($resolvedCompileSdk)", style = MaterialTheme.typography.labelMedium, color = glass.secondaryNeon)
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(
                  onClick = {
                    val next = (resolvedCompileSdk - 1).coerceAtLeast(21)
                    compileSdk = next
                    customCompileSdkText = next.toString()
                  },
                  modifier = Modifier.testTag("decrease_compile_sdk_button"),
                ) {
                  Icon(Icons.Filled.Remove, contentDescription = "Decrease Compile SDK", modifier = Modifier.size(16.dp))
                }
                OutlinedButton(
                  onClick = {
                    val next = (resolvedCompileSdk + 1).coerceAtMost(45)
                    compileSdk = next
                    customCompileSdkText = next.toString()
                  },
                  modifier = Modifier.testTag("increase_compile_sdk_button"),
                ) {
                  Icon(Icons.Filled.Add, contentDescription = "Increase Compile SDK", modifier = Modifier.size(16.dp))
                }
              }
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text("Custom Compile SDK", style = MaterialTheme.typography.bodyMedium, color = glass.textPrimary)
              Switch(
                checked = useCustomCompileSdk,
                onCheckedChange = { useCustomCompileSdk = it },
                modifier = Modifier.testTag("custom_compile_sdk_switch"),
              )
            }

            if (useCustomCompileSdk) {
              OutlinedTextField(
                value = customCompileSdkText,
                onValueChange = { customCompileSdkText = it.filter { c -> c.isDigit() } },
                label = { Text("Custom Compile API Level (21–38+)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("custom_compile_sdk_input"),
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text("Custom Target SDK", style = MaterialTheme.typography.bodyMedium, color = glass.textPrimary)
              Switch(
                checked = useCustomTargetSdk,
                onCheckedChange = { useCustomTargetSdk = it },
                modifier = Modifier.testTag("custom_target_sdk_switch"),
              )
            }

            if (useCustomTargetSdk) {
              OutlinedTextField(
                value = customTargetSdkText,
                onValueChange = { customTargetSdkText = it.filter { c -> c.isDigit() } },
                label = { Text("Custom Target API Level (21–38+)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("custom_target_sdk_input"),
              )
            }

            // Searchable SDK Platform Dropdown
            if (sdkSelectorTarget != null) {
              OutlinedTextField(
                value = sdkSearchQuery,
                onValueChange = { sdkSearchQuery = it },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                label = { Text("Search SDK (API or Android version)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("sdk_search_input"),
              )
              val filteredSdks =
                remember(sdkCatalogState.platforms, sdkSearchQuery) {
                  val q = sdkSearchQuery.trim()
                  if (q.isBlank()) sdkCatalogState.platforms
                  else {
                    sdkCatalogState.platforms.filter {
                      it.apiLevel.toString().contains(q) ||
                        it.versionName.contains(q, ignoreCase = true) ||
                        it.codename.contains(q, ignoreCase = true)
                    }
                  }
                }
              Column(
                modifier =
                  Modifier
                    .fillMaxWidth()
                    .heightIn(max = 180.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                filteredSdks.forEach { sdk ->
                  SdkOptionRow(
                    sdk = sdk,
                    isSelected =
                      when (sdkSelectorTarget) {
                        "min" -> minSdk == sdk.apiLevel
                        "compile" -> compileSdk == sdk.apiLevel
                        else -> targetSdk == sdk.apiLevel
                      },
                    onSelect = {
                      when (sdkSelectorTarget) {
                        "min" -> minSdk = sdk.apiLevel
                        "compile" -> {
                          compileSdk = sdk.apiLevel
                          customCompileSdkText = sdk.apiLevel.toString()
                        }
                        else -> {
                          targetSdk = sdk.apiLevel
                          customTargetSdkText = sdk.apiLevel.toString()
                        }
                      }
                      sdkSelectorTarget = null
                    },
                  )
                }
              }
            }

            // Compatibility Warnings & Dynamic Actions Install Info
            sdkWarnings.forEach { warn ->
              val color = if (warn.isError) glass.errorColor else glass.warningColor
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Icon(
                  if (warn.isError) Icons.Filled.WarningAmber else Icons.Filled.Info,
                  contentDescription = null,
                  tint = color,
                  modifier = Modifier.size(16.dp),
                )
                Text(warn.message, style = MaterialTheme.typography.labelSmall, color = color)
              }
            }
          }
        }

        // App Icon Upload & Adaptive Generator Section
        Surface(
          color = glass.cardBg.copy(alpha = 0.7f),
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("App Icon & Adaptive Mipmaps", style = MaterialTheme.typography.titleMedium, color = glass.textPrimary)
                Text(
                  if (generatedIcon != null) "Generated mdpi..xxxhdpi + adaptive + round"
                  else "Optional: Upload PNG icon during creation",
                  style = MaterialTheme.typography.labelSmall,
                  color = if (generatedIcon != null) glass.primaryNeon else glass.textMuted,
                )
              }
              OutlinedButton(
                onClick = {
                  iconPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                modifier = Modifier.testTag("upload_project_icon_button"),
              ) {
                Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (rawIconBytes == null) "Upload Image" else "Change")
              }
            }
            iconLoadError?.let { err ->
              Text(err, style = MaterialTheme.typography.labelSmall, color = glass.errorColor)
            }

            generatedIcon?.let { iconPreview ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                  Image(
                    bitmap = iconPreview.previewBitmap.asImageBitmap(),
                    contentDescription = "Square launcher icon preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)),
                  )
                  Text("Adaptive", style = MaterialTheme.typography.labelSmall, color = glass.textMuted)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                  Image(
                    bitmap = iconPreview.previewBitmap.asImageBitmap(),
                    contentDescription = "Round launcher icon preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(56.dp).clip(CircleShape),
                  )
                  Text("Round", style = MaterialTheme.typography.labelSmall, color = glass.textMuted)
                }
                Column(modifier = Modifier.weight(1f)) {
                  Text("Crop / Zoom: ${(iconZoom * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                  Slider(
                    value = iconZoom,
                    onValueChange = { iconZoom = it },
                    valueRange = 0.7f..1.6f,
                  )
                }
              }

              val bgChoices = listOf("#0A0F1D", "#0D2137", "#1E1B4B", "#064E3B", "#18181B", "#FFFFFF")
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("BG:", style = MaterialTheme.typography.labelSmall, color = glass.textSecondary)
                bgChoices.forEach { hex ->
                  val swatch = Color(android.graphics.Color.parseColor(hex))
                  Box(
                    modifier =
                      Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(swatch)
                        .border(
                          width = if (iconBgHex == hex) 2.dp else 1.dp,
                          color = if (iconBgHex == hex) glass.primaryNeon else glass.textMuted,
                          shape = CircleShape,
                        )
                        .clickable { iconBgHex = hex },
                  )
                }
              }
            }
          }
        }

        // Collapsible Advanced Toolchain (Gradle, AGP, Java, Kotlin, Build Variant, Version)
        Row(
          modifier =
            Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(8.dp))
              .clickable { showToolchainSection = !showToolchainSection }
              .padding(vertical = 4.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            "Toolchain, Versions & Build Settings",
            style = MaterialTheme.typography.labelMedium,
            color = glass.secondaryNeon,
          )
          Icon(
            if (showToolchainSection) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
            contentDescription = "Toggle toolchain settings",
            tint = glass.secondaryNeon,
          )
        }

        if (showToolchainSection) {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
              value = gradleVersion,
              onValueChange = { gradleVersion = it },
              label = { Text("Gradle") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
              value = agpVersion,
              onValueChange = { agpVersion = it },
              label = { Text("AGP") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
          }
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
              value = javaVersion,
              onValueChange = { javaVersion = it },
              label = { Text("Java") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
              value = kotlinVersion,
              onValueChange = { kotlinVersion = it },
              label = { Text("Kotlin") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
          }
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
              value = versionName,
              onValueChange = { versionName = it },
              label = { Text("Version Name") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
              value = versionCodeText,
              onValueChange = { versionCodeText = it.filter { c -> c.isDigit() } },
              label = { Text("Version Code") },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
          }
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("debug", "release").forEach { variant ->
              FilterChip(
                selected = buildConfig == variant,
                onClick = { buildConfig = variant },
                label = { Text("Build: ${variant.uppercase()}") },
              )
            }
          }
          OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            label = { Text("App Description") },
            maxLines = 2,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onCreateConfiguredProject(
            ProjectCreationConfig(
              name = name.ifBlank { "NebulaApp" },
              packageName = packageName.ifBlank { "com.nebula.app" },
              applicationId = applicationId.ifBlank { packageName.ifBlank { "com.nebula.app" } },
              projectLocation = projectLocation.ifBlank { "internal/nebula_projects" },
              mode = mode,
              language = language,
              template = template,
              minSdk = minSdk,
              compileSdk = resolvedCompileSdk,
              targetSdk = resolvedTargetSdk,
              gradleVersion = gradleVersion.ifBlank { "8.11.1" },
              agpVersion = agpVersion.ifBlank { "8.8.2" },
              javaVersion = javaVersion.ifBlank { "17" },
              kotlinVersion = kotlinVersion.ifBlank { "2.1.10" },
              buildConfiguration = buildConfig,
              versionName = versionName.ifBlank { "1.0.0" },
              versionCode = versionCodeText.toIntOrNull()?.coerceAtLeast(1) ?: 1,
              description = description,
              includeInternetPermission = includeInternetPermission,
              allowCleartextTraffic = allowCleartextTraffic,
              initialFiles = aiGeneratedFiles,
            ),
            generatedIcon,
          )
        },
        enabled = !hasSdkBlockingError && name.isNotBlank() && packageName.isNotBlank(),
        colors = ButtonDefaults.buttonColors(containerColor = glass.primaryNeon, contentColor = glass.onPrimaryAction),
        modifier = Modifier.testTag("confirm_create_project_button"),
      ) {
        Text("Create Project", fontWeight = FontWeight.Bold)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

@Composable
private fun SdkOptionRow(
  sdk: AndroidSdkPlatform,
  isSelected: Boolean,
  onSelect: () -> Unit,
) {
  val glass = LocalNebulaGlass.current
  Surface(
    color = if (isSelected) glass.primaryNeon.copy(alpha = 0.16f) else glass.surfaceBg.copy(alpha = 0.7f),
    shape = RoundedCornerShape(8.dp),
    modifier = Modifier.fillMaxWidth().clickable(onClick = onSelect),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
          Text(
            "API ${sdk.apiLevel} • Android ${sdk.versionName}",
            style = MaterialTheme.typography.labelMedium,
            color = glass.textPrimary,
            fontWeight = FontWeight.SemiBold,
          )
          if (sdk.isRecommended) {
            Surface(color = glass.primaryNeon.copy(alpha = 0.18f), shape = RoundedCornerShape(4.dp)) {
              Text(
                "Recommended",
                style = MaterialTheme.typography.labelSmall,
                color = glass.primaryNeon,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
              )
            }
          }
        }
        Text(
          "${sdk.codename} • ${sdk.statusLabel}",
          style = MaterialTheme.typography.labelSmall,
          color = glass.textMuted,
        )
      }
      if (isSelected) {
        Icon(Icons.Filled.CheckCircle, contentDescription = "Selected SDK", tint = glass.primaryNeon, modifier = Modifier.size(18.dp))
      }
    }
  }
}
