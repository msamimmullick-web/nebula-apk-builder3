package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.GlassCardBase
import com.example.ui.theme.LocalNebulaGlass
import com.example.ui.theme.ObsidianBg

@Composable
fun NebulaAtmosphereBackground(
  modifier: Modifier = Modifier,
  content: @Composable BoxScope.() -> Unit,
) {
  val glass = LocalNebulaGlass.current
  Box(
    modifier =
      modifier
        .background(ObsidianBg)
        .drawBehind {
          drawCircle(
            brush =
              Brush.radialGradient(
                colors = listOf(glass.primaryNeon.copy(alpha = 0.14f), Color.Transparent),
                center = Offset(size.width * 0.15f, size.height * 0.12f),
                radius = size.maxDimension * 0.55f,
              ),
          )
          drawCircle(
            brush =
              Brush.radialGradient(
                colors = listOf(glass.tertiaryNeon.copy(alpha = 0.16f), Color.Transparent),
                center = Offset(size.width * 0.88f, size.height * 0.82f),
                radius = size.maxDimension * 0.6f,
              ),
          )
        },
    content = content,
  )
}

@Composable
fun GlassSurfaceCard(
  modifier: Modifier = Modifier,
  shape: Shape = RoundedCornerShape(18.dp),
  accentBorder: Color? = null,
  borderWidth: Dp = 1.dp,
  content: @Composable BoxScope.() -> Unit,
) {
  val glass = LocalNebulaGlass.current
  val borderBrush =
    if (accentBorder != null) {
      Brush.linearGradient(listOf(accentBorder.copy(alpha = 0.65f), accentBorder.copy(alpha = 0.2f)))
    } else {
      Brush.linearGradient(
        listOf(
          glass.secondaryNeon.copy(alpha = 0.38f),
          glass.primaryNeon.copy(alpha = 0.2f),
          glass.tertiaryNeon.copy(alpha = 0.35f),
        ),
      )
    }

  Box(
    modifier =
      modifier
        .clip(shape)
        .background(GlassCardBase.copy(alpha = glass.glassAlpha))
        .border(width = borderWidth, brush = borderBrush, shape = shape),
    content = content,
  )
}
