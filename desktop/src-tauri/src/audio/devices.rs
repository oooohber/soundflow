use crate::state::{AudioAppInfo, AudioDeviceInfo};
use std::collections::HashMap;
use windows::core::{Interface, PWSTR};
use windows::Win32::Devices::FunctionDiscovery::PKEY_Device_FriendlyName;
use windows::Win32::Foundation::{CloseHandle, BOOL, MAX_PATH, S_OK};
use windows::Win32::Media::Audio::Endpoints::IAudioMeterInformation;
use windows::Win32::Media::Audio::{
    eCapture, eConsole, eRender, AudioSessionStateActive, EDataFlow, IAudioSessionControl2,
    IAudioSessionManager2, IMMDevice, IMMDeviceEnumerator, ISimpleAudioVolume, MMDeviceEnumerator,
    DEVICE_STATE_ACTIVE,
};
use windows::Win32::System::Com::StructuredStorage::PropVariantToStringAlloc;
use windows::Win32::System::Com::{
    CoCreateInstance, CoInitializeEx, CoTaskMemFree, CLSCTX_ALL, COINIT_MULTITHREADED, STGM_READ,
};
use windows::Win32::System::Threading::{
    OpenProcess, QueryFullProcessImageNameW, PROCESS_NAME_WIN32, PROCESS_QUERY_LIMITED_INFORMATION,
};

pub fn ensure_com() {
    unsafe {
        let _ = CoInitializeEx(None, COINIT_MULTITHREADED);
    }
}

pub fn is_third_party_audio_app_device(name: &str) -> bool {
    let l = name.to_lowercase();
    if l.contains("voicemeeter") {
        return true;
    }
    if l.contains("vb-audio")
        || l.contains("hi-fi cable")
        || l.contains("cable input")
        || l.contains("cable output")
        || l.contains("cable-a")
        || l.contains("cable-b")
        || l.contains("cable-c")
        || l.contains("cable-d")
    {
        return false;
    }
    if l.contains("patchd")
        || l.contains("steelseries sonar")
        || l.split(|c: char| !c.is_alphanumeric()).any(|t| t == "sonar")
        || l.contains("elgato wave")
        || l.contains("wave link")
        || l.contains("wavelink")
        || l.contains("nvidia broadcast")
        || l.contains("krisp")
        || l.contains("voicemod")
        || l.contains("razer thx")
        || l.contains("thx spatial")
        || l.contains("steam streaming")
        || l.contains("oculus virtual")
    {
        return true;
    }
    false
}

unsafe fn get_device_id(device: &IMMDevice) -> Option<String> {
    let id_pwstr: PWSTR = device.GetId().ok()?;
    let s = id_pwstr.to_string().ok();
    CoTaskMemFree(Some(id_pwstr.0 as *const _));
    s
}

unsafe fn get_device_name(device: &IMMDevice) -> String {
    if let Ok(props) = device.OpenPropertyStore(STGM_READ) {
        if let Ok(var) = props.GetValue(&PKEY_Device_FriendlyName) {
            if let Ok(pwstr) = PropVariantToStringAlloc(&var) {
                let name = pwstr.to_string().unwrap_or_default();
                CoTaskMemFree(Some(pwstr.0 as *const _));
                if !name.is_empty() {
                    return name;
                }
            }
        }
    }
    "Unknown Audio Device".to_string()
}

fn enumerate_flow(flow: EDataFlow, kind_label: &str) -> Vec<AudioDeviceInfo> {
    ensure_com();
    let mut out = Vec::new();
    unsafe {
        let Ok(enumerator): Result<IMMDeviceEnumerator, _> =
            CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL)
        else {
            return out;
        };

        let default_id = enumerator
            .GetDefaultAudioEndpoint(flow, eConsole)
            .ok()
            .and_then(|d| get_device_id(&d));

        let Ok(collection) = enumerator.EnumAudioEndpoints(flow, DEVICE_STATE_ACTIVE) else {
            return out;
        };
        let count = collection.GetCount().unwrap_or(0);
        for i in 0..count {
            if let Ok(device) = collection.Item(i) {
                if let Some(id) = get_device_id(&device) {
                    let name = get_device_name(&device);
                    if name.to_lowercase().contains("patchd") {
                        continue;
                    }
                    let is_default = default_id.as_deref() == Some(id.as_str());
                    out.push(AudioDeviceInfo {
                        id,
                        name,
                        kind: kind_label.to_string(),
                        is_default,
                    });
                }
            }
        }
    }
    out
}

pub fn list_audio_devices() -> Vec<AudioDeviceInfo> {
    let mut all = enumerate_flow(eCapture, "capture");
    all.extend(enumerate_flow(eRender, "render"));
    all
}

pub fn get_default_device(kind: &str) -> Option<AudioDeviceInfo> {
    let flow = if kind == "capture" { eCapture } else { eRender };
    enumerate_flow(flow, kind).into_iter().find(|d| d.is_default)
}

unsafe fn process_name_from_pid(pid: u32) -> Option<String> {
    if pid == 0 {
        return None;
    }
    let handle = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, false, pid).ok()?;
    let mut buf = [0u16; MAX_PATH as usize];
    let mut size = buf.len() as u32;
    let res = QueryFullProcessImageNameW(
        handle,
        PROCESS_NAME_WIN32,
        PWSTR(buf.as_mut_ptr()),
        &mut size,
    );
    let _ = CloseHandle(handle);
    if res.is_ok() && size > 0 {
        let full = String::from_utf16_lossy(&buf[..size as usize]);
        let exe = full.rsplit('\\').next().unwrap_or(&full).to_string();
        Some(exe)
    } else {
        None
    }
}

fn peak_lin_to_db(peak: f32) -> f32 {
    if !peak.is_finite() || peak <= 0.001 {
        -60.0
    } else {
        (20.0 * peak.log10()).clamp(-60.0, 0.0)
    }
}

pub fn list_live_audio_sessions() -> Vec<AudioAppInfo> {
    ensure_com();
    let self_pid = std::process::id();
    let mut by_exe: HashMap<String, AudioAppInfo> = HashMap::new();

    unsafe {
        let Ok(enumerator): Result<IMMDeviceEnumerator, _> =
            CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL)
        else {
            return Vec::new();
        };
        let Ok(collection) = enumerator.EnumAudioEndpoints(eRender, DEVICE_STATE_ACTIVE) else {
            return Vec::new();
        };
        let dev_count = collection.GetCount().unwrap_or(0);
        for d_idx in 0..dev_count {
            let Ok(device) = collection.Item(d_idx) else {
                continue;
            };
            let dev_name = get_device_name(&device);
            let Ok(mgr): Result<IAudioSessionManager2, _> = device.Activate(CLSCTX_ALL, None) else {
                continue;
            };
            let Ok(sess_enum) = mgr.GetSessionEnumerator() else {
                continue;
            };
            let s_count = sess_enum.GetCount().unwrap_or(0);
            for s_idx in 0..s_count {
                let Ok(ctrl) = sess_enum.GetSession(s_idx) else {
                    continue;
                };
                let state_active = ctrl
                    .GetState()
                    .map(|s| s == AudioSessionStateActive)
                    .unwrap_or(false);
                let Ok(ctrl2): Result<IAudioSessionControl2, _> = ctrl.cast() else {
                    continue;
                };
                if ctrl2.IsSystemSoundsSession() == S_OK {
                    continue;
                }
                let Ok(pid) = ctrl2.GetProcessId() else {
                    continue;
                };
                if pid == 0 || pid == self_pid {
                    continue;
                }
                let Some(exe) = process_name_from_pid(pid) else {
                    continue;
                };
                let exe_lower = exe.to_lowercase();
                if exe_lower == "soundflow.exe" {
                    continue;
                }

                let vol_ctrl: Result<ISimpleAudioVolume, _> = ctrl.cast();
                let session_vol = vol_ctrl
                    .as_ref()
                    .ok()
                    .and_then(|v| v.GetMasterVolume().ok())
                    .unwrap_or(1.0)
                    .clamp(0.0, 1.0);
                let session_muted = vol_ctrl
                    .as_ref()
                    .ok()
                    .and_then(|v| v.GetMute().ok())
                    .map(|b| b.as_bool())
                    .unwrap_or(false);
                let peak_lin = ctrl
                    .cast::<IAudioMeterInformation>()
                    .ok()
                    .and_then(|m| m.GetPeakValue().ok())
                    .unwrap_or(0.0);
                let peak_db = peak_lin_to_db(peak_lin);
                let is_playing = state_active || (peak_lin.is_finite() && peak_lin > 0.001);

                if let Some(existing) = by_exe.get_mut(&exe_lower) {
                    if (is_playing && !existing.is_playing) || peak_db > existing.peak_db {
                        existing.pid = pid;
                        existing.device_name = dev_name.clone();
                        existing.volume = session_vol;
                        existing.muted = session_muted;
                    }
                    existing.is_playing = existing.is_playing || is_playing;
                    if peak_db > existing.peak_db {
                        existing.peak_db = peak_db;
                    }
                    continue;
                }

                let display = super::routing::friendly_app_name(&exe);
                by_exe.insert(
                    exe_lower,
                    AudioAppInfo {
                        pid,
                        process_name: exe,
                        display_name: display,
                        is_playing,
                        device_name: dev_name.clone(),
                        is_open: true,
                        routed_device_id: None,
                        routed_device_name: None,
                        registry_key: None,
                        volume: session_vol,
                        muted: session_muted,
                        peak_db,
                    },
                );
            }
        }
    }

    let mut apps: Vec<AudioAppInfo> = by_exe.into_values().collect();
    apps.sort_by(|a, b| {
        b.is_playing
            .cmp(&a.is_playing)
            .then_with(|| a.display_name.to_lowercase().cmp(&b.display_name.to_lowercase()))
    });
    apps
}

pub fn list_active_audio_apps() -> Vec<AudioAppInfo> {
    ensure_com();
    let self_pid = std::process::id();
    let render_devs = enumerate_flow(eRender, "render");
    let render_name_map: HashMap<String, String> = render_devs
        .iter()
        .map(|d| (d.id.to_lowercase(), d.name.clone()))
        .collect();

    let persisted = super::routing::list_persisted_audio_apps();
    let mut persisted_by_exe: HashMap<String, Vec<usize>> = HashMap::new();
    for (idx, entry) in persisted.iter().enumerate() {
        persisted_by_exe
            .entry(entry.process_name.to_lowercase())
            .or_default()
            .push(idx);
    }

    let mut by_exe: HashMap<String, AudioAppInfo> = HashMap::new();

    unsafe {
        let Ok(enumerator): Result<IMMDeviceEnumerator, _> =
            CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL)
        else {
            return Vec::new();
        };
        let Ok(collection) = enumerator.EnumAudioEndpoints(eRender, DEVICE_STATE_ACTIVE) else {
            return Vec::new();
        };
        let dev_count = collection.GetCount().unwrap_or(0);
        for d_idx in 0..dev_count {
            let Ok(device) = collection.Item(d_idx) else {
                continue;
            };
            let dev_name = get_device_name(&device);
            let Ok(mgr): Result<IAudioSessionManager2, _> = device.Activate(CLSCTX_ALL, None) else {
                continue;
            };
            let Ok(sess_enum) = mgr.GetSessionEnumerator() else {
                continue;
            };
            let s_count = sess_enum.GetCount().unwrap_or(0);
            for s_idx in 0..s_count {
                let Ok(ctrl) = sess_enum.GetSession(s_idx) else {
                    continue;
                };
                let is_playing = ctrl
                    .GetState()
                    .map(|s| s == AudioSessionStateActive)
                    .unwrap_or(false);
                let Ok(ctrl2): Result<IAudioSessionControl2, _> = ctrl.cast() else {
                    continue;
                };
                if ctrl2.IsSystemSoundsSession() == S_OK {
                    continue;
                }
                let Ok(pid) = ctrl2.GetProcessId() else {
                    continue;
                };
                if pid == 0 || pid == self_pid {
                    continue;
                }
                let Some(exe) = process_name_from_pid(pid) else {
                    continue;
                };
                let exe_lower = exe.to_lowercase();
                if exe_lower == "soundflow.exe" {
                    continue;
                }

                let vol_ctrl: Result<ISimpleAudioVolume, _> = ctrl.cast();
                let session_vol = vol_ctrl
                    .as_ref()
                    .ok()
                    .and_then(|v| v.GetMasterVolume().ok())
                    .unwrap_or(1.0)
                    .clamp(0.0, 1.0);
                let session_muted = vol_ctrl
                    .as_ref()
                    .ok()
                    .and_then(|v| v.GetMute().ok())
                    .map(|b| b.as_bool())
                    .unwrap_or(false);
                let peak_lin = ctrl
                    .cast::<IAudioMeterInformation>()
                    .ok()
                    .and_then(|m| m.GetPeakValue().ok())
                    .unwrap_or(0.0);
                let peak_db = peak_lin_to_db(peak_lin);

                if let Some(existing) = by_exe.get_mut(&exe_lower) {
                    if (is_playing && !existing.is_playing) || peak_db > existing.peak_db {
                        existing.pid = pid;
                        existing.device_name = dev_name.clone();
                        existing.volume = session_vol;
                        existing.muted = session_muted;
                    }
                    existing.is_playing = existing.is_playing || is_playing;
                    if peak_db > existing.peak_db {
                        existing.peak_db = peak_db;
                    }
                    continue;
                }

                let display = super::routing::friendly_app_name(&exe);
                by_exe.insert(
                    exe_lower,
                    AudioAppInfo {
                        pid,
                        process_name: exe,
                        display_name: display,
                        is_playing,
                        device_name: dev_name.clone(),
                        is_open: true,
                        routed_device_id: None,
                        routed_device_name: None,
                        registry_key: None,
                        volume: session_vol,
                        muted: session_muted,
                        peak_db,
                    },
                );
            }
        }
    }

    // Enrich live apps with their actual Windows routed output device & persisted registry key
    for (exe_lower, app) in by_exe.iter_mut() {
        let matched_entry = persisted_by_exe.get(exe_lower).and_then(|indices| {
            indices
                .iter()
                .map(|&i| &persisted[i])
                .find(|e| e.routed_device_id.is_some())
                .or_else(|| indices.first().map(|&i| &persisted[i]))
        });
        if let Some(entry) = matched_entry {
            app.registry_key = Some(entry.registry_key.clone());
        }

        let mut routed_id = super::routing::get_persisted_device_for_pid(app.pid);
        if routed_id.is_none() {
            for other_pid in super::routing::find_running_pids_by_exe(&app.process_name) {
                if other_pid != app.pid {
                    if let Some(found) = super::routing::get_persisted_device_for_pid(other_pid) {
                        routed_id = Some(found);
                        break;
                    }
                }
            }
        }
        if routed_id.is_none() {
            if let Some(entry) = matched_entry {
                routed_id = entry.routed_device_id.clone();
            }
        }

        if let Some(ref rid) = routed_id {
            app.routed_device_name = render_name_map.get(&rid.to_lowercase()).cloned();
        }
        app.routed_device_id = routed_id;
    }

    // Append persisted closed apps deduplicated by lowercase process_name
    for (exe_lower, indices) in persisted_by_exe {
        if by_exe.contains_key(&exe_lower) {
            continue;
        }
        let chosen = indices
            .iter()
            .map(|&i| &persisted[i])
            .find(|e| e.routed_device_id.is_some())
            .or_else(|| indices.first().map(|&i| &persisted[i]));
        if let Some(entry) = chosen {
            let routed_name = entry
                .routed_device_id
                .as_ref()
                .and_then(|rid| render_name_map.get(&rid.to_lowercase()).cloned());
            by_exe.insert(
                exe_lower,
                AudioAppInfo {
                    pid: 0,
                    process_name: entry.process_name.clone(),
                    display_name: entry.display_name.clone(),
                    is_playing: false,
                    device_name: routed_name.clone().unwrap_or_default(),
                    is_open: false,
                    routed_device_id: entry.routed_device_id.clone(),
                    routed_device_name: routed_name,
                    registry_key: Some(entry.registry_key.clone()),
                    volume: 1.0,
                    muted: false,
                    peak_db: -60.0,
                },
            );
        }
    }

    let mut apps: Vec<AudioAppInfo> = by_exe.into_values().collect();
    apps.sort_by(|a, b| {
        b.is_open
            .cmp(&a.is_open)
            .then_with(|| b.is_playing.cmp(&a.is_playing))
            .then_with(|| a.display_name.to_lowercase().cmp(&b.display_name.to_lowercase()))
    });
    apps
}

pub fn set_app_session_volume(
    process_name: &str,
    volume: Option<f32>,
    muted: Option<bool>,
) -> Result<(), String> {
    let target_exe = process_name.trim().to_lowercase();
    if target_exe.is_empty() {
        return Err("Missing process name".to_string());
    }
    ensure_com();
    let self_pid = std::process::id();

    unsafe {
        let enumerator: IMMDeviceEnumerator =
            CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL)
                .map_err(|e| format!("MMDeviceEnumerator failed: {}", e))?;
        let collection = enumerator
            .EnumAudioEndpoints(eRender, DEVICE_STATE_ACTIVE)
            .map_err(|e| format!("EnumAudioEndpoints failed: {}", e))?;
        let dev_count = collection.GetCount().unwrap_or(0);
        for d_idx in 0..dev_count {
            let Ok(device) = collection.Item(d_idx) else {
                continue;
            };
            let Ok(mgr): Result<IAudioSessionManager2, _> = device.Activate(CLSCTX_ALL, None) else {
                continue;
            };
            let Ok(sess_enum) = mgr.GetSessionEnumerator() else {
                continue;
            };
            let s_count = sess_enum.GetCount().unwrap_or(0);
            for s_idx in 0..s_count {
                let Ok(ctrl) = sess_enum.GetSession(s_idx) else {
                    continue;
                };
                let Ok(ctrl2): Result<IAudioSessionControl2, _> = ctrl.cast() else {
                    continue;
                };
                if ctrl2.IsSystemSoundsSession() == S_OK {
                    continue;
                }
                let Ok(pid) = ctrl2.GetProcessId() else {
                    continue;
                };
                if pid == 0 || pid == self_pid {
                    continue;
                }
                let Some(exe) = process_name_from_pid(pid) else {
                    continue;
                };
                if !exe.eq_ignore_ascii_case(&target_exe) {
                    continue;
                }
                let Ok(vol): Result<ISimpleAudioVolume, _> = ctrl.cast() else {
                    continue;
                };
                if let Some(v) = volume {
                    let _ = vol.SetMasterVolume(v.clamp(0.0, 1.0), std::ptr::null());
                }
                if let Some(m) = muted {
                    let _ = vol.SetMute(BOOL::from(m), std::ptr::null());
                }
            }
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::is_third_party_audio_app_device;

    #[test]
    fn official_vb_cables_are_not_third_party() {
        assert!(!is_third_party_audio_app_device(
            "CABLE Input (VB-Audio Virtual Cable)"
        ));
        assert!(!is_third_party_audio_app_device(
            "CABLE Output (VB-Audio Virtual Cable)"
        ));
        assert!(!is_third_party_audio_app_device(
            "Hi-Fi Cable Input (VB-Audio Hi-Fi Cable)"
        ));
        assert!(!is_third_party_audio_app_device(
            "CABLE-A Input (VB-Audio Cable A)"
        ));
        assert!(!is_third_party_audio_app_device(
            "CABLE-B Output (VB-Audio Cable B)"
        ));
        assert!(!is_third_party_audio_app_device(
            "CABLE-C Input (VB-Audio Cable C)"
        ));
        assert!(!is_third_party_audio_app_device(
            "CABLE-D Output (VB-Audio Cable D)"
        ));
        assert!(!is_third_party_audio_app_device(
            "Line 1 (Virtual Audio Cable)"
        ));
    }

    #[test]
    fn physical_hardware_and_non_word_matches_are_not_third_party() {
        assert!(!is_third_party_audio_app_device("Fones de ouvido (Fuxi-H3)"));
        assert!(!is_third_party_audio_app_device("Microfone (HyperX QuadCast)"));
        assert!(!is_third_party_audio_app_device(
            "LG FULL HD (NVIDIA High Definition Audio)"
        ));
        assert!(!is_third_party_audio_app_device("Realtek Digital Output"));
        assert!(!is_third_party_audio_app_device("Panasonic Audio"));
    }

    #[test]
    fn third_party_audio_apps_are_detected() {
        let cases = [
            "Voicemeeter Input (VB-Audio Voicemeeter VAIO)",
            "Voicemeeter Out B1",
            "Patchd Bus 5",
            "SteelSeries Sonar - Gaming",
            "Sonar Microphone",
            "Elgato Wave Link",
            "Wave Link Stream",
            "WaveLink SFX",
            "Microphone (NVIDIA Broadcast)",
            "Krisp Microphone",
            "Voicemod Virtual Audio Device",
            "Razer THX Spatial Audio",
            "THX Spatial - Synapse",
            "Steam Streaming Speakers",
            "Headphones (Oculus Virtual Audio Device)",
        ];
        for name in cases {
            assert!(
                is_third_party_audio_app_device(name),
                "expected third-party match for: {name}"
            );
        }
    }
}
