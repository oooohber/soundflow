package com.soundflow.remote.ui.dsp

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundflow.remote.model.ChannelStripConfig
import com.soundflow.remote.model.EqBand
import com.soundflow.remote.model.EqFilterType
import com.soundflow.remote.model.SaturatorType
import com.soundflow.remote.ui.theme.FluidSurface
import com.soundflow.remote.ui.theme.StudioColors
import com.soundflow.remote.ui.theme.StudioMotion
import com.soundflow.remote.ui.theme.TactilePressContainer
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

val DspTabularStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontFeatureSettings = "tnum",
)

data class DspKindMeta(
    val kind: String,
    val label: String,
    val shortLabel: String,
    val description: String,
)

val ALL_DSP_KINDS: List<DspKindMeta> = listOf(
    DspKindMeta("Gain", "Gain & Pan", "GAIN", "Ganho limpo, balanço L/R e soma mono"),
    DspKindMeta("NoiseSuppression", "Noise Suppression", "RNNOISE", "Redução neural de ruído de fundo em tempo real"),
    DspKindMeta("Gate", "Noise Gate", "GATE", "Corta ruído abaixo do limite com hold e sidechain"),
    DspKindMeta("Eq", "Parametric EQ", "EQ", "Equalizador de até 12 bandas com 8 tipos de filtro"),
    DspKindMeta("Compressor", "Compressor", "COMP", "Controla dinâmica com joelho, makeup e sidechain"),
    DspKindMeta("DeEsser", "De-Esser", "DE-ESS", "Suaviza sibilância aguda (S/T) na voz"),
    DspKindMeta("Saturator", "Saturator", "SAT", "Harmônicos Tape, Tube, Transistor ou HardClip"),
    DspKindMeta("Reverb", "Reverb", "REVERB", "Ambiência estéreo com tamanho de sala e damping"),
    DspKindMeta("Limiter", "Limiter", "LIMIT", "Teto brickwall para evitar clipping"),
)

fun dspKindMeta(kind: String): DspKindMeta =
    ALL_DSP_KINDS.firstOrNull { it.kind == kind }
        ?: DspKindMeta(kind, kind, kind.uppercase(Locale.US), "Processamento DSP")

fun dspKindAccent(kind: String): Color = when (kind) {
    "Gain" -> StudioColors.Text
    "NoiseSuppression" -> StudioColors.Cyan
    "Gate" -> StudioColors.Amber
    "Eq" -> StudioColors.Cyan
    "Compressor" -> StudioColors.Purple
    "DeEsser" -> StudioColors.Amber
    "Saturator" -> StudioColors.Amber
    "Reverb" -> StudioColors.Mint
    "Limiter" -> StudioColors.Danger
    else -> StudioColors.Mint
}

val EQ_BAND_COLORS: List<Color> = listOf(
    Color(0xFF3B82F6),
    Color(0xFFA855F7),
    Color(0xFFC084FC),
    Color(0xFFEF4444),
    Color(0xFF2CE5A7),
    Color(0xFFF59E0B),
    Color(0xFF18BFFF),
    Color(0xFFEC4899),
)

val EQ_BAND_HEX: List<String> = listOf(
    "#3B82F6", "#A855F7", "#C084FC", "#EF4444", "#2CE5A7", "#F59E0B", "#18BFFF", "#EC4899",
)

fun parseEqBandColor(hex: String?, index: Int): Color {
    if (!hex.isNullOrBlank()) {
        try {
            return Color(android.graphics.Color.parseColor(hex.trim()))
        } catch (_: Exception) {
        }
    }
    return EQ_BAND_COLORS[index % EQ_BAND_COLORS.size]
}

fun filterSupportsGain(filterType: EqFilterType): Boolean =
    filterType == EqFilterType.Peak ||
        filterType == EqFilterType.LowShelf ||
        filterType == EqFilterType.HighShelf

fun eqFilterShortLabel(type: EqFilterType): String = when (type) {
    EqFilterType.Peak -> "Peak"
    EqFilterType.LowShelf -> "Low Shelf"
    EqFilterType.HighShelf -> "High Shelf"
    EqFilterType.HighPass -> "High Pass"
    EqFilterType.LowPass -> "Low Pass"
    EqFilterType.Notch -> "Notch"
    EqFilterType.BandPass -> "Band Pass"
    EqFilterType.AllPass -> "All Pass"
}

data class EqPresetDef(val name: String, val bands: List<EqBand>)

val EQ_PRESETS: List<EqPresetDef> = listOf(
    EqPresetDef(
        "Vocal Clarity",
        listOf(
            EqBand(true, 85f, 0f, 0.71f, EqFilterType.HighPass, "#3B82F6"),
            EqBand(true, 240f, -2.5f, 1.2f, EqFilterType.Peak, "#A855F7"),
            EqBand(true, 3200f, 3.0f, 1.1f, EqFilterType.Peak, "#C084FC"),
            EqBand(true, 8500f, 2.5f, 0.7f, EqFilterType.HighShelf, "#EF4444"),
        ),
    ),
    EqPresetDef(
        "Warm Radio",
        listOf(
            EqBand(true, 70f, 0f, 0.71f, EqFilterType.HighPass, "#3B82F6"),
            EqBand(true, 150f, 3.5f, 0.8f, EqFilterType.LowShelf, "#A855F7"),
            EqBand(true, 520f, -2.5f, 1.4f, EqFilterType.Peak, "#C084FC"),
            EqBand(true, 6500f, 2.0f, 0.8f, EqFilterType.HighShelf, "#EF4444"),
        ),
    ),
    EqPresetDef(
        "Bass Boost",
        listOf(
            EqBand(true, 95f, 4.5f, 0.8f, EqFilterType.LowShelf, "#3B82F6"),
            EqBand(true, 380f, -1.5f, 1.0f, EqFilterType.Peak, "#A855F7"),
            EqBand(true, 9000f, 2.0f, 0.7f, EqFilterType.HighShelf, "#EF4444"),
        ),
    ),
    EqPresetDef(
        "Flat",
        listOf(
            EqBand(true, 100f, 0f, 0.8f, EqFilterType.LowShelf, "#3B82F6"),
            EqBand(true, 1000f, 0f, 1.0f, EqFilterType.Peak, "#A855F7"),
            EqBand(true, 8000f, 0f, 0.8f, EqFilterType.HighShelf, "#EF4444"),
        ),
    ),
)

data class ReverbPresetDef(
    val id: String,
    val label: String,
    val size: Float,
    val damp: Float,
    val preDelayMs: Float,
    val mix: Float,
)

val REVERB_PRESETS: List<ReverbPresetDef> = listOf(
    ReverbPresetDef("booth", "Booth", 0.18f, 0.62f, 6f, 0.16f),
    ReverbPresetDef("studio", "Studio", 0.42f, 0.45f, 14f, 0.24f),
    ReverbPresetDef("hall", "Hall", 0.72f, 0.32f, 28f, 0.32f),
    ReverbPresetDef("cathedral", "Cathedral", 0.94f, 0.20f, 45f, 0.42f),
)

data class RoomInfo(val label: String, val dims: String, val rt60: Float)

fun describeRoom(sizeRaw: Float): RoomInfo {
    val size = sizeRaw.coerceIn(0.05f, 1f)
    val m = 2.4f + size.toDouble().pow(1.55).toFloat() * 44f
    val w = String.format(Locale.US, "%.1f", m * 0.78f)
    val d = String.format(Locale.US, "%.1f", m)
    val h = String.format(Locale.US, "%.1f", 2.4f + size * 13.5f)
    val rt60 = 0.28f + size.toDouble().pow(1.8).toFloat() * 6.2f
    val label = when {
        size < 0.28f -> "VOCAL BOOTH"
        size < 0.56f -> "LIVE STUDIO"
        size < 0.82f -> "CONCERT HALL"
        else -> "CATHEDRAL"
    }
    return RoomInfo(label, "${w}m × ${d}m × ${h}m", rt60)
}

fun formatHz(hz: Float): String =
    if (hz >= 1000f) {
        if (hz >= 10000f) String.format(Locale.US, "%.0fk", hz / 1000f)
        else String.format(Locale.US, "%.1fk", hz / 1000f)
    } else {
        "${hz.roundToInt()} Hz"
    }

fun formatSignedDb(db: Float): String =
    if (db <= -59.5f) "-∞ dB" else String.format(Locale.US, "%+.1f dB", db)

// ---------------- Pure DSP Transfer & EQ Response Math ----------------

private const val DSP_SR = 48000.0

private data class BiquadCoeffs(
    val b0: Double,
    val b1: Double,
    val b2: Double,
    val a1: Double,
    val a2: Double,
)

private fun biquadMagnitudeDb(c: BiquadCoeffs, freqHz: Double): Double {
    val w = 2.0 * PI * freqHz / DSP_SR
    val cw = cos(w)
    val sw = sin(w)
    val c2w = cos(2.0 * w)
    val s2w = sin(2.0 * w)

    val numRe = c.b0 + c.b1 * cw + c.b2 * c2w
    val numIm = -(c.b1 * sw + c.b2 * s2w)
    val denRe = 1.0 + c.a1 * cw + c.a2 * c2w
    val denIm = -(c.a1 * sw + c.a2 * s2w)

    val num = hypot(numRe, numIm)
    val den = max(1e-9, hypot(denRe, denIm))
    return 20.0 * log10(max(1e-9, num / den))
}

private fun bandToBiquad(band: EqBand): BiquadCoeffs {
    val f = band.freqHz.toDouble().coerceIn(20.0, DSP_SR * 0.48)
    val q = band.q.toDouble().coerceIn(0.1, 20.0)
    val g = band.gainDb.toDouble().coerceIn(-24.0, 24.0)
    val w0 = 2.0 * PI * f / DSP_SR
    val cosW0 = cos(w0)
    val sinW0 = sin(w0)
    val alpha = sinW0 / (2.0 * q)
    val amp = 10.0.pow(g / 40.0)

    return when (band.filterType) {
        EqFilterType.Peak -> {
            val a0 = 1.0 + alpha / amp
            BiquadCoeffs(
                (1.0 + alpha * amp) / a0,
                (-2.0 * cosW0) / a0,
                (1.0 - alpha * amp) / a0,
                (-2.0 * cosW0) / a0,
                (1.0 - alpha / amp) / a0,
            )
        }
        EqFilterType.LowShelf -> {
            val al = (sinW0 / 2.0) * sqrt(max(0.01, (amp + 1.0 / amp) * (1.0 / q.coerceIn(0.2, 4.0) - 1.0) + 2.0))
            val k = 2.0 * sqrt(amp) * al
            val a0 = (amp + 1.0) + (amp - 1.0) * cosW0 + k
            BiquadCoeffs(
                (amp * ((amp + 1.0) - (amp - 1.0) * cosW0 + k)) / a0,
                (2.0 * amp * ((amp - 1.0) - (amp + 1.0) * cosW0)) / a0,
                (amp * ((amp + 1.0) - (amp - 1.0) * cosW0 - k)) / a0,
                (-2.0 * ((amp - 1.0) + (amp + 1.0) * cosW0)) / a0,
                ((amp + 1.0) + (amp - 1.0) * cosW0 - k) / a0,
            )
        }
        EqFilterType.HighShelf -> {
            val al = (sinW0 / 2.0) * sqrt(max(0.01, (amp + 1.0 / amp) * (1.0 / q.coerceIn(0.2, 4.0) - 1.0) + 2.0))
            val k = 2.0 * sqrt(amp) * al
            val a0 = (amp + 1.0) - (amp - 1.0) * cosW0 + k
            BiquadCoeffs(
                (amp * ((amp + 1.0) + (amp - 1.0) * cosW0 + k)) / a0,
                (-2.0 * amp * ((amp - 1.0) + (amp + 1.0) * cosW0)) / a0,
                (amp * ((amp + 1.0) + (amp - 1.0) * cosW0 - k)) / a0,
                (2.0 * ((amp - 1.0) - (amp + 1.0) * cosW0)) / a0,
                ((amp + 1.0) - (amp - 1.0) * cosW0 - k) / a0,
            )
        }
        EqFilterType.HighPass -> {
            val a0 = 1.0 + alpha
            BiquadCoeffs(
                ((1.0 + cosW0) / 2.0) / a0,
                (-(1.0 + cosW0)) / a0,
                ((1.0 + cosW0) / 2.0) / a0,
                (-2.0 * cosW0) / a0,
                (1.0 - alpha) / a0,
            )
        }
        EqFilterType.LowPass -> {
            val a0 = 1.0 + alpha
            BiquadCoeffs(
                ((1.0 - cosW0) / 2.0) / a0,
                (1.0 - cosW0) / a0,
                ((1.0 - cosW0) / 2.0) / a0,
                (-2.0 * cosW0) / a0,
                (1.0 - alpha) / a0,
            )
        }
        EqFilterType.Notch -> {
            val a0 = 1.0 + alpha
            BiquadCoeffs(
                1.0 / a0,
                (-2.0 * cosW0) / a0,
                1.0 / a0,
                (-2.0 * cosW0) / a0,
                (1.0 - alpha) / a0,
            )
        }
        EqFilterType.BandPass -> {
            val a0 = 1.0 + alpha
            BiquadCoeffs(
                alpha / a0,
                0.0,
                -alpha / a0,
                (-2.0 * cosW0) / a0,
                (1.0 - alpha) / a0,
            )
        }
        EqFilterType.AllPass -> {
            val a0 = 1.0 + alpha
            BiquadCoeffs(
                (1.0 - alpha) / a0,
                (-2.0 * cosW0) / a0,
                (1.0 + alpha) / a0,
                (-2.0 * cosW0) / a0,
                (1.0 - alpha) / a0,
            )
        }
    }
}

fun computeEqMagnitudeDb(
    freqHz: Float,
    hpfEnabled: Boolean,
    hpfHz: Float,
    bands: List<EqBand>,
): Float {
    var total = 0.0
    val f = freqHz.toDouble()
    if (hpfEnabled) {
        total += biquadMagnitudeDb(
            bandToBiquad(EqBand(true, hpfHz, 0f, 0.707f, EqFilterType.HighPass)),
            f,
        )
    }
    for (b in bands) {
        if (!b.enabled) continue
        total += biquadMagnitudeDb(bandToBiquad(b), f)
    }
    return total.toFloat().coerceIn(-24f, 24f)
}

fun evalCompressorTransferDb(
    inDb: Float,
    thresholdDb: Float,
    ratio: Float,
    kneeDb: Float,
): Float {
    val halfKnee = kneeDb * 0.5f
    val slope = 1f - 1f / max(1f, ratio)
    val over = inDb - thresholdDb
    val gr = when {
        kneeDb > 0.01f && abs(over) < halfKnee -> {
            val x = over + halfKnee
            (-slope * (x * x)) / (2f * kneeDb)
        }
        over > 0f -> -slope * over
        else -> 0f
    }
    return (inDb + gr).coerceIn(-60f, 0f)
}

fun evalSaturatorTransfer(
    x: Float,
    driveDb: Float,
    bias: Float,
    warmth: Float,
    satType: SaturatorType = SaturatorType.Tube,
): Float {
    val b = (bias * 0.45f + warmth * 0.12f).toDouble()
    val d = 10.0.pow(driveDb.coerceIn(0f, 24f).toDouble() / 20.0)
    val norm = max(1.0, sqrt(d))
    val u = x.toDouble() * d + b
    val res = when (satType) {
        SaturatorType.Tape -> {
            val y = u / (1.0 + abs(u) * 0.55)
            val dc = b / (1.0 + abs(b) * 0.55)
            (y - dc) / norm
        }
        SaturatorType.Tube -> {
            val asym = if (u >= 0.0) tanh(u * 0.95) else tanh(u * 1.15) * 0.92
            val dc = if (b >= 0.0) tanh(b * 0.95) else tanh(b * 1.15) * 0.92
            (asym - dc) / norm
        }
        SaturatorType.Transistor -> (tanh(u * 1.35) - tanh(b * 1.35)) / norm
        SaturatorType.HardClip -> {
            val y = u.coerceIn(-0.85, 0.85)
            val dc = b.coerceIn(-0.85, 0.85)
            (y - dc) / norm
        }
    }
    return res.toFloat().coerceIn(-1.1f, 1.1f)
}

// ---------------- Shared Fluid Borderless DSP UI Primitives ----------------

private fun normToValue(norm: Float, range: ClosedFloatingPointRange<Float>, logarithmic: Boolean): Float {
    val n = norm.coerceIn(0f, 1f)
    if (!logarithmic) {
        return range.start + n * (range.endInclusive - range.start)
    }
    val lo = max(1e-3f, range.start)
    val hi = max(lo * 1.01f, range.endInclusive)
    return lo * (hi / lo).toDouble().pow(n.toDouble()).toFloat()
}

private fun valueToNorm(value: Float, range: ClosedFloatingPointRange<Float>, logarithmic: Boolean): Float {
    if (!logarithmic) {
        val span = (range.endInclusive - range.start).coerceAtLeast(1e-5f)
        return ((value - range.start) / span).coerceIn(0f, 1f)
    }
    val lo = max(1e-3f, range.start)
    val hi = max(lo * 1.01f, range.endInclusive)
    val v = value.coerceIn(lo, hi)
    return (ln(v / lo) / ln(hi / lo)).coerceIn(0f, 1f)
}

@Composable
fun DspParamSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueText: String,
    defaultValue: Float = value,
    accent: Color = StudioColors.Mint,
    enabled: Boolean = true,
    logarithmic: Boolean = false,
    onValueChange: (value: Float, commit: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    var isDragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(value) }
    var lastSentMs by remember { mutableLongStateOf(0L) }

    val displayed = if (isDragging) dragValue else value
    val sliderPos = valueToNorm(displayed, valueRange, logarithmic)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.42f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                color = StudioColors.Muted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .clickable(enabled = enabled) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        isDragging = false
                        onValueChange(defaultValue, true)
                    }
                    .padding(start = 8.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
            ) {
                Text(
                    text = valueText,
                    style = DspTabularStyle,
                    color = if (isDragging) accent else StudioColors.Text,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }

        Slider(
            value = sliderPos,
            onValueChange = { norm ->
                val next = normToValue(norm, valueRange, logarithmic)
                isDragging = true
                dragValue = next
                val now = System.currentTimeMillis()
                if (now - lastSentMs >= 45L) {
                    lastSentMs = now
                    onValueChange(next, false)
                }
            },
            onValueChangeFinished = {
                if (isDragging) {
                    val finalVal = dragValue
                    isDragging = false
                    onValueChange(finalVal, true)
                }
            },
            enabled = enabled,
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(
                thumbColor = StudioColors.Text,
                activeTrackColor = accent,
                inactiveTrackColor = Color.White.copy(alpha = 0.12f),
                disabledThumbColor = StudioColors.Dim,
                disabledActiveTrackColor = StudioColors.Dim,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp),
        )
    }
}

@Composable
fun DspToggleRow(
    label: String,
    subtitle: String? = null,
    checked: Boolean,
    accent: Color = StudioColors.Mint,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    FluidSurface(
        modifier = modifier.fillMaxWidth(),
        radius = 14.dp,
        containerColor = Color.White.copy(alpha = 0.045f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = label,
                    color = StudioColors.Text,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = StudioColors.Dim,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = StudioColors.AccentFg,
                    checkedTrackColor = accent,
                    uncheckedThumbColor = StudioColors.Muted,
                    uncheckedTrackColor = Color.White.copy(alpha = 0.10f),
                    uncheckedBorderColor = Color.Transparent,
                ),
            )
        }
    }
}

@Composable
fun <T> DspSegmentedChips(
    options: List<Pair<String, T>>,
    selected: T,
    accent: Color = StudioColors.Mint,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        options.forEach { (label, value) ->
            val active = value == selected
            val bg by animateColorAsState(
                targetValue = if (active) accent else Color.White.copy(alpha = 0.07f),
                animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                label = "dspChipBg_$label",
            )
            val fg by animateColorAsState(
                targetValue = if (active) StudioColors.AccentFg else StudioColors.Muted,
                animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                label = "dspChipFg_$label",
            )
            TactilePressContainer(
                onClick = { onSelect(value) },
                pressScale = 0.94f,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(bg, RoundedCornerShape(999.dp)),
            ) {
                Box(
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 7.dp, bottom = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        color = fg,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
fun SidechainChannelPicker(
    channels: List<ChannelStripConfig>,
    currentChannelId: String,
    selectedSourceId: String?,
    accent: Color = StudioColors.Purple,
    onSelect: (String?) -> Unit,
) {
    val others = channels.filter { it.id != currentChannelId }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Sidechain",
            color = StudioColors.Muted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
        val options = buildList<Pair<String, String?>> {
            add("Próprio canal" to null)
            others.forEach { add(it.name to it.id) }
        }
        DspSegmentedChips(
            options = options,
            selected = selectedSourceId,
            accent = accent,
            onSelect = onSelect,
        )
    }
}

@Composable
fun LiveGrMeterBar(
    grDb: Float,
    label: String = "Gain Reduction",
    accent: Color = StudioColors.Amber,
    maxGrDb: Float = 24f,
    modifier: Modifier = Modifier,
) {
    val clampedGr = abs(min(0f, grDb)).coerceIn(0f, maxGrDb)
    val frac by animateFloatAsState(
        targetValue = (clampedGr / maxGrDb).coerceIn(0f, 1f),
        animationSpec = tween(75),
        label = "grBarFrac",
    )
    val active = clampedGr > 0.2f

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                        .background(if (active) accent else Color.White.copy(alpha = 0.16f), CircleShape),
                )
                Text(
                    text = label,
                    color = StudioColors.Muted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            Text(
                text = String.format(Locale.US, "-%.1f dB", clampedGr),
                style = DspTabularStyle,
                color = if (active) accent else StudioColors.Dim,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(StudioColors.Input.copy(alpha = 0.9f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .graphicsLayer {
                        scaleX = frac
                        transformOrigin = TransformOrigin(1f, 0.5f)
                    }
                    .clip(RoundedCornerShape(999.dp))
                    .background(accent),
            )
        }
    }
}
