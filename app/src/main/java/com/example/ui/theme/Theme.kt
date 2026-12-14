package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.prefs.NeonAccentTheme

data class NebulaGlassTokens(
  val primaryNeon: Color = NeonGreen,
  val secondaryNeon: Color = CyberCyan,
  val tertiaryNeon: Color = ElectricBlue,
  val glassAlpha: Float = 0.72f,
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
  glassOpacityPercent: Int = 72,
  content: @Composable () -> Unit,
) {
  val tokens =
    when (accentTheme) {
      NeonAccentTheme.CYBER_MATRIX ->
        NebulaGlassTokens(
          primaryNeon = NeonGreen,
          secondaryNeon = CyberCyan,
          tertiaryNeon = ElectricBlue,
          glassAlpha = (glassOpacityPercent / 100f).coerceIn(0.4f, 0.95f),
        )
      NeonAccentTheme.COBALT_PULSE ->
        NebulaGlassTokens(
          primaryNeon = CyberCyan,
          secondaryNeon = ElectricBlue,
          tertiaryNeon = NeonGreen,
          glassAlpha = (glassOpacityPercent / 100f).coerceIn(0.4f, 0.95f),
        )
      NeonAccentTheme.QUANTUM_VIOLET ->
        NebulaGlassTokens(
          primaryNeon = CyberCyan,
          secondaryNeon = QuantumViolet,
          tertiaryNeon = NeonGreen,
          glassAlpha = (glassOpacityPercent / 100f).coerceIn(0.4f, 0.95f),
        )
    }

  val colorScheme =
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

  CompositionLocalProvider(LocalNebulaGlass provides tokens) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = NebulaTypography,
      shapes = NebulaShapes,
      content = content,
    )
  }
}
