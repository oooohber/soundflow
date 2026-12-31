export interface AudioDeviceInfo {
  id: string;
  name: string;
  kind: "render" | "capture";
  is_default: boolean;
}

export interface AudioAppInfo {
  pid: number;
  process_name: string;
  display_name: string;
  is_playing?: boolean;
  device_name?: string;
  is_open?: boolean;
  routed_device_id?: string | null;
  routed_device_name?: string | null;
  registry_key?: string | null;
  volume?: number;
  muted?: boolean;
  peak_db?: number;
}

export interface AppMixEntry {
  gain_db: number;
  muted: boolean;
}

export type SaturatorType = "Tape" | "Tube" | "Transistor" | "HardClip";

export type InputSource =
  | { kind: "None" }
  | { kind: "HardwareMic"; device_id: string; device_name: string }
  | { kind: "AppProcess"; pid: number; process_name: string; display_name: string }
  | { kind: "SystemLoopback"; device_id: string; device_name: string }
  | { kind: "Soundboard" };

export interface SfxClip {
  id: string;
  name: string;
  file_path: string;
  volume_db: number;
  color_key?: string | null;
  duration_ms: number;
}

export type DspNodeKind =
  | "Gain"
  | "NoiseSuppression"
  | "Gate"
  | "Compressor"
  | "Limiter"
  | "DeEsser"
  | "Eq"
  | "Saturator"
  | "Reverb";

export interface OutputDeviceRef {
  device_id: string;
  device_name: string;
}

export type EqFilterType =
  | "Peak"
  | "LowShelf"
  | "HighShelf"
  | "HighPass"
  | "LowPass"
  | "Notch"
  | "BandPass"
  | "AllPass";

export interface EqBand {
  enabled: boolean;
  freq_hz: number;
  gain_db: number;
  q: number;
  filter_type?: EqFilterType;
  color?: string | null;
}

export type DspParams =
  | { type: "Gain"; gain_db: number; pan: number; mono: boolean }
  | { type: "NoiseSuppression"; strength: number; mix: number }
  | {
      type: "Gate";
      threshold_db: number;
      attack_ms: number;
      hold_ms: number;
      release_ms: number;
      range_db: number;
      hysteresis_db: number;
      downward_expander: boolean;
      sidechain_hp_hz: number;
      sidechain_lp_hz: number;
      sidechain_source_id?: string | null;
    }
  | {
      type: "Compressor";
      threshold_db: number;
      ratio: number;
      attack_ms: number;
      release_ms: number;
      knee_db: number;
      makeup_db: number;
      auto_makeup: boolean;
      sidechain_hp_hz?: number;
      sidechain_lp_hz?: number;
      sidechain_source_id?: string | null;
    }
  | { type: "Limiter"; ceiling_db: number; release_ms: number }
  | { type: "DeEsser"; freq_hz: number; threshold_db: number; range_db: number }
  | { type: "Eq"; hpf_enabled: boolean; hpf_hz: number; bands: EqBand[] }
  | {
      type: "Saturator";
      drive_db: number;
      warmth: number;
      tone_hz: number;
      mix: number;
      output_db: number;
      sat_type?: SaturatorType;
      bias?: number;
      oversampling?: boolean;
    }
  | {
      type: "Reverb";
      room_size: number;
      damping: number;
      pre_delay_ms: number;
      width: number;
      low_cut_hz: number;
      mix: number;
    };

export interface DspNodeConfig {
  id: string;
  kind: DspNodeKind;
  bypassed: boolean;
  params: DspParams;
}

export type LatencyProfile = "ultra_low" | "balanced" | "stable";

export interface AudioHealthItem {
  id: string;
  label: string;
  status: "ok" | "warn";
  current: string;
  expected: string;
  detail: string;
}

export interface AudioHealthReport {
  all_ok: boolean;
  issues_count: number;
  items: AudioHealthItem[];
}

export interface ChannelStripConfig {
  id: string;
  name: string;
  source: InputSource;
  extra_sources?: InputSource[];
  app_mix?: Record<string, AppMixEntry>;
  route_gains?: Record<string, number>;
  volume_db: number;
  muted: boolean;
  solo: boolean;
  fx_enabled: boolean;
  hw_routes: string[];
  bus_routes: string[];
  dsp_chain: DspNodeConfig[];
  active_persona: string | null;
}

export interface HwOutputConfig {
  id: string;
  name: string;
  device_id: string | null;
  device_name: string;
  extra_devices?: OutputDeviceRef[];
  volume_db: number;
  muted: boolean;
  exclusive_mode: boolean;
}

export interface BusConfig {
  id: string;
  name: string;
  device_id: string | null;
  device_name: string;
  volume_db: number;
  muted: boolean;
  target_lufs?: number | null;
}

export interface PersonaPreset {
  id: string;
  name: string;
  category: string;
  dsp_chain: DspNodeConfig[];
}

export interface UserMixerPreset {
  id: string;
  name: string;
  inputs: ChannelStripConfig[];
  hw_outputs: HwOutputConfig[];
  buses: BusConfig[];
}

export interface LassoRule {
  process_name: string;
  display_name: string;
  channel_id: string;
  registry_key?: string | null;
}

export interface GlobalHotkey {
  id: string;
  label: string;
  modifiers: number; // MOD_ALT=1, MOD_CONTROL=2, MOD_SHIFT=4, MOD_WIN=8
  vk_code: number;
  key_display: string;
  enabled: boolean;
  action_type:
    | "TOGGLE_INPUT_MUTE"
    | "TOGGLE_INPUT_FX"
    | "TOGGLE_OUTPUT_MUTE"
    | "ADJUST_INPUT_VOLUME"
    | "MEDIA"
    | "APPLY_USER_PRESET";
  target_id: string;
  target_kind: "hw" | "bus";
  secondary_id: string;
  value_db: number;
}

export interface UpdateCheckResult {
  current_version: string;
  latest_version: string;
  update_available: boolean;
  notes: string;
  download_url: string;
  sha256?: string | null;
}

export interface MixerConfig {
  inputs: ChannelStripConfig[];
  hw_outputs: HwOutputConfig[];
  buses: BusConfig[];
  personas: PersonaPreset[];
  user_presets?: UserMixerPreset[];
  active_user_preset?: string | null;
  lasso_rules?: LassoRule[];
  silent_sink_device_id?: string | null;
  hide_third_party_audio_devices?: boolean;
  minimize_to_tray?: boolean;
  start_minimized?: boolean;
  latency_profile?: LatencyProfile;
  hotkeys?: GlobalHotkey[];
  onboarding_completed?: boolean;
  update_server_url?: string | null;
  sfx_clips?: SfxClip[];
  remote_port: number;
  remote_token: string;
}

export interface MediaState {
  available: boolean;
  source_app: string;
  source_label?: string;
  title: string;
  artist: string;
  album: string;
  is_playing: boolean;
  thumbnail_b64: string | null;
  position_ms?: number;
  duration_ms?: number;
  position_updated_at_ms?: number;
}

export interface LyricsLine {
  time_ms: number | null;
  text: string;
  translation?: string | null;
}

export interface LyricsPayload {
  track_key: string;
  title: string;
  artist: string;
  synced: boolean;
  instrumental: boolean;
  provider: string;
  target_lang: string | null;
  lines: LyricsLine[];
  error: string | null;
}

export interface ChannelMeter {
  peak_l_db: number;
  peak_r_db: number;
  rms_l_db: number;
  rms_r_db: number;
  dsp_gr_db: Record<string, number>;
  gate_open: boolean;
  pre_spectrum?: number[];
  post_spectrum?: number[];
  lufs_momentary?: number;
}

export interface StereoMeter {
  peak_l_db: number;
  peak_r_db: number;
  rms_l_db: number;
  rms_r_db: number;
}

export interface BusStatsSnapshot {
  momentary_lufs: number;
  peak_db: number | null;
  last_10m_lufs: number | null;
  session_lufs: number | null;
  session_secs: number;
  drift_db: number | null;
  history_5m: number[];
}

export interface DeviceLatencyEntry {
  id: string;
  name: string;
  device_name: string;
  engine_ms: number;
  output_ms: number;
  total_ms: number;
}

export interface LatencyBreakdown {
  engine_ms: number;
  hw_output_ms: number;
  hw_total_ms: number;
  hw_devices: DeviceLatencyEntry[];
  bus_output_ms: number;
  bus_total_ms: number;
  bus_devices: DeviceLatencyEntry[];
}

export interface MeterFrame {
  inputs: Record<string, ChannelMeter>;
  hw_outputs: Record<string, StereoMeter>;
  buses: Record<string, StereoMeter>;
  engine_latency_ms: number;
  bus_latency_ms?: number;
  sample_rate: number;
  online: boolean;
  bus_stats?: Record<string, BusStatsSnapshot>;
  latency?: LatencyBreakdown;
}

export interface RemoteInfo {
  ip: string;
  port: number;
  token: string;
  host_name: string;
  pairing_uri: string;
  connected_clients: number;
}

export type PalettePreset =
  | "studio"
  | "linear"
  | "nord"
  | "amber"
  | "rose"
  | "violet"
  | "sage"
  | "mono"
  | "custom";

export type PaletteHarmony =
  | "preset"
  | "analogous"
  | "complementary"
  | "triadic"
  | "monochrome";

export type BgTone = "obsidian" | "carbon" | "midnight" | "tinted";
export type ColorIntensity = "soft" | "balanced" | "vibrant";
export type ColumnDensity = "compact" | "normal" | "wide";
export type CornerStyle = "rounded" | "pill" | "sharp";
export type InterfaceMode = "default" | "simple" | "ruler";

export interface UiSettings {
  palette: PalettePreset;
  customColor: string;
  harmony: PaletteHarmony;
  bgTone: BgTone;
  intensity: ColorIntensity;
  density: ColumnDensity;
  corners: CornerStyle;
  showFaderTicks: boolean;
  interfaceMode: InterfaceMode;
  /** Legacy field kept only for transparent localStorage migration */
  accent?: string;
}
