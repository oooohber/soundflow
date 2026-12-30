package com.soundflow.remote.network

import android.content.Context
import com.soundflow.remote.model.AppMixEntry
import com.soundflow.remote.model.AudioAppInfo
import com.soundflow.remote.model.DeckButton
import com.soundflow.remote.model.DeckPage
import com.soundflow.remote.model.DiscoveredHost
import com.soundflow.remote.model.DspNodeConfig
import com.soundflow.remote.model.DspParams
import com.soundflow.remote.model.LyricsPayload
import com.soundflow.remote.model.MediaState
import com.soundflow.remote.model.MeterFrame
import com.soundflow.remote.model.MixerConfig
import com.soundflow.remote.model.RemoteThemePalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonPrimitive

internal object AuthCrypto {
    fun computeProof(token: String, nonce: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        val keyBytes = token.trim().uppercase(Locale.US).toByteArray(Charsets.UTF_8)
        mac.init(SecretKeySpec(keyBytes, "HmacSHA256"))
        val digest = mac.doFinal(nonce.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(Locale.US, it) }
    }
}

enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    AUTH_ERROR,
}

class MixerClient(context: Context) {
    private val prefs = context.getSharedPreferences("soundflow_remote", Context.MODE_PRIVATE)
    private val deckButtonsKey = "audio_deck_buttons_v1"
    private val deckPagesKey = "audio_deck_pages_v2"
    private val deckColumnsKey = "audio_deck_columns_v1"
    private val remoteThemeKey = "remote_theme_palette_v1"
    private val oledDimMinutesKey = "oled_dim_minutes_v1"
    private val lyricsLangKey = "lyrics_lang_v1"
    private val lyricsLastLangKey = "lyrics_last_lang_v1"
    private val lyricsDisplayModeKey = "lyrics_display_mode_v1"
    private val lyricsFontScaleKey = "lyrics_font_scale_v1"
    private val lyricsOffsetMsKey = "lyrics_offset_ms_v1"
    private val lyricsLangOffSentinel = "__OFF__"
    private val validLyricsDisplayModes = setOf("dual", "original", "translation")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    @OptIn(ExperimentalSerializationApi::class)
    private val cmdJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        explicitNulls = true
    }
    private val http = OkHttpClient.Builder()
        .pingInterval(10, TimeUnit.SECONDS)
        .connectTimeout(4, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    private var userDisconnected: Boolean = false

    @Volatile
    private var reconnectAttempt: Int = 0

    @Volatile
    private var reconnectJob: Job? = null

    @Volatile
    private var lyricsReqSeq: Long = 0L

    @Volatile
    private var lyricsTimeoutJob: Job? = null

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _statusMessage = MutableStateFlow("Not connected")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private val _config = MutableStateFlow(MixerConfig())
    val config: StateFlow<MixerConfig> = _config.asStateFlow()

    private val _apps = MutableStateFlow<List<AudioAppInfo>>(emptyList())
    val apps: StateFlow<List<AudioAppInfo>> = _apps.asStateFlow()

    private val _meters = MutableStateFlow(MeterFrame())
    val meters: StateFlow<MeterFrame> = _meters.asStateFlow()

    private val _media = MutableStateFlow(MediaState())
    val media: StateFlow<MediaState> = _media.asStateFlow()

    private val _mediaReceivedAtElapsedMs = MutableStateFlow(0L)
    val mediaReceivedAtElapsedMs: StateFlow<Long> = _mediaReceivedAtElapsedMs.asStateFlow()

    private val _lyrics = MutableStateFlow<LyricsPayload?>(null)
    val lyrics: StateFlow<LyricsPayload?> = _lyrics.asStateFlow()

    private val _lyricsLoading = MutableStateFlow(false)
    val lyricsLoading: StateFlow<Boolean> = _lyricsLoading.asStateFlow()

    private val _discovered = MutableStateFlow<List<DiscoveredHost>>(emptyList())
    val discovered: StateFlow<List<DiscoveredHost>> = _discovered.asStateFlow()

    private val _remoteTheme = MutableStateFlow<RemoteThemePalette?>(loadSavedRemoteTheme())
    val remoteTheme: StateFlow<RemoteThemePalette?> = _remoteTheme.asStateFlow()

    private fun loadSavedRemoteTheme(): RemoteThemePalette? {
        val raw = prefs.getString(remoteThemeKey, null) ?: return null
        return try {
            json.decodeFromString<RemoteThemePalette>(raw)
        } catch (_: Exception) {
            null
        }
    }

    fun savedHost(): Triple<String, Int, String> = Triple(
        prefs.getString("ip", "") ?: "",
        prefs.getInt("port", 9753),
        prefs.getString("token", "") ?: "",
    )

    fun autoConnectIfSaved() {
        val (ip, port, token) = savedHost()
        if (ip.isNotBlank() && token.isNotBlank()) {
            connect(ip, port, token)
        }
    }

    fun onAppForeground() {
        if (_connectionState.value == ConnectionState.DISCONNECTED && !userDisconnected) {
            val (ip, port, token) = savedHost()
            if (ip.isNotBlank() && token.isNotBlank()) {
                reconnectJob?.cancel()
                reconnectJob = null
                connect(ip, port, token)
            }
        }
    }

    private fun closeInternal() {
        val old = webSocket
        webSocket = null
        old?.close(1000, "Client closed")
    }

    private fun backoffDelayMs(attempt: Int): Long = when (attempt) {
        0 -> 1_000L
        1 -> 2_000L
        else -> 5_000L
    }

    private fun scheduleReconnect() {
        if (userDisconnected) return
        if (_connectionState.value == ConnectionState.AUTH_ERROR) return
        val (ip, port, token) = savedHost()
        if (ip.isBlank() || token.isBlank()) return
        if (reconnectJob?.isActive == true) return

        val delayMs = backoffDelayMs(reconnectAttempt)
        reconnectAttempt += 1
        _statusMessage.value = "Reconectando..."
        reconnectJob = scope.launch {
            delay(delayMs)
            reconnectJob = null
            if (!userDisconnected && _connectionState.value != ConnectionState.AUTH_ERROR) {
                val (h, p, t) = savedHost()
                if (h.isNotBlank() && t.isNotBlank()) {
                    connect(h, p, t)
                }
            }
        }
    }

    fun connect(ip: String, port: Int, token: String) {
        val trimmedIp = ip.trim()
        val trimmedToken = token.trim()
        val prev = savedHost()
        if (prev.first != trimmedIp || prev.second != port || prev.third != trimmedToken) {
            reconnectAttempt = 0
        }

        userDisconnected = false
        reconnectJob?.cancel()
        reconnectJob = null
        closeInternal()

        prefs.edit()
            .putString("ip", trimmedIp)
            .putInt("port", port)
            .putString("token", trimmedToken)
            .apply()

        _connectionState.value = ConnectionState.CONNECTING
        _statusMessage.value = "Connecting to $trimmedIp:$port..."

        val req = Request.Builder().url("ws://$trimmedIp:$port").build()
        val newWs = http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (ws !== webSocket) return
                // Wait for server "AuthRequired" challenge before sending auth.
            }

            override fun onMessage(ws: WebSocket, text: String) {
                if (ws !== webSocket) return
                try {
                    val obj = json.decodeFromString<JsonObject>(text)
                    when (obj["event"]?.jsonPrimitive?.content) {
                        "AuthRequired" -> {
                            val nonce = obj["nonce"]?.let {
                                if (it is JsonPrimitive && it.isString) it.content.takeIf { s -> s.isNotBlank() } else null
                            }
                            val auth = buildJsonObject {
                                put("op", "Auth")
                                if (nonce != null) {
                                    put("proof", AuthCrypto.computeProof(trimmedToken, nonce))
                                } else {
                                    put("token", trimmedToken)
                                }
                            }.toString()
                            ws.send(auth)
                        }
                        "AuthOk" -> {
                            reconnectAttempt = 0
                            _connectionState.value = ConnectionState.CONNECTED
                            _statusMessage.value = "Connected ($trimmedIp)"
                        }
                        "AuthError" -> {
                            reconnectJob?.cancel()
                            reconnectJob = null
                            _connectionState.value = ConnectionState.AUTH_ERROR
                            _statusMessage.value = obj["message"]?.jsonPrimitive?.content ?: "Invalid token"
                        }
                        "StateSync" -> {
                            obj["config"]?.let {
                                _config.value = json.decodeFromJsonElement<MixerConfig>(it)
                            }
                        }
                        "AppsUpdate" -> {
                            obj["apps"]?.let {
                                _apps.value = json.decodeFromJsonElement<List<AudioAppInfo>>(it)
                            }
                        }
                        "MeterUpdate" -> {
                            obj["frame"]?.let {
                                _meters.value = json.decodeFromJsonElement<MeterFrame>(it)
                            }
                        }
                        "MediaUpdate" -> {
                            obj["media"]?.let {
                                _media.value = json.decodeFromJsonElement<MediaState>(it)
                                _mediaReceivedAtElapsedMs.value = android.os.SystemClock.elapsedRealtime()
                            }
                        }
                        "LyricsUpdate" -> {
                            lyricsTimeoutJob?.cancel()
                            lyricsTimeoutJob = null
                            obj["lyrics"]?.let {
                                _lyrics.value = json.decodeFromJsonElement<LyricsPayload>(it)
                            }
                            _lyricsLoading.value = false
                        }
                        "ThemeSync" -> {
                            obj["theme"]?.let {
                                val palette = json.decodeFromJsonElement<RemoteThemePalette>(it)
                                _remoteTheme.value = palette
                                prefs.edit().putString(remoteThemeKey, json.encodeToString(palette)).apply()
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (ws !== webSocket) return
                webSocket = null
                lyricsTimeoutJob?.cancel()
                lyricsTimeoutJob = null
                _lyricsLoading.value = false
                if (_connectionState.value == ConnectionState.AUTH_ERROR) return
                _connectionState.value = ConnectionState.DISCONNECTED
                if (!userDisconnected) {
                    scheduleReconnect()
                } else {
                    _statusMessage.value = "Disconnected"
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                if (ws !== webSocket) return
                webSocket = null
                lyricsTimeoutJob?.cancel()
                lyricsTimeoutJob = null
                _lyricsLoading.value = false
                if (_connectionState.value == ConnectionState.AUTH_ERROR) return
                _connectionState.value = ConnectionState.DISCONNECTED
                if (!userDisconnected) {
                    scheduleReconnect()
                } else {
                    _statusMessage.value = t.message ?: "Connection failed"
                }
            }
        })
        webSocket = newWs
    }

    fun disconnect() {
        userDisconnected = true
        reconnectJob?.cancel()
        reconnectJob = null
        closeInternal()
        _connectionState.value = ConnectionState.DISCONNECTED
        _statusMessage.value = "Disconnected"
    }

    fun discoverLanHosts() {
        scope.launch {
            val found = mutableListOf<DiscoveredHost>()
            try {
                DatagramSocket().use { sock ->
                    sock.broadcast = true
                    sock.soTimeout = 1200
                    val payload = "SOUNDFLOW_DISCOVER".toByteArray()
                    val pkt = DatagramPacket(
                        payload,
                        payload.size,
                        InetAddress.getByName("255.255.255.255"),
                        9754,
                    )
                    sock.send(pkt)
                    val buf = ByteArray(1024)
                    val deadline = System.currentTimeMillis() + 1200
                    while (System.currentTimeMillis() < deadline) {
                        val resp = DatagramPacket(buf, buf.size)
                        try {
                            sock.receive(resp)
                            val raw = String(resp.data, 0, resp.length)
                            val host = json.decodeFromString<DiscoveredHost>(raw)
                            if (found.none { it.ip == host.ip && it.port == host.port }) {
                                found.add(host)
                            }
                        } catch (_: Exception) {
                            break
                        }
                    }
                }
            } catch (_: Exception) {
            }
            _discovered.value = found
        }
    }

    private fun sendCmd(obj: JsonObject) {
        webSocket?.send(obj.toString())
    }

    fun setChannelVolume(id: String, volumeDb: Float) {
        // Optimistic UI update
        _config.value = _config.value.copy(
            inputs = _config.value.inputs.map {
                if (it.id == id) it.copy(volumeDb = volumeDb) else it
            }
        )
        sendCmd(buildJsonObject {
            put("op", "SetChannelVolume")
            put("id", id)
            put("volume_db", volumeDb)
        })
    }

    fun toggleChannelMute(id: String) = sendCmd(buildJsonObject {
        put("op", "ToggleChannelMute")
        put("id", id)
    })

    fun toggleChannelSolo(id: String) = sendCmd(buildJsonObject {
        put("op", "ToggleChannelSolo")
        put("id", id)
    })

    fun toggleChannelFx(id: String) = sendCmd(buildJsonObject {
        put("op", "ToggleChannelFx")
        put("id", id)
    })

    fun toggleChannelRoute(channelId: String, targetKind: String, targetId: String) =
        sendCmd(buildJsonObject {
            put("op", "ToggleChannelRoute")
            put("channel_id", channelId)
            put("target_kind", targetKind)
            put("target_id", targetId)
        })

    fun setChannelRouteGain(channelId: String, targetId: String, gainDb: Float) {
        if (!gainDb.isFinite()) return
        val clamped = (gainDb.coerceIn(-60f, 12f) * 10f).roundToInt() / 10f
        _config.value = _config.value.copy(
            inputs = _config.value.inputs.map { ch ->
                if (ch.id != channelId) {
                    ch
                } else {
                    val nextGains = ch.routeGains.toMutableMap()
                    if (abs(clamped) < 0.05f) {
                        nextGains.remove(targetId)
                    } else {
                        nextGains[targetId] = clamped
                    }
                    ch.copy(routeGains = nextGains)
                }
            }
        )
        sendCmd(buildJsonObject {
            put("op", "SetChannelRouteGain")
            put("channel_id", channelId)
            put("target_id", targetId)
            put("gain_db", clamped)
        })
    }

    fun setAppSessionVolume(processName: String, volume: Float) {
        if (!volume.isFinite()) return
        val clamped = volume.coerceIn(0f, 1f)
        _apps.value = _apps.value.map { app ->
            if (app.processName.equals(processName, ignoreCase = true)) {
                app.copy(volume = clamped)
            } else {
                app
            }
        }
        sendCmd(buildJsonObject {
            put("op", "SetAppSessionVolume")
            put("process_name", processName)
            put("volume", clamped)
        })
    }

    fun setAppSessionMute(processName: String, muted: Boolean) {
        _apps.value = _apps.value.map { app ->
            if (app.processName.equals(processName, ignoreCase = true)) {
                app.copy(muted = muted)
            } else {
                app
            }
        }
        sendCmd(buildJsonObject {
            put("op", "SetAppSessionMute")
            put("process_name", processName)
            put("muted", muted)
        })
    }

    fun setChannelAppMix(channelId: String, processName: String, gainDb: Float, muted: Boolean) {
        if (!gainDb.isFinite()) return
        val clamped = (gainDb.coerceIn(-48f, 12f) * 10f).roundToInt() / 10f
        val key = processName.lowercase(Locale.ROOT)
        _config.value = _config.value.copy(
            inputs = _config.value.inputs.map { ch ->
                if (ch.id != channelId) {
                    ch
                } else {
                    val nextAppMix = ch.appMix.toMutableMap()
                    nextAppMix[key] = AppMixEntry(gainDb = clamped, muted = muted)
                    ch.copy(appMix = nextAppMix)
                }
            }
        )
        sendCmd(buildJsonObject {
            put("op", "SetChannelAppMix")
            put("channel_id", channelId)
            put("process_name", processName)
            put("gain_db", clamped)
            put("muted", muted)
        })
    }

    fun setOutputVolume(targetKind: String, id: String, volumeDb: Float) {
        if (targetKind == "hw") {
            _config.value = _config.value.copy(
                hwOutputs = _config.value.hwOutputs.map {
                    if (it.id == id) it.copy(volumeDb = volumeDb) else it
                }
            )
        } else {
            _config.value = _config.value.copy(
                buses = _config.value.buses.map {
                    if (it.id == id) it.copy(volumeDb = volumeDb) else it
                }
            )
        }
        sendCmd(buildJsonObject {
            put("op", "SetOutputVolume")
            put("target_kind", targetKind)
            put("id", id)
            put("volume_db", volumeDb)
        })
    }

    fun toggleOutputMute(targetKind: String, id: String) = sendCmd(buildJsonObject {
        put("op", "ToggleOutputMute")
        put("target_kind", targetKind)
        put("id", id)
    })

    fun toggleDspNodeBypass(channelId: String, nodeId: String) = sendCmd(buildJsonObject {
        put("op", "ToggleDspNodeBypass")
        put("channel_id", channelId)
        put("node_id", nodeId)
    })

    fun addDspNode(channelId: String, kind: String) = sendCmd(buildJsonObject {
        put("op", "AddDspNode")
        put("channel_id", channelId)
        put("kind", kind)
    })

    fun removeDspNode(channelId: String, nodeId: String) {
        _config.value = _config.value.copy(
            inputs = _config.value.inputs.map { ch ->
                if (ch.id != channelId) {
                    ch
                } else {
                    ch.copy(dspChain = ch.dspChain.filterNot { it.id == nodeId })
                }
            }
        )
        sendCmd(buildJsonObject {
            put("op", "RemoveDspNode")
            put("channel_id", channelId)
            put("node_id", nodeId)
        })
    }

    fun reorderDspNodes(channelId: String, nodeIds: List<String>) {
        _config.value = _config.value.copy(
            inputs = _config.value.inputs.map { ch ->
                if (ch.id != channelId) {
                    ch
                } else {
                    val remaining = ch.dspChain.toMutableList()
                    val reordered = mutableListOf<DspNodeConfig>()
                    for (id in nodeIds) {
                        val idx = remaining.indexOfFirst { it.id == id }
                        if (idx >= 0) {
                            reordered.add(remaining.removeAt(idx))
                        }
                    }
                    reordered.addAll(remaining)
                    ch.copy(dspChain = reordered)
                }
            }
        )
        sendCmd(buildJsonObject {
            put("op", "ReorderDspNodes")
            put("channel_id", channelId)
            putJsonArray("node_ids") {
                nodeIds.forEach { add(it) }
            }
        })
    }

    fun updateDspNodeParams(
        channelId: String,
        nodeId: String,
        params: DspParams,
        commit: Boolean = true,
    ) {
        _config.value = _config.value.copy(
            inputs = _config.value.inputs.map { ch ->
                if (ch.id != channelId) {
                    ch
                } else {
                    ch.copy(
                        dspChain = ch.dspChain.map { node ->
                            if (node.id == nodeId) node.copy(params = params) else node
                        }
                    )
                }
            }
        )
        sendCmd(buildJsonObject {
            put("op", "UpdateDspNodeParams")
            put("channel_id", channelId)
            put("node_id", nodeId)
            put("params", cmdJson.encodeToJsonElement(DspParams.serializer(), params))
            put("commit", commit)
        })
    }

    fun copyDspChain(sourceChannelId: String, targetChannelId: String, mode: String) =
        sendCmd(buildJsonObject {
            put("op", "CopyDspChain")
            put("source_channel_id", sourceChannelId)
            put("target_channel_id", targetChannelId)
            put("mode", mode)
        })

    fun applyPersona(channelId: String, personaId: String) = sendCmd(buildJsonObject {
        put("op", "ApplyPersona")
        put("channel_id", channelId)
        put("persona_id", personaId)
    })

    fun triggerSfx(clipId: String) {
        if (clipId.isBlank()) return
        sendCmd(buildJsonObject {
            put("op", "TriggerSfx")
            put("clip_id", clipId)
        })
    }

    fun stopAllSfx() = sendCmd(buildJsonObject {
        put("op", "StopAllSfx")
    })

    fun sendMediaCommand(action: String) = sendCmd(buildJsonObject {
        put("op", "MediaCommand")
        put("action", action)
    })

    fun seekMedia(positionMs: Long) = sendCmd(buildJsonObject {
        put("op", "SeekMedia")
        put("position_ms", positionMs)
    })

    fun requestLyrics(targetLang: String?) {
        val ws = webSocket ?: return
        val seq = ++lyricsReqSeq
        lyricsTimeoutJob?.cancel()
        lyricsTimeoutJob = null
        _lyricsLoading.value = true
        val sent = ws.send(buildJsonObject {
            put("op", "RequestLyrics")
            if (!targetLang.isNullOrBlank()) {
                put("target_lang", targetLang)
            }
        }.toString())
        if (!sent) {
            _lyricsLoading.value = false
            return
        }
        lyricsTimeoutJob = scope.launch {
            delay(12_000L)
            if (lyricsReqSeq == seq) {
                _lyricsLoading.value = false
                lyricsTimeoutJob = null
            }
        }
    }

    fun loadDeckButtons(): List<DeckButton>? {
        val raw = prefs.getString(deckButtonsKey, null) ?: return null
        return try {
            json.decodeFromString<List<DeckButton>>(raw)
        } catch (_: Exception) {
            null
        }
    }

    fun saveDeckButtons(buttons: List<DeckButton>) {
        val encoded = json.encodeToString(buttons)
        prefs.edit().putString(deckButtonsKey, encoded).apply()
    }

    fun clearDeckButtons() {
        prefs.edit().remove(deckButtonsKey).apply()
    }

    fun loadDeckPages(): List<DeckPage>? {
        val raw = prefs.getString(deckPagesKey, null)
        if (!raw.isNullOrBlank()) {
            val parsed = try {
                json.decodeFromString<List<DeckPage>>(raw)
            } catch (_: Exception) {
                null
            }
            if (!parsed.isNullOrEmpty()) return parsed
        }
        val legacy = loadDeckButtons()
        if (!legacy.isNullOrEmpty()) {
            val migrated = listOf(DeckPage(id = "page-main", name = "Principal", buttons = legacy))
            saveDeckPages(migrated)
            return migrated
        }
        return null
    }

    fun saveDeckPages(pages: List<DeckPage>) {
        val encodedPages = json.encodeToString(pages)
        val encodedButtons = json.encodeToString(pages.flatMap { it.buttons })
        prefs.edit()
            .putString(deckPagesKey, encodedPages)
            .putString(deckButtonsKey, encodedButtons)
            .apply()
    }

    fun clearDeckPages() {
        prefs.edit()
            .remove(deckPagesKey)
            .remove(deckButtonsKey)
            .apply()
    }

    fun loadOledDimMinutes(): Int {
        val stored = prefs.getInt(oledDimMinutesKey, 3)
        return if (stored in setOf(0, 2, 3, 5)) stored else 3
    }

    fun saveOledDimMinutes(minutes: Int) {
        val sanitized = if (minutes in setOf(0, 2, 3, 5)) minutes else 3
        prefs.edit().putInt(oledDimMinutesKey, sanitized).apply()
    }

    fun loadDeckColumnsPref(): Int = prefs.getInt(deckColumnsKey, 0)

    fun saveDeckColumnsPref(cols: Int) {
        val sanitized = if (cols in listOf(0, 3, 4, 5)) cols else 0
        prefs.edit().putInt(deckColumnsKey, sanitized).apply()
    }

    fun loadLyricsLang(): String? {
        val stored = prefs.getString(lyricsLangKey, null) ?: return "pt"
        if (stored == lyricsLangOffSentinel) return null
        return stored.takeIf { it.isNotBlank() } ?: "pt"
    }

    fun saveLyricsLang(lang: String?) {
        val value = if (lang.isNullOrBlank()) lyricsLangOffSentinel else lang
        prefs.edit().putString(lyricsLangKey, value).apply()
    }

    fun loadLyricsLastLang(): String {
        val stored = prefs.getString(lyricsLastLangKey, null)?.trim()
        if (stored.isNullOrBlank() || stored == lyricsLangOffSentinel) return "pt"
        return stored
    }

    fun saveLyricsLastLang(lang: String) {
        val trimmed = lang.trim()
        if (trimmed.isBlank() || trimmed == lyricsLangOffSentinel) return
        prefs.edit().putString(lyricsLastLangKey, trimmed).apply()
    }

    fun loadLyricsDisplayMode(): String {
        val stored = prefs.getString(lyricsDisplayModeKey, "dual")
        return if (stored != null && stored in validLyricsDisplayModes) stored else "dual"
    }

    fun saveLyricsDisplayMode(mode: String) {
        val sanitized = if (mode in validLyricsDisplayModes) mode else "dual"
        prefs.edit().putString(lyricsDisplayModeKey, sanitized).apply()
    }

    fun loadLyricsFontScale(): Float =
        prefs.getFloat(lyricsFontScaleKey, 1.0f).coerceIn(0.85f, 1.25f)

    fun saveLyricsFontScale(scale: Float) {
        prefs.edit().putFloat(lyricsFontScaleKey, scale.coerceIn(0.85f, 1.25f)).apply()
    }

    fun loadLyricsOffsetMs(): Int =
        prefs.getInt(lyricsOffsetMsKey, 0).coerceIn(-3000, 3000)

    fun saveLyricsOffsetMs(offsetMs: Int) {
        prefs.edit().putInt(lyricsOffsetMsKey, offsetMs.coerceIn(-3000, 3000)).apply()
    }
}
