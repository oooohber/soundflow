package com.soundflow.remote.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonClassDiscriminator
import kotlinx.serialization.ExperimentalSerializationApi
import java.net.URI

@Serializable
enum class EqFilterType {
    Peak,
    LowShelf,
    HighShelf,
    HighPass,
    LowPass,
    Notch,
    BandPass,
    AllPass,
}

@Serializable
enum class SaturatorType {
    Tape,
    Tube,
    Transistor,
    HardClip,
}

@Serializable
data class EqBand(
    val enabled: Boolean = true,
    @SerialName("freq_hz") val freqHz: Float = 1000f,
    @SerialName("gain_db") val gainDb: Float = 0f,
    val q: Float = 1.0f,
    @SerialName("filter_type") val filterType: EqFilterType = EqFilterType.Peak,
    val color: String? = null,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
@JsonClassDiscriminator("type")
sealed class DspParams {
    @Serializable
    @SerialName("Gain")
    data class Gain(
        @SerialName("gain_db") val gainDb: Float = 0f,
        val pan: Float = 0f,
        val mono: Boolean = false,
    ) : DspParams()

    @Serializable
    @SerialName("NoiseSuppression")
    data class NoiseSuppression(
        val strength: Float = 0.85f,
        val mix: Float = 1.0f,
    ) : DspParams()

    @Serializable
    @SerialName("Gate")
    data class Gate(
        @SerialName("threshold_db") val thresholdDb: Float = -38f,
        @SerialName("attack_ms") val attackMs: Float = 8f,
        @SerialName("hold_ms") val holdMs: Float = 250f,
        @SerialName("release_ms") val releaseMs: Float = 220f,
        @SerialName("range_db") val rangeDb: Float = -80f,
        @SerialName("hysteresis_db") val hysteresisDb: Float = 2f,
        @SerialName("downward_expander") val downwardExpander: Boolean = false,
        @SerialName("sidechain_hp_hz") val sidechainHpHz: Float = 80f,
        @SerialName("sidechain_lp_hz") val sidechainLpHz: Float = 16000f,
        @SerialName("sidechain_source_id") val sidechainSourceId: String? = null,
    ) : DspParams()

    @Serializable
    @SerialName("Compressor")
    data class Compressor(
        @SerialName("threshold_db") val thresholdDb: Float = -20f,
        val ratio: Float = 3.5f,
        @SerialName("attack_ms") val attackMs: Float = 10f,
        @SerialName("release_ms") val releaseMs: Float = 120f,
        @SerialName("knee_db") val kneeDb: Float = 6f,
        @SerialName("makeup_db") val makeupDb: Float = 2f,
        @SerialName("auto_makeup") val autoMakeup: Boolean = false,
        @SerialName("sidechain_hp_hz") val sidechainHpHz: Float = 20f,
        @SerialName("sidechain_lp_hz") val sidechainLpHz: Float = 20000f,
        @SerialName("sidechain_source_id") val sidechainSourceId: String? = null,
    ) : DspParams()

    @Serializable
    @SerialName("Limiter")
    data class Limiter(
        @SerialName("ceiling_db") val ceilingDb: Float = -1f,
        @SerialName("release_ms") val releaseMs: Float = 60f,
    ) : DspParams()

    @Serializable
    @SerialName("DeEsser")
    data class DeEsser(
        @SerialName("freq_hz") val freqHz: Float = 6500f,
        @SerialName("threshold_db") val thresholdDb: Float = -24f,
        @SerialName("range_db") val rangeDb: Float = -12f,
    ) : DspParams()

    @Serializable
    @SerialName("Eq")
    data class Eq(
        @SerialName("hpf_enabled") val hpfEnabled: Boolean = false,
        @SerialName("hpf_hz") val hpfHz: Float = 85f,
        val bands: List<EqBand> = defaultEqBands(),
    ) : DspParams()

    @Serializable
    @SerialName("Saturator")
    data class Saturator(
        @SerialName("drive_db") val driveDb: Float = 8f,
        val warmth: Float = 0.35f,
        @SerialName("tone_hz") val toneHz: Float = 16000f,
        val mix: Float = 0.65f,
        @SerialName("output_db") val outputDb: Float = 0f,
        @SerialName("sat_type") val satType: SaturatorType = SaturatorType.Transistor,
        val bias: Float = 0f,
        val oversampling: Boolean = false,
    ) : DspParams()

    @Serializable
    @SerialName("Reverb")
    data class Reverb(
        @SerialName("room_size") val roomSize: Float = 0.45f,
        val damping: Float = 0.40f,
        @SerialName("pre_delay_ms") val preDelayMs: Float = 15f,
        val width: Float = 0.85f,
        @SerialName("low_cut_hz") val lowCutHz: Float = 120f,
        val mix: Float = 0.25f,
    ) : DspParams()

    companion object {
        fun defaultEqBands(): List<EqBand> = listOf(
            EqBand(true, 85f, 0f, 0.71f, EqFilterType.HighPass, "#3B82F6"),
            EqBand(true, 240f, -2.0f, 1.1f, EqFilterType.Peak, "#A855F7"),
            EqBand(true, 1000f, 0f, 1.0f, EqFilterType.Peak, "#C084FC"),
            EqBand(true, 7500f, 2.5f, 0.8f, EqFilterType.HighShelf, "#EF4444"),
        )

        fun defaultFor(kind: String): DspParams = when (kind) {
            "Gain" -> Gain()
            "NoiseSuppression" -> NoiseSuppression()
            "Gate" -> Gate()
            "Compressor" -> Compressor()
            "Limiter" -> Limiter()
            "DeEsser" -> DeEsser()
            "Eq" -> Eq()
            "Saturator" -> Saturator()
            "Reverb" -> Reverb()
            else -> Gain()
        }
    }
}

@Serializable
data class DspNodeConfig(
    val id: String,
    val kind: String,
    val bypassed: Boolean = false,
    val params: DspParams? = null,
) {
    fun resolvedParams(): DspParams = params ?: DspParams.defaultFor(kind)
}

@Serializable
data class AppMixEntry(
    @SerialName("gain_db") val gainDb: Float = 0f,
    val muted: Boolean = false,
)

@Serializable
data class AudioAppInfo(
    val pid: Int = 0,
    @SerialName("process_name") val processName: String = "",
    @SerialName("display_name") val displayName: String = "",
    @SerialName("is_playing") val isPlaying: Boolean = false,
    @SerialName("device_name") val deviceName: String = "",
    @SerialName("is_open") val isOpen: Boolean = true,
    @SerialName("routed_device_id") val routedDeviceId: String? = null,
    @SerialName("routed_device_name") val routedDeviceName: String? = null,
    val volume: Float = 1f,
    val muted: Boolean = false,
    @SerialName("peak_db") val peakDb: Float = -60f,
)

@Serializable
data class InputSource(
    val kind: String = "None",
    @SerialName("device_id") val deviceId: String? = null,
    @SerialName("device_name") val deviceName: String? = null,
    val pid: Int? = null,
    @SerialName("process_name") val processName: String? = null,
    @SerialName("display_name") val displayName: String? = null,
) {
    fun displayLabel(): String = when (kind) {
        "Soundboard" -> "Soundboard (SFX)"
        "HardwareMic" -> deviceName?.takeIf { it.isNotBlank() } ?: "Hardware Mic"
        "SystemLoopback" -> deviceName?.takeIf { it.isNotBlank() } ?: "Loopback"
        "AppProcess" -> displayName?.takeIf { it.isNotBlank() }
            ?: processName?.takeIf { it.isNotBlank() }
            ?: "App"
        else -> "Sem fonte"
    }
}

@Serializable
data class SfxClip(
    val id: String,
    val name: String,
    @SerialName("file_path") val filePath: String = "",
    @SerialName("volume_db") val volumeDb: Float = 0f,
    @SerialName("color_key") val colorKey: String? = null,
    @SerialName("duration_ms") val durationMs: Long = 0L,
)

@Serializable
data class ChannelStripConfig(
    val id: String,
    val name: String,
    val source: InputSource = InputSource(),
    @SerialName("volume_db") val volumeDb: Float,
    val muted: Boolean,
    val solo: Boolean,
    @SerialName("fx_enabled") val fxEnabled: Boolean,
    @SerialName("hw_routes") val hwRoutes: List<String> = emptyList(),
    @SerialName("bus_routes") val busRoutes: List<String> = emptyList(),
    @SerialName("route_gains") val routeGains: Map<String, Float> = emptyMap(),
    @SerialName("app_mix") val appMix: Map<String, AppMixEntry> = emptyMap(),
    @SerialName("dsp_chain") val dspChain: List<DspNodeConfig> = emptyList(),
    @SerialName("active_persona") val activePersona: String? = null,
)

@Serializable
data class HwOutputConfig(
    val id: String,
    val name: String,
    @SerialName("device_id") val deviceId: String? = null,
    @SerialName("device_name") val deviceName: String = "",
    @SerialName("volume_db") val volumeDb: Float,
    val muted: Boolean,
)

@Serializable
data class BusConfig(
    val id: String,
    val name: String,
    @SerialName("device_id") val deviceId: String? = null,
    @SerialName("device_name") val deviceName: String = "",
    @SerialName("volume_db") val volumeDb: Float,
    val muted: Boolean,
)

@Serializable
data class PersonaPreset(
    val id: String,
    val name: String,
    val category: String,
)

@Serializable
data class MixerConfig(
    val inputs: List<ChannelStripConfig> = emptyList(),
    @SerialName("hw_outputs") val hwOutputs: List<HwOutputConfig> = emptyList(),
    val buses: List<BusConfig> = emptyList(),
    val personas: List<PersonaPreset> = emptyList(),
    @SerialName("sfx_clips") val sfxClips: List<SfxClip> = emptyList(),
)

@Serializable
data class MediaState(
    val available: Boolean = false,
    @SerialName("source_app") val sourceApp: String = "",
    @SerialName("source_label") val sourceLabel: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    @SerialName("is_playing") val isPlaying: Boolean = false,
    @SerialName("thumbnail_b64") val thumbnailB64: String? = null,
    @SerialName("position_ms") val positionMs: Long = 0L,
    @SerialName("duration_ms") val durationMs: Long = 0L,
    @SerialName("position_updated_at_ms") val positionUpdatedAtMs: Long = 0L,
)

@Serializable
data class LyricsLine(
    @SerialName("time_ms") val timeMs: Long? = null,
    val text: String = "",
    val translation: String? = null,
)

@Serializable
data class LyricsPayload(
    @SerialName("track_key") val trackKey: String = "",
    val title: String = "",
    val artist: String = "",
    val synced: Boolean = false,
    val instrumental: Boolean = false,
    val provider: String = "",
    @SerialName("target_lang") val targetLang: String? = null,
    val lines: List<LyricsLine> = emptyList(),
    val error: String? = null,
)

@Serializable
data class ChannelMeter(
    @SerialName("peak_l_db") val peakLDb: Float = -60f,
    @SerialName("peak_r_db") val peakRDb: Float = -60f,
    @SerialName("dsp_gr_db") val dspGrDb: Map<String, Float> = emptyMap(),
    @SerialName("gate_open") val gateOpen: Boolean = true,
    @SerialName("pre_spectrum") val preSpectrum: List<Float> = emptyList(),
    @SerialName("post_spectrum") val postSpectrum: List<Float> = emptyList(),
    @SerialName("lufs_momentary") val lufsMomentary: Float = -140f,
)

@Serializable
data class StereoMeter(
    @SerialName("peak_l_db") val peakLDb: Float = -60f,
    @SerialName("peak_r_db") val peakRDb: Float = -60f,
)

@Serializable
data class MeterFrame(
    val inputs: Map<String, ChannelMeter> = emptyMap(),
    @SerialName("hw_outputs") val hwOutputs: Map<String, StereoMeter> = emptyMap(),
    val buses: Map<String, StereoMeter> = emptyMap(),
    @SerialName("engine_latency_ms") val engineLatencyMs: Float = 0f,
    @SerialName("sample_rate") val sampleRate: Int = 48000,
    val online: Boolean = false,
)

@Serializable
data class DiscoveredHost(
    val name: String,
    val ip: String,
    val port: Int,
)

@Serializable
data class DeckMacroStep(
    val actionType: String,
    val targetId: String = "",
    val targetKind: String = "hw",
    val secondaryId: String = "",
    val valueDb: Float = 0f,
)

@Serializable
data class DeckButton(
    val id: String,
    val label: String,
    val colorKey: String = "mint",
    val iconKey: String = "bolt",
    val actionType: String = "TOGGLE_INPUT_MUTE",
    val targetId: String = "",
    val targetKind: String = "hw",
    val secondaryId: String = "",
    val valueDb: Float = 0f,
    val macroSteps: List<DeckMacroStep> = emptyList(),
    val pinnedToWidget: Boolean = false,
)

@Serializable
data class DeckPage(
    val id: String,
    val name: String,
    val buttons: List<DeckButton> = emptyList(),
)

@Serializable
data class RemoteThemePalette(
    val bg: String = "#0B0D11",
    val panel: String = "#0F1217",
    val surface: String = "#14181F",
    val elevated: String = "#1B212B",
    val input: String = "#080A0D",
    val border: String = "#212834",
    @SerialName("border_strong") val borderStrong: String = "#313B4C",
    val text: String = "#E8EDF4",
    @SerialName("text_muted") val textMuted: String = "#8C96A6",
    @SerialName("text_dim") val textDim: String = "#5D6777",
    val accent: String = "#2DD4A0",
    @SerialName("accent_fg") val accentFg: String = "#070A0D",
    val secondary: String = "#4FA8D8",
    @SerialName("secondary_fg") val secondaryFg: String = "#070A0D",
    val tertiary: String = "#9089E8",
    @SerialName("tertiary_fg") val tertiaryFg: String = "#070A0D",
    val ok: String = "#34D399",
    val warn: String = "#F0A83C",
    val danger: String = "#E8535B",
)

data class PairingParams(
    val ip: String,
    val port: Int,
    val token: String,
    val name: String = "SoundFlow-PC",
)

object PairingUriParser {
    fun parse(raw: String): PairingParams? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("soundflow://", ignoreCase = true)) return null
        return try {
            val uri = URI(trimmed)
            val host = uri.host ?: return null
            val port = if (uri.port > 0) uri.port else 9753
            val params = (uri.rawQuery ?: "")
                .split("&")
                .mapNotNull { kv ->
                    val idx = kv.indexOf('=')
                    if (idx > 0) kv.substring(0, idx) to kv.substring(idx + 1) else null
                }
                .toMap()
            val token = params["token"] ?: return null
            val name = params["name"] ?: "SoundFlow-PC"
            PairingParams(ip = host, port = port, token = token, name = name)
        } catch (_: Exception) {
            null
        }
    }
}
