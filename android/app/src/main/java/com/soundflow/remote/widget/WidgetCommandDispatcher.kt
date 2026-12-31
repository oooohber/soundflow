package com.soundflow.remote.widget

import android.content.Context
import android.graphics.Color
import com.soundflow.remote.model.DeckButton
import com.soundflow.remote.model.DeckPage
import com.soundflow.remote.model.MixerConfig
import com.soundflow.remote.model.RemoteThemePalette
import com.soundflow.remote.network.AuthCrypto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

enum class WidgetDispatchStatus {
    SENT,
    NOT_CONFIGURED,
    BUTTON_MISSING,
    AUTH_ERROR,
    OFFLINE,
}

data class WidgetDispatchResult(
    val status: WidgetDispatchStatus,
    val label: String,
)

data class WidgetThemeColors(
    val panelBg: Int,
    val padBg: Int,
    val textPrimary: Int,
    val textMuted: Int,
    val accent: Int,
    val danger: Int,
)

object WidgetCommandDispatcher {
    const val MAX_WIDGET_PINNED_BUTTONS = 8

    private const val PREFS_NAME = "soundflow_remote"
    private const val KEY_IP = "ip"
    private const val KEY_PORT = "port"
    private const val KEY_TOKEN = "token"
    private const val KEY_PAGES_V2 = "audio_deck_pages_v2"
    private const val KEY_BUTTONS_V1 = "audio_deck_buttons_v1"
    private const val KEY_THEME_PALETTE = "remote_theme_palette_v1"

    private const val DEFAULT_PORT = 9753
    private const val DEFAULT_PANEL_BG = "#EE0E1117"
    private const val DEFAULT_PAD_BG = "#12FFFFFF"
    private const val DEFAULT_TEXT_PRIMARY = "#F2FFFFFF"
    private const val DEFAULT_TEXT_MUTED = "#8C96A6"
    private const val DEFAULT_MINT = "#2DD4A0"
    private const val DEFAULT_CYAN = "#4FA8D8"
    private const val DEFAULT_PURPLE = "#9089E8"
    private const val DEFAULT_AMBER = "#F0A83C"
    private const val DEFAULT_DANGER = "#E8535B"
    private const val DEFAULT_BLUE = "#3B82F6"

    private const val SAFETY_TIMEOUT_MS = 4_500L
    private const val CLOSE_DELAY_MS = 120L

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .build()
    }

    private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "soundflow-widget-dispatcher").apply { isDaemon = true }
    }

    fun loadAllButtons(context: Context): List<DeckButton> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawPages = prefs.getString(KEY_PAGES_V2, null)
        if (!rawPages.isNullOrBlank()) {
            try {
                val pages = json.decodeFromString<List<DeckPage>>(rawPages)
                return pages.flatMap { it.buttons }
            } catch (_: Exception) {
                // Fall back to v1 list below
            }
        }
        val rawButtons = prefs.getString(KEY_BUTTONS_V1, null) ?: return emptyList()
        if (rawButtons.isBlank()) return emptyList()
        return try {
            json.decodeFromString<List<DeckButton>>(rawButtons)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun loadPinnedButtons(
        context: Context,
        maxCount: Int = MAX_WIDGET_PINNED_BUTTONS,
    ): List<DeckButton> =
        loadAllButtons(context)
            .filter { it.pinnedToWidget }
            .take(maxCount.coerceAtLeast(0))

    fun loadWidgetThemeColors(context: Context): WidgetThemeColors {
        val palette = loadThemePalette(context)
        val rawPanel = parseHexColor(
            palette?.panel ?: DEFAULT_PANEL_BG,
            Color.parseColor(DEFAULT_PANEL_BG),
        )
        val panelBg = Color.argb(
            0xEE,
            Color.red(rawPanel),
            Color.green(rawPanel),
            Color.blue(rawPanel),
        )
        val rawPad = parseHexColor(
            palette?.surface ?: DEFAULT_PAD_BG,
            Color.parseColor(DEFAULT_PAD_BG),
        )
        val padBg = if (palette != null) {
            Color.argb(0x1C, 255, 255, 255).let {
                // Subtle glass lift harmonized with dark surface luminance.
                val avg = (Color.red(rawPad) + Color.green(rawPad) + Color.blue(rawPad)) / 3
                if (avg > 120) Color.parseColor(DEFAULT_PAD_BG)
                else Color.argb(0xC8, Color.red(rawPad), Color.green(rawPad), Color.blue(rawPad))
            }
        } else {
            Color.parseColor(DEFAULT_PAD_BG)
        }
        val textPrimary = parseHexColor(
            palette?.text ?: DEFAULT_TEXT_PRIMARY,
            Color.parseColor(DEFAULT_TEXT_PRIMARY),
        )
        val textMuted = parseHexColor(
            palette?.textMuted ?: DEFAULT_TEXT_MUTED,
            Color.parseColor(DEFAULT_TEXT_MUTED),
        )
        val accent = parseHexColor(
            palette?.accent ?: DEFAULT_MINT,
            Color.parseColor(DEFAULT_MINT),
        )
        val danger = parseHexColor(
            palette?.danger ?: DEFAULT_DANGER,
            Color.parseColor(DEFAULT_DANGER),
        )
        return WidgetThemeColors(
            panelBg = panelBg,
            padBg = padBg,
            textPrimary = textPrimary,
            textMuted = textMuted,
            accent = accent,
            danger = danger,
        )
    }

    internal fun actionSubtitle(button: DeckButton): String = when (button.actionType) {
        "TOGGLE_INPUT_MUTE", "TOGGLE_OUTPUT_MUTE" -> "Mute"
        "TOGGLE_INPUT_SOLO" -> "Solo"
        "TOGGLE_INPUT_FX" -> "FX"
        "PLAY_SFX" -> "SFX"
        "STOP_ALL_SFX" -> "Parar SFX"
        "MEDIA" -> "Mídia"
        "MACRO" -> "Macro"
        "TOGGLE_ROUTE" -> "Rota"
        "SET_INPUT_VOLUME", "ADJUST_INPUT_VOLUME", "ADJUST_OUTPUT_VOLUME" -> "Volume"
        "APPLY_PERSONA" -> "Preset"
        "TOGGLE_DSP_NODE" -> "Efeito"
        else -> "Atalho"
    }

    fun loadAccentColor(context: Context, colorKey: String): Int {
        val palette = loadThemePalette(context)
        val hex = when (colorKey) {
            "mint" -> palette?.accent ?: DEFAULT_MINT
            "cyan" -> palette?.secondary ?: DEFAULT_CYAN
            "purple" -> palette?.tertiary ?: DEFAULT_PURPLE
            "amber" -> palette?.warn ?: DEFAULT_AMBER
            "danger" -> palette?.danger ?: DEFAULT_DANGER
            "blue" -> DEFAULT_BLUE
            else -> palette?.accent ?: DEFAULT_MINT
        }
        val fallbackHex = when (colorKey) {
            "cyan" -> DEFAULT_CYAN
            "purple" -> DEFAULT_PURPLE
            "amber" -> DEFAULT_AMBER
            "danger" -> DEFAULT_DANGER
            "blue" -> DEFAULT_BLUE
            else -> DEFAULT_MINT
        }
        return parseHexColor(hex, parseHexColor(fallbackHex, Color.parseColor(DEFAULT_MINT)))
    }

    fun dispatchButtonAction(context: Context, buttonId: String, onFinished: () -> Unit) {
        dispatchButtonAction(context, buttonId) { _ -> onFinished() }
    }

    fun dispatchButtonAction(
        context: Context,
        buttonId: String,
        onFinished: (WidgetDispatchResult) -> Unit,
    ) {
        val finished = AtomicBoolean(false)
        val wsRef = AtomicReference<WebSocket?>(null)
        val timeoutFutureRef = AtomicReference<ScheduledFuture<*>?>(null)
        val closeFutureRef = AtomicReference<ScheduledFuture<*>?>(null)
        val buttonLabelRef = AtomicReference("")

        fun finish(status: WidgetDispatchStatus, closeSocket: Boolean = false) {
            if (!finished.compareAndSet(false, true)) return
            timeoutFutureRef.getAndSet(null)?.cancel(false)
            closeFutureRef.getAndSet(null)?.cancel(false)
            val ws = wsRef.getAndSet(null)
            if (closeSocket) {
                try {
                    ws?.close(1000, "Widget done")
                } catch (_: Exception) {
                }
            }
            onFinished(WidgetDispatchResult(status = status, label = buttonLabelRef.get()))
        }

        try {
            val button = loadAllButtons(context).firstOrNull { it.id == buttonId }
            if (button == null) {
                finish(WidgetDispatchStatus.BUTTON_MISSING)
                return
            }
            buttonLabelRef.set(button.label.ifBlank { actionSubtitle(button) })

            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val ip = prefs.getString(KEY_IP, null)?.trim().orEmpty()
            val port = prefs.getInt(KEY_PORT, DEFAULT_PORT)
            val token = prefs.getString(KEY_TOKEN, null)?.trim().orEmpty()

            if (ip.isBlank() || token.isBlank()) {
                finish(WidgetDispatchStatus.NOT_CONFIGURED)
                return
            }

            val authenticated = AtomicBoolean(false)
            val commandsDispatched = AtomicBoolean(false)
            val sentAny = AtomicBoolean(false)

            timeoutFutureRef.set(
                scheduler.schedule(
                    {
                        val status = if (sentAny.get()) WidgetDispatchStatus.SENT else WidgetDispatchStatus.OFFLINE
                        finish(status = status, closeSocket = true)
                    },
                    SAFETY_TIMEOUT_MS,
                    TimeUnit.MILLISECONDS,
                )
            )

            fun sendAndClose(ws: WebSocket, commands: List<String>) {
                if (commands.isEmpty()) {
                    finish(WidgetDispatchStatus.BUTTON_MISSING, closeSocket = true)
                    return
                }
                var anySent = false
                commands.forEach { payload ->
                    try {
                        if (ws.send(payload)) {
                            anySent = true
                        }
                    } catch (_: Exception) {
                    }
                }
                sentAny.set(anySent)
                if (!anySent) {
                    finish(WidgetDispatchStatus.OFFLINE, closeSocket = true)
                    return
                }
                val future = scheduler.schedule(
                    { finish(WidgetDispatchStatus.SENT, closeSocket = true) },
                    CLOSE_DELAY_MS,
                    TimeUnit.MILLISECONDS,
                )
                closeFutureRef.set(future)
            }

            val request = Request.Builder().url("ws://$ip:$port").build()
            val socket = httpClient.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    // Wait for server "AuthRequired" challenge before sending auth.
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    try {
                        val obj = json.decodeFromString<JsonObject>(text)
                        when (obj["event"]?.jsonPrimitive?.content) {
                            "AuthRequired" -> {
                                val nonce = obj["nonce"]?.let {
                                    if (it is JsonPrimitive && it.isString) it.content.takeIf { s -> s.isNotBlank() } else null
                                }
                                val authPayload = buildJsonObject {
                                    put("op", "Auth")
                                    if (nonce != null) {
                                        put("proof", AuthCrypto.computeProof(token, nonce))
                                    } else {
                                        put("token", token)
                                    }
                                }.toString()
                                try {
                                    if (!webSocket.send(authPayload)) {
                                        finish(WidgetDispatchStatus.OFFLINE, closeSocket = true)
                                    }
                                } catch (_: Exception) {
                                    finish(WidgetDispatchStatus.OFFLINE, closeSocket = true)
                                }
                            }
                            "AuthOk" -> {
                                authenticated.set(true)
                                if (!needsStateSync(button.actionType)) {
                                    if (commandsDispatched.compareAndSet(false, true)) {
                                        sendAndClose(webSocket, buildStatelessCommands(button))
                                    }
                                }
                            }
                            "AuthError" -> {
                                finish(WidgetDispatchStatus.AUTH_ERROR, closeSocket = true)
                            }
                            "StateSync" -> {
                                if (!authenticated.get() || !needsStateSync(button.actionType)) {
                                    return
                                }
                                val configEl = obj["config"] ?: return
                                if (!commandsDispatched.compareAndSet(false, true)) return
                                val config = json.decodeFromJsonElement<MixerConfig>(configEl)
                                sendAndClose(webSocket, buildStatefulCommands(button, config))
                            }
                        }
                    } catch (_: Exception) {
                        if (commandsDispatched.get()) {
                            val status = if (sentAny.get()) WidgetDispatchStatus.SENT else WidgetDispatchStatus.OFFLINE
                            finish(status = status, closeSocket = true)
                        }
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    val status = if (sentAny.get()) WidgetDispatchStatus.SENT else WidgetDispatchStatus.OFFLINE
                    finish(status = status, closeSocket = false)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    val status = if (sentAny.get()) WidgetDispatchStatus.SENT else WidgetDispatchStatus.OFFLINE
                    finish(status = status, closeSocket = false)
                }
            })
            wsRef.set(socket)
        } catch (_: Exception) {
            finish(WidgetDispatchStatus.OFFLINE, closeSocket = true)
        }
    }

    private fun loadThemePalette(context: Context): RemoteThemePalette? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_THEME_PALETTE, null) ?: return null
        if (raw.isBlank()) return null
        return try {
            json.decodeFromString<RemoteThemePalette>(raw)
        } catch (_: Exception) {
            null
        }
    }

    private fun parseHexColor(hex: String, fallback: Int): Int {
        return try {
            Color.parseColor(hex.trim())
        } catch (_: Exception) {
            fallback
        }
    }

    private fun needsStateSync(actionType: String): Boolean = when (actionType) {
        "ADJUST_INPUT_VOLUME",
        "ADJUST_OUTPUT_VOLUME",
        "MACRO",
        -> true
        "PLAY_SFX",
        "STOP_ALL_SFX",
        -> false
        else -> false
    }

    private fun buildStatelessCommands(btn: DeckButton): List<String> {
        val cmd = when (btn.actionType) {
            "TOGGLE_INPUT_MUTE" -> btn.targetId.takeIf { it.isNotBlank() }?.let {
                buildToggleChannelMute(it)
            }
            "TOGGLE_INPUT_SOLO" -> btn.targetId.takeIf { it.isNotBlank() }?.let {
                buildJsonObject {
                    put("op", "ToggleChannelSolo")
                    put("id", it)
                }.toString()
            }
            "TOGGLE_INPUT_FX" -> btn.targetId.takeIf { it.isNotBlank() }?.let {
                buildToggleChannelFx(it)
            }
            "SET_INPUT_VOLUME" -> btn.targetId.takeIf { it.isNotBlank() }?.let {
                buildSetChannelVolume(it, btn.valueDb.coerceIn(-60f, 12f))
            }
            "TOGGLE_ROUTE" -> if (btn.targetId.isNotBlank() && btn.secondaryId.isNotBlank()) {
                buildToggleChannelRoute(btn.targetId, btn.targetKind, btn.secondaryId)
            } else {
                null
            }
            "TOGGLE_OUTPUT_MUTE" -> btn.targetId.takeIf { it.isNotBlank() }?.let {
                buildToggleOutputMute(btn.targetKind, it)
            }
            "TOGGLE_DSP_NODE" -> if (btn.targetId.isNotBlank() && btn.secondaryId.isNotBlank()) {
                buildJsonObject {
                    put("op", "ToggleDspNodeBypass")
                    put("channel_id", btn.targetId)
                    put("node_id", btn.secondaryId)
                }.toString()
            } else {
                null
            }
            "APPLY_PERSONA" -> if (btn.targetId.isNotBlank() && btn.secondaryId.isNotBlank()) {
                buildApplyPersona(btn.targetId, btn.secondaryId)
            } else {
                null
            }
            "MEDIA" -> btn.secondaryId.takeIf { it.isNotBlank() }?.let {
                buildMediaCommand(it)
            }
            "PLAY_SFX" -> btn.targetId.takeIf { it.isNotBlank() }?.let {
                buildTriggerSfx(it)
            }
            "STOP_ALL_SFX" -> buildStopAllSfx()
            else -> null
        }
        return listOfNotNull(cmd)
    }

    private fun buildStatefulCommands(btn: DeckButton, config: MixerConfig): List<String> {
        return when (btn.actionType) {
            "ADJUST_INPUT_VOLUME" -> {
                val ch = config.inputs.firstOrNull { it.id == btn.targetId } ?: return emptyList()
                val next = (ch.volumeDb + btn.valueDb).coerceIn(-60f, 12f)
                listOf(buildSetChannelVolume(ch.id, next))
            }
            "ADJUST_OUTPUT_VOLUME" -> {
                val currentDb = if (btn.targetKind == "bus") {
                    config.buses.firstOrNull { it.id == btn.targetId }?.volumeDb
                } else {
                    config.hwOutputs.firstOrNull { it.id == btn.targetId }?.volumeDb
                } ?: return emptyList()
                val next = (currentDb + btn.valueDb).coerceIn(-60f, 12f)
                listOf(
                    buildJsonObject {
                        put("op", "SetOutputVolume")
                        put("target_kind", btn.targetKind)
                        put("id", btn.targetId)
                        put("volume_db", next)
                    }.toString()
                )
            }
            "MACRO" -> buildMacroCommands(btn, config)
            else -> buildStatelessCommands(btn)
        }
    }

    private fun buildMacroCommands(btn: DeckButton, config: MixerConfig): List<String> {
        val commands = mutableListOf<String>()
        val muteState = config.inputs.associate { it.id to it.muted }.toMutableMap()
        val fxState = config.inputs.associate { it.id to it.fxEnabled }.toMutableMap()
        val volState = config.inputs.associate { it.id to it.volumeDb }.toMutableMap()

        btn.macroSteps.forEach { step ->
            when (step.actionType) {
                "SET_INPUT_MUTE" -> if (step.targetId.isNotBlank()) {
                    val wantMuted = step.valueDb > 0f
                    val current = muteState[step.targetId]
                    if (current != null && current != wantMuted) {
                        commands.add(buildToggleChannelMute(step.targetId))
                        muteState[step.targetId] = wantMuted
                    }
                }
                "SET_INPUT_FX" -> if (step.targetId.isNotBlank()) {
                    val wantFx = step.valueDb > 0f
                    val current = fxState[step.targetId]
                    if (current != null && current != wantFx) {
                        commands.add(buildToggleChannelFx(step.targetId))
                        fxState[step.targetId] = wantFx
                    }
                }
                "SET_INPUT_VOLUME" -> if (step.targetId.isNotBlank()) {
                    val target = step.valueDb.coerceIn(-60f, 12f)
                    commands.add(buildSetChannelVolume(step.targetId, target))
                    volState[step.targetId] = target
                }
                "ADJUST_INPUT_VOLUME" -> if (step.targetId.isNotBlank()) {
                    val current = volState[step.targetId] ?: return@forEach
                    val target = (current + step.valueDb).coerceIn(-60f, 12f)
                    commands.add(buildSetChannelVolume(step.targetId, target))
                    volState[step.targetId] = target
                }
                "TOGGLE_INPUT_MUTE" -> if (step.targetId.isNotBlank()) {
                    commands.add(buildToggleChannelMute(step.targetId))
                    muteState[step.targetId]?.let { muteState[step.targetId] = !it }
                }
                "TOGGLE_ROUTE" -> if (step.targetId.isNotBlank() && step.secondaryId.isNotBlank()) {
                    commands.add(buildToggleChannelRoute(step.targetId, step.targetKind, step.secondaryId))
                }
                "TOGGLE_OUTPUT_MUTE" -> if (step.targetId.isNotBlank()) {
                    commands.add(buildToggleOutputMute(step.targetKind, step.targetId))
                }
                "APPLY_PERSONA" -> if (step.targetId.isNotBlank() && step.secondaryId.isNotBlank()) {
                    commands.add(buildApplyPersona(step.targetId, step.secondaryId))
                }
                "MEDIA" -> if (step.secondaryId.isNotBlank()) {
                    commands.add(buildMediaCommand(step.secondaryId))
                }
                "PLAY_SFX" -> if (step.targetId.isNotBlank()) {
                    commands.add(buildTriggerSfx(step.targetId))
                }
                "STOP_ALL_SFX" -> commands.add(buildStopAllSfx())
            }
        }
        return commands
    }

    private fun buildSetChannelVolume(id: String, volumeDb: Float): String =
        buildJsonObject {
            put("op", "SetChannelVolume")
            put("id", id)
            put("volume_db", volumeDb)
        }.toString()

    private fun buildToggleChannelMute(id: String): String =
        buildJsonObject {
            put("op", "ToggleChannelMute")
            put("id", id)
        }.toString()

    private fun buildToggleChannelFx(id: String): String =
        buildJsonObject {
            put("op", "ToggleChannelFx")
            put("id", id)
        }.toString()

    private fun buildToggleChannelRoute(channelId: String, targetKind: String, targetId: String): String =
        buildJsonObject {
            put("op", "ToggleChannelRoute")
            put("channel_id", channelId)
            put("target_kind", targetKind)
            put("target_id", targetId)
        }.toString()

    private fun buildToggleOutputMute(targetKind: String, id: String): String =
        buildJsonObject {
            put("op", "ToggleOutputMute")
            put("target_kind", targetKind)
            put("id", id)
        }.toString()

    private fun buildApplyPersona(channelId: String, personaId: String): String =
        buildJsonObject {
            put("op", "ApplyPersona")
            put("channel_id", channelId)
            put("persona_id", personaId)
        }.toString()

    private fun buildMediaCommand(action: String): String =
        buildJsonObject {
            put("op", "MediaCommand")
            put("action", action)
        }.toString()

    private fun buildTriggerSfx(clipId: String): String =
        buildJsonObject {
            put("op", "TriggerSfx")
            put("clip_id", clipId)
        }.toString()

    private fun buildStopAllSfx(): String =
        buildJsonObject {
            put("op", "StopAllSfx")
        }.toString()
}
