package com.soundflow.remote.ui

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundflow.remote.model.ChannelMeter
import com.soundflow.remote.model.ChannelStripConfig
import com.soundflow.remote.model.DspNodeConfig
import com.soundflow.remote.model.DspParams
import com.soundflow.remote.model.MeterFrame
import com.soundflow.remote.model.MixerConfig
import com.soundflow.remote.network.MixerClient
import com.soundflow.remote.ui.dsp.ALL_DSP_KINDS
import com.soundflow.remote.ui.dsp.CompressorEditorCard
import com.soundflow.remote.ui.dsp.DeEsserEditorCard
import com.soundflow.remote.ui.dsp.DspTabularStyle
import com.soundflow.remote.ui.dsp.EqEditorCard
import com.soundflow.remote.ui.dsp.GainEditorCard
import com.soundflow.remote.ui.dsp.GateEditorCard
import com.soundflow.remote.ui.dsp.LimiterEditorCard
import com.soundflow.remote.ui.dsp.NoiseSuppressionEditorCard
import com.soundflow.remote.ui.dsp.ReverbEditorCard
import com.soundflow.remote.ui.dsp.SaturatorEditorCard
import com.soundflow.remote.ui.dsp.dspKindAccent
import com.soundflow.remote.ui.dsp.dspKindMeta
import com.soundflow.remote.ui.theme.FluidSurface
import com.soundflow.remote.ui.theme.StudioColors
import com.soundflow.remote.ui.theme.StudioMotion
import com.soundflow.remote.ui.theme.TactilePressContainer
import java.util.Locale
import kotlin.math.abs

@Composable
fun DspRackScreen(
    config: MixerConfig,
    meters: MeterFrame,
    initialChannelId: String,
    client: MixerClient,
    onBack: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    BackHandler { onBack() }

    var selectedChannelId by remember(initialChannelId) { mutableStateOf(initialChannelId) }
    var selectedNodeId by remember { mutableStateOf<String?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showCopyDialog by remember { mutableStateOf(false) }

    // Track chain IDs so newly added effects auto-select when StateSync arrives
    var lastChannelId by remember { mutableStateOf<String?>(null) }
    var lastChainIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingAddBeforeIds by remember { mutableStateOf<Set<String>?>(null) }

    // Auto-fallback if the selected channel was removed
    LaunchedEffect(config.inputs) {
        if (config.inputs.isNotEmpty() && config.inputs.none { it.id == selectedChannelId }) {
            selectedChannelId = config.inputs.first().id
        }
    }

    val channel = config.inputs.firstOrNull { it.id == selectedChannelId }
        ?: config.inputs.firstOrNull()

    LaunchedEffect(channel?.id, channel?.dspChain) {
        if (channel == null) {
            selectedNodeId = null
            lastChannelId = null
            lastChainIds = emptySet()
            pendingAddBeforeIds = null
            return@LaunchedEffect
        }
        val chain = channel.dspChain
        val currentIds = chain.map { it.id }.toSet()

        if (lastChannelId != channel.id) {
            lastChannelId = channel.id
            lastChainIds = currentIds
            pendingAddBeforeIds = null
            selectedNodeId = chain.firstOrNull()?.id
            return@LaunchedEffect
        }

        val pendingBefore = pendingAddBeforeIds
        if (pendingBefore != null) {
            val newlyAdded = chain.lastOrNull { it.id !in pendingBefore }
            if (newlyAdded != null) {
                selectedNodeId = newlyAdded.id
                pendingAddBeforeIds = null
                lastChainIds = currentIds
                return@LaunchedEffect
            }
        }

        if (chain.size > lastChainIds.size) {
            val newlyAdded = chain.lastOrNull { it.id !in lastChainIds }
            if (newlyAdded != null) {
                selectedNodeId = newlyAdded.id
                lastChainIds = currentIds
                return@LaunchedEffect
            }
        }

        lastChainIds = currentIds
        if (selectedNodeId == null || chain.none { it.id == selectedNodeId }) {
            selectedNodeId = chain.firstOrNull()?.id
        }
    }

    val channelMeter = channel?.let { meters.inputs[it.id] }
    val selectedNode = channel?.dspChain?.firstOrNull { it.id == selectedNodeId }
        ?: channel?.dspChain?.firstOrNull()

    val moveNode: (DspNodeConfig, Int) -> Unit = { node, delta ->
        if (channel != null) {
            val ids = channel.dspChain.map { it.id }.toMutableList()
            val idx = ids.indexOf(node.id)
            val targetIdx = idx + delta
            if (idx >= 0 && targetIdx in ids.indices) {
                val tmp = ids[idx]
                ids[idx] = ids[targetIdx]
                ids[targetIdx] = tmp
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                client.reorderDspNodes(channel.id, ids)
            }
        }
    }

    val removeNode: (DspNodeConfig) -> Unit = { node ->
        if (channel != null) {
            val chain = channel.dspChain
            val idx = chain.indexOfFirst { it.id == node.id }
            if (selectedNodeId == node.id && chain.size > 1) {
                val fallbackIdx = if (idx < chain.lastIndex) idx + 1 else idx - 1
                selectedNodeId = chain.getOrNull(fallbackIdx)?.id
            } else if (chain.size <= 1) {
                selectedNodeId = null
            }
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            client.removeDspNode(channel.id, node.id)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .displayCutoutPadding()
            .statusBarsPadding(),
    ) {
        if (channel == null) {
            DspRackDisconnectedTopBar(onBack = onBack)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                FluidSurface(
                    radius = 20.dp,
                    containerColor = Color.White.copy(alpha = 0.045f),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = null,
                            tint = StudioColors.Muted,
                            modifier = Modifier.size(28.dp),
                        )
                        Text(
                            text = "Nenhum canal disponível",
                            color = StudioColors.Text,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Conecte-se ao SoundFlow PC para editar a cadeia DSP.",
                            color = StudioColors.Muted,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                        )
                        RackActionPill(
                            label = "Voltar",
                            containerColor = Color.White.copy(alpha = 0.08f),
                            contentColor = StudioColors.Text,
                            onClick = onBack,
                        )
                    }
                }
            }
        } else {
            val canCopy = config.inputs.size >= 2 && channel.dspChain.isNotEmpty()

            DspRackTopBar(
                channels = config.inputs,
                selectedChannel = channel,
                canCopy = canCopy,
                compact = isLandscape,
                onBack = onBack,
                onSelectChannel = { chId ->
                    if (chId != selectedChannelId) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        selectedChannelId = chId
                    }
                },
                onToggleFx = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    client.toggleChannelFx(channel.id)
                },
                onOpenAdd = { showAddDialog = true },
                onOpenCopy = { if (canCopy) showCopyDialog = true },
            )

            if (isLandscape) {
                // 2-Column Landscape Console
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = 10.dp, end = 12.dp, top = 4.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Left Chain Column (230.dp)
                    Column(
                        modifier = Modifier
                            .width(230.dp)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "CADEIA DSP",
                                color = StudioColors.Dim,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                            )
                            Text(
                                text = "${channel.dspChain.size}",
                                style = DspTabularStyle,
                                color = StudioColors.Muted,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        if (!channel.fxEnabled && channel.dspChain.isNotEmpty()) {
                            GlobalFxBypassBanner(
                                compact = true,
                                onEnable = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    client.toggleChannelFx(channel.id)
                                },
                            )
                        }

                        if (channel.dspChain.isEmpty()) {
                            FluidSurface(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                radius = 16.dp,
                                containerColor = Color.White.copy(alpha = 0.035f),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "Sem efeitos",
                                        color = StudioColors.Dim,
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                contentPadding = PaddingValues(bottom = 4.dp),
                            ) {
                                itemsIndexed(
                                    items = channel.dspChain,
                                    key = { _, n -> n.id },
                                ) { idx, node ->
                                    val isSelected = node.id == selectedNode?.id
                                    val grDb = channelMeter?.dspGrDb?.get(node.id) ?: 0f
                                    LandscapeChainRow(
                                        index = idx,
                                        node = node,
                                        selected = isSelected,
                                        globalFxEnabled = channel.fxEnabled,
                                        grDb = grDb,
                                        canMoveUp = idx > 0,
                                        canMoveDown = idx < channel.dspChain.lastIndex,
                                        onSelect = {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            selectedNodeId = node.id
                                        },
                                        onToggleBypass = {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            client.toggleDspNodeBypass(channel.id, node.id)
                                        },
                                        onMoveUp = { moveNode(node, -1) },
                                        onMoveDown = { moveNode(node, 1) },
                                        onRemove = { removeNode(node) },
                                    )
                                }
                            }
                        }

                        RackActionPill(
                            label = "Efeito",
                            icon = Icons.Default.Add,
                            containerColor = StudioColors.Mint.copy(alpha = 0.14f),
                            contentColor = StudioColors.Mint,
                            fullWidth = true,
                            onClick = { showAddDialog = true },
                        )
                    }

                    // Right Spacious Editor Column
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        if (channel.dspChain.isEmpty() || selectedNode == null) {
                            DspRackEmptyState(
                                channelName = channel.name,
                                onAddEffect = { showAddDialog = true },
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(bottom = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                DspNodeEditorContainer(
                                    channel = channel,
                                    allChannels = config.inputs,
                                    node = selectedNode,
                                    meter = channelMeter,
                                    client = client,
                                )
                            }
                        }
                    }
                }
            } else {
                // Portrait Layout: Horizontal Chain Strip + Vertical Editor
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    if (!channel.fxEnabled && channel.dspChain.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 12.dp, top = 4.dp),
                        ) {
                            GlobalFxBypassBanner(
                                compact = false,
                                onEnable = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    client.toggleChannelFx(channel.id)
                                },
                            )
                        }
                    }

                    if (channel.dspChain.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            channel.dspChain.forEachIndexed { idx, node ->
                                val isSelected = node.id == selectedNode?.id
                                val grDb = channelMeter?.dspGrDb?.get(node.id) ?: 0f
                                PortraitChainCard(
                                    index = idx,
                                    node = node,
                                    selected = isSelected,
                                    globalFxEnabled = channel.fxEnabled,
                                    grDb = grDb,
                                    canMoveLeft = idx > 0,
                                    canMoveRight = idx < channel.dspChain.lastIndex,
                                    onSelect = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selectedNodeId = node.id
                                    },
                                    onToggleBypass = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        client.toggleDspNodeBypass(channel.id, node.id)
                                    },
                                    onMoveLeft = { moveNode(node, -1) },
                                    onMoveRight = { moveNode(node, 1) },
                                    onRemove = { removeNode(node) },
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .navigationBarsPadding(),
                    ) {
                        if (channel.dspChain.isEmpty() || selectedNode == null) {
                            DspRackEmptyState(
                                channelName = channel.name,
                                onAddEffect = { showAddDialog = true },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(16.dp),
                            )
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                DspNodeEditorContainer(
                                    channel = channel,
                                    allChannels = config.inputs,
                                    node = selectedNode,
                                    meter = channelMeter,
                                    client = client,
                                )
                            }
                        }
                    }
                }
            }

            if (showAddDialog) {
                AddDspEffectDialog(
                    onAdd = { kind ->
                        pendingAddBeforeIds = channel.dspChain.map { it.id }.toSet()
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        client.addDspNode(channel.id, kind)
                        showAddDialog = false
                    },
                    onDismiss = { showAddDialog = false },
                )
            }

            if (showCopyDialog) {
                val targets = config.inputs.filter { it.id != channel.id }
                if (targets.isNotEmpty()) {
                    CopyDspRackDialog(
                        sourceChannel = channel,
                        targets = targets,
                        onCopy = { targetId, mode ->
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            client.copyDspChain(channel.id, targetId, mode)
                            showCopyDialog = false
                        },
                        onDismiss = { showCopyDialog = false },
                    )
                }
            }
        }
    }
}

@Composable
private fun DspRackDisconnectedTopBar(onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 10.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RackIconButton(
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "Voltar",
            tint = StudioColors.Text,
            onClick = onBack,
        )
        Text(
            text = "DSP Rack",
            color = StudioColors.Text,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun DspRackTopBar(
    channels: List<ChannelStripConfig>,
    selectedChannel: ChannelStripConfig,
    canCopy: Boolean,
    compact: Boolean,
    onBack: () -> Unit,
    onSelectChannel: (String) -> Unit,
    onToggleFx: () -> Unit,
    onOpenAdd: () -> Unit,
    onOpenCopy: () -> Unit,
) {
    val barHeight = if (compact) 42.dp else 48.dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(barHeight)
            .padding(start = 8.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        RackIconButton(
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "Voltar",
            tint = StudioColors.Text,
            size = if (compact) 32.dp else 36.dp,
            onClick = onBack,
        )

        // Horizontally scrollable quick channel selector pills
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            channels.forEach { ch ->
                val active = ch.id == selectedChannel.id
                val bg by animateColorAsState(
                    targetValue = if (active) StudioColors.Mint.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.055f),
                    animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                    label = "rackChBg_${ch.id}",
                )
                val fg by animateColorAsState(
                    targetValue = if (active) StudioColors.Mint else StudioColors.Muted,
                    animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                    label = "rackChFg_${ch.id}",
                )

                TactilePressContainer(
                    onClick = { onSelectChannel(ch.id) },
                    pressScale = 0.94f,
                    haptic = false,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(bg, RoundedCornerShape(999.dp)),
                ) {
                    Row(
                        modifier = Modifier.padding(
                            start = if (compact) 9.dp else 11.dp,
                            end = if (compact) 9.dp else 11.dp,
                            top = if (compact) 5.dp else 6.dp,
                            bottom = if (compact) 5.dp else 6.dp,
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = ch.name,
                            color = if (active) StudioColors.Text else fg,
                            fontSize = if (compact) 11.sp else 11.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 120.dp),
                        )
                        if (ch.dspChain.isNotEmpty()) {
                            Text(
                                text = "${ch.dspChain.size}",
                                style = DspTabularStyle,
                                color = fg,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // Global FX toggle pill
        val fxBg by animateColorAsState(
            targetValue = if (selectedChannel.fxEnabled) StudioColors.Mint else Color.White.copy(alpha = 0.07f),
            animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
            label = "globalFxBg",
        )
        val fxFg by animateColorAsState(
            targetValue = if (selectedChannel.fxEnabled) StudioColors.AccentFg else StudioColors.Muted,
            animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
            label = "globalFxFg",
        )
        TactilePressContainer(
            onClick = onToggleFx,
            pressScale = 0.93f,
            haptic = false,
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(fxBg, RoundedCornerShape(999.dp)),
        ) {
            Box(
                modifier = Modifier.padding(
                    start = 10.dp,
                    end = 10.dp,
                    top = if (compact) 5.dp else 6.dp,
                    bottom = if (compact) 5.dp else 6.dp,
                ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "FX",
                    color = fxFg,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }

        // + Efeito pill button
        TactilePressContainer(
            onClick = onOpenAdd,
            pressScale = 0.94f,
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(Color.White.copy(alpha = 0.09f), RoundedCornerShape(999.dp)),
        ) {
            Row(
                modifier = Modifier.padding(
                    start = 8.dp,
                    end = 10.dp,
                    top = if (compact) 5.dp else 6.dp,
                    bottom = if (compact) 5.dp else 6.dp,
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    tint = StudioColors.Mint,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "Efeito",
                    color = StudioColors.Text,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        // Copy Rack icon button
        RackIconButton(
            icon = Icons.Default.ContentCopy,
            contentDescription = "Copiar Rack",
            tint = if (canCopy) StudioColors.Cyan else StudioColors.Dim,
            size = if (compact) 30.dp else 34.dp,
            iconSize = if (compact) 15.dp else 17.dp,
            enabled = canCopy,
            onClick = onOpenCopy,
        )
    }
}

@Composable
private fun RackIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    size: androidx.compose.ui.unit.Dp = 34.dp,
    iconSize: androidx.compose.ui.unit.Dp = 18.dp,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    TactilePressContainer(
        onClick = onClick,
        enabled = enabled,
        pressScale = 0.90f,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = if (enabled) 0.06f else 0.025f), CircleShape)
            .alpha(if (enabled) 1f else 0.45f),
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
}

@Composable
private fun RackActionPill(
    label: String,
    icon: ImageVector? = null,
    containerColor: Color,
    contentColor: Color,
    fullWidth: Boolean = false,
    onClick: () -> Unit,
) {
    TactilePressContainer(
        onClick = onClick,
        pressScale = 0.95f,
        modifier = Modifier
            .then(if (fullWidth) Modifier.fillMaxWidth() else Modifier)
            .clip(RoundedCornerShape(12.dp))
            .background(containerColor, RoundedCornerShape(12.dp)),
    ) {
        Row(
            modifier = Modifier
                .then(if (fullWidth) Modifier.fillMaxWidth() else Modifier)
                .padding(start = 14.dp, end = 14.dp, top = 9.dp, bottom = 9.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text = label,
                color = contentColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun GlobalFxBypassBanner(
    compact: Boolean,
    onEnable: () -> Unit,
) {
    TactilePressContainer(
        onClick = onEnable,
        pressScale = 0.98f,
        haptic = false,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(StudioColors.Amber.copy(alpha = 0.12f), RoundedCornerShape(12.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 10.dp,
                    end = 10.dp,
                    top = if (compact) 6.dp else 7.dp,
                    bottom = if (compact) 6.dp else 7.dp,
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "FX global desativado",
                color = StudioColors.Amber,
                fontSize = if (compact) 10.sp else 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "Ativar",
                color = StudioColors.Amber,
                fontSize = if (compact) 10.sp else 10.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun NodePowerDot(
    active: Boolean,
    accent: Color,
    globalFxEnabled: Boolean,
    onClick: () -> Unit,
) {
    val dotColor by animateColorAsState(
        targetValue = when {
            active && globalFxEnabled -> accent
            active -> accent.copy(alpha = 0.45f)
            else -> Color.White.copy(alpha = 0.18f)
        },
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "nodePowerDot",
    )

    TactilePressContainer(
        onClick = onClick,
        pressScale = 0.85f,
        haptic = false,
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape),
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .drawBehind {
                    if (active && globalFxEnabled) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(dotColor.copy(alpha = 0.42f), Color.Transparent),
                                center = center,
                                radius = 9.dp.toPx(),
                            ),
                            radius = 9.dp.toPx(),
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(8.5.dp)
                    .background(dotColor, CircleShape),
            )
        }
    }
}

@Composable
private fun MiniChainIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    TactilePressContainer(
        onClick = onClick,
        enabled = enabled,
        pressScale = 0.88f,
        haptic = false,
        modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = if (enabled) 0.08f else 0.02f), CircleShape)
            .alpha(if (enabled) 1f else 0.30f),
    ) {
        Box(
            modifier = Modifier.matchParentSize(),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun GrBadge(grDb: Float, accent: Color) {
    val absGr = abs(grDb)
    if (absGr > 0.2f) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(accent.copy(alpha = 0.16f))
                .padding(start = 5.dp, end = 5.dp, top = 1.dp, bottom = 1.dp),
        ) {
            Text(
                text = String.format(Locale.US, "-%.1f", absGr),
                style = DspTabularStyle,
                color = accent,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PortraitChainCard(
    index: Int,
    node: DspNodeConfig,
    selected: Boolean,
    globalFxEnabled: Boolean,
    grDb: Float,
    canMoveLeft: Boolean,
    canMoveRight: Boolean,
    onSelect: () -> Unit,
    onToggleBypass: () -> Unit,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    onRemove: () -> Unit,
) {
    val meta = remember(node.kind) { dspKindMeta(node.kind) }
    val accent = dspKindAccent(node.kind)
    val active = !node.bypassed
    val bg by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = 0.15f) else Color.White.copy(alpha = 0.048f),
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "pCardBg_${node.id}",
    )

    TactilePressContainer(
        onClick = onSelect,
        pressScale = 0.96f,
        haptic = false,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(bg, RoundedCornerShape(14.dp))
            .alpha(if (active && globalFxEnabled) 1f else if (selected) 0.85f else 0.62f),
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 104.dp)
                .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 7.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                NodePowerDot(
                    active = active,
                    accent = accent,
                    globalFxEnabled = globalFxEnabled,
                    onClick = onToggleBypass,
                )
                Text(
                    text = String.format(Locale.US, "%02d", index + 1),
                    style = DspTabularStyle,
                    color = StudioColors.Dim,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.width(2.dp))
                GrBadge(grDb = grDb, accent = accent)
            }

            Text(
                text = meta.shortLabel,
                color = if (selected) StudioColors.Text else StudioColors.Muted,
                fontSize = 11.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp),
            )

            if (selected) {
                Row(
                    modifier = Modifier.padding(start = 2.dp, top = 1.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MiniChainIconButton(
                        icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "Mover para esquerda",
                        tint = StudioColors.Text,
                        enabled = canMoveLeft,
                        onClick = onMoveLeft,
                    )
                    MiniChainIconButton(
                        icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Mover para direita",
                        tint = StudioColors.Text,
                        enabled = canMoveRight,
                        onClick = onMoveRight,
                    )
                    MiniChainIconButton(
                        icon = Icons.Default.Close,
                        contentDescription = "Remover efeito",
                        tint = StudioColors.Danger,
                        onClick = onRemove,
                    )
                }
            }
        }
    }
}

@Composable
private fun LandscapeChainRow(
    index: Int,
    node: DspNodeConfig,
    selected: Boolean,
    globalFxEnabled: Boolean,
    grDb: Float,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onSelect: () -> Unit,
    onToggleBypass: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    val meta = remember(node.kind) { dspKindMeta(node.kind) }
    val accent = dspKindAccent(node.kind)
    val active = !node.bypassed
    val bg by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.042f),
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "lRowBg_${node.id}",
    )

    TactilePressContainer(
        onClick = onSelect,
        pressScale = 0.97f,
        haptic = false,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(bg, RoundedCornerShape(13.dp))
            .alpha(if (active && globalFxEnabled) 1f else if (selected) 0.85f else 0.60f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                NodePowerDot(
                    active = active,
                    accent = accent,
                    globalFxEnabled = globalFxEnabled,
                    onClick = onToggleBypass,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = meta.label,
                        color = if (selected) StudioColors.Text else StudioColors.Muted,
                        fontSize = 11.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = String.format(Locale.US, "%02d · %s", index + 1, if (active) "Ativo" else "Bypass"),
                        style = DspTabularStyle,
                        color = if (active) StudioColors.Dim else StudioColors.Amber.copy(alpha = 0.72f),
                        fontSize = 9.sp,
                        maxLines = 1,
                    )
                }
                GrBadge(grDb = grDb, accent = accent)
            }

            if (selected) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 26.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MiniChainIconButton(
                        icon = Icons.Default.KeyboardArrowUp,
                        contentDescription = "Mover para cima",
                        tint = StudioColors.Text,
                        enabled = canMoveUp,
                        onClick = onMoveUp,
                    )
                    MiniChainIconButton(
                        icon = Icons.Default.KeyboardArrowDown,
                        contentDescription = "Mover para baixo",
                        tint = StudioColors.Text,
                        enabled = canMoveDown,
                        onClick = onMoveDown,
                    )
                    Spacer(Modifier.weight(1f))
                    MiniChainIconButton(
                        icon = Icons.Default.Close,
                        contentDescription = "Remover efeito",
                        tint = StudioColors.Danger,
                        onClick = onRemove,
                    )
                }
            }
        }
    }
}

@Composable
private fun DspNodeEditorContainer(
    channel: ChannelStripConfig,
    allChannels: List<ChannelStripConfig>,
    node: DspNodeConfig,
    meter: ChannelMeter?,
    client: MixerClient,
) {
    AnimatedContent(
        targetState = node.id,
        transitionSpec = {
            (fadeIn(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) +
                scaleIn(
                    initialScale = 0.985f,
                    animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                )) togetherWith
                fadeOut(tween(120, easing = StudioMotion.EaseOut))
        },
        label = "dspEditorTransition",
    ) { targetNodeId ->
        val activeNode = channel.dspChain.firstOrNull { it.id == targetNodeId } ?: node
        val meta = remember(activeNode.kind) { dspKindMeta(activeNode.kind) }
        val accent = dspKindAccent(activeNode.kind)
        val active = !activeNode.bypassed
        val onParamsChange: (DspParams, Boolean) -> Unit = { next, commit ->
            client.updateDspNodeParams(channel.id, activeNode.id, next, commit)
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Compact editorial header for the selected effect
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(if (active && channel.fxEnabled) accent else StudioColors.Dim, CircleShape),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = meta.label,
                            color = StudioColors.Text,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = meta.description,
                            color = StudioColors.Muted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                val pillBg by animateColorAsState(
                    targetValue = if (active) accent.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f),
                    animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                    label = "nodeBypassPillBg",
                )
                TactilePressContainer(
                    onClick = { client.toggleDspNodeBypass(channel.id, activeNode.id) },
                    pressScale = 0.94f,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(pillBg, RoundedCornerShape(999.dp)),
                ) {
                    Text(
                        text = if (active) "Ativo" else "Bypass",
                        color = if (active) accent else StudioColors.Muted,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
                    )
                }
            }

            // Editor card (subtle dim when bypassed, still fully editable)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (active && channel.fxEnabled) 1f else 0.72f),
            ) {
                when (val p = activeNode.resolvedParams()) {
                    is DspParams.Gain -> GainEditorCard(p, meter, onParamsChange)
                    is DspParams.NoiseSuppression -> NoiseSuppressionEditorCard(p, meter, onParamsChange)
                    is DspParams.Gate -> GateEditorCard(p, activeNode.id, channel.id, allChannels, meter, onParamsChange)
                    is DspParams.Compressor -> CompressorEditorCard(p, activeNode.id, channel.id, allChannels, meter, onParamsChange)
                    is DspParams.Limiter -> LimiterEditorCard(p, activeNode.id, meter, onParamsChange)
                    is DspParams.DeEsser -> DeEsserEditorCard(p, activeNode.id, meter, onParamsChange)
                    is DspParams.Eq -> EqEditorCard(p, meter, onParamsChange)
                    is DspParams.Saturator -> SaturatorEditorCard(p, meter, onParamsChange)
                    is DspParams.Reverb -> ReverbEditorCard(p, meter, onParamsChange)
                }
            }
        }
    }
}

@Composable
private fun DspRackEmptyState(
    channelName: String,
    onAddEffect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        FluidSurface(
            radius = 22.dp,
            containerColor = Color.White.copy(alpha = 0.04f),
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 320.dp)
                    .padding(start = 24.dp, end = 24.dp, top = 26.dp, bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(StudioColors.Mint.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = null,
                        tint = StudioColors.Mint,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Text(
                    text = "Rack vazio · $channelName",
                    color = StudioColors.Text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "Adicione equalizador, compressor, gate, saturador, reverb e mais para moldar este canal.",
                    color = StudioColors.Muted,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 17.sp,
                )
                Spacer(Modifier.height(2.dp))
                RackActionPill(
                    label = "Adicionar Efeito",
                    icon = Icons.Default.Add,
                    containerColor = StudioColors.Mint,
                    contentColor = StudioColors.AccentFg,
                    onClick = onAddEffect,
                )
            }
        }
    }
}

@Composable
private fun AddDspEffectDialog(
    onAdd: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = StudioColors.Panel,
        tonalElevation = 0.dp,
        titleContentColor = StudioColors.Text,
        title = {
            Text(
                text = "Adicionar Efeito",
                color = StudioColors.Text,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ALL_DSP_KINDS.forEach { meta ->
                    val accent = dspKindAccent(meta.kind)
                    TactilePressContainer(
                        onClick = { onAdd(meta.kind) },
                        pressScale = 0.97f,
                        haptic = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.045f), RoundedCornerShape(14.dp)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .background(accent, CircleShape),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = meta.label,
                                        color = StudioColors.Text,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(accent.copy(alpha = 0.14f))
                                            .padding(start = 5.dp, end = 5.dp, top = 1.dp, bottom = 1.dp),
                                    ) {
                                        Text(
                                            text = meta.shortLabel,
                                            style = DspTabularStyle,
                                            color = accent,
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                        )
                                    }
                                }
                                Text(
                                    text = meta.description,
                                    color = StudioColors.Muted,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Fechar", color = StudioColors.Muted, fontWeight = FontWeight.Medium)
            }
        },
    )
}

@Composable
private fun CopyDspRackDialog(
    sourceChannel: ChannelStripConfig,
    targets: List<ChannelStripConfig>,
    onCopy: (targetChannelId: String, mode: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedTargetId by remember(targets) { mutableStateOf(targets.first().id) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = StudioColors.Panel,
        tonalElevation = 0.dp,
        titleContentColor = StudioColors.Text,
        title = {
            Text(
                text = "Copiar Rack",
                color = StudioColors.Text,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "De ${sourceChannel.name} (${sourceChannel.dspChain.size} efeitos) para:",
                    color = StudioColors.Muted,
                    fontSize = 12.sp,
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    targets.forEach { target ->
                        val selected = target.id == selectedTargetId
                        val bg by animateColorAsState(
                            targetValue = if (selected) StudioColors.Cyan.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.045f),
                            animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                            label = "copyTargetBg_${target.id}",
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(bg, RoundedCornerShape(12.dp))
                                .clickable { selectedTargetId = target.id }
                                .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(
                                            if (selected) StudioColors.Cyan else Color.White.copy(alpha = 0.18f),
                                            CircleShape,
                                        ),
                                )
                                Text(
                                    text = target.name,
                                    color = if (selected) StudioColors.Text else StudioColors.Muted,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = "${target.dspChain.size} fx",
                                style = DspTabularStyle,
                                color = if (selected) StudioColors.Cyan else StudioColors.Dim,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = StudioColors.Muted, fontWeight = FontWeight.Medium)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RackActionPill(
                    label = "Anexar",
                    containerColor = Color.White.copy(alpha = 0.09f),
                    contentColor = StudioColors.Text,
                    onClick = { onCopy(selectedTargetId, "append") },
                )
                RackActionPill(
                    label = "Substituir",
                    containerColor = StudioColors.Mint,
                    contentColor = StudioColors.AccentFg,
                    onClick = { onCopy(selectedTargetId, "replace") },
                )
            }
        },
    )
}
