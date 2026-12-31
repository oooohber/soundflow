use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use uuid::Uuid;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AudioDeviceInfo {
    pub id: String,
    pub name: String,
    pub kind: String, // "render" | "capture"
    pub is_default: bool,
}

fn default_session_volume() -> f32 {
    1.0
}

fn default_peak_db() -> f32 {
    -60.0
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AudioAppInfo {
    pub pid: u32,
    pub process_name: String,
    pub display_name: String,
    #[serde(default)]
    pub is_playing: bool,
    #[serde(default)]
    pub device_name: String,
    #[serde(default)]
    pub is_open: bool,
    #[serde(default)]
    pub routed_device_id: Option<String>,
    #[serde(default)]
    pub routed_device_name: Option<String>,
    #[serde(default)]
    pub registry_key: Option<String>,
    #[serde(default = "default_session_volume")]
    pub volume: f32,
    #[serde(default)]
    pub muted: bool,
    #[serde(default = "default_peak_db")]
    pub peak_db: f32,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct AppMixEntry {
    #[serde(default)]
    pub gain_db: f32,
    #[serde(default)]
    pub muted: bool,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq, Default)]
pub enum SaturatorType {
    Tape,
    #[default]
    Tube,
    Transistor,
    HardClip,
}

fn default_sc_hp() -> f32 {
    20.0
}

fn default_sc_lp() -> f32 {
    20000.0
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(tag = "kind")]
pub enum InputSource {
    None,
    HardwareMic {
        device_id: String,
        device_name: String,
    },
    AppProcess {
        pid: u32,
        process_name: String,
        display_name: String,
    },
    SystemLoopback {
        device_id: String,
        device_name: String,
    },
    Soundboard,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct SfxClip {
    pub id: String,
    pub name: String,
    pub file_path: String,
    #[serde(default)]
    pub volume_db: f32,
    #[serde(default)]
    pub color_key: Option<String>,
    #[serde(default)]
    pub duration_ms: u64,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
pub enum DspNodeKind {
    Gain,
    NoiseSuppression,
    Gate,
    Compressor,
    Limiter,
    DeEsser,
    Eq,
    Saturator,
    Reverb,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct OutputDeviceRef {
    pub device_id: String,
    pub device_name: String,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq, Default)]
pub enum EqFilterType {
    #[default]
    Peak,
    LowShelf,
    HighShelf,
    HighPass,
    LowPass,
    Notch,
    BandPass,
    AllPass,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct EqBand {
    pub enabled: bool,
    pub freq_hz: f32,
    pub gain_db: f32,
    pub q: f32,
    #[serde(default)]
    pub filter_type: EqFilterType,
    #[serde(default)]
    pub color: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(tag = "type")]
pub enum DspParams {
    Gain {
        gain_db: f32,
        pan: f32,
        mono: bool,
    },
    NoiseSuppression {
        strength: f32,
        mix: f32,
    },
    Gate {
        threshold_db: f32,
        attack_ms: f32,
        hold_ms: f32,
        release_ms: f32,
        range_db: f32,
        hysteresis_db: f32,
        downward_expander: bool,
        sidechain_hp_hz: f32,
        sidechain_lp_hz: f32,
        #[serde(default)]
        sidechain_source_id: Option<String>,
    },
    Compressor {
        threshold_db: f32,
        ratio: f32,
        attack_ms: f32,
        release_ms: f32,
        knee_db: f32,
        makeup_db: f32,
        auto_makeup: bool,
        #[serde(default = "default_sc_hp")]
        sidechain_hp_hz: f32,
        #[serde(default = "default_sc_lp")]
        sidechain_lp_hz: f32,
        #[serde(default)]
        sidechain_source_id: Option<String>,
    },
    Limiter {
        ceiling_db: f32,
        release_ms: f32,
    },
    DeEsser {
        freq_hz: f32,
        threshold_db: f32,
        range_db: f32,
    },
    Eq {
        hpf_enabled: bool,
        hpf_hz: f32,
        bands: Vec<EqBand>,
    },
    Saturator {
        drive_db: f32,
        warmth: f32,
        tone_hz: f32,
        mix: f32,
        output_db: f32,
        #[serde(default)]
        sat_type: SaturatorType,
        #[serde(default)]
        bias: f32,
        #[serde(default)]
        oversampling: bool,
    },
    Reverb {
        room_size: f32,
        damping: f32,
        pre_delay_ms: f32,
        width: f32,
        low_cut_hz: f32,
        mix: f32,
    },
}

impl DspParams {
    pub fn default_for(kind: DspNodeKind) -> Self {
        match kind {
            DspNodeKind::Gain => DspParams::Gain {
                gain_db: 0.0,
                pan: 0.0,
                mono: false,
            },
            DspNodeKind::NoiseSuppression => DspParams::NoiseSuppression {
                strength: 0.85,
                mix: 1.0,
            },
            DspNodeKind::Gate => DspParams::Gate {
                threshold_db: -38.0,
                attack_ms: 8.0,
                hold_ms: 250.0,
                release_ms: 220.0,
                range_db: -80.0,
                hysteresis_db: 2.0,
                downward_expander: false,
                sidechain_hp_hz: 80.0,
                sidechain_lp_hz: 16000.0,
                sidechain_source_id: None,
            },
            DspNodeKind::Compressor => DspParams::Compressor {
                threshold_db: -20.0,
                ratio: 3.5,
                attack_ms: 10.0,
                release_ms: 120.0,
                knee_db: 6.0,
                makeup_db: 2.0,
                auto_makeup: false,
                sidechain_hp_hz: 20.0,
                sidechain_lp_hz: 20000.0,
                sidechain_source_id: None,
            },
            DspNodeKind::Limiter => DspParams::Limiter {
                ceiling_db: -1.0,
                release_ms: 60.0,
            },
            DspNodeKind::DeEsser => DspParams::DeEsser {
                freq_hz: 6500.0,
                threshold_db: -24.0,
                range_db: -12.0,
            },
            DspNodeKind::Eq => DspParams::Eq {
                hpf_enabled: false,
                hpf_hz: 85.0,
                bands: vec![
                    EqBand {
                        enabled: true,
                        freq_hz: 85.0,
                        gain_db: 0.0,
                        q: 0.71,
                        filter_type: EqFilterType::HighPass,
                        color: Some("#3B82F6".to_string()),
                    },
                    EqBand {
                        enabled: true,
                        freq_hz: 240.0,
                        gain_db: -2.0,
                        q: 1.1,
                        filter_type: EqFilterType::Peak,
                        color: Some("#A855F7".to_string()),
                    },
                    EqBand {
                        enabled: true,
                        freq_hz: 1000.0,
                        gain_db: 0.0,
                        q: 1.0,
                        filter_type: EqFilterType::Peak,
                        color: Some("#C084FC".to_string()),
                    },
                    EqBand {
                        enabled: true,
                        freq_hz: 7500.0,
                        gain_db: 2.5,
                        q: 0.8,
                        filter_type: EqFilterType::HighShelf,
                        color: Some("#EF4444".to_string()),
                    },
                ],
            },
            DspNodeKind::Saturator => DspParams::Saturator {
                drive_db: 8.0,
                warmth: 0.35,
                tone_hz: 16000.0,
                mix: 0.65,
                output_db: 0.0,
                sat_type: SaturatorType::Transistor,
                bias: 0.0,
                oversampling: false,
            },
            DspNodeKind::Reverb => DspParams::Reverb {
                room_size: 0.45,
                damping: 0.40,
                pre_delay_ms: 15.0,
                width: 0.85,
                low_cut_hz: 120.0,
                mix: 0.25,
            },
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DspNodeConfig {
    pub id: String,
    pub kind: DspNodeKind,
    pub bypassed: bool,
    pub params: DspParams,
}

impl DspNodeConfig {
    pub fn new(kind: DspNodeKind) -> Self {
        Self {
            id: Uuid::new_v4().to_string(),
            kind,
            bypassed: false,
            params: DspParams::default_for(kind),
        }
    }
}

fn default_true() -> bool {
    true
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "snake_case")]
pub enum LatencyProfile {
    UltraLow,
    #[default]
    Balanced,
    Stable,
}

impl LatencyProfile {
    pub fn iaudioclient3_target_frames(&self) -> u32 {
        match self {
            LatencyProfile::UltraLow => 128,
            LatencyProfile::Balanced => 240,
            LatencyProfile::Stable => 480,
        }
    }

    pub fn fallback_buffer_hns(&self) -> i64 {
        match self {
            LatencyProfile::UltraLow => 100_000,
            LatencyProfile::Balanced => 150_000,
            LatencyProfile::Stable => 200_000,
        }
    }

    pub fn capture_prime_samples(&self, block_frames: usize) -> usize {
        match self {
            LatencyProfile::UltraLow => block_frames * 2,
            LatencyProfile::Balanced => block_frames * 3,
            LatencyProfile::Stable => block_frames * 4,
        }
    }

    pub fn render_drift_limits(&self) -> (usize, usize) {
        match self {
            LatencyProfile::UltraLow => (3840, 960),
            LatencyProfile::Balanced => (4800, 1440),
            LatencyProfile::Stable => (5760, 1920),
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AudioHealthItem {
    pub id: String,
    pub label: String,
    pub status: String, // "ok" | "warn"
    pub current: String,
    pub expected: String,
    pub detail: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AudioHealthReport {
    pub all_ok: bool,
    pub issues_count: usize,
    pub items: Vec<AudioHealthItem>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ChannelStripConfig {
    pub id: String,
    pub name: String,
    pub source: InputSource,
    #[serde(default)]
    pub extra_sources: Vec<InputSource>,
    #[serde(default)]
    pub app_mix: HashMap<String, AppMixEntry>,
    #[serde(default)]
    pub route_gains: HashMap<String, f32>,
    pub volume_db: f32,
    pub muted: bool,
    pub solo: bool,
    pub fx_enabled: bool,
    pub hw_routes: Vec<String>,
    pub bus_routes: Vec<String>,
    pub dsp_chain: Vec<DspNodeConfig>,
    pub active_persona: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct HwOutputConfig {
    pub id: String,
    pub name: String,
    pub device_id: Option<String>,
    pub device_name: String,
    #[serde(default)]
    pub extra_devices: Vec<OutputDeviceRef>,
    pub volume_db: f32,
    pub muted: bool,
    pub exclusive_mode: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BusConfig {
    pub id: String,
    pub name: String,
    pub device_id: Option<String>,
    pub device_name: String,
    pub volume_db: f32,
    pub muted: bool,
    #[serde(default)]
    pub target_lufs: Option<f32>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PersonaPreset {
    pub id: String,
    pub name: String,
    pub category: String,
    pub dsp_chain: Vec<DspNodeConfig>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct UserMixerPreset {
    pub id: String,
    pub name: String,
    pub inputs: Vec<ChannelStripConfig>,
    pub hw_outputs: Vec<HwOutputConfig>,
    pub buses: Vec<BusConfig>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct LassoRule {
    pub process_name: String,
    pub display_name: String,
    pub channel_id: String,
    #[serde(default)]
    pub registry_key: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct GlobalHotkey {
    pub id: String,
    pub label: String,
    pub modifiers: u32, // MOD_ALT=1, MOD_CONTROL=2, MOD_SHIFT=4, MOD_WIN=8
    pub vk_code: u32,
    pub key_display: String,
    pub enabled: bool,
    pub action_type: String, // "TOGGLE_INPUT_MUTE" | "TOGGLE_INPUT_FX" | "TOGGLE_OUTPUT_MUTE" | "ADJUST_INPUT_VOLUME" | "MEDIA" | "APPLY_USER_PRESET"
    #[serde(default)]
    pub target_id: String,
    #[serde(default)]
    pub target_kind: String, // "hw" | "bus"
    #[serde(default)]
    pub secondary_id: String,
    #[serde(default)]
    pub value_db: f32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct UpdateCheckResult {
    pub current_version: String,
    pub latest_version: String,
    pub update_available: bool,
    pub notes: String,
    pub download_url: String,
    pub sha256: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MixerConfig {
    pub inputs: Vec<ChannelStripConfig>,
    pub hw_outputs: Vec<HwOutputConfig>,
    pub buses: Vec<BusConfig>,
    pub personas: Vec<PersonaPreset>,
    #[serde(default)]
    pub user_presets: Vec<UserMixerPreset>,
    #[serde(default)]
    pub active_user_preset: Option<String>,
    #[serde(default)]
    pub lasso_rules: Vec<LassoRule>,
    #[serde(default)]
    pub silent_sink_device_id: Option<String>,
    #[serde(default = "default_true")]
    pub hide_third_party_audio_devices: bool,
    #[serde(default = "default_true")]
    pub minimize_to_tray: bool,
    #[serde(default)]
    pub start_minimized: bool,
    #[serde(default)]
    pub latency_profile: LatencyProfile,
    #[serde(default)]
    pub hotkeys: Vec<GlobalHotkey>,
    #[serde(default)]
    pub onboarding_completed: bool,
    #[serde(default)]
    pub update_server_url: Option<String>,
    #[serde(default)]
    pub sfx_clips: Vec<SfxClip>,
    pub remote_port: u16,
    pub remote_token: String,
}

impl Default for MixerConfig {
    fn default() -> Self {
        let token = Uuid::new_v4().simple().to_string().to_uppercase();
        Self {
            inputs: vec![
                ChannelStripConfig {
                    id: "in-1".to_string(),
                    name: "MIC".to_string(),
                    source: InputSource::None,
                    extra_sources: vec![],
                    app_mix: HashMap::new(),
                    route_gains: HashMap::new(),
                    volume_db: 0.0,
                    muted: false,
                    solo: false,
                    fx_enabled: true,
                    hw_routes: vec![],
                    bus_routes: vec!["bus-1".to_string()],
                    dsp_chain: vec![
                        DspNodeConfig::new(DspNodeKind::NoiseSuppression),
                        DspNodeConfig::new(DspNodeKind::Gate),
                        DspNodeConfig::new(DspNodeKind::Eq),
                        DspNodeConfig::new(DspNodeKind::Compressor),
                        DspNodeConfig::new(DspNodeKind::Limiter),
                    ],
                    active_persona: Some("mic-gaming".to_string()),
                },
                ChannelStripConfig {
                    id: "in-2".to_string(),
                    name: "BROWSER".to_string(),
                    source: InputSource::None,
                    extra_sources: vec![],
                    app_mix: HashMap::new(),
                    route_gains: HashMap::new(),
                    volume_db: -6.0,
                    muted: false,
                    solo: false,
                    fx_enabled: true,
                    hw_routes: vec!["hw-1".to_string()],
                    bus_routes: vec![],
                    dsp_chain: vec![],
                    active_persona: None,
                },
                ChannelStripConfig {
                    id: "in-3".to_string(),
                    name: "GAME".to_string(),
                    source: InputSource::None,
                    extra_sources: vec![],
                    app_mix: HashMap::new(),
                    route_gains: HashMap::new(),
                    volume_db: 0.0,
                    muted: false,
                    solo: false,
                    fx_enabled: false,
                    hw_routes: vec!["hw-1".to_string()],
                    bus_routes: vec![],
                    dsp_chain: vec![],
                    active_persona: None,
                },
                ChannelStripConfig {
                    id: "in-4".to_string(),
                    name: "DISCORD".to_string(),
                    source: InputSource::None,
                    extra_sources: vec![],
                    app_mix: HashMap::new(),
                    route_gains: HashMap::new(),
                    volume_db: 0.0,
                    muted: false,
                    solo: false,
                    fx_enabled: false,
                    hw_routes: vec!["hw-1".to_string()],
                    bus_routes: vec![],
                    dsp_chain: vec![],
                    active_persona: None,
                },
                ChannelStripConfig {
                    id: "in-5".to_string(),
                    name: "DESKTOP".to_string(),
                    source: InputSource::None,
                    extra_sources: vec![],
                    app_mix: HashMap::new(),
                    route_gains: HashMap::new(),
                    volume_db: 0.0,
                    muted: false,
                    solo: false,
                    fx_enabled: false,
                    hw_routes: vec!["hw-1".to_string()],
                    bus_routes: vec![],
                    dsp_chain: vec![],
                    active_persona: None,
                },
            ],
            hw_outputs: vec![
                HwOutputConfig {
                    id: "hw-1".to_string(),
                    name: "FONES".to_string(),
                    device_id: None,
                    device_name: "Select output...".to_string(),
                    extra_devices: vec![],
                    volume_db: 0.0,
                    muted: false,
                    exclusive_mode: false,
                },
                HwOutputConfig {
                    id: "hw-2".to_string(),
                    name: "CAIXA SOM".to_string(),
                    device_id: None,
                    device_name: "Select output...".to_string(),
                    extra_devices: vec![],
                    volume_db: -4.0,
                    muted: false,
                    exclusive_mode: false,
                },
            ],
            buses: vec![
                BusConfig {
                    id: "bus-1".to_string(),
                    name: "BUS 1".to_string(),
                    device_id: None,
                    device_name: "Select virtual bus...".to_string(),
                    volume_db: 0.0,
                    muted: false,
                    target_lufs: None,
                },
                BusConfig {
                    id: "bus-2".to_string(),
                    name: "BUS 2".to_string(),
                    device_id: None,
                    device_name: "Select virtual bus...".to_string(),
                    volume_db: 0.0,
                    muted: false,
                    target_lufs: None,
                },
                BusConfig {
                    id: "bus-3".to_string(),
                    name: "BUS 3".to_string(),
                    device_id: None,
                    device_name: "Select virtual bus...".to_string(),
                    volume_db: 0.0,
                    muted: false,
                    target_lufs: None,
                },
            ],
            personas: default_personas(),
            user_presets: Vec::new(),
            active_user_preset: None,
            lasso_rules: Vec::new(),
            silent_sink_device_id: None,
            hide_third_party_audio_devices: true,
            minimize_to_tray: true,
            start_minimized: false,
            latency_profile: LatencyProfile::Balanced,
            hotkeys: Vec::new(),
            onboarding_completed: false,
            update_server_url: None,
            sfx_clips: Vec::new(),
            remote_port: 9753,
            remote_token: token,
        }
    }
}

pub fn default_personas() -> Vec<PersonaPreset> {
    vec![
        PersonaPreset {
            id: "mic-gaming".to_string(),
            name: "Gaming Clean".to_string(),
            category: "Voice".to_string(),
            dsp_chain: vec![
                DspNodeConfig::new(DspNodeKind::NoiseSuppression),
                DspNodeConfig::new(DspNodeKind::Gate),
                DspNodeConfig::new(DspNodeKind::Eq),
                DspNodeConfig::new(DspNodeKind::Compressor),
                DspNodeConfig::new(DspNodeKind::Limiter),
            ],
        },
        PersonaPreset {
            id: "mic-broadcast".to_string(),
            name: "Broadcast Studio".to_string(),
            category: "Voice".to_string(),
            dsp_chain: vec![
                DspNodeConfig::new(DspNodeKind::NoiseSuppression),
                DspNodeConfig::new(DspNodeKind::Gate),
                DspNodeConfig::new(DspNodeKind::Saturator),
                DspNodeConfig::new(DspNodeKind::Eq),
                DspNodeConfig::new(DspNodeKind::DeEsser),
                DspNodeConfig::new(DspNodeKind::Compressor),
                DspNodeConfig::new(DspNodeKind::Limiter),
            ],
        },
        PersonaPreset {
            id: "music-warmth".to_string(),
            name: "Music Warmth".to_string(),
            category: "Media".to_string(),
            dsp_chain: vec![
                DspNodeConfig::new(DspNodeKind::Saturator),
                DspNodeConfig::new(DspNodeKind::Eq),
                DspNodeConfig::new(DspNodeKind::Limiter),
            ],
        },
        PersonaPreset {
            id: "raw-clean".to_string(),
            name: "Raw / Bypass".to_string(),
            category: "Utility".to_string(),
            dsp_chain: vec![],
        },
    ]
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct MediaState {
    pub available: bool,
    pub source_app: String,
    #[serde(default)]
    pub source_label: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub is_playing: bool,
    pub thumbnail_b64: Option<String>,
    #[serde(default)]
    pub position_ms: u64,
    #[serde(default)]
    pub duration_ms: u64,
    #[serde(default)]
    pub position_updated_at_ms: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct LyricsLine {
    pub time_ms: Option<u64>,
    pub text: String,
    #[serde(default)]
    pub translation: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct LyricsPayload {
    pub track_key: String,
    pub title: String,
    pub artist: String,
    pub synced: bool,
    pub instrumental: bool,
    pub provider: String,
    pub target_lang: Option<String>,
    pub lines: Vec<LyricsLine>,
    pub error: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ChannelMeter {
    pub peak_l_db: f32,
    pub peak_r_db: f32,
    pub rms_l_db: f32,
    pub rms_r_db: f32,
    pub dsp_gr_db: HashMap<String, f32>,
    pub gate_open: bool,
    #[serde(default)]
    pub pre_spectrum: Vec<f32>,
    #[serde(default)]
    pub post_spectrum: Vec<f32>,
    #[serde(default)]
    pub lufs_momentary: f32,
}

impl Default for ChannelMeter {
    fn default() -> Self {
        Self {
            peak_l_db: -60.0,
            peak_r_db: -60.0,
            rms_l_db: -60.0,
            rms_r_db: -60.0,
            dsp_gr_db: HashMap::new(),
            gate_open: true,
            pre_spectrum: Vec::new(),
            post_spectrum: Vec::new(),
            lufs_momentary: -140.0,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct StereoMeter {
    pub peak_l_db: f32,
    pub peak_r_db: f32,
    pub rms_l_db: f32,
    pub rms_r_db: f32,
}

impl Default for StereoMeter {
    fn default() -> Self {
        Self {
            peak_l_db: -60.0,
            peak_r_db: -60.0,
            rms_l_db: -60.0,
            rms_r_db: -60.0,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct BusStatsSnapshot {
    pub momentary_lufs: f32,
    pub peak_db: Option<f32>,
    pub last_10m_lufs: Option<f32>,
    pub session_lufs: Option<f32>,
    pub session_secs: u64,
    pub drift_db: Option<f32>,
    pub history_5m: Vec<f32>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct DeviceLatencyEntry {
    pub id: String,
    pub name: String,
    pub device_name: String,
    pub engine_ms: f32,
    pub output_ms: f32,
    pub total_ms: f32,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct LatencyBreakdown {
    pub engine_ms: f32,
    pub hw_output_ms: f32,
    pub hw_total_ms: f32,
    pub hw_devices: Vec<DeviceLatencyEntry>,
    pub bus_output_ms: f32,
    pub bus_total_ms: f32,
    pub bus_devices: Vec<DeviceLatencyEntry>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct MeterFrame {
    pub inputs: HashMap<String, ChannelMeter>,
    pub hw_outputs: HashMap<String, StereoMeter>,
    pub buses: HashMap<String, StereoMeter>,
    pub engine_latency_ms: f32,
    #[serde(default)]
    pub bus_latency_ms: f32,
    pub sample_rate: u32,
    pub online: bool,
    #[serde(default)]
    pub bus_stats: HashMap<String, BusStatsSnapshot>,
    #[serde(default)]
    pub latency: LatencyBreakdown,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RemoteInfo {
    pub ip: String,
    pub port: u16,
    pub token: String,
    pub host_name: String,
    pub pairing_uri: String,
    pub connected_clients: usize,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct UiThemeSnapshot {
    pub bg: String,
    pub panel: String,
    pub surface: String,
    pub elevated: String,
    pub input: String,
    pub border: String,
    pub border_strong: String,
    pub text: String,
    pub text_muted: String,
    pub text_dim: String,
    pub accent: String,
    pub accent_fg: String,
    pub secondary: String,
    pub secondary_fg: String,
    pub tertiary: String,
    pub tertiary_fg: String,
    pub ok: String,
    pub warn: String,
    pub danger: String,
}

impl Default for UiThemeSnapshot {
    fn default() -> Self {
        Self {
            bg: "#0b0d11".to_string(),
            panel: "#0f1217".to_string(),
            surface: "#14181f".to_string(),
            elevated: "#1b212b".to_string(),
            input: "#080a0d".to_string(),
            border: "#212834".to_string(),
            border_strong: "#313b4c".to_string(),
            text: "#e8edf4".to_string(),
            text_muted: "#8c96a6".to_string(),
            text_dim: "#5d6777".to_string(),
            accent: "#2dd4a0".to_string(),
            accent_fg: "#070a0d".to_string(),
            secondary: "#4fa8d8".to_string(),
            secondary_fg: "#070a0d".to_string(),
            tertiary: "#9089e8".to_string(),
            tertiary_fg: "#070a0d".to_string(),
            ok: "#34d399".to_string(),
            warn: "#f0a83c".to_string(),
            danger: "#e8535b".to_string(),
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(tag = "op")]
pub enum RemoteClientCmd {
    Auth {
        #[serde(default)]
        token: Option<String>,
        #[serde(default)]
        proof: Option<String>,
    },
    SetChannelVolume { id: String, volume_db: f32 },
    ToggleChannelMute { id: String },
    ToggleChannelSolo { id: String },
    ToggleChannelFx { id: String },
    ToggleChannelRoute { channel_id: String, target_kind: String, target_id: String },
    SetChannelRouteGain {
        channel_id: String,
        target_id: String,
        gain_db: f32,
    },
    SetOutputVolume { target_kind: String, id: String, volume_db: f32 },
    ToggleOutputMute { target_kind: String, id: String },
    ToggleDspNodeBypass { channel_id: String, node_id: String },
    ApplyPersona { channel_id: String, persona_id: String },
    MediaCommand { action: String },
    SeekMedia { position_ms: u64 },
    RequestLyrics { target_lang: Option<String> },
    SetAppSessionVolume { process_name: String, volume: f32 },
    SetAppSessionMute { process_name: String, muted: bool },
    SetChannelAppMix {
        channel_id: String,
        process_name: String,
        gain_db: f32,
        muted: bool,
    },
    AddDspNode {
        channel_id: String,
        kind: DspNodeKind,
    },
    RemoveDspNode {
        channel_id: String,
        node_id: String,
    },
    ReorderDspNodes {
        channel_id: String,
        node_ids: Vec<String>,
    },
    UpdateDspNodeParams {
        channel_id: String,
        node_id: String,
        params: DspParams,
        #[serde(default)]
        commit: Option<bool>,
    },
    CopyDspChain {
        source_channel_id: String,
        target_channel_id: String,
        mode: String,
    },
    TriggerSfx {
        clip_id: String,
    },
    StopAllSfx,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(tag = "event")]
pub enum RemoteServerMsg {
    AuthRequired {
        #[serde(default, skip_serializing_if = "Option::is_none")]
        nonce: Option<String>,
    },
    AuthOk,
    AuthError { message: String },
    StateSync { config: MixerConfig },
    MeterUpdate { frame: MeterFrame },
    MediaUpdate { media: MediaState },
    LyricsUpdate { lyrics: LyricsPayload },
    ThemeSync { theme: UiThemeSnapshot },
    AppsUpdate { apps: Vec<AudioAppInfo> },
}

pub fn prune_orphaned_references(cfg: &mut MixerConfig) -> bool {
    use std::collections::HashSet;
    let valid_inputs: HashSet<String> = cfg.inputs.iter().map(|i| i.id.clone()).collect();
    let valid_hw: HashSet<String> = cfg.hw_outputs.iter().map(|o| o.id.clone()).collect();
    let valid_buses: HashSet<String> = cfg.buses.iter().map(|b| b.id.clone()).collect();

    let mut changed = false;
    let prev_lasso = cfg.lasso_rules.len();
    cfg.lasso_rules
        .retain(|r| valid_inputs.contains(&r.channel_id));
    if cfg.lasso_rules.len() != prev_lasso {
        changed = true;
    }
    for ch in &mut cfg.inputs {
        let self_id = ch.id.clone();
        let prev_hw = ch.hw_routes.len();
        ch.hw_routes.retain(|id| valid_hw.contains(id));
        if ch.hw_routes.len() != prev_hw {
            changed = true;
        }
        let prev_bus = ch.bus_routes.len();
        ch.bus_routes.retain(|id| valid_buses.contains(id));
        if ch.bus_routes.len() != prev_bus {
            changed = true;
        }
        let prev_gains = ch.route_gains.len();
        ch.route_gains
            .retain(|id, _| valid_hw.contains(id) || valid_buses.contains(id));
        if ch.route_gains.len() != prev_gains {
            changed = true;
        }
        for node in &mut ch.dsp_chain {
            match &mut node.params {
                DspParams::Gate {
                    sidechain_source_id,
                    ..
                }
                | DspParams::Compressor {
                    sidechain_source_id,
                    ..
                } => {
                    if let Some(ref sid) = sidechain_source_id {
                        if !valid_inputs.contains(sid) || sid == &self_id {
                            *sidechain_source_id = None;
                            changed = true;
                        }
                    }
                }
                _ => {}
            }
        }
    }
    changed
}

#[cfg(test)]
mod tests {
    use super::{prune_orphaned_references, DspNodeConfig, DspNodeKind, DspParams, MixerConfig};

    #[test]
    fn prune_orphaned_references_clears_dead_sidechain_and_routes() {
        let mut cfg = MixerConfig::default();
        let mut comp = DspNodeConfig::new(DspNodeKind::Compressor);
        if let DspParams::Compressor {
            ref mut sidechain_source_id,
            ..
        } = comp.params
        {
            *sidechain_source_id = Some("deleted-channel-id".to_string());
        }
        let mut self_gate = DspNodeConfig::new(DspNodeKind::Gate);
        if let DspParams::Gate {
            ref mut sidechain_source_id,
            ..
        } = self_gate.params
        {
            *sidechain_source_id = Some("in-2".to_string());
        }
        let mut valid_comp = DspNodeConfig::new(DspNodeKind::Compressor);
        if let DspParams::Compressor {
            ref mut sidechain_source_id,
            ..
        } = valid_comp.params
        {
            *sidechain_source_id = Some("in-1".to_string());
        }

        cfg.inputs[1].dsp_chain = vec![comp, self_gate, valid_comp];
        cfg.inputs[1].hw_routes.push("ghost-hw".to_string());
        cfg.inputs[1].bus_routes.push("ghost-bus".to_string());
        cfg.inputs[1].route_gains.insert("hw-1".to_string(), -3.0);
        cfg.inputs[1].route_gains.insert("ghost-hw".to_string(), -6.0);
        cfg.lasso_rules.push(crate::state::LassoRule {
            process_name: "dead-app.exe".to_string(),
            display_name: "Dead App".to_string(),
            channel_id: "deleted-channel-id".to_string(),
            registry_key: None,
        });
        cfg.lasso_rules.push(crate::state::LassoRule {
            process_name: "live-app.exe".to_string(),
            display_name: "Live App".to_string(),
            channel_id: "in-1".to_string(),
            registry_key: None,
        });

        assert!(prune_orphaned_references(&mut cfg));
        assert_eq!(cfg.lasso_rules.len(), 1);
        assert_eq!(cfg.lasso_rules[0].process_name, "live-app.exe");

        match &cfg.inputs[1].dsp_chain[0].params {
            DspParams::Compressor {
                sidechain_source_id,
                ..
            } => assert_eq!(*sidechain_source_id, None),
            _ => panic!("expected Compressor"),
        }
        match &cfg.inputs[1].dsp_chain[1].params {
            DspParams::Gate {
                sidechain_source_id,
                ..
            } => assert_eq!(*sidechain_source_id, None),
            _ => panic!("expected Gate"),
        }
        match &cfg.inputs[1].dsp_chain[2].params {
            DspParams::Compressor {
                sidechain_source_id,
                ..
            } => assert_eq!(*sidechain_source_id, Some("in-1".to_string())),
            _ => panic!("expected Compressor"),
        }
        assert!(!cfg.inputs[1].hw_routes.contains(&"ghost-hw".to_string()));
        assert!(!cfg.inputs[1].bus_routes.contains(&"ghost-bus".to_string()));
        assert_eq!(cfg.inputs[1].route_gains.get("hw-1"), Some(&-3.0));
        assert!(!cfg.inputs[1].route_gains.contains_key("ghost-hw"));

        // Second pass should be idempotent
        assert!(!prune_orphaned_references(&mut cfg));
    }
}
