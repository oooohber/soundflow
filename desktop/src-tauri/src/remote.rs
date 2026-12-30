use crate::audio::engine::AudioEngine;
use crate::config_store::save_config;
use crate::lyrics::LyricsService;
use crate::media::MediaController;
use crate::state::{
    prune_orphaned_references, DspNodeConfig, DspNodeKind, DspParams, MixerConfig,
    RemoteClientCmd, RemoteInfo, RemoteServerMsg, UiThemeSnapshot,
};
use futures_util::{SinkExt, StreamExt};
use parking_lot::{Mutex, RwLock};
use sha2::{Digest, Sha256};
use std::collections::HashMap;
use std::net::{IpAddr, SocketAddr};
use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
use std::sync::{Arc, OnceLock};
use std::time::{Duration, Instant};
use tauri::{AppHandle, Emitter};
use tokio::net::{TcpListener, TcpStream, UdpSocket};
use tokio::sync::broadcast;
use tokio_tungstenite::{
    accept_async_with_config, tungstenite::protocol::WebSocketConfig, tungstenite::Message,
};
use uuid::Uuid;

const MAX_WS_CLIENTS: usize = 8;
const MAX_AUTH_ATTEMPTS_PER_CONN: u32 = 5;
const MAX_AUTH_FAILURES_PER_IP: u32 = 5;
const AUTH_WINDOW_SECS: u64 = 60;
const AUTH_LOCKOUT_SECS: u64 = 30;
const WS_MAX_MESSAGE_SIZE: usize = 128 * 1024;
const WS_MAX_FRAME_SIZE: usize = 64 * 1024;

pub(crate) fn ct_eq(a: &[u8], b: &[u8]) -> bool {
    if a.len() != b.len() {
        return false;
    }
    let mut diff = 0u8;
    for (x, y) in a.iter().zip(b.iter()) {
        diff |= x ^ y;
    }
    diff == 0
}

pub(crate) fn hmac_sha256_hex(key: &[u8], msg: &[u8]) -> String {
    const BLOCK_SIZE: usize = 64;
    let mut key_block = [0u8; BLOCK_SIZE];
    if key.len() > BLOCK_SIZE {
        let hashed = Sha256::digest(key);
        key_block[..hashed.len()].copy_from_slice(&hashed);
    } else {
        key_block[..key.len()].copy_from_slice(key);
    }

    let mut ipad = [0x36u8; BLOCK_SIZE];
    let mut opad = [0x5cu8; BLOCK_SIZE];
    for i in 0..BLOCK_SIZE {
        ipad[i] ^= key_block[i];
        opad[i] ^= key_block[i];
    }

    let mut inner = Sha256::new();
    inner.update(ipad);
    inner.update(msg);
    let inner_hash = inner.finalize();

    let mut outer = Sha256::new();
    outer.update(opad);
    outer.update(inner_hash);
    let digest = outer.finalize();

    let mut out = String::with_capacity(digest.len() * 2);
    for b in digest {
        use std::fmt::Write;
        let _ = write!(&mut out, "{:02x}", b);
    }
    out
}

pub(crate) fn verify_auth_credentials(
    expected_token: &str,
    nonce: &str,
    proof: Option<&str>,
    legacy_token: Option<&str>,
) -> bool {
    let expected_key = expected_token.trim().to_uppercase();
    if expected_key.is_empty() {
        return false;
    }
    if let Some(p) = proof.map(str::trim).filter(|s| !s.is_empty()) {
        let expected_proof = hmac_sha256_hex(expected_key.as_bytes(), nonce.as_bytes());
        return ct_eq(p.to_lowercase().as_bytes(), expected_proof.as_bytes());
    }
    if let Some(t) = legacy_token.map(str::trim).filter(|s| !s.is_empty()) {
        return ct_eq(t.to_uppercase().as_bytes(), expected_key.as_bytes());
    }
    false
}

pub(crate) struct AuthRateLimiter {
    entries: HashMap<IpAddr, (u32, Instant)>,
}

impl AuthRateLimiter {
    pub(crate) fn new() -> Self {
        Self {
            entries: HashMap::new(),
        }
    }

    fn is_limited_in(map: &mut HashMap<IpAddr, (u32, Instant)>, ip: IpAddr, now: Instant) -> bool {
        let Some(&(count, ts)) = map.get(&ip) else {
            return false;
        };
        let elapsed = now.saturating_duration_since(ts);
        if count >= MAX_AUTH_FAILURES_PER_IP {
            if elapsed < Duration::from_secs(AUTH_LOCKOUT_SECS) {
                return true;
            }
            map.remove(&ip);
            return false;
        }
        if elapsed >= Duration::from_secs(AUTH_WINDOW_SECS) {
            map.remove(&ip);
        }
        false
    }

    fn record_failure_in(
        map: &mut HashMap<IpAddr, (u32, Instant)>,
        ip: IpAddr,
        now: Instant,
    ) -> bool {
        let entry = map.entry(ip).or_insert((0, now));
        let elapsed = now.saturating_duration_since(entry.1);
        if entry.0 >= MAX_AUTH_FAILURES_PER_IP {
            if elapsed >= Duration::from_secs(AUTH_LOCKOUT_SECS) {
                *entry = (1, now);
                false
            } else {
                true
            }
        } else if elapsed >= Duration::from_secs(AUTH_WINDOW_SECS) {
            *entry = (1, now);
            false
        } else {
            entry.0 = entry.0.saturating_add(1);
            if entry.0 >= MAX_AUTH_FAILURES_PER_IP {
                entry.1 = now;
                true
            } else {
                false
            }
        }
    }

    pub(crate) fn is_limited(&mut self, ip: IpAddr, now: Instant) -> bool {
        Self::is_limited_in(&mut self.entries, ip, now)
    }

    pub(crate) fn record_failure(&mut self, ip: IpAddr, now: Instant) -> bool {
        Self::record_failure_in(&mut self.entries, ip, now)
    }

    pub(crate) fn clear(&mut self, ip: IpAddr) {
        self.entries.remove(&ip);
    }
}

fn global_auth_rate_limiter() -> &'static Mutex<HashMap<IpAddr, (u32, Instant)>> {
    static LIMITER: OnceLock<Mutex<HashMap<IpAddr, (u32, Instant)>>> = OnceLock::new();
    LIMITER.get_or_init(|| Mutex::new(HashMap::new()))
}

pub(crate) fn is_ip_rate_limited(ip: IpAddr) -> bool {
    let mut map = global_auth_rate_limiter().lock();
    AuthRateLimiter::is_limited_in(&mut map, ip, Instant::now())
}

pub(crate) fn record_auth_failure(ip: IpAddr) -> bool {
    let mut map = global_auth_rate_limiter().lock();
    AuthRateLimiter::record_failure_in(&mut map, ip, Instant::now())
}

pub(crate) fn clear_auth_failures(ip: IpAddr) {
    global_auth_rate_limiter().lock().remove(&ip);
}

pub struct SharedApp {
    pub config: RwLock<MixerConfig>,
    pub engine: AudioEngine,
    pub soundboard: Arc<crate::audio::soundboard::SoundboardPlayer>,
    pub media: MediaController,
    pub lyrics: LyricsService,
    pub broadcast_tx: broadcast::Sender<String>,
    pub connected_clients: AtomicUsize,
    pub app_handle: RwLock<Option<AppHandle>>,
    pub hotkey_reload: RwLock<Option<Arc<dyn Fn() + Send + Sync>>>,
    pub ui_theme: RwLock<UiThemeSnapshot>,
}

impl SharedApp {
    pub fn apply_mutation<F: FnOnce(&mut MixerConfig)>(&self, mutator: F) -> MixerConfig {
        let (snapshot, hotkeys_changed) = {
            let mut guard = self.config.write();
            let prev_hk = guard.hotkeys.clone();
            mutator(&mut guard);
            prune_orphaned_references(&mut guard);
            let changed = guard.hotkeys != prev_hk;
            (guard.clone(), changed)
        };
        self.engine.update_config(snapshot.clone());
        save_config(&snapshot);
        if hotkeys_changed {
            if let Some(cb) = self.hotkey_reload.read().as_ref() {
                cb();
            }
        }

        if let Ok(json) = serde_json::to_string(&RemoteServerMsg::StateSync {
            config: snapshot.clone(),
        }) {
            let _ = self.broadcast_tx.send(json);
        }
        if let Some(handle) = self.app_handle.read().as_ref() {
            let _ = handle.emit("mixer-state-changed", &snapshot);
        }
        snapshot
    }

    pub fn update_config_live(&self, mut cfg: MixerConfig) {
        prune_orphaned_references(&mut cfg);
        *self.config.write() = cfg.clone();
        self.engine.update_config(cfg);
    }

    pub fn save_ui_config(&self, mut cfg: MixerConfig) -> MixerConfig {
        prune_orphaned_references(&mut cfg);
        let (snapshot, hotkeys_changed) = {
            let mut guard = self.config.write();
            let changed = guard.hotkeys != cfg.hotkeys;
            *guard = cfg;
            (guard.clone(), changed)
        };
        self.engine.update_config(snapshot.clone());
        save_config(&snapshot);
        if hotkeys_changed {
            if let Some(cb) = self.hotkey_reload.read().as_ref() {
                cb();
            }
        }

        if let Ok(json) = serde_json::to_string(&RemoteServerMsg::StateSync {
            config: snapshot.clone(),
        }) {
            let _ = self.broadcast_tx.send(json);
        }
        snapshot
    }

    pub fn set_ui_theme(&self, theme: UiThemeSnapshot) {
        *self.ui_theme.write() = theme.clone();
        if let Ok(json) = serde_json::to_string(&RemoteServerMsg::ThemeSync { theme }) {
            let _ = self.broadcast_tx.send(json);
        }
    }

    pub fn remote_info(&self) -> RemoteInfo {
        let cfg = self.config.read();
        let ip = pick_best_lan_ip();
        let host_name = std::env::var("COMPUTERNAME").unwrap_or_else(|_| "SoundFlow-PC".to_string());
        let pairing_uri = format!(
            "soundflow://{}:{}?token={}&name={}",
            ip, cfg.remote_port, cfg.remote_token, host_name
        );
        RemoteInfo {
            ip,
            port: cfg.remote_port,
            token: cfg.remote_token.clone(),
            host_name,
            pairing_uri,
            connected_clients: self.connected_clients.load(Ordering::Relaxed),
        }
    }
}

pub(crate) fn pick_best_lan_ip_from_list(ifaces: &[(String, std::net::IpAddr)]) -> Option<String> {
    let mut best: Option<(u8, String)> = None;
    for (name, ip) in ifaces {
        let std::net::IpAddr::V4(v4) = ip else {
            continue;
        };
        if v4.is_loopback() || v4.is_link_local() || v4.is_unspecified() {
            continue;
        }
        let lower = name.to_lowercase();
        let is_vpn = lower.contains("radmin")
            || lower.contains("hamachi")
            || lower.contains("tailscale")
            || lower.contains("zerotier")
            || lower.contains("vpn")
            || lower.contains("wsl")
            || lower.contains("hyper-v")
            || lower.contains("vethernet")
            || lower.contains("vmware")
            || lower.contains("virtualbox")
            || lower.contains("docker")
            || lower.contains("loopback");
        let octets = v4.octets();
        let is_cgnat = octets[0] == 100 && (64..=127).contains(&octets[1]);
        let score = if is_vpn || is_cgnat {
            9u8
        } else if octets[0] == 192 && octets[1] == 168 {
            0u8
        } else if octets[0] == 10 {
            1u8
        } else if octets[0] == 172 && (16..=31).contains(&octets[1]) {
            2u8
        } else {
            3u8
        };
        if best.as_ref().map(|(s, _)| score < *s).unwrap_or(true) {
            best = Some((score, v4.to_string()));
        }
    }
    best.map(|(_, ip)| ip)
}

fn pick_best_lan_ip() -> String {
    if let Ok(ifaces) = local_ip_address::list_afinet_netifas() {
        if let Some(ip) = pick_best_lan_ip_from_list(&ifaces) {
            return ip;
        }
    }
    local_ip_address::local_ip()
        .map(|x| x.to_string())
        .unwrap_or_else(|_| "127.0.0.1".to_string())
}

pub(crate) fn apply_channel_route_gain(
    cfg: &mut MixerConfig,
    channel_id: &str,
    target_id: &str,
    gain_db: f32,
) {
    if !gain_db.is_finite() {
        return;
    }
    let target_exists = cfg.hw_outputs.iter().any(|o| o.id == target_id)
        || cfg.buses.iter().any(|b| b.id == target_id);
    if !target_exists {
        return;
    }
    let clamped = gain_db.clamp(-60.0, 12.0);
    if let Some(ch) = cfg.inputs.iter_mut().find(|c| c.id == channel_id) {
        if clamped.abs() < 0.05 {
            ch.route_gains.remove(target_id);
        } else {
            ch.route_gains
                .insert(target_id.to_string(), (clamped * 10.0).round() / 10.0);
        }
    }
}

fn dsp_params_kind(params: &DspParams) -> DspNodeKind {
    match params {
        DspParams::Gain { .. } => DspNodeKind::Gain,
        DspParams::NoiseSuppression { .. } => DspNodeKind::NoiseSuppression,
        DspParams::Gate { .. } => DspNodeKind::Gate,
        DspParams::Compressor { .. } => DspNodeKind::Compressor,
        DspParams::Limiter { .. } => DspNodeKind::Limiter,
        DspParams::DeEsser { .. } => DspNodeKind::DeEsser,
        DspParams::Eq { .. } => DspNodeKind::Eq,
        DspParams::Saturator { .. } => DspNodeKind::Saturator,
        DspParams::Reverb { .. } => DspNodeKind::Reverb,
    }
}

pub(crate) fn apply_add_dsp_node(cfg: &mut MixerConfig, channel_id: &str, kind: DspNodeKind) {
    if let Some(ch) = cfg.inputs.iter_mut().find(|c| c.id == channel_id) {
        ch.dsp_chain.push(DspNodeConfig::new(kind));
        ch.fx_enabled = true;
    }
}

pub(crate) fn apply_remove_dsp_node(cfg: &mut MixerConfig, channel_id: &str, node_id: &str) {
    if let Some(ch) = cfg.inputs.iter_mut().find(|c| c.id == channel_id) {
        ch.dsp_chain.retain(|n| n.id != node_id);
    }
}

pub(crate) fn apply_reorder_dsp_nodes(
    cfg: &mut MixerConfig,
    channel_id: &str,
    node_ids: &[String],
) {
    if let Some(ch) = cfg.inputs.iter_mut().find(|c| c.id == channel_id) {
        let mut remaining = std::mem::take(&mut ch.dsp_chain);
        let mut reordered = Vec::with_capacity(remaining.len());
        for id in node_ids {
            if let Some(pos) = remaining.iter().position(|n| &n.id == id) {
                reordered.push(remaining.remove(pos));
            }
        }
        reordered.extend(remaining);
        ch.dsp_chain = reordered;
    }
}

pub(crate) fn apply_update_dsp_node_params(
    cfg: &mut MixerConfig,
    channel_id: &str,
    node_id: &str,
    params: DspParams,
) {
    if let Some(ch) = cfg.inputs.iter_mut().find(|c| c.id == channel_id) {
        if let Some(node) = ch.dsp_chain.iter_mut().find(|n| n.id == node_id) {
            node.kind = dsp_params_kind(&params);
            node.params = params;
        }
    }
    prune_orphaned_references(cfg);
}

pub(crate) fn apply_copy_dsp_chain(
    cfg: &mut MixerConfig,
    source_channel_id: &str,
    target_channel_id: &str,
    mode: &str,
) {
    if source_channel_id == target_channel_id {
        return;
    }
    let Some(source_chain) = cfg
        .inputs
        .iter()
        .find(|c| c.id == source_channel_id)
        .map(|c| c.dsp_chain.clone())
    else {
        return;
    };
    let Some(target) = cfg.inputs.iter_mut().find(|c| c.id == target_channel_id) else {
        return;
    };
    let cloned: Vec<DspNodeConfig> = source_chain
        .into_iter()
        .map(|mut node| {
            node.id = Uuid::new_v4().to_string();
            node
        })
        .collect();
    if mode == "replace" {
        target.dsp_chain = cloned;
    } else {
        target.dsp_chain.extend(cloned);
    }
    target.fx_enabled = true;
}

pub fn handle_remote_command(app: &Arc<SharedApp>, cmd: RemoteClientCmd) {
    match cmd {
        RemoteClientCmd::Auth { .. } => {}
        RemoteClientCmd::SetChannelVolume { id, volume_db } => {
            app.apply_mutation(|cfg| {
                if let Some(ch) = cfg.inputs.iter_mut().find(|c| c.id == id) {
                    ch.volume_db = volume_db.clamp(-60.0, 12.0);
                }
            });
        }
        RemoteClientCmd::ToggleChannelMute { id } => {
            app.apply_mutation(|cfg| {
                if let Some(ch) = cfg.inputs.iter_mut().find(|c| c.id == id) {
                    ch.muted = !ch.muted;
                }
            });
        }
        RemoteClientCmd::ToggleChannelSolo { id } => {
            app.apply_mutation(|cfg| {
                if let Some(ch) = cfg.inputs.iter_mut().find(|c| c.id == id) {
                    ch.solo = !ch.solo;
                }
            });
        }
        RemoteClientCmd::ToggleChannelFx { id } => {
            app.apply_mutation(|cfg| {
                if let Some(ch) = cfg.inputs.iter_mut().find(|c| c.id == id) {
                    ch.fx_enabled = !ch.fx_enabled;
                }
            });
        }
        RemoteClientCmd::ToggleChannelRoute {
            channel_id,
            target_kind,
            target_id,
        } => {
            app.apply_mutation(|cfg| {
                if let Some(ch) = cfg.inputs.iter_mut().find(|c| c.id == channel_id) {
                    let list = if target_kind == "hw" {
                        &mut ch.hw_routes
                    } else {
                        &mut ch.bus_routes
                    };
                    if let Some(pos) = list.iter().position(|x| x == &target_id) {
                        list.remove(pos);
                    } else {
                        list.push(target_id);
                    }
                }
            });
        }
        RemoteClientCmd::SetChannelRouteGain {
            channel_id,
            target_id,
            gain_db,
        } => {
            app.apply_mutation(|cfg| {
                apply_channel_route_gain(cfg, &channel_id, &target_id, gain_db);
            });
        }
        RemoteClientCmd::SetOutputVolume {
            target_kind,
            id,
            volume_db,
        } => {
            let v = volume_db.clamp(-60.0, 12.0);
            app.apply_mutation(|cfg| {
                if target_kind == "hw" {
                    if let Some(hw) = cfg.hw_outputs.iter_mut().find(|o| o.id == id) {
                        hw.volume_db = v;
                    }
                } else if let Some(bus) = cfg.buses.iter_mut().find(|b| b.id == id) {
                    bus.volume_db = v;
                }
            });
        }
        RemoteClientCmd::ToggleOutputMute { target_kind, id } => {
            app.apply_mutation(|cfg| {
                if target_kind == "hw" {
                    if let Some(hw) = cfg.hw_outputs.iter_mut().find(|o| o.id == id) {
                        hw.muted = !hw.muted;
                    }
                } else if let Some(bus) = cfg.buses.iter_mut().find(|b| b.id == id) {
                    bus.muted = !bus.muted;
                }
            });
        }
        RemoteClientCmd::ToggleDspNodeBypass {
            channel_id,
            node_id,
        } => {
            app.apply_mutation(|cfg| {
                if let Some(ch) = cfg.inputs.iter_mut().find(|c| c.id == channel_id) {
                    if let Some(node) = ch.dsp_chain.iter_mut().find(|n| n.id == node_id) {
                        node.bypassed = !node.bypassed;
                    }
                }
            });
        }
        RemoteClientCmd::ApplyPersona {
            channel_id,
            persona_id,
        } => {
            app.apply_mutation(|cfg| {
                let Some(preset) = cfg.personas.iter().find(|p| p.id == persona_id).cloned() else {
                    return;
                };
                if let Some(ch) = cfg.inputs.iter_mut().find(|c| c.id == channel_id) {
                    ch.dsp_chain = preset.dsp_chain;
                    ch.active_persona = Some(persona_id);
                }
            });
        }
        RemoteClientCmd::MediaCommand { action } => {
            app.media.send_command(&action);
            let media = app.media.get_state();
            if let Ok(json) = serde_json::to_string(&RemoteServerMsg::MediaUpdate { media }) {
                let _ = app.broadcast_tx.send(json);
            }
        }
        RemoteClientCmd::SeekMedia { position_ms } => {
            app.media.seek_to(position_ms);
            let media = app.media.get_state();
            if let Ok(json) = serde_json::to_string(&RemoteServerMsg::MediaUpdate { media }) {
                let _ = app.broadcast_tx.send(json);
            }
        }
        RemoteClientCmd::RequestLyrics { target_lang } => {
            let app_bg = app.clone();
            tauri::async_runtime::spawn(async move {
                let media = app_bg.media.get_state();
                let lyrics = app_bg
                    .lyrics
                    .fetch_lyrics(
                        &media.title,
                        &media.artist,
                        (!media.album.is_empty()).then_some(media.album.as_str()),
                        (media.duration_ms > 0).then_some(media.duration_ms),
                        target_lang.as_deref(),
                    )
                    .await;
                if let Ok(json) = serde_json::to_string(&RemoteServerMsg::LyricsUpdate { lyrics }) {
                    let _ = app_bg.broadcast_tx.send(json);
                }
            });
        }
        RemoteClientCmd::SetAppSessionVolume {
            process_name,
            volume,
        } => {
            let app_bg = app.clone();
            tauri::async_runtime::spawn(async move {
                let apps = tokio::task::spawn_blocking(move || {
                    let _ = crate::audio::devices::set_app_session_volume(
                        &process_name,
                        Some(volume.clamp(0.0, 1.0)),
                        None,
                    );
                    crate::audio::devices::list_live_audio_sessions()
                })
                .await
                .unwrap_or_default();
                if let Ok(json) = serde_json::to_string(&RemoteServerMsg::AppsUpdate { apps }) {
                    let _ = app_bg.broadcast_tx.send(json);
                }
            });
        }
        RemoteClientCmd::SetAppSessionMute {
            process_name,
            muted,
        } => {
            let app_bg = app.clone();
            tauri::async_runtime::spawn(async move {
                let apps = tokio::task::spawn_blocking(move || {
                    let _ = crate::audio::devices::set_app_session_volume(
                        &process_name,
                        None,
                        Some(muted),
                    );
                    crate::audio::devices::list_live_audio_sessions()
                })
                .await
                .unwrap_or_default();
                if let Ok(json) = serde_json::to_string(&RemoteServerMsg::AppsUpdate { apps }) {
                    let _ = app_bg.broadcast_tx.send(json);
                }
            });
        }
        RemoteClientCmd::SetChannelAppMix {
            channel_id,
            process_name,
            gain_db,
            muted,
        } => {
            app.apply_mutation(|cfg| {
                if let Some(ch) = cfg.inputs.iter_mut().find(|c| c.id == channel_id) {
                    ch.app_mix.insert(
                        process_name.trim().to_lowercase(),
                        crate::state::AppMixEntry {
                            gain_db: gain_db.clamp(-48.0, 12.0),
                            muted,
                        },
                    );
                }
            });
        }
        RemoteClientCmd::AddDspNode { channel_id, kind } => {
            app.apply_mutation(|cfg| {
                apply_add_dsp_node(cfg, &channel_id, kind);
            });
        }
        RemoteClientCmd::RemoveDspNode {
            channel_id,
            node_id,
        } => {
            app.apply_mutation(|cfg| {
                apply_remove_dsp_node(cfg, &channel_id, &node_id);
            });
        }
        RemoteClientCmd::ReorderDspNodes {
            channel_id,
            node_ids,
        } => {
            app.apply_mutation(|cfg| {
                apply_reorder_dsp_nodes(cfg, &channel_id, &node_ids);
            });
        }
        RemoteClientCmd::UpdateDspNodeParams {
            channel_id,
            node_id,
            params,
            commit,
        } => {
            if commit == Some(false) {
                let snapshot = {
                    let mut guard = app.config.write();
                    apply_update_dsp_node_params(&mut guard, &channel_id, &node_id, params);
                    guard.clone()
                };
                app.engine.update_config(snapshot.clone());
                if let Some(handle) = app.app_handle.read().as_ref() {
                    let _ = handle.emit("mixer-state-changed", &snapshot);
                }
            } else {
                app.apply_mutation(|cfg| {
                    apply_update_dsp_node_params(cfg, &channel_id, &node_id, params);
                });
            }
        }
        RemoteClientCmd::CopyDspChain {
            source_channel_id,
            target_channel_id,
            mode,
        } => {
            app.apply_mutation(|cfg| {
                apply_copy_dsp_chain(cfg, &source_channel_id, &target_channel_id, &mode);
            });
        }
        RemoteClientCmd::TriggerSfx { clip_id } => {
            let app_bg = app.clone();
            tauri::async_runtime::spawn(async move {
                let _ = tokio::task::spawn_blocking(move || {
                    let clips = app_bg.config.read().sfx_clips.clone();
                    let _ = app_bg.soundboard.trigger(&clip_id, &clips);
                })
                .await;
            });
        }
        RemoteClientCmd::StopAllSfx => {
            app.soundboard.stop_all();
        }
    }
}

async fn handle_ws_connection(stream: TcpStream, addr: SocketAddr, app: Arc<SharedApp>) {
    let client_ip = addr.ip();
    if is_ip_rate_limited(client_ip)
        || app.connected_clients.load(Ordering::Relaxed) >= MAX_WS_CLIENTS
    {
        return;
    }

    let mut ws_cfg = WebSocketConfig::default();
    ws_cfg.max_message_size = Some(WS_MAX_MESSAGE_SIZE);
    ws_cfg.max_frame_size = Some(WS_MAX_FRAME_SIZE);
    let Ok(ws) = accept_async_with_config(stream, Some(ws_cfg)).await else {
        return;
    };
    let (mut write, mut read) = ws.split();
    let mut rx = app.broadcast_tx.subscribe();

    let nonce = Uuid::new_v4().simple().to_string();
    if let Ok(msg) = serde_json::to_string(&RemoteServerMsg::AuthRequired {
        nonce: Some(nonce.clone()),
    }) {
        if write.send(Message::Text(msg.into())).await.is_err() {
            return;
        }
    }

    let mut authed = false;
    let mut attempts = 0u32;
    while let Some(Ok(msg)) = read.next().await {
        if let Message::Text(txt) = msg {
            if let Ok(RemoteClientCmd::Auth { token, proof }) =
                serde_json::from_str::<RemoteClientCmd>(&txt)
            {
                let expected = app.config.read().remote_token.clone();
                if verify_auth_credentials(
                    &expected,
                    &nonce,
                    proof.as_deref(),
                    token.as_deref(),
                ) {
                    clear_auth_failures(client_ip);
                    authed = true;
                    break;
                }
                attempts = attempts.saturating_add(1);
                let locked = record_auth_failure(client_ip);
                if let Ok(err) = serde_json::to_string(&RemoteServerMsg::AuthError {
                    message: if locked {
                        "Too many failed auth attempts".to_string()
                    } else {
                        "Invalid pairing token".to_string()
                    },
                }) {
                    let _ = write.send(Message::Text(err.into())).await;
                }
                if locked || attempts >= MAX_AUTH_ATTEMPTS_PER_CONN {
                    let _ = write.send(Message::Close(None)).await;
                    return;
                }
            }
        } else if let Message::Close(_) = msg {
            return;
        }
    }

    if !authed {
        return;
    }

    if app
        .connected_clients
        .fetch_update(Ordering::AcqRel, Ordering::Acquire, |c| {
            (c < MAX_WS_CLIENTS).then_some(c + 1)
        })
        .is_err()
    {
        let _ = write.send(Message::Close(None)).await;
        return;
    }

    if let Ok(ok) = serde_json::to_string(&RemoteServerMsg::AuthOk) {
        let _ = write.send(Message::Text(ok.into())).await;
    }
    let cfg_snap = app.config.read().clone();
    if let Ok(sync) = serde_json::to_string(&RemoteServerMsg::StateSync { config: cfg_snap }) {
        let _ = write.send(Message::Text(sync.into())).await;
    }
    let media_snap = app.media.get_state();
    if let Ok(med) = serde_json::to_string(&RemoteServerMsg::MediaUpdate { media: media_snap }) {
        let _ = write.send(Message::Text(med.into())).await;
    }
    let theme_snap = app.ui_theme.read().clone();
    if let Ok(thm) = serde_json::to_string(&RemoteServerMsg::ThemeSync { theme: theme_snap }) {
        let _ = write.send(Message::Text(thm.into())).await;
    }
    let apps_snap = tokio::task::spawn_blocking(crate::audio::devices::list_live_audio_sessions)
        .await
        .unwrap_or_default();
    if let Ok(apps_msg) = serde_json::to_string(&RemoteServerMsg::AppsUpdate { apps: apps_snap }) {
        let _ = write.send(Message::Text(apps_msg.into())).await;
    }

    loop {
        tokio::select! {
            b_res = rx.recv() => {
                match b_res {
                    Ok(payload) => {
                        if write.send(Message::Text(payload.into())).await.is_err() {
                            break;
                        }
                    }
                    Err(broadcast::error::RecvError::Lagged(_)) => continue,
                    Err(_) => break,
                }
            }
            ws_res = read.next() => {
                match ws_res {
                    Some(Ok(Message::Text(txt))) => {
                        if let Ok(cmd) = serde_json::from_str::<RemoteClientCmd>(&txt) {
                            handle_remote_command(&app, cmd);
                        }
                    }
                    Some(Ok(Message::Ping(p))) => {
                        let _ = write.send(Message::Pong(p)).await;
                    }
                    Some(Ok(Message::Close(_))) | None | Some(Err(_)) => break,
                    _ => {}
                }
            }
        }
    }

    app.connected_clients.fetch_sub(1, Ordering::Relaxed);
}

pub fn spawn_remote_services(app: Arc<SharedApp>) {
    // WebSocket + Meter/Media broadcast loop
    let app_ws = app.clone();
    tauri::async_runtime::spawn(async move {
        let port = app_ws.config.read().remote_port;
        let bind_addr = format!("0.0.0.0:{}", port);
        if let Ok(listener) = TcpListener::bind(&bind_addr).await {
            log::info!("SoundFlow WebSocket listening on {}", bind_addr);
            let app_accept = app_ws.clone();
            tokio::spawn(async move {
                while let Ok((stream, addr)) = listener.accept().await {
                    let app_conn = app_accept.clone();
                    tokio::spawn(handle_ws_connection(stream, addr, app_conn));
                }
            });
        }

        // Periodic meter + media + live apps broadcaster (~25 Hz meters, ~3 Hz apps, ~1.25 Hz media)
        let apps_busy = Arc::new(AtomicBool::new(false));
        let mut tick_count = 0u32;
        let mut interval = tokio::time::interval(std::time::Duration::from_millis(40));
        loop {
            interval.tick().await;
            tick_count = tick_count.wrapping_add(1);
            if app_ws.connected_clients.load(Ordering::Relaxed) > 0 {
                let frame = app_ws.engine.get_meters();
                if let Ok(json) = serde_json::to_string(&RemoteServerMsg::MeterUpdate { frame }) {
                    let _ = app_ws.broadcast_tx.send(json);
                }
                if tick_count % 8 == 0
                    && apps_busy
                        .compare_exchange(false, true, Ordering::AcqRel, Ordering::Relaxed)
                        .is_ok()
                {
                    let app_apps = app_ws.clone();
                    let busy_flag = apps_busy.clone();
                    tokio::spawn(async move {
                        let apps = tokio::task::spawn_blocking(
                            crate::audio::devices::list_live_audio_sessions,
                        )
                        .await
                        .unwrap_or_default();
                        if let Ok(json) =
                            serde_json::to_string(&RemoteServerMsg::AppsUpdate { apps })
                        {
                            let _ = app_apps.broadcast_tx.send(json);
                        }
                        busy_flag.store(false, Ordering::Release);
                    });
                }
                if tick_count % 10 == 0 {
                    let media = app_ws.media.get_state();
                    if let Ok(json) = serde_json::to_string(&RemoteServerMsg::MediaUpdate { media }) {
                        let _ = app_ws.broadcast_tx.send(json);
                    }
                }
            }
        }
    });

    // UDP LAN discovery responder on port 9754
    let app_udp = app;
    tauri::async_runtime::spawn(async move {
        let Ok(sock) = UdpSocket::bind("0.0.0.0:9754").await else {
            return;
        };
        let mut buf = [0u8; 512];
        while let Ok((len, src)) = sock.recv_from(&mut buf).await {
            if let Ok(msg) = std::str::from_utf8(&buf[..len]) {
                if msg.trim() == "SOUNDFLOW_DISCOVER" {
                    let info = app_udp.remote_info();
                    let resp = serde_json::json!({
                        "name": info.host_name,
                        "ip": info.ip,
                        "port": info.port
                    });
                    if let Ok(bytes) = serde_json::to_vec(&resp) {
                        let _ = sock.send_to(&bytes, src).await;
                    }
                }
            }
        }
    });
}

#[cfg(test)]
mod tests {
    use super::{
        apply_add_dsp_node, apply_channel_route_gain, apply_copy_dsp_chain,
        apply_remove_dsp_node, apply_reorder_dsp_nodes, apply_update_dsp_node_params, ct_eq,
        hmac_sha256_hex, pick_best_lan_ip_from_list, verify_auth_credentials, AuthRateLimiter,
        AUTH_LOCKOUT_SECS, MAX_AUTH_FAILURES_PER_IP,
    };
    use crate::state::{
        DspNodeKind, DspParams, MixerConfig, RemoteClientCmd, RemoteServerMsg, UiThemeSnapshot,
    };
    use std::net::{IpAddr, Ipv4Addr};
    use std::time::{Duration, Instant};

    #[test]
    fn lan_ip_prefers_ethernet_over_radmin_vpn() {
        let ifaces = vec![
            (
                "Radmin VPN".to_string(),
                IpAddr::V4(Ipv4Addr::new(26, 139, 220, 62)),
            ),
            (
                "Ethernet".to_string(),
                IpAddr::V4(Ipv4Addr::new(192, 168, 15, 84)),
            ),
        ];
        assert_eq!(
            pick_best_lan_ip_from_list(&ifaces),
            Some("192.168.15.84".to_string())
        );
    }

    #[test]
    fn set_channel_route_gain_sets_clamps_and_clears_zero() {
        let mut cfg = MixerConfig::default();
        let cmd: RemoteClientCmd = serde_json::from_str(
            r#"{"op":"SetChannelRouteGain","channel_id":"in-1","target_id":"hw-1","gain_db":-6.5}"#,
        )
        .expect("deserialize SetChannelRouteGain");

        match cmd {
            RemoteClientCmd::SetChannelRouteGain {
                channel_id,
                target_id,
                gain_db,
            } => apply_channel_route_gain(&mut cfg, &channel_id, &target_id, gain_db),
            _ => panic!("expected SetChannelRouteGain"),
        }
        assert_eq!(cfg.inputs[0].route_gains.get("hw-1"), Some(&-6.5));

        apply_channel_route_gain(&mut cfg, "in-1", "hw-1", -90.0);
        assert_eq!(cfg.inputs[0].route_gains.get("hw-1"), Some(&-60.0));

        apply_channel_route_gain(&mut cfg, "in-1", "hw-1", 25.0);
        assert_eq!(cfg.inputs[0].route_gains.get("hw-1"), Some(&12.0));

        apply_channel_route_gain(&mut cfg, "in-1", "hw-1", 0.02);
        assert!(!cfg.inputs[0].route_gains.contains_key("hw-1"));

        apply_channel_route_gain(&mut cfg, "in-1", "ghost-target", -4.0);
        assert!(!cfg.inputs[0].route_gains.contains_key("ghost-target"));
    }

    #[test]
    fn theme_sync_serializes_and_deserializes_roundtrip() {
        let theme = UiThemeSnapshot::default();
        let json = serde_json::to_string(&RemoteServerMsg::ThemeSync {
            theme: theme.clone(),
        })
        .expect("serialize ThemeSync");
        assert!(json.contains(r#""event":"ThemeSync""#));

        let decoded: RemoteServerMsg = serde_json::from_str(&json).expect("deserialize ThemeSync");
        match decoded {
            RemoteServerMsg::ThemeSync { theme: rt } => assert_eq!(rt, theme),
            _ => panic!("expected ThemeSync"),
        }
    }

    #[test]
    fn apps_update_and_app_commands_roundtrip() {
        let app_info = crate::state::AudioAppInfo {
            pid: 4242,
            process_name: "Spotify.exe".to_string(),
            display_name: "Spotify".to_string(),
            is_playing: true,
            device_name: "Headphones".to_string(),
            is_open: true,
            routed_device_id: None,
            routed_device_name: None,
            registry_key: None,
            volume: 0.75,
            muted: false,
            peak_db: -12.5,
        };
        let json = serde_json::to_string(&RemoteServerMsg::AppsUpdate {
            apps: vec![app_info],
        })
        .expect("serialize AppsUpdate");
        assert!(json.contains(r#""event":"AppsUpdate""#));
        let decoded: RemoteServerMsg = serde_json::from_str(&json).expect("deserialize AppsUpdate");
        match decoded {
            RemoteServerMsg::AppsUpdate { apps } => {
                assert_eq!(apps.len(), 1);
                assert_eq!(apps[0].process_name, "Spotify.exe");
                assert!((apps[0].volume - 0.75).abs() < 1e-6);
                assert!((apps[0].peak_db - (-12.5)).abs() < 1e-6);
            }
            _ => panic!("expected AppsUpdate"),
        }

        let cmd_vol: RemoteClientCmd = serde_json::from_str(
            r#"{"op":"SetAppSessionVolume","process_name":"Spotify.exe","volume":0.5}"#,
        )
        .expect("deserialize SetAppSessionVolume");
        match cmd_vol {
            RemoteClientCmd::SetAppSessionVolume {
                process_name,
                volume,
            } => {
                assert_eq!(process_name, "Spotify.exe");
                assert!((volume - 0.5).abs() < 1e-6);
            }
            _ => panic!("expected SetAppSessionVolume"),
        }

        let cmd_mute: RemoteClientCmd = serde_json::from_str(
            r#"{"op":"SetAppSessionMute","process_name":"Discord.exe","muted":true}"#,
        )
        .expect("deserialize SetAppSessionMute");
        match cmd_mute {
            RemoteClientCmd::SetAppSessionMute {
                process_name,
                muted,
            } => {
                assert_eq!(process_name, "Discord.exe");
                assert!(muted);
            }
            _ => panic!("expected SetAppSessionMute"),
        }

        let cmd_mix: RemoteClientCmd = serde_json::from_str(
            r#"{"op":"SetChannelAppMix","channel_id":"in-2","process_name":"chrome.exe","gain_db":-3.5,"muted":false}"#,
        )
        .expect("deserialize SetChannelAppMix");
        match cmd_mix {
            RemoteClientCmd::SetChannelAppMix {
                channel_id,
                process_name,
                gain_db,
                muted,
            } => {
                assert_eq!(channel_id, "in-2");
                assert_eq!(process_name, "chrome.exe");
                assert!((gain_db - (-3.5)).abs() < 1e-6);
                assert!(!muted);
            }
            _ => panic!("expected SetChannelAppMix"),
        }
    }

    #[test]
    fn dsp_remote_commands_deserialize_and_mutate_chain() {
        let mut cfg = MixerConfig::default();
        // Ensure target channel in-3 starts empty with fx_enabled = false
        assert!(cfg.inputs[2].dsp_chain.is_empty());
        assert!(!cfg.inputs[2].fx_enabled);

        // 1. AddDspNode
        let cmd_add: RemoteClientCmd = serde_json::from_str(
            r#"{"op":"AddDspNode","channel_id":"in-3","kind":"Compressor"}"#,
        )
        .expect("deserialize AddDspNode");
        match cmd_add {
            RemoteClientCmd::AddDspNode { channel_id, kind } => {
                apply_add_dsp_node(&mut cfg, &channel_id, kind);
            }
            _ => panic!("expected AddDspNode"),
        }
        assert!(cfg.inputs[2].fx_enabled);
        assert_eq!(cfg.inputs[2].dsp_chain.len(), 1);
        assert_eq!(cfg.inputs[2].dsp_chain[0].kind, DspNodeKind::Compressor);
        let node1_id = cfg.inputs[2].dsp_chain[0].id.clone();

        // Add two more nodes to test reordering
        apply_add_dsp_node(&mut cfg, "in-3", DspNodeKind::Gate);
        apply_add_dsp_node(&mut cfg, "in-3", DspNodeKind::Limiter);
        let node2_id = cfg.inputs[2].dsp_chain[1].id.clone();
        let node3_id = cfg.inputs[2].dsp_chain[2].id.clone();

        // 2. UpdateDspNodeParams (with commit: false) + self-sidechain pruning
        let update_json = format!(
            r#"{{"op":"UpdateDspNodeParams","channel_id":"in-3","node_id":"{node1_id}","params":{{"type":"Compressor","threshold_db":-18.5,"ratio":4.0,"attack_ms":5.0,"release_ms":100.0,"knee_db":4.0,"makeup_db":3.0,"auto_makeup":true,"sidechain_hp_hz":80.0,"sidechain_lp_hz":18000.0,"sidechain_source_id":"in-3"}},"commit":false}}"#
        );
        let cmd_update: RemoteClientCmd =
            serde_json::from_str(&update_json).expect("deserialize UpdateDspNodeParams");
        match cmd_update {
            RemoteClientCmd::UpdateDspNodeParams {
                channel_id,
                node_id,
                params,
                commit,
            } => {
                assert_eq!(commit, Some(false));
                apply_update_dsp_node_params(&mut cfg, &channel_id, &node_id, params);
            }
            _ => panic!("expected UpdateDspNodeParams"),
        }
        match &cfg.inputs[2].dsp_chain[0].params {
            DspParams::Compressor {
                threshold_db,
                auto_makeup,
                sidechain_source_id,
                ..
            } => {
                assert!((*threshold_db - (-18.5)).abs() < 1e-6);
                assert!(*auto_makeup);
                assert_eq!(*sidechain_source_id, None);
            }
            _ => panic!("expected Compressor"),
        }

        // UpdateDspNodeParams without commit field defaults to None, and syncs node.kind
        let update_kind_json = format!(
            r#"{{"op":"UpdateDspNodeParams","channel_id":"in-3","node_id":"{node3_id}","params":{{"type":"Gain","gain_db":2.5,"pan":-0.25,"mono":true}}}}"#
        );
        let cmd_update_kind: RemoteClientCmd =
            serde_json::from_str(&update_kind_json).expect("deserialize UpdateDspNodeParams");
        match cmd_update_kind {
            RemoteClientCmd::UpdateDspNodeParams {
                channel_id,
                node_id,
                params,
                commit,
            } => {
                assert_eq!(commit, None);
                apply_update_dsp_node_params(&mut cfg, &channel_id, &node_id, params);
            }
            _ => panic!("expected UpdateDspNodeParams"),
        }
        assert_eq!(cfg.inputs[2].dsp_chain[2].kind, DspNodeKind::Gain);

        // 3. ReorderDspNodes (partial list + duplicate + unknown must never drop or duplicate)
        let reorder_json = format!(
            r#"{{"op":"ReorderDspNodes","channel_id":"in-3","node_ids":["{node3_id}","ghost-id","{node3_id}"]}}"#
        );
        let cmd_reorder: RemoteClientCmd =
            serde_json::from_str(&reorder_json).expect("deserialize ReorderDspNodes");
        match cmd_reorder {
            RemoteClientCmd::ReorderDspNodes {
                channel_id,
                node_ids,
            } => {
                apply_reorder_dsp_nodes(&mut cfg, &channel_id, &node_ids);
            }
            _ => panic!("expected ReorderDspNodes"),
        }
        let ordered_ids: Vec<&str> = cfg.inputs[2]
            .dsp_chain
            .iter()
            .map(|n| n.id.as_str())
            .collect();
        assert_eq!(
            ordered_ids,
            vec![node3_id.as_str(), node1_id.as_str(), node2_id.as_str()]
        );

        // 4. CopyDspChain ("replace" and "append") generates fresh UUIDs
        let cmd_copy_replace: RemoteClientCmd = serde_json::from_str(
            r#"{"op":"CopyDspChain","source_channel_id":"in-3","target_channel_id":"in-4","mode":"replace"}"#,
        )
        .expect("deserialize CopyDspChain");
        match cmd_copy_replace {
            RemoteClientCmd::CopyDspChain {
                source_channel_id,
                target_channel_id,
                mode,
            } => {
                apply_copy_dsp_chain(&mut cfg, &source_channel_id, &target_channel_id, &mode);
            }
            _ => panic!("expected CopyDspChain"),
        }
        assert!(cfg.inputs[3].fx_enabled);
        assert_eq!(cfg.inputs[3].dsp_chain.len(), 3);
        for (src, dst) in cfg.inputs[2]
            .dsp_chain
            .iter()
            .zip(cfg.inputs[3].dsp_chain.iter())
        {
            assert_ne!(src.id, dst.id);
            assert_eq!(src.kind, dst.kind);
        }

        // Copy append
        apply_copy_dsp_chain(&mut cfg, "in-3", "in-4", "append");
        assert_eq!(cfg.inputs[3].dsp_chain.len(), 6);
        let unique_ids: std::collections::HashSet<&str> = cfg.inputs[3]
            .dsp_chain
            .iter()
            .map(|n| n.id.as_str())
            .collect();
        assert_eq!(unique_ids.len(), 6);

        // Self-copy and missing channel are ignored
        apply_copy_dsp_chain(&mut cfg, "in-4", "in-4", "replace");
        assert_eq!(cfg.inputs[3].dsp_chain.len(), 6);
        apply_copy_dsp_chain(&mut cfg, "missing", "in-4", "replace");
        assert_eq!(cfg.inputs[3].dsp_chain.len(), 6);

        // 5. RemoveDspNode
        let remove_json =
            format!(r#"{{"op":"RemoveDspNode","channel_id":"in-3","node_id":"{node1_id}"}}"#);
        let cmd_remove: RemoteClientCmd =
            serde_json::from_str(&remove_json).expect("deserialize RemoveDspNode");
        match cmd_remove {
            RemoteClientCmd::RemoveDspNode {
                channel_id,
                node_id,
            } => {
                apply_remove_dsp_node(&mut cfg, &channel_id, &node_id);
            }
            _ => panic!("expected RemoveDspNode"),
        }
        assert_eq!(cfg.inputs[2].dsp_chain.len(), 2);
        assert!(cfg.inputs[2].dsp_chain.iter().all(|n| n.id != node1_id));
    }

    #[test]
    fn hmac_sha256_matches_rfc4231_vector() {
        let key = [0x0bu8; 20];
        let msg = b"Hi There";
        assert_eq!(
            hmac_sha256_hex(&key, msg),
            "b0344c61d8db38535ca8afceaf0bf12b881dc200c9833da726e9376c2e32cff7"
        );
    }

    #[test]
    fn auth_challenge_response_and_ct_eq_verify_correctly() {
        assert!(ct_eq(b"abcdef", b"abcdef"));
        assert!(!ct_eq(b"abcdef", b"abcdeg"));
        assert!(!ct_eq(b"abc", b"abcd"));

        let token = "a1b2c3d4e5f60718293a4b5c6d7e8f90";
        let nonce = "deadbeefcafebabe0123456789abcdef";
        let valid_proof = hmac_sha256_hex(token.to_uppercase().as_bytes(), nonce.as_bytes());

        assert!(verify_auth_credentials(
            token,
            nonce,
            Some(&valid_proof),
            None
        ));
        assert!(verify_auth_credentials(
            token,
            nonce,
            Some(&valid_proof.to_uppercase()),
            None
        ));
        assert!(!verify_auth_credentials(
            token,
            nonce,
            Some("0000"),
            Some(token)
        ));
        assert!(verify_auth_credentials(
            token,
            nonce,
            None,
            Some(&token.to_uppercase())
        ));
        assert!(!verify_auth_credentials(token, nonce, None, Some("WRONG")));
        assert!(!verify_auth_credentials(token, nonce, None, None));
        assert!(!verify_auth_credentials("", nonce, None, Some("")));
    }

    #[test]
    fn auth_rate_limiter_blocks_after_threshold() {
        let mut limiter = AuthRateLimiter::new();
        let ip = IpAddr::V4(Ipv4Addr::new(192, 168, 1, 50));
        let other_ip = IpAddr::V4(Ipv4Addr::new(192, 168, 1, 51));
        let t0 = Instant::now();

        for i in 0..(MAX_AUTH_FAILURES_PER_IP - 1) {
            let locked = limiter.record_failure(ip, t0 + Duration::from_secs(u64::from(i)));
            assert!(!locked);
            assert!(!limiter.is_limited(ip, t0 + Duration::from_secs(u64::from(i))));
        }

        let lock_at = t0 + Duration::from_secs(u64::from(MAX_AUTH_FAILURES_PER_IP));
        assert!(limiter.record_failure(ip, lock_at));
        assert!(limiter.is_limited(ip, lock_at + Duration::from_secs(1)));
        assert!(!limiter.is_limited(other_ip, lock_at + Duration::from_secs(1)));

        let after_lockout = lock_at + Duration::from_secs(AUTH_LOCKOUT_SECS + 1);
        assert!(!limiter.is_limited(ip, after_lockout));

        assert!(!limiter.record_failure(ip, after_lockout));
        limiter.clear(ip);
        assert!(!limiter.is_limited(ip, after_lockout));
    }

    #[test]
    fn soundboard_types_and_ws_commands_roundtrip() {
        let src_json = serde_json::to_string(&crate::state::InputSource::Soundboard)
            .expect("serialize InputSource::Soundboard");
        assert_eq!(src_json, r#"{"kind":"Soundboard"}"#);
        let src_decoded: crate::state::InputSource =
            serde_json::from_str(&src_json).expect("deserialize InputSource::Soundboard");
        assert_eq!(src_decoded, crate::state::InputSource::Soundboard);

        let clip = crate::state::SfxClip {
            id: "sfx-12345678".to_string(),
            name: "Airhorn".to_string(),
            file_path: "C:/sfx/airhorn.mp3".to_string(),
            volume_db: -3.5,
            color_key: Some("coral".to_string()),
            duration_ms: 1250,
        };
        let mut cfg = MixerConfig::default();
        cfg.sfx_clips.push(clip.clone());
        let cfg_json = serde_json::to_string(&cfg).expect("serialize MixerConfig with sfx_clips");
        let cfg_decoded: MixerConfig =
            serde_json::from_str(&cfg_json).expect("deserialize MixerConfig with sfx_clips");
        assert_eq!(cfg_decoded.sfx_clips, vec![clip]);

        let cmd_trigger: RemoteClientCmd =
            serde_json::from_str(r#"{"op":"TriggerSfx","clip_id":"sfx-12345678"}"#)
                .expect("deserialize TriggerSfx");
        match cmd_trigger {
            RemoteClientCmd::TriggerSfx { clip_id } => assert_eq!(clip_id, "sfx-12345678"),
            _ => panic!("expected TriggerSfx"),
        }

        let cmd_stop: RemoteClientCmd =
            serde_json::from_str(r#"{"op":"StopAllSfx"}"#).expect("deserialize StopAllSfx");
        assert!(matches!(cmd_stop, RemoteClientCmd::StopAllSfx));
    }
}
