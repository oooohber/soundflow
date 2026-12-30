package com.soundflow.remote.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.util.Base64
import androidx.compose.ui.graphics.Color
import com.soundflow.remote.ui.theme.StudioColors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

data class LyricsPalette(
    val ambientTop: Color,
    val ambientMid: Color,
    val accent: Color,
    val translationTint: Color,
)

private val FallbackLyricsPalette = LyricsPalette(
    ambientTop = Color(0xFF142430),
    ambientMid = Color(0xFF0C1219),
    accent = StudioColors.Mint,
    translationTint = Color(0xFF8ECAE8),
)

private const val SAMPLE_GRID_SIZE = 16

/**
 * Decodes a base64-encoded thumbnail string (with optional `data:image/...;base64,` prefix)
 * into a [Bitmap], returning `null` on blank or invalid input.
 */
fun decodeThumbnailBitmap(raw: String?): Bitmap? {
    if (raw.isNullOrBlank()) return null
    val trimmed = raw.trim()
    val comma = trimmed.indexOf(',')
    val b64 = if (trimmed.startsWith("data:", ignoreCase = true)) {
        if (comma >= 0) trimmed.substring(comma + 1) else return null
    } else {
        if (comma >= 0) trimmed.substring(comma + 1) else trimmed
    }
    if (b64.isBlank()) return null
    return try {
        val bytes = Base64.decode(b64, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    } catch (_: Throwable) {
        null
    }
}

fun extractLyricsPalette(bitmap: Bitmap?): LyricsPalette {
    if (bitmap == null || bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
        return FallbackLyricsPalette
    }

    val width = bitmap.width
    val height = bitmap.height
    val hsv = FloatArray(3)

    var totalWeight = 0f
    var sumSin = 0.0
    var sumCos = 0.0
    var sumSat = 0.0

    try {
        for (gy in 0 until SAMPLE_GRID_SIZE) {
            val y = (((gy + 0.5f) / SAMPLE_GRID_SIZE) * height).toInt().coerceIn(0, height - 1)
            for (gx in 0 until SAMPLE_GRID_SIZE) {
                val x = (((gx + 0.5f) / SAMPLE_GRID_SIZE) * width).toInt().coerceIn(0, width - 1)
                val pixel = bitmap.getPixel(x, y)
                AndroidColor.colorToHSV(pixel, hsv)

                val h = hsv[0]
                val s = hsv[1]
                val v = hsv[2]
                if (v < 0.14f || s < 0.16f) continue

                val weight = s * (1f - abs(v - 0.55f))
                if (weight <= 0f) continue

                val rad = Math.toRadians(h.toDouble())
                sumSin += weight * sin(rad)
                sumCos += weight * cos(rad)
                sumSat += weight * s
                totalWeight += weight
            }
        }
    } catch (_: Throwable) {
        return FallbackLyricsPalette
    }

    if (totalWeight <= 0.001f) {
        return FallbackLyricsPalette
    }

    var hue = Math.toDegrees(atan2(sumSin, sumCos)).toFloat()
    if (hue < 0f) hue += 360f
    val avgS = (sumSat / totalWeight).toFloat()

    return LyricsPalette(
        ambientTop = Color(AndroidColor.HSVToColor(floatArrayOf(hue, min(avgS * 0.58f, 0.44f), 0.25f))),
        ambientMid = Color(AndroidColor.HSVToColor(floatArrayOf(hue, min(avgS * 0.35f, 0.24f), 0.10f))),
        accent = Color(AndroidColor.HSVToColor(floatArrayOf(hue, avgS.coerceIn(0.38f, 0.68f), 0.88f))),
        translationTint = Color(AndroidColor.HSVToColor(floatArrayOf(hue, (avgS * 0.62f).coerceIn(0.24f, 0.46f), 0.90f))),
    )
}
