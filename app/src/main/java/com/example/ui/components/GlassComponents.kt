package com.example.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.LocalNebulaGlass

@Composable
fun NebulaAtmosphereBackground(
  modifier: Modifier = Modifier,
  content: @Composable BoxScope.() -> Unit,
) {
  val glass = LocalNebulaGlass.current
  val topGlow = if (glass.isDark) 0.14f else 0.08f
  val bottomGlow = if (glass.isDark) 0.16f else 0.09f
  Box(
    modifier =
      modifier
        .background(glass.canvasBg)
        .drawBehind {
          drawCircle(
            brush =
              Brush.radialGradient(
                colors = listOf(glass.primaryNeon.copy(alpha = topGlow), Color.Transparent),
                center = Offset(size.width * 0.15f, size.height * 0.12f),
                radius = size.maxDimension * 0.55f,
              ),
          )
          drawCircle(
            brush =
              Brush.radialGradient(
                colors = listOf(glass.tertiaryNeon.copy(alpha = bottomGlow), Color.Transparent),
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
      Brush.linearGradient(listOf(accentBorder.copy(alpha = 0.65f), accentBorder.copy(alpha = 0.22f)))
    } else {
      Brush.linearGradient(
        listOf(
          glass.secondaryNeon.copy(alpha = if (glass.isDark) 0.38f else 0.28f),
          glass.primaryNeon.copy(alpha = if (glass.isDark) 0.2f else 0.18f),
          glass.tertiaryNeon.copy(alpha = if (glass.isDark) 0.35f else 0.24f),
        ),
      )
    }

  val fillColor =
    if (glass.isDark) glass.cardBg.copy(alpha = glass.glassAlpha)
    else glass.surfaceBg.copy(alpha = glass.glassAlpha)

  Box(
    modifier =
      modifier
        .clip(shape)
        .background(fillColor)
        .border(width = borderWidth, brush = borderBrush, shape = shape),
    content = content,
  )
}

@Composable
fun ProjectIconThumbnail(
  iconBytes: ByteArray?,
  contentDescription: String,
  modifier: Modifier = Modifier,
) {
  val bitmap =
    remember(iconBytes) {
      iconBytes?.let { bytes ->
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
      }
    }
  if (bitmap != null) {
    Image(
      bitmap = bitmap,
      contentDescription = contentDescription,
      contentScale = ContentScale.Crop,
      modifier = modifier,
    )
  } else {
    Image(
      painter = painterResource(id = R.drawable.ic_nebula_foreground),
      contentDescription = contentDescription,
      contentScale = ContentScale.Crop,
      modifier = modifier,
    )
  }
}
