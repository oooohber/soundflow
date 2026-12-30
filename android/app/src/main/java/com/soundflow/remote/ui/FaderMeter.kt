package com.soundflow.remote.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundflow.remote.ui.theme.StudioColors
import com.soundflow.remote.ui.theme.StudioMotion
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private fun dbToFrac(db: Float): Float = ((db.coerceIn(-60f, 12f) + 60f) / 72f)
private fun fracToDb(frac: Float): Float = (-60f + frac.coerceIn(0f, 1f) * 72f)

private val SCALE_TICKS = listOf(12f, 6f, 0f, -6f, -12f, -20f, -40f)
private const val PEAK_HOLD_MS = 450L
private const val PEAK_DECAY_TICK_MS = 50L
private const val PEAK_DECAY_DB = 1.4f // 28 dB/s
private const val PEAK_FLOOR_DB = -58f
private const val ZERO_SNAP_BAND_DB = 0.55f

@Composable
fun VerticalFaderMeter(
    valueDb: Float,
    peakLDb: Float,
    peakRDb: Float,
    accent: Color = StudioColors.Mint,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentVal by rememberUpdatedState(valueDb)
    val livePeakL by rememberUpdatedState(peakLDb)
    val livePeakR by rememberUpdatedState(peakRDb)
    val onChangeRef by rememberUpdatedState(onValueChange)
    val haptics by rememberUpdatedState(LocalHapticFeedback.current)
    val density = LocalDensity.current

    var dragCurrentFrac by remember { mutableFloatStateOf(dbToFrac(valueDb)) }
    var isDragging by remember { mutableStateOf(false) }
    var snappedAtZero by remember { mutableStateOf(false) }

    // Peak-hold caps for L and R with gentle ballistics
    var peakHoldL by remember { mutableFloatStateOf(-60f) }
    var peakHoldR by remember { mutableFloatStateOf(-60f) }
    var holdUntilL by remember { mutableLongStateOf(0L) }
    var holdUntilR by remember { mutableLongStateOf(0L) }

    LaunchedEffect(peakLDb) {
        if (peakLDb >= peakHoldL) {
            peakHoldL = peakLDb
            holdUntilL = System.currentTimeMillis() + PEAK_HOLD_MS
        }
    }
    LaunchedEffect(peakRDb) {
        if (peakRDb >= peakHoldR) {
            peakHoldR = peakRDb
            holdUntilR = System.currentTimeMillis() + PEAK_HOLD_MS
        }
    }

    val peakActive = peakHoldL > PEAK_FLOOR_DB || peakHoldR > PEAK_FLOOR_DB
    LaunchedEffect(peakActive) {
        while (peakHoldL > PEAK_FLOOR_DB || peakHoldR > PEAK_FLOOR_DB) {
            delay(PEAK_DECAY_TICK_MS)
            val now = System.currentTimeMillis()
            if (now >= holdUntilL && peakHoldL > PEAK_FLOOR_DB) {
                val decayed = (peakHoldL - PEAK_DECAY_DB).coerceAtLeast(livePeakL)
                peakHoldL = if (decayed <= PEAK_FLOOR_DB && livePeakL <= PEAK_FLOOR_DB) -60f else decayed
            }
            if (now >= holdUntilR && peakHoldR > PEAK_FLOOR_DB) {
                val decayed = (peakHoldR - PEAK_DECAY_DB).coerceAtLeast(livePeakR)
                peakHoldR = if (decayed <= PEAK_FLOOR_DB && livePeakR <= PEAK_FLOOR_DB) -60f else decayed
            }
        }
    }

    val dragGlow by animateFloatAsState(
        targetValue = if (isDragging) 1f else 0f,
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "faderDragGlow",
    )

    val labelPaint = remember(density) {
        Paint().apply {
            isAntiAlias = true
            typeface = Typeface.MONOSPACE
            textSize = with(density) { 8.sp.toPx() }
            textAlign = Paint.Align.RIGHT
            color = StudioColors.Dim.toArgb()
        }
    }

    val padYPx = with(density) { 8.dp.toPx() }
    val fineThresholdPx = with(density) { 170.dp.toPx() }

    Box(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        dragCurrentFrac = dbToFrac(0f)
                        snappedAtZero = true
                        onChangeRef(0f)
                    },
                )
            }
            .pointerInput(Unit) {
                var dragStartFrac = dbToFrac(currentVal)
                var rawFrac = dragStartFrac
                var inZeroSnapZone = abs(currentVal) <= ZERO_SNAP_BAND_DB

                detectVerticalDragGestures(
                    onDragStart = {
                        // Relative drag: anchor to current fader position so touch never causes a sudden jump
                        isDragging = true
                        dragStartFrac = dbToFrac(currentVal)
                        rawFrac = dragStartFrac
                        dragCurrentFrac = dragStartFrac
                        inZeroSnapZone = abs(currentVal) <= ZERO_SNAP_BAND_DB
                        snappedAtZero = inZeroSnapZone
                    },
                    onVerticalDrag = { _, dragAmount ->
                        val trackH = (size.height.toFloat() - padYPx * 2f).coerceAtLeast(10f)
                        val sensitivity = if (trackH < fineThresholdPx) 0.80f else 1.0f
                        rawFrac = (rawFrac - (dragAmount * sensitivity) / trackH).coerceIn(0f, 1f)
                        val rawDb = fracToDb(rawFrac)
                        val hitZero = abs(rawDb) <= ZERO_SNAP_BAND_DB
                        val db = if (hitZero) {
                            0f
                        } else {
                            (rawDb * 10f).roundToInt() / 10f
                        }

                        if (hitZero && !inZeroSnapZone) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        inZeroSnapZone = hitZero
                        snappedAtZero = hitZero
                        dragCurrentFrac = dbToFrac(db)
                        onChangeRef(db)
                    },
                    onDragEnd = {
                        isDragging = false
                        inZeroSnapZone = false
                        snappedAtZero = false
                    },
                    onDragCancel = {
                        isDragging = false
                        inZeroSnapZone = false
                        snappedAtZero = false
                    },
                )
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val padY = padYPx
            val trackH = (h - padY * 2f).coerceAtLeast(10f)
            val centerX = w * 0.5f
            val troughW = 18.dp.toPx()
            val troughLeft = centerX - troughW * 0.5f
            val troughRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
            val showLabels = w >= 84.dp.toPx()

            // Minimal scale ticks & tabular monospace telemetry labels
            val labelOffsetY = (labelPaint.descent() + labelPaint.ascent()) * 0.5f
            val zeroTickColor = Color.White.copy(alpha = 0.24f)
            val tickColor = StudioColors.Dim.copy(alpha = 0.45f)
            val zeroLabelColor = StudioColors.Muted.toArgb()
            val dimLabelColor = StudioColors.Dim.toArgb()

            SCALE_TICKS.forEach { dbTick ->
                val y = padY + trackH * (1f - dbToFrac(dbTick))
                val isZero = dbTick == 0f
                val tickLen = if (isZero) 6.dp.toPx() else 3.5.dp.toPx()
                val gapFromTrough = 4.dp.toPx()
                val strokeW = if (isZero) 1.25.dp.toPx() else 0.85.dp.toPx()
                val col = if (isZero) zeroTickColor else tickColor

                drawLine(
                    color = col,
                    start = Offset(troughLeft - gapFromTrough - tickLen, y),
                    end = Offset(troughLeft - gapFromTrough, y),
                    strokeWidth = strokeW,
                )
                drawLine(
                    color = col,
                    start = Offset(troughLeft + troughW + gapFromTrough, y),
                    end = Offset(troughLeft + troughW + gapFromTrough + tickLen, y),
                    strokeWidth = strokeW,
                )

                if (showLabels) {
                    val text = when {
                        dbTick > 0f -> "+${dbTick.toInt()}"
                        dbTick == 0f -> "0"
                        else -> "${dbTick.toInt()}"
                    }
                    labelPaint.color = if (isZero) zeroLabelColor else dimLabelColor
                    drawContext.canvas.nativeCanvas.drawText(
                        text,
                        troughLeft - gapFromTrough - tickLen - 3.dp.toPx(),
                        y - labelOffsetY,
                        labelPaint,
                    )
                }
            }

            // Borderless slim recessed trough
            drawRoundRect(
                color = Color(0xFF06080B),
                topLeft = Offset(troughLeft, padY),
                size = Size(troughW, trackH),
                cornerRadius = troughRadius,
            )

            // Subtle 0 dB unity hairline inside trough
            val zeroY = padY + trackH * (1f - dbToFrac(0f))
            drawLine(
                color = Color.White.copy(alpha = 0.16f),
                start = Offset(troughLeft + 2.dp.toPx(), zeroY),
                end = Offset(troughLeft + troughW - 2.dp.toPx(), zeroY),
                strokeWidth = 0.9.dp.toPx(),
            )

            // Calibrated stereo VU meter gradient anchored to full track height
            val meterBrush = Brush.verticalGradient(
                0.00f to StudioColors.Danger,
                0.167f to StudioColors.Danger,
                0.250f to StudioColors.Amber,
                0.420f to accent,
                1.00f to accent.copy(alpha = 0.45f),
                startY = padY,
                endY = padY + trackH,
            )

            val barW = 4.5.dp.toPx()
            val barGap = 2.5.dp.toPx()
            val barInsetY = 2.dp.toPx()
            val innerTrackH = (trackH - barInsetY * 2f).coerceAtLeast(4f)
            val barLeftL = centerX - barGap * 0.5f - barW
            val barLeftR = centerX + barGap * 0.5f
            val barRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())

            val lH = innerTrackH * dbToFrac(peakLDb)
            val rH = innerTrackH * dbToFrac(peakRDb)
            if (lH > 0.5f) {
                drawRoundRect(
                    brush = meterBrush,
                    topLeft = Offset(barLeftL, padY + barInsetY + innerTrackH - lH),
                    size = Size(barW, lH),
                    cornerRadius = barRadius,
                )
            }
            if (rH > 0.5f) {
                drawRoundRect(
                    brush = meterBrush,
                    topLeft = Offset(barLeftR, padY + barInsetY + innerTrackH - rH),
                    size = Size(barW, rH),
                    cornerRadius = barRadius,
                )
            }

            // Decaying peak-hold caps
            val capH = 2.dp.toPx()
            if (peakHoldL > PEAK_FLOOR_DB) {
                val py = padY + barInsetY + innerTrackH * (1f - dbToFrac(peakHoldL)) - capH * 0.5f
                val peakColor = when {
                    peakHoldL >= 0f -> StudioColors.Danger
                    peakHoldL > -6f -> StudioColors.Amber
                    else -> accent
                }
                drawRoundRect(
                    color = peakColor,
                    topLeft = Offset(barLeftL, py.coerceIn(padY + barInsetY, padY + trackH - barInsetY - capH)),
                    size = Size(barW, capH),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
                )
            }
            if (peakHoldR > PEAK_FLOOR_DB) {
                val py = padY + barInsetY + innerTrackH * (1f - dbToFrac(peakHoldR)) - capH * 0.5f
                val peakColor = when {
                    peakHoldR >= 0f -> StudioColors.Danger
                    peakHoldR > -6f -> StudioColors.Amber
                    else -> accent
                }
                drawRoundRect(
                    color = peakColor,
                    topLeft = Offset(barLeftR, py.coerceIn(padY + barInsetY, padY + trackH - barInsetY - capH)),
                    size = Size(barW, capH),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
                )
            }

            // Sleek brushed-metal floating pill thumb (34 x 20 dp)
            val displayDb = if (isDragging) fracToDb(dragCurrentFrac) else currentVal
            val thumbY = padY + trackH * (1f - dbToFrac(displayDb))
            val thumbW = 34.dp.toPx()
            val thumbH = 20.dp.toPx()
            val thumbLeft = centerX - thumbW * 0.5f
            val thumbTop = thumbY - thumbH * 0.5f
            val thumbRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())

            // Soft outer accent halo while actively dragging
            if (dragGlow > 0.01f) {
                val outerSpread = 5.dp.toPx()
                val innerSpread = 2.dp.toPx()
                drawRoundRect(
                    color = accent.copy(alpha = (if (snappedAtZero) 0.24f else 0.14f) * dragGlow),
                    topLeft = Offset(thumbLeft - outerSpread, thumbTop - outerSpread),
                    size = Size(thumbW + outerSpread * 2f, thumbH + outerSpread * 2f),
                    cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                )
                drawRoundRect(
                    color = accent.copy(alpha = 0.28f * dragGlow),
                    topLeft = Offset(thumbLeft - innerSpread, thumbTop - innerSpread),
                    size = Size(thumbW + innerSpread * 2f, thumbH + innerSpread * 2f),
                    cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
                )
            }

            // Soft floating shadow
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.42f),
                topLeft = Offset(thumbLeft, thumbTop + 2.dp.toPx()),
                size = Size(thumbW, thumbH),
                cornerRadius = thumbRadius,
            )

            // Brushed metallic vertical pill fill (no hard outline)
            drawRoundRect(
                brush = Brush.verticalGradient(
                    0.0f to Color(0xFFF3F6FA),
                    0.50f to Color(0xFFD5DDE7),
                    1.0f to Color(0xFFB4BFCC),
                    startY = thumbTop,
                    endY = thumbTop + thumbH,
                ),
                topLeft = Offset(thumbLeft, thumbTop),
                size = Size(thumbW, thumbH),
                cornerRadius = thumbRadius,
            )

            // Subtle top specular highlight
            drawLine(
                color = Color.White.copy(alpha = 0.78f),
                start = Offset(thumbLeft + 9.dp.toPx(), thumbTop + 1.4.dp.toPx()),
                end = Offset(thumbLeft + thumbW - 9.dp.toPx(), thumbTop + 1.4.dp.toPx()),
                strokeWidth = 0.9.dp.toPx(),
                cap = StrokeCap.Round,
            )

            // Recessed center indicator notch
            val notchHalfW = 8.dp.toPx()
            val notchColor = when {
                dragGlow > 0.2f -> accent.copy(alpha = 0.92f)
                abs(displayDb) <= 0.05f -> accent.copy(alpha = 0.55f)
                else -> Color(0xFF14181F).copy(alpha = 0.78f)
            }
            drawLine(
                color = notchColor,
                start = Offset(centerX - notchHalfW, thumbY),
                end = Offset(centerX + notchHalfW, thumbY),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = Color.White.copy(alpha = 0.45f),
                start = Offset(centerX - notchHalfW, thumbY + 1.3.dp.toPx()),
                end = Offset(centerX + notchHalfW, thumbY + 1.3.dp.toPx()),
                strokeWidth = 0.75.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}
