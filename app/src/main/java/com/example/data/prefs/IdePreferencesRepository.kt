package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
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

data class IdePreferences(
  val generalCodingModelId: String = "",
  val buildCodingModelId: String = "",
  val editorFontSizeSp: Int = 13,
  val autoIndentEnabled: Boolean = true,
  val showLineNumbers: Boolean = true,
  val wordWrapEnabled: Boolean = false,
  val tabSize: Int = 4,
  val accentTheme: NeonAccentTheme = NeonAccentTheme.CYBER_MATRIX,
  val glassOpacityPercent: Int = 72,
  val autoPollBuildSeconds: Int = 5,
  val autoDownloadApkOnSuccess: Boolean = false,
  val buildNotificationsEnabled: Boolean = true,
  val firstLaunchGeminiPromptDismissed: Boolean = false,
  val activeProjectId: String = "",
)

class IdePreferencesRepository(private val context: Context) {

  val preferencesFlow: Flow<IdePreferences> =
    context.ideDataStore.data.map { prefs ->
      val themeName = prefs[KEY_ACCENT_THEME] ?: NeonAccentTheme.CYBER_MATRIX.name
      val theme =
        runCatching { NeonAccentTheme.valueOf(themeName) }.getOrDefault(NeonAccentTheme.CYBER_MATRIX)
      IdePreferences(
        generalCodingModelId = prefs[KEY_GENERAL_MODEL_ID] ?: "",
        buildCodingModelId = prefs[KEY_BUILD_MODEL_ID] ?: "",
        editorFontSizeSp = prefs[KEY_EDITOR_FONT_SIZE] ?: 13,
        autoIndentEnabled = prefs[KEY_AUTO_INDENT] ?: true,
        showLineNumbers = prefs[KEY_LINE_NUMBERS] ?: true,
        wordWrapEnabled = prefs[KEY_WORD_WRAP] ?: false,
        tabSize = prefs[KEY_TAB_SIZE] ?: 4,
        accentTheme = theme,
        glassOpacityPercent = prefs[KEY_GLASS_OPACITY] ?: 72,
        autoPollBuildSeconds = prefs[KEY_POLL_SECONDS] ?: 5,
        autoDownloadApkOnSuccess = prefs[KEY_AUTO_DOWNLOAD_APK] ?: false,
        buildNotificationsEnabled = prefs[KEY_BUILD_NOTIFICATIONS] ?: true,
        firstLaunchGeminiPromptDismissed = prefs[KEY_FIRST_LAUNCH_DISMISSED] ?: false,
        activeProjectId = prefs[KEY_ACTIVE_PROJECT_ID] ?: "",
      )
    }

  suspend fun setGeneralCodingModel(modelId: String) {
    context.ideDataStore.edit { it[KEY_GENERAL_MODEL_ID] = modelId }
  }

  suspend fun setBuildCodingModel(modelId: String) {
    context.ideDataStore.edit { it[KEY_BUILD_MODEL_ID] = modelId }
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
  ) {
    context.ideDataStore.edit {
      it[KEY_EDITOR_FONT_SIZE] = fontSizeSp.coerceIn(10, 22)
      it[KEY_AUTO_INDENT] = autoIndent
      it[KEY_LINE_NUMBERS] = showLineNumbers
      it[KEY_WORD_WRAP] = wordWrap
      it[KEY_TAB_SIZE] = tabSize.coerceIn(2, 8)
    }
  }

  suspend fun updateThemeSettings(accentTheme: NeonAccentTheme, glassOpacityPercent: Int) {
    context.ideDataStore.edit {
      it[KEY_ACCENT_THEME] = accentTheme.name
      it[KEY_GLASS_OPACITY] = glassOpacityPercent.coerceIn(40, 95)
    }
  }

  suspend fun updateBuildAndNotificationSettings(
    pollSeconds: Int,
    autoDownloadApk: Boolean,
    notificationsEnabled: Boolean,
  ) {
    context.ideDataStore.edit {
      it[KEY_POLL_SECONDS] = pollSeconds.coerceIn(3, 30)
      it[KEY_AUTO_DOWNLOAD_APK] = autoDownloadApk
      it[KEY_BUILD_NOTIFICATIONS] = notificationsEnabled
    }
  }

  companion object {
    private val KEY_GENERAL_MODEL_ID = stringPreferencesKey("general_coding_model_id")
    private val KEY_BUILD_MODEL_ID = stringPreferencesKey("build_coding_model_id")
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
  }
}
