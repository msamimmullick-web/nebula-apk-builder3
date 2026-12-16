package com.example.project

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.util.Base64
import java.io.ByteArrayOutputStream
import kotlin.math.min
import kotlin.math.roundToInt

data class GeneratedIconResources(
  val files: List<ProjectFile>,
  val previewBitmap: Bitmap,
)

object LauncherIconGenerator {

  private val mipmapSizes =
    listOf(
      "mipmap-mdpi" to 48,
      "mipmap-hdpi" to 72,
      "mipmap-xhdpi" to 96,
      "mipmap-xxhdpi" to 144,
      "mipmap-xxxhdpi" to 192,
    )

  /**
   * Generates full adaptive launcher XML, foreground PNG, background XML, and all
   * legacy/round mipmap density PNGs (mdpi..xxxhdpi) from a user-selected image.
   */
  fun generateFromPngBytes(
    imageBytes: ByteArray,
    backgroundColorHex: String = "#0A0F1D",
    zoomFactor: Float = 1.0f,
    isAutoManaged: Boolean = false,
  ): GeneratedIconResources? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, bounds)
    var sampleSize = 1
    val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
    if (maxDim > 1024) {
      while (maxDim / (sampleSize * 2) >= 512) {
        sampleSize *= 2
      }
    }
    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val decoded = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, decodeOpts) ?: return null
    val bgColor = runCatching { Color.parseColor(backgroundColorHex) }.getOrDefault(Color.parseColor("#0A0F1D"))
    val clampedZoom = zoomFactor.coerceIn(0.6f, 2.0f)

    // 1. Center-crop source to square
    val squareSource = centerCropSquare(decoded, clampedZoom)
    if (decoded !== squareSource) {
      decoded.recycle()
    }
    val files = mutableListOf<ProjectFile>()

    // 2. Adaptive foreground PNG (432x432 with safe-zone inset so edges aren't clipped by OEM masks)
    val adaptiveSize = 432
    val fgBitmap = Bitmap.createBitmap(adaptiveSize, adaptiveSize, Bitmap.Config.ARGB_8888)
    val fgCanvas = Canvas(fgBitmap)
    val inset = (adaptiveSize * 0.16f).roundToInt()
    val fgTargetRect = Rect(inset, inset, adaptiveSize - inset, adaptiveSize - inset)
    fgCanvas.drawBitmap(squareSource, null, fgTargetRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))

    files.add(
      toBinaryProjectFile(
        relativePath = "app/src/main/res/drawable/ic_launcher_foreground.png",
        bitmap = fgBitmap,
        isAutoManaged = isAutoManaged,
      ),
    )

    // 3. Adaptive background XML + mipmap-anydpi-v26 XMLs
    files.add(
      ProjectFile(
        relativePath = "app/src/main/res/drawable/ic_launcher_background.xml",
        content =
          """
          <?xml version="1.0" encoding="utf-8"?>
          <shape xmlns:android="http://schemas.android.com/apk/res/android"
              android:shape="rectangle">
              <solid android:color="$backgroundColorHex" />
          </shape>
          """.trimIndent(),
        isAutoManaged = isAutoManaged,
      ),
    )
    val adaptiveXml =
      """
      <?xml version="1.0" encoding="utf-8"?>
      <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
          <background android:drawable="@drawable/ic_launcher_background" />
          <foreground android:drawable="@drawable/ic_launcher_foreground" />
      </adaptive-icon>
      """.trimIndent()
    files.add(
      ProjectFile(
        relativePath = "app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml",
        content = adaptiveXml,
        isAutoManaged = isAutoManaged,
      ),
    )
    files.add(
      ProjectFile(
        relativePath = "app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml",
        content = adaptiveXml,
        isAutoManaged = isAutoManaged,
      ),
    )

    // 4. All mipmap densities (square + circular masked round icon)
    var preview: Bitmap? = null
    for ((folder, px) in mipmapSizes) {
      val squareIcon = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
      Canvas(squareIcon).apply {
        drawColor(bgColor)
        val pad = (px * 0.08f).roundToInt()
        drawBitmap(
          squareSource,
          null,
          Rect(pad, pad, px - pad, px - pad),
          Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
        )
      }
      files.add(
        toBinaryProjectFile(
          relativePath = "app/src/main/res/$folder/ic_launcher.png",
          bitmap = squareIcon,
          isAutoManaged = isAutoManaged,
        ),
      )

      val roundIcon = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
      Canvas(roundIcon).apply {
        val clipPath =
          Path().apply {
            addCircle(px / 2f, px / 2f, px / 2f, Path.Direction.CW)
          }
        clipPath(clipPath)
        drawBitmap(squareIcon, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG))
      }
      files.add(
        toBinaryProjectFile(
          relativePath = "app/src/main/res/$folder/ic_launcher_round.png",
          bitmap = roundIcon,
          isAutoManaged = isAutoManaged,
        ),
      )

      if (folder == "mipmap-xxhdpi") {
        preview = squareIcon
      }
    }

    return GeneratedIconResources(
      files = files,
      previewBitmap = preview ?: fgBitmap,
    )
  }

  private fun centerCropSquare(source: Bitmap, zoomFactor: Float): Bitmap {
    val w = source.width.coerceAtLeast(1)
    val h = source.height.coerceAtLeast(1)
    val minSide = min(w, h)
    val cropSide = (minSide / zoomFactor).roundToInt().coerceIn(1, minSide)
    val left = ((w - cropSide) / 2).coerceAtLeast(0)
    val top = ((h - cropSide) / 2).coerceAtLeast(0)
    return Bitmap.createBitmap(source, left, top, cropSide, cropSide)
  }

  private fun toBinaryProjectFile(
    relativePath: String,
    bitmap: Bitmap,
    isAutoManaged: Boolean,
  ): ProjectFile {
    val bos = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.PNG, 100, bos)
    val bytes = bos.toByteArray()
    val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
    return ProjectFile(
      relativePath = relativePath,
      content = "[Binary PNG Asset: ${bitmap.width}x${bitmap.height}, ${bytes.size} bytes]",
      isAutoManaged = isAutoManaged,
      isBinary = true,
      base64Content = b64,
    )
  }
}
