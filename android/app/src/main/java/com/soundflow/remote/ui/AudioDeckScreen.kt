package com.soundflow.remote.ui

import android.content.res.Configuration
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.soundflow.remote.model.DeckButton
import com.soundflow.remote.model.DeckMacroStep
import com.soundflow.remote.model.DeckPage
import com.soundflow.remote.model.MediaState
import com.soundflow.remote.model.MeterFrame
import com.soundflow.remote.model.MixerConfig
import com.soundflow.remote.model.SfxClip
import com.soundflow.remote.network.MixerClient
import com.soundflow.remote.ui.theme.FluidSurface
import com.soundflow.remote.ui.theme.StudioColors
import com.soundflow.remote.ui.theme.StudioMotion
import com.soundflow.remote.ui.theme.StudioStatusDot
import com.soundflow.remote.ui.theme.TactilePressContainer
import com.soundflow.remote.widget.SoundFlowDeckWidgetProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

private val QuickDeltaSteps = listOf(-6f, -3f, -1f, 1f, 3f, 6f)
internal val TabularStyle = TextStyle(fontFeatureSettings = "tnum")
internal const val MaxWidgetPinnedButtons = 8

private val InputLinkedActions = setOf(
    "TOGGLE_INPUT_MUTE",
    "TOGGLE_INPUT_SOLO",
    "TOGGLE_INPUT_FX",
    "SET_INPUT_VOLUME",
    "ADJUST_INPUT_VOLUME",
    "TOGGLE_ROUTE",
    "TOGGLE_DSP_NODE",
    "APPLY_PERSONA",
)

internal fun deckColorOptions(): List<Pair<String, Color>> = listOf(
    "mint" to StudioColors.Mint,
    "cyan" to StudioColors.Cyan,
    "purple" to StudioColors.Purple,
    "amber" to StudioColors.Amber,
    "danger" to StudioColors.Danger,
    "blue" to Color(0xFF3B82F6),
)

internal val DeckIconOptions: List<Pair<String, ImageVector>> = listOf(
    "mic" to Icons.Default.Mic,
    "volume" to Icons.AutoMirrored.Filled.VolumeUp,
    "headphones" to Icons.Default.Headphones,
    "soundboard" to Icons.Default.GraphicEq,
    "fx" to Icons.Default.Tune,
    "play" to Icons.Default.PlayArrow,
    "next" to Icons.Default.SkipNext,
    "prev" to Icons.Default.SkipPrevious,
    "route" to Icons.Default.SwapHoriz,
    "sparkle" to Icons.Default.AutoAwesome,
    "bolt" to Icons.Default.Bolt,
)

internal fun deckColor(key: String): Color =
    deckColorOptions().firstOrNull { it.first == key }?.second ?: StudioColors.Mint

internal fun deckIcon(key: String): ImageVector =
    DeckIconOptions.firstOrNull { it.first == key }?.second ?: Icons.Default.Bolt

internal fun formatAbsDb(db: Float): String =
    if (db <= -59.5f) "-∞ dB" else "${db.roundToInt()} dB"

private fun formatShortDb(db: Float): String =
    if (db <= -59.5f) "-∞" else "${db.roundToInt()}"

internal fun formatDeltaDb(db: Float): String {
    val r = db.roundToInt()
    return if (r > 0) "+$r dB" else "$r dB"
}

internal fun formatSfxDuration(durationMs: Long): String {
    if (durationMs <= 0L) return "0:00.0"
    val totalTenths = durationMs / 100L
    val tenths = totalTenths % 10L
    val totalSeconds = totalTenths / 10L
    val seconds = totalSeconds % 60L
    val minutes = totalSeconds / 60L
    return "%d:%02d.%d".format(Locale.US, minutes, seconds, tenths)
}

internal fun describeMacroStep(step: DeckMacroStep, config: MixerConfig): String {
    val chName = config.inputs.firstOrNull { it.id == step.targetId }?.name ?: "Canal"
    val outName = if (step.targetKind == "bus") {
        config.buses.firstOrNull { it.id == step.targetId }?.name ?: "Bus"
    } else {
        config.hwOutputs.firstOrNull { it.id == step.targetId }?.name ?: "Saída"
    }
    return when (step.actionType) {
        "SET_INPUT_MUTE" -> "Mute $chName → ${if (step.valueDb > 0f) "ON" else "OFF"}"
        "SET_INPUT_FX" -> "FX $chName → ${if (step.valueDb > 0f) "ON" else "OFF"}"
        "SET_INPUT_VOLUME" -> "Vol $chName → ${formatAbsDb(step.valueDb)}"
        "ADJUST_INPUT_VOLUME" -> "Vol $chName ${formatDeltaDb(step.valueDb)}"
        "TOGGLE_INPUT_MUTE" -> "Alt. Mute $chName"
        "TOGGLE_ROUTE" -> {
            val dst = if (step.targetKind == "bus") {
                config.buses.firstOrNull { it.id == step.secondaryId }?.name ?: "Bus"
            } else {
                config.hwOutputs.firstOrNull { it.id == step.secondaryId }?.name ?: "Saída"
            }
            "Rota $chName → $dst"
        }
        "TOGGLE_OUTPUT_MUTE" -> "Alt. Mute $outName"
        "APPLY_PERSONA" -> {
            val pName = config.personas.firstOrNull { it.id == step.secondaryId }?.name ?: "Preset"
            "$chName → $pName"
        }
        "PLAY_SFX" -> {
            val clip = config.sfxClips.firstOrNull { it.id == step.targetId }
            when {
                clip != null -> "SFX: ${clip.name} (${clip.id})"
                step.targetId.isNotBlank() -> "SFX: ${step.targetId} (ausente)"
                else -> "SFX: sem ID"
            }
        }
        "STOP_ALL_SFX" -> "Parar todos SFX"
        "MEDIA" -> when (step.secondaryId) {
            "play_pause" -> "Mídia: Play/Pause"
            "next" -> "Mídia: Próxima"
            "previous" -> "Mídia: Anterior"
            else -> "Mídia: ${step.secondaryId}"
        }
        else -> step.actionType
    }
}

private fun buildDefaultDeck(config: MixerConfig): List<DeckButton> {
    val buttons = mutableListOf<DeckButton>()
    val firstInput = config.inputs.firstOrNull()
    val secondInput = config.inputs.getOrNull(1)
    val firstHw = config.hwOutputs.firstOrNull()
    val firstBus = config.buses.firstOrNull()
    val firstPersona = config.personas.firstOrNull()

    if (firstInput != null) {
        buttons.add(
            DeckButton(
                id = "def-mute-${firstInput.id}",
                label = "Mute ${firstInput.name}",
                colorKey = "danger",
                iconKey = "mic",
                actionType = "TOGGLE_INPUT_MUTE",
                targetId = firstInput.id,
            )
        )
        buttons.add(
            DeckButton(
                id = "def-fx-${firstInput.id}",
                label = "FX ${firstInput.name}",
                colorKey = "purple",
                iconKey = "fx",
                actionType = "TOGGLE_INPUT_FX",
                targetId = firstInput.id,
            )
        )
    }

    if (firstHw != null) {
        buttons.add(
            DeckButton(
                id = "def-hw-${firstHw.id}",
                label = "Mute ${firstHw.name}",
                colorKey = "amber",
                iconKey = "headphones",
                actionType = "TOGGLE_OUTPUT_MUTE",
                targetKind = "hw",
                targetId = firstHw.id,
            )
        )
    }

    if (firstInput != null && firstBus != null) {
        buttons.add(
            DeckButton(
                id = "def-route-${firstInput.id}-${firstBus.id}",
                label = "${firstInput.name} → ${firstBus.name}",
                colorKey = "cyan",
                iconKey = "route",
                actionType = "TOGGLE_ROUTE",
                targetId = firstInput.id,
                targetKind = "bus",
                secondaryId = firstBus.id,
            )
        )
    } else if (secondInput != null) {
        buttons.add(
            DeckButton(
                id = "def-mute-${secondInput.id}",
                label = "Mute ${secondInput.name}",
                colorKey = "amber",
                iconKey = "volume",
                actionType = "TOGGLE_INPUT_MUTE",
                targetId = secondInput.id,
            )
        )
    }

    buttons.add(
        DeckButton(
            id = "def-media-play",
            label = "Play / Pause",
            colorKey = "mint",
            iconKey = "play",
            actionType = "MEDIA",
            secondaryId = "play_pause",
        )
    )
    buttons.add(
        DeckButton(
            id = "def-media-next",
            label = "Próxima",
            colorKey = "cyan",
            iconKey = "next",
            actionType = "MEDIA",
            secondaryId = "next",
        )
    )
    buttons.add(
        DeckButton(
            id = "def-media-prev",
            label = "Anterior",
            colorKey = "blue",
            iconKey = "prev",
            actionType = "MEDIA",
            secondaryId = "previous",
        )
    )

    if (firstInput != null && firstPersona != null) {
        buttons.add(
            DeckButton(
                id = "def-persona-${firstPersona.id}",
                label = firstPersona.name,
                colorKey = "purple",
                iconKey = "sparkle",
                actionType = "APPLY_PERSONA",
                targetId = firstInput.id,
                secondaryId = firstPersona.id,
            )
        )
    }

    return buttons
}

private data class DeckPadVisualState(
    val active: Boolean,
    val statusText: String,
    val overrideIcon: ImageVector? = null,
    val secondaryStatusText: String? = null,
    val tabularStatus: Boolean = false,
    val monoStatus: Boolean = false,
    val mutedBadge: Boolean = false,
)

private fun resolvePadState(
    btn: DeckButton,
    config: MixerConfig,
    media: MediaState,
    compactMode: Boolean,
): DeckPadVisualState {
    return when (btn.actionType) {
        "TOGGLE_INPUT_MUTE" -> {
            val ch = config.inputs.firstOrNull { it.id == btn.targetId }
            if (ch == null) DeckPadVisualState(false, "Sem canal")
            else DeckPadVisualState(ch.muted, if (ch.muted) "Muted" else "Live")
        }
        "TOGGLE_INPUT_SOLO" -> {
            val ch = config.inputs.firstOrNull { it.id == btn.targetId }
            if (ch == null) DeckPadVisualState(false, "Sem canal")
            else DeckPadVisualState(ch.solo, if (ch.solo) "Solo" else "Off")
        }
        "TOGGLE_INPUT_FX" -> {
            val ch = config.inputs.firstOrNull { it.id == btn.targetId }
            if (ch == null) DeckPadVisualState(false, "Sem canal")
            else DeckPadVisualState(ch.fxEnabled, if (ch.fxEnabled) "FX On" else "Bypass")
        }
        "SET_INPUT_VOLUME" -> {
            val ch = config.inputs.firstOrNull { it.id == btn.targetId }
            if (ch == null) {
                DeckPadVisualState(false, formatAbsDb(btn.valueDb), secondaryStatusText = "Sem canal", tabularStatus = true)
            } else {
                val matched = abs(ch.volumeDb - btn.valueDb) < 0.8f
                if (compactMode) {
                    DeckPadVisualState(
                        active = matched,
                        statusText = "${formatShortDb(btn.valueDb)} · ${formatShortDb(ch.volumeDb)} dB",
                        tabularStatus = true,
                    )
                } else {
                    DeckPadVisualState(
                        active = matched,
                        statusText = formatAbsDb(btn.valueDb),
                        secondaryStatusText = "Atual ${formatAbsDb(ch.volumeDb)}",
                        tabularStatus = true,
                    )
                }
            }
        }
        "ADJUST_INPUT_VOLUME" -> {
            val ch = config.inputs.firstOrNull { it.id == btn.targetId }
            if (ch == null) DeckPadVisualState(false, "Sem canal")
            else if (compactMode) DeckPadVisualState(
                active = false,
                statusText = "${formatDeltaDb(btn.valueDb)} · ${formatShortDb(ch.volumeDb)}",
                tabularStatus = true,
            )
            else DeckPadVisualState(
                active = false,
                statusText = formatDeltaDb(btn.valueDb),
                secondaryStatusText = formatAbsDb(ch.volumeDb),
                tabularStatus = true,
            )
        }
        "ADJUST_OUTPUT_VOLUME" -> {
            val currentDb = if (btn.targetKind == "bus") {
                config.buses.firstOrNull { it.id == btn.targetId }?.volumeDb
            } else {
                config.hwOutputs.firstOrNull { it.id == btn.targetId }?.volumeDb
            }
            if (currentDb == null) DeckPadVisualState(false, "Sem saída")
            else if (compactMode) DeckPadVisualState(
                active = false,
                statusText = "${formatDeltaDb(btn.valueDb)} · ${formatShortDb(currentDb)}",
                tabularStatus = true,
            )
            else DeckPadVisualState(
                active = false,
                statusText = formatDeltaDb(btn.valueDb),
                secondaryStatusText = formatAbsDb(currentDb),
                tabularStatus = true,
            )
        }
        "TOGGLE_ROUTE" -> {
            val ch = config.inputs.firstOrNull { it.id == btn.targetId }
            val routed = when (btn.targetKind) {
                "bus" -> ch?.busRoutes?.contains(btn.secondaryId) == true
                else -> ch?.hwRoutes?.contains(btn.secondaryId) == true
            }
            DeckPadVisualState(routed, if (routed) "On" else "Off")
        }
        "TOGGLE_OUTPUT_MUTE" -> {
            val muted = if (btn.targetKind == "bus") {
                config.buses.firstOrNull { it.id == btn.targetId }?.muted
            } else {
                config.hwOutputs.firstOrNull { it.id == btn.targetId }?.muted
            }
            if (muted == null) DeckPadVisualState(false, "Sem saída")
            else DeckPadVisualState(muted, if (muted) "Muted" else "On")
        }
        "TOGGLE_DSP_NODE" -> {
            val ch = config.inputs.firstOrNull { it.id == btn.targetId }
            val node = ch?.dspChain?.firstOrNull { it.id == btn.secondaryId }
            if (node == null) DeckPadVisualState(false, "Sem DSP")
            else DeckPadVisualState(!node.bypassed, if (!node.bypassed) "On" else "Bypass")
        }
        "APPLY_PERSONA" -> {
            val ch = config.inputs.firstOrNull { it.id == btn.targetId }
            val active = ch?.activePersona == btn.secondaryId && btn.secondaryId.isNotBlank()
            val pName = config.personas.firstOrNull { it.id == btn.secondaryId }?.name
            DeckPadVisualState(active, if (active) "Ativo" else (pName ?: "Preset"))
        }
        "PLAY_SFX" -> {
            val clip = config.sfxClips.firstOrNull { it.id == btn.targetId }
            if (clip != null) {
                DeckPadVisualState(
                    active = false,
                    statusText = clip.id,
                    secondaryStatusText = if (clip.durationMs > 0L) formatSfxDuration(clip.durationMs) else null,
                    tabularStatus = true,
                    monoStatus = true,
                )
            } else {
                DeckPadVisualState(
                    active = false,
                    statusText = if (btn.targetId.isBlank()) "Sem ID" else "ID ausente",
                    secondaryStatusText = btn.targetId.takeIf { it.isNotBlank() },
                    tabularStatus = true,
                    monoStatus = true,
                    mutedBadge = true,
                )
            }
        }
        "STOP_ALL_SFX" -> DeckPadVisualState(
            active = false,
            statusText = "Parar SFX",
            overrideIcon = Icons.Default.Stop,
        )
        "MEDIA" -> {
            when (btn.secondaryId) {
                "play_pause" -> DeckPadVisualState(
                    active = media.isPlaying,
                    statusText = if (media.isPlaying) "Tocando" else "Pausado",
                    overrideIcon = if (media.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                )
                "next" -> DeckPadVisualState(false, "Mídia", Icons.Default.SkipNext)
                "previous" -> DeckPadVisualState(false, "Mídia", Icons.Default.SkipPrevious)
                else -> DeckPadVisualState(false, "Mídia")
            }
        }
        "MACRO" -> {
            val count = btn.macroSteps.size
            DeckPadVisualState(
                active = false,
                statusText = "$count passo${if (count == 1) "" else "s"}",
            )
        }
        else -> DeckPadVisualState(false, "")
    }
}

private fun executeDeckAction(btn: DeckButton, config: MixerConfig, client: MixerClient) {
    when (btn.actionType) {
        "TOGGLE_INPUT_MUTE" -> if (btn.targetId.isNotBlank()) client.toggleChannelMute(btn.targetId)
        "TOGGLE_INPUT_SOLO" -> if (btn.targetId.isNotBlank()) client.toggleChannelSolo(btn.targetId)
        "TOGGLE_INPUT_FX" -> if (btn.targetId.isNotBlank()) client.toggleChannelFx(btn.targetId)
        "SET_INPUT_VOLUME" -> if (btn.targetId.isNotBlank()) {
            client.setChannelVolume(btn.targetId, btn.valueDb.coerceIn(-60f, 12f))
        }
        "ADJUST_INPUT_VOLUME" -> {
            val ch = config.inputs.firstOrNull { it.id == btn.targetId }
            if (ch != null) {
                val next = (ch.volumeDb + btn.valueDb).coerceIn(-60f, 12f)
                client.setChannelVolume(ch.id, next)
            }
        }
        "ADJUST_OUTPUT_VOLUME" -> {
            val currentDb = if (btn.targetKind == "bus") {
                config.buses.firstOrNull { it.id == btn.targetId }?.volumeDb
            } else {
                config.hwOutputs.firstOrNull { it.id == btn.targetId }?.volumeDb
            }
            if (currentDb != null) {
                val next = (currentDb + btn.valueDb).coerceIn(-60f, 12f)
                client.setOutputVolume(btn.targetKind, btn.targetId, next)
            }
        }
        "TOGGLE_ROUTE" -> if (btn.targetId.isNotBlank() && btn.secondaryId.isNotBlank()) {
            client.toggleChannelRoute(btn.targetId, btn.targetKind, btn.secondaryId)
        }
        "TOGGLE_OUTPUT_MUTE" -> if (btn.targetId.isNotBlank()) {
            client.toggleOutputMute(btn.targetKind, btn.targetId)
        }
        "TOGGLE_DSP_NODE" -> if (btn.targetId.isNotBlank() && btn.secondaryId.isNotBlank()) {
            client.toggleDspNodeBypass(btn.targetId, btn.secondaryId)
        }
        "APPLY_PERSONA" -> if (btn.targetId.isNotBlank() && btn.secondaryId.isNotBlank()) {
            client.applyPersona(btn.targetId, btn.secondaryId)
        }
        "PLAY_SFX" -> if (btn.targetId.isNotBlank()) {
            client.triggerSfx(btn.targetId)
        }
        "STOP_ALL_SFX" -> client.stopAllSfx()
        "MEDIA" -> if (btn.secondaryId.isNotBlank()) {
            client.sendMediaCommand(btn.secondaryId)
        }
        "MACRO" -> {
            val muteState = config.inputs.associate { it.id to it.muted }.toMutableMap()
            val fxState = config.inputs.associate { it.id to it.fxEnabled }.toMutableMap()
            val volState = config.inputs.associate { it.id to it.volumeDb }.toMutableMap()

            btn.macroSteps.forEach { step ->
                when (step.actionType) {
                    "SET_INPUT_MUTE" -> if (step.targetId.isNotBlank()) {
                        val wantMuted = step.valueDb > 0f
                        val current = muteState[step.targetId]
                        if (current != null && current != wantMuted) {
                            client.toggleChannelMute(step.targetId)
                            muteState[step.targetId] = wantMuted
                        }
                    }
                    "SET_INPUT_FX" -> if (step.targetId.isNotBlank()) {
                        val wantFx = step.valueDb > 0f
                        val current = fxState[step.targetId]
                        if (current != null && current != wantFx) {
                            client.toggleChannelFx(step.targetId)
                            fxState[step.targetId] = wantFx
                        }
                    }
                    "SET_INPUT_VOLUME" -> if (step.targetId.isNotBlank()) {
                        val target = step.valueDb.coerceIn(-60f, 12f)
                        client.setChannelVolume(step.targetId, target)
                        volState[step.targetId] = target
                    }
                    "ADJUST_INPUT_VOLUME" -> if (step.targetId.isNotBlank()) {
                        val current = volState[step.targetId] ?: return@forEach
                        val target = (current + step.valueDb).coerceIn(-60f, 12f)
                        client.setChannelVolume(step.targetId, target)
                        volState[step.targetId] = target
                    }
                    "TOGGLE_INPUT_MUTE" -> if (step.targetId.isNotBlank()) {
                        client.toggleChannelMute(step.targetId)
                        muteState[step.targetId]?.let { muteState[step.targetId] = !it }
                    }
                    "TOGGLE_ROUTE" -> if (step.targetId.isNotBlank() && step.secondaryId.isNotBlank()) {
                        client.toggleChannelRoute(step.targetId, step.targetKind, step.secondaryId)
                    }
                    "TOGGLE_OUTPUT_MUTE" -> if (step.targetId.isNotBlank()) {
                        client.toggleOutputMute(step.targetKind, step.targetId)
                    }
                    "APPLY_PERSONA" -> if (step.targetId.isNotBlank() && step.secondaryId.isNotBlank()) {
                        client.applyPersona(step.targetId, step.secondaryId)
                    }
                    "PLAY_SFX" -> if (step.targetId.isNotBlank()) {
                        client.triggerSfx(step.targetId)
                    }
                    "STOP_ALL_SFX" -> client.stopAllSfx()
                    "MEDIA" -> if (step.secondaryId.isNotBlank()) {
                        client.sendMediaCommand(step.secondaryId)
                    }
                }
            }
        }
    }
}

private fun resolveInputActivity(
    btn: DeckButton,
    config: MixerConfig,
    meters: MeterFrame,
): Pair<Float, Float> {
    if (btn.actionType !in InputLinkedActions || btn.targetId.isBlank()) return 0f to -60f
    val ch = config.inputs.firstOrNull { it.id == btn.targetId } ?: return 0f to -60f
    val m = meters.inputs[btn.targetId]
    val peakDb = maxOf(m?.peakLDb ?: -60f, m?.peakRDb ?: -60f)
    val activity = if (ch.muted) 0f else ((peakDb + 48f) / 48f).coerceIn(0f, 1f)
    return activity to peakDb
}

private fun defaultDeckPage(config: MixerConfig): DeckPage =
    DeckPage(
        id = "page-main",
        name = "Principal",
        buttons = buildDefaultDeck(config),
    )

@Composable
fun AudioDeckScreen(
    config: MixerConfig,
    media: MediaState,
    client: MixerClient,
    meters: MeterFrame = MeterFrame(),
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    var pages by remember(config.inputs.isEmpty()) {
        mutableStateOf(
            client.loadDeckPages()?.takeIf { it.isNotEmpty() }
                ?: listOf(defaultDeckPage(config)),
        )
    }
    var columnsPref by remember { mutableIntStateOf(client.loadDeckColumnsPref()) }
    var editMode by remember { mutableStateOf(false) }
    var editingButton by remember { mutableStateOf<DeckButton?>(null) }
    var editingPageId by remember { mutableStateOf<String?>(null) }
    var isNewButton by remember { mutableStateOf(false) }
    var renamingPage by remember { mutableStateOf<DeckPage?>(null) }
    var pendingScrollPage by remember { mutableStateOf<Int?>(null) }

    val hasSfxPage = config.sfxClips.isNotEmpty()
    val totalPageCount = pages.size + if (hasSfxPage) 1 else 0
    val sfxPageIndex = if (hasSfxPage) pages.size else -1

    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { totalPageCount.coerceAtLeast(1) },
    )

    var draggingId by remember { mutableStateOf<String?>(null) }
    var draggingPageId by remember { mutableStateOf<String?>(null) }
    var dragDelta by remember { mutableStateOf(Offset.Zero) }
    var movedDistance by remember { mutableFloatStateOf(0f) }

    val currentPages by rememberUpdatedState(pages)
    val currentConfig by rememberUpdatedState(config)
    val currentEditMode by rememberUpdatedState(editMode)

    LaunchedEffect(totalPageCount) {
        val maxIdx = (totalPageCount - 1).coerceAtLeast(0)
        if (pagerState.currentPage > maxIdx) {
            pagerState.animateScrollToPage(maxIdx)
        }
    }

    LaunchedEffect(totalPageCount, pendingScrollPage) {
        val target = pendingScrollPage ?: return@LaunchedEffect
        val clamped = target.coerceIn(0, (totalPageCount - 1).coerceAtLeast(0))
        pendingScrollPage = null
        pagerState.animateScrollToPage(clamped)
    }

    val autoCols = if (isLandscape) 5 else 3
    val effectiveCols = when (columnsPref) {
        3, 4, 5 -> columnsPref
        else -> autoCols
    }

    fun persistPages(updated: List<DeckPage>) {
        val safe = if (updated.isEmpty()) listOf(DeckPage(id = "page-main", name = "Principal")) else updated
        pages = safe
        client.saveDeckPages(safe)
        SoundFlowDeckWidgetProvider.requestUpdate(context)
    }

    fun updatePageButtons(pageId: String, transform: (List<DeckButton>) -> List<DeckButton>) {
        val updated = currentPages.map { p ->
            if (p.id == pageId) p.copy(buttons = transform(p.buttons)) else p
        }
        persistPages(updated)
    }

    fun openEditor(pageId: String, btn: DeckButton, isNew: Boolean = false) {
        editingPageId = pageId
        isNewButton = isNew
        editingButton = btn
    }

    fun swapIfOverTarget(pageId: String, draggedId: String, gridState: LazyGridState) {
        val visibleItems = gridState.layoutInfo.visibleItemsInfo
        val draggedInfo = visibleItems.firstOrNull { it.key == draggedId } ?: return
        val cx = draggedInfo.offset.x + draggedInfo.size.width / 2f + dragDelta.x
        val cy = draggedInfo.offset.y + draggedInfo.size.height / 2f + dragDelta.y

        val targetInfo = visibleItems.firstOrNull { item ->
            item.key != draggedId &&
                cx >= item.offset.x &&
                cx <= item.offset.x + item.size.width &&
                cy >= item.offset.y &&
                cy <= item.offset.y + item.size.height
        } ?: return

        val page = currentPages.firstOrNull { it.id == pageId } ?: return
        val list = page.buttons
        val fromIndex = list.indexOfFirst { it.id == draggedId }
        val toIndex = list.indexOfFirst { it.id == targetInfo.key }
        if (fromIndex == -1 || toIndex == -1 || fromIndex == toIndex) return

        val nextButtons = list.toMutableList()
        val moved = nextButtons.removeAt(fromIndex)
        nextButtons.add(toIndex, moved)

        dragDelta = Offset(
            x = dragDelta.x - (targetInfo.offset.x - draggedInfo.offset.x).toFloat(),
            y = dragDelta.y - (targetInfo.offset.y - draggedInfo.offset.y).toFloat(),
        )
        pages = currentPages.map { if (it.id == pageId) it.copy(buttons = nextButtons) else it }
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    val activePageIndex = pagerState.currentPage.coerceIn(0, (totalPageCount - 1).coerceAtLeast(0))
    val isOnSfxPage = hasSfxPage && activePageIndex == sfxPageIndex
    val activePage = if (isOnSfxPage) pages.firstOrNull() else pages.getOrNull(activePageIndex)
    val totalPinnedCount = pages.sumOf { p -> p.buttons.count { it.pinnedToWidget } }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Minimalist Borderless Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Deck",
                color = StudioColors.Text,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.2).sp,
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TactilePressContainer(
                    onClick = { editMode = !editMode },
                    pressScale = 0.94f,
                ) {
                    val editBg by animateColorAsState(
                        targetValue = if (editMode) StudioColors.Amber else Color.White.copy(alpha = 0.08f),
                        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                        label = "editPillBg",
                    )
                    val editInk by animateColorAsState(
                        targetValue = if (editMode) StudioColors.AccentFg else StudioColors.Text,
                        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                        label = "editPillInk",
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(editBg)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = if (editMode) Icons.Default.Check else Icons.Default.Edit,
                            contentDescription = null,
                            tint = editInk,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = if (editMode) "Concluir" else "Editar",
                            color = editInk,
                            fontSize = 12.sp,
                            fontWeight = if (editMode) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }

                TactilePressContainer(
                    onClick = {
                        val targetPageId = activePage?.id ?: return@TactilePressContainer
                        openEditor(
                            pageId = targetPageId,
                            btn = DeckButton(
                                id = UUID.randomUUID().toString(),
                                label = "",
                                colorKey = "danger",
                                iconKey = "mic",
                                actionType = "TOGGLE_INPUT_MUTE",
                                targetId = config.inputs.firstOrNull()?.id ?: "",
                            ),
                            isNew = true,
                        )
                    },
                    pressScale = 0.94f,
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(StudioColors.Mint)
                            .padding(start = 10.dp, end = 12.dp, top = 7.dp, bottom = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Adicionar pad",
                            tint = StudioColors.AccentFg,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = "Pad",
                            color = StudioColors.AccentFg,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        // Fluid borderless page indicator bar (visible when multi-page, SFX synced, or editing)
        AnimatedVisibility(
            visible = totalPageCount > 1 || editMode,
            enter = fadeIn(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) +
                expandVertically(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
            exit = fadeOut(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) +
                shrinkVertically(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                pages.forEachIndexed { idx, page ->
                    val selected = idx == activePageIndex
                    val pillBg by animateColorAsState(
                        targetValue = if (selected) StudioColors.Mint.copy(alpha = 0.20f)
                        else Color.White.copy(alpha = 0.055f),
                        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                        label = "pagePillBg",
                    )
                    val pillInk by animateColorAsState(
                        targetValue = if (selected) StudioColors.Mint else StudioColors.Muted,
                        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                        label = "pagePillInk",
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(pillBg)
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                coroutineScope.launch {
                                    pagerState.animateScrollToPage(idx)
                                }
                            }
                            .padding(horizontal = 13.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = page.name,
                            color = pillInk,
                            fontSize = 11.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
                if (hasSfxPage) {
                    val sfxPillBg by animateColorAsState(
                        targetValue = if (isOnSfxPage) StudioColors.Amber.copy(alpha = 0.22f)
                        else Color.White.copy(alpha = 0.055f),
                        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                        label = "sfxPagePillBg",
                    )
                    val sfxPillInk by animateColorAsState(
                        targetValue = if (isOnSfxPage) StudioColors.Amber else StudioColors.Muted,
                        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                        label = "sfxPagePillInk",
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(sfxPillBg)
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                coroutineScope.launch {
                                    pagerState.animateScrollToPage(sfxPageIndex)
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = null,
                            tint = sfxPillInk,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = "SFX",
                            color = sfxPillInk,
                            fontSize = 11.5.sp,
                            fontWeight = if (isOnSfxPage) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // Animated Edit-Mode Toolbar (grid controls + page management)
        AnimatedVisibility(
            visible = editMode,
            enter = fadeIn(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) +
                expandVertically(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
            exit = fadeOut(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)) +
                shrinkVertically(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
        ) {
            FluidSurface(
                modifier = Modifier.fillMaxWidth(),
                radius = 14.dp,
                containerColor = Color.White.copy(alpha = 0.06f),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (isOnSfxPage) "Página SFX sincronizada do PC"
                            else "Widget $totalPinnedCount/$MaxWidgetPinnedButtons · Arraste para mover",
                            color = StudioColors.Muted,
                            fontSize = 11.sp,
                            style = TabularStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )

                        TactilePressContainer(
                            onClick = {
                                client.clearDeckPages()
                                val reset = listOf(defaultDeckPage(config))
                                pages = reset
                                SoundFlowDeckWidgetProvider.requestUpdate(context)
                                pendingScrollPage = 0
                            },
                            pressScale = 0.9f,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.07f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.RestartAlt,
                                    contentDescription = "Resetar padrão",
                                    tint = StudioColors.Muted,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            listOf(0 to "Auto", 3 to "3", 4 to "4", 5 to "5").forEach { (value, label) ->
                                val selected = columnsPref == value
                                val pillBg by animateColorAsState(
                                    targetValue = if (selected) StudioColors.Cyan.copy(alpha = 0.22f)
                                    else Color.White.copy(alpha = 0.045f),
                                    animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                                    label = "colPillBg",
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(pillBg)
                                        .clickable {
                                            columnsPref = value
                                            client.saveDeckColumnsPref(value)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        color = if (selected) StudioColors.Cyan else StudioColors.Muted,
                                        fontSize = 11.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        style = if (value > 0) TabularStyle else TextStyle.Default,
                                    )
                                }
                            }
                        }
                    }

                    // Page actions row inside Edit Mode
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TactilePressContainer(
                            onClick = {
                                val nextNumber = pages.size + 1
                                val newPage = DeckPage(
                                    id = "page-${UUID.randomUUID().toString().take(8)}",
                                    name = "Página $nextNumber",
                                    buttons = emptyList(),
                                )
                                val targetIdx = pages.size
                                persistPages(pages + newPage)
                                pendingScrollPage = targetIdx
                            },
                            pressScale = 0.94f,
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(StudioColors.Mint.copy(alpha = 0.16f))
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    tint = StudioColors.Mint,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = "Página",
                                    color = StudioColors.Mint,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        if (!isOnSfxPage) {
                            TactilePressContainer(
                                onClick = { activePage?.let { renamingPage = it } },
                                pressScale = 0.94f,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(Color.White.copy(alpha = 0.06f))
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = null,
                                        tint = StudioColors.Text.copy(alpha = 0.85f),
                                        modifier = Modifier.size(12.dp),
                                    )
                                    Text(
                                        text = "Renomear",
                                        color = StudioColors.Text.copy(alpha = 0.85f),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }

                            val canDeletePage = pages.size > 1
                            TactilePressContainer(
                                onClick = {
                                    val target = activePage ?: return@TactilePressContainer
                                    val next = pages.filterNot { it.id == target.id }
                                    val safeIdx = activePageIndex.coerceAtMost((next.size - 1).coerceAtLeast(0))
                                    persistPages(next)
                                    pendingScrollPage = safeIdx
                                },
                                enabled = canDeletePage,
                                pressScale = 0.94f,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(
                                            if (canDeletePage) StudioColors.Danger.copy(alpha = 0.14f)
                                            else Color.White.copy(alpha = 0.035f),
                                        )
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = null,
                                        tint = if (canDeletePage) StudioColors.Danger else StudioColors.Dim,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = "Excluir",
                                        color = if (canDeletePage) StudioColors.Danger else StudioColors.Dim,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Multi-page Deck pager (locks horizontal swipe only while actively dragging a pad)
        HorizontalPager(
            state = pagerState,
            key = { idx ->
                if (hasSfxPage && idx == sfxPageIndex) "__virtual_sfx_page__"
                else pages.getOrNull(idx)?.id ?: idx
            },
            userScrollEnabled = draggingId == null,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) { pageIdx ->
            if (hasSfxPage && pageIdx == sfxPageIndex) {
                SfxVirtualPage(
                    sfxClips = config.sfxClips,
                    effectiveCols = effectiveCols,
                    isLandscape = isLandscape,
                    onTrigger = { clip ->
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        client.triggerSfx(clip.id)
                    },
                    onStopAll = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        client.stopAllSfx()
                    },
                    onPinToDeck = { clip ->
                        val firstPageId = currentPages.firstOrNull()?.id ?: return@SfxVirtualPage
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        updatePageButtons(firstPageId) { list ->
                            list + DeckButton(
                                id = UUID.randomUUID().toString(),
                                label = clip.name,
                                colorKey = clip.colorKey ?: "amber",
                                iconKey = "soundboard",
                                actionType = "PLAY_SFX",
                                targetId = clip.id,
                            )
                        }
                    },
                )
                return@HorizontalPager
            }

            val page = pages.getOrNull(pageIdx) ?: return@HorizontalPager
            val gridState = rememberLazyGridState()

            if (page.buttons.isEmpty()) {
                FluidSurface(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 4.dp)
                        .padding(bottom = if (isLandscape) 14.dp else 92.dp),
                    radius = 20.dp,
                    containerColor = Color.White.copy(alpha = 0.045f),
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = if (pages.size == 1) "Seu deck está vazio." else "Esta página está vazia.",
                                color = StudioColors.Muted,
                                fontSize = 13.sp,
                            )
                            TactilePressContainer(
                                onClick = {
                                    if (pages.size == 1) {
                                        updatePageButtons(page.id) { buildDefaultDeck(config) }
                                    } else {
                                    openEditor(
                                        pageId = page.id,
                                        btn = DeckButton(
                                            id = UUID.randomUUID().toString(),
                                            label = "",
                                            colorKey = "danger",
                                            iconKey = "mic",
                                            actionType = "TOGGLE_INPUT_MUTE",
                                            targetId = config.inputs.firstOrNull()?.id ?: "",
                                        ),
                                        isNew = true,
                                    )
                                    }
                                },
                                pressScale = 0.95f,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(Color.White.copy(alpha = 0.09f))
                                        .padding(horizontal = 16.dp, vertical = 9.dp),
                                ) {
                                    Text(
                                        text = if (pages.size == 1) "Restaurar botões padrão" else "Adicionar pad",
                                        color = StudioColors.Text,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(effectiveCols),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = if (isLandscape) 14.dp else 92.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (effectiveCols >= 5) 8.dp else 10.dp),
                    verticalArrangement = Arrangement.spacedBy(if (effectiveCols >= 5) 8.dp else 10.dp),
                ) {
                    items(page.buttons, key = { it.id }) { btn ->
                        val accent = deckColor(btn.colorKey)
                        val visual = resolvePadState(
                            btn = btn,
                            config = config,
                            media = media,
                            compactMode = effectiveCols >= 5 && !isLandscape,
                        )
                        val icon = visual.overrideIcon ?: deckIcon(btn.iconKey)
                        val isDragging = draggingId == btn.id && draggingPageId == page.id
                        val tileShape = RoundedCornerShape(18.dp)

                        val (rawActivity, peakDb) = resolveInputActivity(btn, config, meters)
                        val smoothActivity by animateFloatAsState(
                            targetValue = rawActivity,
                            animationSpec = tween(durationMillis = 80, easing = StudioMotion.EaseOut),
                            label = "padActivity",
                        )
                        val activityColor = if (peakDb > -6f) StudioColors.Amber else StudioColors.Mint

                        val interactionSource = remember { MutableInteractionSource() }
                        val pressed by interactionSource.collectIsPressedAsState()
                        val triggerPulse = remember(btn.id) { Animatable(0f) }

                        val liftScale by animateFloatAsState(
                            targetValue = when {
                                isDragging -> 1.07f
                                pressed -> 0.94f
                                else -> 1f
                            },
                            animationSpec = tween(StudioMotion.PRESS_MS, easing = StudioMotion.EaseOut),
                            label = "padLiftScale",
                        )
                        val baseTileBg by animateColorAsState(
                            targetValue = when {
                                isDragging && visual.active -> accent.copy(alpha = 0.30f)
                                isDragging -> Color.White.copy(alpha = 0.12f)
                                visual.active -> accent.copy(alpha = 0.22f)
                                else -> Color.White.copy(alpha = 0.055f)
                            },
                            animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                            label = "padTileBg",
                        )
                        val tileBg = if (triggerPulse.value > 0.01f) {
                            accent.copy(alpha = (0.28f * triggerPulse.value).coerceAtLeast(baseTileBg.alpha))
                        } else {
                            baseTileBg
                        }
                        val iconTint by animateColorAsState(
                            targetValue = if (visual.active) accent else StudioColors.Text.copy(alpha = 0.78f),
                            animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                            label = "padIconTint",
                        )

                        val dragModifier = if (editMode) {
                            Modifier.pointerInput(page.id, btn.id, true) {
                                detectDragGestures(
                                    onDragStart = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        draggingId = btn.id
                                        draggingPageId = page.id
                                        dragDelta = Offset.Zero
                                        movedDistance = 0f
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        dragDelta += dragAmount
                                        movedDistance += dragAmount.getDistance()
                                        swapIfOverTarget(page.id, btn.id, gridState)
                                    },
                                    onDragEnd = {
                                        persistPages(currentPages)
                                        draggingId = null
                                        draggingPageId = null
                                        dragDelta = Offset.Zero
                                    },
                                    onDragCancel = {
                                        persistPages(currentPages)
                                        draggingId = null
                                        draggingPageId = null
                                        dragDelta = Offset.Zero
                                    },
                                )
                            }
                        } else {
                            Modifier.pointerInput(page.id, btn.id, false) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        draggingId = btn.id
                                        draggingPageId = page.id
                                        dragDelta = Offset.Zero
                                        movedDistance = 0f
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        dragDelta += dragAmount
                                        movedDistance += dragAmount.getDistance()
                                        swapIfOverTarget(page.id, btn.id, gridState)
                                    },
                                    onDragEnd = {
                                        if (movedDistance < 28f) {
                                            val latest = currentPages
                                                .firstOrNull { it.id == page.id }
                                                ?.buttons
                                                ?.firstOrNull { it.id == btn.id }
                                                ?: btn
                                            openEditor(page.id, latest)
                                        } else {
                                            persistPages(currentPages)
                                        }
                                        draggingId = null
                                        draggingPageId = null
                                        dragDelta = Offset.Zero
                                    },
                                    onDragCancel = {
                                        if (movedDistance >= 28f) {
                                            persistPages(currentPages)
                                        }
                                        draggingId = null
                                        draggingPageId = null
                                        dragDelta = Offset.Zero
                                    },
                                )
                            }
                        }

                        // Single clean borderless squircle tile
                        Box(
                            modifier = Modifier
                                .then(if (isDragging) Modifier else Modifier.animateItem())
                                .zIndex(if (isDragging) 10f else 0f)
                                .aspectRatio(1f)
                                .graphicsLayer {
                                    translationX = if (isDragging) dragDelta.x else 0f
                                    translationY = if (isDragging) dragDelta.y else 0f
                                    scaleX = liftScale
                                    scaleY = liftScale
                                    alpha = if (isDragging) 0.92f else 1f
                                    shadowElevation = if (isDragging) 18.dp.toPx() else 0f
                                    shape = tileShape
                                    clip = false
                                }
                                .clip(tileShape)
                                .background(tileBg, tileShape)
                                .then(dragModifier)
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null,
                                ) {
                                    val latest = currentPages
                                        .firstOrNull { it.id == page.id }
                                        ?.buttons
                                        ?.firstOrNull { it.id == btn.id }
                                        ?: btn
                                    if (currentEditMode) {
                                        openEditor(page.id, latest)
                                    } else {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        if (latest.actionType == "PLAY_SFX" || latest.actionType == "STOP_ALL_SFX") {
                                            coroutineScope.launch {
                                                triggerPulse.snapTo(1f)
                                                triggerPulse.animateTo(
                                                    targetValue = 0f,
                                                    animationSpec = tween(260, easing = StudioMotion.EaseOut),
                                                )
                                            }
                                        }
                                        executeDeckAction(latest, currentConfig, client)
                                    }
                                }
                                .padding(if (effectiveCols >= 5) 8.dp else 10.dp),
                        ) {
                            if (editMode) {
                                // 1-tap Widget pin/star toggle
                                val isPinned = btn.pinnedToWidget
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isPinned) StudioColors.Mint.copy(alpha = 0.22f)
                                            else Color.White.copy(alpha = 0.08f),
                                        )
                                        .clickable {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            val latestTotal = currentPages.sumOf { p ->
                                                p.buttons.count { it.pinnedToWidget }
                                            }
                                            if (!isPinned && latestTotal >= MaxWidgetPinnedButtons) {
                                                Toast.makeText(
                                                    context,
                                                    "Limite de $MaxWidgetPinnedButtons pads no widget atingido.",
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            } else {
                                                updatePageButtons(page.id) { list ->
                                                    list.map { item ->
                                                        if (item.id == btn.id) {
                                                            item.copy(pinnedToWidget = !item.pinnedToWidget)
                                                        } else {
                                                            item
                                                        }
                                                    }
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = if (isPinned) Icons.Default.Star else Icons.Outlined.StarBorder,
                                        contentDescription = if (isPinned) "Remover do widget" else "Fixar no widget",
                                        tint = if (isPinned) StudioColors.Mint else StudioColors.Muted,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(StudioColors.Danger.copy(alpha = 0.22f))
                                        .clickable {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            updatePageButtons(page.id) { list -> list.filterNot { it.id == btn.id } }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Excluir botão",
                                        tint = StudioColors.Danger,
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                                // Subtle drag grip handle
                                Icon(
                                    imageVector = Icons.Default.DragIndicator,
                                    contentDescription = "Arrastar para reordenar",
                                    tint = StudioColors.Dim.copy(alpha = 0.78f),
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .size(16.dp)
                                        .graphicsLayer { rotationZ = 90f },
                                )
                            } else if (visual.active) {
                                StudioStatusDot(
                                    color = accent,
                                    glowing = true,
                                    size = 6.dp,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(2.dp),
                                )
                            }

                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = btn.label,
                                    tint = iconTint,
                                    modifier = Modifier.size(if (effectiveCols >= 5) 20.dp else 24.dp),
                                )
                                Spacer(Modifier.height(if (effectiveCols >= 5) 6.dp else 8.dp))
                                Text(
                                    text = btn.label,
                                    color = StudioColors.Text,
                                    fontSize = if (effectiveCols >= 5) 11.sp else 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    letterSpacing = (-0.1).sp,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    lineHeight = if (effectiveCols >= 5) 12.5.sp else 14.5.sp,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (visual.statusText.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    if (visual.mutedBadge) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(StudioColors.Amber.copy(alpha = 0.14f))
                                                .padding(horizontal = 6.dp, vertical = 1.dp),
                                        ) {
                                            Text(
                                                text = visual.statusText,
                                                color = StudioColors.Amber.copy(alpha = 0.90f),
                                                fontSize = 8.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    } else {
                                        Text(
                                            text = visual.statusText,
                                            color = if (visual.active) accent else StudioColors.Muted,
                                            fontSize = if (visual.monoStatus) 9.sp else 10.sp,
                                            fontFamily = if (visual.monoStatus) FontFamily.Monospace else FontFamily.Default,
                                            fontWeight = if (visual.tabularStatus) FontWeight.Medium else FontWeight.Normal,
                                            style = if (visual.tabularStatus) TabularStyle else TextStyle.Default,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (!visual.secondaryStatusText.isNullOrBlank()) {
                                    Text(
                                        text = visual.secondaryStatusText,
                                        color = if (visual.active) accent.copy(alpha = 0.82f) else StudioColors.Dim,
                                        fontSize = 8.5.sp,
                                        fontFamily = if (visual.monoStatus) FontFamily.Monospace else FontFamily.Default,
                                        fontWeight = FontWeight.Normal,
                                        style = TabularStyle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            // Borderless live signal micro-bar (invisible at silence, GPU transform + alpha)
                            if (btn.actionType in InputLinkedActions) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth(0.72f)
                                        .height(2.5.dp)
                                        .graphicsLayer {
                                            alpha = (smoothActivity * 1.1f).coerceIn(0f, 0.92f)
                                            scaleX = smoothActivity
                                            transformOrigin = TransformOrigin(0f, 0.5f)
                                        }
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(activityColor),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    renamingPage?.let { targetPage ->
        RenameDeckPageDialog(
            initialName = targetPage.name,
            onDismiss = { renamingPage = null },
            onSave = { nextName ->
                val updated = pages.map { p ->
                    if (p.id == targetPage.id) p.copy(name = nextName) else p
                }
                persistPages(updated)
                renamingPage = null
            },
        )
    }

    editingButton?.let { current ->
        val targetPageId = editingPageId ?: activePage?.id ?: return@let
        val totalPinnedElsewhere = pages.sumOf { p ->
            p.buttons.count { btn ->
                btn.pinnedToWidget && !(!isNewButton && btn.id == current.id && p.id == targetPageId)
            }
        }
        DeckEditorSheet(
            initial = current,
            isNew = isNewButton,
            config = config,
            totalPinnedElsewhere = totalPinnedElsewhere,
            onDismiss = {
                editingButton = null
                editingPageId = null
            },
            onDelete = {
                updatePageButtons(targetPageId) { list -> list.filterNot { it.id == current.id } }
                editingButton = null
                editingPageId = null
            },
            onSave = { saved ->
                updatePageButtons(targetPageId) { list ->
                    if (isNewButton) {
                        list + saved
                    } else {
                        list.map { if (it.id == saved.id) saved else it }
                    }
                }
                editingButton = null
                editingPageId = null
            },
        )
    }
}

@Composable
private fun RenameDeckPageDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = StudioColors.Panel,
        tonalElevation = 0.dp,
        title = {
            Text(
                text = "Renomear Página",
                color = StudioColors.Text,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nome da página") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = StudioColors.Cyan.copy(alpha = 0.65f),
                    unfocusedBorderColor = Color.Transparent,
                    focusedContainerColor = Color.White.copy(alpha = 0.06f),
                    unfocusedContainerColor = Color.White.copy(alpha = 0.05f),
                    focusedTextColor = StudioColors.Text,
                    unfocusedTextColor = StudioColors.Text,
                    focusedLabelColor = StudioColors.Cyan,
                    unfocusedLabelColor = StudioColors.Muted,
                    cursorColor = StudioColors.Cyan,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = StudioColors.Muted)
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim().ifBlank { initialName }) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = StudioColors.Mint,
                    contentColor = StudioColors.AccentFg,
                ),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("Salvar", color = StudioColors.AccentFg, fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

@Composable
internal fun DeckSoftChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    accent: Color = StudioColors.Mint,
    compact: Boolean = false,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "deckChipBg",
    )
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(
                horizontal = if (compact) 10.dp else 11.dp,
                vertical = if (compact) 5.dp else 6.dp,
            ),
    ) {
        Text(
            text = label,
            color = if (selected) accent else StudioColors.Text.copy(alpha = 0.85f),
            fontSize = if (compact) 10.5.sp else 11.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RelativeDbSelector(
    valueDb: Float,
    onValueChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Passo relativo", color = StudioColors.Muted, fontSize = 11.5.sp)
        Text(
            formatDeltaDb(valueDb),
            color = StudioColors.Mint,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            style = TabularStyle,
        )
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        QuickDeltaSteps.forEach { step ->
            val selected = abs(valueDb - step) < 0.1f
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (selected) StudioColors.Mint.copy(alpha = 0.22f)
                        else Color.White.copy(alpha = 0.06f),
                    )
                    .clickable { onValueChange(step) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(
                    formatDeltaDb(step),
                    color = if (selected) StudioColors.Mint else StudioColors.Text,
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    style = TabularStyle,
                )
            }
        }
    }
    Slider(
        value = valueDb.coerceIn(-12f, 12f),
        onValueChange = { onValueChange(it.roundToInt().toFloat()) },
        valueRange = -12f..12f,
        steps = 23,
        colors = SliderDefaults.colors(
            thumbColor = StudioColors.Mint,
            activeTrackColor = StudioColors.Mint,
            inactiveTrackColor = Color.White.copy(alpha = 0.08f),
        ),
    )
}

@Composable
internal fun SfxClipPicker(
    sfxClips: List<SfxClip>,
    selectedClipId: String,
    onSelect: (SfxClip) -> Unit,
    onManualIdChange: (String) -> Unit,
    compact: Boolean = false,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
    ) {
        Text(
            "Áudio SFX",
            color = StudioColors.Muted,
            fontSize = if (compact) 11.sp else 11.5.sp,
            fontWeight = FontWeight.Medium,
        )

        if (sfxClips.isEmpty()) {
            Text(
                "Nenhum áudio SFX sincronizado do PC.",
                color = StudioColors.Muted,
                fontSize = 11.sp,
            )
            OutlinedTextField(
                value = selectedClipId,
                onValueChange = onManualIdChange,
                label = { Text("ID do SFX (ex: sfx-12345678)") },
                singleLine = true,
                textStyle = TabularStyle.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = StudioColors.Amber.copy(alpha = 0.65f),
                    unfocusedBorderColor = Color.Transparent,
                    focusedContainerColor = Color.White.copy(alpha = 0.06f),
                    unfocusedContainerColor = Color.White.copy(alpha = 0.05f),
                    focusedTextColor = StudioColors.Text,
                    unfocusedTextColor = StudioColors.Text,
                    focusedLabelColor = StudioColors.Amber,
                    unfocusedLabelColor = StudioColors.Muted,
                    cursorColor = StudioColors.Amber,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            val missingSelected = selectedClipId.isNotBlank() && sfxClips.none { it.id == selectedClipId }
            if (missingSelected) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(StudioColors.Amber.copy(alpha = 0.14f))
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "ID ausente no PC: $selectedClipId",
                        color = StudioColors.Amber,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        style = TabularStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp)) {
                sfxClips.forEach { clip ->
                    val selected = selectedClipId == clip.id
                    val accent = deckColor(clip.colorKey ?: "amber")
                    val rowBg by animateColorAsState(
                        targetValue = if (selected) accent.copy(alpha = 0.20f)
                        else Color.White.copy(alpha = 0.05f),
                        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                        label = "sfxPickerRowBg",
                    )
                    FluidSurface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(clip) },
                        radius = 12.dp,
                        containerColor = rowBg,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = if (compact) 9.dp else 11.dp,
                                    vertical = if (compact) 7.dp else 9.dp,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(accent),
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(1.dp),
                            ) {
                                Text(
                                    text = clip.name,
                                    color = StudioColors.Text,
                                    fontSize = if (compact) 11.5.sp else 12.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = clip.id,
                                    color = if (selected) accent.copy(alpha = 0.90f) else StudioColors.Dim,
                                    fontSize = 9.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    style = TabularStyle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (clip.durationMs > 0L) {
                                Text(
                                    text = formatSfxDuration(clip.durationMs),
                                    color = StudioColors.Muted,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    style = TabularStyle,
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SfxVirtualPage(
    sfxClips: List<SfxClip>,
    effectiveCols: Int,
    isLandscape: Boolean,
    onTrigger: (SfxClip) -> Unit,
    onStopAll: () -> Unit,
    onPinToDeck: (SfxClip) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Subtle header inside synced SFX page
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.GraphicEq,
                    contentDescription = null,
                    tint = StudioColors.Amber,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "SFX (${sfxClips.size})",
                    color = StudioColors.Muted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    style = TabularStyle,
                )
            }

            TactilePressContainer(
                onClick = onStopAll,
                pressScale = 0.94f,
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(StudioColors.Danger.copy(alpha = 0.16f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Stop,
                        contentDescription = null,
                        tint = StudioColors.Danger,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = "Parar",
                        color = StudioColors.Danger,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(effectiveCols),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(top = 2.dp, bottom = if (isLandscape) 14.dp else 92.dp),
            horizontalArrangement = Arrangement.spacedBy(if (effectiveCols >= 5) 8.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (effectiveCols >= 5) 8.dp else 10.dp),
        ) {
            items(sfxClips, key = { it.id }) { clip ->
                SfxClipPad(
                    clip = clip,
                    compact = effectiveCols >= 5,
                    onTrigger = { onTrigger(clip) },
                    onPinToDeck = { onPinToDeck(clip) },
                )
            }
        }
    }
}

@Composable
private fun SfxClipPad(
    clip: SfxClip,
    compact: Boolean,
    onTrigger: () -> Unit,
    onPinToDeck: () -> Unit,
) {
    val accent = deckColor(clip.colorKey ?: "amber")
    val coroutineScope = rememberCoroutineScope()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pulse = remember(clip.id) { Animatable(0f) }
    var justPinned by remember(clip.id) { mutableStateOf(false) }

    LaunchedEffect(justPinned) {
        if (justPinned) {
            delay(1_200L)
            justPinned = false
        }
    }

    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = tween(StudioMotion.PRESS_MS, easing = StudioMotion.EaseOut),
        label = "sfxPadScale",
    )

    val tileShape = RoundedCornerShape(18.dp)
    val baseAlpha = 0.08f
    val pulseAlpha = 0.28f * pulse.value
    val tileBg = accent.copy(alpha = (baseAlpha + pulseAlpha).coerceAtMost(0.38f))

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(tileShape)
            .background(tileBg, tileShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
            ) {
                coroutineScope.launch {
                    pulse.snapTo(1f)
                    pulse.animateTo(0f, tween(280, easing = StudioMotion.EaseOut))
                }
                onTrigger()
            }
            .padding(if (compact) 7.dp else 10.dp),
    ) {
        // Subtle active pulse dot at top-start
        if (pulse.value > 0.05f) {
            StudioStatusDot(
                color = accent,
                glowing = true,
                size = 6.dp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 4.dp, start = 4.dp)
                    .graphicsLayer { alpha = pulse.value },
            )
        }

        // Discreet "Fixar no Deck" action
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(22.dp)
                .clip(CircleShape)
                .background(
                    if (justPinned) StudioColors.Mint.copy(alpha = 0.24f)
                    else Color.White.copy(alpha = 0.09f),
                )
                .clickable {
                    onPinToDeck()
                    justPinned = true
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (justPinned) Icons.Default.Check else Icons.Default.Add,
                contentDescription = "Fixar no Deck",
                tint = if (justPinned) StudioColors.Mint else StudioColors.Text.copy(alpha = 0.80f),
                modifier = Modifier.size(13.dp),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Default.GraphicEq,
                contentDescription = clip.name,
                tint = accent,
                modifier = Modifier.size(if (compact) 18.dp else 22.dp),
            )
            Spacer(Modifier.height(if (compact) 4.dp else 6.dp))
            Text(
                text = clip.name,
                color = StudioColors.Text,
                fontSize = if (compact) 10.5.sp else 12.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = (-0.1).sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                lineHeight = if (compact) 12.sp else 14.sp,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            if (clip.durationMs > 0L) {
                Text(
                    text = formatSfxDuration(clip.durationMs),
                    color = accent.copy(alpha = 0.90f),
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    style = TabularStyle,
                    maxLines = 1,
                )
            }
            Text(
                text = clip.id,
                color = StudioColors.Dim,
                fontSize = 8.5.sp,
                fontFamily = FontFamily.Monospace,
                style = TabularStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
