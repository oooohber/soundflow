package com.soundflow.remote.ui

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundflow.remote.model.AudioAppInfo
import com.soundflow.remote.model.LyricsPayload
import com.soundflow.remote.model.MediaState
import com.soundflow.remote.model.MeterFrame
import com.soundflow.remote.model.MixerConfig
import com.soundflow.remote.network.ConnectionState
import com.soundflow.remote.network.MixerClient
import com.soundflow.remote.ui.decodeThumbnailBitmap
import com.soundflow.remote.ui.extractLyricsPalette
import com.soundflow.remote.ui.theme.FluidSurface
import com.soundflow.remote.ui.theme.StudioColors
import com.soundflow.remote.ui.theme.StudioMotion
import com.soundflow.remote.ui.theme.StudioStatusDot
import com.soundflow.remote.ui.theme.TactilePressContainer
import kotlinx.coroutines.delay
import java.util.Locale

private val TabularMono10 = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 10.sp,
    fontFeatureSettings = "tnum",
)

private val TabularMono11 = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 11.sp,
    fontFeatureSettings = "tnum",
)

private val TabularMono9 = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 9.sp,
    fontFeatureSettings = "tnum",
)

private data class NavTabItem(
    val index: Int,
    val label: String,
    val icon: ImageVector,
)

private val StudioTabs = listOf(
    NavTabItem(0, "Inputs", Icons.Default.Equalizer),
    NavTabItem(1, "Saídas", Icons.Default.Speaker),
    NavTabItem(4, "Apps", Icons.Default.Apps),
    NavTabItem(2, "Deck", Icons.Default.GridView),
    NavTabItem(3, "Letras", Icons.Default.Lyrics),
)

private val OledDimOptions: List<Pair<String, Int>> = listOf(
    "OFF" to 0,
    "2m" to 2,
    "3m" to 3,
    "5m" to 5,
)

private fun fmtDb(db: Float): String =
    if (db <= -59.5f) "-∞" else String.format(Locale.US, "%+.1f dB", db)

@Composable
fun MixerScreen(
    client: MixerClient,
    keepScreenOn: Boolean,
    onToggleKeepScreenOn: () -> Unit,
    oledDimMinutes: Int = 3,
    onSelectOledDimMinutes: (Int) -> Unit = {},
) {
    val connState by client.connectionState.collectAsState()
    val statusMsg by client.statusMessage.collectAsState()
    val config by client.config.collectAsState()
    val apps by client.apps.collectAsState()
    val meters by client.meters.collectAsState()
    val media by client.media.collectAsState()
    val lyrics by client.lyrics.collectAsState()
    val lyricsLoading by client.lyricsLoading.collectAsState()
    val discovered by client.discovered.collectAsState()

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    var selectedTab by remember { mutableIntStateOf(0) }
    var lyricsFullscreen by remember { mutableStateOf(false) }
    var activeDspChannelId by remember { mutableStateOf<String?>(null) }
    var lastDspChannelId by remember { mutableStateOf<String?>(null) }
    var showConnect by remember { mutableStateOf(connState != ConnectionState.CONNECTED) }
    var showUpdate by remember { mutableStateOf(false) }

    LaunchedEffect(activeDspChannelId) {
        if (activeDspChannelId != null) {
            lastDspChannelId = activeDspChannelId
        }
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab != 3 && lyricsFullscreen) {
            lyricsFullscreen = false
        }
    }

    var keepScreenToastSeq by remember { mutableIntStateOf(0) }
    var keepScreenToastVisible by remember { mutableStateOf(false) }
    var keepScreenToastEnabled by remember { mutableStateOf(keepScreenOn) }

    val handleToggleKeepScreenOn: () -> Unit = {
        val next = !keepScreenOn
        onToggleKeepScreenOn()
        keepScreenToastEnabled = next
        keepScreenToastSeq += 1
    }

    val handleShowKeepScreenToast: () -> Unit = {
        keepScreenToastEnabled = keepScreenOn
        keepScreenToastSeq += 1
    }

    LaunchedEffect(keepScreenToastSeq) {
        if (keepScreenToastSeq > 0) {
            keepScreenToastVisible = true
            delay(if (keepScreenToastEnabled) 3600L else 1700L)
            keepScreenToastVisible = false
        }
    }

    val lyricsTopPadding by animateDpAsState(
        targetValue = if (lyricsFullscreen) 0.dp else if (isLandscape) 28.dp else 34.dp,
        animationSpec = tween(StudioMotion.STANDARD_MS, easing = StudioMotion.EaseOut),
        label = "lyricsTopPad",
    )
    val lyricsBottomPadding by animateDpAsState(
        targetValue = if (lyricsFullscreen || isLandscape) 0.dp else 78.dp,
        animationSpec = tween(StudioMotion.STANDARD_MS, easing = StudioMotion.EaseOut),
        label = "lyricsBottomPad",
    )

    // Shared living album-art ambient atmosphere across ALL tabs
    val albumBitmap = remember(media.thumbnailB64) { decodeThumbnailBitmap(media.thumbnailB64) }
    val palette = remember(albumBitmap) { extractLyricsPalette(albumBitmap) }
    val ambientTop by animateColorAsState(
        targetValue = palette.ambientTop,
        animationSpec = tween(StudioMotion.AMBIENT_MS, easing = StudioMotion.EaseInOut),
        label = "mixerAmbientTop",
    )

    val sharedAmbientBrush = remember(ambientTop, selectedTab) {
        if (selectedTab == 3) {
            Brush.verticalGradient(
                0f to ambientTop,
                0.5f to lerp(StudioColors.Bg, ambientTop, 0.24f),
                1f to StudioColors.Bg,
            )
        } else {
            Brush.verticalGradient(
                0f to lerp(StudioColors.Bg, ambientTop, 0.55f),
                0.45f to StudioColors.Bg,
                1f to StudioColors.Bg,
            )
        }
    }

    val dotColor = when (connState) {
        ConnectionState.CONNECTED -> StudioColors.Mint
        ConnectionState.CONNECTING -> StudioColors.Amber
        else -> StudioColors.Danger
    }
    val isConnected = connState == ConnectionState.CONNECTED
    val statusText = if (isConnected) {
        "${meters.engineLatencyMs.toInt()}ms"
    } else {
        statusMsg
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(sharedAmbientBrush),
    ) {
        AnimatedVisibility(
            visible = activeDspChannelId == null,
            enter = fadeIn(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
            exit = fadeOut(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (isLandscape) {
            Box(modifier = Modifier.fillMaxSize()) {
                Row(modifier = Modifier.fillMaxSize()) {
                    // Slim borderless translucent Navigation Rail (NO divider line!)
                    AnimatedVisibility(
                        visible = !(selectedTab == 3 && lyricsFullscreen),
                        enter = expandHorizontally(
                            animationSpec = tween(StudioMotion.STANDARD_MS, easing = StudioMotion.EaseOut),
                            expandFrom = Alignment.Start,
                        ) + fadeIn(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
                        exit = shrinkHorizontally(
                            animationSpec = tween(StudioMotion.STANDARD_MS, easing = StudioMotion.EaseOut),
                            shrinkTowards = Alignment.Start,
                        ) + fadeOut(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
                    ) {
                        StudioNavigationRail(
                            selectedTab = selectedTab,
                            onSelectTab = { selectedTab = it },
                        )
                    }

                    if (selectedTab == 3) {
                        // Full-bleed Lyrics behind status bar with zero solid top bar
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        ) {
                            LyricsScreen(
                                media = media,
                                lyrics = lyrics,
                                loading = lyricsLoading,
                                client = client,
                                topChromePadding = lyricsTopPadding,
                                bottomChromePadding = 0.dp,
                                fullscreen = lyricsFullscreen,
                                onToggleFullscreen = { lyricsFullscreen = !lyricsFullscreen },
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .statusBarsPadding()
                                .navigationBarsPadding(),
                        ) {
                            // Ultra-compact single-row borderless top bar (~36.dp) maximizing fader height
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(36.dp)
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                // Left: dot + SoundFlow + plain tabular latency
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    StudioStatusDot(
                                        color = dotColor,
                                        glowing = isConnected,
                                        size = 6.dp,
                                    )
                                    Text(
                                        text = "SoundFlow",
                                        color = StudioColors.Text,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = statusText,
                                        style = if (isConnected) TabularMono10 else TextStyle(fontSize = 10.sp),
                                        color = StudioColors.Muted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                // Center: compact inline clickable track pill
                                Box(
                                    modifier = Modifier.weight(1f),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CompactLandscapeTrackPill(
                                        media = media,
                                        albumBitmap = albumBitmap,
                                        onOpenLyrics = { selectedTab = 3 },
                                        onTogglePlay = { client.sendMediaCommand("play_pause") },
                                    )
                                }

                                // Right: 3 compact borderless utility icons
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    BorderlessIconButton(
                                        icon = Icons.Default.SystemUpdate,
                                        contentDescription = "Atualizações (Servidor)",
                                        tint = StudioColors.Mint,
                                        size = 30.dp,
                                        iconSize = 16.dp,
                                        onClick = { showUpdate = true },
                                    )
                                    BorderlessIconButton(
                                        icon = Icons.Default.BrightnessHigh,
                                        contentDescription = "Manter tela ligada",
                                        tint = if (keepScreenOn) StudioColors.Amber else StudioColors.Muted,
                                        size = 30.dp,
                                        iconSize = 16.dp,
                                        onClick = handleToggleKeepScreenOn,
                                        onLongClick = handleShowKeepScreenToast,
                                    )
                                    BorderlessIconButton(
                                        icon = Icons.Default.Link,
                                        contentDescription = "Conectar PC",
                                        tint = StudioColors.Cyan,
                                        size = 30.dp,
                                        iconSize = 16.dp,
                                        onClick = { showConnect = true },
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            ) {
                                MixerContentArea(
                                    selectedTab = selectedTab,
                                    config = config,
                                    apps = apps,
                                    meters = meters,
                                    media = media,
                                    lyrics = lyrics,
                                    lyricsLoading = lyricsLoading,
                                    client = client,
                                    stripWidth = 138.dp,
                                    compactLandscape = true,
                                    topChromePadding = 0.dp,
                                    bottomChromePadding = 0.dp,
                                    lyricsFullscreen = lyricsFullscreen,
                                    onToggleLyricsFullscreen = { lyricsFullscreen = !lyricsFullscreen },
                                    onOpenConnect = { showConnect = true },
                                    onOpenDspRack = { chId -> activeDspChannelId = chId },
                                )
                            }
                        }
                    }
                }

                // Ultra-discreet floating status & utility row on landscape Lyrics
                AnimatedVisibility(
                    visible = selectedTab == 3 && !lyricsFullscreen,
                    enter = fadeIn(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) +
                        slideInVertically(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) { -it / 2 },
                    exit = fadeOut(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) +
                        slideOutVertically(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) { -it / 2 },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = 6.dp, end = 14.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(end = 4.dp),
                        ) {
                            StudioStatusDot(
                                color = dotColor,
                                glowing = isConnected,
                                size = 6.dp,
                            )
                            Text(
                                text = statusText,
                                style = if (isConnected) TabularMono9 else TextStyle(fontSize = 9.sp),
                                color = Color.White.copy(alpha = 0.50f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        DiscreetGhostIcon(
                            icon = Icons.Default.SystemUpdate,
                            contentDescription = "Atualizações (Servidor)",
                            tint = StudioColors.Mint,
                            size = 28.dp,
                            iconSize = 15.dp,
                            onClick = { showUpdate = true },
                        )
                        DiscreetGhostIcon(
                            icon = Icons.Default.BrightnessHigh,
                            contentDescription = "Manter tela ligada",
                            tint = if (keepScreenOn) StudioColors.Amber else Color.White,
                            size = 28.dp,
                            iconSize = 15.dp,
                            onClick = handleToggleKeepScreenOn,
                            onLongClick = handleShowKeepScreenToast,
                        )
                        DiscreetGhostIcon(
                            icon = Icons.Default.Link,
                            contentDescription = "Conectar PC",
                            tint = StudioColors.Cyan,
                            size = 28.dp,
                            iconSize = 15.dp,
                            onClick = { showConnect = true },
                        )
                    }
                }
            }
        } else {
            // Portrait Mode — full-bleed transparent system bars sharing ambient canvas
            Box(modifier = Modifier.fillMaxSize()) {
                if (selectedTab == 3) {
                    // Edge-to-edge Lyrics from y = 0 behind status bar and floating dock
                    LyricsScreen(
                        media = media,
                        lyrics = lyrics,
                        loading = lyricsLoading,
                        client = client,
                        topChromePadding = lyricsTopPadding,
                        bottomChromePadding = lyricsBottomPadding,
                        fullscreen = lyricsFullscreen,
                        onToggleFullscreen = { lyricsFullscreen = !lyricsFullscreen },
                    )

                    // Ultra-discreet transparent floating top strip
                    AnimatedVisibility(
                        visible = !lyricsFullscreen,
                        enter = fadeIn(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) +
                            slideInVertically(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) { -it / 2 },
                        exit = fadeOut(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) +
                            slideOutVertically(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) { -it / 2 },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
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
                                StudioStatusDot(
                                    color = dotColor,
                                    glowing = isConnected,
                                    size = 6.dp,
                                )
                                Text(
                                    text = statusText,
                                    style = if (isConnected) TabularMono10 else TextStyle(fontSize = 10.sp),
                                    color = Color.White.copy(alpha = 0.52f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                DiscreetGhostIcon(
                                    icon = Icons.Default.SystemUpdate,
                                    contentDescription = "Atualizações (Servidor)",
                                    tint = StudioColors.Mint,
                                    size = 30.dp,
                                    iconSize = 16.dp,
                                    onClick = { showUpdate = true },
                                )
                                DiscreetGhostIcon(
                                    icon = Icons.Default.BrightnessHigh,
                                    contentDescription = "Manter tela ligada",
                                    tint = if (keepScreenOn) StudioColors.Amber else Color.White,
                                    size = 30.dp,
                                    iconSize = 16.dp,
                                    onClick = handleToggleKeepScreenOn,
                                    onLongClick = handleShowKeepScreenToast,
                                )
                                DiscreetGhostIcon(
                                    icon = Icons.Default.Link,
                                    contentDescription = "Conectar PC",
                                    tint = StudioColors.Cyan,
                                    size = 30.dp,
                                    iconSize = 16.dp,
                                    onClick = { showConnect = true },
                                )
                            }
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Borderless transparent top header blending with living album-art canvas
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 2.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    StudioStatusDot(
                                        color = dotColor,
                                        glowing = isConnected,
                                        size = 7.dp,
                                    )
                                    Text(
                                        text = "SoundFlow",
                                        color = StudioColors.Text,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 17.sp,
                                    )
                                    Text(
                                        text = statusText,
                                        style = if (isConnected) TabularMono10 else TextStyle(fontSize = 10.sp),
                                        color = StudioColors.Muted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    BorderlessIconButton(
                                        icon = Icons.Default.SystemUpdate,
                                        contentDescription = "Atualizações (Servidor)",
                                        tint = StudioColors.Mint,
                                        size = 34.dp,
                                        iconSize = 18.dp,
                                        onClick = { showUpdate = true },
                                    )
                                    BorderlessIconButton(
                                        icon = Icons.Default.BrightnessHigh,
                                        contentDescription = "Manter tela ligada",
                                        tint = if (keepScreenOn) StudioColors.Amber else StudioColors.Muted,
                                        size = 34.dp,
                                        iconSize = 18.dp,
                                        onClick = handleToggleKeepScreenOn,
                                        onLongClick = handleShowKeepScreenToast,
                                    )
                                    BorderlessIconButton(
                                        icon = Icons.Default.Link,
                                        contentDescription = "Conectar PC",
                                        tint = StudioColors.Cyan,
                                        size = 34.dp,
                                        iconSize = 18.dp,
                                        onClick = { showConnect = true },
                                    )
                                }
                            }

                            MediaBar(
                                media = media,
                                compact = false,
                                onAction = { client.sendMediaCommand(it) },
                                onOpenLyrics = { selectedTab = 3 },
                            )
                        }

                        // Content area leaving clearance for floating dock
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 78.dp),
                        ) {
                            MixerContentArea(
                                selectedTab = selectedTab,
                                config = config,
                                apps = apps,
                                meters = meters,
                                media = media,
                                lyrics = lyrics,
                                lyricsLoading = lyricsLoading,
                                client = client,
                                stripWidth = 144.dp,
                                compactLandscape = false,
                                topChromePadding = 0.dp,
                                bottomChromePadding = 0.dp,
                                lyricsFullscreen = lyricsFullscreen,
                                onToggleLyricsFullscreen = { lyricsFullscreen = !lyricsFullscreen },
                                onOpenConnect = { showConnect = true },
                                onOpenDspRack = { chId -> activeDspChannelId = chId },
                            )
                        }
                    }
                }

                // Borderless Floating Studio Navigation Dock
                AnimatedVisibility(
                    visible = !(selectedTab == 3 && lyricsFullscreen),
                    enter = fadeIn(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) +
                        slideInVertically(tween(StudioMotion.STANDARD_MS, easing = StudioMotion.EaseOut)) { it },
                    exit = fadeOut(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) +
                        slideOutVertically(tween(StudioMotion.STANDARD_MS, easing = StudioMotion.EaseOut)) { it },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    FloatingStudioDock(
                        selectedTab = selectedTab,
                        onSelectTab = { selectedTab = it },
                    )
                }
            }
        }

        // Discreet borderless keep-screen-on toast pill (+ OLED auto-dim selector when ON)
        AnimatedVisibility(
            visible = keepScreenToastVisible,
            enter = fadeIn(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) +
                slideInVertically(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) { -it / 2 },
            exit = fadeOut(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) +
                slideOutVertically(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) { -it / 2 },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 48.dp),
        ) {
            FluidSurface(
                radius = if (keepScreenToastEnabled) 20.dp else 999.dp,
                containerColor = StudioColors.Strip.copy(alpha = 0.94f),
                rimColor = Color.Transparent,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.BrightnessHigh,
                            contentDescription = null,
                            tint = if (keepScreenToastEnabled) StudioColors.Amber else StudioColors.Muted,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = if (keepScreenToastEnabled) "Tela sempre ligada" else "Bloqueio de tela normal",
                            color = StudioColors.Text,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }

                    if (keepScreenToastEnabled) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                text = "OLED",
                                color = StudioColors.Dim,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(end = 2.dp),
                            )
                            OledDimOptions.forEach { (label, mins) ->
                                val selected = oledDimMinutes == mins
                                val chipBg by animateColorAsState(
                                    targetValue = if (selected) StudioColors.Amber else Color.White.copy(alpha = 0.08f),
                                    animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                                    label = "oledChipBg_$mins",
                                )
                                val chipFg by animateColorAsState(
                                    targetValue = if (selected) StudioColors.AccentFg else StudioColors.Muted,
                                    animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                                    label = "oledChipFg_$mins",
                                )
                                TactilePressContainer(
                                    onClick = {
                                        onSelectOledDimMinutes(mins)
                                        keepScreenToastSeq += 1
                                    },
                                    pressScale = 0.93f,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(chipBg, RoundedCornerShape(999.dp)),
                                ) {
                                    Text(
                                        text = label,
                                        color = chipFg,
                                        fontSize = 10.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.5.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
            }
        }

        // Full-screen DSP Rack over the shared living ambient canvas
        AnimatedVisibility(
            visible = activeDspChannelId != null,
            enter = fadeIn(tween(StudioMotion.STANDARD_MS, easing = StudioMotion.EaseOut)),
            exit = fadeOut(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
        ) {
            val rackChannelId = activeDspChannelId ?: lastDspChannelId ?: config.inputs.firstOrNull()?.id.orEmpty()
            DspRackScreen(
                config = config,
                meters = meters,
                initialChannelId = rackChannelId,
                client = client,
                onBack = { activeDspChannelId = null },
            )
        }
    }

    if (showConnect) {
        val (ip, port, token) = client.savedHost()
        ConnectDialog(
            initialIp = ip,
            initialPort = port,
            initialToken = token,
            discovered = discovered,
            onDiscover = { client.discoverLanHosts() },
            onConnect = { h, p, t -> client.connect(h, p, t) },
            onDismiss = { showConnect = false },
        )
    }

    if (showUpdate) {
        UpdateDialog(onDismiss = { showUpdate = false })
    }
}

@Composable
private fun CompactLandscapeTrackPill(
    media: MediaState,
    albumBitmap: Bitmap?,
    onOpenLyrics: () -> Unit,
    onTogglePlay: () -> Unit,
) {
    val imageBitmap = remember(albumBitmap) { albumBitmap?.asImageBitmap() }
    FluidSurface(
        radius = 999.dp,
        containerColor = Color.White.copy(alpha = 0.06f),
        rimColor = Color.Transparent,
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp, end = 4.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TactilePressContainer(
                onClick = onOpenLyrics,
                pressScale = 0.96f,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 2.dp),
                ) {
                    if (imageBitmap != null) {
                        Image(
                            bitmap = imageBitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(20.dp)
                                .clip(RoundedCornerShape(6.dp)),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = StudioColors.Muted,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                    Text(
                        text = if (media.available && media.title.isNotBlank()) media.title else "Spotify / YT Music",
                        color = StudioColors.Text,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 180.dp),
                    )
                }
            }

            TactilePressContainer(
                onClick = onTogglePlay,
                pressScale = 0.90f,
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(StudioColors.Mint.copy(alpha = 0.20f), CircleShape),
            ) {
                Box(
                    modifier = Modifier.matchParentSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (media.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = "Play/Pause",
                        tint = StudioColors.Mint,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FloatingStudioDock(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    FluidSurface(
        modifier = modifier.fillMaxWidth(),
        radius = 28.dp,
        containerColor = StudioColors.Panel.copy(alpha = 0.88f),
        rimColor = StudioColors.SubtleRim,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 5.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StudioTabs.forEach { tab ->
                val selected = selectedTab == tab.index
                val pillBg by animateColorAsState(
                    targetValue = if (selected) StudioColors.Mint.copy(alpha = 0.16f) else Color.Transparent,
                    animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                    label = "dockPillBg_${tab.index}",
                )
                val iconTint by animateColorAsState(
                    targetValue = if (selected) StudioColors.Mint else StudioColors.Muted,
                    animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                    label = "dockIconTint_${tab.index}",
                )
                val textTint by animateColorAsState(
                    targetValue = if (selected) StudioColors.Text else StudioColors.Muted,
                    animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                    label = "dockTextTint_${tab.index}",
                )

                TactilePressContainer(
                    onClick = { onSelectTab(tab.index) },
                    pressScale = 0.94f,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(22.dp))
                        .background(pillBg, RoundedCornerShape(22.dp)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = iconTint,
                            modifier = Modifier.size(19.dp),
                        )
                        Text(
                            text = tab.label,
                            color = textTint,
                            fontSize = 9.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioNavigationRail(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
) {
    Column(
        modifier = Modifier
            .width(56.dp)
            .fillMaxHeight()
            .background(Color.Black.copy(alpha = 0.14f))
            .displayCutoutPadding()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        StudioTabs.forEach { tab ->
            val selected = selectedTab == tab.index
            val pillBg by animateColorAsState(
                targetValue = if (selected) StudioColors.Mint.copy(alpha = 0.16f) else Color.Transparent,
                animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                label = "railPillBg_${tab.index}",
            )
            val iconTint by animateColorAsState(
                targetValue = if (selected) StudioColors.Mint else StudioColors.Muted,
                animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                label = "railIconTint_${tab.index}",
            )
            val textTint by animateColorAsState(
                targetValue = if (selected) StudioColors.Text else StudioColors.Muted,
                animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                label = "railTextTint_${tab.index}",
            )

            TactilePressContainer(
                onClick = { onSelectTab(tab.index) },
                pressScale = 0.93f,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(pillBg, RoundedCornerShape(14.dp)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = iconTint,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = tab.label,
                        color = textTint,
                        fontSize = 8.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BorderlessIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    size: Dp,
    iconSize: Dp,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    if (onLongClick == null) {
        TactilePressContainer(
            onClick = onClick,
            pressScale = 0.90f,
            modifier = Modifier
                .size(size)
                .clip(CircleShape),
        ) {
            Box(
                modifier = Modifier.matchParentSize(),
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
    } else {
        val interactionSource = remember { MutableInteractionSource() }
        val pressed by interactionSource.collectIsPressedAsState()
        val haptics = LocalHapticFeedback.current
        val scale by animateFloatAsState(
            targetValue = if (pressed) 0.90f else 1f,
            animationSpec = tween(StudioMotion.PRESS_MS, easing = StudioMotion.EaseOut),
            label = "borderlessIconScale",
        )
        Box(
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClick()
                    },
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongClick()
                    },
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
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DiscreetGhostIcon(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    size: Dp,
    iconSize: Dp,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    if (onLongClick == null) {
        TactilePressContainer(
            onClick = onClick,
            pressScale = 0.88f,
            modifier = Modifier
                .size(size)
                .alpha(0.55f),
        ) {
            Box(
                modifier = Modifier.matchParentSize(),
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
    } else {
        val interactionSource = remember { MutableInteractionSource() }
        val pressed by interactionSource.collectIsPressedAsState()
        val haptics = LocalHapticFeedback.current
        val scale by animateFloatAsState(
            targetValue = if (pressed) 0.88f else 1f,
            animationSpec = tween(StudioMotion.PRESS_MS, easing = StudioMotion.EaseOut),
            label = "ghostIconScale",
        )
        Box(
            modifier = Modifier
                .size(size)
                .alpha(0.55f)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClick()
                    },
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongClick()
                    },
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
}

@Composable
private fun MixerContentArea(
    selectedTab: Int,
    config: MixerConfig,
    apps: List<AudioAppInfo>,
    meters: MeterFrame,
    media: MediaState,
    lyrics: LyricsPayload?,
    lyricsLoading: Boolean,
    client: MixerClient,
    stripWidth: Dp,
    compactLandscape: Boolean,
    topChromePadding: Dp,
    bottomChromePadding: Dp,
    lyricsFullscreen: Boolean = false,
    onToggleLyricsFullscreen: () -> Unit = {},
    onOpenConnect: () -> Unit,
    onOpenDspRack: (String) -> Unit = {},
) {
    val haptics = LocalHapticFeedback.current
    var selectedMixTargetId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(config.hwOutputs, config.buses) {
        val current = selectedMixTargetId
        if (current != null &&
            config.hwOutputs.none { it.id == current } &&
            config.buses.none { it.id == current }
        ) {
            selectedMixTargetId = null
        }
    }

    if (selectedTab == 3) {
        LyricsScreen(
            media = media,
            lyrics = lyrics,
            loading = lyricsLoading,
            client = client,
            topChromePadding = topChromePadding,
            bottomChromePadding = bottomChromePadding,
            fullscreen = lyricsFullscreen,
            onToggleFullscreen = onToggleLyricsFullscreen,
        )
    } else if (selectedTab == 4 && (apps.isNotEmpty() || config.inputs.isNotEmpty())) {
        AppsMixerScreen(
            apps = apps,
            stripWidth = stripWidth,
            compactLandscape = compactLandscape,
            onSetVolume = { processName, volume -> client.setAppSessionVolume(processName, volume) },
            onSetMute = { processName, muted -> client.setAppSessionMute(processName, muted) },
        )
    } else if (config.inputs.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            FluidSurface(
                radius = 20.dp,
                containerColor = Color.White.copy(alpha = 0.05f),
                rimColor = Color.Transparent,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StudioStatusDot(color = StudioColors.Danger, glowing = true, size = 8.dp)
                    Text(
                        "Desconectado do SoundFlow PC",
                        color = StudioColors.Text,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                    )
                    Text(
                        "Toque no ícone de link para escanear o QR ou conectar.",
                        color = StudioColors.Cyan,
                        fontSize = 12.sp,
                        modifier = Modifier.clickable { onOpenConnect() },
                    )
                }
            }
        }
    } else {
        when (selectedTab) {
            // INPUTS FADERS + SUB-MIX SELECTOR + SINGLE HORIZONTALLY SCROLLABLE ROUTE ROW
            0 -> {
                val activeTargetId = selectedMixTargetId
                val activeHwTarget = if (activeTargetId != null) config.hwOutputs.firstOrNull { it.id == activeTargetId } else null
                val activeBusTarget = if (activeTargetId != null && activeHwTarget == null) config.buses.firstOrNull { it.id == activeTargetId } else null
                val targetIsHw = activeHwTarget != null
                val targetKind = if (targetIsHw) "hw" else "bus"
                val targetAccent = when {
                    activeHwTarget != null -> StudioColors.Mint
                    activeBusTarget != null -> StudioColors.Cyan
                    else -> StudioColors.Mint
                }

                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(if (compactLandscape) 4.dp else 6.dp),
                ) {
                    // Ultra-compact Sub-Mix selector row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (compactLandscape) 28.dp else 30.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SubMixTargetPill(
                            label = "Mix Geral",
                            active = activeTargetId == null,
                            activeColor = StudioColors.Mint,
                            activeTextColor = StudioColors.AccentFg,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedMixTargetId = null
                            },
                        )
                        config.hwOutputs.forEach { hw ->
                            SubMixTargetPill(
                                label = hw.name,
                                active = activeTargetId == hw.id,
                                activeColor = StudioColors.Mint,
                                activeTextColor = StudioColors.AccentFg,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedMixTargetId = hw.id
                                },
                            )
                        }
                        config.buses.forEach { bus ->
                            SubMixTargetPill(
                                label = bus.name,
                                active = activeTargetId == bus.id,
                                activeColor = StudioColors.Cyan,
                                activeTextColor = StudioColors.SecondaryFg,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedMixTargetId = bus.id
                                },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(if (compactLandscape) 8.dp else 10.dp),
                    ) {
                        config.inputs.forEach { ch ->
                            val m = meters.inputs[ch.id]
                            val isSubMix = activeTargetId != null
                            val isRouted = if (activeTargetId != null) {
                                ch.hwRoutes.contains(activeTargetId) || ch.busRoutes.contains(activeTargetId)
                            } else {
                                true
                            }
                            val displayDb = if (activeTargetId != null) {
                                ch.routeGains[activeTargetId] ?: 0f
                            } else {
                                ch.volumeDb
                            }
                            val dbColor = when {
                                !isSubMix -> StudioColors.Muted
                                isRouted -> targetAccent
                                else -> targetAccent.copy(alpha = 0.45f)
                            }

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
                                            horizontal = if (compactLandscape) 8.dp else 10.dp,
                                            vertical = if (compactLandscape) 7.dp else 10.dp,
                                        ),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        text = ch.name,
                                        color = StudioColors.Text,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = fmtDb(displayDb),
                                        style = TabularMono11,
                                        color = dbColor,
                                        maxLines = 1,
                                    )

                                    Spacer(Modifier.height(if (compactLandscape) 3.dp else 6.dp))

                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth(),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        VerticalFaderMeter(
                                            valueDb = displayDb,
                                            peakLDb = m?.peakLDb ?: -60f,
                                            peakRDb = m?.peakRDb ?: -60f,
                                            accent = if (isSubMix) targetAccent else StudioColors.Mint,
                                            onValueChange = { newDb ->
                                                if (activeTargetId != null) {
                                                    client.setChannelRouteGain(ch.id, activeTargetId, newDb)
                                                } else {
                                                    client.setChannelVolume(ch.id, newDb)
                                                }
                                            },
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .alpha(if (isRouted) 1f else 0.42f),
                                        )

                                        if (isSubMix && !isRouted && activeTargetId != null) {
                                            TactilePressContainer(
                                                onClick = {
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    client.toggleChannelRoute(ch.id, targetKind, activeTargetId)
                                                },
                                                pressScale = 0.94f,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(StudioColors.Strip.copy(alpha = 0.92f), RoundedCornerShape(999.dp)),
                                            ) {
                                                Text(
                                                    text = "Sem rota · Ativar",
                                                    color = targetAccent,
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                )
                                            }
                                        }
                                    }

                                    Spacer(Modifier.height(if (compactLandscape) 4.dp else 6.dp))

                                    // ONE single horizontally scrollable route pill row (HW Outputs + Buses)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        config.hwOutputs.forEach { hw ->
                                            val active = ch.hwRoutes.contains(hw.id)
                                            RouteButton(
                                                label = hw.name,
                                                active = active,
                                                activeColor = StudioColors.Mint,
                                                activeTextColor = StudioColors.AccentFg,
                                                onClick = {
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    client.toggleChannelRoute(ch.id, "hw", hw.id)
                                                },
                                            )
                                        }
                                        config.buses.forEachIndexed { idx, bus ->
                                            val active = ch.busRoutes.contains(bus.id)
                                            val busLabel = if (bus.name.isNotBlank() && bus.name.length <= 6) {
                                                bus.name
                                            } else {
                                                "B${idx + 1}"
                                            }
                                            RouteButton(
                                                label = busLabel,
                                                active = active,
                                                activeColor = StudioColors.Cyan,
                                                activeTextColor = StudioColors.SecondaryFg,
                                                onClick = {
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    client.toggleChannelRoute(ch.id, "bus", bus.id)
                                                },
                                            )
                                        }
                                    }

                                    Spacer(Modifier.height(if (compactLandscape) 5.dp else 6.dp))

                                    // Borderless M / S / FX row
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        StripPill("M", ch.muted, StudioColors.Danger, Modifier.weight(1f)) {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            client.toggleChannelMute(ch.id)
                                        }
                                        StripPill("S", ch.solo, StudioColors.Amber, Modifier.weight(1f)) {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            client.toggleChannelSolo(ch.id)
                                        }
                                        StripPill(
                                            label = "FX",
                                            active = ch.fxEnabled,
                                            activeColor = StudioColors.Mint,
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                client.toggleChannelFx(ch.id)
                                            },
                                            onLongClick = {
                                                onOpenDspRack(ch.id)
                                            },
                                        )
                                    }

                                    Spacer(Modifier.height(if (compactLandscape) 4.dp else 5.dp))

                                    val rackActive = ch.dspChain.isNotEmpty() && ch.fxEnabled
                                    val rackBg by animateColorAsState(
                                        targetValue = if (rackActive) {
                                            StudioColors.Mint.copy(alpha = 0.14f)
                                        } else {
                                            Color.White.copy(alpha = 0.055f)
                                        },
                                        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                                        label = "rackPillBg_${ch.id}",
                                    )
                                    val rackFg by animateColorAsState(
                                        targetValue = if (rackActive) StudioColors.Mint else StudioColors.Muted,
                                        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                                        label = "rackPillFg_${ch.id}",
                                    )
                                    TactilePressContainer(
                                        onClick = { onOpenDspRack(ch.id) },
                                        pressScale = 0.95f,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(if (compactLandscape) 24.dp else 27.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(rackBg, RoundedCornerShape(8.dp)),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxSize(),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Tune,
                                                contentDescription = null,
                                                tint = rackFg,
                                                modifier = Modifier.size(if (compactLandscape) 11.dp else 12.dp),
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = "Rack (${ch.dspChain.size})",
                                                style = TabularMono10,
                                                color = rackFg,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // OUTPUTS & BUSES
            1 -> {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(if (compactLandscape) 8.dp else 10.dp),
                ) {
                    config.hwOutputs.forEach { hw ->
                        val m = meters.hwOutputs[hw.id]
                        OutputFaderCard(
                            title = hw.name,
                            subtitle = "HW",
                            volumeDb = hw.volumeDb,
                            muted = hw.muted,
                            peakLDb = m?.peakLDb ?: -60f,
                            peakRDb = m?.peakRDb ?: -60f,
                            accent = StudioColors.Mint,
                            cardWidth = stripWidth,
                            compactLandscape = compactLandscape,
                            onVolume = { client.setOutputVolume("hw", hw.id, it) },
                            onMute = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                client.toggleOutputMute("hw", hw.id)
                            },
                        )
                    }
                    config.buses.forEach { bus ->
                        val m = meters.buses[bus.id]
                        OutputFaderCard(
                            title = bus.name,
                            subtitle = "BUS",
                            volumeDb = bus.volumeDb,
                            muted = bus.muted,
                            peakLDb = m?.peakLDb ?: -60f,
                            peakRDb = m?.peakRDb ?: -60f,
                            accent = StudioColors.Cyan,
                            cardWidth = stripWidth,
                            compactLandscape = compactLandscape,
                            onVolume = { client.setOutputVolume("bus", bus.id, it) },
                            onMute = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                client.toggleOutputMute("bus", bus.id)
                            },
                        )
                    }
                }
            }

            // AUDIO DECK (STREAM DECK STYLE)
            2 -> {
                AudioDeckScreen(
                    config = config,
                    meters = meters,
                    media = media,
                    client = client,
                )
            }
        }
    }
}

@Composable
private fun SubMixTargetPill(
    label: String,
    active: Boolean,
    activeColor: Color,
    activeTextColor: Color,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = if (active) activeColor else Color.White.copy(alpha = 0.06f),
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "subMixBg_$label",
    )
    val textColor by animateColorAsState(
        targetValue = if (active) activeTextColor else StudioColors.Muted,
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "subMixFg_$label",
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
                    .padding(horizontal = 11.dp),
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

@Composable
private fun RouteButton(
    label: String,
    active: Boolean,
    activeColor: Color,
    activeTextColor: Color,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = if (active) activeColor else Color.White.copy(alpha = 0.07f),
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "routeBg_$label",
    )
    val textColor by animateColorAsState(
        targetValue = if (active) activeTextColor else StudioColors.Muted,
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "routeText_$label",
    )

    TactilePressContainer(
        onClick = onClick,
        pressScale = 0.94f,
        haptic = false,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg, RoundedCornerShape(8.dp)),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = textColor,
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.sp,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StripPill(
    label: String,
    active: Boolean,
    activeColor: Color,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = if (active) activeColor else Color.White.copy(alpha = 0.06f),
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "pillBg_$label",
    )
    val textColor by animateColorAsState(
        targetValue = if (active) StudioColors.AccentFg else StudioColors.Muted,
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "pillText_$label",
    )

    if (onLongClick == null) {
        TactilePressContainer(
            onClick = onClick,
            pressScale = 0.94f,
            haptic = false,
            modifier = modifier
                .clip(RoundedCornerShape(8.dp))
                .background(bg, RoundedCornerShape(8.dp)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = textColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    maxLines = 1,
                )
            }
        }
    } else {
        val interactionSource = remember { MutableInteractionSource() }
        val pressed by interactionSource.collectIsPressedAsState()
        val haptics = LocalHapticFeedback.current
        val scale by animateFloatAsState(
            targetValue = if (pressed) 0.94f else 1f,
            animationSpec = tween(StudioMotion.PRESS_MS, easing = StudioMotion.EaseOut),
            label = "stripPillScale_$label",
        )
        Box(
            modifier = modifier
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(RoundedCornerShape(8.dp))
                .background(bg, RoundedCornerShape(8.dp))
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick,
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongClick()
                    },
                )
                .padding(vertical = 6.dp, horizontal = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = textColor,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun OutputFaderCard(
    title: String,
    subtitle: String,
    volumeDb: Float,
    muted: Boolean,
    peakLDb: Float,
    peakRDb: Float,
    accent: Color,
    cardWidth: Dp,
    compactLandscape: Boolean,
    onVolume: (Float) -> Unit,
    onMute: () -> Unit,
) {
    FluidSurface(
        modifier = Modifier
            .width(cardWidth)
            .fillMaxHeight(),
        radius = 18.dp,
        containerColor = Color.White.copy(alpha = 0.045f),
        rimColor = Color.Transparent,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    horizontal = if (compactLandscape) 8.dp else 10.dp,
                    vertical = if (compactLandscape) 7.dp else 10.dp,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = title,
                color = StudioColors.Text,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .background(accent, CircleShape),
                )
                Text(
                    text = subtitle,
                    color = StudioColors.Muted,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
            Text(
                text = fmtDb(volumeDb),
                style = TabularMono11,
                color = StudioColors.Muted,
                maxLines = 1,
            )

            Spacer(Modifier.height(if (compactLandscape) 3.dp else 5.dp))

            VerticalFaderMeter(
                valueDb = volumeDb,
                peakLDb = peakLDb,
                peakRDb = peakRDb,
                accent = accent,
                onValueChange = onVolume,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )

            Spacer(Modifier.height(if (compactLandscape) 4.dp else 6.dp))

            StripPill("MUTE", muted, StudioColors.Danger, Modifier.fillMaxWidth(), onClick = onMute)
        }
    }
}
