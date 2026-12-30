package com.soundflow.remote.ui

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundflow.remote.model.LyricsLine
import com.soundflow.remote.model.LyricsPayload
import com.soundflow.remote.model.MediaState
import com.soundflow.remote.network.ConnectionState
import com.soundflow.remote.network.MixerClient
import com.soundflow.remote.ui.theme.StudioColors
import com.soundflow.remote.ui.theme.StudioMotion
import kotlinx.coroutines.delay
import kotlin.math.abs

private val LangOptions: List<Pair<String, String?>> = listOf(
    "PT-BR" to "pt",
    "EN" to "en",
    "ES" to "es",
    "FR" to "fr",
    "OFF" to null,
)

private val DisplayModeOptions: List<Pair<String, String>> = listOf(
    "Ambos" to "dual",
    "Original" to "original",
    "Tradução" to "translation",
)

private val FontScaleOptions: List<Pair<String, Float>> = listOf(
    "P" to 0.85f,
    "M" to 1.0f,
    "G" to 1.15f,
)

private val LyricsDockSurface = Color(0xFF0A0C10).copy(alpha = 0.72f)
private val IdlePillSurface = Color.White.copy(alpha = 0.07f)

private fun fmtTime(ms: Long): String {
    val totalSec = ms.coerceAtLeast(0L) / 1000L
    val m = totalSec / 60L
    val s = totalSec % 60L
    return String.format("%d:%02d", m, s)
}

private fun sourceBadgeColor(label: String, fallback: Color): Color {
    val l = label.lowercase()
    return when {
        l.contains("spotify") -> Color(0xFF1DB954)
        l.contains("yt") || l.contains("youtube") -> Color(0xFFFF4D6A)
        else -> fallback
    }
}

private fun sourceBadgeLabel(label: String): String {
    val l = label.lowercase()
    return when {
        l.contains("spotify") -> "SPOTIFY"
        l.contains("yt") || l.contains("youtube") -> "YT MUSIC"
        else -> label.uppercase()
    }
}

private fun optionsToggleLabel(targetLang: String?, displayMode: String): String {
    val langShort = when (targetLang) {
        "pt" -> "PT"
        "en" -> "EN"
        "es" -> "ES"
        "fr" -> "FR"
        else -> "OFF"
    }
    return when {
        targetLang == null || displayMode == "original" -> "Original"
        displayMode == "translation" -> "$langShort · Trad."
        else -> "$langShort · Ambos"
    }
}

@Composable
fun LyricsScreen(
    media: MediaState,
    lyrics: LyricsPayload?,
    loading: Boolean,
    client: MixerClient,
    topChromePadding: Dp = 0.dp,
    bottomChromePadding: Dp = 0.dp,
    fullscreen: Boolean = false,
    onToggleFullscreen: () -> Unit = {},
) {
    val haptics = LocalHapticFeedback.current
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val connState by client.connectionState.collectAsState()
    val mediaReceivedAtElapsedMs by client.mediaReceivedAtElapsedMs.collectAsState()

    // Persisted preferences
    var targetLang by remember { mutableStateOf(client.loadLyricsLang()) }
    var displayMode by remember { mutableStateOf(client.loadLyricsDisplayMode()) }
    var fontScale by remember { mutableFloatStateOf(client.loadLyricsFontScale().coerceIn(0.85f, 1.25f)) }
    var syncOffsetMs by remember { mutableIntStateOf(client.loadLyricsOffsetMs()) }
    var optionsOpen by remember { mutableStateOf(false) }

    LaunchedEffect(fullscreen) {
        if (fullscreen) {
            optionsOpen = false
        }
    }

    val updateLang: (String?) -> Unit = { lang ->
        targetLang = lang
        client.saveLyricsLang(lang)
        if (lang != null) {
            client.saveLyricsLastLang(lang)
            if (displayMode == "original") {
                displayMode = "dual"
                client.saveLyricsDisplayMode("dual")
            }
            if (media.title.isNotBlank()) {
                client.requestLyrics(lang)
            }
        } else {
            displayMode = "original"
            client.saveLyricsDisplayMode("original")
        }
    }
    val updateDisplayMode: (String) -> Unit = { mode ->
        displayMode = mode
        client.saveLyricsDisplayMode(mode)
        if ((mode == "dual" || mode == "translation") && targetLang == null) {
            val restored = client.loadLyricsLastLang()
            targetLang = restored
            client.saveLyricsLang(restored)
            if (media.title.isNotBlank()) {
                client.requestLyrics(restored)
            }
        } else if (
            (mode == "dual" || mode == "translation") &&
            targetLang != null &&
            lyrics?.targetLang != targetLang &&
            media.title.isNotBlank()
        ) {
            client.requestLyrics(targetLang)
        }
    }
    val updateFontScale: (Float) -> Unit = { scale ->
        fontScale = scale
        client.saveLyricsFontScale(scale)
    }
    val updateSyncOffsetMs: (Int) -> Unit = { offset ->
        val clamped = offset.coerceIn(-3000, 3000)
        syncOffsetMs = clamped
        client.saveLyricsOffsetMs(clamped)
    }

    val translationUnavailable = targetLang != null &&
        !loading &&
        lyrics != null &&
        lyrics.lines.isNotEmpty() &&
        lyrics.lines.none { !it.translation.isNullOrBlank() }

    // Album art decode & ambient palette extraction
    val albumBitmap = remember(media.thumbnailB64) { decodeThumbnailBitmap(media.thumbnailB64) }
    val albumImage = remember(albumBitmap) { albumBitmap?.asImageBitmap() }
    val palette = remember(albumBitmap) { extractLyricsPalette(albumBitmap) }

    val ambientTop by animateColorAsState(
        targetValue = palette.ambientTop,
        animationSpec = tween(StudioMotion.AMBIENT_MS, easing = StudioMotion.EaseInOut),
        label = "ambientTop",
    )
    val ambientMid by animateColorAsState(
        targetValue = palette.ambientMid,
        animationSpec = tween(StudioMotion.AMBIENT_MS, easing = StudioMotion.EaseInOut),
        label = "ambientMid",
    )
    val accentColor by animateColorAsState(
        targetValue = palette.accent,
        animationSpec = tween(StudioMotion.AMBIENT_MS, easing = StudioMotion.EaseInOut),
        label = "accentColor",
    )
    val translationColor by animateColorAsState(
        targetValue = palette.translationTint,
        animationSpec = tween(StudioMotion.AMBIENT_MS, easing = StudioMotion.EaseInOut),
        label = "translationColor",
    )

    // Smooth 50ms monotonic ticker while playing (100% immune to PC <-> Android clock skew)
    var nowElapsedMs by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(media.isPlaying, media.positionMs, mediaReceivedAtElapsedMs) {
        nowElapsedMs = android.os.SystemClock.elapsedRealtime()
        while (media.isPlaying) {
            delay(50L)
            nowElapsedMs = android.os.SystemClock.elapsedRealtime()
        }
    }

    // Interactive scrubber state
    var isSeeking by remember { mutableStateOf(false) }
    var seekPreviewMs by remember { mutableLongStateOf(0L) }

    val livePosMs = computeMonotonicLyricsPositionMs(
        basePositionMs = media.positionMs,
        durationMs = media.durationMs,
        isPlaying = media.isPlaying,
        receivedAtElapsedMs = mediaReceivedAtElapsedMs,
        nowElapsedMs = nowElapsedMs,
        offsetMs = 0,
    )
    val effectiveLyricsPosMs = computeMonotonicLyricsPositionMs(
        basePositionMs = media.positionMs,
        durationMs = media.durationMs,
        isPlaying = media.isPlaying,
        receivedAtElapsedMs = mediaReceivedAtElapsedMs,
        nowElapsedMs = nowElapsedMs,
        offsetMs = syncOffsetMs,
    )
    val displayedPosMs = if (isSeeking) seekPreviewMs else livePosMs

    // Auto-request lyrics whenever connection, track, or target language changes
    LaunchedEffect(connState, media.title, media.artist, targetLang) {
        if (connState == ConnectionState.CONNECTED && media.title.isNotBlank()) {
            client.requestLyrics(targetLang)
        }
    }

    val activeIdx = remember(lyrics, effectiveLyricsPosMs) {
        if (lyrics == null || !lyrics.synced || lyrics.lines.isEmpty()) {
            -1
        } else {
            var found = -1
            for (i in lyrics.lines.indices) {
                val t = lyrics.lines[i].timeMs
                if (t != null && t <= effectiveLyricsPosMs + 120L) {
                    found = i
                } else if (t != null && t > effectiveLyricsPosMs + 120L) {
                    break
                }
            }
            found
        }
    }

    // Scroll state & finger-drag pause detection
    val listState = rememberLazyListState()
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var manualScrollPaused by remember { mutableStateOf(false) }

    LaunchedEffect(lyrics?.trackKey) {
        manualScrollPaused = false
    }

    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                manualScrollPaused = true
            }
        }
    }

    LaunchedEffect(manualScrollPaused, listState.isScrollInProgress) {
        if (manualScrollPaused && !listState.isScrollInProgress) {
            delay(4500L)
            manualScrollPaused = false
        }
    }

    LaunchedEffect(activeIdx, manualScrollPaused, lyrics?.trackKey, viewportHeightPx) {
        if (!manualScrollPaused && activeIdx >= 0 && lyrics?.synced == true && viewportHeightPx > 0) {
            val itemInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == activeIdx }
            val desiredY = (viewportHeightPx * 0.28f).toInt()
            if (itemInfo != null) {
                val delta = (itemInfo.offset - desiredY).toFloat()
                if (abs(delta) > 6f) {
                    listState.animateScrollBy(
                        value = delta,
                        animationSpec = tween(
                            durationMillis = 380,
                            easing = StudioMotion.EaseInOut,
                        ),
                    )
                }
            } else {
                listState.animateScrollToItem(
                    index = activeIdx,
                    scrollOffset = -desiredY,
                )
            }
        }
    }

    val onRefresh: () -> Unit = {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (media.title.isNotBlank()) {
            client.requestLyrics(targetLang)
        }
    }

    val onSeekPreview: (Long) -> Unit = { pos ->
        isSeeking = true
        seekPreviewMs = pos
    }

    val onSeekCommit: () -> Unit = {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        client.seekMedia(seekPreviewMs)
        isSeeking = false
    }

    val onMediaAction: (String) -> Unit = { action ->
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        client.sendMediaCommand(action)
    }

    val onSelectLine: (LyricsLine) -> Unit = { line ->
        line.timeMs?.let { timeMs ->
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            manualScrollPaused = false
            client.seekMedia(timeMs)
        }
    }

    val onToggleOptions: () -> Unit = {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        optionsOpen = !optionsOpen
    }

    val chipLabel = optionsToggleLabel(targetLang = targetLang, displayMode = displayMode)
    val traySurface = StudioColors.Bg.copy(alpha = 0.45f)

    val bgBrush = Brush.verticalGradient(
        colors = listOf(ambientTop, ambientMid, StudioColors.Bg),
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush),
    ) {
        if (isLandscape) {
            // Immersive Stage Split (borderless, no divider line)
            Row(modifier = Modifier.fillMaxSize()) {
                // Left stage: hero art with ambient glow, track meta, scrubber, transport, utility row + collapsible drawer
                AnimatedVisibility(
                    visible = !fullscreen,
                    enter = expandHorizontally(
                        animationSpec = tween(StudioMotion.STANDARD_MS, easing = StudioMotion.EaseOut),
                        expandFrom = Alignment.Start,
                    ) + fadeIn(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
                    exit = shrinkHorizontally(
                        animationSpec = tween(StudioMotion.STANDARD_MS, easing = StudioMotion.EaseOut),
                        shrinkTowards = Alignment.Start,
                    ) + fadeOut(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
                ) {
                    Box(
                        modifier = Modifier
                            .width(268.dp)
                            .fillMaxHeight()
                            .statusBarsPadding()
                            .windowInsetsPadding(
                                WindowInsets.navigationBars.only(WindowInsetsSides.Start + WindowInsetsSides.Bottom),
                            ),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            // Hero album art with cover-tinted radial halo
                            Box(
                                modifier = Modifier
                                    .size(140.dp)
                                    .drawBehind {
                                        val radius = size.maxDimension * 0.78f
                                        drawCircle(
                                            brush = Brush.radialGradient(
                                                colors = listOf(
                                                    accentColor.copy(alpha = 0.22f),
                                                    accentColor.copy(alpha = 0.08f),
                                                    Color.Transparent,
                                                ),
                                                center = center,
                                                radius = radius,
                                            ),
                                            radius = radius,
                                            center = center,
                                        )
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                AlbumArtThumb(
                                    image = albumImage,
                                    size = 140.dp,
                                    cornerRadius = 18.dp,
                                )
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            Text(
                                text = media.title.ifBlank { "Sem faixa" },
                                color = StudioColors.Text,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                lineHeight = 20.sp,
                            )

                            Spacer(modifier = Modifier.height(3.dp))

                            Text(
                                text = media.artist.ifBlank { "Aguardando mídia" },
                                color = StudioColors.Muted,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )

                            val showMeta = (media.available && media.sourceLabel.isNotBlank()) || lyrics?.synced == true
                            if (showMeta) {
                                Spacer(modifier = Modifier.height(7.dp))
                                TrackMetaRow(
                                    sourceLabel = if (media.available) media.sourceLabel else "",
                                    synced = lyrics?.synced == true,
                                    accentColor = accentColor,
                                )
                            }

                            if (media.durationMs > 0L) {
                                Spacer(modifier = Modifier.height(12.dp))
                                SeekableScrubber(
                                    positionMs = displayedPosMs,
                                    durationMs = media.durationMs,
                                    accentColor = accentColor,
                                    onValueChange = onSeekPreview,
                                    onValueChangeFinished = onSeekCommit,
                                )
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TactileIconButton(
                                    icon = Icons.Default.SkipPrevious,
                                    contentDescription = "Anterior",
                                    tint = StudioColors.Text,
                                    size = 38.dp,
                                    iconSize = 22.dp,
                                    onClick = { onMediaAction("previous") },
                                )
                                PlayPausePill(
                                    isPlaying = media.isPlaying,
                                    accentColor = accentColor,
                                    size = 48.dp,
                                    onClick = { onMediaAction("play_pause") },
                                )
                                TactileIconButton(
                                    icon = Icons.Default.SkipNext,
                                    contentDescription = "Próxima",
                                    tint = StudioColors.Text,
                                    size = 38.dp,
                                    iconSize = 22.dp,
                                    onClick = { onMediaAction("next") },
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            // Bottom utility row matching Portrait
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OptionsToggleChip(
                                    label = chipLabel,
                                    expanded = optionsOpen,
                                    accentColor = accentColor,
                                    onClick = onToggleOptions,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    TactileIconButton(
                                        icon = Icons.Default.Refresh,
                                        contentDescription = "Atualizar letra",
                                        tint = StudioColors.Muted,
                                        size = 36.dp,
                                        iconSize = 18.dp,
                                        onClick = onRefresh,
                                    )
                                    TactileIconButton(
                                        icon = if (fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                        contentDescription = if (fullscreen) "Sair da tela cheia" else "Tela cheia",
                                        tint = StudioColors.Muted,
                                        size = 36.dp,
                                        iconSize = 19.dp,
                                        onClick = {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onToggleFullscreen()
                                        },
                                    )
                                }
                            }

                            // Collapsible Options Drawer inside left stage
                            AnimatedVisibility(
                                visible = optionsOpen,
                                enter = expandVertically(
                                    animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                                    expandFrom = Alignment.Top,
                                ) + fadeIn(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
                                exit = shrinkVertically(
                                    animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                                    shrinkTowards = Alignment.Top,
                                ) + fadeOut(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 10.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(traySurface)
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    LyricsOptionsContent(
                                        targetLang = targetLang,
                                        displayMode = displayMode,
                                        fontScale = fontScale,
                                        syncOffsetMs = syncOffsetMs,
                                        accentColor = accentColor,
                                        translationUnavailable = translationUnavailable,
                                        compact = true,
                                        onSelectLang = updateLang,
                                        onSelectDisplayMode = updateDisplayMode,
                                        onSelectFontScale = updateFontScale,
                                        onChangeSyncOffsetMs = updateSyncOffsetMs,
                                    )
                                }
                            }
                        }
                    }
                }

                // Right stage: full-height borderless edge-faded lyrics viewport
                LyricsViewport(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .statusBarsPadding()
                        .windowInsetsPadding(
                            WindowInsets.navigationBars.only(WindowInsetsSides.End + WindowInsetsSides.Bottom),
                        )
                        .padding(top = topChromePadding),
                    media = media,
                    lyrics = lyrics,
                    loading = loading,
                    targetLang = targetLang,
                    displayMode = displayMode,
                    fontScale = fontScale,
                    activeIdx = activeIdx,
                    accentColor = accentColor,
                    translationColor = translationColor,
                    listState = listState,
                    manualScrollPaused = manualScrollPaused,
                    topFadeHeight = 32.dp,
                    bottomFadeHeight = 40.dp,
                    onViewportHeightChanged = { viewportHeightPx = it },
                    onTapLine = onSelectLine,
                    onBackgroundTap = onToggleFullscreen,
                    onResync = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        manualScrollPaused = false
                    },
                    onRetry = onRefresh,
                )
            }
        } else {
            // Portrait full-bleed borderless layout
            Column(modifier = Modifier.fillMaxSize()) {
                // Integrated compact track header
                AnimatedVisibility(
                    visible = !fullscreen,
                    enter = expandVertically(
                        animationSpec = tween(StudioMotion.STANDARD_MS, easing = StudioMotion.EaseOut),
                        expandFrom = Alignment.Top,
                    ) + fadeIn(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
                    exit = shrinkVertically(
                        animationSpec = tween(StudioMotion.STANDARD_MS, easing = StudioMotion.EaseOut),
                        shrinkTowards = Alignment.Top,
                    ) + fadeOut(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(top = topChromePadding)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AlbumArtThumb(
                            image = albumImage,
                            size = 48.dp,
                            cornerRadius = 12.dp,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = if (media.title.isNotBlank()) media.title else "SoundFlow Lyrics",
                                color = StudioColors.Text,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (media.available && media.sourceLabel.isNotBlank()) {
                                    val badgeTint = sourceBadgeColor(media.sourceLabel, accentColor)
                                    Text(
                                        text = sourceBadgeLabel(media.sourceLabel),
                                        color = badgeTint,
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 0.5.sp,
                                        modifier = Modifier
                                            .background(badgeTint.copy(alpha = 0.16f), RoundedCornerShape(999.dp))
                                            .padding(horizontal = 6.dp, vertical = 1.5.dp),
                                    )
                                }
                                Text(
                                    text = media.artist.ifBlank { "Aguardando reprodução no PC" },
                                    color = StudioColors.Muted,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (lyrics?.synced == true) {
                                    SyncIndicator(accentColor = accentColor)
                                }
                            }
                        }
                    }
                }

                // Full-bleed lyrics viewport
                LyricsViewport(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    media = media,
                    lyrics = lyrics,
                    loading = loading,
                    targetLang = targetLang,
                    displayMode = displayMode,
                    fontScale = fontScale,
                    activeIdx = activeIdx,
                    accentColor = accentColor,
                    translationColor = translationColor,
                    listState = listState,
                    manualScrollPaused = manualScrollPaused,
                    topFadeHeight = 36.dp,
                    bottomFadeHeight = 48.dp,
                    onViewportHeightChanged = { viewportHeightPx = it },
                    onTapLine = onSelectLine,
                    onBackgroundTap = onToggleFullscreen,
                    onResync = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        manualScrollPaused = false
                    },
                    onRetry = onRefresh,
                )

                // Soft translucent collapsible options tray (no hard border)
                AnimatedVisibility(
                    visible = optionsOpen && !fullscreen,
                    enter = expandVertically(
                        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                        expandFrom = Alignment.Bottom,
                    ) + fadeIn(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
                    exit = shrinkVertically(
                        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                        shrinkTowards = Alignment.Bottom,
                    ) + fadeOut(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(traySurface)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LyricsOptionsContent(
                            targetLang = targetLang,
                            displayMode = displayMode,
                            fontScale = fontScale,
                            syncOffsetMs = syncOffsetMs,
                            accentColor = accentColor,
                            translationUnavailable = translationUnavailable,
                            compact = false,
                            onSelectLang = updateLang,
                            onSelectDisplayMode = updateDisplayMode,
                            onSelectFontScale = updateFontScale,
                            onChangeSyncOffsetMs = updateSyncOffsetMs,
                        )
                    }
                }

                // Soft translucent thumb-reachable bottom dock (no hard border)
                AnimatedVisibility(
                    visible = !fullscreen,
                    enter = expandVertically(
                        animationSpec = tween(StudioMotion.STANDARD_MS, easing = StudioMotion.EaseOut),
                        expandFrom = Alignment.Bottom,
                    ) + fadeIn(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
                    exit = shrinkVertically(
                        animationSpec = tween(StudioMotion.STANDARD_MS, easing = StudioMotion.EaseOut),
                        shrinkTowards = Alignment.Bottom,
                    ) + fadeOut(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(LyricsDockSurface)
                            .navigationBarsPadding()
                            .padding(bottom = bottomChromePadding)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (media.durationMs > 0L) {
                            SeekableScrubber(
                                positionMs = displayedPosMs,
                                durationMs = media.durationMs,
                                accentColor = accentColor,
                                onValueChange = onSeekPreview,
                                onValueChangeFinished = onSeekCommit,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Left: Options toggle chip
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                OptionsToggleChip(
                                    label = chipLabel,
                                    expanded = optionsOpen,
                                    accentColor = accentColor,
                                    onClick = onToggleOptions,
                                )
                            }

                            // Center: Transport buttons
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                TactileIconButton(
                                    icon = Icons.Default.SkipPrevious,
                                    contentDescription = "Anterior",
                                    tint = StudioColors.Text,
                                    size = 38.dp,
                                    iconSize = 22.dp,
                                    onClick = { onMediaAction("previous") },
                                )
                                PlayPausePill(
                                    isPlaying = media.isPlaying,
                                    accentColor = accentColor,
                                    size = 46.dp,
                                    onClick = { onMediaAction("play_pause") },
                                )
                                TactileIconButton(
                                    icon = Icons.Default.SkipNext,
                                    contentDescription = "Próxima",
                                    tint = StudioColors.Text,
                                    size = 38.dp,
                                    iconSize = 22.dp,
                                    onClick = { onMediaAction("next") },
                                )
                            }

                            // Right: Refresh & Fullscreen buttons
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    TactileIconButton(
                                        icon = Icons.Default.Refresh,
                                        contentDescription = "Atualizar letra",
                                        tint = StudioColors.Muted,
                                        size = 36.dp,
                                        iconSize = 19.dp,
                                        onClick = onRefresh,
                                    )
                                    TactileIconButton(
                                        icon = if (fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                        contentDescription = if (fullscreen) "Sair da tela cheia" else "Tela cheia",
                                        tint = StudioColors.Muted,
                                        size = 36.dp,
                                        iconSize = 20.dp,
                                        onClick = {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onToggleFullscreen()
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Whisper-subtle floating exit button when fullscreen is active
        AnimatedVisibility(
            visible = fullscreen,
            enter = fadeIn(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
            exit = fadeOut(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 8.dp, end = 14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.28f), CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleFullscreen()
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.FullscreenExit,
                    contentDescription = "Sair da tela cheia",
                    tint = Color.White.copy(alpha = 0.62f),
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }
}

internal fun computeMonotonicLyricsPositionMs(
    basePositionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    receivedAtElapsedMs: Long,
    nowElapsedMs: Long,
    offsetMs: Int = 0,
): Long {
    val raw = if (isPlaying && receivedAtElapsedMs > 0L) {
        basePositionMs + (nowElapsedMs - receivedAtElapsedMs).coerceAtLeast(0L)
    } else {
        basePositionMs
    }
    val adjusted = (raw + offsetMs).coerceAtLeast(0L)
    return if (durationMs > 0L) adjusted.coerceAtMost(durationMs) else adjusted
}

@Composable
private fun LyricsOptionsContent(
    targetLang: String?,
    displayMode: String,
    fontScale: Float,
    syncOffsetMs: Int,
    accentColor: Color,
    translationUnavailable: Boolean,
    compact: Boolean,
    onSelectLang: (String?) -> Unit,
    onSelectDisplayMode: (String) -> Unit,
    onSelectFontScale: (Float) -> Unit,
    onChangeSyncOffsetMs: (Int) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    OptionSection(label = "Idioma") {
        OptionChipRow(
            options = LangOptions,
            selected = targetLang,
            accentColor = accentColor,
            onSelect = onSelectLang,
            compact = compact,
        )
    }
    OptionSection(label = "Exibição") {
        OptionChipRow(
            options = DisplayModeOptions,
            selected = displayMode,
            accentColor = accentColor,
            onSelect = onSelectDisplayMode,
            compact = compact,
        )
        if (translationUnavailable) {
            Text(
                text = "Tradução indisponível ou faixa já está nesse idioma",
                color = StudioColors.Dim,
                fontSize = if (compact) 10.sp else 11.sp,
                lineHeight = if (compact) 13.sp else 15.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        } else if (targetLang == null && displayMode == "translation") {
            Text(
                text = "Ative um idioma acima para ver a tradução.",
                color = StudioColors.Dim,
                fontSize = if (compact) 10.sp else 11.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
    OptionSection(label = "Tamanho") {
        OptionChipRow(
            options = FontScaleOptions,
            selected = fontScale,
            accentColor = accentColor,
            isSelected = { opt, cur -> abs(opt - cur) < 0.02f },
            onSelect = onSelectFontScale,
            compact = compact,
        )
    }
    OptionSection(label = "Sincronia") {
        val labelSec = String.format(java.util.Locale.US, "%+.1fs", syncOffsetMs / 1000f)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(IdlePillSurface)
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onChangeSyncOffsetMs(syncOffsetMs - 200)
                    }
                    .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "-0.2s",
                    style = TextStyle(fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum"),
                    color = StudioColors.Text,
                    fontSize = if (compact) 10.sp else 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (syncOffsetMs != 0) accentColor.copy(alpha = 0.24f) else IdlePillSurface)
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onChangeSyncOffsetMs(0)
                    }
                    .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = labelSec,
                    style = TextStyle(fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum"),
                    color = if (syncOffsetMs != 0) Color.White else StudioColors.Muted,
                    fontSize = if (compact) 10.sp else 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(IdlePillSurface)
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onChangeSyncOffsetMs(syncOffsetMs + 200)
                    }
                    .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "+0.2s",
                    style = TextStyle(fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum"),
                    color = StudioColors.Text,
                    fontSize = if (compact) 10.sp else 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun LyricsViewport(
    modifier: Modifier,
    media: MediaState,
    lyrics: LyricsPayload?,
    loading: Boolean,
    targetLang: String?,
    displayMode: String,
    fontScale: Float,
    activeIdx: Int,
    accentColor: Color,
    translationColor: Color,
    listState: LazyListState,
    manualScrollPaused: Boolean,
    topFadeHeight: Dp,
    bottomFadeHeight: Dp,
    onViewportHeightChanged: (Int) -> Unit,
    onTapLine: (LyricsLine) -> Unit,
    onBackgroundTap: () -> Unit = {},
    onResync: () -> Unit,
    onRetry: () -> Unit,
) {
    val currentOnBackgroundTap by rememberUpdatedState(onBackgroundTap)
    Box(
        modifier = modifier
            .onSizeChanged { onViewportHeightChanged(it.height) }
            .pointerInput(Unit) {
                detectTapGestures(onTap = { currentOnBackgroundTap() })
            },
    ) {
        when {
            media.title.isBlank() -> {
                NoTrackState(modifier = Modifier.align(Alignment.Center))
            }
            loading -> {
                LyricsSkeletonState(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp, vertical = 40.dp),
                )
            }
            lyrics?.instrumental == true -> {
                InstrumentalState(
                    accentColor = accentColor,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            lyrics == null || lyrics.lines.isEmpty() || !lyrics.error.isNullOrBlank() -> {
                ErrorOrEmptyState(
                    message = lyrics?.error?.takeIf { it.isNotBlank() }
                        ?: "Letra não encontrada para esta faixa.",
                    accentColor = accentColor,
                    onRetry = onRetry,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 28.dp),
                )
            }
            else -> {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = 36.dp,
                        bottom = 72.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                        .drawWithContent {
                            drawContent()
                            val h = size.height.coerceAtLeast(1f)
                            val topStop = (topFadeHeight.toPx() / h).coerceIn(0f, 0.2f)
                            val bottomStart = (1f - bottomFadeHeight.toPx() / h).coerceIn(0.8f, 1f)
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    topStop to Color.Black,
                                    bottomStart to Color.Black,
                                    1f to Color.Transparent,
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        },
                ) {
                    itemsIndexed(
                        items = lyrics.lines,
                        key = { index, line -> "${lyrics.trackKey}_${index}_${line.timeMs ?: -1L}" },
                    ) { idx, line ->
                        val isActive = lyrics.synced && idx == activeIdx
                        val isPast = lyrics.synced && activeIdx >= 0 && idx < activeIdx
                        val distAhead = if (lyrics.synced && activeIdx >= 0) idx - activeIdx else -1

                        val targetAlpha = when {
                            !lyrics.synced -> 0.88f
                            isActive -> 1.0f
                            isPast -> 0.28f
                            distAhead in 1..2 -> 0.62f
                            else -> 0.40f
                        }
                        val targetScale = if (!lyrics.synced || isActive) 1.0f else 0.945f
                        val targetBarAlpha = if (isActive) 1.0f else 0f

                        LyricLineRow(
                            line = line,
                            synced = lyrics.synced,
                            targetLang = targetLang,
                            displayMode = displayMode,
                            fontScale = fontScale,
                            targetAlpha = targetAlpha,
                            targetScale = targetScale,
                            targetBarAlpha = targetBarAlpha,
                            accentColor = accentColor,
                            translationColor = translationColor,
                            onClick = { onTapLine(line) },
                        )
                    }
                }

                // Floating borderless resync pill
                AnimatedVisibility(
                    visible = manualScrollPaused && lyrics.synced && activeIdx >= 0,
                    enter = fadeIn(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) +
                        slideInVertically(tween(200, easing = StudioMotion.EaseOut)) { it / 2 },
                    exit = fadeOut(tween(150, easing = StudioMotion.EaseOut)) +
                        slideOutVertically(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) { it / 2 },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 14.dp),
                ) {
                    ResyncPill(accentColor = accentColor, onClick = onResync)
                }
            }
        }
    }
}

@Composable
private fun LyricLineRow(
    line: LyricsLine,
    synced: Boolean,
    targetLang: String?,
    displayMode: String,
    fontScale: Float,
    targetAlpha: Float,
    targetScale: Float,
    targetBarAlpha: Float,
    accentColor: Color,
    translationColor: Color,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val animAlpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = tween(StudioMotion.LYRIC_FOCUS_MS, easing = StudioMotion.EaseInOut),
        label = "lineAlpha",
    )
    val animScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = tween(StudioMotion.LYRIC_FOCUS_MS, easing = StudioMotion.EaseInOut),
        label = "lineScale",
    )
    val animBarAlpha by animateFloatAsState(
        targetValue = targetBarAlpha,
        animationSpec = tween(StudioMotion.LYRIC_FOCUS_MS, easing = StudioMotion.EaseInOut),
        label = "barAlpha",
    )
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.98f else 1.0f,
        animationSpec = tween(StudioMotion.PRESS_MS, easing = StudioMotion.EaseOut),
        label = "pressScale",
    )

    val hasTranslation = targetLang != null && !line.translation.isNullOrBlank()
    val primaryText: String
    val secondaryText: String?
    val primarySize: Float
    val primaryLineHeight: Float
    val secondarySize: Float
    val secondaryLineHeight: Float
    val secondaryColor: Color

    when (displayMode) {
        "original" -> {
            primaryText = line.text
            secondaryText = null
            primarySize = 20f
            primaryLineHeight = 26f
            secondarySize = 13f
            secondaryLineHeight = 18f
            secondaryColor = translationColor.copy(alpha = 0.86f)
        }
        "translation" -> {
            primaryText = if (hasTranslation) line.translation.orEmpty() else line.text
            secondaryText = if (hasTranslation) line.text else null
            primarySize = 19f
            primaryLineHeight = 25f
            secondarySize = 11.5f
            secondaryLineHeight = 15.5f
            secondaryColor = StudioColors.Muted.copy(alpha = 0.65f)
        }
        else -> {
            primaryText = line.text
            secondaryText = if (hasTranslation) line.translation else null
            primarySize = 20f
            primaryLineHeight = 26f
            secondarySize = 13f
            secondaryLineHeight = 18f
            secondaryColor = translationColor.copy(alpha = 0.86f)
        }
    }

    val clickableEnabled = synced && line.timeMs != null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = clickableEnabled,
                onClick = onClick,
            )
            .graphicsLayer {
                alpha = animAlpha
                val s = animScale * pressScale
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
            .drawBehind {
                if (animBarAlpha > 0.01f) {
                    val barWidth = 3.dp.toPx()
                    val vPad = 2.dp.toPx()
                    val barHeight = (size.height - vPad * 2f).coerceAtLeast(0f)
                    val radius = 2.dp.toPx()
                    drawRoundRect(
                        color = accentColor.copy(alpha = animBarAlpha),
                        topLeft = Offset(0f, vPad),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(radius, radius),
                    )
                }
            }
            .padding(start = 14.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = primaryText.ifBlank { " " },
            color = StudioColors.Text,
            fontSize = (primarySize * fontScale).sp,
            lineHeight = (primaryLineHeight * fontScale).sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (!secondaryText.isNullOrBlank()) {
            Text(
                text = secondaryText,
                color = secondaryColor,
                fontSize = (secondarySize * fontScale).sp,
                lineHeight = (secondaryLineHeight * fontScale).sp,
                fontWeight = FontWeight.Normal,
            )
        }
    }
}

@Composable
private fun AlbumArtThumb(
    image: ImageBitmap?,
    size: Dp,
    cornerRadius: Dp,
) {
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(cornerRadius)),
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .background(StudioColors.Elevated, RoundedCornerShape(cornerRadius)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = null,
                tint = StudioColors.Muted,
                modifier = Modifier.size(size * 0.44f),
            )
        }
    }
}

@Composable
private fun TrackMetaRow(
    sourceLabel: String,
    synced: Boolean,
    accentColor: Color,
) {
    if (sourceLabel.isBlank() && !synced) return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (sourceLabel.isNotBlank()) {
            val tint = sourceBadgeColor(sourceLabel, accentColor)
            Text(
                text = sourceBadgeLabel(sourceLabel),
                color = tint,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.5.sp,
                modifier = Modifier
                    .background(tint.copy(alpha = 0.16f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 6.dp, vertical = 1.5.dp),
            )
        }
        if (synced) {
            SyncIndicator(accentColor = accentColor)
        }
    }
}

@Composable
private fun SyncIndicator(accentColor: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            modifier = Modifier
                .size(5.dp)
                .background(accentColor, CircleShape),
        )
        Text(
            text = "SYNC",
            color = accentColor,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.5.sp,
        )
    }
}

@Composable
private fun SeekableScrubber(
    positionMs: Long,
    durationMs: Long,
    accentColor: Color,
    onValueChange: (Long) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    val maxMs = durationMs.coerceAtLeast(1L).toFloat()
    val currentVal = positionMs.coerceIn(0L, durationMs.coerceAtLeast(1L)).toFloat()

    Column(modifier = Modifier.fillMaxWidth()) {
        Slider(
            value = currentVal,
            onValueChange = { onValueChange(it.toLong()) },
            onValueChangeFinished = onValueChangeFinished,
            valueRange = 0f..maxMs,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = accentColor,
                inactiveTrackColor = Color.White.copy(alpha = 0.14f),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = fmtTime(positionMs),
                style = TextStyle(
                    color = StudioColors.Muted,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontFeatureSettings = "tnum",
                ),
            )
            Text(
                text = fmtTime(durationMs),
                style = TextStyle(
                    color = StudioColors.Muted,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontFeatureSettings = "tnum",
                ),
            )
        }
    }
}

@Composable
private fun OptionSection(
    label: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            color = StudioColors.Muted,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.4.sp,
        )
        content()
    }
}

@Composable
private fun <T> OptionChipRow(
    options: List<Pair<String, T>>,
    selected: T,
    accentColor: Color,
    onSelect: (T) -> Unit,
    compact: Boolean = false,
    isSelected: (T, T) -> Boolean = { a, b -> a == b },
) {
    val haptics = LocalHapticFeedback.current
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        options.forEach { (label, value) ->
            val active = isSelected(value, selected)
            val interactionSource = remember { MutableInteractionSource() }
            val pressed by interactionSource.collectIsPressedAsState()
            val scale by animateFloatAsState(
                targetValue = if (pressed) 0.96f else 1.0f,
                animationSpec = tween(StudioMotion.PRESS_MS, easing = StudioMotion.EaseOut),
                label = "chipScale",
            )
            val bgColor by animateColorAsState(
                targetValue = if (active) accentColor.copy(alpha = 0.24f) else IdlePillSurface,
                animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                label = "chipBg",
            )
            val textColor by animateColorAsState(
                targetValue = if (active) Color.White else StudioColors.Muted,
                animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                label = "chipText",
            )

            Box(
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .background(bgColor, RoundedCornerShape(999.dp))
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                    ) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(value)
                    }
                    .padding(
                        horizontal = if (compact) 10.dp else 13.dp,
                        vertical = if (compact) 5.dp else 6.5.dp,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = textColor,
                    fontSize = if (compact) 10.5.sp else 11.5.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun OptionsToggleChip(
    label: String,
    expanded: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1.0f,
        animationSpec = tween(StudioMotion.PRESS_MS, easing = StudioMotion.EaseOut),
        label = "optsScale",
    )
    val bgColor by animateColorAsState(
        targetValue = if (expanded) accentColor.copy(alpha = 0.24f) else IdlePillSurface,
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "optsBg",
    )

    Row(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(bgColor, RoundedCornerShape(999.dp))
            .clip(RoundedCornerShape(999.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = Icons.Default.Translate,
            contentDescription = "Opções de letra",
            tint = if (expanded) accentColor else StudioColors.Text,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            color = if (expanded) Color.White else StudioColors.Text,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TactileIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    size: Dp,
    iconSize: Dp,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1.0f,
        animationSpec = tween(StudioMotion.PRESS_MS, easing = StudioMotion.EaseOut),
        label = "iconBtnScale",
    )
    Box(
        modifier = Modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
private fun PlayPausePill(
    isPlaying: Boolean,
    accentColor: Color,
    size: Dp,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1.0f,
        animationSpec = tween(StudioMotion.PRESS_MS, easing = StudioMotion.EaseOut),
        label = "playPillScale",
    )
    Box(
        modifier = Modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(accentColor.copy(alpha = 0.24f), CircleShape)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
            contentDescription = if (isPlaying) "Pausar" else "Reproduzir",
            tint = accentColor,
            modifier = Modifier.size(size * 0.52f),
        )
    }
}

@Composable
private fun ResyncPill(
    accentColor: Color,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1.0f,
        animationSpec = tween(StudioMotion.PRESS_MS, easing = StudioMotion.EaseOut),
        label = "resyncScale",
    )

    Row(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(StudioColors.Elevated.copy(alpha = 0.90f), RoundedCornerShape(999.dp))
            .clip(RoundedCornerShape(999.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Icons.Default.Sync,
            contentDescription = null,
            tint = accentColor,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = "Sincronizar",
            color = StudioColors.Text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun LyricsSkeletonState(modifier: Modifier = Modifier) {
    val widths = listOf(0.78f, 0.55f, 0.86f, 0.62f, 0.48f)
    val transition = rememberInfiniteTransition(label = "skeleton")
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        widths.forEachIndexed { idx, widthFrac ->
            val pulseAlpha by transition.animateFloat(
                initialValue = 0.22f,
                targetValue = 0.48f,
                animationSpec = infiniteRepeatable(
                    animation = tween(
                        durationMillis = 900,
                        delayMillis = idx * 110,
                        easing = FastOutSlowInEasing,
                    ),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "bar_$idx",
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(widthFrac)
                        .height(20.dp)
                        .graphicsLayer { alpha = pulseAlpha }
                        .background(Color.White.copy(alpha = 0.55f), RoundedCornerShape(6.dp)),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth((widthFrac * 0.68f).coerceAtLeast(0.30f))
                        .height(12.dp)
                        .graphicsLayer { alpha = pulseAlpha * 0.72f }
                        .background(Color.White.copy(alpha = 0.35f), RoundedCornerShape(5.dp)),
                )
            }
        }
    }
}

@Composable
private fun NoTrackState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .background(IdlePillSurface, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = null,
                tint = StudioColors.Muted,
                modifier = Modifier.size(30.dp),
            )
        }
        Text(
            text = "Nenhuma música tocando",
            color = StudioColors.Text,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "Reproduza no Spotify ou YouTube Music no PC",
            color = StudioColors.Muted,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun InstrumentalState(
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "eq")
    val heights = listOf(0.42f, 0.85f, 0.60f, 0.95f)
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.height(32.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            heights.forEachIndexed { idx, base ->
                val factor by transition.animateFloat(
                    initialValue = 0.25f,
                    targetValue = base,
                    animationSpec = infiniteRepeatable(
                        animation = tween(
                            durationMillis = 520 + idx * 120,
                            easing = FastOutSlowInEasing,
                        ),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "eqBar_$idx",
                )
                Box(
                    modifier = Modifier
                        .width(5.dp)
                        .height(32.dp)
                        .graphicsLayer {
                            scaleY = factor
                            transformOrigin = TransformOrigin(0.5f, 1f)
                        }
                        .background(accentColor, RoundedCornerShape(3.dp)),
                )
            }
        }
        Text(
            text = "Faixa instrumental",
            color = StudioColors.Text,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun ErrorOrEmptyState(
    message: String,
    accentColor: Color,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1.0f,
        animationSpec = tween(StudioMotion.PRESS_MS, easing = StudioMotion.EaseOut),
        label = "retryScale",
    )

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = message,
            color = StudioColors.Muted,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            lineHeight = 20.sp,
        )
        Row(
            modifier = Modifier
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .background(accentColor.copy(alpha = 0.22f), RoundedCornerShape(999.dp))
                .clip(RoundedCornerShape(999.dp))
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onRetry,
                )
                .padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Refresh,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "Tentar novamente",
                color = StudioColors.Text,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
