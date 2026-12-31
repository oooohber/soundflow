package com.soundflow.remote.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundflow.remote.model.DeckButton
import com.soundflow.remote.model.DeckMacroStep
import com.soundflow.remote.model.MixerConfig
import com.soundflow.remote.ui.theme.FluidSurface
import com.soundflow.remote.ui.theme.StudioColors
import com.soundflow.remote.ui.theme.StudioMotion
import com.soundflow.remote.ui.theme.TactilePressContainer
import kotlin.math.abs

private enum class DeckActionCategory(val title: String) {
    CHANNELS("Canais"),
    OUTPUTS("Saídas & Rotas"),
    FX("FX & Presets"),
    SFX("Soundboard SFX"),
    MEDIA("Mídia"),
    MACRO("Macro"),
}

private enum class MacroStepCategory(val title: String) {
    CHANNELS("Canais"),
    OUTPUTS("Saídas & Rotas"),
    FX("FX & Presets"),
    SFX("SFX"),
    MEDIA("Mídia"),
}

private val CategoryActions: Map<DeckActionCategory, List<Pair<String, String>>> = mapOf(
    DeckActionCategory.CHANNELS to listOf(
        "TOGGLE_INPUT_MUTE" to "Mutar Canal",
        "TOGGLE_INPUT_SOLO" to "Solo Canal",
        "SET_INPUT_VOLUME" to "Volume Fixo (dB)",
        "ADJUST_INPUT_VOLUME" to "Ajustar Volume (±dB)",
    ),
    DeckActionCategory.OUTPUTS to listOf(
        "TOGGLE_OUTPUT_MUTE" to "Mutar Saída/Bus",
        "ADJUST_OUTPUT_VOLUME" to "Ajustar Saída (±dB)",
        "TOGGLE_ROUTE" to "Roteamento",
    ),
    DeckActionCategory.FX to listOf(
        "TOGGLE_INPUT_FX" to "Ligar/Desligar FX",
        "TOGGLE_DSP_NODE" to "Bypass Efeito DSP",
        "APPLY_PERSONA" to "Aplicar Persona",
    ),
    DeckActionCategory.SFX to listOf(
        "PLAY_SFX" to "Tocar SFX",
        "STOP_ALL_SFX" to "Parar SFX",
    ),
    DeckActionCategory.MEDIA to listOf(
        "MEDIA" to "Controle de Mídia",
    ),
    DeckActionCategory.MACRO to listOf(
        "MACRO" to "Sequência de Ações",
    ),
)

private val MacroCategoryActions: Map<MacroStepCategory, List<Pair<String, String>>> = mapOf(
    MacroStepCategory.CHANNELS to listOf(
        "SET_INPUT_MUTE" to "Mute (ON/OFF)",
        "TOGGLE_INPUT_MUTE" to "Alternar Mute",
        "SET_INPUT_VOLUME" to "Volume Fixo",
        "ADJUST_INPUT_VOLUME" to "Volume ±dB",
    ),
    MacroStepCategory.OUTPUTS to listOf(
        "TOGGLE_OUTPUT_MUTE" to "Mutar Saída/Bus",
        "TOGGLE_ROUTE" to "Alternar Rota",
    ),
    MacroStepCategory.FX to listOf(
        "SET_INPUT_FX" to "FX (ON/OFF)",
        "APPLY_PERSONA" to "Aplicar Persona",
    ),
    MacroStepCategory.SFX to listOf(
        "PLAY_SFX" to "Tocar SFX",
        "STOP_ALL_SFX" to "Parar SFX",
    ),
    MacroStepCategory.MEDIA to listOf(
        "MEDIA" to "Mídia",
    ),
)

private fun categoryForAction(actionType: String): DeckActionCategory = when (actionType) {
    "TOGGLE_INPUT_MUTE", "TOGGLE_INPUT_SOLO", "SET_INPUT_VOLUME", "ADJUST_INPUT_VOLUME" ->
        DeckActionCategory.CHANNELS
    "TOGGLE_OUTPUT_MUTE", "ADJUST_OUTPUT_VOLUME", "TOGGLE_ROUTE" ->
        DeckActionCategory.OUTPUTS
    "TOGGLE_INPUT_FX", "TOGGLE_DSP_NODE", "APPLY_PERSONA" ->
        DeckActionCategory.FX
    "PLAY_SFX", "STOP_ALL_SFX" ->
        DeckActionCategory.SFX
    "MEDIA" ->
        DeckActionCategory.MEDIA
    "MACRO" ->
        DeckActionCategory.MACRO
    else ->
        DeckActionCategory.CHANNELS
}

private fun suggestPadLabel(
    actionType: String,
    targetId: String,
    targetKind: String,
    secondaryId: String,
    valueDb: Float,
    config: MixerConfig,
    macroCount: Int,
): String {
    val chName = config.inputs.firstOrNull { it.id == targetId }?.name
    val outName = if (targetKind == "bus") {
        config.buses.firstOrNull { it.id == targetId }?.name
    } else {
        config.hwOutputs.firstOrNull { it.id == targetId }?.name
    }
    return when (actionType) {
        "TOGGLE_INPUT_MUTE" -> if (chName != null) "Mute $chName" else "Mutar Canal"
        "TOGGLE_INPUT_SOLO" -> if (chName != null) "Solo $chName" else "Solo Canal"
        "TOGGLE_INPUT_FX" -> if (chName != null) "FX $chName" else "FX Canal"
        "SET_INPUT_VOLUME" -> if (chName != null) "$chName ${formatAbsDb(valueDb)}" else "Volume ${formatAbsDb(valueDb)}"
        "ADJUST_INPUT_VOLUME" -> if (chName != null) "$chName ${formatDeltaDb(valueDb)}" else "Canal ${formatDeltaDb(valueDb)}"
        "ADJUST_OUTPUT_VOLUME" -> if (outName != null) "$outName ${formatDeltaDb(valueDb)}" else "Saída ${formatDeltaDb(valueDb)}"
        "TOGGLE_OUTPUT_MUTE" -> if (outName != null) "Mute $outName" else "Mutar Saída"
        "TOGGLE_ROUTE" -> {
            val dst = if (targetKind == "bus") {
                config.buses.firstOrNull { it.id == secondaryId }?.name
            } else {
                config.hwOutputs.firstOrNull { it.id == secondaryId }?.name
            }
            when {
                chName != null && dst != null -> "$chName → $dst"
                dst != null -> "Rota $dst"
                else -> "Roteamento"
            }
        }
        "TOGGLE_DSP_NODE" -> {
            val node = config.inputs.firstOrNull { it.id == targetId }?.dspChain?.firstOrNull { it.id == secondaryId }
            val nodeName = node?.kind?.replaceFirstChar { it.uppercase() }
            if (nodeName != null) "DSP $nodeName" else "Efeito DSP"
        }
        "APPLY_PERSONA" -> config.personas.firstOrNull { it.id == secondaryId }?.name ?: "Persona"
        "PLAY_SFX" -> config.sfxClips.firstOrNull { it.id == targetId }?.name ?: "Tocar SFX"
        "STOP_ALL_SFX" -> "Parar SFX"
        "MEDIA" -> when (secondaryId) {
            "next" -> "Próxima"
            "previous" -> "Anterior"
            else -> "Play / Pause"
        }
        "MACRO" -> if (macroCount > 0) "Macro ($macroCount)" else "Macro"
        else -> "Atalho"
    }
}

private fun resolvePreviewSubtitle(
    actionType: String,
    targetId: String,
    targetKind: String,
    secondaryId: String,
    valueDb: Float,
    config: MixerConfig,
    macroCount: Int,
): String {
    val chName = config.inputs.firstOrNull { it.id == targetId }?.name
    val outName = if (targetKind == "bus") {
        config.buses.firstOrNull { it.id == targetId }?.name
    } else {
        config.hwOutputs.firstOrNull { it.id == targetId }?.name
    }
    return when (actionType) {
        "TOGGLE_INPUT_MUTE" -> chName?.let { "Mute · $it" } ?: "Mutar Canal"
        "TOGGLE_INPUT_SOLO" -> chName?.let { "Solo · $it" } ?: "Solo Canal"
        "TOGGLE_INPUT_FX" -> chName?.let { "FX · $it" } ?: "FX Canal"
        "SET_INPUT_VOLUME" -> "${formatAbsDb(valueDb)}${chName?.let { " · $it" }.orEmpty()}"
        "ADJUST_INPUT_VOLUME" -> "${formatDeltaDb(valueDb)}${chName?.let { " · $it" }.orEmpty()}"
        "ADJUST_OUTPUT_VOLUME" -> "${formatDeltaDb(valueDb)}${outName?.let { " · $it" }.orEmpty()}"
        "TOGGLE_OUTPUT_MUTE" -> outName?.let { "Mute · $it" } ?: "Mutar Saída"
        "TOGGLE_ROUTE" -> {
            val dst = if (targetKind == "bus") {
                config.buses.firstOrNull { it.id == secondaryId }?.name
            } else {
                config.hwOutputs.firstOrNull { it.id == secondaryId }?.name
            }
            if (chName != null && dst != null) "$chName → $dst" else "Rota"
        }
        "TOGGLE_DSP_NODE" -> {
            val node = config.inputs.firstOrNull { it.id == targetId }?.dspChain?.firstOrNull { it.id == secondaryId }
            node?.kind?.replaceFirstChar { it.uppercase() } ?: "Bypass DSP"
        }
        "APPLY_PERSONA" -> config.personas.firstOrNull { it.id == secondaryId }?.name ?: "Persona"
        "PLAY_SFX" -> {
            val clip = config.sfxClips.firstOrNull { it.id == targetId }
            when {
                clip != null -> if (clip.durationMs > 0L) formatSfxDuration(clip.durationMs) else clip.id
                targetId.isNotBlank() -> targetId
                else -> "Sem ID"
            }
        }
        "STOP_ALL_SFX" -> "Parar todos"
        "MEDIA" -> when (secondaryId) {
            "next" -> "Próxima"
            "previous" -> "Anterior"
            else -> "Play / Pause"
        }
        "MACRO" -> "$macroCount passo${if (macroCount == 1) "" else "s"}"
        else -> ""
    }
}

private fun resolvePreviewIcon(actionType: String, iconKey: String, secondaryId: String): ImageVector =
    when (actionType) {
        "STOP_ALL_SFX" -> Icons.Default.Stop
        "MEDIA" -> when (secondaryId) {
            "next" -> Icons.Default.SkipNext
            "previous" -> Icons.Default.SkipPrevious
            else -> Icons.Default.PlayArrow
        }
        else -> deckIcon(iconKey)
    }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DeckEditorSheet(
    initial: DeckButton,
    isNew: Boolean,
    config: MixerConfig,
    totalPinnedElsewhere: Int,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onSave: (DeckButton) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var actionType by remember(initial.id) { mutableStateOf(initial.actionType) }
    var selectedCategory by remember(initial.id) { mutableStateOf(categoryForAction(initial.actionType)) }
    var targetId by remember(initial.id) { mutableStateOf(initial.targetId) }
    var targetKind by remember(initial.id) { mutableStateOf(initial.targetKind) }
    var secondaryId by remember(initial.id) { mutableStateOf(initial.secondaryId) }
    var valueDb by remember(initial.id) { mutableFloatStateOf(initial.valueDb) }
    var macroSteps by remember(initial.id) { mutableStateOf(initial.macroSteps) }
    var colorKey by remember(initial.id) { mutableStateOf(initial.colorKey) }
    var iconKey by remember(initial.id) { mutableStateOf(initial.iconKey) }
    var pinnedToWidget by remember(initial.id) { mutableStateOf(initial.pinnedToWidget) }

    var userEditedLabel by remember(initial.id) {
        mutableStateOf(!isNew && initial.label.isNotBlank() && initial.label != "Novo Atalho")
    }
    var label by remember(initial.id) {
        mutableStateOf(
            if (isNew && (initial.label.isBlank() || initial.label == "Novo Atalho")) {
                suggestPadLabel(
                    actionType = initial.actionType,
                    targetId = initial.targetId,
                    targetKind = initial.targetKind,
                    secondaryId = initial.secondaryId,
                    valueDb = initial.valueDb,
                    config = config,
                    macroCount = initial.macroSteps.size,
                )
            } else {
                initial.label
            },
        )
    }

    var showMacroStepSheet by remember(initial.id) { mutableStateOf(false) }

    val suggestedLabel = suggestPadLabel(
        actionType = actionType,
        targetId = targetId,
        targetKind = targetKind,
        secondaryId = secondaryId,
        valueDb = valueDb,
        config = config,
        macroCount = macroSteps.size,
    )

    fun syncSuggestedIfUntouched(
        nextAction: String = actionType,
        nextTargetId: String = targetId,
        nextTargetKind: String = targetKind,
        nextSecondaryId: String = secondaryId,
        nextValueDb: Float = valueDb,
        nextMacroCount: Int = macroSteps.size,
    ) {
        if (!userEditedLabel) {
            label = suggestPadLabel(
                actionType = nextAction,
                targetId = nextTargetId,
                targetKind = nextTargetKind,
                secondaryId = nextSecondaryId,
                valueDb = nextValueDb,
                config = config,
                macroCount = nextMacroCount,
            )
        }
    }

    fun selectAction(nextAction: String) {
        var nextTargetId = targetId
        var nextTargetKind = targetKind
        var nextSecondaryId = secondaryId
        var nextValueDb = valueDb

        when (nextAction) {
            "TOGGLE_INPUT_MUTE", "TOGGLE_INPUT_SOLO", "TOGGLE_INPUT_FX", "SET_INPUT_VOLUME" -> {
                if (config.inputs.none { it.id == nextTargetId }) {
                    nextTargetId = config.inputs.firstOrNull()?.id ?: ""
                }
            }
            "ADJUST_INPUT_VOLUME" -> {
                if (config.inputs.none { it.id == nextTargetId }) {
                    nextTargetId = config.inputs.firstOrNull()?.id ?: ""
                }
                if (abs(nextValueDb) < 0.1f) nextValueDb = 3f
            }
            "ADJUST_OUTPUT_VOLUME" -> {
                if (nextTargetKind != "hw" && nextTargetKind != "bus") nextTargetKind = "hw"
                val ids = if (nextTargetKind == "bus") config.buses.map { it.id } else config.hwOutputs.map { it.id }
                if (nextTargetId !in ids) nextTargetId = ids.firstOrNull() ?: ""
                if (abs(nextValueDb) < 0.1f) nextValueDb = 3f
            }
            "TOGGLE_OUTPUT_MUTE" -> {
                if (nextTargetKind != "hw" && nextTargetKind != "bus") nextTargetKind = "hw"
                val ids = if (nextTargetKind == "bus") config.buses.map { it.id } else config.hwOutputs.map { it.id }
                if (nextTargetId !in ids) nextTargetId = ids.firstOrNull() ?: ""
            }
            "TOGGLE_ROUTE" -> {
                if (config.inputs.none { it.id == nextTargetId }) {
                    nextTargetId = config.inputs.firstOrNull()?.id ?: ""
                }
                if (nextTargetKind != "hw" && nextTargetKind != "bus") nextTargetKind = "hw"
                val ids = if (nextTargetKind == "bus") config.buses.map { it.id } else config.hwOutputs.map { it.id }
                if (nextSecondaryId !in ids) nextSecondaryId = ids.firstOrNull() ?: ""
            }
            "TOGGLE_DSP_NODE" -> {
                val ch = config.inputs.firstOrNull { it.id == nextTargetId } ?: config.inputs.firstOrNull()
                nextTargetId = ch?.id ?: ""
                nextSecondaryId = ch?.dspChain?.firstOrNull()?.id ?: ""
            }
            "APPLY_PERSONA" -> {
                if (config.inputs.none { it.id == nextTargetId }) {
                    nextTargetId = config.inputs.firstOrNull()?.id ?: ""
                }
                if (config.personas.none { it.id == nextSecondaryId }) {
                    nextSecondaryId = config.personas.firstOrNull()?.id ?: ""
                }
            }
            "PLAY_SFX" -> {
                if (config.sfxClips.none { it.id == nextTargetId }) {
                    val firstClip = config.sfxClips.firstOrNull()
                    nextTargetId = firstClip?.id ?: ""
                    if (firstClip != null && isNew) {
                        colorKey = firstClip.colorKey ?: "amber"
                    }
                }
                if (iconKey == "bolt" || iconKey == "mic") iconKey = "soundboard"
            }
            "STOP_ALL_SFX" -> {
                nextTargetId = ""
                if (isNew) colorKey = "danger"
                iconKey = "soundboard"
            }
            "MEDIA" -> {
                if (nextSecondaryId !in listOf("play_pause", "next", "previous")) {
                    nextSecondaryId = "play_pause"
                }
                if (isNew) {
                    iconKey = when (nextSecondaryId) {
                        "next" -> "next"
                        "previous" -> "prev"
                        else -> "play"
                    }
                }
            }
            "MACRO" -> {
                if (iconKey == "mic") iconKey = "bolt"
            }
        }

        actionType = nextAction
        selectedCategory = categoryForAction(nextAction)
        targetId = nextTargetId
        targetKind = nextTargetKind
        secondaryId = nextSecondaryId
        valueDb = nextValueDb
        syncSuggestedIfUntouched(
            nextAction = nextAction,
            nextTargetId = nextTargetId,
            nextTargetKind = nextTargetKind,
            nextSecondaryId = nextSecondaryId,
            nextValueDb = nextValueDb,
        )
    }

    val currentPinnedTotal = totalPinnedElsewhere + if (pinnedToWidget) 1 else 0
    val canEnablePin = pinnedToWidget || totalPinnedElsewhere < MaxWidgetPinnedButtons
    val accent = deckColor(colorKey)
    val previewSubtitle = resolvePreviewSubtitle(
        actionType = actionType,
        targetId = targetId,
        targetKind = targetKind,
        secondaryId = secondaryId,
        valueDb = valueDb,
        config = config,
        macroCount = macroSteps.size,
    )
    val previewIcon = resolvePreviewIcon(actionType, iconKey, secondaryId)
    val selectedInput = config.inputs.firstOrNull { it.id == targetId } ?: config.inputs.firstOrNull()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StudioColors.Panel,
        scrimColor = Color.Black.copy(alpha = 0.56f),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.22f)),
                )
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding(),
        ) {
            // Sheet Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 4.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (isNew) "Novo Pad" else "Editar Pad",
                        color = StudioColors.Text,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.25).sp,
                    )
                    Text(
                        text = "Configure ação, visual e atalho da tela inicial",
                        color = StudioColors.Muted,
                        fontSize = 12.sp,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Fechar",
                        tint = StudioColors.Muted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            // Scrollable Editor Body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Live Pad Preview
                LivePadPreviewCard(
                    label = label.ifBlank { suggestedLabel },
                    subtitle = previewSubtitle,
                    accent = accent,
                    icon = previewIcon,
                    pinned = pinnedToWidget,
                )

                // 1-Tap Quick Templates (only when creating a new pad)
                if (isNew) {
                    QuickTemplateStrip(
                        config = config,
                        onApply = { tplAction, tplTargetId, tplTargetKind, tplSecondaryId, tplColor, tplIcon, tplLabel ->
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            selectedCategory = categoryForAction(tplAction)
                            actionType = tplAction
                            targetId = tplTargetId
                            targetKind = tplTargetKind
                            secondaryId = tplSecondaryId
                            colorKey = tplColor
                            iconKey = tplIcon
                            userEditedLabel = false
                            label = tplLabel
                        },
                    )
                }

                // SECTION 1: Ação e Alvo
                EditorSectionCard(step = "1", title = "Ação e Alvo") {
                    // 6 Category Pills
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DeckActionCategory.entries.forEach { category ->
                            val selected = selectedCategory == category
                            val pillBg by animateColorAsState(
                                targetValue = if (selected) StudioColors.Cyan.copy(alpha = 0.22f)
                                else Color.White.copy(alpha = 0.055f),
                                animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                                label = "editorCatBg",
                            )
                            val pillInk by animateColorAsState(
                                targetValue = if (selected) StudioColors.Cyan else StudioColors.Text.copy(alpha = 0.78f),
                                animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                                label = "editorCatInk",
                            )
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 38.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(pillBg)
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selectedCategory = category
                                        val firstAction = CategoryActions[category]?.firstOrNull()?.first
                                        if (firstAction != null && categoryForAction(actionType) != category) {
                                            selectAction(firstAction)
                                        }
                                    }
                                    .padding(start = 13.dp, end = 13.dp, top = 8.dp, bottom = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = category.title,
                                    color = pillInk,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    // Action Pills filtered to selected category (hide single-option redundant row for MEDIA/MACRO)
                    val categoryActions = CategoryActions[selectedCategory].orEmpty()
                    if (categoryActions.size > 1) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            categoryActions.forEach { (key, title) ->
                                val selected = actionType == key
                                EditorTouchPill(
                                    label = title,
                                    selected = selected,
                                    accent = StudioColors.Mint,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selectAction(key)
                                    },
                                )
                            }
                        }
                    }

                    // Contextual Target / Value Picker
                    when (actionType) {
                        "TOGGLE_INPUT_MUTE",
                        "TOGGLE_INPUT_SOLO",
                        "TOGGLE_INPUT_FX",
                        "SET_INPUT_VOLUME",
                        "ADJUST_INPUT_VOLUME",
                        -> {
                            EditorSubLabel("Canal")
                            if (config.inputs.isEmpty()) {
                                EditorEmptyHint("Nenhum canal disponível no PC.")
                            } else {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    config.inputs.forEach { ch ->
                                        EditorTouchPill(
                                            label = ch.name,
                                            selected = targetId == ch.id,
                                            accent = StudioColors.Mint,
                                            onClick = {
                                                targetId = ch.id
                                                syncSuggestedIfUntouched(nextTargetId = ch.id)
                                            },
                                        )
                                    }
                                }
                            }
                            if (actionType == "SET_INPUT_VOLUME") {
                                Spacer(Modifier.height(2.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("Volume alvo", color = StudioColors.Muted, fontSize = 12.sp)
                                    Text(
                                        text = formatAbsDb(valueDb),
                                        color = StudioColors.Mint,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        style = TabularStyle,
                                    )
                                }
                                Slider(
                                    value = valueDb.coerceIn(-60f, 12f),
                                    onValueChange = {
                                        valueDb = it
                                        syncSuggestedIfUntouched(nextValueDb = it)
                                    },
                                    valueRange = -60f..12f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = StudioColors.Mint,
                                        activeTrackColor = StudioColors.Mint,
                                        inactiveTrackColor = Color.White.copy(alpha = 0.08f),
                                    ),
                                )
                            } else if (actionType == "ADJUST_INPUT_VOLUME") {
                                RelativeDbSelector(
                                    valueDb = valueDb,
                                    onValueChange = {
                                        valueDb = it
                                        syncSuggestedIfUntouched(nextValueDb = it)
                                    },
                                )
                            }
                        }

                        "ADJUST_OUTPUT_VOLUME", "TOGGLE_OUTPUT_MUTE" -> {
                            EditorSubLabel("Tipo de saída")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                EditorTouchPill(
                                    label = "Saída HW",
                                    selected = targetKind == "hw",
                                    accent = StudioColors.Mint,
                                    onClick = {
                                        targetKind = "hw"
                                        val firstId = config.hwOutputs.firstOrNull()?.id ?: ""
                                        targetId = firstId
                                        syncSuggestedIfUntouched(nextTargetKind = "hw", nextTargetId = firstId)
                                    },
                                )
                                EditorTouchPill(
                                    label = "Bus Virtual",
                                    selected = targetKind == "bus",
                                    accent = StudioColors.Cyan,
                                    onClick = {
                                        targetKind = "bus"
                                        val firstId = config.buses.firstOrNull()?.id ?: ""
                                        targetId = firstId
                                        syncSuggestedIfUntouched(nextTargetKind = "bus", nextTargetId = firstId)
                                    },
                                )
                            }
                            EditorSubLabel(if (targetKind == "bus") "Bus Virtual" else "Saída Física")
                            val items = if (targetKind == "bus") {
                                config.buses.map { it.id to it.name }
                            } else {
                                config.hwOutputs.map { it.id to it.name }
                            }
                            if (items.isEmpty()) {
                                EditorEmptyHint("Nenhuma saída disponível.")
                            } else {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items.forEach { (id, name) ->
                                        EditorTouchPill(
                                            label = name,
                                            selected = targetId == id,
                                            accent = if (targetKind == "bus") StudioColors.Cyan else StudioColors.Mint,
                                            onClick = {
                                                targetId = id
                                                syncSuggestedIfUntouched(nextTargetId = id)
                                            },
                                        )
                                    }
                                }
                            }
                            if (actionType == "ADJUST_OUTPUT_VOLUME") {
                                RelativeDbSelector(
                                    valueDb = valueDb,
                                    onValueChange = {
                                        valueDb = it
                                        syncSuggestedIfUntouched(nextValueDb = it)
                                    },
                                )
                            }
                        }

                        "TOGGLE_ROUTE" -> {
                            EditorSubLabel("Canal de origem")
                            if (config.inputs.isEmpty()) {
                                EditorEmptyHint("Nenhum canal disponível.")
                            } else {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    config.inputs.forEach { ch ->
                                        EditorTouchPill(
                                            label = ch.name,
                                            selected = targetId == ch.id,
                                            accent = StudioColors.Mint,
                                            onClick = {
                                                targetId = ch.id
                                                syncSuggestedIfUntouched(nextTargetId = ch.id)
                                            },
                                        )
                                    }
                                }
                            }
                            EditorSubLabel("Destino da rota")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                EditorTouchPill(
                                    label = "Saída HW",
                                    selected = targetKind == "hw",
                                    accent = StudioColors.Mint,
                                    onClick = {
                                        targetKind = "hw"
                                        val firstId = config.hwOutputs.firstOrNull()?.id ?: ""
                                        secondaryId = firstId
                                        syncSuggestedIfUntouched(nextTargetKind = "hw", nextSecondaryId = firstId)
                                    },
                                )
                                EditorTouchPill(
                                    label = "Bus Virtual",
                                    selected = targetKind == "bus",
                                    accent = StudioColors.Cyan,
                                    onClick = {
                                        targetKind = "bus"
                                        val firstId = config.buses.firstOrNull()?.id ?: ""
                                        secondaryId = firstId
                                        syncSuggestedIfUntouched(nextTargetKind = "bus", nextSecondaryId = firstId)
                                    },
                                )
                            }
                            val dsts = if (targetKind == "bus") {
                                config.buses.map { it.id to it.name }
                            } else {
                                config.hwOutputs.map { it.id to it.name }
                            }
                            if (dsts.isEmpty()) {
                                EditorEmptyHint("Nenhum destino disponível.")
                            } else {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    dsts.forEach { (id, name) ->
                                        EditorTouchPill(
                                            label = name,
                                            selected = secondaryId == id,
                                            accent = if (targetKind == "bus") StudioColors.Cyan else StudioColors.Mint,
                                            onClick = {
                                                secondaryId = id
                                                syncSuggestedIfUntouched(nextSecondaryId = id)
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        "TOGGLE_DSP_NODE" -> {
                            EditorSubLabel("Canal")
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                config.inputs.forEach { ch ->
                                    EditorTouchPill(
                                        label = ch.name,
                                        selected = targetId == ch.id,
                                        accent = StudioColors.Mint,
                                        onClick = {
                                            targetId = ch.id
                                            val firstNode = ch.dspChain.firstOrNull()?.id ?: ""
                                            secondaryId = firstNode
                                            syncSuggestedIfUntouched(nextTargetId = ch.id, nextSecondaryId = firstNode)
                                        },
                                    )
                                }
                            }
                            EditorSubLabel("Efeito DSP")
                            val nodes = selectedInput?.dspChain.orEmpty()
                            if (nodes.isEmpty()) {
                                EditorEmptyHint("Este canal não possui efeitos no FX Rack.")
                            } else {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    nodes.forEach { node ->
                                        EditorTouchPill(
                                            label = node.kind.replaceFirstChar { it.uppercase() },
                                            selected = secondaryId == node.id,
                                            accent = StudioColors.Purple,
                                            onClick = {
                                                secondaryId = node.id
                                                syncSuggestedIfUntouched(nextSecondaryId = node.id)
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        "APPLY_PERSONA" -> {
                            EditorSubLabel("Canal")
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                config.inputs.forEach { ch ->
                                    EditorTouchPill(
                                        label = ch.name,
                                        selected = targetId == ch.id,
                                        accent = StudioColors.Mint,
                                        onClick = {
                                            targetId = ch.id
                                            syncSuggestedIfUntouched(nextTargetId = ch.id)
                                        },
                                    )
                                }
                            }
                            EditorSubLabel("Preset / Persona")
                            if (config.personas.isEmpty()) {
                                EditorEmptyHint("Nenhum preset disponível no PC.")
                            } else {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    config.personas.forEach { p ->
                                        EditorTouchPill(
                                            label = p.name,
                                            selected = secondaryId == p.id,
                                            accent = StudioColors.Purple,
                                            onClick = {
                                                secondaryId = p.id
                                                syncSuggestedIfUntouched(nextSecondaryId = p.id)
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        "PLAY_SFX" -> {
                            SfxClipPicker(
                                sfxClips = config.sfxClips,
                                selectedClipId = targetId,
                                onSelect = { clip ->
                                    targetId = clip.id
                                    colorKey = clip.colorKey ?: "amber"
                                    if (iconKey == "bolt" || iconKey == "mic") iconKey = "soundboard"
                                    syncSuggestedIfUntouched(nextTargetId = clip.id)
                                },
                                onManualIdChange = {
                                    targetId = it
                                    syncSuggestedIfUntouched(nextTargetId = it)
                                },
                            )
                        }

                        "STOP_ALL_SFX" -> {
                            EditorEmptyHint("Interrompe imediatamente todos os áudios SFX ativos no PC.")
                        }

                        "MEDIA" -> {
                            EditorSubLabel("Comando de mídia")
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(
                                    Triple("play_pause", "Play / Pause", "play"),
                                    Triple("next", "Próxima", "next"),
                                    Triple("previous", "Anterior", "prev"),
                                ).forEach { (cmd, title, suggestedIcon) ->
                                    EditorTouchPill(
                                        label = title,
                                        selected = secondaryId == cmd,
                                        accent = StudioColors.Mint,
                                        onClick = {
                                            secondaryId = cmd
                                            if (!userEditedLabel || iconKey in setOf("play", "next", "prev", "bolt")) {
                                                iconKey = suggestedIcon
                                            }
                                            syncSuggestedIfUntouched(nextSecondaryId = cmd)
                                        },
                                    )
                                }
                            }
                        }

                        "MACRO" -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Passos (${macroSteps.size})",
                                    color = StudioColors.Muted,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    style = TabularStyle,
                                )
                                Text(
                                    text = "Executados em ordem",
                                    color = StudioColors.Dim,
                                    fontSize = 11.sp,
                                )
                            }

                            if (macroSteps.isEmpty()) {
                                EditorEmptyHint("Adicione ações para disparar tudo com um toque.")
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    macroSteps.forEachIndexed { idx, step ->
                                        FluidSurface(
                                            modifier = Modifier.fillMaxWidth(),
                                            radius = 12.dp,
                                            containerColor = Color.White.copy(alpha = 0.055f),
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(22.dp)
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(StudioColors.Cyan.copy(alpha = 0.16f)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(
                                                        text = "${idx + 1}",
                                                        color = StudioColors.Cyan,
                                                        fontSize = 11.sp,
                                                        fontFamily = FontFamily.Monospace,
                                                        fontWeight = FontWeight.Bold,
                                                        style = TabularStyle,
                                                    )
                                                }
                                                Text(
                                                    text = describeMacroStep(step, config),
                                                    color = StudioColors.Text,
                                                    fontSize = 12.5.sp,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                // Up / Down reorder buttons
                                                val canMoveUp = idx > 0
                                                val canMoveDown = idx < macroSteps.lastIndex
                                                Box(
                                                    modifier = Modifier
                                                        .size(30.dp)
                                                        .clip(CircleShape)
                                                        .clickable(enabled = canMoveUp) {
                                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            val mutable = macroSteps.toMutableList()
                                                            val item = mutable.removeAt(idx)
                                                            mutable.add(idx - 1, item)
                                                            macroSteps = mutable
                                                        },
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.KeyboardArrowUp,
                                                        contentDescription = "Mover para cima",
                                                        tint = if (canMoveUp) StudioColors.Text else StudioColors.Dim.copy(alpha = 0.4f),
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .size(30.dp)
                                                        .clip(CircleShape)
                                                        .clickable(enabled = canMoveDown) {
                                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            val mutable = macroSteps.toMutableList()
                                                            val item = mutable.removeAt(idx)
                                                            mutable.add(idx + 1, item)
                                                            macroSteps = mutable
                                                        },
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.KeyboardArrowDown,
                                                        contentDescription = "Mover para baixo",
                                                        tint = if (canMoveDown) StudioColors.Text else StudioColors.Dim.copy(alpha = 0.4f),
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .size(30.dp)
                                                        .clip(CircleShape)
                                                        .clickable {
                                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            val updated = macroSteps.filterIndexed { i, _ -> i != idx }
                                                            macroSteps = updated
                                                            syncSuggestedIfUntouched(nextMacroCount = updated.size)
                                                        },
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Close,
                                                        contentDescription = "Remover passo",
                                                        tint = StudioColors.Danger,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            TactilePressContainer(
                                onClick = { showMacroStepSheet = true },
                                pressScale = 0.97f,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 46.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(StudioColors.Mint.copy(alpha = 0.16f))
                                        .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = null,
                                        tint = StudioColors.Mint,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Adicionar passo",
                                        color = StudioColors.Mint,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }

                // SECTION 2: Aparência
                EditorSectionCard(step = "2", title = "Aparência") {
                    OutlinedTextField(
                        value = label,
                        onValueChange = {
                            userEditedLabel = true
                            label = it
                        },
                        label = { Text("Título do pad") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = accent.copy(alpha = 0.65f),
                            unfocusedBorderColor = Color.Transparent,
                            focusedContainerColor = Color.White.copy(alpha = 0.065f),
                            unfocusedContainerColor = Color.White.copy(alpha = 0.05f),
                            focusedTextColor = StudioColors.Text,
                            unfocusedTextColor = StudioColors.Text,
                            focusedLabelColor = accent,
                            unfocusedLabelColor = StudioColors.Muted,
                            cursorColor = accent,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    AnimatedVisibility(
                        visible = userEditedLabel && label.trim() != suggestedLabel,
                        enter = fadeIn(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
                        exit = fadeOut(tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut)),
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color.White.copy(alpha = 0.06f))
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    userEditedLabel = false
                                    label = suggestedLabel
                                }
                                .padding(start = 10.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = StudioColors.Cyan,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "Usar sugestão: $suggestedLabel",
                                color = StudioColors.Cyan,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    EditorSubLabel("Cor")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        deckColorOptions().forEach { (key, color) ->
                            val selected = colorKey == key
                            val ringColor by animateColorAsState(
                                targetValue = if (selected) color.copy(alpha = 0.90f) else Color.Transparent,
                                animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                                label = "swatchRing",
                            )
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .border(2.dp, ringColor, CircleShape)
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        colorKey = key
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) color else color.copy(alpha = 0.80f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = if (color.luminance() > 0.45f) Color(0xFF0A0C0F) else Color(0xFFF5F7FA),
                                            modifier = Modifier.size(15.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    EditorSubLabel("Ícone")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DeckIconOptions.forEach { (key, vec) ->
                            val selected = iconKey == key
                            val tileBg by animateColorAsState(
                                targetValue = if (selected) accent.copy(alpha = 0.24f)
                                else Color.White.copy(alpha = 0.055f),
                                animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                                label = "iconBg",
                            )
                            val tileTint by animateColorAsState(
                                targetValue = if (selected) accent else StudioColors.Muted,
                                animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                                label = "iconTint",
                            )
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(tileBg)
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        iconKey = key
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = vec,
                                    contentDescription = key,
                                    tint = tileTint,
                                    modifier = Modifier.size(21.dp),
                                )
                            }
                        }
                    }
                }

                // SECTION 3: Tela inicial (Widget)
                EditorSectionCard(step = "3", title = "Tela inicial (Widget)") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Fixar no Widget da tela inicial",
                                color = if (canEnablePin) StudioColors.Text else StudioColors.Muted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = if (!canEnablePin) {
                                    "Limite de $MaxWidgetPinnedButtons pads atingido. Desafixe outro no deck."
                                } else {
                                    "Acesso rápido direto na tela inicial do Android"
                                },
                                color = if (!canEnablePin) StudioColors.Amber else StudioColors.Muted,
                                fontSize = 11.5.sp,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (pinnedToWidget) StudioColors.Mint.copy(alpha = 0.16f)
                                    else Color.White.copy(alpha = 0.06f),
                                )
                                .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                        ) {
                            Text(
                                text = "$currentPinnedTotal / $MaxWidgetPinnedButtons",
                                color = if (pinnedToWidget) StudioColors.Mint else StudioColors.Dim,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = TabularStyle,
                            )
                        }
                        Switch(
                            checked = pinnedToWidget,
                            onCheckedChange = { wantPin ->
                                if (!wantPin || totalPinnedElsewhere < MaxWidgetPinnedButtons) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    pinnedToWidget = wantPin
                                }
                            },
                            enabled = canEnablePin,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = StudioColors.AccentFg,
                                checkedTrackColor = StudioColors.Mint,
                                uncheckedThumbColor = StudioColors.Muted,
                                uncheckedTrackColor = Color.White.copy(alpha = 0.08f),
                                uncheckedBorderColor = Color.Transparent,
                                disabledUncheckedThumbColor = StudioColors.Dim,
                                disabledUncheckedTrackColor = Color.White.copy(alpha = 0.04f),
                                disabledUncheckedBorderColor = Color.Transparent,
                            ),
                        )
                    }
                }
            }

            // Sticky Bottom Action Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StudioColors.Panel)
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!isNew) {
                        TextButton(
                            onClick = onDelete,
                            modifier = Modifier.heightIn(min = 46.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = null,
                                tint = StudioColors.Danger,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Excluir",
                                color = StudioColors.Danger,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 46.dp),
                    ) {
                        Text(
                            text = "Cancelar",
                            color = StudioColors.Muted,
                            fontWeight = FontWeight.Medium,
                        )
                    }

                    Button(
                        onClick = {
                            val trimmed = label.trim().ifBlank { suggestedLabel.ifBlank { "Atalho" } }
                            onSave(
                                initial.copy(
                                    label = trimmed,
                                    colorKey = colorKey,
                                    iconKey = iconKey,
                                    actionType = actionType,
                                    targetId = targetId,
                                    targetKind = targetKind,
                                    secondaryId = secondaryId,
                                    valueDb = valueDb,
                                    macroSteps = if (actionType == "MACRO") macroSteps else emptyList(),
                                    pinnedToWidget = pinnedToWidget,
                                ),
                            )
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StudioColors.Mint,
                            contentColor = StudioColors.AccentFg,
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.heightIn(min = 46.dp),
                    ) {
                        Text(
                            text = "Salvar",
                            color = StudioColors.AccentFg,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 10.dp, end = 10.dp),
                        )
                    }
                }
            }
        }
    }

    if (showMacroStepSheet) {
        MacroStepPickerSheet(
            config = config,
            onDismiss = { showMacroStepSheet = false },
            onAdd = { newStep ->
                val updated = macroSteps + newStep
                macroSteps = updated
                syncSuggestedIfUntouched(nextMacroCount = updated.size)
                showMacroStepSheet = false
            },
        )
    }
}

@Composable
private fun LivePadPreviewCard(
    label: String,
    subtitle: String,
    accent: Color,
    icon: ImageVector,
    pinned: Boolean,
) {
    val bg by animateColorAsState(
        targetValue = accent.copy(alpha = 0.20f),
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "previewTileBg",
    )
    val iconTint by animateColorAsState(
        targetValue = accent,
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "previewIconTint",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(124.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(bg)
                .padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        ) {
            if (pinned) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(StudioColors.Mint.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = "Fixado no widget",
                        tint = StudioColors.Mint,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = iconTint,
                    modifier = Modifier.size(26.dp),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = label,
                    color = StudioColors.Text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.1).sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    lineHeight = 15.sp,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = subtitle,
                        color = accent.copy(alpha = 0.88f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        style = TabularStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickTemplateStrip(
    config: MixerConfig,
    onApply: (
        actionType: String,
        targetId: String,
        targetKind: String,
        secondaryId: String,
        colorKey: String,
        iconKey: String,
        label: String,
    ) -> Unit,
) {
    val micChannel = config.inputs.firstOrNull { it.name.contains("mic", ignoreCase = true) }
        ?: config.inputs.firstOrNull()
    val firstHw = config.hwOutputs.firstOrNull()
    val firstSfx = config.sfxClips.firstOrNull()

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Modelos rápidos",
            color = StudioColors.Muted,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 4.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (micChannel != null) {
                QuickTemplatePill(
                    label = "Mutar Mic",
                    icon = Icons.Default.Mic,
                    accent = StudioColors.Danger,
                    onClick = {
                        onApply(
                            "TOGGLE_INPUT_MUTE",
                            micChannel.id,
                            "hw",
                            "",
                            "danger",
                            "mic",
                            "Mute ${micChannel.name}",
                        )
                    },
                )
            }
            QuickTemplatePill(
                label = "Play / Pause",
                icon = Icons.Default.Pause,
                accent = StudioColors.Mint,
                onClick = {
                    onApply("MEDIA", "", "hw", "play_pause", "mint", "play", "Play / Pause")
                },
            )
            if (firstSfx != null) {
                QuickTemplatePill(
                    label = "Tocar SFX",
                    icon = Icons.Default.GraphicEq,
                    accent = deckColor(firstSfx.colorKey ?: "amber"),
                    onClick = {
                        onApply(
                            "PLAY_SFX",
                            firstSfx.id,
                            "hw",
                            "",
                            firstSfx.colorKey ?: "amber",
                            "soundboard",
                            firstSfx.name,
                        )
                    },
                )
            }
            QuickTemplatePill(
                label = "Parar SFX",
                icon = Icons.Default.Stop,
                accent = StudioColors.Danger,
                onClick = {
                    onApply("STOP_ALL_SFX", "", "hw", "", "danger", "soundboard", "Parar SFX")
                },
            )
            if (firstHw != null) {
                QuickTemplatePill(
                    label = "Mutar Fone",
                    icon = Icons.Default.Headphones,
                    accent = StudioColors.Amber,
                    onClick = {
                        onApply(
                            "TOGGLE_OUTPUT_MUTE",
                            firstHw.id,
                            "hw",
                            "",
                            "amber",
                            "headphones",
                            "Mute ${firstHw.name}",
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun QuickTemplatePill(
    label: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
) {
    TactilePressContainer(onClick = onClick, pressScale = 0.95f, haptic = false) {
        Row(
            modifier = Modifier
                .heightIn(min = 38.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(accent.copy(alpha = 0.14f))
                .padding(start = 11.dp, end = 13.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                color = StudioColors.Text,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun EditorSectionCard(
    step: String,
    title: String,
    content: @Composable () -> Unit,
) {
    FluidSurface(
        modifier = Modifier.fillMaxWidth(),
        radius = 18.dp,
        containerColor = Color.White.copy(alpha = 0.045f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = step,
                        color = StudioColors.Text.copy(alpha = 0.85f),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TabularStyle,
                    )
                }
                Text(
                    text = title,
                    color = StudioColors.Text,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.15).sp,
                )
            }
            content()
        }
    }
}

@Composable
private fun EditorSubLabel(text: String) {
    Text(
        text = text,
        color = StudioColors.Muted,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(top = 2.dp),
    )
}

@Composable
private fun EditorEmptyHint(text: String) {
    Text(
        text = text,
        color = StudioColors.Muted,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    )
}

@Composable
private fun EditorTouchPill(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "touchPillBg",
    )
    val ink by animateColorAsState(
        targetValue = if (selected) accent else StudioColors.Text.copy(alpha = 0.88f),
        animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
        label = "touchPillInk",
    )
    Box(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(start = 13.dp, end = 13.dp, top = 10.dp, bottom = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = ink,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MacroStepPickerSheet(
    config: MixerConfig,
    onDismiss: () -> Unit,
    onAdd: (DeckMacroStep) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var stepCategory by remember { mutableStateOf(MacroStepCategory.CHANNELS) }
    var stepAction by remember { mutableStateOf("SET_INPUT_MUTE") }
    var stepTargetId by remember { mutableStateOf(config.inputs.firstOrNull()?.id ?: "") }
    var stepTargetKind by remember { mutableStateOf("hw") }
    var stepSecondaryId by remember { mutableStateOf(config.hwOutputs.firstOrNull()?.id ?: "") }
    var stepValueDb by remember { mutableFloatStateOf(1f) }

    fun selectMacroAction(action: String) {
        stepAction = action
        when (action) {
            "SET_INPUT_MUTE", "SET_INPUT_FX" -> {
                if (config.inputs.none { it.id == stepTargetId }) {
                    stepTargetId = config.inputs.firstOrNull()?.id ?: ""
                }
                stepValueDb = 1f
            }
            "TOGGLE_INPUT_MUTE" -> {
                if (config.inputs.none { it.id == stepTargetId }) {
                    stepTargetId = config.inputs.firstOrNull()?.id ?: ""
                }
            }
            "SET_INPUT_VOLUME" -> {
                if (config.inputs.none { it.id == stepTargetId }) {
                    stepTargetId = config.inputs.firstOrNull()?.id ?: ""
                }
                stepValueDb = 0f
            }
            "ADJUST_INPUT_VOLUME" -> {
                if (config.inputs.none { it.id == stepTargetId }) {
                    stepTargetId = config.inputs.firstOrNull()?.id ?: ""
                }
                stepValueDb = 3f
            }
            "TOGGLE_ROUTE" -> {
                if (config.inputs.none { it.id == stepTargetId }) {
                    stepTargetId = config.inputs.firstOrNull()?.id ?: ""
                }
                stepTargetKind = "hw"
                stepSecondaryId = config.hwOutputs.firstOrNull()?.id ?: ""
            }
            "TOGGLE_OUTPUT_MUTE" -> {
                stepTargetKind = "hw"
                stepTargetId = config.hwOutputs.firstOrNull()?.id ?: ""
            }
            "APPLY_PERSONA" -> {
                if (config.inputs.none { it.id == stepTargetId }) {
                    stepTargetId = config.inputs.firstOrNull()?.id ?: ""
                }
                stepSecondaryId = config.personas.firstOrNull()?.id ?: ""
            }
            "PLAY_SFX" -> {
                if (config.sfxClips.none { it.id == stepTargetId }) {
                    stepTargetId = config.sfxClips.firstOrNull()?.id ?: ""
                }
            }
            "STOP_ALL_SFX" -> {
                stepTargetId = ""
            }
            "MEDIA" -> {
                stepSecondaryId = "play_pause"
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StudioColors.Panel,
        scrimColor = Color.Black.copy(alpha = 0.62f),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.22f)),
                )
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 4.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Adicionar passo à Macro",
                    color = StudioColors.Text,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Fechar",
                        tint = StudioColors.Muted,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Category row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MacroStepCategory.entries.forEach { cat ->
                        val selected = stepCategory == cat
                        val pillBg by animateColorAsState(
                            targetValue = if (selected) StudioColors.Cyan.copy(alpha = 0.22f)
                            else Color.White.copy(alpha = 0.055f),
                            animationSpec = tween(StudioMotion.FAST_MS, easing = StudioMotion.EaseOut),
                            label = "macroCatBg",
                        )
                        Box(
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(pillBg)
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    stepCategory = cat
                                    MacroCategoryActions[cat]?.firstOrNull()?.first?.let { selectMacroAction(it) }
                                }
                                .padding(start = 13.dp, end = 13.dp, top = 8.dp, bottom = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = cat.title,
                                color = if (selected) StudioColors.Cyan else StudioColors.Text.copy(alpha = 0.78f),
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            )
                        }
                    }
                }

                // Actions in selected category
                val actions = MacroCategoryActions[stepCategory].orEmpty()
                if (actions.size > 1) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        actions.forEach { (k, t) ->
                            EditorTouchPill(
                                label = t,
                                selected = stepAction == k,
                                accent = StudioColors.Mint,
                                onClick = { selectMacroAction(k) },
                            )
                        }
                    }
                }

                FluidSurface(
                    modifier = Modifier.fillMaxWidth(),
                    radius = 16.dp,
                    containerColor = Color.White.copy(alpha = 0.045f),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        when (stepAction) {
                            "SET_INPUT_MUTE",
                            "SET_INPUT_FX",
                            "SET_INPUT_VOLUME",
                            "ADJUST_INPUT_VOLUME",
                            "TOGGLE_INPUT_MUTE",
                            -> {
                                EditorSubLabel("Canal")
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    config.inputs.forEach { ch ->
                                        EditorTouchPill(
                                            label = ch.name,
                                            selected = stepTargetId == ch.id,
                                            accent = StudioColors.Mint,
                                            onClick = { stepTargetId = ch.id },
                                        )
                                    }
                                }
                                when (stepAction) {
                                    "SET_INPUT_MUTE", "SET_INPUT_FX" -> {
                                        EditorSubLabel("Estado")
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            EditorTouchPill(
                                                label = if (stepAction == "SET_INPUT_MUTE") "Mute ON" else "FX ON",
                                                selected = stepValueDb > 0f,
                                                accent = StudioColors.Mint,
                                                onClick = { stepValueDb = 1f },
                                            )
                                            EditorTouchPill(
                                                label = if (stepAction == "SET_INPUT_MUTE") "Mute OFF" else "FX OFF",
                                                selected = stepValueDb <= 0f,
                                                accent = StudioColors.Mint,
                                                onClick = { stepValueDb = 0f },
                                            )
                                        }
                                    }
                                    "SET_INPUT_VOLUME" -> {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text("Volume alvo", color = StudioColors.Muted, fontSize = 12.sp)
                                            Text(
                                                text = formatAbsDb(stepValueDb),
                                                color = StudioColors.Mint,
                                                fontSize = 13.sp,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.SemiBold,
                                                style = TabularStyle,
                                            )
                                        }
                                        Slider(
                                            value = stepValueDb.coerceIn(-60f, 12f),
                                            onValueChange = { stepValueDb = it },
                                            valueRange = -60f..12f,
                                            colors = SliderDefaults.colors(
                                                thumbColor = StudioColors.Mint,
                                                activeTrackColor = StudioColors.Mint,
                                                inactiveTrackColor = Color.White.copy(alpha = 0.08f),
                                            ),
                                        )
                                    }
                                    "ADJUST_INPUT_VOLUME" -> {
                                        RelativeDbSelector(
                                            valueDb = stepValueDb,
                                            onValueChange = { stepValueDb = it },
                                        )
                                    }
                                }
                            }

                            "TOGGLE_ROUTE" -> {
                                EditorSubLabel("Canal")
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    config.inputs.forEach { ch ->
                                        EditorTouchPill(
                                            label = ch.name,
                                            selected = stepTargetId == ch.id,
                                            accent = StudioColors.Mint,
                                            onClick = { stepTargetId = ch.id },
                                        )
                                    }
                                }
                                EditorSubLabel("Destino")
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    EditorTouchPill(
                                        label = "Saída HW",
                                        selected = stepTargetKind == "hw",
                                        accent = StudioColors.Mint,
                                        onClick = {
                                            stepTargetKind = "hw"
                                            stepSecondaryId = config.hwOutputs.firstOrNull()?.id ?: ""
                                        },
                                    )
                                    EditorTouchPill(
                                        label = "Bus Virtual",
                                        selected = stepTargetKind == "bus",
                                        accent = StudioColors.Cyan,
                                        onClick = {
                                            stepTargetKind = "bus"
                                            stepSecondaryId = config.buses.firstOrNull()?.id ?: ""
                                        },
                                    )
                                }
                                val dsts = if (stepTargetKind == "bus") {
                                    config.buses.map { it.id to it.name }
                                } else {
                                    config.hwOutputs.map { it.id to it.name }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    dsts.forEach { (id, name) ->
                                        EditorTouchPill(
                                            label = name,
                                            selected = stepSecondaryId == id,
                                            accent = if (stepTargetKind == "bus") StudioColors.Cyan else StudioColors.Mint,
                                            onClick = { stepSecondaryId = id },
                                        )
                                    }
                                }
                            }

                            "TOGGLE_OUTPUT_MUTE" -> {
                                EditorSubLabel("Tipo de saída")
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    EditorTouchPill(
                                        label = "Saída HW",
                                        selected = stepTargetKind == "hw",
                                        accent = StudioColors.Mint,
                                        onClick = {
                                            stepTargetKind = "hw"
                                            stepTargetId = config.hwOutputs.firstOrNull()?.id ?: ""
                                        },
                                    )
                                    EditorTouchPill(
                                        label = "Bus Virtual",
                                        selected = stepTargetKind == "bus",
                                        accent = StudioColors.Cyan,
                                        onClick = {
                                            stepTargetKind = "bus"
                                            stepTargetId = config.buses.firstOrNull()?.id ?: ""
                                        },
                                    )
                                }
                                val items = if (stepTargetKind == "bus") {
                                    config.buses.map { it.id to it.name }
                                } else {
                                    config.hwOutputs.map { it.id to it.name }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items.forEach { (id, name) ->
                                        EditorTouchPill(
                                            label = name,
                                            selected = stepTargetId == id,
                                            accent = if (stepTargetKind == "bus") StudioColors.Cyan else StudioColors.Mint,
                                            onClick = { stepTargetId = id },
                                        )
                                    }
                                }
                            }

                            "APPLY_PERSONA" -> {
                                EditorSubLabel("Canal")
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    config.inputs.forEach { ch ->
                                        EditorTouchPill(
                                            label = ch.name,
                                            selected = stepTargetId == ch.id,
                                            accent = StudioColors.Mint,
                                            onClick = { stepTargetId = ch.id },
                                        )
                                    }
                                }
                                EditorSubLabel("Preset / Persona")
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    config.personas.forEach { p ->
                                        EditorTouchPill(
                                            label = p.name,
                                            selected = stepSecondaryId == p.id,
                                            accent = StudioColors.Purple,
                                            onClick = { stepSecondaryId = p.id },
                                        )
                                    }
                                }
                            }

                            "PLAY_SFX" -> {
                                SfxClipPicker(
                                    sfxClips = config.sfxClips,
                                    selectedClipId = stepTargetId,
                                    onSelect = { clip -> stepTargetId = clip.id },
                                    onManualIdChange = { stepTargetId = it },
                                    compact = true,
                                )
                            }

                            "STOP_ALL_SFX" -> {
                                EditorEmptyHint("Para imediatamente todos os áudios SFX em reprodução.")
                            }

                            "MEDIA" -> {
                                EditorSubLabel("Comando de mídia")
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    listOf(
                                        "play_pause" to "Play / Pause",
                                        "next" to "Próxima",
                                        "previous" to "Anterior",
                                    ).forEach { (k, t) ->
                                        EditorTouchPill(
                                            label = t,
                                            selected = stepSecondaryId == k,
                                            accent = StudioColors.Mint,
                                            onClick = { stepSecondaryId = k },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Sticky bottom action bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StudioColors.Panel)
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 44.dp),
                ) {
                    Text("Cancelar", color = StudioColors.Muted)
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onAdd(
                            DeckMacroStep(
                                actionType = stepAction,
                                targetId = stepTargetId,
                                targetKind = stepTargetKind,
                                secondaryId = stepSecondaryId,
                                valueDb = stepValueDb,
                            ),
                        )
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StudioColors.Mint,
                        contentColor = StudioColors.AccentFg,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.heightIn(min = 44.dp),
                ) {
                    Text(
                        text = "Adicionar",
                        color = StudioColors.AccentFg,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 8.dp, end = 8.dp),
                    )
                }
            }
        }
    }
}
