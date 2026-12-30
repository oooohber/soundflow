package com.soundflow.remote.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundflow.remote.model.AudioAppInfo
import com.soundflow.remote.ui.theme.FluidSurface
import com.soundflow.remote.ui.theme.StudioColors
import com.soundflow.remote.ui.theme.StudioMotion
import com.soundflow.remote.ui.theme.StudioStatusDot
import com.soundflow.remote.ui.theme.TactilePressContainer
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

private enum class AppsFilter {
    OPEN,
    PLAYING,
}

private val AppsTabularMono11 = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 11.sp,
    fontFeatureSettings = "tnum",
)

private val AppsTabularMono10 = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 10.sp,
    fontFeatureSettings = "tnum",
)

private fun linearToDb(v: Float): Float =
    if (v <= 0.001f) -60f else (20f * log10(v)).coerceIn(-60f, 0f)

private fun dbToLinear(db: Float): Float =
    if (db <= -59.5f) 0f else 10f.pow(db.coerceAtMost(0f) / 20f).coerceIn(0f, 1f)

private fun isAppActive(app: AudioAppInfo): Boolean =
    app.isPlaying || app.peakDb > -45f

@Composable
fun AppsMixerScreen(
    apps: List<AudioAppInfo>,
    stripWidth: Dp,
    compactLandscape: Boolean,
    onSetVolume: (processName: String, volume: Float) -> Unit,
    onSetMute: (processName: String, muted: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    var filter by remember { mutableStateOf(AppsFilter.OPEN) }

    val playingCount = remember(apps) { apps.count(::isAppActive) }
    val visibleApps = remember(apps, filter) {
        when (filter) {
            AppsFilter.OPEN -> apps
            AppsFilter.PLAYING -> apps.filter(::isAppActive)
        }
    }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(if (compactLandscape) 4.dp else 6.dp),
    ) {
        // Compact filter pills + live playing counter
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compactLandscape) 28.dp else 30.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppsFilterPill(
                    label = "Abertos",
                    active = filter == AppsFilter.OPEN,
                    activeColor = StudioColors.Cyan,
                    activeTextColor = StudioColors.SecondaryFg,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        filter = AppsFilter.OPEN
                    },
                )
                AppsFilterPill(
                    label = "Tocando",
                    active = filter == AppsFilter.PLAYING,
                    activeColor = StudioColors.Mint,
                    activeTextColor = StudioColors.AccentFg,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        filter = AppsFilter.PLAYING
                    },
                )
            }

            FluidSurface(
                radius = 999.dp,
                containerColor = Color.White.copy(alpha = 0.055f),
                rimColor = Color.Transparent,
            ) {
                Row(
                    modifier = Modifier.padding(start = 8.dp, end = 9.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    StudioStatusDot(
                        color = if (playingCount > 0) StudioColors.Mint else StudioColors.Dim,
                        glowing = playingCount > 0,
                        size = 5.dp,
                    )
                    Text(
                        text = "$playingCount",
                        style = AppsTabularMono10,
                        color = if (playingCount > 0) StudioColors.Text else StudioColors.Muted,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }

        if (visibleApps.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                FluidSurface(
                    radius = 20.dp,
                    containerColor = Color.White.copy(alpha = 0.045f),
                    rimColor = Color.Transparent,
                ) {
                    Column(
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 22.dp, bottom = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Apps,
                            contentDescription = null,
                            tint = StudioColors.Muted,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = "Nenhum app tocando áudio agora",
                            color = StudioColors.Text,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = "Abra um jogo, navegador ou música no PC",
                            color = StudioColors.Muted,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else {
            val seenCounts = mutableMapOf<String, Int>()
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(if (compactLandscape) 8.dp else 10.dp),
            ) {
                visibleApps.forEach { app ->
                    val normKey = app.processName.lowercase(Locale.ROOT)
                    val occurrence = seenCounts[normKey] ?: 0
                    seenCounts[normKey] = occurrence + 1
                    key("${normKey}#${occurrence}") {
                        AppFaderStripCard(
                            app = app,
                            stripWidth = stripWidth,
                            compactLandscape = compactLandscape,
                            onSetVolume = { vol -> onSetVolume(app.processName, vol) },
                            onToggleMute = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onSetMute(app.processName, !app.muted)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppFaderStripCard(
    app: AudioAppInfo,
    stripWidth: Dp,
    compactLandscape: Boolean,
    onSetVolume: (Float) -> Unit,
    onToggleMute: () -> Unit,
) {
    val active = isAppActive(app)
    val accent = if (active) StudioColors.Mint else StudioColors.Cyan
    val displayTitle = app.displayName.ifBlank { app.processName }
    val percent = (app.volume.coerceIn(0f, 1f) * 100f).roundToInt()
    val readoutText = if (app.muted) "MUTE" else "$percent%"
    val readoutColor by animateColorAsState(
        targetValue = when {
            app.muted -> StudioColors.Danger
            active -> StudioColors.Mint
            else -> StudioColors.Muted
        },
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "appReadoutColor",
    )

    FluidSurface(
        modifier = Modifier
            .width(stripWidth)
            .fillMaxHeight(),
        radius = 18.dp,
        containerColor = Color.White.copy(alpha = 0.045f),
        rimColor = Color.Transparent,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = if (compactLandscape) 8.dp else 10.dp,
                    end = if (compactLandscape) 8.dp else 10.dp,
                    top = if (compactLandscape) 7.dp else 10.dp,
                    bottom = if (compactLandscape) 7.dp else 10.dp,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            ) {
                StudioStatusDot(
                    color = if (active) StudioColors.Mint else StudioColors.Dim.copy(alpha = 0.55f),
                    glowing = active,
                    size = 6.dp,
                )
                Text(
                    text = displayTitle,
                    color = StudioColors.Text,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(2.dp))

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(6.dp))
                    .padding(start = 6.dp, end = 6.dp, top = 1.dp, bottom = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Windows",
                    color = StudioColors.Muted,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }

            Spacer(Modifier.height(3.dp))

            Text(
                text = readoutText,
                style = AppsTabularMono11,
                color = readoutColor,
                fontWeight = if (app.muted) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
            )

            Spacer(Modifier.height(if (compactLandscape) 3.dp else 6.dp))

            VerticalFaderMeter(
                valueDb = linearToDb(app.volume),
                peakLDb = app.peakDb,
                peakRDb = app.peakDb,
                accent = accent,
                onValueChange = { newDb -> onSetVolume(dbToLinear(newDb)) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .alpha(if (app.muted) 0.48f else 1f),
            )

            Spacer(Modifier.height(if (compactLandscape) 4.dp else 6.dp))

            AppMutePill(
                muted = app.muted,
                onClick = onToggleMute,
            )
        }
    }
}

@Composable
private fun AppMutePill(
    muted: Boolean,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = if (muted) StudioColors.Danger else Color.White.copy(alpha = 0.06f),
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "appMuteBg",
    )
    val textColor by animateColorAsState(
        targetValue = if (muted) Color.White else StudioColors.Muted,
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "appMuteFg",
    )

    TactilePressContainer(
        onClick = onClick,
        pressScale = 0.94f,
        haptic = false,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bg, RoundedCornerShape(8.dp)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "MUTE",
                color = textColor,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun AppsFilterPill(
    label: String,
    active: Boolean,
    activeColor: Color,
    activeTextColor: Color,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = if (active) activeColor else Color.White.copy(alpha = 0.06f),
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "appsFilterBg_$label",
    )
    val textColor by animateColorAsState(
        targetValue = if (active) activeTextColor else StudioColors.Muted,
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "appsFilterFg_$label",
    )

    FluidSurface(
        radius = 999.dp,
        containerColor = bg,
        rimColor = Color.Transparent,
    ) {
        TactilePressContainer(
            onClick = onClick,
            pressScale = 0.94f,
            haptic = false,
            modifier = Modifier.fillMaxHeight(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(start = 11.dp, end = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = textColor,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}
