package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.prefs.AppThemeMode
import com.example.data.prefs.NeonAccentTheme

data class NebulaGlassTokens(
  val isDark: Boolean = true,
  val primaryNeon: Color = NeonGreen,
  val secondaryNeon: Color = CyberCyan,
  val tertiaryNeon: Color = ElectricBlue,
  val canvasBg: Color = ObsidianBg,
  val surfaceBg: Color = DeepSpaceSurface,
  val cardBg: Color = GlassCardBase,
  val textPrimary: Color = TextPrimary,
  val textSecondary: Color = TextSecondary,
  val textMuted: Color = TextMuted,
  val errorColor: Color = CoralError,
  val warningColor: Color = AmberWarning,
  val onPrimaryAction: Color = ObsidianBg,
  val glassAlpha: Float = 0.78f,
)

val LocalNebulaGlass = staticCompositionLocalOf { NebulaGlassTokens() }

private val NebulaShapes =
  Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
  )

@Composable
fun NebulaIdeTheme(
  accentTheme: NeonAccentTheme = NeonAccentTheme.CYBER_MATRIX,
  glassOpacityPercent: Int = 78,
  themeMode: AppThemeMode = AppThemeMode.DARK,
  content: @Composable () -> Unit,
) {
  val systemDark = isSystemInDarkTheme()
  val isDark =
    when (themeMode) {
      AppThemeMode.DARK -> true
      AppThemeMode.LIGHT -> false
      AppThemeMode.SYSTEM -> systemDark
    }
  val resolvedAlpha = (glassOpacityPercent / 100f).coerceIn(0.45f, 0.96f)

  val tokens =
    if (isDark) {
      when (accentTheme) {
        NeonAccentTheme.CYBER_MATRIX ->
          NebulaGlassTokens(
            isDark = true,
            primaryNeon = NeonGreen,
            secondaryNeon = CyberCyan,
            tertiaryNeon = ElectricBlue,
            glassAlpha = resolvedAlpha,
          )
        NeonAccentTheme.COBALT_PULSE ->
          NebulaGlassTokens(
            isDark = true,
            primaryNeon = CyberCyan,
            secondaryNeon = ElectricBlue,
            tertiaryNeon = NeonGreen,
            glassAlpha = resolvedAlpha,
          )
        NeonAccentTheme.QUANTUM_VIOLET ->
          NebulaGlassTokens(
            isDark = true,
            primaryNeon = CyberCyan,
            secondaryNeon = QuantumViolet,
            tertiaryNeon = NeonGreen,
            glassAlpha = resolvedAlpha,
          )
      }
    } else {
      when (accentTheme) {
        NeonAccentTheme.CYBER_MATRIX ->
          NebulaGlassTokens(
            isDark = false,
            primaryNeon = LightAccentGreen,
            secondaryNeon = LightAccentCyan,
            tertiaryNeon = LightAccentBlue,
            canvasBg = LightCanvasBg,
            surfaceBg = LightSurface,
            cardBg = LightCardBase,
            textPrimary = LightTextPrimary,
            textSecondary = LightTextSecondary,
            textMuted = LightTextMuted,
            errorColor = LightCoralError,
            warningColor = LightAmberWarning,
            onPrimaryAction = Color.White,
            glassAlpha = resolvedAlpha.coerceAtLeast(0.84f),
          )
        NeonAccentTheme.COBALT_PULSE ->
          NebulaGlassTokens(
            isDark = false,
            primaryNeon = LightAccentBlue,
            secondaryNeon = LightAccentCyan,
            tertiaryNeon = LightAccentGreen,
            canvasBg = LightCanvasBg,
            surfaceBg = LightSurface,
            cardBg = LightCardBase,
            textPrimary = LightTextPrimary,
            textSecondary = LightTextSecondary,
            textMuted = LightTextMuted,
            errorColor = LightCoralError,
            warningColor = LightAmberWarning,
            onPrimaryAction = Color.White,
            glassAlpha = resolvedAlpha.coerceAtLeast(0.84f),
          )
        NeonAccentTheme.QUANTUM_VIOLET ->
          NebulaGlassTokens(
            isDark = false,
            primaryNeon = LightAccentViolet,
            secondaryNeon = LightAccentCyan,
            tertiaryNeon = LightAccentBlue,
            canvasBg = LightCanvasBg,
            surfaceBg = LightSurface,
            cardBg = LightCardBase,
            textPrimary = LightTextPrimary,
            textSecondary = LightTextSecondary,
            textMuted = LightTextMuted,
            errorColor = LightCoralError,
            warningColor = LightAmberWarning,
            onPrimaryAction = Color.White,
            glassAlpha = resolvedAlpha.coerceAtLeast(0.84f),
          )
      }
    }

  val colorScheme =
    if (isDark) {
      darkColorScheme(
        primary = tokens.primaryNeon,
        onPrimary = ObsidianBg,
        secondary = tokens.secondaryNeon,
        onSecondary = ObsidianBg,
        tertiary = tokens.tertiaryNeon,
        onTertiary = TextPrimary,
        background = ObsidianBg,
        onBackground = TextPrimary,
        surface = DeepSpaceSurface,
        onSurface = TextPrimary,
        surfaceVariant = GlassCardBase,
        onSurfaceVariant = TextSecondary,
        error = CoralError,
        onError = ObsidianBg,
        outline = tokens.secondaryNeon.copy(alpha = 0.35f),
      )
    } else {
      lightColorScheme(
        primary = tokens.primaryNeon,
        onPrimary = Color.White,
        secondary = tokens.secondaryNeon,
        onSecondary = Color.White,
        tertiary = tokens.tertiaryNeon,
        onTertiary = Color.White,
        background = LightCanvasBg,
        onBackground = LightTextPrimary,
        surface = LightSurface,
        onSurface = LightTextPrimary,
        surfaceVariant = LightCardBase,
        onSurfaceVariant = LightTextSecondary,
        error = LightCoralError,
        onError = Color.White,
        outline = tokens.secondaryNeon.copy(alpha = 0.35f),
      )
    }

  CompositionLocalProvider(LocalNebulaGlass provides tokens) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = NebulaTypography,
      shapes = NebulaShapes,
      content = content,
    )
  }
}
