package com.soundflow.remote.ui.dsp

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundflow.remote.model.ChannelMeter
import com.soundflow.remote.model.ChannelStripConfig
import com.soundflow.remote.model.DspParams
import com.soundflow.remote.ui.theme.FluidSurface
import com.soundflow.remote.ui.theme.StudioColors
import com.soundflow.remote.ui.theme.StudioMotion
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

private fun formatMs(ms: Float): String =
    when {
        ms >= 100f -> String.format(Locale.US, "%.0f ms", ms)
        ms >= 10f -> String.format(Locale.US, "%.1f ms", ms)
        else -> String.format(Locale.US, "%.2f ms", ms)
    }

private fun formatPan(pan: Float): String =
    when {
        abs(pan) < 0.02f -> "C"
        pan < 0f -> "L ${(abs(pan) * 100f).roundToInt()}"
        else -> "R ${(pan * 100f).roundToInt()}"
    }

private fun dbToMeterNorm(db: Float): Float =
    ((db.coerceIn(-60f, 0f) + 60f) / 60f).coerceIn(0f, 1f)

@Composable
private fun rememberAxisLabelPaint(align: Paint.Align = Paint.Align.RIGHT): Paint {
    val density = LocalDensity.current
    return remember(density, align) {
        Paint().apply {
            isAntiAlias = true
            typeface = Typeface.MONOSPACE
            textSize = with(density) { 8.5.sp.toPx() }
            textAlign = align
        }
    }
}

@Composable
private fun MiniPeakMeterRow(
    channelLabel: String,
    peakDb: Float,
) {
    val normTarget = dbToMeterNorm(peakDb)
    val animatedFrac by animateFloatAsState(
        targetValue = normTarget,
        animationSpec = tween(durationMillis = 70, easing = StudioMotion.EaseOut),
        label = "miniPeak_$channelLabel",
    )
    val targetColor = when {
        peakDb >= -1f -> StudioColors.Danger
        peakDb >= -6f -> StudioColors.Amber
        else -> StudioColors.Mint
    }
    val barColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(durationMillis = StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "miniPeakColor_$channelLabel",
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = channelLabel,
            style = DspTabularStyle,
            color = StudioColors.Muted,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(12.dp),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(StudioColors.Input.copy(alpha = 0.85f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .graphicsLayer {
                        scaleX = animatedFrac
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }
                    .clip(RoundedCornerShape(999.dp))
                    .background(barColor),
            )
        }
        Text(
            text = if (peakDb <= -59.5f) "-∞ dB" else String.format(Locale.US, "%.1f dB", peakDb),
            style = DspTabularStyle,
            color = if (peakDb > -59.5f) StudioColors.Text else StudioColors.Dim,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(50.dp),
        )
    }
}

/**
 * 1. Gain & Pan Editor
 */
@Composable
fun GainEditorCard(
    params: DspParams.Gain,
    meter: ChannelMeter?,
    onParamsChange: (DspParams, Boolean) -> Unit,
) {
    val peakL = meter?.peakLDb ?: -60f
    val peakR = meter?.peakRDb ?: -60f

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FluidSurface(
            modifier = Modifier.fillMaxWidth(),
            radius = 14.dp,
            containerColor = StudioColors.Input.copy(alpha = 0.55f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Pico Estéreo",
                        color = StudioColors.Muted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = if (params.mono) "MONO" else formatPan(params.pan),
                        style = DspTabularStyle,
                        color = if (params.mono) StudioColors.Amber else StudioColors.Mint,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                MiniPeakMeterRow(channelLabel = "L", peakDb = peakL)
                MiniPeakMeterRow(channelLabel = "R", peakDb = peakR)
            }
        }

        DspParamSlider(
            label = "Ganho",
            value = params.gainDb,
            valueRange = -24f..24f,
            valueText = formatSignedDb(params.gainDb),
            defaultValue = 0f,
            accent = StudioColors.Mint,
            onValueChange = { v, commit -> onParamsChange(params.copy(gainDb = v), commit) },
        )

        DspParamSlider(
            label = "Pan (L / C / R)",
            value = params.pan,
            valueRange = -1f..1f,
            valueText = formatPan(params.pan),
            defaultValue = 0f,
            accent = StudioColors.Cyan,
            enabled = !params.mono,
            onValueChange = { v, commit -> onParamsChange(params.copy(pan = v), commit) },
        )

        DspToggleRow(
            label = "Soma Mono",
            subtitle = "Combina canais L e R no centro",
            checked = params.mono,
            accent = StudioColors.Amber,
            onCheckedChange = { checked -> onParamsChange(params.copy(mono = checked), true) },
        )
    }
}

/**
 * 2. Neural Noise Suppression (RNNoise) Editor
 */
@Composable
fun NoiseSuppressionEditorCard(
    params: DspParams.NoiseSuppression,
    meter: ChannelMeter?,
    onParamsChange: (DspParams, Boolean) -> Unit,
) {
    val livePeakDb = max(meter?.peakLDb ?: -60f, meter?.peakRDb ?: -60f)
    val effectiveAmount = (params.strength * params.mix).coerceIn(0f, 1f)
    val inputNorm by animateFloatAsState(
        targetValue = dbToMeterNorm(livePeakDb),
        animationSpec = tween(durationMillis = 80, easing = StudioMotion.EaseOut),
        label = "rnnoiseInput",
    )
    val attenuationFrac by animateFloatAsState(
        targetValue = effectiveAmount,
        animationSpec = tween(durationMillis = StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "rnnoiseAtten",
    )
    val cyan = StudioColors.Cyan
    val textDim = StudioColors.Dim
    val trackBg = Color.White.copy(alpha = 0.08f)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FluidSurface(
            modifier = Modifier.fillMaxWidth(),
            radius = 14.dp,
            containerColor = StudioColors.Input.copy(alpha = 0.85f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 11.dp, bottom = 11.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(
                                    if (effectiveAmount > 0.02f) cyan else Color.White.copy(alpha = 0.18f),
                                    CircleShape,
                                ),
                        )
                        Text(
                            text = "RNNoise Atenuação",
                            color = StudioColors.Muted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Text(
                        text = "${(effectiveAmount * 100f).roundToInt()}% efetivo",
                        style = DspTabularStyle,
                        color = if (effectiveAmount > 0.02f) cyan else StudioColors.Dim,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                // Dual-layer visualizer: live input envelope vs gentle neural attenuation veil
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp),
                ) {
                    val w = size.width
                    val h = size.height
                    val radius = CornerRadius(6.dp.toPx(), 6.dp.toPx())

                    // Base track
                    val barH = 10.dp.toPx()
                    val topBarY = 2.dp.toPx()
                    drawRoundRect(
                        color = trackBg,
                        topLeft = Offset(0f, topBarY),
                        size = Size(w, barH),
                        cornerRadius = radius,
                    )

                    // Live input level fill
                    if (inputNorm > 0.005f) {
                        drawRoundRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    cyan.copy(alpha = 0.35f),
                                    cyan.copy(alpha = 0.85f),
                                ),
                                endX = w * inputNorm,
                            ),
                            topLeft = Offset(0f, topBarY),
                            size = Size(w * inputNorm, barH),
                            cornerRadius = radius,
                        )
                    }

                    // Gentle suppression amount bar (anchored right-to-left)
                    val attenY = topBarY + barH + 8.dp.toPx()
                    val attenH = 6.dp.toPx()
                    val attenRadius = CornerRadius(999f, 999f)
                    drawRoundRect(
                        color = trackBg,
                        topLeft = Offset(0f, attenY),
                        size = Size(w, attenH),
                        cornerRadius = attenRadius,
                    )
                    val attenW = (w * attenuationFrac).coerceIn(0f, w)
                    if (attenW > 1f) {
                        drawRoundRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    cyan.copy(alpha = 0.25f),
                                    cyan.copy(alpha = 0.90f),
                                ),
                                startX = w - attenW,
                                endX = w,
                            ),
                            topLeft = Offset(w - attenW, attenY),
                            size = Size(attenW, attenH),
                            cornerRadius = attenRadius,
                        )
                    }
                    // Subtle reference ticks
                    val tickColor = textDim.copy(alpha = 0.35f)
                    for (step in 1..3) {
                        val tx = w * (step / 4f)
                        drawLine(
                            color = tickColor,
                            start = Offset(tx, topBarY + barH + 2.dp.toPx()),
                            end = Offset(tx, attenY - 2.dp.toPx()),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (livePeakDb <= -59.5f) "Entrada: -∞ dB" else String.format(Locale.US, "Entrada: %.1f dB", livePeakDb),
                        style = DspTabularStyle,
                        color = StudioColors.Dim,
                        fontSize = 10.sp,
                    )
                    Text(
                        text = "Redução estimada: -${(effectiveAmount * 28f).roundToInt()} dB",
                        style = DspTabularStyle,
                        color = StudioColors.Muted,
                        fontSize = 10.sp,
                    )
                }
            }
        }

        DspParamSlider(
            label = "Força",
            value = params.strength,
            valueRange = 0f..1f,
            valueText = "${(params.strength * 100f).roundToInt()}%",
            defaultValue = 0.85f,
            accent = cyan,
            onValueChange = { v, commit -> onParamsChange(params.copy(strength = v), commit) },
        )

        DspParamSlider(
            label = "Mix (Dry / Wet)",
            value = params.mix,
            valueRange = 0f..1f,
            valueText = "${(params.mix * 100f).roundToInt()}%",
            defaultValue = 1f,
            accent = cyan,
            onValueChange = { v, commit -> onParamsChange(params.copy(mix = v), commit) },
        )
    }
}

/**
 * 3. Noise Gate / Downward Expander Editor
 */
@Composable
fun GateEditorCard(
    params: DspParams.Gate,
    nodeId: String,
    channelId: String,
    channels: List<ChannelStripConfig>,
    meter: ChannelMeter?,
    onParamsChange: (DspParams, Boolean) -> Unit,
) {
    val isOpen = meter?.gateOpen != false
    val grDb = meter?.dspGrDb?.get(nodeId) ?: 0f

    val pillBg by animateColorAsState(
        targetValue = if (isOpen) StudioColors.Mint.copy(alpha = 0.16f) else StudioColors.Amber.copy(alpha = 0.18f),
        animationSpec = tween(durationMillis = StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "gatePillBg",
    )
    val pillFg by animateColorAsState(
        targetValue = if (isOpen) StudioColors.Mint else StudioColors.Amber,
        animationSpec = tween(durationMillis = StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "gatePillFg",
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(pillBg)
                    .padding(start = 10.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(pillFg, CircleShape),
                )
                Text(
                    text = if (isOpen) "ABERTO" else "FECHADO",
                    style = DspTabularStyle,
                    color = pillFg,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            LiveGrMeterBar(
                grDb = grDb,
                accent = StudioColors.Amber,
                maxGrDb = 60f,
                modifier = Modifier.weight(1f),
            )
        }

        DspParamSlider(
            label = "Threshold",
            value = params.thresholdDb,
            valueRange = -80f..0f,
            valueText = formatSignedDb(params.thresholdDb),
            defaultValue = -38f,
            accent = StudioColors.Amber,
            onValueChange = { v, commit -> onParamsChange(params.copy(thresholdDb = v), commit) },
        )

        DspParamSlider(
            label = "Range (Atenuação)",
            value = params.rangeDb,
            valueRange = -80f..0f,
            valueText = formatSignedDb(params.rangeDb),
            defaultValue = -80f,
            accent = StudioColors.Amber,
            onValueChange = { v, commit -> onParamsChange(params.copy(rangeDb = v), commit) },
        )

        DspParamSlider(
            label = "Attack",
            value = params.attackMs,
            valueRange = 0.5f..100f,
            valueText = formatMs(params.attackMs),
            defaultValue = 8f,
            accent = StudioColors.Amber,
            logarithmic = true,
            onValueChange = { v, commit -> onParamsChange(params.copy(attackMs = v), commit) },
        )

        DspParamSlider(
            label = "Hold",
            value = params.holdMs,
            valueRange = 0f..1000f,
            valueText = formatMs(params.holdMs),
            defaultValue = 250f,
            accent = StudioColors.Amber,
            onValueChange = { v, commit -> onParamsChange(params.copy(holdMs = v), commit) },
        )

        DspParamSlider(
            label = "Release",
            value = params.releaseMs,
            valueRange = 10f..1500f,
            valueText = formatMs(params.releaseMs),
            defaultValue = 220f,
            accent = StudioColors.Amber,
            logarithmic = true,
            onValueChange = { v, commit -> onParamsChange(params.copy(releaseMs = v), commit) },
        )

        DspParamSlider(
            label = "Hysteresis",
            value = params.hysteresisDb,
            valueRange = 0f..12f,
            valueText = String.format(Locale.US, "%.1f dB", params.hysteresisDb),
            defaultValue = 2f,
            accent = StudioColors.Amber,
            onValueChange = { v, commit -> onParamsChange(params.copy(hysteresisDb = v), commit) },
        )

        DspToggleRow(
            label = "Expansor Suave (Downward)",
            subtitle = "Atenuação gradual abaixo do threshold",
            checked = params.downwardExpander,
            accent = StudioColors.Amber,
            onCheckedChange = { checked ->
                onParamsChange(params.copy(downwardExpander = checked), true)
            },
        )

        DspParamSlider(
            label = "Sidechain HPF",
            value = params.sidechainHpHz,
            valueRange = 20f..2000f,
            valueText = formatHz(params.sidechainHpHz),
            defaultValue = 80f,
            accent = StudioColors.Amber,
            logarithmic = true,
            onValueChange = { v, commit -> onParamsChange(params.copy(sidechainHpHz = v), commit) },
        )

        DspParamSlider(
            label = "Sidechain LPF",
            value = params.sidechainLpHz,
            valueRange = 1000f..20000f,
            valueText = formatHz(params.sidechainLpHz),
            defaultValue = 16000f,
            accent = StudioColors.Amber,
            logarithmic = true,
            onValueChange = { v, commit -> onParamsChange(params.copy(sidechainLpHz = v), commit) },
        )

        SidechainChannelPicker(
            channels = channels,
            currentChannelId = channelId,
            selectedSourceId = params.sidechainSourceId,
            accent = StudioColors.Amber,
            onSelect = { sourceId ->
                onParamsChange(params.copy(sidechainSourceId = sourceId), true)
            },
        )
    }
}

/**
 * 4. Compressor Editor with live knee/ratio transfer curve
 */
@Composable
fun CompressorEditorCard(
    params: DspParams.Compressor,
    nodeId: String,
    channelId: String,
    channels: List<ChannelStripConfig>,
    meter: ChannelMeter?,
    onParamsChange: (DspParams, Boolean) -> Unit,
) {
    val grDb = meter?.dspGrDb?.get(nodeId) ?: 0f
    val rawInDb = max(meter?.peakLDb ?: -60f, meter?.peakRDb ?: -60f).coerceIn(-60f, 0f)
    val liveInDb by animateFloatAsState(
        targetValue = rawInDb,
        animationSpec = tween(durationMillis = 65, easing = StudioMotion.EaseOut),
        label = "compLiveIn",
    )

    val rightPaint = rememberAxisLabelPaint(Paint.Align.RIGHT)
    val centerPaint = rememberAxisLabelPaint(Paint.Align.CENTER)
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 7f), 0f) }
    val guideDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(5f, 6f), 0f) }
    val curvePath = remember { Path() }
    val fillPath = remember { Path() }

    val purple = StudioColors.Purple
    val dimColor = StudioColors.Dim
    val inputBg = StudioColors.Input

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(StudioColors.Input.copy(alpha = 0.85f)),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 10.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            ) {
                val padLeft = 26.dp.toPx()
                val padBottom = 14.dp.toPx()
                val plotW = (size.width - padLeft).coerceAtLeast(1f)
                val plotH = (size.height - padBottom).coerceAtLeast(1f)

                fun xOf(db: Float): Float = padLeft + ((db.coerceIn(-60f, 0f) + 60f) / 60f) * plotW
                fun yOf(db: Float): Float = (1f - (db.coerceIn(-60f, 0f) + 60f) / 60f) * plotH

                // Grid lines (-60..0 dB)
                val gridColor = Color.White.copy(alpha = 0.06f)
                rightPaint.color = dimColor.copy(alpha = 0.78f).toArgb()
                centerPaint.color = dimColor.copy(alpha = 0.78f).toArgb()
                val ticks = listOf(-60, -48, -36, -24, -12, 0)
                ticks.forEach { t ->
                    val tf = t.toFloat()
                    val gx = xOf(tf)
                    val gy = yOf(tf)
                    drawLine(
                        color = gridColor,
                        start = Offset(padLeft, gy),
                        end = Offset(padLeft + plotW, gy),
                        strokeWidth = 1.dp.toPx(),
                    )
                    drawLine(
                        color = gridColor,
                        start = Offset(gx, 0f),
                        end = Offset(gx, plotH),
                        strokeWidth = 1.dp.toPx(),
                    )
                    if (t == -48 || t == -36 || t == -24 || t == -12 || t == 0) {
                        drawContext.canvas.nativeCanvas.drawText(
                            "$t",
                            padLeft - 5.dp.toPx(),
                            gy + 3.dp.toPx(),
                            rightPaint,
                        )
                        drawContext.canvas.nativeCanvas.drawText(
                            "$t",
                            gx,
                            plotH + 11.dp.toPx(),
                            centerPaint,
                        )
                    }
                }

                // Unity dashed diagonal
                drawLine(
                    color = Color.White.copy(alpha = 0.18f),
                    start = Offset(xOf(-60f), yOf(-60f)),
                    end = Offset(xOf(0f), yOf(0f)),
                    strokeWidth = 1.2.dp.toPx(),
                    pathEffect = dashEffect,
                )

                // Threshold guide lines
                val thrX = xOf(params.thresholdDb)
                val thrY = yOf(params.thresholdDb)
                drawLine(
                    color = purple.copy(alpha = 0.42f),
                    start = Offset(thrX, 0f),
                    end = Offset(thrX, plotH),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = guideDashEffect,
                )
                drawLine(
                    color = purple.copy(alpha = 0.25f),
                    start = Offset(padLeft, thrY),
                    end = Offset(thrX, thrY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = guideDashEffect,
                )

                // Transfer curve + reduction zone fill between unity and curve
                curvePath.reset()
                fillPath.reset()
                val steps = 96
                for (i in 0..steps) {
                    val inDb = -60f + (i.toFloat() / steps) * 60f
                    val outDb = evalCompressorTransferDb(inDb, params.thresholdDb, params.ratio, params.kneeDb)
                    val cx = xOf(inDb)
                    val cy = yOf(outDb)
                    if (i == 0) {
                        curvePath.moveTo(cx, cy)
                        fillPath.moveTo(cx, cy)
                    } else {
                        curvePath.lineTo(cx, cy)
                        fillPath.lineTo(cx, cy)
                    }
                }
                for (i in steps downTo 0) {
                    val inDb = -60f + (i.toFloat() / steps) * 60f
                    fillPath.lineTo(xOf(inDb), yOf(inDb))
                }
                fillPath.close()

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            purple.copy(alpha = 0.28f),
                            purple.copy(alpha = 0.04f),
                        ),
                    ),
                )
                drawPath(
                    path = curvePath,
                    color = purple,
                    style = Stroke(
                        width = 2.4.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )

                // Threshold anchor node
                drawCircle(
                    color = purple.copy(alpha = 0.35f),
                    radius = 5.5.dp.toPx(),
                    center = Offset(thrX, yOf(evalCompressorTransferDb(params.thresholdDb, params.thresholdDb, params.ratio, params.kneeDb))),
                )

                // Live input dot on curve
                val liveOutDb = evalCompressorTransferDb(liveInDb, params.thresholdDb, params.ratio, params.kneeDb)
                val dotCenter = Offset(xOf(liveInDb), yOf(liveOutDb))
                val isCompressing = liveInDb > (params.thresholdDb - params.kneeDb * 0.5f) || abs(grDb) > 0.2f
                if (liveInDb > -59.5f) {
                    if (isCompressing) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(purple.copy(alpha = 0.55f), Color.Transparent),
                                center = dotCenter,
                                radius = 14.dp.toPx(),
                            ),
                            radius = 14.dp.toPx(),
                            center = dotCenter,
                        )
                    }
                    drawCircle(
                        color = if (isCompressing) purple else Color.White.copy(alpha = 0.85f),
                        radius = 4.2.dp.toPx(),
                        center = dotCenter,
                    )
                    drawCircle(
                        color = inputBg,
                        radius = 1.8.dp.toPx(),
                        center = dotCenter,
                    )
                }
            }
        }

        LiveGrMeterBar(
            grDb = grDb,
            accent = purple,
            maxGrDb = 24f,
        )

        DspParamSlider(
            label = "Threshold",
            value = params.thresholdDb,
            valueRange = -60f..0f,
            valueText = formatSignedDb(params.thresholdDb),
            defaultValue = -20f,
            accent = purple,
            onValueChange = { v, commit -> onParamsChange(params.copy(thresholdDb = v), commit) },
        )

        DspParamSlider(
            label = "Ratio",
            value = params.ratio,
            valueRange = 1f..20f,
            valueText = String.format(Locale.US, "%.1f:1", params.ratio),
            defaultValue = 3.5f,
            accent = purple,
            logarithmic = true,
            onValueChange = { v, commit -> onParamsChange(params.copy(ratio = v), commit) },
        )

        DspParamSlider(
            label = "Attack",
            value = params.attackMs,
            valueRange = 0.5f..200f,
            valueText = formatMs(params.attackMs),
            defaultValue = 10f,
            accent = purple,
            logarithmic = true,
            onValueChange = { v, commit -> onParamsChange(params.copy(attackMs = v), commit) },
        )

        DspParamSlider(
            label = "Release",
            value = params.releaseMs,
            valueRange = 10f..1500f,
            valueText = formatMs(params.releaseMs),
            defaultValue = 120f,
            accent = purple,
            logarithmic = true,
            onValueChange = { v, commit -> onParamsChange(params.copy(releaseMs = v), commit) },
        )

        DspParamSlider(
            label = "Knee",
            value = params.kneeDb,
            valueRange = 0f..24f,
            valueText = String.format(Locale.US, "%.1f dB", params.kneeDb),
            defaultValue = 6f,
            accent = purple,
            onValueChange = { v, commit -> onParamsChange(params.copy(kneeDb = v), commit) },
        )

        DspParamSlider(
            label = "Makeup Gain",
            value = params.makeupDb,
            valueRange = -12f..24f,
            valueText = if (params.autoMakeup) "AUTO" else formatSignedDb(params.makeupDb),
            defaultValue = 2f,
            accent = purple,
            enabled = !params.autoMakeup,
            onValueChange = { v, commit -> onParamsChange(params.copy(makeupDb = v), commit) },
        )

        DspToggleRow(
            label = "Auto Makeup",
            subtitle = "Compensa o ganho reduzido automaticamente",
            checked = params.autoMakeup,
            accent = purple,
            onCheckedChange = { checked -> onParamsChange(params.copy(autoMakeup = checked), true) },
        )

        DspParamSlider(
            label = "Sidechain HPF",
            value = params.sidechainHpHz,
            valueRange = 20f..2000f,
            valueText = formatHz(params.sidechainHpHz),
            defaultValue = 20f,
            accent = purple,
            logarithmic = true,
            onValueChange = { v, commit -> onParamsChange(params.copy(sidechainHpHz = v), commit) },
        )

        DspParamSlider(
            label = "Sidechain LPF",
            value = params.sidechainLpHz,
            valueRange = 1000f..20000f,
            valueText = formatHz(params.sidechainLpHz),
            defaultValue = 20000f,
            accent = purple,
            logarithmic = true,
            onValueChange = { v, commit -> onParamsChange(params.copy(sidechainLpHz = v), commit) },
        )

        SidechainChannelPicker(
            channels = channels,
            currentChannelId = channelId,
            selectedSourceId = params.sidechainSourceId,
            accent = purple,
            onSelect = { sourceId ->
                onParamsChange(params.copy(sidechainSourceId = sourceId), true)
            },
        )
    }
}

/**
 * 5. Brickwall Limiter Editor
 */
@Composable
fun LimiterEditorCard(
    params: DspParams.Limiter,
    nodeId: String,
    meter: ChannelMeter?,
    onParamsChange: (DspParams, Boolean) -> Unit,
) {
    val grDb = meter?.dspGrDb?.get(nodeId) ?: 0f
    val rawInDb = max(meter?.peakLDb ?: -60f, meter?.peakRDb ?: -60f).coerceIn(-60f, 0f)
    val liveInDb by animateFloatAsState(
        targetValue = rawInDb,
        animationSpec = tween(durationMillis = 60, easing = StudioMotion.EaseOut),
        label = "limiterLiveIn",
    )

    val rightPaint = rememberAxisLabelPaint(Paint.Align.RIGHT)
    val centerPaint = rememberAxisLabelPaint(Paint.Align.CENTER)
    val leftPaint = rememberAxisLabelPaint(Paint.Align.LEFT)
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 7f), 0f) }
    val ceilDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f) }
    val curvePath = remember { Path() }
    val clampZonePath = remember { Path() }

    val danger = StudioColors.Danger
    val dimColor = StudioColors.Dim
    val inputBg = StudioColors.Input

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(StudioColors.Input.copy(alpha = 0.85f)),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 10.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            ) {
                val padLeft = 26.dp.toPx()
                val padBottom = 14.dp.toPx()
                val plotW = (size.width - padLeft).coerceAtLeast(1f)
                val plotH = (size.height - padBottom).coerceAtLeast(1f)

                fun xOf(db: Float): Float = padLeft + ((db.coerceIn(-60f, 0f) + 60f) / 60f) * plotW
                fun yOf(db: Float): Float = (1f - (db.coerceIn(-60f, 0f) + 60f) / 60f) * plotH

                val gridColor = Color.White.copy(alpha = 0.06f)
                rightPaint.color = dimColor.copy(alpha = 0.78f).toArgb()
                centerPaint.color = dimColor.copy(alpha = 0.78f).toArgb()
                leftPaint.color = danger.copy(alpha = 0.90f).toArgb()

                listOf(-60, -48, -36, -24, -12, 0).forEach { t ->
                    val tf = t.toFloat()
                    val gx = xOf(tf)
                    val gy = yOf(tf)
                    drawLine(gridColor, Offset(padLeft, gy), Offset(padLeft + plotW, gy), 1.dp.toPx())
                    drawLine(gridColor, Offset(gx, 0f), Offset(gx, plotH), 1.dp.toPx())
                    if (t == -48 || t == -36 || t == -24 || t == -12 || t == 0) {
                        drawContext.canvas.nativeCanvas.drawText("$t", padLeft - 5.dp.toPx(), gy + 3.dp.toPx(), rightPaint)
                        drawContext.canvas.nativeCanvas.drawText("$t", gx, plotH + 11.dp.toPx(), centerPaint)
                    }
                }

                // Unity dashed diagonal
                drawLine(
                    color = Color.White.copy(alpha = 0.18f),
                    start = Offset(xOf(-60f), yOf(-60f)),
                    end = Offset(xOf(0f), yOf(0f)),
                    strokeWidth = 1.2.dp.toPx(),
                    pathEffect = dashEffect,
                )

                val ceiling = params.ceilingDb.coerceIn(-24f, 0f)
                val ceilY = yOf(ceiling)
                val ceilX = xOf(ceiling)

                // Shaded limiting zone above ceiling
                clampZonePath.reset()
                clampZonePath.moveTo(ceilX, ceilY)
                clampZonePath.lineTo(xOf(0f), yOf(0f))
                clampZonePath.lineTo(xOf(0f), ceilY)
                clampZonePath.close()
                drawPath(
                    path = clampZonePath,
                    color = danger.copy(alpha = 0.18f),
                )

                // Ceiling reference dashed line
                drawLine(
                    color = danger.copy(alpha = 0.55f),
                    start = Offset(padLeft, ceilY),
                    end = Offset(padLeft + plotW, ceilY),
                    strokeWidth = 1.1.dp.toPx(),
                    pathEffect = ceilDashEffect,
                )
                drawContext.canvas.nativeCanvas.drawText(
                    "TETO ${String.format(Locale.US, "%.1f dB", ceiling)}",
                    padLeft + 4.dp.toPx(),
                    (ceilY - 4.dp.toPx()).coerceAtLeast(10.dp.toPx()),
                    leftPaint,
                )

                // Brickwall transfer curve
                curvePath.reset()
                curvePath.moveTo(xOf(-60f), yOf(-60f))
                curvePath.lineTo(ceilX, ceilY)
                curvePath.lineTo(xOf(0f), ceilY)
                drawPath(
                    path = curvePath,
                    color = danger,
                    style = Stroke(
                        width = 2.4.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )

                // Live input dot
                val liveOutDb = min(liveInDb, ceiling)
                val dotCenter = Offset(xOf(liveInDb), yOf(liveOutDb))
                val isLimiting = liveInDb >= ceiling - 0.5f || abs(grDb) > 0.2f
                if (liveInDb > -59.5f) {
                    if (isLimiting) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(danger.copy(alpha = 0.6f), Color.Transparent),
                                center = dotCenter,
                                radius = 15.dp.toPx(),
                            ),
                            radius = 15.dp.toPx(),
                            center = dotCenter,
                        )
                    }
                    drawCircle(
                        color = if (isLimiting) danger else Color.White.copy(alpha = 0.85f),
                        radius = 4.2.dp.toPx(),
                        center = dotCenter,
                    )
                    drawCircle(
                        color = inputBg,
                        radius = 1.8.dp.toPx(),
                        center = dotCenter,
                    )
                }
            }
        }

        LiveGrMeterBar(
            grDb = grDb,
            accent = danger,
            maxGrDb = 18f,
        )

        DspParamSlider(
            label = "Ceiling",
            value = params.ceilingDb,
            valueRange = -24f..0f,
            valueText = formatSignedDb(params.ceilingDb),
            defaultValue = -1f,
            accent = danger,
            onValueChange = { v, commit -> onParamsChange(params.copy(ceilingDb = v), commit) },
        )

        DspParamSlider(
            label = "Release",
            value = params.releaseMs,
            valueRange = 10f..500f,
            valueText = formatMs(params.releaseMs),
            defaultValue = 60f,
            accent = danger,
            logarithmic = true,
            onValueChange = { v, commit -> onParamsChange(params.copy(releaseMs = v), commit) },
        )
    }
}

/**
 * 6. De-Esser Editor with live sibilance ducking bell curve
 */
@Composable
fun DeEsserEditorCard(
    params: DspParams.DeEsser,
    nodeId: String,
    meter: ChannelMeter?,
    onParamsChange: (DspParams, Boolean) -> Unit,
) {
    val grDb = meter?.dspGrDb?.get(nodeId) ?: 0f
    val clampedGr = abs(min(0f, grDb)).coerceIn(0f, 24f)
    val maxDuckDb = abs(params.rangeDb).coerceIn(0f, 24f)
    val activeDuckDb by animateFloatAsState(
        targetValue = clampedGr,
        animationSpec = tween(durationMillis = 70, easing = StudioMotion.EaseOut),
        label = "deEsserDuck",
    )

    val rightPaint = rememberAxisLabelPaint(Paint.Align.RIGHT)
    val centerPaint = rememberAxisLabelPaint(Paint.Align.CENTER)
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }
    val targetPath = remember { Path() }
    val activePath = remember { Path() }
    val activeFillPath = remember { Path() }

    val amber = StudioColors.Amber
    val dimColor = StudioColors.Dim
    val inputBg = StudioColors.Input

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(StudioColors.Input.copy(alpha = 0.85f)),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 10.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
            ) {
                val padLeft = 26.dp.toPx()
                val padBottom = 14.dp.toPx()
                val plotW = (size.width - padLeft).coerceAtLeast(1f)
                val plotH = (size.height - padBottom).coerceAtLeast(1f)

                val minHz = 1000f
                val maxHz = 20000f
                val logSpan = ln(maxHz / minHz)

                fun xOfHz(hz: Float): Float {
                    val f = hz.coerceIn(minHz, maxHz)
                    return padLeft + (ln(f / minHz) / logSpan) * plotW
                }

                fun yOfDb(db: Float): Float {
                    // Range: +3 dB at top to -24 dB at bottom
                    val norm = (db.coerceIn(-24f, 3f) + 24f) / 27f
                    return (1f - norm) * plotH
                }

                val gridColor = Color.White.copy(alpha = 0.06f)
                rightPaint.color = dimColor.copy(alpha = 0.78f).toArgb()
                centerPaint.color = dimColor.copy(alpha = 0.78f).toArgb()

                listOf(0, -6, -12, -18, -24).forEach { db ->
                    val gy = yOfDb(db.toFloat())
                    drawLine(
                        color = if (db == 0) Color.White.copy(alpha = 0.22f) else gridColor,
                        start = Offset(padLeft, gy),
                        end = Offset(padLeft + plotW, gy),
                        strokeWidth = 1.dp.toPx(),
                    )
                    drawContext.canvas.nativeCanvas.drawText(
                        if (db == 0) "0" else "$db",
                        padLeft - 5.dp.toPx(),
                        gy + 3.dp.toPx(),
                        rightPaint,
                    )
                }

                listOf(1000f, 2000f, 4000f, 6000f, 10000f, 16000f).forEach { hz ->
                    val gx = xOfHz(hz)
                    drawLine(gridColor, Offset(gx, 0f), Offset(gx, plotH), 1.dp.toPx())
                    val label = if (hz >= 1000f) "${(hz / 1000f).roundToInt()}k" else "${hz.roundToInt()}"
                    drawContext.canvas.nativeCanvas.drawText(label, gx, plotH + 11.dp.toPx(), centerPaint)
                }

                val centerHz = params.freqHz.coerceIn(2000f, 12000f)
                val sigma = 0.28f
                val zeroY = yOfDb(0f)

                // Max range dashed bell envelope
                targetPath.reset()
                activePath.reset()
                activeFillPath.reset()
                activeFillPath.moveTo(padLeft, zeroY)

                val steps = 96
                for (i in 0..steps) {
                    val norm = i.toFloat() / steps
                    val hz = minHz * (maxHz / minHz).toDouble().pow(norm.toDouble()).toFloat()
                    val dist = ln(hz / centerHz) / sigma
                    val bell = exp(-0.5f * dist * dist)
                    val cx = xOfHz(hz)
                    val targetY = yOfDb(-maxDuckDb * bell)
                    val activeY = yOfDb(-activeDuckDb * bell)

                    if (i == 0) {
                        targetPath.moveTo(cx, targetY)
                        activePath.moveTo(cx, activeY)
                    } else {
                        targetPath.lineTo(cx, targetY)
                        activePath.lineTo(cx, activeY)
                    }
                    activeFillPath.lineTo(cx, activeY)
                }
                activeFillPath.lineTo(padLeft + plotW, zeroY)
                activeFillPath.close()

                // Max range dashed envelope
                drawPath(
                    path = targetPath,
                    color = amber.copy(alpha = 0.42f),
                    style = Stroke(width = 1.4.dp.toPx(), pathEffect = dashEffect),
                )

                // Live ducking fill + solid curve
                if (activeDuckDb > 0.1f) {
                    drawPath(
                        path = activeFillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                amber.copy(alpha = 0.12f),
                                amber.copy(alpha = 0.36f),
                            ),
                            startY = zeroY,
                            endY = yOfDb(-max(activeDuckDb, 6f)),
                        ),
                    )
                }
                drawPath(
                    path = activePath,
                    color = if (activeDuckDb > 0.15f) amber else Color.White.copy(alpha = 0.72f),
                    style = Stroke(
                        width = 2.4.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )

                // Center frequency marker
                val centerX = xOfHz(centerHz)
                drawLine(
                    color = amber.copy(alpha = 0.35f),
                    start = Offset(centerX, 0f),
                    end = Offset(centerX, plotH),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dashEffect,
                )
                val activeCenterY = yOfDb(-activeDuckDb)
                if (activeDuckDb > 0.2f) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(amber.copy(alpha = 0.55f), Color.Transparent),
                            center = Offset(centerX, activeCenterY),
                            radius = 14.dp.toPx(),
                        ),
                        radius = 14.dp.toPx(),
                        center = Offset(centerX, activeCenterY),
                    )
                }
                drawCircle(
                    color = amber,
                    radius = 4.2.dp.toPx(),
                    center = Offset(centerX, activeCenterY),
                )
                drawCircle(
                    color = StudioColors.Input,
                    radius = 1.8.dp.toPx(),
                    center = Offset(centerX, activeCenterY),
                )
            }
        }

        LiveGrMeterBar(
            grDb = grDb,
            label = "Redução de Sibilância",
            accent = amber,
            maxGrDb = 18f,
        )

        DspParamSlider(
            label = "Frequência",
            value = params.freqHz,
            valueRange = 2000f..12000f,
            valueText = formatHz(params.freqHz),
            defaultValue = 6500f,
            accent = amber,
            logarithmic = true,
            onValueChange = { v, commit -> onParamsChange(params.copy(freqHz = v), commit) },
        )

        DspParamSlider(
            label = "Threshold",
            value = params.thresholdDb,
            valueRange = -60f..0f,
            valueText = formatSignedDb(params.thresholdDb),
            defaultValue = -24f,
            accent = amber,
            onValueChange = { v, commit -> onParamsChange(params.copy(thresholdDb = v), commit) },
        )

        DspParamSlider(
            label = "Range",
            value = params.rangeDb,
            valueRange = -24f..0f,
            valueText = formatSignedDb(params.rangeDb),
            defaultValue = -12f,
            accent = amber,
            onValueChange = { v, commit -> onParamsChange(params.copy(rangeDb = v), commit) },
        )
    }
}
