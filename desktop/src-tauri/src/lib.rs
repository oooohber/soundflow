pub mod audio;
pub mod config_store;
pub mod lyrics;
pub mod media;
pub mod remote;
pub mod state;
pub mod updater;

use audio::devices::{
    is_third_party_audio_app_device, list_active_audio_apps, list_audio_devices,
};
use audio::engine::AudioEngine;
use config_store::{load_config, save_config};
use media::MediaController;
use parking_lot::RwLock;
use remote::{spawn_remote_services, SharedApp};
use state::{
    AudioAppInfo, AudioDeviceInfo, MediaState, MeterFrame, MixerConfig, RemoteInfo,
};
use std::sync::atomic::AtomicUsize;
use std::sync::Arc;
use tauri::menu::{MenuBuilder, MenuItemBuilder, PredefinedMenuItem};
use tauri::tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent};
use tauri::{AppHandle, Emitter, Manager, State, WebviewUrl, WebviewWindowBuilder};
use tokio::sync::broadcast;
use uuid::Uuid;

#[tauri::command]
fn get_mixer_config(app: State<'_, Arc<SharedApp>>) -> MixerConfig {
    app.config.read().clone()
}

#[tauri::command]
fn update_mixer_config_live(app: State<'_, Arc<SharedApp>>, config: MixerConfig) {
    app.update_config_live(config);
}

#[tauri::command]
fn save_mixer_config(app: State<'_, Arc<SharedApp>>, config: MixerConfig) -> MixerConfig {
    app.save_ui_config(config)
}

#[tauri::command]
fn get_meters(app: State<'_, Arc<SharedApp>>) -> MeterFrame {
    app.engine.get_meters()
}

#[tauri::command]
fn reset_bus_stats(app: State<'_, Arc<SharedApp>>, bus_id: String) {
    app.engine.reset_bus_stats(bus_id);
}

#[tauri::command]
async fn get_audio_devices() -> Vec<AudioDeviceInfo> {
    tokio::task::spawn_blocking(list_audio_devices)
        .await
        .unwrap_or_default()
}

#[tauri::command]
async fn get_audio_apps() -> Vec<AudioAppInfo> {
    tokio::task::spawn_blocking(list_active_audio_apps)
        .await
        .unwrap_or_default()
}

#[tauri::command]
async fn get_live_audio_apps() -> Vec<AudioAppInfo> {
    tokio::task::spawn_blocking(audio::devices::list_live_audio_sessions)
        .await
        .unwrap_or_default()
}

#[tauri::command]
async fn install_vb_cable(app_handle: AppHandle) -> Result<String, String> {
    if std::path::Path::new(r"C:\Program Files\VB\CABLE\VBCABLE_ControlPanel.exe").exists()
        || std::path::Path::new(r"C:\Windows\System32\drivers\vbaudio_cable64_win10.sys").exists()
    {
        return Ok("VB-CABLE já está instalado.".to_string());
    }

    let mut candidates = Vec::new();
    if let Ok(resource_dir) = app_handle.path().resource_dir() {
        candidates.push(resource_dir.join("resources").join("install_vbcable.ps1"));
        candidates.push(resource_dir.join("install_vbcable.ps1"));
    }
    candidates.push(
        std::path::PathBuf::from(env!("CARGO_MANIFEST_DIR"))
            .join("resources")
            .join("install_vbcable.ps1"),
    );
    candidates.push(std::path::PathBuf::from("src-tauri/resources/install_vbcable.ps1"));
    candidates.push(std::path::PathBuf::from("resources/install_vbcable.ps1"));

    let script_path = candidates
        .into_iter()
        .find(|p| p.exists())
        .ok_or_else(|| "Script resources/install_vbcable.ps1 não encontrado.".to_string())?;

    tokio::task::spawn_blocking(move || {
        let mut cmd = std::process::Command::new("powershell.exe");
        cmd.args(["-NoProfile", "-ExecutionPolicy", "Bypass", "-File"])
            .arg(&script_path);
        #[cfg(windows)]
        {
            use std::os::windows::process::CommandExt;
            cmd.creation_flags(0x08000000);
        }
        let output = cmd
            .output()
            .map_err(|e| format!("Falha ao executar powershell.exe: {}", e))?;
        let stdout = String::from_utf8_lossy(&output.stdout).trim().to_string();
        let stderr = String::from_utf8_lossy(&output.stderr).trim().to_string();
        if output.status.success() {
            if !stdout.is_empty() {
                Ok(stdout)
            } else {
                Ok("VB-CABLE instalado com sucesso.".to_string())
            }
        } else {
            let mut details = String::new();
            if !stderr.is_empty() {
                details.push_str(&stderr);
            }
            if !stdout.is_empty() {
                if !details.is_empty() {
                    details.push('\n');
                }
                details.push_str(&stdout);
            }
            if details.is_empty() {
                details = format!("Instalador encerrou com código {:?}", output.status.code());
            }
            Err(details)
        }
    })
    .await
    .map_err(|e| e.to_string())?
}

#[tauri::command]
fn get_media_state(app: State<'_, Arc<SharedApp>>) -> MediaState {
    app.media.get_state()
}

#[tauri::command]
fn control_media(app: State<'_, Arc<SharedApp>>, action: String) -> MediaState {
    app.media.send_command(&action);
    app.media.get_state()
}

#[tauri::command]
fn seek_media(app: State<'_, Arc<SharedApp>>, position_ms: u64) -> MediaState {
    app.media.seek_to(position_ms);
    app.media.get_state()
}

#[tauri::command]
async fn get_lyrics(
    app: State<'_, Arc<SharedApp>>,
    title: String,
    artist: String,
    album: Option<String>,
    duration_ms: Option<u64>,
    target_lang: Option<String>,
) -> Result<state::LyricsPayload, String> {
    Ok(app
        .lyrics
        .fetch_lyrics(
            &title,
            &artist,
            album.as_deref(),
            duration_ms,
            target_lang.as_deref(),
        )
        .await)
}

#[tauri::command]
fn get_remote_info(app: State<'_, Arc<SharedApp>>) -> RemoteInfo {
    app.remote_info()
}

#[tauri::command]
fn regenerate_remote_token(app: State<'_, Arc<SharedApp>>) -> RemoteInfo {
    let new_tok = Uuid::new_v4().simple().to_string().to_uppercase();
    app.apply_mutation(|c| c.remote_token = new_tok);
    app.remote_info()
}

#[tauri::command]
fn set_ui_theme_snapshot(app: State<'_, Arc<SharedApp>>, theme: state::UiThemeSnapshot) {
    app.set_ui_theme(theme);
}

#[cfg(windows)]
fn shell_execute_open(target: &str) {
    use std::ffi::c_void;
    const SW_SHOWNORMAL: i32 = 1;
    #[link(name = "shell32")]
    extern "system" {
        fn ShellExecuteW(
            hwnd: *mut c_void,
            op: *const u16,
            file: *const u16,
            params: *const u16,
            dir: *const u16,
            show_cmd: i32,
        ) -> isize;
    }
    let op: Vec<u16> = "open".encode_utf16().chain(std::iter::once(0)).collect();
    let file: Vec<u16> = target.encode_utf16().chain(std::iter::once(0)).collect();
    unsafe {
        let _ = ShellExecuteW(
            std::ptr::null_mut(),
            op.as_ptr(),
            file.as_ptr(),
            std::ptr::null(),
            std::ptr::null(),
            SW_SHOWNORMAL,
        );
    }
}

#[cfg(not(windows))]
fn shell_execute_open(_target: &str) {}

pub(crate) fn is_safe_external_url(url: &str) -> bool {
    if url.is_empty() || url.len() > 2048 {
        return false;
    }
    if url.chars().any(|c| {
        c.is_whitespace()
            || c.is_ascii_control()
            || matches!(
                c,
                '"' | '\'' | '`' | '<' | '>' | '|' | '&' | ';' | '^' | '%'
            )
    }) {
        return false;
    }
    let lower = url.to_ascii_lowercase();
    let rest = if lower.starts_with("https://") {
        &url[8..]
    } else if lower.starts_with("http://") {
        &url[7..]
    } else {
        return false;
    };
    let authority = rest.split(['/', '?', '#']).next().unwrap_or("");
    let host = if let Some(after_open) = authority.strip_prefix('[') {
        match after_open.find(']') {
            Some(end) if end > 0 => &after_open[..end],
            _ => return false,
        }
    } else {
        authority.split(':').next().unwrap_or("")
    };
    !host.is_empty()
}

#[tauri::command]
fn open_windows_volume_mixer() {
    shell_execute_open("ms-settings:apps-volume");
}

#[tauri::command]
fn get_startup_enabled() -> bool {
    audio::routing::get_windows_startup_enabled()
}

#[tauri::command]
fn set_startup_enabled(enabled: bool) -> Result<bool, String> {
    audio::routing::set_windows_startup_enabled(enabled)
}

#[tauri::command]
fn get_app_version() -> String {
    env!("CARGO_PKG_VERSION").to_string()
}

#[tauri::command]
async fn check_for_updates(url: String) -> Result<state::UpdateCheckResult, String> {
    updater::check_desktop_update(&url).await
}

#[tauri::command]
async fn install_update(
    app: AppHandle,
    allow_exit: State<'_, Arc<std::sync::atomic::AtomicBool>>,
    url: String,
    sha256: Option<String>,
) -> Result<(), String> {
    updater::download_and_launch_update(&url, sha256.as_deref()).await?;
    allow_exit.store(true, std::sync::atomic::Ordering::Release);
    app.exit(0);
    Ok(())
}

#[tauri::command]
fn open_external_url(url: String) {
    let trimmed = url.trim();
    if is_safe_external_url(trimmed) {
        shell_execute_open(trimmed);
    }
}

#[tauri::command]
async fn check_audio_health(
    app: State<'_, Arc<SharedApp>>,
) -> Result<state::AudioHealthReport, String> {
    let cfg = app.config.read().clone();
    tokio::task::spawn_blocking(move || audio::health::check_windows_audio_health(&cfg))
        .await
        .map_err(|e| e.to_string())
}

#[tauri::command]
async fn fix_windows_audio_defaults(
    app: State<'_, Arc<SharedApp>>,
) -> Result<state::AudioHealthReport, String> {
    let cfg = app.config.read().clone();
    tokio::task::spawn_blocking(move || audio::health::fix_windows_audio_defaults(&cfg))
        .await
        .map_err(|e| e.to_string())?
}

fn is_virtual_endpoint_name(name: &str) -> bool {
    let l = name.to_lowercase();
    if l.contains("patchd") {
        return false;
    }
    l.contains("voicemeeter")
        || l.contains("vb-audio")
        || l.contains("cable")
        || l.contains("virtual")
}

fn is_patchd_endpoint(name: &str) -> bool {
    name.to_lowercase().contains("patchd")
}

fn is_valid_virtual_bus_endpoint(name: &str, hide_third_party: bool) -> bool {
    let l = name.to_lowercase();
    if l.contains("patchd") || l.contains("16ch") || l.contains("16 ch") {
        return false;
    }
    if hide_third_party && is_third_party_audio_app_device(name) {
        return false;
    }
    l.contains("vb-audio")
        || l.contains("cable input")
        || l.contains("hi-fi cable")
        || l.contains("cable-a")
        || l.contains("cable-b")
        || l.contains("cable-c")
        || l.contains("cable-d")
        || l.contains("voicemeeter")
        || l.contains("virtual audio cable")
}

fn bus_endpoint_priority(name: &str) -> u8 {
    let l = name.to_lowercase();
    if l.contains("hi-fi cable")
        || l.contains("cable-a")
        || l.contains("cable-b")
        || l.contains("cable-c")
        || l.contains("cable-d")
    {
        1
    } else if l.contains("cable input")
        || (l.contains("vb-audio virtual cable") && !l.contains("16ch") && !l.contains("16 ch"))
    {
        0
    } else if l.contains("virtual audio cable") {
        2
    } else if l.contains("voicemeeter") {
        3
    } else {
        4
    }
}

pub fn auto_patch_config(cfg: &mut MixerConfig, force_all: bool) {
    let devices = list_audio_devices();
    let apps = list_active_audio_apps();
    auto_patch_config_with_snapshot(cfg, &devices, &apps, force_all);
}

pub(crate) fn auto_patch_config_with_snapshot(
    cfg: &mut MixerConfig,
    devices: &[AudioDeviceInfo],
    apps: &[AudioAppInfo],
    force_all: bool,
) {
    let hide_tp = cfg.hide_third_party_audio_devices;
    let is_allowed_device =
        |d: &AudioDeviceInfo| !hide_tp || !is_third_party_audio_app_device(&d.name);
    let capture_devs: Vec<_> = devices.iter().filter(|d| d.kind == "capture").cloned().collect();
    let render_devs: Vec<_> = devices.iter().filter(|d| d.kind == "render").cloned().collect();
    let allowed_caps: Vec<_> = capture_devs
        .iter()
        .filter(|d| is_allowed_device(d))
        .cloned()
        .collect();
    let allowed_renders: Vec<_> = render_devs
        .iter()
        .filter(|d| is_allowed_device(d))
        .cloned()
        .collect();

    // 1. HW Outputs: prefer physical hardware endpoints (not virtual cables)
    let physical_renders: Vec<_> = allowed_renders
        .iter()
        .filter(|d| !is_virtual_endpoint_name(&d.name))
        .cloned()
        .collect();

    // Clean stale Patchd references and auto-promote paired active Fuxi-H3/default output
    for (idx, hw) in cfg.hw_outputs.iter_mut().enumerate() {
        hw.extra_devices
            .retain(|e| !is_patchd_endpoint(&e.device_name));
        if hw.device_id.is_some() && is_patchd_endpoint(&hw.device_name) {
            hw.device_id = None;
            hw.device_name = "Select output...".to_string();
        }
        if let Some(old_id) = hw.device_id.clone() {
            let old_active = render_devs.iter().any(|d| d.id.eq_ignore_ascii_case(&old_id));
            if !old_active {
                let old_name = hw.device_name.clone();
                let is_fuxi = old_name.to_lowercase().contains("fuxi");
                let replacement = physical_renders
                    .iter()
                    .find(|d| {
                        hw.extra_devices
                            .iter()
                            .any(|e| e.device_id.eq_ignore_ascii_case(&d.id))
                    })
                    .or_else(|| {
                        is_fuxi
                            .then(|| {
                                physical_renders
                                    .iter()
                                    .find(|d| d.name.to_lowercase().contains("fuxi"))
                            })
                            .flatten()
                    })
                    .or_else(|| {
                        (idx == 0)
                            .then(|| physical_renders.iter().find(|d| d.is_default))
                            .flatten()
                    });
                if let Some(dev) = replacement {
                    if !is_patchd_endpoint(&old_name)
                        && !hw
                            .extra_devices
                            .iter()
                            .any(|e| e.device_id.eq_ignore_ascii_case(&old_id))
                    {
                        hw.extra_devices.push(state::OutputDeviceRef {
                            device_id: old_id,
                            device_name: old_name,
                        });
                    }
                    hw.extra_devices
                        .retain(|e| !e.device_id.eq_ignore_ascii_case(&dev.id));
                    hw.device_id = Some(dev.id.clone());
                    hw.device_name = dev.name.clone();
                }
            }
        }
    }

    // Clean stale Patchd references and auto-promote paired active Fuxi-H3/default mic on inputs
    let physical_caps: Vec<_> = allowed_caps
        .iter()
        .filter(|d| !is_virtual_endpoint_name(&d.name))
        .cloned()
        .collect();

    for ch in &mut cfg.inputs {
        ch.extra_sources.retain(|s| match s {
            state::InputSource::HardwareMic { device_name, .. }
            | state::InputSource::SystemLoopback { device_name, .. } => {
                !is_patchd_endpoint(device_name)
            }
            _ => true,
        });
        let clear_primary = match &ch.source {
            state::InputSource::HardwareMic { device_name, .. }
            | state::InputSource::SystemLoopback { device_name, .. } => {
                is_patchd_endpoint(device_name)
            }
            _ => false,
        };
        if clear_primary {
            ch.source = state::InputSource::None;
        }
        if let state::InputSource::HardwareMic {
            device_id,
            device_name,
        } = ch.source.clone()
        {
            let active = capture_devs
                .iter()
                .any(|d| d.id.eq_ignore_ascii_case(&device_id));
            if !active {
                let is_fuxi = device_name.to_lowercase().contains("fuxi");
                let replacement = physical_caps
                    .iter()
                    .find(|d| {
                        ch.extra_sources.iter().any(|s| match s {
                            state::InputSource::HardwareMic { device_id: eid, .. } => {
                                eid.eq_ignore_ascii_case(&d.id)
                            }
                            _ => false,
                        })
                    })
                    .or_else(|| {
                        is_fuxi
                            .then(|| {
                                physical_caps
                                    .iter()
                                    .find(|d| d.name.to_lowercase().contains("fuxi"))
                            })
                            .flatten()
                    })
                    .or_else(|| physical_caps.iter().find(|d| d.is_default));
                if let Some(dev) = replacement {
                    let already = ch.extra_sources.iter().any(|s| match s {
                        state::InputSource::HardwareMic { device_id: eid, .. } => {
                            eid.eq_ignore_ascii_case(&device_id)
                        }
                        _ => false,
                    });
                    if !already {
                        ch.extra_sources.push(state::InputSource::HardwareMic {
                            device_id,
                            device_name,
                        });
                    }
                    ch.extra_sources.retain(|s| match s {
                        state::InputSource::HardwareMic { device_id: eid, .. } => {
                            !eid.eq_ignore_ascii_case(&dev.id)
                        }
                        _ => true,
                    });
                    ch.source = state::InputSource::HardwareMic {
                        device_id: dev.id.clone(),
                        device_name: dev.name.clone(),
                    };
                }
            }
        }
    }

    if let Some(hw1) = cfg.hw_outputs.get_mut(0) {
        if force_all || hw1.device_id.is_none() {
            let chosen = physical_renders
                .iter()
                .find(|d| d.name.to_lowercase().contains("fuxi"))
                .or_else(|| physical_renders.iter().find(|d| d.is_default))
                .or_else(|| physical_renders.first())
                .or_else(|| allowed_renders.iter().find(|d| d.is_default));
            if let Some(dev) = chosen {
                hw1.device_id = Some(dev.id.clone());
                hw1.device_name = dev.name.clone();
                // Auto-pair 2nd device if matching wireless/wired headset name exists
                let brand_token = dev
                    .name
                    .to_lowercase()
                    .contains("fuxi")
                    .then_some("fuxi");
                if let Some(tok) = brand_token {
                    for other in &physical_renders {
                        if other.id != dev.id
                            && other.name.to_lowercase().contains(tok)
                            && !hw1.extra_devices.iter().any(|x| x.device_id == other.id)
                        {
                            hw1.extra_devices.push(state::OutputDeviceRef {
                                device_id: other.id.clone(),
                                device_name: other.name.clone(),
                            });
                        }
                    }
                }
            }
        }
    }

    let used_hw1_ids: Vec<String> = cfg
        .hw_outputs
        .first()
        .map(|h| {
            h.device_id
                .iter()
                .cloned()
                .chain(h.extra_devices.iter().map(|e| e.device_id.clone()))
                .collect()
        })
        .unwrap_or_default();

    if let Some(hw2) = cfg.hw_outputs.get_mut(1) {
        if force_all || hw2.device_id.is_none() {
            let chosen = physical_renders
                .iter()
                .find(|d| !used_hw1_ids.contains(&d.id));
            if let Some(dev) = chosen {
                hw2.device_id = Some(dev.id.clone());
                hw2.device_name = dev.name.clone();
            }
        }
    }

    // 2. Virtual Buses 1..3: pick distinct virtual render endpoints unused by HW outputs
    let mut used_render_ids: Vec<String> = cfg
        .hw_outputs
        .iter()
        .flat_map(|h| {
            h.device_id
                .iter()
                .cloned()
                .chain(h.extra_devices.iter().map(|e| e.device_id.clone()))
        })
        .collect();

    let virtual_renders: Vec<_> = allowed_renders
        .iter()
        .filter(|d| {
            let l = d.name.to_lowercase();
            is_virtual_endpoint_name(&d.name) && !l.contains("16ch") && !l.contains("16 ch")
        })
        .cloned()
        .collect();

    let mut valid_bus_renders: Vec<_> = render_devs
        .iter()
        .filter(|d| is_valid_virtual_bus_endpoint(&d.name, hide_tp))
        .cloned()
        .collect();
    valid_bus_renders.sort_by_key(|d| bus_endpoint_priority(&d.name));

    for bus in &mut cfg.buses {
        if let Some(ref id) = bus.device_id {
            let matched_dev = render_devs.iter().find(|d| &d.id == id);
            let missing = matched_dev.is_none();
            let l = bus.device_name.to_lowercase();
            let is_hidden_tp = hide_tp
                && (is_third_party_audio_app_device(&bus.device_name)
                    || matched_dev
                        .map(|d| is_third_party_audio_app_device(&d.name))
                        .unwrap_or(false));
            if is_patchd_endpoint(&bus.device_name)
                || l.contains("16ch")
                || l.contains("16 ch")
                || is_hidden_tp
                || missing
            {
                bus.device_id = None;
                bus.device_name = "Select virtual bus...".to_string();
            }
        }
    }

    for bus in &mut cfg.buses {
        if !force_all && bus.device_id.is_some() {
            if let Some(ref id) = bus.device_id {
                used_render_ids.push(id.clone());
            }
            continue;
        }
        let chosen = valid_bus_renders
            .iter()
            .find(|d| !used_render_ids.contains(&d.id));
        if let Some(dev) = chosen {
            bus.device_id = Some(dev.id.clone());
            bus.device_name = dev.name.clone();
            used_render_ids.push(dev.id.clone());
        } else {
            bus.device_id = None;
            bus.device_name = "Select virtual bus...".to_string();
        }
    }

    // 3. Ensure standard 5 starter strips exist when auto-patching all
    if force_all {
        let needed_names = ["MIC", "BROWSER", "GAME", "DISCORD", "DESKTOP"];
        for (idx, name) in needed_names.iter().enumerate() {
            if !cfg.inputs.iter().any(|c| c.name.eq_ignore_ascii_case(name)) {
                cfg.inputs.push(state::ChannelStripConfig {
                    id: format!("in-auto-{}", idx + 1),
                    name: (*name).to_string(),
                    source: state::InputSource::None,
                    extra_sources: vec![],
                    app_mix: std::collections::HashMap::new(),
                    route_gains: std::collections::HashMap::new(),
                    volume_db: 0.0,
                    muted: false,
                    solo: false,
                    fx_enabled: idx == 0,
                    hw_routes: if idx == 0 { vec![] } else { vec!["hw-1".to_string()] },
                    bus_routes: if idx == 0 { vec!["bus-1".to_string()] } else { vec![] },
                    dsp_chain: vec![],
                    active_persona: None,
                });
            }
        }
    }

    let mut used_loopback_devs = used_render_ids.clone();
    let mut used_pids: Vec<u32> = Vec::new();
    for ch in &cfg.inputs {
        if let state::InputSource::AppProcess { pid, .. } = ch.source {
            used_pids.push(pid);
        }
        if let state::InputSource::SystemLoopback { ref device_id, .. } = ch.source {
            used_loopback_devs.push(device_id.clone());
        }
    }

    // Never keep an input channel looping back an active output/bus render endpoint (e.g. BUS 1 CABLE Input)
    for ch in &mut cfg.inputs {
        if let state::InputSource::SystemLoopback { ref device_id, .. } = ch.source {
            if used_render_ids
                .iter()
                .any(|id| id.eq_ignore_ascii_case(device_id))
            {
                ch.source = state::InputSource::None;
            }
        }
        ch.extra_sources.retain(|src| match src {
            state::InputSource::SystemLoopback { device_id, .. } => !used_render_ids
                .iter()
                .any(|id| id.eq_ignore_ascii_case(device_id)),
            _ => true,
        });
    }

    // 4. Patch every Input channel cleanly (never feeding an output device back into itself!)
    for ch in &mut cfg.inputs {
        if matches!(ch.source, state::InputSource::Soundboard)
            || ch
                .extra_sources
                .iter()
                .any(|s| matches!(s, state::InputSource::Soundboard))
        {
            continue;
        }
        if !force_all && !matches!(ch.source, state::InputSource::None) {
            continue;
        }
        let n = ch.name.to_lowercase();
        if n.contains("mic") {
            let chosen = physical_caps
                .iter()
                .find(|d| d.name.to_lowercase().contains("fuxi"))
                .or_else(|| physical_caps.iter().find(|d| d.is_default))
                .or_else(|| physical_caps.first())
                .or_else(|| allowed_caps.first());
            if let Some(dev) = chosen {
                ch.source = state::InputSource::HardwareMic {
                    device_id: dev.id.clone(),
                    device_name: dev.name.clone(),
                };
                if dev.name.to_lowercase().contains("fuxi") {
                    for other in &physical_caps {
                        if other.id != dev.id && other.name.to_lowercase().contains("fuxi") {
                            let already = ch.extra_sources.iter().any(|s| match s {
                                state::InputSource::HardwareMic { device_id, .. } => device_id == &other.id,
                                _ => false,
                            });
                            if !already {
                                ch.extra_sources.push(state::InputSource::HardwareMic {
                                    device_id: other.id.clone(),
                                    device_name: other.name.clone(),
                                });
                            }
                        }
                    }
                }
            }
        } else if n.contains("browser") || n.contains("music") || n.contains("spotify") {
            if let Some(app) = apps.iter().find(|a| {
                let p = a.process_name.to_lowercase();
                a.is_open
                    && a.pid > 0
                    && !used_pids.contains(&a.pid)
                    && (p.contains("chrome")
                        || p.contains("msedge")
                        || p.contains("brave")
                        || p.contains("firefox")
                        || p.contains("opera")
                        || p.contains("spotify"))
            }) {
                ch.source = state::InputSource::AppProcess {
                    pid: app.pid,
                    process_name: app.process_name.clone(),
                    display_name: app.display_name.clone(),
                };
                used_pids.push(app.pid);
            } else if let Some(dev) = virtual_renders.iter().find(|d| !used_loopback_devs.contains(&d.id)) {
                ch.source = state::InputSource::SystemLoopback {
                    device_id: dev.id.clone(),
                    device_name: dev.name.clone(),
                };
                used_loopback_devs.push(dev.id.clone());
            }
        } else if n.contains("game") || n.contains("jogo") {
            if let Some(app) = apps.iter().find(|a| {
                let p = a.process_name.to_lowercase();
                a.is_open
                    && a.pid > 0
                    && !used_pids.contains(&a.pid)
                    && (p.contains("valorant")
                        || p.contains("cs2")
                        || p.contains("fortnite")
                        || p.contains("league")
                        || p.contains("apex")
                        || p.contains("overwatch")
                        || p.contains("dota")
                        || p.contains("gta")
                        || p.contains("minecraft"))
            }) {
                ch.source = state::InputSource::AppProcess {
                    pid: app.pid,
                    process_name: app.process_name.clone(),
                    display_name: app.display_name.clone(),
                };
                used_pids.push(app.pid);
            } else if let Some(dev) = virtual_renders.iter().find(|d| !used_loopback_devs.contains(&d.id)) {
                ch.source = state::InputSource::SystemLoopback {
                    device_id: dev.id.clone(),
                    device_name: dev.name.clone(),
                };
                used_loopback_devs.push(dev.id.clone());
            }
        } else if n.contains("discord") || n.contains("comm") || n.contains("voice") {
            if let Some(app) = apps.iter().find(|a| {
                let p = a.process_name.to_lowercase();
                a.is_open
                    && a.pid > 0
                    && !used_pids.contains(&a.pid)
                    && (p.contains("discord")
                        || p.contains("teamspeak")
                        || p.contains("zoom")
                        || p.contains("teams")
                        || p.contains("skype"))
            }) {
                ch.source = state::InputSource::AppProcess {
                    pid: app.pid,
                    process_name: app.process_name.clone(),
                    display_name: app.display_name.clone(),
                };
                used_pids.push(app.pid);
            } else if let Some(dev) = virtual_renders
                .iter()
                .find(|d| !used_loopback_devs.contains(&d.id) && d.name.to_lowercase().contains("comm"))
                .or_else(|| virtual_renders.iter().find(|d| !used_loopback_devs.contains(&d.id)))
            {
                ch.source = state::InputSource::SystemLoopback {
                    device_id: dev.id.clone(),
                    device_name: dev.name.clone(),
                };
                used_loopback_devs.push(dev.id.clone());
            }
        } else if let Some(dev) = virtual_renders
            .iter()
            .find(|d| !used_loopback_devs.contains(&d.id) && d.name.to_lowercase().contains("desktop"))
            .or_else(|| virtual_renders.iter().find(|d| !used_loopback_devs.contains(&d.id)))
        {
            ch.source = state::InputSource::SystemLoopback {
                device_id: dev.id.clone(),
                device_name: dev.name.clone(),
            };
            used_loopback_devs.push(dev.id.clone());
        }
    }
}

#[tauri::command]
async fn set_app_audio_output(
    pid: Option<u32>,
    process_name: Option<String>,
    registry_key: Option<String>,
    device_id: Option<String>,
) -> Result<Vec<AudioAppInfo>, String> {
    tokio::task::spawn_blocking(move || {
        audio::routing::set_app_windows_audio_output(
            pid,
            process_name.as_deref(),
            registry_key.as_deref(),
            device_id.as_deref(),
        )?;
        std::thread::sleep(std::time::Duration::from_millis(60));
        Ok(list_active_audio_apps())
    })
    .await
    .map_err(|e| e.to_string())?
}

#[tauri::command]
async fn set_app_session_volume(
    process_name: String,
    volume: Option<f32>,
    muted: Option<bool>,
) -> Result<(), String> {
    tokio::task::spawn_blocking(move || {
        audio::devices::set_app_session_volume(&process_name, volume, muted)
    })
    .await
    .map_err(|e| e.to_string())?
}

#[tauri::command]
async fn create_channel_for_app(
    app: State<'_, Arc<SharedApp>>,
    process_name: String,
    display_name: String,
    pid: Option<u32>,
    registry_key: Option<String>,
    silent_sink_id: Option<String>,
) -> Result<(MixerConfig, Vec<AudioAppInfo>), String> {
    let clean_proc = process_name.trim().to_string();
    if clean_proc.is_empty() {
        return Err("Missing process name".to_string());
    }
    let clean_sink = silent_sink_id
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty());
    let valid_pid = pid.filter(|&p| p > 0);
    let exe_key = clean_proc.to_lowercase();

    let updated_cfg = app.apply_mutation(|cfg| {
        if let Some(ref sink) = clean_sink {
            cfg.silent_sink_device_id = Some(sink.clone());
        }

        // Preserve any previous per-app gain/mute entry when spinning out to a solo channel
        let mut carried_mix: Option<state::AppMixEntry> = None;
        for ch in &mut cfg.inputs {
            if let Some(entry) = ch.app_mix.remove(&exe_key) {
                carried_mix = Some(entry);
            }
        }

        cfg.lasso_rules
            .retain(|r| !r.process_name.eq_ignore_ascii_case(&clean_proc));

        for ch in &mut cfg.inputs {
            ch.extra_sources.retain(|s| match s {
                state::InputSource::AppProcess {
                    process_name: pn, ..
                } => !pn.eq_ignore_ascii_case(&clean_proc),
                _ => true,
            });
            let remove_primary = match &ch.source {
                state::InputSource::AppProcess {
                    process_name: pn, ..
                } => pn.eq_ignore_ascii_case(&clean_proc),
                _ => false,
            };
            if remove_primary {
                ch.source = if !ch.extra_sources.is_empty() {
                    ch.extra_sources.remove(0)
                } else {
                    state::InputSource::None
                };
            }
        }

        let new_id = format!("in-app-{}", &Uuid::new_v4().simple().to_string()[..8]);
        let clean_name: String = {
            let s: String = display_name.trim().to_uppercase().chars().take(14).collect();
            if s.is_empty() {
                "APP".to_string()
            } else {
                s
            }
        };
        let mut new_app_mix = std::collections::HashMap::new();
        if let Some(entry) = carried_mix {
            new_app_mix.insert(exe_key.clone(), entry);
        }
        let new_source = if let Some(p) = valid_pid {
            state::InputSource::AppProcess {
                pid: p,
                process_name: clean_proc.clone(),
                display_name: display_name.clone(),
            }
        } else {
            state::InputSource::None
        };
        let default_hw = cfg
            .hw_outputs
            .first()
            .map(|h| vec![h.id.clone()])
            .unwrap_or_default();

        cfg.inputs.push(state::ChannelStripConfig {
            id: new_id.clone(),
            name: clean_name,
            source: new_source,
            extra_sources: vec![],
            app_mix: new_app_mix,
            route_gains: std::collections::HashMap::new(),
            volume_db: 0.0,
            muted: false,
            solo: false,
            fx_enabled: true,
            hw_routes: default_hw,
            bus_routes: vec![],
            dsp_chain: vec![],
            active_persona: None,
        });

        cfg.lasso_rules.push(state::LassoRule {
            process_name: clean_proc.clone(),
            display_name: display_name.clone(),
            channel_id: new_id,
            registry_key: registry_key.clone(),
        });
    });

    let cfg_for_sink = updated_cfg.clone();
    let apps = tokio::task::spawn_blocking(move || {
        if let Some(p) = valid_pid {
            let devs = list_audio_devices();
            let effective_sink = clean_sink
                .or_else(|| audio::watcher::pick_best_silent_sink(&cfg_for_sink, &devs));
            if let Some(ref sink) = effective_sink {
                let _ = audio::routing::set_app_windows_audio_output(
                    Some(p),
                    Some(&clean_proc),
                    registry_key.as_deref(),
                    Some(sink),
                );
                std::thread::sleep(std::time::Duration::from_millis(60));
            }
        }
        list_active_audio_apps()
    })
    .await
    .map_err(|e| e.to_string())?;

    Ok((updated_cfg, apps))
}

#[tauri::command]
async fn set_lasso_rule(
    app: State<'_, Arc<SharedApp>>,
    process_name: String,
    display_name: String,
    pid: Option<u32>,
    registry_key: Option<String>,
    channel_id: Option<String>,
    silent_sink_id: Option<String>,
) -> Result<(MixerConfig, Vec<AudioAppInfo>), String> {
    let clean_proc = process_name.trim().to_string();
    if clean_proc.is_empty() {
        return Err("Missing process name".to_string());
    }
    let clean_ch = channel_id
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty());
    let clean_sink = silent_sink_id
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty());
    let valid_pid = pid.filter(|&p| p > 0);

    let updated_cfg = app.apply_mutation(|cfg| {
        if let Some(ref sink) = clean_sink {
            cfg.silent_sink_device_id = Some(sink.clone());
        }

        cfg.lasso_rules
            .retain(|r| !r.process_name.eq_ignore_ascii_case(&clean_proc));
        if let Some(ref ch_id) = clean_ch {
            cfg.lasso_rules.push(state::LassoRule {
                process_name: clean_proc.clone(),
                display_name: display_name.clone(),
                channel_id: ch_id.clone(),
                registry_key: registry_key.clone(),
            });
        }

        // Remove existing AppProcess for this exe from all channels
        for ch in &mut cfg.inputs {
            ch.extra_sources.retain(|s| match s {
                state::InputSource::AppProcess {
                    process_name: pn, ..
                } => !pn.eq_ignore_ascii_case(&clean_proc),
                _ => true,
            });
            let remove_primary = match &ch.source {
                state::InputSource::AppProcess {
                    process_name: pn, ..
                } => pn.eq_ignore_ascii_case(&clean_proc),
                _ => false,
            };
            if remove_primary {
                ch.source = if !ch.extra_sources.is_empty() {
                    ch.extra_sources.remove(0)
                } else {
                    state::InputSource::None
                };
            }
        }

        // Attach immediately if app is currently running
        if let (Some(ref ch_id), Some(p)) = (&clean_ch, valid_pid) {
            if let Some(target) = cfg.inputs.iter_mut().find(|c| &c.id == ch_id) {
                let new_src = state::InputSource::AppProcess {
                    pid: p,
                    process_name: clean_proc.clone(),
                    display_name: display_name.clone(),
                };
                if matches!(target.source, state::InputSource::None) {
                    target.source = new_src;
                } else {
                    target.extra_sources.push(new_src);
                }
            }
        }
    });

    let cfg_for_sink = updated_cfg.clone();
    let apps = tokio::task::spawn_blocking(move || {
        let mut did_route = false;
        if clean_ch.is_some() {
            if let Some(p) = valid_pid {
                let devs = list_audio_devices();
                let effective_sink = clean_sink
                    .or_else(|| audio::watcher::pick_best_silent_sink(&cfg_for_sink, &devs));
                if let Some(ref sink) = effective_sink {
                    let _ = audio::routing::set_app_windows_audio_output(
                        Some(p),
                        Some(&clean_proc),
                        registry_key.as_deref(),
                        Some(sink),
                    );
                    did_route = true;
                }
            }
        } else {
            let persisted = audio::routing::list_persisted_audio_apps();
            let mut keys: Vec<String> = Vec::new();
            if let Some(rk) = registry_key.filter(|s| !s.trim().is_empty()) {
                keys.push(rk);
            }
            for item in &persisted {
                if item.process_name.eq_ignore_ascii_case(&clean_proc)
                    && !keys.contains(&item.registry_key)
                {
                    keys.push(item.registry_key.clone());
                }
            }
            if keys.is_empty() {
                let _ = audio::routing::set_app_windows_audio_output(
                    valid_pid,
                    Some(&clean_proc),
                    None,
                    None,
                );
            } else {
                for rk in &keys {
                    let _ = audio::routing::set_app_windows_audio_output(
                        valid_pid,
                        Some(&clean_proc),
                        Some(rk.as_str()),
                        None,
                    );
                }
            }
            did_route = true;
        }
        if did_route {
            std::thread::sleep(std::time::Duration::from_millis(60));
        }
        list_active_audio_apps()
    })
    .await
    .map_err(|e| e.to_string())?;

    Ok((updated_cfg, apps))
}

#[tauri::command]
async fn open_lyrics_window(
    app_handle: AppHandle,
    always_on_top: Option<bool>,
) -> Result<(), String> {
    if let Some(win) = app_handle.get_webview_window("lyrics") {
        let _ = win.unminimize();
        let _ = win.show();
        let _ = win.set_focus();
        let _ = app_handle.emit_to("main", "lyrics-window-state", true);
        return Ok(());
    }

    WebviewWindowBuilder::new(
        &app_handle,
        "lyrics",
        WebviewUrl::App("index.html".into()),
    )
    .title("SoundFlow — Letra")
    .inner_size(520.0, 720.0)
    .min_inner_size(360.0, 460.0)
    .resizable(true)
    .decorations(true)
    .always_on_top(always_on_top.unwrap_or(false))
    .background_color(tauri::window::Color(11, 14, 20, 255))
    .build()
    .map_err(|e| e.to_string())?;

    let _ = app_handle.emit_to("main", "lyrics-window-state", true);
    Ok(())
}

#[tauri::command]
async fn focus_lyrics_window_if_open(app_handle: AppHandle) -> bool {
    if let Some(win) = app_handle.get_webview_window("lyrics") {
        let _ = win.unminimize();
        let _ = win.show();
        let _ = win.set_focus();
        true
    } else {
        false
    }
}

#[tauri::command]
async fn dock_lyrics_window(app_handle: AppHandle) -> Result<(), String> {
    let _ = app_handle.emit_to("main", "dock-lyrics", ());
    if let Some(main_win) = app_handle.get_webview_window("main") {
        let _ = main_win.unminimize();
        let _ = main_win.show();
        let _ = main_win.set_focus();
    }
    if let Some(win) = app_handle.get_webview_window("lyrics") {
        win.close().map_err(|e| e.to_string())?;
    }
    Ok(())
}

#[tauri::command]
async fn set_lyrics_always_on_top(
    app_handle: AppHandle,
    always_on_top: bool,
) -> Result<bool, String> {
    if let Some(win) = app_handle.get_webview_window("lyrics") {
        win.set_always_on_top(always_on_top)
            .map_err(|e| e.to_string())?;
        Ok(always_on_top)
    } else {
        Ok(false)
    }
}

#[tauri::command]
async fn set_lyrics_window_title(
    app_handle: AppHandle,
    title: String,
) -> Result<(), String> {
    if let Some(win) = app_handle.get_webview_window("lyrics") {
        win.set_title(&title).map_err(|e| e.to_string())?;
    }
    Ok(())
}

pub fn ensure_sfx_channel_in_config(cfg: &mut MixerConfig) {
    let has_sfx = cfg.inputs.iter().any(|ch| {
        matches!(ch.source, state::InputSource::Soundboard)
            || ch
                .extra_sources
                .iter()
                .any(|s| matches!(s, state::InputSource::Soundboard))
    });
    if has_sfx {
        return;
    }
    let id = format!("in-sfx-{}", &Uuid::new_v4().simple().to_string()[..6]);
    let hw_routes = cfg
        .hw_outputs
        .first()
        .map(|h| vec![h.id.clone()])
        .unwrap_or_default();
    cfg.inputs.push(state::ChannelStripConfig {
        id,
        name: "SFX".to_string(),
        source: state::InputSource::Soundboard,
        extra_sources: vec![],
        app_mix: std::collections::HashMap::new(),
        route_gains: std::collections::HashMap::new(),
        volume_db: 0.0,
        muted: false,
        solo: false,
        fx_enabled: true,
        hw_routes,
        bus_routes: vec![],
        dsp_chain: vec![],
        active_persona: None,
    });
}

#[tauri::command]
async fn add_sfx_clip(
    app: State<'_, Arc<SharedApp>>,
    name: Option<String>,
    file_name: String,
    data_b64: Option<String>,
    source_path: Option<String>,
    volume_db: Option<f32>,
    color_key: Option<String>,
) -> Result<MixerConfig, String> {
    let vol = volume_db.unwrap_or(0.0);
    let storage_dir = audio::soundboard::sfx_storage_dir();
    let (clip, decoded) = tokio::task::spawn_blocking(move || {
        if let Some(b64) = data_b64 {
            let trimmed = b64.trim();
            let max_b64 = (audio::soundboard::MAX_SFX_FILE_BYTES / 3 + 1) * 4 + 16;
            if trimmed.len() > max_b64 {
                return Err(format!(
                    "SFX file exceeds maximum allowed size ({} MB)",
                    audio::soundboard::MAX_SFX_FILE_BYTES / (1024 * 1024)
                ));
            }
            let bytes = base64::Engine::decode(
                &base64::engine::general_purpose::STANDARD,
                trimmed,
            )
            .map_err(|e| format!("Invalid base64 audio payload: {}", e))?;
            audio::soundboard::import_clip_from_bytes(
                name.as_deref(),
                &file_name,
                &bytes,
                vol,
                color_key,
                &storage_dir,
            )
        } else if let Some(src_path) = source_path {
            audio::soundboard::import_clip_from_path(
                name.as_deref(),
                std::path::Path::new(src_path.trim()),
                vol,
                color_key,
                &storage_dir,
            )
        } else {
            Err("Provide either data_b64 or source_path".to_string())
        }
    })
    .await
    .map_err(|e| e.to_string())??;

    app.soundboard.insert_cached(clip.id.clone(), decoded);
    let updated = app.apply_mutation(|cfg| {
        cfg.sfx_clips.push(clip);
        ensure_sfx_channel_in_config(cfg);
    });
    Ok(updated)
}

#[tauri::command]
async fn remove_sfx_clip(
    app: State<'_, Arc<SharedApp>>,
    clip_id: String,
) -> Result<MixerConfig, String> {
    let mut removed_path: Option<String> = None;
    let updated = app.apply_mutation(|cfg| {
        if let Some(pos) = cfg.sfx_clips.iter().position(|c| c.id == clip_id) {
            removed_path = Some(cfg.sfx_clips.remove(pos).file_path);
        }
    });
    app.soundboard.remove_cached(&clip_id);
    if let Some(path) = removed_path {
        let storage_dir = audio::soundboard::sfx_storage_dir();
        let _ = tokio::task::spawn_blocking(move || {
            audio::soundboard::delete_managed_clip_file(&path, &storage_dir);
        })
        .await;
    }
    Ok(updated)
}

#[tauri::command]
fn update_sfx_clip(
    app: State<'_, Arc<SharedApp>>,
    clip_id: String,
    name: Option<String>,
    volume_db: Option<f32>,
    color_key: Option<String>,
) -> Result<MixerConfig, String> {
    let mut found = false;
    let updated = app.apply_mutation(|cfg| {
        if let Some(clip) = cfg.sfx_clips.iter_mut().find(|c| c.id == clip_id) {
            found = true;
            if let Some(n) = name {
                let trimmed = n.trim();
                if !trimmed.is_empty() {
                    clip.name = trimmed.to_string();
                }
            }
            if let Some(v) = volume_db {
                if v.is_finite() {
                    clip.volume_db = v.clamp(-60.0, 12.0);
                }
            }
            if let Some(ck) = color_key {
                let trimmed = ck.trim();
                clip.color_key = if trimmed.is_empty() {
                    None
                } else {
                    Some(trimmed.to_string())
                };
            }
        }
    });
    if !found {
        return Err(format!("SFX clip not found: {}", clip_id));
    }
    Ok(updated)
}

#[tauri::command]
async fn trigger_sfx_clip(
    app: State<'_, Arc<SharedApp>>,
    clip_id: String,
) -> Result<(), String> {
    let sb = app.soundboard.clone();
    let clips = app.config.read().sfx_clips.clone();
    tokio::task::spawn_blocking(move || sb.trigger(&clip_id, &clips))
        .await
        .map_err(|e| e.to_string())?
}

#[tauri::command]
fn stop_all_sfx(app: State<'_, Arc<SharedApp>>) {
    app.soundboard.stop_all();
}

#[tauri::command]
fn ensure_sfx_input_channel(app: State<'_, Arc<SharedApp>>) -> MixerConfig {
    app.apply_mutation(ensure_sfx_channel_in_config)
}

#[tauri::command]
async fn auto_patch_all(app: State<'_, Arc<SharedApp>>) -> Result<MixerConfig, String> {
    let mut snapshot = app.config.read().clone();
    let patched = tokio::task::spawn_blocking(move || {
        auto_patch_config(&mut snapshot, true);
        snapshot
    })
    .await
    .map_err(|e| e.to_string())?;
    Ok(app.apply_mutation(|c| *c = patched))
}

pub fn build_shared_app() -> Arc<SharedApp> {
    // Run COM device discovery on a dedicated MTA thread so main UI thread stays STA for Tauri/OleInitialize
    let initial = std::thread::spawn(|| {
        let mut cfg = load_config();
        auto_patch_config(&mut cfg, false);
        save_config(&cfg);
        cfg
    })
    .join()
    .expect("audio device initialization failed");

    let soundboard = Arc::new(audio::soundboard::SoundboardPlayer::new());
    let engine = AudioEngine::start(initial.clone(), soundboard.clone());
    {
        let sb_preload = soundboard.clone();
        let clips_preload = initial.sfx_clips.clone();
        if !clips_preload.is_empty() {
            let _ = std::thread::Builder::new()
                .name("sf-sfx-preload".to_string())
                .spawn(move || {
                    sb_preload.preload_clips(&clips_preload);
                });
        }
    }
    let media = MediaController::start();
    let lyrics = lyrics::LyricsService::new();
    let (broadcast_tx, _) = broadcast::channel(128);

    Arc::new(SharedApp {
        config: RwLock::new(initial),
        engine,
        soundboard,
        media,
        lyrics,
        broadcast_tx,
        connected_clients: AtomicUsize::new(0),
        app_handle: RwLock::new(None),
        hotkey_reload: RwLock::new(None),
        ui_theme: RwLock::new(state::UiThemeSnapshot::default()),
    })
}

#[cfg(windows)]
mod single_instance {
    use std::ffi::c_void;
    use std::sync::atomic::{AtomicBool, Ordering};
    use std::sync::Arc;

    const ERROR_ALREADY_EXISTS: u32 = 183;
    const EVENT_MODIFY_STATE: u32 = 0x0002;
    const WAIT_OBJECT_0: u32 = 0;

    #[link(name = "kernel32")]
    extern "system" {
        fn CreateMutexW(
            lp_mutex_attributes: *mut c_void,
            b_initial_owner: i32,
            lp_name: *const u16,
        ) -> *mut c_void;
        fn CreateEventW(
            lp_event_attributes: *mut c_void,
            b_manual_reset: i32,
            b_initial_state: i32,
            lp_name: *const u16,
        ) -> *mut c_void;
        fn OpenEventW(
            dw_desired_access: u32,
            b_inherit_handle: i32,
            lp_name: *const u16,
        ) -> *mut c_void;
        fn SetEvent(h_event: *mut c_void) -> i32;
        fn WaitForSingleObject(h_handle: *mut c_void, dw_milliseconds: u32) -> u32;
        fn GetLastError() -> u32;
        fn CloseHandle(h_object: *mut c_void) -> i32;
    }

    pub const DEFAULT_MUTEX_NAME: &str = "Local\\SoundFlow_SingleInstance_Mutex_v1";
    pub const DEFAULT_WAKE_EVENT_NAME: &str = "Local\\SoundFlow_ShowWindow_Event_v1";

    fn to_wide(s: &str) -> Vec<u16> {
        s.encode_utf16().chain(std::iter::once(0)).collect()
    }

    pub struct InstanceGuard {
        mutex_handle: *mut c_void,
        wake_event_handle: *mut c_void,
    }

    unsafe impl Send for InstanceGuard {}
    unsafe impl Sync for InstanceGuard {}

    impl Drop for InstanceGuard {
        fn drop(&mut self) {
            unsafe {
                if !self.wake_event_handle.is_null() {
                    CloseHandle(self.wake_event_handle);
                }
                if !self.mutex_handle.is_null() {
                    CloseHandle(self.mutex_handle);
                }
            }
        }
    }

    pub enum AcquireResult {
        Primary(InstanceGuard),
        AlreadyRunning,
    }

    pub fn try_acquire(mutex_name: &str, wake_event_name: &str) -> AcquireResult {
        let m_name = to_wide(mutex_name);
        let e_name = to_wide(wake_event_name);
        unsafe {
            let mutex = CreateMutexW(std::ptr::null_mut(), 0, m_name.as_ptr());
            if !mutex.is_null() && GetLastError() == ERROR_ALREADY_EXISTS {
                CloseHandle(mutex);
                return AcquireResult::AlreadyRunning;
            }
            let event = CreateEventW(std::ptr::null_mut(), 0, 0, e_name.as_ptr());
            AcquireResult::Primary(InstanceGuard {
                mutex_handle: mutex,
                wake_event_handle: event,
            })
        }
    }

    pub fn signal_wake(wake_event_name: &str) -> bool {
        let e_name = to_wide(wake_event_name);
        unsafe {
            let ev = OpenEventW(EVENT_MODIFY_STATE, 0, e_name.as_ptr());
            if ev.is_null() {
                return false;
            }
            let ok = SetEvent(ev) != 0;
            CloseHandle(ev);
            ok
        }
    }

    impl InstanceGuard {
        pub fn spawn_wake_listener<F>(&self, stop_flag: Arc<AtomicBool>, on_wake: F)
        where
            F: Fn() + Send + 'static,
        {
            let ev_raw = self.wake_event_handle as usize;
            if ev_raw == 0 {
                return;
            }
            let _ = std::thread::Builder::new()
                .name("sf-single-instance-wake".to_string())
                .spawn(move || {
                    while !stop_flag.load(Ordering::Acquire) {
                        let res = unsafe { WaitForSingleObject(ev_raw as *mut c_void, 250) };
                        if stop_flag.load(Ordering::Acquire) {
                            break;
                        }
                        if res == WAIT_OBJECT_0 {
                            on_wake();
                        }
                    }
                });
        }
    }
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    #[cfg(windows)]
    let instance_guard = match single_instance::try_acquire(
        single_instance::DEFAULT_MUTEX_NAME,
        single_instance::DEFAULT_WAKE_EVENT_NAME,
    ) {
        single_instance::AcquireResult::Primary(guard) => Arc::new(guard),
        single_instance::AcquireResult::AlreadyRunning => {
            single_instance::signal_wake(single_instance::DEFAULT_WAKE_EVENT_NAME);
            std::process::exit(0);
        }
    };
    #[cfg(windows)]
    let instance_guard_setup = instance_guard.clone();

    let shared = build_shared_app();
    let shared_for_setup = shared.clone();
    let shared_for_exit = shared.clone();
    let watcher_stop = Arc::new(std::sync::atomic::AtomicBool::new(false));
    let watcher_stop_setup = watcher_stop.clone();
    let restored_once = Arc::new(std::sync::atomic::AtomicBool::new(false));
    let allow_exit = Arc::new(std::sync::atomic::AtomicBool::new(false));
    let allow_exit_state = allow_exit.clone();
    let allow_exit_setup = allow_exit.clone();
    let allow_exit_run = allow_exit.clone();
    let hotkey_holder = Arc::new(parking_lot::Mutex::new(None::<audio::hotkeys::HotkeyManager>));
    let hotkey_holder_setup = hotkey_holder.clone();
    let hotkey_holder_exit = hotkey_holder.clone();
    #[cfg(windows)]
    let wake_stop = watcher_stop.clone();

    let app = tauri::Builder::default()
        .manage(shared)
        .manage(allow_exit_state)
        .setup(move |app| {
            let handle: AppHandle = app.handle().clone();
            *shared_for_setup.app_handle.write() = Some(handle.clone());
            spawn_remote_services(shared_for_setup.clone());
            let _ = audio::watcher::spawn_lasso_watcher(
                shared_for_setup.clone(),
                watcher_stop_setup.clone(),
            );
            let _ = audio::hotplug::spawn_hotplug_watcher(
                shared_for_setup.clone(),
                watcher_stop_setup.clone(),
            );
            let hk_mgr = audio::hotkeys::HotkeyManager::spawn(shared_for_setup.clone());
            *shared_for_setup.hotkey_reload.write() = Some(hk_mgr.reload_fn());
            *hotkey_holder_setup.lock() = Some(hk_mgr);

            // Build Windows System Tray icon & quick menu
            if let (Ok(show_item), Ok(mic_item), Ok(sep), Ok(quit_item)) = (
                MenuItemBuilder::with_id("tray-show", "Abrir SoundFlow").build(app),
                MenuItemBuilder::with_id("tray-toggle-mic", "Mutar / Desmutar MIC").build(app),
                PredefinedMenuItem::separator(app),
                MenuItemBuilder::with_id("tray-quit", "Sair").build(app),
            ) {
                if let Ok(menu) = MenuBuilder::new(app)
                    .items(&[&show_item, &mic_item, &sep, &quit_item])
                    .build()
                {
                    let mut tray_builder = TrayIconBuilder::with_id("main-tray")
                        .menu(&menu)
                        .tooltip("SoundFlow Mixer")
                        .show_menu_on_left_click(false);
                    if let Some(icon) = app.default_window_icon().cloned() {
                        tray_builder = tray_builder.icon(icon);
                    }
                    let shared_for_tray = shared_for_setup.clone();
                    let allow_exit_tray = allow_exit_setup.clone();
                    let _ = tray_builder
                        .on_menu_event(move |app_h, ev| match ev.id().as_ref() {
                            "tray-show" => {
                                if let Some(w) = app_h.get_webview_window("main") {
                                    let _ = w.show();
                                    let _ = w.unminimize();
                                    let _ = w.set_focus();
                                }
                            }
                            "tray-toggle-mic" => {
                                shared_for_tray.apply_mutation(|cfg| {
                                    let idx = cfg
                                        .inputs
                                        .iter()
                                        .position(|c| c.id == "in-1")
                                        .unwrap_or(0);
                                    if let Some(mic) = cfg.inputs.get_mut(idx) {
                                        mic.muted = !mic.muted;
                                    }
                                });
                            }
                            "tray-quit" => {
                                allow_exit_tray.store(true, std::sync::atomic::Ordering::Release);
                                app_h.exit(0);
                            }
                            _ => {}
                        })
                        .on_tray_icon_event(|tray, ev| {
                            if matches!(
                                ev,
                                TrayIconEvent::Click {
                                    button: MouseButton::Left,
                                    button_state: MouseButtonState::Up,
                                    ..
                                } | TrayIconEvent::DoubleClick {
                                    button: MouseButton::Left,
                                    ..
                                }
                            ) {
                                let app_h = tray.app_handle();
                                if let Some(w) = app_h.get_webview_window("main") {
                                    let _ = w.show();
                                    let _ = w.unminimize();
                                    let _ = w.set_focus();
                                }
                            }
                        })
                        .build(app);
                }
            }

            let start_min_flag = std::env::args().any(|a| a == "--minimized");
            if start_min_flag || shared_for_setup.config.read().start_minimized {
                if let Some(w) = app.get_webview_window("main") {
                    let _ = w.hide();
                }
            }

            #[cfg(windows)]
            {
                let wake_handle = handle.clone();
                instance_guard_setup.spawn_wake_listener(wake_stop, move || {
                    if let Some(w) = wake_handle.get_webview_window("main") {
                        let _ = w.unminimize();
                        let _ = w.show();
                        let _ = w.set_focus();
                    }
                });
                handle.manage(instance_guard_setup);
            }

            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            get_mixer_config,
            update_mixer_config_live,
            save_mixer_config,
            get_meters,
            reset_bus_stats,
            get_audio_devices,
            get_audio_apps,
            get_live_audio_apps,
            install_vb_cable,
            set_app_audio_output,
            set_app_session_volume,
            create_channel_for_app,
            set_lasso_rule,
            get_media_state,
            control_media,
            seek_media,
            get_lyrics,
            open_lyrics_window,
            focus_lyrics_window_if_open,
            dock_lyrics_window,
            set_lyrics_always_on_top,
            set_lyrics_window_title,
            get_remote_info,
            regenerate_remote_token,
            set_ui_theme_snapshot,
            open_windows_volume_mixer,
            get_startup_enabled,
            set_startup_enabled,
            get_app_version,
            check_for_updates,
            install_update,
            open_external_url,
            check_audio_health,
            fix_windows_audio_defaults,
            auto_patch_all,
            add_sfx_clip,
            remove_sfx_clip,
            update_sfx_clip,
            trigger_sfx_clip,
            stop_all_sfx,
            ensure_sfx_input_channel
        ])
        .build(tauri::generate_context!())
        .expect("error while building SoundFlow desktop application");

    app.run(move |handle, event| {
        match &event {
            tauri::RunEvent::WindowEvent {
                label,
                event: tauri::WindowEvent::CloseRequested { api, .. },
                ..
            } if label == "main" => {
                let min_to_tray = shared_for_exit.config.read().minimize_to_tray;
                if min_to_tray && !allow_exit_run.load(std::sync::atomic::Ordering::Acquire) {
                    api.prevent_close();
                    if let Some(w) = handle.get_webview_window("main") {
                        let _ = w.hide();
                    }
                } else if let Some(w) = handle.get_webview_window("lyrics") {
                    let _ = w.close();
                }
            }
            tauri::RunEvent::WindowEvent {
                label,
                event: tauri::WindowEvent::Destroyed,
                ..
            } if label == "lyrics" => {
                let _ = handle.emit_to("main", "lyrics-window-state", false);
            }
            _ => {}
        }
        if matches!(
            event,
            tauri::RunEvent::ExitRequested { .. } | tauri::RunEvent::Exit
        ) {
            if !allow_exit_run.load(std::sync::atomic::Ordering::Acquire)
                && shared_for_exit.config.read().minimize_to_tray
            {
                if let tauri::RunEvent::ExitRequested { ref api, .. } = event {
                    api.prevent_exit();
                }
                return;
            }
            watcher_stop.store(true, std::sync::atomic::Ordering::Release);
            if let Some(hk_mgr) = hotkey_holder_exit.lock().take() {
                hk_mgr.stop();
            }
            if !restored_once.swap(true, std::sync::atomic::Ordering::SeqCst) {
                audio::watcher::restore_all_lassoed_apps(&shared_for_exit);
            }
        }
    });
}

#[cfg(test)]
mod tests {
    use super::{
        bus_endpoint_priority, is_safe_external_url, is_valid_virtual_bus_endpoint,
        is_virtual_endpoint_name,
    };

    #[test]
    fn external_url_validator_blocks_injection_and_non_http() {
        assert!(is_safe_external_url("https://soundflow.app/docs"));
        assert!(is_safe_external_url("http://192.168.1.10:9753/status"));
        assert!(is_safe_external_url("https://[::1]:8443/path?a=1"));

        assert!(!is_safe_external_url(""));
        assert!(!is_safe_external_url("javascript:alert(1)"));
        assert!(!is_safe_external_url("file:///C:/Windows/cmd.exe"));
        assert!(!is_safe_external_url("ms-settings:apps-volume"));
        assert!(!is_safe_external_url("https://"));
        assert!(!is_safe_external_url("http://:8080/"));
        assert!(!is_safe_external_url("https://example.com & calc"));
        assert!(!is_safe_external_url("https://example.com|calc"));
        assert!(!is_safe_external_url("https://example.com;calc"));
        assert!(!is_safe_external_url("https://example.com^&calc"));
        assert!(!is_safe_external_url("https://example.com/%COMSPEC%"));
        assert!(!is_safe_external_url("https://example.com/\"foo\""));
        assert!(!is_safe_external_url("https://example.com/'foo'"));
        assert!(!is_safe_external_url("https://example.com/`whoami`"));
        assert!(!is_safe_external_url("https://example.com/<script>"));
        assert!(!is_safe_external_url("https://example.com/a\nb"));

        let too_long = format!("https://example.com/{}", "a".repeat(2040));
        assert!(!is_safe_external_url(&too_long));
    }

    #[test]
    fn patchd_is_not_treated_as_virtual_endpoint() {
        assert!(!is_virtual_endpoint_name("Patchd Cable 1 (Patchd Cable 1)"));
        assert!(!is_virtual_endpoint_name("Patchd Desktop (Patchd Desktop)"));
        assert!(is_virtual_endpoint_name(
            "CABLE Input (VB-Audio Virtual Cable)"
        ));
        assert!(is_virtual_endpoint_name(
            "Voicemeeter Input (VB-Audio Voicemeeter VAIO)"
        ));
    }

    #[test]
    fn bus_endpoint_filtering_and_priority() {
        assert!(is_valid_virtual_bus_endpoint(
            "CABLE Input (VB-Audio Virtual Cable)",
            true
        ));
        assert!(is_valid_virtual_bus_endpoint(
            "Hi-Fi Cable Input (VB-Audio Hi-Fi Cable)",
            true
        ));
        assert!(is_valid_virtual_bus_endpoint(
            "Line 1 (Virtual Audio Cable)",
            true
        ));
        assert!(!is_valid_virtual_bus_endpoint(
            "Voicemeeter Input (VB-Audio Voicemeeter VAIO)",
            true
        ));
        assert!(is_valid_virtual_bus_endpoint(
            "Line 1 (Virtual Audio Cable)",
            false
        ));
        assert!(is_valid_virtual_bus_endpoint(
            "Voicemeeter Input (VB-Audio Voicemeeter VAIO)",
            false
        ));

        assert!(!is_valid_virtual_bus_endpoint(
            "Patchd Cable 1 (Patchd Cable 1)",
            false
        ));
        assert!(!is_valid_virtual_bus_endpoint(
            "Patchd Desktop (Patchd Desktop)",
            true
        ));
        assert!(!is_valid_virtual_bus_endpoint(
            "CABLE In 16ch (VB-Audio Virtual Cable)",
            false
        ));
        assert!(!is_valid_virtual_bus_endpoint(
            "LG FULL HD (NVIDIA High Definition Audio)",
            false
        ));
        assert!(!is_valid_virtual_bus_endpoint(
            "Fones de ouvido (Fuxi-H3)",
            false
        ));

        assert_eq!(
            bus_endpoint_priority("CABLE Input (VB-Audio Virtual Cable)"),
            0
        );
        assert_eq!(
            bus_endpoint_priority("Hi-Fi Cable Input (VB-Audio Hi-Fi Cable)"),
            1
        );
        assert_eq!(
            bus_endpoint_priority("Line 1 (Virtual Audio Cable)"),
            2
        );
        assert_eq!(
            bus_endpoint_priority("Voicemeeter Input (VB-Audio Voicemeeter VAIO)"),
            3
        );
    }

    #[test]
    fn auto_patch_skips_third_party_devices_when_hidden() {
        use crate::state::{AudioDeviceInfo, InputSource, MixerConfig};

        let devices = vec![
            AudioDeviceInfo {
                id: "cap-krisp".to_string(),
                name: "Krisp Microphone".to_string(),
                kind: "capture".to_string(),
                is_default: true,
            },
            AudioDeviceInfo {
                id: "cap-broadcast".to_string(),
                name: "Microphone (NVIDIA Broadcast)".to_string(),
                kind: "capture".to_string(),
                is_default: false,
            },
            AudioDeviceInfo {
                id: "cap-real".to_string(),
                name: "Microfone (HyperX QuadCast)".to_string(),
                kind: "capture".to_string(),
                is_default: false,
            },
            AudioDeviceInfo {
                id: "ren-sonar".to_string(),
                name: "SteelSeries Sonar - Gaming".to_string(),
                kind: "render".to_string(),
                is_default: true,
            },
            AudioDeviceInfo {
                id: "ren-fuxi".to_string(),
                name: "Fones de ouvido (Fuxi-H3)".to_string(),
                kind: "render".to_string(),
                is_default: false,
            },
            AudioDeviceInfo {
                id: "ren-vm".to_string(),
                name: "Voicemeeter Input (VB-Audio Voicemeeter VAIO)".to_string(),
                kind: "render".to_string(),
                is_default: false,
            },
            AudioDeviceInfo {
                id: "ren-vac".to_string(),
                name: "Line 1 (Virtual Audio Cable)".to_string(),
                kind: "render".to_string(),
                is_default: false,
            },
            AudioDeviceInfo {
                id: "ren-vbcable".to_string(),
                name: "CABLE Input (VB-Audio Virtual Cable)".to_string(),
                kind: "render".to_string(),
                is_default: false,
            },
            AudioDeviceInfo {
                id: "ren-hifi".to_string(),
                name: "Hi-Fi Cable Input (VB-Audio Hi-Fi Cable)".to_string(),
                kind: "render".to_string(),
                is_default: false,
            },
            AudioDeviceInfo {
                id: "ren-patchd".to_string(),
                name: "Patchd Bus 5".to_string(),
                kind: "render".to_string(),
                is_default: false,
            },
        ];

        // Case 1: hide_third_party_audio_devices = true
        let mut cfg = MixerConfig::default();
        cfg.hide_third_party_audio_devices = true;
        // Seed bus-1 with Voicemeeter to verify it gets cleared & replaced with VB-CABLE
        cfg.buses[0].device_id = Some("ren-vm".to_string());
        cfg.buses[0].device_name = "Voicemeeter Input (VB-Audio Voicemeeter VAIO)".to_string();
        super::ensure_sfx_channel_in_config(&mut cfg);

        super::auto_patch_config_with_snapshot(&mut cfg, &devices, &[], true);

        // HW1 selects real hardware, never Sonar/Patchd/Voicemeeter
        assert_eq!(cfg.hw_outputs[0].device_id.as_deref(), Some("ren-fuxi"));
        // HW2 must NOT pick Sonar/Voicemeeter/VAC/Patchd
        assert_ne!(cfg.hw_outputs[1].device_id.as_deref(), Some("ren-sonar"));
        assert_ne!(cfg.hw_outputs[1].device_id.as_deref(), Some("ren-vm"));
        assert_ne!(cfg.hw_outputs[1].device_id.as_deref(), Some("ren-patchd"));

        // Buses pick VB-CABLE, Hi-Fi Cable, and Virtual Audio Cable (Line 1), never Voicemeeter/Patchd
        assert_eq!(cfg.buses[0].device_id.as_deref(), Some("ren-vbcable"));
        assert_eq!(cfg.buses[1].device_id.as_deref(), Some("ren-hifi"));
        assert_eq!(cfg.buses[2].device_id.as_deref(), Some("ren-vac"));

        // MIC picks real mic, never Krisp or NVIDIA Broadcast
        let mic = cfg.inputs.iter().find(|c| c.name == "MIC").unwrap();
        assert_eq!(
            mic.source,
            InputSource::HardwareMic {
                device_id: "cap-real".to_string(),
                device_name: "Microfone (HyperX QuadCast)".to_string(),
            }
        );

        // No input loopback points to third-party device
        for ch in &cfg.inputs {
            if let InputSource::SystemLoopback { ref device_id, .. } = ch.source {
                assert_ne!(device_id, "ren-vm");
                assert_ne!(device_id, "ren-sonar");
                assert_ne!(device_id, "ren-patchd");
            }
        }

        // Soundboard preserved
        let sfx = cfg.inputs.iter().find(|c| c.name == "SFX").unwrap();
        assert_eq!(sfx.source, InputSource::Soundboard);

        // Also test force_all = false clears an existing third-party bus
        let mut cfg_keep = MixerConfig::default();
        cfg_keep.hide_third_party_audio_devices = true;
        cfg_keep.buses[0].device_id = Some("ren-vm".to_string());
        cfg_keep.buses[0].device_name = "Voicemeeter Input (VB-Audio Voicemeeter VAIO)".to_string();
        super::auto_patch_config_with_snapshot(&mut cfg_keep, &devices, &[], false);
        assert_eq!(cfg_keep.buses[0].device_id.as_deref(), Some("ren-vbcable"));

        // Case 2: hide_third_party_audio_devices = false allows Voicemeeter/VAC on bus-3
        let mut cfg_show = MixerConfig::default();
        cfg_show.hide_third_party_audio_devices = false;
        super::auto_patch_config_with_snapshot(&mut cfg_show, &devices, &[], true);
        assert_eq!(cfg_show.buses[0].device_id.as_deref(), Some("ren-vbcable"));
        assert_eq!(cfg_show.buses[1].device_id.as_deref(), Some("ren-hifi"));
        assert_eq!(cfg_show.buses[2].device_id.as_deref(), Some("ren-vac"));

        // And Patchd is still never selected when hide_third_party = false
        for bus in &cfg_show.buses {
            assert_ne!(bus.device_id.as_deref(), Some("ren-patchd"));
        }
    }

    #[test]
    fn auto_patch_fallback_does_not_pick_third_party_when_no_physical_device() {
        use crate::state::{AudioDeviceInfo, InputSource, MixerConfig};

        let only_tp_devices = vec![
            AudioDeviceInfo {
                id: "cap-krisp".to_string(),
                name: "Krisp Microphone".to_string(),
                kind: "capture".to_string(),
                is_default: true,
            },
            AudioDeviceInfo {
                id: "ren-sonar".to_string(),
                name: "SteelSeries Sonar - Gaming".to_string(),
                kind: "render".to_string(),
                is_default: true,
            },
            AudioDeviceInfo {
                id: "ren-vm".to_string(),
                name: "Voicemeeter Input (VB-Audio Voicemeeter VAIO)".to_string(),
                kind: "render".to_string(),
                is_default: false,
            },
        ];

        let mut cfg = MixerConfig::default();
        cfg.hide_third_party_audio_devices = true;
        super::auto_patch_config_with_snapshot(&mut cfg, &only_tp_devices, &[], true);

        assert_eq!(cfg.hw_outputs[0].device_id, None);
        assert_eq!(cfg.buses[0].device_id, None);
        let mic = cfg.inputs.iter().find(|c| c.name == "MIC").unwrap();
        assert_eq!(mic.source, InputSource::None);
    }

    #[cfg(windows)]
    #[test]
    fn single_instance_guard_blocks_second_and_signals_wake() {
        use super::single_instance::{signal_wake, try_acquire, AcquireResult};
        use std::sync::atomic::{AtomicBool, Ordering};
        use std::sync::Arc;
        use std::time::{Duration, Instant};

        let id = uuid::Uuid::new_v4().to_string();
        let mutex_name = format!("Local\\SoundFlow_TestMutex_{}", id);
        let event_name = format!("Local\\SoundFlow_TestEvent_{}", id);

        let guard = match try_acquire(&mutex_name, &event_name) {
            AcquireResult::Primary(g) => g,
            AcquireResult::AlreadyRunning => panic!("first acquire should succeed"),
        };

        assert!(matches!(
            try_acquire(&mutex_name, &event_name),
            AcquireResult::AlreadyRunning
        ));

        let woke = Arc::new(AtomicBool::new(false));
        let stop = Arc::new(AtomicBool::new(false));
        let woke_clone = woke.clone();
        guard.spawn_wake_listener(stop.clone(), move || {
            woke_clone.store(true, Ordering::Release);
        });

        assert!(signal_wake(&event_name));
        let start = Instant::now();
        while !woke.load(Ordering::Acquire) && start.elapsed() < Duration::from_secs(2) {
            std::thread::sleep(Duration::from_millis(20));
        }
        stop.store(true, Ordering::Release);
        assert!(woke.load(Ordering::Acquire));
    }

    #[test]
    fn ensure_sfx_channel_adds_once_and_auto_patch_preserves_soundboard() {
        let mut cfg = crate::state::MixerConfig::default();
        let initial_len = cfg.inputs.len();
        super::ensure_sfx_channel_in_config(&mut cfg);
        assert_eq!(cfg.inputs.len(), initial_len + 1);
        let sfx_id = {
            let sfx_ch = cfg.inputs.last().unwrap();
            assert!(sfx_ch.id.starts_with("in-sfx-"));
            assert_eq!(sfx_ch.name, "SFX");
            assert_eq!(sfx_ch.source, crate::state::InputSource::Soundboard);
            assert_eq!(sfx_ch.hw_routes, vec!["hw-1".to_string()]);
            sfx_ch.id.clone()
        };

        // Calling again is a no-op
        super::ensure_sfx_channel_in_config(&mut cfg);
        assert_eq!(cfg.inputs.len(), initial_len + 1);

        // Even with force_all = true, auto_patch_config never overwrites Soundboard channel
        super::auto_patch_config(&mut cfg, true);
        let preserved = cfg.inputs.iter().find(|c| c.id == sfx_id).unwrap();
        assert_eq!(preserved.source, crate::state::InputSource::Soundboard);
    }

    #[test]
    fn auto_patch_vb_cable_only_setup_is_clean_and_avoids_bus_loopback() {
        use crate::state::{AudioAppInfo, AudioDeviceInfo, InputSource, MixerConfig};

        let devices = vec![
            AudioDeviceInfo {
                id: "ren-fuxi".to_string(),
                name: "Fones de ouvido (Fuxi-H3)".to_string(),
                kind: "render".to_string(),
                is_default: true,
            },
            AudioDeviceInfo {
                id: "cap-fuxi".to_string(),
                name: "Microfone (Fuxi-H3)".to_string(),
                kind: "capture".to_string(),
                is_default: true,
            },
            AudioDeviceInfo {
                id: "ren-vbcable".to_string(),
                name: "CABLE Input (VB-Audio Virtual Cable)".to_string(),
                kind: "render".to_string(),
                is_default: false,
            },
            AudioDeviceInfo {
                id: "cap-vbcable".to_string(),
                name: "CABLE Output (VB-Audio Virtual Cable)".to_string(),
                kind: "capture".to_string(),
                is_default: false,
            },
        ];

        let apps = vec![
            AudioAppInfo {
                pid: 1001,
                process_name: "chrome.exe".to_string(),
                display_name: "Google Chrome".to_string(),
                is_playing: true,
                device_name: "Fones de ouvido (Fuxi-H3)".to_string(),
                is_open: true,
                routed_device_id: None,
                routed_device_name: None,
                registry_key: None,
                volume: 1.0,
                muted: false,
                peak_db: -20.0,
            },
            AudioAppInfo {
                pid: 1002,
                process_name: "discord.exe".to_string(),
                display_name: "Discord".to_string(),
                is_playing: false,
                device_name: "Fones de ouvido (Fuxi-H3)".to_string(),
                is_open: true,
                routed_device_id: None,
                routed_device_name: None,
                registry_key: None,
                volume: 1.0,
                muted: false,
                peak_db: -60.0,
            },
        ];

        let mut cfg = MixerConfig::default();
        cfg.hide_third_party_audio_devices = true;
        // Simulate a stale config where DESKTOP accidentally looped back BUS 1's CABLE Input
        if let Some(desktop) = cfg.inputs.iter_mut().find(|c| c.name.eq_ignore_ascii_case("DESKTOP")) {
            desktop.source = InputSource::SystemLoopback {
                device_id: "ren-vbcable".to_string(),
                device_name: "CABLE Input (VB-Audio Virtual Cable)".to_string(),
            };
        }

        // First test force_all = false to ensure stale loopback is cleared even without full re-patch
        super::auto_patch_config_with_snapshot(&mut cfg, &devices, &apps, false);
        assert_eq!(cfg.hw_outputs[0].device_id.as_deref(), Some("ren-fuxi"));
        assert_eq!(cfg.buses[0].device_id.as_deref(), Some("ren-vbcable"));
        assert_eq!(cfg.buses[1].device_id, None);
        assert_eq!(cfg.buses[2].device_id, None);

        let mic = cfg.inputs.iter().find(|c| c.name == "MIC").unwrap();
        assert_eq!(
            mic.source,
            InputSource::HardwareMic {
                device_id: "cap-fuxi".to_string(),
                device_name: "Microfone (Fuxi-H3)".to_string(),
            }
        );

        let browser = cfg.inputs.iter().find(|c| c.name == "BROWSER").unwrap();
        assert!(matches!(browser.source, InputSource::AppProcess { pid: 1001, .. }));

        let discord = cfg.inputs.iter().find(|c| c.name == "DISCORD").unwrap();
        assert!(matches!(discord.source, InputSource::AppProcess { pid: 1002, .. }));

        let game = cfg.inputs.iter().find(|c| c.name == "GAME").unwrap();
        assert_eq!(game.source, InputSource::None);

        let desktop = cfg.inputs.iter().find(|c| c.name == "DESKTOP").unwrap();
        assert_eq!(desktop.source, InputSource::None);

        // Ensure no input channel loops back CABLE Input
        for ch in &cfg.inputs {
            if let InputSource::SystemLoopback { ref device_id, .. } = ch.source {
                assert_ne!(device_id, "ren-vbcable");
            }
        }
    }
}
