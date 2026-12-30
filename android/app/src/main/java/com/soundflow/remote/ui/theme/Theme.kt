package com.soundflow.remote.ui.theme

import android.graphics.Color as AndroidColor
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.soundflow.remote.model.RemoteThemePalette

fun parseHexColor(hex: String?, fallback: Color): Color {
    if (hex.isNullOrBlank()) return fallback
    return try {
        val cleaned = hex.trim()
        val withHash = if (cleaned.startsWith("#")) cleaned else "#$cleaned"
        Color(AndroidColor.parseColor(withHash))
    } catch (_: Exception) {
        fallback
    }
}

object StudioColors {
    private val DefaultBg = Color(0xFF0A0C0F)
    private val DefaultPanel = Color(0xFF0F1216)
    private val DefaultStrip = Color(0xFF14181F)
    private val DefaultElevated = Color(0xFF1B202A)
    private val DefaultInput = Color(0xFF080A0D)
    private val DefaultBorder = Color(0xFF212834)
    private val DefaultBorderStrong = Color(0xFF313B4C)
    private val DefaultText = Color(0xFFEAEFF5)
    private val DefaultMuted = Color(0xFF8C96A6)
    private val DefaultDim = Color(0xFF5D6777)
    private val DefaultMint = Color(0xFF2DD4A0)
    private val DefaultCyan = Color(0xFF4FA8D8)
    private val DefaultAmber = Color(0xFFF0A83C)
    private val DefaultPurple = Color(0xFF9089E8)
    private val DefaultDanger = Color(0xFFE8535B)
    private val DefaultAccentFg = Color(0xFF06110D)
    private val DefaultSecondaryFg = Color(0xFF051118)
    private val DefaultTertiaryFg = Color(0xFF06110D)

    private var _bg by mutableStateOf(DefaultBg)
    private var _panel by mutableStateOf(DefaultPanel)
    private var _strip by mutableStateOf(DefaultStrip)
    private var _elevated by mutableStateOf(DefaultElevated)
    private var _input by mutableStateOf(DefaultInput)
    private var _border by mutableStateOf(DefaultBorder)
    private var _borderStrong by mutableStateOf(DefaultBorderStrong)
    private var _text by mutableStateOf(DefaultText)
    private var _muted by mutableStateOf(DefaultMuted)
    private var _dim by mutableStateOf(DefaultDim)
    private var _mint by mutableStateOf(DefaultMint)
    private var _cyan by mutableStateOf(DefaultCyan)
    private var _amber by mutableStateOf(DefaultAmber)
    private var _purple by mutableStateOf(DefaultPurple)
    private var _danger by mutableStateOf(DefaultDanger)
    private var _accentFg by mutableStateOf(DefaultAccentFg)
    private var _secondaryFg by mutableStateOf(DefaultSecondaryFg)
    private var _tertiaryFg by mutableStateOf(DefaultTertiaryFg)

    val Bg: Color get() = _bg
    val Panel: Color get() = _panel
    val Strip: Color get() = _strip
    val Elevated: Color get() = _elevated
    val Input: Color get() = _input
    val Border: Color get() = _border
    val BorderStrong: Color get() = _borderStrong
    val Specular = Color(0x0FFFFFFF)
    val Glass = Color(0x0DFFFFFF)
    val GlassHover = Color(0x16FFFFFF)
    val GlassActive = Color(0x1EFFFFFF)
    val SubtleRim = Color(0x0FFFFFFF)
    val Text: Color get() = _text
    val Muted: Color get() = _muted
    val Dim: Color get() = _dim
    val Mint: Color get() = _mint
    val Cyan: Color get() = _cyan
    val Amber: Color get() = _amber
    val Purple: Color get() = _purple
    val Danger: Color get() = _danger
    val AccentFg: Color get() = _accentFg
    val SecondaryFg: Color get() = _secondaryFg
    val TertiaryFg: Color get() = _tertiaryFg

    internal fun defaultPalette(): RemoteThemePalette = RemoteThemePalette(
        bg = "#0A0C0F",
        panel = "#0F1216",
        surface = "#14181F",
        elevated = "#1B202A",
        input = "#080A0D",
        border = "#212834",
        borderStrong = "#313B4C",
        text = "#EAEFF5",
        textMuted = "#8C96A6",
        textDim = "#5D6777",
        accent = "#2DD4A0",
        accentFg = "#06110D",
        secondary = "#4FA8D8",
        secondaryFg = "#051118",
        tertiary = "#9089E8",
        tertiaryFg = "#06110D",
        ok = "#2DD4A0",
        warn = "#F0A83C",
        danger = "#E8535B",
    )

    internal fun applyAnimated(
        bg: Color,
        panel: Color,
        strip: Color,
        elevated: Color,
        input: Color,
        border: Color,
        borderStrong: Color,
        text: Color,
        muted: Color,
        dim: Color,
        mint: Color,
        cyan: Color,
        amber: Color,
        purple: Color,
        danger: Color,
        accentFg: Color,
        secondaryFg: Color,
        tertiaryFg: Color,
    ) {
        _bg = bg
        _panel = panel
        _strip = strip
        _elevated = elevated
        _input = input
        _border = border
        _borderStrong = borderStrong
        _text = text
        _muted = muted
        _dim = dim
        _mint = mint
        _cyan = cyan
        _amber = amber
        _purple = purple
        _danger = danger
        _accentFg = accentFg
        _secondaryFg = secondaryFg
        _tertiaryFg = tertiaryFg
    }

    internal fun defaults() = DefaultTargets(
        bg = DefaultBg,
        panel = DefaultPanel,
        strip = DefaultStrip,
        elevated = DefaultElevated,
        input = DefaultInput,
        border = DefaultBorder,
        borderStrong = DefaultBorderStrong,
        text = DefaultText,
        muted = DefaultMuted,
        dim = DefaultDim,
        mint = DefaultMint,
        cyan = DefaultCyan,
        amber = DefaultAmber,
        purple = DefaultPurple,
        danger = DefaultDanger,
        accentFg = DefaultAccentFg,
        secondaryFg = DefaultSecondaryFg,
        tertiaryFg = DefaultTertiaryFg,
    )

    internal data class DefaultTargets(
        val bg: Color,
        val panel: Color,
        val strip: Color,
        val elevated: Color,
        val input: Color,
        val border: Color,
        val borderStrong: Color,
        val text: Color,
        val muted: Color,
        val dim: Color,
        val mint: Color,
        val cyan: Color,
        val amber: Color,
        val purple: Color,
        val danger: Color,
        val accentFg: Color,
        val secondaryFg: Color,
        val tertiaryFg: Color,
    )
}

object StudioMotion {
    val EaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
    val EaseInOut = CubicBezierEasing(0.42f, 0f, 0.20f, 1f)

    const val PRESS_MS = 110
    const val FAST_MS = 180
    const val STANDARD_MS = 260
    const val LYRIC_FOCUS_MS = 400
    const val LYRIC_SCROLL_MS = 540
    const val AMBIENT_MS = 480
}

@Composable
fun SoundFlowTheme(
    remoteTheme: RemoteThemePalette? = null,
    content: @Composable () -> Unit,
) {
    val d = StudioColors.defaults()
    val spec = tween<Color>(durationMillis = StudioMotion.AMBIENT_MS, easing = StudioMotion.EaseInOut)

    val bg by animateColorAsState(parseHexColor(remoteTheme?.bg, d.bg), spec, label = "themeBg")
    val panel by animateColorAsState(parseHexColor(remoteTheme?.panel, d.panel), spec, label = "themePanel")
    val strip by animateColorAsState(parseHexColor(remoteTheme?.surface, d.strip), spec, label = "themeStrip")
    val elevated by animateColorAsState(parseHexColor(remoteTheme?.elevated, d.elevated), spec, label = "themeElevated")
    val input by animateColorAsState(parseHexColor(remoteTheme?.input, d.input), spec, label = "themeInput")
    val border by animateColorAsState(parseHexColor(remoteTheme?.border, d.border), spec, label = "themeBorder")
    val borderStrong by animateColorAsState(parseHexColor(remoteTheme?.borderStrong, d.borderStrong), spec, label = "themeBorderStrong")
    val text by animateColorAsState(parseHexColor(remoteTheme?.text, d.text), spec, label = "themeText")
    val muted by animateColorAsState(parseHexColor(remoteTheme?.textMuted, d.muted), spec, label = "themeMuted")
    val dim by animateColorAsState(parseHexColor(remoteTheme?.textDim, d.dim), spec, label = "themeDim")
    val mint by animateColorAsState(parseHexColor(remoteTheme?.accent, d.mint), spec, label = "themeMint")
    val cyan by animateColorAsState(parseHexColor(remoteTheme?.secondary, d.cyan), spec, label = "themeCyan")
    val amber by animateColorAsState(parseHexColor(remoteTheme?.warn, d.amber), spec, label = "themeAmber")
    val purple by animateColorAsState(parseHexColor(remoteTheme?.tertiary, d.purple), spec, label = "themePurple")
    val danger by animateColorAsState(parseHexColor(remoteTheme?.danger, d.danger), spec, label = "themeDanger")
    val accentFg by animateColorAsState(parseHexColor(remoteTheme?.accentFg, d.accentFg), spec, label = "themeAccentFg")
    val secondaryFg by animateColorAsState(parseHexColor(remoteTheme?.secondaryFg, d.secondaryFg), spec, label = "themeSecondaryFg")
    val tertiaryFg by animateColorAsState(parseHexColor(remoteTheme?.tertiaryFg, d.tertiaryFg), spec, label = "themeTertiaryFg")

    SideEffect {
        StudioColors.applyAnimated(
            bg = bg,
            panel = panel,
            strip = strip,
            elevated = elevated,
            input = input,
            border = border,
            borderStrong = borderStrong,
            text = text,
            muted = muted,
            dim = dim,
            mint = mint,
            cyan = cyan,
            amber = amber,
            purple = purple,
            danger = danger,
            accentFg = accentFg,
            secondaryFg = secondaryFg,
            tertiaryFg = tertiaryFg,
        )
    }

    val colorScheme = darkColorScheme(
        primary = mint,
        secondary = cyan,
        tertiary = purple,
        background = bg,
        surface = panel,
        surfaceVariant = strip,
        outline = border,
        outlineVariant = borderStrong,
        onPrimary = accentFg,
        onSecondary = secondaryFg,
        onTertiary = tertiaryFg,
        onBackground = text,
        onSurface = text,
        onSurfaceVariant = muted,
        error = danger,
    )

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
