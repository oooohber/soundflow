package com.soundflow.remote.ui.dsp

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundflow.remote.model.ChannelMeter
import com.soundflow.remote.model.DspParams
import com.soundflow.remote.model.EqBand
import com.soundflow.remote.model.EqFilterType
import com.soundflow.remote.model.SaturatorType
import com.soundflow.remote.ui.theme.FluidSurface
import com.soundflow.remote.ui.theme.StudioColors
import com.soundflow.remote.ui.theme.StudioMotion
import com.soundflow.remote.ui.theme.TactilePressContainer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

private const val EQ_MIN_FREQ = 20f
private const val EQ_MAX_FREQ = 20000f
private const val EQ_MIN_DB = -18f
private const val EQ_MAX_DB = 18f
private const val EQ_SPEC_MIN_DB = -72f
private const val EQ_CURVE_SAMPLES = 104
private const val DRAG_THROTTLE_MS = 45L

private val EQ_GRID_FREQS = floatArrayOf(50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10000f, 20000f)
private val EQ_GRID_DBS = floatArrayOf(12f, 6f, 0f, -6f, -12f)
private val EQ_LOG_SPAN = log10(EQ_MAX_FREQ / EQ_MIN_FREQ)

private fun eqFreqToX(freqHz: Float, plotLeft: Float, plotWidth: Float): Float {
    val clamped = freqHz.coerceIn(EQ_MIN_FREQ, EQ_MAX_FREQ)
    val frac = log10(clamped / EQ_MIN_FREQ) / EQ_LOG_SPAN
    return plotLeft + frac * plotWidth
}

private fun eqXToFreq(x: Float, plotLeft: Float, plotWidth: Float): Float {
    val frac = ((x - plotLeft) / plotWidth.coerceAtLeast(1f)).coerceIn(0f, 1f)
    return EQ_MIN_FREQ * (EQ_MAX_FREQ / EQ_MIN_FREQ).toDouble().pow(frac.toDouble()).toFloat()
}

private fun eqDbToY(db: Float, plotTop: Float, plotHeight: Float): Float {
    val clamped = db.coerceIn(EQ_MIN_DB, EQ_MAX_DB)
    val frac = (EQ_MAX_DB - clamped) / (EQ_MAX_DB - EQ_MIN_DB)
    return plotTop + frac * plotHeight
}

private fun eqYToDb(y: Float, plotTop: Float, plotHeight: Float): Float {
    val frac = ((y - plotTop) / plotHeight.coerceAtLeast(1f)).coerceIn(0f, 1f)
    return EQ_MAX_DB - frac * (EQ_MAX_DB - EQ_MIN_DB)
}

private fun eqSpecDbToY(db: Float, plotTop: Float, plotHeight: Float): Float {
    val clamped = db.coerceIn(EQ_SPEC_MIN_DB, 0f)
    val frac = (0f - clamped) / (0f - EQ_SPEC_MIN_DB)
    return plotTop + frac * plotHeight
}

private fun formatGridFreq(hz: Float): String =
    if (hz >= 1000f) "${(hz / 1000f).roundToInt()}k" else "${hz.roundToInt()}"

private fun formatShortHz(hz: Float): String =
    if (hz >= 1000f) {
        if (hz >= 10000f) String.format(Locale.US, "%.0fk", hz / 1000f)
        else String.format(Locale.US, "%.1fk", hz / 1000f)
    } else {
        "${hz.roundToInt()}"
    }

@Composable
fun EqEditorCard(
    params: DspParams.Eq,
    meter: ChannelMeter?,
    onParamsChange: (DspParams, Boolean) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current

    var selectedIdx by remember { mutableIntStateOf(0) }
    var draftBands by remember { mutableStateOf<List<EqBand>?>(null) }
    var isDraggingHandle by remember { mutableStateOf(false) }
    var lastSentMs by remember { mutableLongStateOf(0L) }

    val activeBands = draftBands ?: params.bands
    val safeSelectedIdx = if (activeBands.isEmpty()) 0 else selectedIdx.coerceIn(0, activeBands.lastIndex)
    val selectedBand = activeBands.getOrNull(safeSelectedIdx)

    val currentParams by rememberUpdatedState(params)
    val currentBands by rememberUpdatedState(activeBands)
    val currentOnChange by rememberUpdatedState(onParamsChange)

    val plotPadLeftPx = with(density) { 26.dp.toPx() }
    val plotPadRightPx = with(density) { 10.dp.toPx() }
    val plotPadTopPx = with(density) { 12.dp.toPx() }
    val plotPadBottomPx = with(density) { 20.dp.toPx() }
    val hitRadiusPx = with(density) { 40.dp.toPx() }
    val touchSlopPx = with(density) { 4.dp.toPx() }

    val gridLabelPaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = with(density) { 9.sp.toPx() }
            typeface = Typeface.MONOSPACE
            color = StudioColors.Dim.toArgb()
        }
    }

    val curveAccent = StudioColors.Cyan
    val specAccent = StudioColors.Mint
    val gridColor = Color.White.copy(alpha = 0.065f)
    val zeroLineColor = Color.White.copy(alpha = 0.16f)
    val inputBg = StudioColors.Input
    val dimColor = StudioColors.Dim

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Interactive EQ Response & Live Spectrum Graph
        FluidSurface(
            modifier = Modifier.fillMaxWidth(),
            radius = 16.dp,
            containerColor = StudioColors.Input.copy(alpha = 0.78f),
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(185.dp)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val plotLeft = plotPadLeftPx
                                val plotRight = (size.width - plotPadRightPx).coerceAtLeast(plotLeft + 1f)
                                val plotTop = plotPadTopPx
                                val plotBottom = (size.height - plotPadBottomPx).coerceAtLeast(plotTop + 1f)
                                val plotW = plotRight - plotLeft
                                val plotH = plotBottom - plotTop

                                val bandsSnapshot = currentBands
                                if (bandsSnapshot.isEmpty()) return@awaitEachGesture

                                // Find nearest band handle within generous touch radius
                                var nearestIdx = -1
                                var nearestDist = Float.MAX_VALUE
                                bandsSnapshot.forEachIndexed { idx, band ->
                                    val hx = eqFreqToX(band.freqHz, plotLeft, plotW)
                                    val hy = if (filterSupportsGain(band.filterType)) {
                                        eqDbToY(band.gainDb, plotTop, plotH)
                                    } else {
                                        eqDbToY(0f, plotTop, plotH)
                                    }
                                    val dist = hypot(down.position.x - hx, down.position.y - hy)
                                    if (dist < nearestDist) {
                                        nearestDist = dist
                                        nearestIdx = idx
                                    }
                                }

                                if (nearestIdx < 0 || nearestDist > hitRadiusPx) {
                                    // Let parent scroll cleanly when touching empty canvas space
                                    return@awaitEachGesture
                                }

                                selectedIdx = nearestIdx
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                down.consume()

                                val pointerId = down.id
                                var workingBands = bandsSnapshot
                                var moved = false
                                var latestBands = bandsSnapshot

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                    if (!change.pressed) {
                                        change.consume()
                                        break
                                    }

                                    val distFromDown = hypot(
                                        change.position.x - down.position.x,
                                        change.position.y - down.position.y,
                                    )
                                    if (!moved && distFromDown >= touchSlopPx) {
                                        moved = true
                                        isDraggingHandle = true
                                    }
                                    if (moved) {
                                        change.consume()
                                        val targetBand = workingBands.getOrNull(nearestIdx) ?: break
                                        val nextFreq = eqXToFreq(change.position.x, plotLeft, plotW)
                                            .coerceIn(EQ_MIN_FREQ, EQ_MAX_FREQ)
                                        val updatedBand = if (filterSupportsGain(targetBand.filterType)) {
                                            val nextGain = (eqYToDb(change.position.y, plotTop, plotH) * 10f)
                                                .roundToInt() / 10f
                                            targetBand.copy(
                                                freqHz = nextFreq.roundToInt().toFloat(),
                                                gainDb = nextGain.coerceIn(EQ_MIN_DB, EQ_MAX_DB),
                                            )
                                        } else {
                                            targetBand.copy(freqHz = nextFreq.roundToInt().toFloat())
                                        }
                                        latestBands = workingBands.toMutableList().also {
                                            it[nearestIdx] = updatedBand
                                        }
                                        workingBands = latestBands
                                        draftBands = latestBands

                                        val now = System.currentTimeMillis()
                                        if (now - lastSentMs >= DRAG_THROTTLE_MS) {
                                            lastSentMs = now
                                            currentOnChange(currentParams.copy(bands = latestBands), false)
                                        }
                                    }
                                }

                                if (moved) {
                                    isDraggingHandle = false
                                    draftBands = null
                                    currentOnChange(currentParams.copy(bands = latestBands), true)
                                }
                            }
                        },
                ) {
                    val plotLeft = plotPadLeftPx
                    val plotRight = (size.width - plotPadRightPx).coerceAtLeast(plotLeft + 1f)
                    val plotTop = plotPadTopPx
                    val plotBottom = (size.height - plotPadBottomPx).coerceAtLeast(plotTop + 1f)
                    val plotW = plotRight - plotLeft
                    val plotH = plotBottom - plotTop
                    val zeroY = eqDbToY(0f, plotTop, plotH)

                    gridLabelPaint.color = dimColor.toArgb()

                    // Horizontal dB grid + labels
                    gridLabelPaint.textAlign = Paint.Align.RIGHT
                    for (db in EQ_GRID_DBS) {
                        val y = eqDbToY(db, plotTop, plotH)
                        val isZero = db == 0f
                        drawLine(
                            color = if (isZero) zeroLineColor else gridColor,
                            start = Offset(plotLeft, y),
                            end = Offset(plotRight, y),
                            strokeWidth = if (isZero) 1.2.dp.toPx() else 0.75.dp.toPx(),
                        )
                        val label = if (db > 0f) "+${db.roundToInt()}" else "${db.roundToInt()}"
                        drawContext.canvas.nativeCanvas.drawText(
                            label,
                            plotLeft - 5.dp.toPx(),
                            y + 3.dp.toPx(),
                            gridLabelPaint,
                        )
                    }

                    // Vertical log-frequency grid + labels
                    gridLabelPaint.textAlign = Paint.Align.CENTER
                    for (freq in EQ_GRID_FREQS) {
                        val x = eqFreqToX(freq, plotLeft, plotW)
                        drawLine(
                            color = gridColor,
                            start = Offset(x, plotTop),
                            end = Offset(x, plotBottom),
                            strokeWidth = 0.75.dp.toPx(),
                        )
                        drawContext.canvas.nativeCanvas.drawText(
                            formatGridFreq(freq),
                            x,
                            size.height - 5.dp.toPx(),
                            gridLabelPaint,
                        )
                    }

                    // Live post-EQ spectrum translucent fill underneath (-72..0 dB)
                    val spec = meter?.postSpectrum
                    if (spec != null && spec.size >= 4) {
                        val specLine = Path()
                        val specFill = Path()
                        val n = spec.size
                        for (i in 0 until n) {
                            val f = EQ_MIN_FREQ * (EQ_MAX_FREQ / EQ_MIN_FREQ).toDouble()
                                .pow((i + 0.5) / n.toDouble()).toFloat()
                            val sx = eqFreqToX(f, plotLeft, plotW)
                            val sy = eqSpecDbToY(spec[i], plotTop, plotH)
                            if (i == 0) {
                                specLine.moveTo(sx, sy)
                                specFill.moveTo(plotLeft, plotBottom)
                                specFill.lineTo(sx, sy)
                            } else {
                                specLine.lineTo(sx, sy)
                                specFill.lineTo(sx, sy)
                            }
                        }
                        specFill.lineTo(plotRight, plotBottom)
                        specFill.close()

                        drawPath(
                            path = specFill,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    specAccent.copy(alpha = 0.22f),
                                    specAccent.copy(alpha = 0.03f),
                                ),
                                startY = plotTop,
                                endY = plotBottom,
                            ),
                        )
                        drawPath(
                            path = specLine,
                            color = specAccent.copy(alpha = 0.42f),
                            style = Stroke(width = 1.dp.toPx(), join = StrokeJoin.Round),
                        )
                    }

                    // Smooth summed EQ response curve (~104 samples)
                    val curvePath = Path()
                    val fillPath = Path()
                    for (i in 0 until EQ_CURVE_SAMPLES) {
                        val frac = i.toDouble() / (EQ_CURVE_SAMPLES - 1).toDouble()
                        val f = EQ_MIN_FREQ * (EQ_MAX_FREQ / EQ_MIN_FREQ).toDouble().pow(frac).toFloat()
                        val db = computeEqMagnitudeDb(f, params.hpfEnabled, params.hpfHz, activeBands)
                        val cx = eqFreqToX(f, plotLeft, plotW)
                        val cy = eqDbToY(db, plotTop, plotH)
                        if (i == 0) {
                            curvePath.moveTo(cx, cy)
                            fillPath.moveTo(cx, zeroY)
                            fillPath.lineTo(cx, cy)
                        } else {
                            curvePath.lineTo(cx, cy)
                            fillPath.lineTo(cx, cy)
                        }
                    }
                    fillPath.lineTo(plotRight, zeroY)
                    fillPath.close()

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                curveAccent.copy(alpha = 0.24f),
                                curveAccent.copy(alpha = 0.03f),
                                specAccent.copy(alpha = 0.16f),
                            ),
                            startY = plotTop,
                            endY = plotBottom,
                        ),
                    )
                    // Soft glow pass
                    drawPath(
                        path = curvePath,
                        color = curveAccent.copy(alpha = 0.26f),
                        style = Stroke(
                            width = 5.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                    // Crisp response curve
                    drawPath(
                        path = curvePath,
                        color = curveAccent,
                        style = Stroke(
                            width = 2.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )

                    // Colored band handles
                    activeBands.forEachIndexed { idx, band ->
                        val bandColor = parseEqBandColor(band.color, idx)
                        val isSel = idx == safeSelectedIdx
                        val hx = eqFreqToX(band.freqHz, plotLeft, plotW)
                        val hy = if (filterSupportsGain(band.filterType)) {
                            eqDbToY(band.gainDb, plotTop, plotH)
                        } else {
                            zeroY
                        }

                        if (isSel) {
                            drawCircle(
                                color = bandColor.copy(alpha = if (isDraggingHandle) 0.30f else 0.20f),
                                radius = if (isDraggingHandle) 15.dp.toPx() else 12.dp.toPx(),
                                center = Offset(hx, hy),
                            )
                            drawCircle(
                                color = bandColor.copy(alpha = 0.78f),
                                radius = if (isDraggingHandle) 15.dp.toPx() else 12.dp.toPx(),
                                center = Offset(hx, hy),
                                style = Stroke(width = 1.25.dp.toPx()),
                            )
                        }
                        drawCircle(
                            color = if (band.enabled) bandColor else dimColor,
                            radius = if (isSel) 6.5.dp.toPx() else 5.dp.toPx(),
                            center = Offset(hx, hy),
                        )
                        drawCircle(
                            color = inputBg,
                            radius = if (isSel) 6.5.dp.toPx() else 5.dp.toPx(),
                            center = Offset(hx, hy),
                            style = Stroke(width = 1.5.dp.toPx()),
                        )
                    }
                }

                // Subtle floating readout for the selected band while dragging
                if (selectedBand != null) {
                    val hasGain = filterSupportsGain(selectedBand.filterType)
                    val readoutColor = parseEqBandColor(selectedBand.color, safeSelectedIdx)
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(start = 0.dp, end = 8.dp, top = 6.dp, bottom = 0.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(StudioColors.Panel.copy(alpha = 0.82f))
                            .padding(start = 8.dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(if (selectedBand.enabled) readoutColor else StudioColors.Dim, CircleShape),
                        )
                        Text(
                            text = if (hasGain) {
                                "${formatHz(selectedBand.freqHz)} · ${formatSignedDb(selectedBand.gainDb)}"
                            } else {
                                "${formatHz(selectedBand.freqHz)} · Q ${String.format(Locale.US, "%.1f", selectedBand.q)}"
                            },
                            style = DspTabularStyle,
                            color = if (isDraggingHandle) readoutColor else StudioColors.Text,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        // EQ Presets Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EQ_PRESETS.forEach { preset ->
                val isMatch = activeBands.size == preset.bands.size &&
                    activeBands.indices.all { i ->
                        val a = activeBands[i]
                        val b = preset.bands[i]
                        a.filterType == b.filterType &&
                            abs(a.freqHz - b.freqHz) < 2f &&
                            abs(a.gainDb - b.gainDb) < 0.15f
                    }
                val bg by animateColorAsState(
                    targetValue = if (isMatch) StudioColors.Cyan.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.055f),
                    animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                    label = "eqPresetBg_${preset.name}",
                )
                val fg by animateColorAsState(
                    targetValue = if (isMatch) StudioColors.Cyan else StudioColors.Muted,
                    animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                    label = "eqPresetFg_${preset.name}",
                )
                TactilePressContainer(
                    onClick = {
                        selectedIdx = 0
                        draftBands = null
                        onParamsChange(params.copy(bands = preset.bands.map { it.copy() }), true)
                    },
                    pressScale = 0.94f,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(bg, RoundedCornerShape(999.dp)),
                ) {
                    Box(
                        modifier = Modifier.padding(start = 11.dp, end = 11.dp, top = 6.dp, bottom = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = preset.name,
                            color = fg,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // Low Cut (HPF) Row + animated frequency slider
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DspToggleRow(
                label = "Low Cut (HPF)",
                subtitle = if (params.hpfEnabled) "Corte abaixo de ${formatHz(params.hpfHz)}" else "Desativado",
                checked = params.hpfEnabled,
                accent = StudioColors.Cyan,
                onCheckedChange = { enabled ->
                    onParamsChange(params.copy(hpfEnabled = enabled), true)
                },
            )
            AnimatedVisibility(
                visible = params.hpfEnabled,
                enter = fadeIn(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) +
                    expandVertically(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
                exit = fadeOut(tween(StudioMotion.PRESS_MS, easing = StudioMotion.EaseOut)) +
                    shrinkVertically(tween(StudioMotion.PRESS_MS, easing = StudioMotion.EaseOut)),
            ) {
                DspParamSlider(
                    label = "Frequência HPF",
                    value = params.hpfHz,
                    valueRange = 20f..300f,
                    valueText = formatHz(params.hpfHz),
                    defaultValue = 85f,
                    accent = StudioColors.Cyan,
                    logarithmic = true,
                    onValueChange = { v, commit ->
                        onParamsChange(params.copy(hpfHz = v), commit)
                    },
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 0.dp),
                )
            }
        }

        // Band Chips Bar + Add / Delete
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                activeBands.forEachIndexed { idx, band ->
                    val bandColor = parseEqBandColor(band.color, idx)
                    val isSel = idx == safeSelectedIdx
                    val bg by animateColorAsState(
                        targetValue = if (isSel) bandColor.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.055f),
                        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                        label = "eqBandChipBg_$idx",
                    )
                    TactilePressContainer(
                        onClick = { selectedIdx = idx },
                        pressScale = 0.94f,
                        modifier = Modifier
                            .alpha(if (band.enabled) 1f else 0.48f)
                            .clip(RoundedCornerShape(999.dp))
                            .background(bg, RoundedCornerShape(999.dp)),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 9.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .background(if (band.enabled) bandColor else StudioColors.Dim, CircleShape),
                            )
                            Text(
                                text = "${idx + 1} · ${formatShortHz(band.freqHz)}",
                                style = DspTabularStyle,
                                color = if (isSel) StudioColors.Text else StudioColors.Muted,
                                fontSize = 10.sp,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                }

                if (activeBands.size < 12) {
                    TactilePressContainer(
                        onClick = {
                            val newHex = EQ_BAND_HEX[activeBands.size % EQ_BAND_HEX.size]
                            val next = activeBands + EqBand(
                                enabled = true,
                                freqHz = 1000f,
                                gainDb = 0f,
                                q = 1.0f,
                                filterType = EqFilterType.Peak,
                                color = newHex,
                            )
                            selectedIdx = next.lastIndex
                            onParamsChange(params.copy(bands = next), true)
                        },
                        pressScale = 0.94f,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(StudioColors.Mint.copy(alpha = 0.14f), RoundedCornerShape(999.dp)),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 8.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Adicionar banda",
                                tint = StudioColors.Mint,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "Banda",
                                color = StudioColors.Mint,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            if (activeBands.size > 1) {
                TactilePressContainer(
                    onClick = {
                        val next = activeBands.filterIndexed { i, _ -> i != safeSelectedIdx }
                        selectedIdx = safeSelectedIdx.coerceAtMost(next.lastIndex)
                        draftBands = null
                        onParamsChange(params.copy(bands = next), true)
                    },
                    pressScale = 0.92f,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(StudioColors.Danger.copy(alpha = 0.14f), CircleShape),
                ) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Remover banda",
                            tint = StudioColors.Danger,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        // Selected Band Controls
        if (selectedBand != null) {
            val bandAccent = parseEqBandColor(selectedBand.color, safeSelectedIdx)
            val supportsGain = filterSupportsGain(selectedBand.filterType)

            fun updateSelected(transform: (EqBand) -> EqBand, commit: Boolean) {
                val base = currentBands
                if (safeSelectedIdx !in base.indices) return
                val next = base.toMutableList().also {
                    it[safeSelectedIdx] = transform(it[safeSelectedIdx])
                }
                if (commit) {
                    draftBands = null
                } else {
                    draftBands = next
                }
                onParamsChange(params.copy(bands = next), commit)
            }

            FluidSurface(
                modifier = Modifier.fillMaxWidth(),
                radius = 16.dp,
                containerColor = Color.White.copy(alpha = 0.04f),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DspToggleRow(
                        label = "Ativa",
                        subtitle = "Banda ${safeSelectedIdx + 1} · ${eqFilterShortLabel(selectedBand.filterType)}",
                        checked = selectedBand.enabled,
                        accent = bandAccent,
                        onCheckedChange = { enabled ->
                            updateSelected({ it.copy(enabled = enabled) }, true)
                        },
                    )

                    DspSegmentedChips(
                        options = EqFilterType.entries.map { eqFilterShortLabel(it) to it },
                        selected = selectedBand.filterType,
                        accent = bandAccent,
                        onSelect = { nextType ->
                            updateSelected({ it.copy(filterType = nextType) }, true)
                        },
                    )

                    DspParamSlider(
                        label = "Frequência",
                        value = selectedBand.freqHz,
                        valueRange = 20f..20000f,
                        valueText = formatHz(selectedBand.freqHz),
                        defaultValue = 1000f,
                        accent = bandAccent,
                        logarithmic = true,
                        onValueChange = { v, commit ->
                            updateSelected({ it.copy(freqHz = v) }, commit)
                        },
                    )

                    DspParamSlider(
                        label = "Ganho",
                        value = selectedBand.gainDb,
                        valueRange = -18f..18f,
                        valueText = if (supportsGain) formatSignedDb(selectedBand.gainDb) else "—",
                        defaultValue = 0f,
                        accent = bandAccent,
                        enabled = supportsGain,
                        onValueChange = { v, commit ->
                            updateSelected({ it.copy(gainDb = v) }, commit)
                        },
                    )

                    DspParamSlider(
                        label = "Largura (Q)",
                        value = selectedBand.q,
                        valueRange = 0.2f..12f,
                        valueText = String.format(Locale.US, "%.2f", selectedBand.q),
                        defaultValue = 1.0f,
                        accent = bandAccent,
                        logarithmic = true,
                        onValueChange = { v, commit ->
                            updateSelected({ it.copy(q = v) }, commit)
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun SaturatorEditorCard(
    params: DspParams.Saturator,
    meter: ChannelMeter?,
    onParamsChange: (DspParams, Boolean) -> Unit,
) {
    val accent = StudioColors.Amber
    val peakDb = max(meter?.peakLDb ?: -60f, meter?.peakRDb ?: -60f)
    val rawLevel = ((peakDb + 54f) / 54f).coerceIn(0f, 1f)
    val liveLevel by animateFloatAsState(
        targetValue = rawLevel,
        animationSpec = tween(durationMillis = 85, easing = StudioMotion.EaseOut),
        label = "satLiveLevel",
    )

    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Mode segmented pills
        DspSegmentedChips(
            options = listOf(
                "Tape" to SaturatorType.Tape,
                "Tube" to SaturatorType.Tube,
                "Transistor" to SaturatorType.Transistor,
                "HardClip" to SaturatorType.HardClip,
            ),
            selected = params.satType,
            accent = accent,
            onSelect = { nextType ->
                onParamsChange(params.copy(satType = nextType), true)
            },
        )

        // Waveshaper Transfer Curve Canvas
        FluidSurface(
            modifier = Modifier.fillMaxWidth(),
            radius = 16.dp,
            containerColor = StudioColors.Input.copy(alpha = 0.78f),
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp),
                ) {
                    val padH = 18.dp.toPx()
                    val padV = 14.dp.toPx()
                    val plotLeft = padH
                    val plotTop = padV
                    val plotW = (size.width - padH * 2f).coerceAtLeast(1f)
                    val plotH = (size.height - padV * 2f).coerceAtLeast(1f)
                    val midX = plotLeft + plotW * 0.5f
                    val midY = plotTop + plotH * 0.5f

                    // Crosshair guides
                    drawLine(
                        color = Color.White.copy(alpha = 0.08f),
                        start = Offset(plotLeft, midY),
                        end = Offset(plotLeft + plotW, midY),
                        strokeWidth = 1.dp.toPx(),
                    )
                    drawLine(
                        color = Color.White.copy(alpha = 0.08f),
                        start = Offset(midX, plotTop),
                        end = Offset(midX, plotTop + plotH),
                        strokeWidth = 1.dp.toPx(),
                    )

                    // Unity diagonal dashed guide
                    drawLine(
                        color = Color.White.copy(alpha = 0.22f),
                        start = Offset(plotLeft, plotTop + plotH),
                        end = Offset(plotLeft + plotW, plotTop),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = dashEffect,
                    )

                    // Live waveshaper transfer curve (x in -1..1)
                    val samples = 88
                    val path = Path()
                    for (i in 0..samples) {
                        val xVal = -1f + (i.toFloat() / samples) * 2f
                        val yVal = evalSaturatorTransfer(
                            x = xVal,
                            driveDb = params.driveDb,
                            bias = params.bias,
                            warmth = params.warmth,
                            satType = params.satType,
                        ).coerceIn(-1f, 1f)
                        val px = plotLeft + ((xVal + 1f) * 0.5f) * plotW
                        val py = midY - yVal * (plotH * 0.48f)
                        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }

                    // Soft glow stroke
                    drawPath(
                        path = path,
                        color = accent.copy(alpha = 0.24f),
                        style = Stroke(width = 5.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                    // Primary curve
                    drawPath(
                        path = path,
                        color = accent,
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )

                    // Live input peak pulse dot riding along the curve
                    val dotXVal = liveLevel * 0.96f
                    val dotYVal = evalSaturatorTransfer(
                        x = dotXVal,
                        driveDb = params.driveDb,
                        bias = params.bias,
                        warmth = params.warmth,
                        satType = params.satType,
                    ).coerceIn(-1f, 1f)
                    val dotX = plotLeft + ((dotXVal + 1f) * 0.5f) * plotW
                    val dotY = midY - dotYVal * (plotH * 0.48f)

                    drawCircle(
                        color = accent.copy(alpha = 0.16f + liveLevel * 0.30f),
                        radius = (8.dp.toPx() + liveLevel * 6.dp.toPx()),
                        center = Offset(dotX, dotY),
                    )
                    drawCircle(
                        color = StudioColors.Text,
                        radius = 3.8.dp.toPx(),
                        center = Offset(dotX, dotY),
                    )
                }

                // Minimal corner label
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 10.dp, end = 0.dp, top = 7.dp, bottom = 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "TRANSFER IN → OUT",
                        style = DspTabularStyle,
                        color = StudioColors.Dim,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = String.format(Locale.US, "+%.1f dB", params.driveDb),
                    style = DspTabularStyle,
                    color = accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(start = 0.dp, end = 10.dp, top = 7.dp, bottom = 0.dp),
                )
            }
        }

        // Parameters
        DspParamSlider(
            label = "Drive",
            value = params.driveDb,
            valueRange = 0f..24f,
            valueText = String.format(Locale.US, "%.1f dB", params.driveDb),
            defaultValue = 8f,
            accent = accent,
            onValueChange = { v, commit -> onParamsChange(params.copy(driveDb = v), commit) },
        )

        DspParamSlider(
            label = "Warmth",
            value = params.warmth,
            valueRange = 0f..1f,
            valueText = "${(params.warmth * 100f).roundToInt()}%",
            defaultValue = 0.35f,
            accent = accent,
            onValueChange = { v, commit -> onParamsChange(params.copy(warmth = v), commit) },
        )

        DspParamSlider(
            label = "Tone",
            value = params.toneHz,
            valueRange = 1000f..20000f,
            valueText = formatHz(params.toneHz),
            defaultValue = 16000f,
            accent = accent,
            logarithmic = true,
            onValueChange = { v, commit -> onParamsChange(params.copy(toneHz = v), commit) },
        )

        DspParamSlider(
            label = "Bias",
            value = params.bias,
            valueRange = -1f..1f,
            valueText = String.format(Locale.US, "%+.2f", params.bias),
            defaultValue = 0f,
            accent = accent,
            onValueChange = { v, commit -> onParamsChange(params.copy(bias = v), commit) },
        )

        DspParamSlider(
            label = "Mix",
            value = params.mix,
            valueRange = 0f..1f,
            valueText = "${(params.mix * 100f).roundToInt()}%",
            defaultValue = 0.65f,
            accent = accent,
            onValueChange = { v, commit -> onParamsChange(params.copy(mix = v), commit) },
        )

        DspParamSlider(
            label = "Saída",
            value = params.outputDb,
            valueRange = -18f..12f,
            valueText = formatSignedDb(params.outputDb),
            defaultValue = 0f,
            accent = accent,
            onValueChange = { v, commit -> onParamsChange(params.copy(outputDb = v), commit) },
        )

        DspToggleRow(
            label = "Oversampling 2x",
            subtitle = "Reduz aliasing em drives altos",
            checked = params.oversampling,
            accent = accent,
            onCheckedChange = { enabled ->
                onParamsChange(params.copy(oversampling = enabled), true)
            },
        )
    }
}

@Composable
fun ReverbEditorCard(
    params: DspParams.Reverb,
    meter: ChannelMeter?,
    onParamsChange: (DspParams, Boolean) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    var draftRoomSize by remember { mutableFloatStateOf(-1f) }
    var isDraggingRoom by remember { mutableStateOf(false) }
    var lastSentMs by remember { mutableLongStateOf(0L) }

    val displayedSize = (if (isDraggingRoom && draftRoomSize >= 0f) draftRoomSize else params.roomSize)
        .coerceIn(0.05f, 1f)
    val damp = params.damping.coerceIn(0f, 1f)
    val width = params.width.coerceIn(0f, 1f)
    val info = describeRoom(displayedSize)

    // Smooth accent shifting: Cyan (airy / low damp) -> Mint (balanced) -> Amber (heavily damped)
    val accentTarget = if (damp <= 0.5f) {
        lerp(StudioColors.Cyan, StudioColors.Mint, damp * 2f)
    } else {
        lerp(StudioColors.Mint, StudioColors.Amber, (damp - 0.5f) * 2f)
    }
    val roomAccent by animateColorAsState(
        targetValue = accentTarget,
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "reverbAccent",
    )

    val peakDb = max(meter?.peakLDb ?: -60f, meter?.peakRDb ?: -60f)
    val pulse by animateFloatAsState(
        targetValue = ((peakDb + 54f) / 48f).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 100, easing = StudioMotion.EaseOut),
        label = "reverbPulse",
    )

    val currentParams by rememberUpdatedState(params)
    val currentOnChange by rememberUpdatedState(onParamsChange)
    val dashedGuide = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Interactive 2.5D Perspective Room Canvas
        FluidSurface(
            modifier = Modifier.fillMaxWidth(),
            radius = 16.dp,
            containerColor = StudioColors.Input.copy(alpha = 0.80f),
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(175.dp)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val halfW = (size.width * 0.5f).coerceAtLeast(1f)
                                val halfH = (size.height * 0.5f).coerceAtLeast(1f)

                                fun sizeFromPos(pos: Offset): Float {
                                    val nx = abs((pos.x - halfW) / halfW)
                                    val ny = abs((pos.y - halfH) / halfH)
                                    val raw = (max(nx, ny) * 1.15f).coerceIn(0.05f, 1f)
                                    return (raw * 100f).roundToInt() / 100f
                                }

                                down.consume()
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                isDraggingRoom = true
                                var latestSize = sizeFromPos(down.position)
                                draftRoomSize = latestSize

                                val now0 = System.currentTimeMillis()
                                if (now0 - lastSentMs >= DRAG_THROTTLE_MS) {
                                    lastSentMs = now0
                                    currentOnChange(currentParams.copy(roomSize = latestSize), false)
                                }

                                val pointerId = down.id
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                    if (!change.pressed) {
                                        change.consume()
                                        break
                                    }
                                    change.consume()
                                    latestSize = sizeFromPos(change.position)
                                    draftRoomSize = latestSize

                                    val now = System.currentTimeMillis()
                                    if (now - lastSentMs >= DRAG_THROTTLE_MS) {
                                        lastSentMs = now
                                        currentOnChange(currentParams.copy(roomSize = latestSize), false)
                                    }
                                }

                                isDraggingRoom = false
                                draftRoomSize = -1f
                                currentOnChange(currentParams.copy(roomSize = latestSize), true)
                            }
                        },
                ) {
                    val w = size.width
                    val h = size.height
                    val cx = w * 0.5f
                    val cy = h * 0.52f

                    // Outer room frame scales with roomSize (preserving desktop 2.5D proportions)
                    val outerW = w * (0.28f + displayedSize * 0.62f)
                    val outerH = h * (0.30f + displayedSize * 0.52f)
                    val ox0 = cx - outerW * 0.5f
                    val ox1 = cx + outerW * 0.5f
                    val oy0 = cy - outerH * 0.5f
                    val oy1 = cy + outerH * 0.5f

                    // Inner back wall perspective depth
                    val depthFactor = 0.48f + (1f - displayedSize) * 0.22f
                    val iw = outerW * depthFactor
                    val ih = outerH * depthFactor
                    val ix0 = cx - iw * 0.5f
                    val ix1 = cx + iw * 0.5f
                    val iy0 = cy - ih * 0.5f
                    val iy1 = cy + ih * 0.5f

                    // Floor radial glow polygon
                    val floorPath = Path().apply {
                        moveTo(ix0, iy1)
                        lineTo(ix1, iy1)
                        lineTo(ox1, oy1)
                        lineTo(ox0, oy1)
                        close()
                    }
                    drawPath(
                        path = floorPath,
                        brush = Brush.radialGradient(
                            colors = listOf(
                                roomAccent.copy(alpha = 0.16f + pulse * 0.26f),
                                Color.Transparent,
                            ),
                            center = Offset(cx, cy + outerH * 0.2f),
                            radius = outerW * 0.58f,
                        ),
                    )

                    // Inner back wall fill & outline
                    drawRect(
                        color = roomAccent.copy(alpha = 0.045f + pulse * 0.08f),
                        topLeft = Offset(ix0, iy0),
                        size = Size(iw, ih),
                    )
                    drawRect(
                        color = roomAccent.copy(alpha = 0.42f),
                        topLeft = Offset(ix0, iy0),
                        size = Size(iw, ih),
                        style = Stroke(width = 1.dp.toPx()),
                    )

                    // Perspective corner edges
                    val edgeColor = roomAccent.copy(alpha = 0.42f)
                    val edgeStroke = 0.9.dp.toPx()
                    drawLine(edgeColor, Offset(ox0, oy0), Offset(ix0, iy0), strokeWidth = edgeStroke)
                    drawLine(edgeColor, Offset(ox1, oy0), Offset(ix1, iy0), strokeWidth = edgeStroke)
                    drawLine(edgeColor, Offset(ox0, oy1), Offset(ix0, iy1), strokeWidth = edgeStroke)
                    drawLine(edgeColor, Offset(ox1, oy1), Offset(ix1, iy1), strokeWidth = edgeStroke)

                    // Outer frame
                    drawRoundRect(
                        color = roomAccent.copy(alpha = if (isDraggingRoom) 1f else 0.86f),
                        topLeft = Offset(ox0, oy0),
                        size = Size(outerW, outerH),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                        style = Stroke(width = if (isDraggingRoom) 2.dp.toPx() else 1.5.dp.toPx()),
                    )

                    // Subtle audio pulse rings
                    val ringRadii = floatArrayOf(0.34f, 0.64f, 0.94f)
                    ringRadii.forEachIndexed { idx, r ->
                        val rx = (14.dp.toPx() + width * 28.dp.toPx() + pulse * 22.dp.toPx() + displayedSize * 20.dp.toPx()) * r
                        val ry = (10.dp.toPx() + pulse * 14.dp.toPx() + displayedSize * 14.dp.toPx()) * r
                        val ringAlpha = (0.45f - idx * 0.12f) * (0.45f + params.mix * 0.55f + pulse * 0.35f)
                        drawOval(
                            color = roomAccent.copy(alpha = ringAlpha.coerceIn(0f, 0.85f)),
                            topLeft = Offset(cx - rx, cy - ry),
                            size = Size(rx * 2f, ry * 2f),
                            style = Stroke(
                                width = 1.1.dp.toPx(),
                                pathEffect = if (damp > 0.55f) dashedGuide else null,
                            ),
                        )
                    }

                    // Stereo reflection guides scaling with width
                    val spreadX = 14.dp.toPx() + width * (iw * 0.42f)
                    val refY = cy - ih * 0.12f
                    drawLine(
                        color = roomAccent.copy(alpha = 0.36f),
                        start = Offset(cx, cy),
                        end = Offset(cx - spreadX, refY),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = dashedGuide,
                    )
                    drawLine(
                        color = roomAccent.copy(alpha = 0.36f),
                        start = Offset(cx, cy),
                        end = Offset(cx + spreadX, refY),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = dashedGuide,
                    )
                    val refRadius = 2.6.dp.toPx() + pulse * 1.6.dp.toPx()
                    drawCircle(roomAccent.copy(alpha = 0.85f), refRadius, Offset(cx - spreadX, refY))
                    drawCircle(roomAccent.copy(alpha = 0.85f), refRadius, Offset(cx + spreadX, refY))

                    // Center sound source dot
                    drawCircle(roomAccent, 4.8.dp.toPx() + pulse * 2.5.dp.toPx(), Offset(cx, cy))
                    drawCircle(StudioColors.Input, 2.dp.toPx(), Offset(cx, cy))

                    // Corner resize handles
                    val handleSize = 6.dp.toPx()
                    val halfHandle = handleSize * 0.5f
                    val corners = listOf(
                        Offset(ox0, oy0),
                        Offset(ox1, oy0),
                        Offset(ox0, oy1),
                        Offset(ox1, oy1),
                    )
                    for (corner in corners) {
                        val topLeft = Offset(corner.x - halfHandle, corner.y - halfHandle)
                        drawRoundRect(
                            color = StudioColors.Text,
                            topLeft = topLeft,
                            size = Size(handleSize, handleSize),
                            cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                        )
                        drawRoundRect(
                            color = roomAccent,
                            topLeft = topLeft,
                            size = Size(handleSize, handleSize),
                            cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                            style = Stroke(width = 1.2.dp.toPx()),
                        )
                    }
                }

                // Readout pill showing label, dims, and RT60
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(start = 8.dp, end = 8.dp, top = 7.dp, bottom = 0.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(StudioColors.Panel.copy(alpha = 0.84f))
                        .padding(start = 10.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = info.label,
                        style = DspTabularStyle,
                        color = roomAccent,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    Text(
                        text = "·",
                        color = StudioColors.Dim,
                        fontSize = 9.sp,
                    )
                    Text(
                        text = info.dims,
                        style = DspTabularStyle,
                        color = StudioColors.Muted,
                        fontSize = 9.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "·",
                        color = StudioColors.Dim,
                        fontSize = 9.sp,
                    )
                    Text(
                        text = String.format(Locale.US, "RT60 %.2fs", info.rt60),
                        style = DspTabularStyle,
                        color = StudioColors.Text,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }

                // Subtle bottom drag hint
                Text(
                    text = if (isDraggingRoom) "SOLTE PARA FIXAR" else "ARRASTE PARA REDIMENSIONAR",
                    style = DspTabularStyle,
                    color = if (isDraggingRoom) roomAccent else StudioColors.Dim.copy(alpha = 0.85f),
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 0.dp, end = 0.dp, top = 0.dp, bottom = 5.dp),
                )
            }
        }

        // Quick Room Presets Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            REVERB_PRESETS.forEach { preset ->
                val active = abs(displayedSize - preset.size) < 0.04f
                val bg by animateColorAsState(
                    targetValue = if (active) roomAccent else Color.White.copy(alpha = 0.06f),
                    animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                    label = "reverbPresetBg_${preset.id}",
                )
                val fg by animateColorAsState(
                    targetValue = if (active) StudioColors.AccentFg else StudioColors.Muted,
                    animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                    label = "reverbPresetFg_${preset.id}",
                )
                TactilePressContainer(
                    onClick = {
                        onParamsChange(
                            params.copy(
                                roomSize = preset.size,
                                damping = preset.damp,
                                preDelayMs = preset.preDelayMs,
                                mix = preset.mix,
                            ),
                            true,
                        )
                    },
                    pressScale = 0.94f,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(bg, RoundedCornerShape(10.dp)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 4.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = preset.label,
                            color = fg,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // Sliders
        DspParamSlider(
            label = "Tamanho da sala",
            value = displayedSize,
            valueRange = 0.05f..1f,
            valueText = "${(displayedSize * 100f).roundToInt()}%",
            defaultValue = 0.45f,
            accent = roomAccent,
            onValueChange = { v, commit -> onParamsChange(params.copy(roomSize = v), commit) },
        )

        DspParamSlider(
            label = "Damping (absorção)",
            value = params.damping,
            valueRange = 0f..1f,
            valueText = "${(params.damping * 100f).roundToInt()}%",
            defaultValue = 0.40f,
            accent = roomAccent,
            onValueChange = { v, commit -> onParamsChange(params.copy(damping = v), commit) },
        )

        DspParamSlider(
            label = "Pre-delay",
            value = params.preDelayMs,
            valueRange = 0f..120f,
            valueText = "${params.preDelayMs.roundToInt()} ms",
            defaultValue = 15f,
            accent = roomAccent,
            onValueChange = { v, commit -> onParamsChange(params.copy(preDelayMs = v), commit) },
        )

        DspParamSlider(
            label = "Largura estéreo",
            value = params.width,
            valueRange = 0f..1f,
            valueText = "${(params.width * 100f).roundToInt()}%",
            defaultValue = 0.85f,
            accent = roomAccent,
            onValueChange = { v, commit -> onParamsChange(params.copy(width = v), commit) },
        )

        DspParamSlider(
            label = "Low Cut (wet)",
            value = params.lowCutHz,
            valueRange = 20f..600f,
            valueText = formatHz(params.lowCutHz),
            defaultValue = 120f,
            accent = roomAccent,
            logarithmic = true,
            onValueChange = { v, commit -> onParamsChange(params.copy(lowCutHz = v), commit) },
        )

        DspParamSlider(
            label = "Mix (dry/wet)",
            value = params.mix,
            valueRange = 0f..1f,
            valueText = "${(params.mix * 100f).roundToInt()}%",
            defaultValue = 0.25f,
            accent = roomAccent,
            onValueChange = { v, commit -> onParamsChange(params.copy(mix = v), commit) },
        )
    }
}
