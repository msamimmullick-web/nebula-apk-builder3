package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.ideDataStore: DataStore<Preferences> by preferencesDataStore(name = "nebula_ide_prefs")

enum class NeonAccentTheme(val label: String) {
  CYBER_MATRIX("Neon Green & Cyan"),
  COBALT_PULSE("Electric Blue & Cyan"),
  QUANTUM_VIOLET("Cyan & Deep Indigo"),
}

enum class AppThemeMode(val label: String) {
  DARK("Dark IDE"),
  LIGHT("Light Studio"),
  SYSTEM("System"),
}

enum class EditorFontOption(val label: String) {
  JETBRAINS_MONO("JetBrains Mono"),
  SPACE_GROTESK("Space Grotesk"),
  SYSTEM_MONO("System Monospace"),
}

enum class SyntaxThemePreset(val label: String) {
  NEBULA_CYBER("Nebula Cyber"),
  DRACULA_PRO("Dracula Neon"),
  HIGH_CONTRAST("High Contrast"),
}

data class IdePreferences(
  val generalCodingModelId: String = "",
  val buildCodingModelId: String = "",
  val lastWorkingGeminiModelId: String = "",
  val manualModelOverrideId: String = "", // Blank = Automatic
  val cachedGeminiModelsJson: String = "",
  val cachedGeminiModelsTimestampMs: Long = 0L,
  val cachedGeminiKeyHash: String = "",
  val editorFontSizeSp: Int = 13,
  val autoIndentEnabled: Boolean = true,
  val showLineNumbers: Boolean = true,
  val wordWrapEnabled: Boolean = false,
  val tabSize: Int = 4,
  val accentTheme: NeonAccentTheme = NeonAccentTheme.CYBER_MATRIX,
  val glassOpacityPercent: Int = 78,
  val autoPollBuildSeconds: Int = 5,
  val autoDownloadApkOnSuccess: Boolean = false,
  val buildNotificationsEnabled: Boolean = true,
  val firstLaunchGeminiPromptDismissed: Boolean = false,
  val activeProjectId: String = "",
  // Nebula IDE 2.0 Preferences
  val themeMode: AppThemeMode = AppThemeMode.DARK,
  val editorFontOption: EditorFontOption = EditorFontOption.JETBRAINS_MONO,
  val syntaxThemePreset: SyntaxThemePreset = SyntaxThemePreset.NEBULA_CYBER,
  val autoSaveEnabled: Boolean = true,
  val autoSaveIntervalSeconds: Int = 10,
  val codeFoldingEnabled: Boolean = true,
  val aiVoiceEnabled: Boolean = false,
  val aiVoiceName: String = "",
  val aiVoiceSpeed: Float = 1.0f,
  val aiVoiceVolume: Float = 1.0f,
  val aiAssistBuildsEnabled: Boolean = false,
  val customOpenAiBaseUrl: String = "https://api.openai.com/v1",
  val customOpenAiModelHint: String = "",
  val defaultBuildType: String = "debug",
  val onboardingSplashSeen: Boolean = false,
  val externalWorkspaceTreeUri: String = "",
  val externalWorkspaceLabel: String = "",
)

class IdePreferencesRepository(private val context: Context) {

  val preferencesFlow: Flow<IdePreferences> =
    context.ideDataStore.data.map { prefs ->
      val themeName = prefs[KEY_ACCENT_THEME] ?: NeonAccentTheme.CYBER_MATRIX.name
      val theme =
        runCatching { NeonAccentTheme.valueOf(themeName) }.getOrDefault(NeonAccentTheme.CYBER_MATRIX)
      val modeName = prefs[KEY_THEME_MODE] ?: AppThemeMode.DARK.name
      val themeMode =
        runCatching { AppThemeMode.valueOf(modeName) }.getOrDefault(AppThemeMode.DARK)
      val fontName = prefs[KEY_EDITOR_FONT] ?: EditorFontOption.JETBRAINS_MONO.name
      val editorFont =
        runCatching { EditorFontOption.valueOf(fontName) }.getOrDefault(EditorFontOption.JETBRAINS_MONO)
      val syntaxName = prefs[KEY_SYNTAX_THEME] ?: SyntaxThemePreset.NEBULA_CYBER.name
      val syntaxTheme =
        runCatching { SyntaxThemePreset.valueOf(syntaxName) }.getOrDefault(SyntaxThemePreset.NEBULA_CYBER)

      IdePreferences(
        generalCodingModelId = prefs[KEY_GENERAL_MODEL_ID] ?: "",
        buildCodingModelId = prefs[KEY_BUILD_MODEL_ID] ?: "",
        lastWorkingGeminiModelId = prefs[KEY_LAST_WORKING_GEMINI_MODEL] ?: "",
        manualModelOverrideId = prefs[KEY_MANUAL_MODEL_OVERRIDE] ?: "",
        cachedGeminiModelsJson = prefs[KEY_CACHED_GEMINI_MODELS_JSON] ?: "",
        cachedGeminiModelsTimestampMs = prefs[KEY_CACHED_GEMINI_MODELS_TS] ?: 0L,
        cachedGeminiKeyHash = prefs[KEY_CACHED_GEMINI_KEY_HASH] ?: "",
        editorFontSizeSp = prefs[KEY_EDITOR_FONT_SIZE] ?: 13,
        autoIndentEnabled = prefs[KEY_AUTO_INDENT] ?: true,
        showLineNumbers = prefs[KEY_LINE_NUMBERS] ?: true,
        wordWrapEnabled = prefs[KEY_WORD_WRAP] ?: false,
        tabSize = prefs[KEY_TAB_SIZE] ?: 4,
        accentTheme = theme,
        glassOpacityPercent = prefs[KEY_GLASS_OPACITY] ?: 78,
        autoPollBuildSeconds = prefs[KEY_POLL_SECONDS] ?: 5,
        autoDownloadApkOnSuccess = prefs[KEY_AUTO_DOWNLOAD_APK] ?: false,
        buildNotificationsEnabled = prefs[KEY_BUILD_NOTIFICATIONS] ?: true,
        firstLaunchGeminiPromptDismissed = prefs[KEY_FIRST_LAUNCH_DISMISSED] ?: false,
        activeProjectId = prefs[KEY_ACTIVE_PROJECT_ID] ?: "",
        themeMode = themeMode,
        editorFontOption = editorFont,
        syntaxThemePreset = syntaxTheme,
        autoSaveEnabled = prefs[KEY_AUTO_SAVE] ?: true,
        autoSaveIntervalSeconds = prefs[KEY_AUTO_SAVE_INTERVAL] ?: 10,
        codeFoldingEnabled = prefs[KEY_CODE_FOLDING] ?: true,
        aiVoiceEnabled = prefs[KEY_AI_VOICE_ENABLED] ?: false,
        aiVoiceName = prefs[KEY_AI_VOICE_NAME] ?: "",
        aiVoiceSpeed = prefs[KEY_AI_VOICE_SPEED] ?: 1.0f,
        aiVoiceVolume = prefs[KEY_AI_VOICE_VOLUME] ?: 1.0f,
        aiAssistBuildsEnabled = prefs[KEY_AI_ASSIST_BUILDS] ?: false,
        customOpenAiBaseUrl = prefs[KEY_CUSTOM_OPENAI_URL] ?: "https://api.openai.com/v1",
        customOpenAiModelHint = prefs[KEY_CUSTOM_OPENAI_HINT] ?: "",
        defaultBuildType = prefs[KEY_DEFAULT_BUILD_TYPE] ?: "debug",
        onboardingSplashSeen = prefs[KEY_ONBOARDING_SPLASH_SEEN] ?: false,
        externalWorkspaceTreeUri = prefs[KEY_EXTERNAL_WORKSPACE_TREE_URI] ?: "",
        externalWorkspaceLabel = prefs[KEY_EXTERNAL_WORKSPACE_LABEL] ?: "",
      )
    }

  suspend fun setGeneralCodingModel(modelId: String) {
    context.ideDataStore.edit { it[KEY_GENERAL_MODEL_ID] = modelId }
  }

  suspend fun setBuildCodingModel(modelId: String) {
    context.ideDataStore.edit { it[KEY_BUILD_MODEL_ID] = modelId }
  }

  suspend fun setLastWorkingGeminiModel(modelId: String) {
    context.ideDataStore.edit { it[KEY_LAST_WORKING_GEMINI_MODEL] = modelId }
  }

  suspend fun setManualModelOverride(modelId: String) {
    context.ideDataStore.edit { it[KEY_MANUAL_MODEL_OVERRIDE] = modelId }
  }

  suspend fun saveGeminiModelCache(keyHash: String, modelsJson: String, timestampMs: Long) {
    context.ideDataStore.edit {
      it[KEY_CACHED_GEMINI_KEY_HASH] = keyHash
      it[KEY_CACHED_GEMINI_MODELS_JSON] = modelsJson
      it[KEY_CACHED_GEMINI_MODELS_TS] = timestampMs
    }
  }

  suspend fun clearGeminiModelCache() {
    context.ideDataStore.edit {
      it.remove(KEY_CACHED_GEMINI_KEY_HASH)
      it.remove(KEY_CACHED_GEMINI_MODELS_JSON)
      it.remove(KEY_CACHED_GEMINI_MODELS_TS)
    }
  }

  suspend fun setActiveProjectId(projectId: String) {
    context.ideDataStore.edit { it[KEY_ACTIVE_PROJECT_ID] = projectId }
  }

  suspend fun dismissFirstLaunchGeminiPrompt() {
    context.ideDataStore.edit { it[KEY_FIRST_LAUNCH_DISMISSED] = true }
  }

  suspend fun updateEditorSettings(
    fontSizeSp: Int,
    autoIndent: Boolean,
    showLineNumbers: Boolean,
    wordWrap: Boolean,
    tabSize: Int,
    fontOption: EditorFontOption? = null,
    syntaxThemePreset: SyntaxThemePreset? = null,
    autoSaveEnabled: Boolean? = null,
    autoSaveIntervalSeconds: Int? = null,
    codeFoldingEnabled: Boolean? = null,
  ) {
    context.ideDataStore.edit {
      it[KEY_EDITOR_FONT_SIZE] = fontSizeSp.coerceIn(10, 24)
      it[KEY_AUTO_INDENT] = autoIndent
      it[KEY_LINE_NUMBERS] = showLineNumbers
      it[KEY_WORD_WRAP] = wordWrap
      it[KEY_TAB_SIZE] = tabSize.coerceIn(2, 8)
      if (fontOption != null) it[KEY_EDITOR_FONT] = fontOption.name
      if (syntaxThemePreset != null) it[KEY_SYNTAX_THEME] = syntaxThemePreset.name
      if (autoSaveEnabled != null) it[KEY_AUTO_SAVE] = autoSaveEnabled
      if (autoSaveIntervalSeconds != null) {
        it[KEY_AUTO_SAVE_INTERVAL] = autoSaveIntervalSeconds.coerceIn(3, 120)
      }
      if (codeFoldingEnabled != null) it[KEY_CODE_FOLDING] = codeFoldingEnabled
    }
  }

  suspend fun updateThemeSettings(
    accentTheme: NeonAccentTheme,
    glassOpacityPercent: Int,
    themeMode: AppThemeMode? = null,
  ) {
    context.ideDataStore.edit {
      it[KEY_ACCENT_THEME] = accentTheme.name
      it[KEY_GLASS_OPACITY] = glassOpacityPercent.coerceIn(45, 95)
      if (themeMode != null) it[KEY_THEME_MODE] = themeMode.name
    }
  }

  suspend fun updateBuildAndNotificationSettings(
    pollSeconds: Int,
    autoDownloadApk: Boolean,
    notificationsEnabled: Boolean,
    aiAssistBuildsEnabled: Boolean? = null,
    defaultBuildType: String? = null,
  ) {
    context.ideDataStore.edit {
      it[KEY_POLL_SECONDS] = pollSeconds.coerceIn(3, 30)
      it[KEY_AUTO_DOWNLOAD_APK] = autoDownloadApk
      it[KEY_BUILD_NOTIFICATIONS] = notificationsEnabled
      if (aiAssistBuildsEnabled != null) it[KEY_AI_ASSIST_BUILDS] = aiAssistBuildsEnabled
      if (defaultBuildType != null) it[KEY_DEFAULT_BUILD_TYPE] = defaultBuildType
    }
  }

  suspend fun updateVoiceSettings(
    enabled: Boolean,
    voiceName: String,
    speed: Float,
    volume: Float,
  ) {
    context.ideDataStore.edit {
      it[KEY_AI_VOICE_ENABLED] = enabled
      it[KEY_AI_VOICE_NAME] = voiceName
      it[KEY_AI_VOICE_SPEED] = speed.coerceIn(0.5f, 2.0f)
      it[KEY_AI_VOICE_VOLUME] = volume.coerceIn(0.1f, 1.0f)
    }
  }

  suspend fun updateCustomOpenAiEndpoint(baseUrl: String, modelHint: String) {
    context.ideDataStore.edit {
      it[KEY_CUSTOM_OPENAI_URL] = baseUrl.trim().trimEnd('/').ifBlank { "https://api.openai.com/v1" }
      it[KEY_CUSTOM_OPENAI_HINT] = modelHint.trim()
    }
  }

  suspend fun setExternalWorkspaceTree(treeUri: String, label: String) {
    context.ideDataStore.edit {
      it[KEY_EXTERNAL_WORKSPACE_TREE_URI] = treeUri.trim()
      it[KEY_EXTERNAL_WORKSPACE_LABEL] = label.trim()
    }
  }

  companion object {
    const val GEMINI_MODEL_CACHE_TTL_MS = 24L * 60L * 60L * 1000L

    private val KEY_GENERAL_MODEL_ID = stringPreferencesKey("general_coding_model_id")
    private val KEY_BUILD_MODEL_ID = stringPreferencesKey("build_coding_model_id")
    private val KEY_LAST_WORKING_GEMINI_MODEL = stringPreferencesKey("last_working_gemini_model_id")
    private val KEY_MANUAL_MODEL_OVERRIDE = stringPreferencesKey("manual_model_override_id")
    private val KEY_CACHED_GEMINI_MODELS_JSON = stringPreferencesKey("cached_gemini_models_json")
    private val KEY_CACHED_GEMINI_MODELS_TS = longPreferencesKey("cached_gemini_models_timestamp_ms")
    private val KEY_CACHED_GEMINI_KEY_HASH = stringPreferencesKey("cached_gemini_key_hash")
    private val KEY_EDITOR_FONT_SIZE = intPreferencesKey("editor_font_size_sp")
    private val KEY_AUTO_INDENT = booleanPreferencesKey("auto_indent")
    private val KEY_LINE_NUMBERS = booleanPreferencesKey("show_line_numbers")
    private val KEY_WORD_WRAP = booleanPreferencesKey("word_wrap")
    private val KEY_TAB_SIZE = intPreferencesKey("tab_size")
    private val KEY_ACCENT_THEME = stringPreferencesKey("accent_theme")
    private val KEY_GLASS_OPACITY = intPreferencesKey("glass_opacity_percent")
    private val KEY_POLL_SECONDS = intPreferencesKey("auto_poll_build_seconds")
    private val KEY_AUTO_DOWNLOAD_APK = booleanPreferencesKey("auto_download_apk")
    private val KEY_BUILD_NOTIFICATIONS = booleanPreferencesKey("build_notifications")
    private val KEY_FIRST_LAUNCH_DISMISSED = booleanPreferencesKey("first_launch_gemini_dismissed")
    private val KEY_ACTIVE_PROJECT_ID = stringPreferencesKey("active_project_id")
    private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
    private val KEY_EDITOR_FONT = stringPreferencesKey("editor_font_option")
    private val KEY_SYNTAX_THEME = stringPreferencesKey("syntax_theme_preset")
    private val KEY_AUTO_SAVE = booleanPreferencesKey("auto_save_enabled")
    private val KEY_AUTO_SAVE_INTERVAL = intPreferencesKey("auto_save_interval_seconds")
    private val KEY_CODE_FOLDING = booleanPreferencesKey("code_folding_enabled")
    private val KEY_AI_VOICE_ENABLED = booleanPreferencesKey("ai_voice_enabled")
    private val KEY_AI_VOICE_NAME = stringPreferencesKey("ai_voice_name")
    private val KEY_AI_VOICE_SPEED = floatPreferencesKey("ai_voice_speed")
    private val KEY_AI_VOICE_VOLUME = floatPreferencesKey("ai_voice_volume")
    private val KEY_AI_ASSIST_BUILDS = booleanPreferencesKey("ai_assist_builds_enabled")
    private val KEY_CUSTOM_OPENAI_URL = stringPreferencesKey("custom_openai_base_url")
    private val KEY_CUSTOM_OPENAI_HINT = stringPreferencesKey("custom_openai_model_hint")
    private val KEY_DEFAULT_BUILD_TYPE = stringPreferencesKey("default_build_type")
    private val KEY_ONBOARDING_SPLASH_SEEN = booleanPreferencesKey("onboarding_splash_seen")
    private val KEY_EXTERNAL_WORKSPACE_TREE_URI = stringPreferencesKey("external_workspace_tree_uri")
    private val KEY_EXTERNAL_WORKSPACE_LABEL = stringPreferencesKey("external_workspace_label")
  }
}
