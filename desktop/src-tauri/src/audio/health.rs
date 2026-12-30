use super::devices::{ensure_com, list_audio_devices};
use crate::state::{AudioDeviceInfo, AudioHealthItem, AudioHealthReport, InputSource, MixerConfig};
use std::ffi::c_void;
use std::ptr;
use windows::core::{GUID, PWSTR};
use windows::Win32::Devices::FunctionDiscovery::PKEY_Device_FriendlyName;
use windows::Win32::Media::Audio::{
    eCapture, eCommunications, eConsole, eMultimedia, eRender, EDataFlow, ERole, IAudioClient,
    IMMDevice, IMMDeviceEnumerator, MMDeviceEnumerator,
};
use windows::Win32::System::Com::StructuredStorage::PropVariantToStringAlloc;
use windows::Win32::System::Com::{CoCreateInstance, CoTaskMemFree, CLSCTX_ALL, STGM_READ};

const CLSID_POLICY_CONFIG: GUID = GUID::from_u128(0x870af99c_171d_4f9e_af0d_e63df40c2bc9);
const IID_IPOLICY_CONFIG: GUID = GUID::from_u128(0xf8679f50_850a_41cf_9c72_430f290290c8);

type FnRelease = unsafe extern "system" fn(*mut c_void) -> u32;
type FnSetDefaultEndpoint = unsafe extern "system" fn(*mut c_void, *const u16, i32) -> i32;

unsafe fn read_device_info(device: &IMMDevice) -> (Option<String>, String, Option<u32>) {
    let id = device.GetId().ok().and_then(|pwstr: PWSTR| {
        let s = pwstr.to_string().ok();
        CoTaskMemFree(Some(pwstr.0 as *const _));
        s
    });
    let name = device
        .OpenPropertyStore(STGM_READ)
        .ok()
        .and_then(|props| props.GetValue(&PKEY_Device_FriendlyName).ok())
        .and_then(|var| PropVariantToStringAlloc(&var).ok())
        .and_then(|pwstr| {
            let s = pwstr.to_string().ok();
            CoTaskMemFree(Some(pwstr.0 as *const _));
            s
        })
        .unwrap_or_else(|| "Desconhecido".to_string());

    let sample_rate = device
        .Activate::<IAudioClient>(CLSCTX_ALL, None)
        .ok()
        .and_then(|client| client.GetMixFormat().ok())
        .and_then(|ptr| {
            if ptr.is_null() {
                None
            } else {
                let sr = (*ptr).nSamplesPerSec;
                CoTaskMemFree(Some(ptr as *const _));
                Some(sr)
            }
        });

    (id, name, sample_rate)
}

unsafe fn query_default_endpoint(
    enumerator: &IMMDeviceEnumerator,
    flow: EDataFlow,
    role: ERole,
) -> Option<(String, String, Option<u32>)> {
    let dev = enumerator.GetDefaultAudioEndpoint(flow, role).ok()?;
    let (id_opt, name, sr) = read_device_info(&dev);
    Some((id_opt?, name, sr))
}

fn find_expected_desktop(cfg: &MixerConfig, render_devs: &[AudioDeviceInfo]) -> Option<AudioDeviceInfo> {
    // 1. Channel explicitly named DESKTOP with SystemLoopback
    for ch in &cfg.inputs {
        if ch.name.to_uppercase().contains("DESKTOP") {
            if let InputSource::SystemLoopback { ref device_id, .. } = ch.source {
                if let Some(d) = render_devs.iter().find(|d| d.id.eq_ignore_ascii_case(device_id)) {
                    return Some(d.clone());
                }
            }
        }
    }
    // 2. Any SystemLoopback with Hi-Fi Cable
    for ch in &cfg.inputs {
        if let InputSource::SystemLoopback {
            ref device_id,
            ref device_name,
        } = ch.source
        {
            if device_name.to_lowercase().contains("hi-fi") {
                if let Some(d) = render_devs.iter().find(|d| d.id.eq_ignore_ascii_case(device_id)) {
                    return Some(d.clone());
                }
            }
        }
    }
    // 3. Fallback: Hi-Fi Cable Input if active
    render_devs
        .iter()
        .find(|d| d.name.to_lowercase().contains("hi-fi cable input"))
        .cloned()
}

fn find_expected_call(cfg: &MixerConfig, render_devs: &[AudioDeviceInfo]) -> Option<AudioDeviceInfo> {
    // 1. Channel named CALL or DISCORD with SystemLoopback
    for ch in &cfg.inputs {
        let up = ch.name.to_uppercase();
        if up.contains("CALL") || up.contains("DISCORD") || up.contains("CHAT") {
            if let InputSource::SystemLoopback { ref device_id, .. } = ch.source {
                if let Some(d) = render_devs.iter().find(|d| d.id.eq_ignore_ascii_case(device_id)) {
                    return Some(d.clone());
                }
            }
        }
    }
    // 2. Fallback: Line 1 (Virtual Audio Cable) render
    render_devs
        .iter()
        .find(|d| d.name.to_lowercase().contains("line 1"))
        .cloned()
        .or_else(|| find_expected_desktop(cfg, render_devs))
}

fn find_expected_mic_capture(
    cfg: &MixerConfig,
    capture_devs: &[AudioDeviceInfo],
) -> Option<AudioDeviceInfo> {
    let bus1 = cfg.buses.first()?;
    let bus_name = bus1.device_name.to_lowercase();
    let needle = if bus_name.contains("hi-fi cable") {
        "hi-fi cable output"
    } else if bus_name.contains("cable input") || bus_name.contains("vb-audio virtual cable") {
        "cable output"
    } else if bus_name.contains("line 1") {
        "line 1"
    } else if bus_name.contains("cable-a") {
        "cable-a output"
    } else if bus_name.contains("cable-b") {
        "cable-b output"
    } else {
        "cable output"
    };
    capture_devs
        .iter()
        .find(|d| d.name.to_lowercase().contains(needle))
        .cloned()
}

pub fn set_windows_default_endpoint(device_id: &str, role: i32) -> Result<(), String> {
    ensure_com();
    unsafe {
        let mut ptr: *mut c_void = ptr::null_mut();
        let hr_create = windows::Win32::System::Com::CoCreateInstance::<_, windows::core::IUnknown>(
            &CLSID_POLICY_CONFIG,
            None,
            CLSCTX_ALL,
        );
        let obj = hr_create.map_err(|e| format!("IPolicyConfig CoCreateInstance failed: {}", e))?;
        let qi_hr = (windows::core::Interface::vtable(&obj).QueryInterface)(
            windows::core::Interface::as_raw(&obj),
            &IID_IPOLICY_CONFIG,
            &mut ptr,
        );
        if qi_hr.is_err() || ptr.is_null() {
            return Err(format!("IPolicyConfig QueryInterface failed: {:?}", qi_hr));
        }
        let vtbl = *(ptr as *const *const *mut c_void);
        let set_fn: FnSetDefaultEndpoint = std::mem::transmute(*vtbl.add(13));
        let release_fn: FnRelease = std::mem::transmute(*vtbl.add(2));

        let wide: Vec<u16> = device_id.encode_utf16().chain(std::iter::once(0)).collect();
        let hr = set_fn(ptr, wide.as_ptr(), role);
        let _ = release_fn(ptr);
        if hr < 0 {
            Err(format!("SetDefaultEndpoint failed (0x{:08X})", hr))
        } else {
            Ok(())
        }
    }
}

pub fn check_windows_audio_health(cfg: &MixerConfig) -> AudioHealthReport {
    ensure_com();
    let all_devs = list_audio_devices();
    let render_devs: Vec<AudioDeviceInfo> = all_devs
        .iter()
        .filter(|d| d.kind == "render")
        .cloned()
        .collect();
    let capture_devs: Vec<AudioDeviceInfo> = all_devs
        .iter()
        .filter(|d| d.kind == "capture")
        .cloned()
        .collect();

    let exp_desktop = find_expected_desktop(cfg, &render_devs);
    let exp_call = find_expected_call(cfg, &render_devs);
    let exp_mic = find_expected_mic_capture(cfg, &capture_devs);

    let mut items = Vec::new();
    let mut bad_rates = Vec::new();

    unsafe {
        if let Ok(enumerator) =
            CoCreateInstance::<_, IMMDeviceEnumerator>(&MMDeviceEnumerator, None, CLSCTX_ALL)
        {
            // Render Console (default playback)
            let cur_ren_con = query_default_endpoint(&enumerator, eRender, eConsole);
            let cur_ren_mul = query_default_endpoint(&enumerator, eRender, eMultimedia);
            if let Some((_, ref n, Some(sr))) = cur_ren_con {
                if sr != 48_000 {
                    bad_rates.push(format!("{}: {} Hz", n, sr));
                }
            }
            let (ren_ok, cur_label, exp_label, detail) = match (&cur_ren_con, &exp_desktop) {
                (Some((cid, cname, _)), Some(exp)) => {
                    let mul_match = cur_ren_mul
                        .as_ref()
                        .map(|(mid, _, _)| mid.eq_ignore_ascii_case(&exp.id))
                        .unwrap_or(false);
                    let ok = cid.eq_ignore_ascii_case(&exp.id) && mul_match;
                    (
                        ok,
                        cname.clone(),
                        exp.name.clone(),
                        if ok {
                            "Áudio do Windows indo para o canal DESKTOP.".to_string()
                        } else {
                            "Som padrão fora do cabo virtual DESKTOP.".to_string()
                        },
                    )
                }
                (Some((_, cname, _)), None) => (
                    false,
                    cname.clone(),
                    "Hi-Fi Cable Input / Loopback DESKTOP".to_string(),
                    "Configure um dispositivo virtual no canal DESKTOP.".to_string(),
                ),
                _ => (
                    false,
                    "Nenhum".to_string(),
                    "Hi-Fi Cable Input".to_string(),
                    "Não foi possível ler a saída padrão do Windows.".to_string(),
                ),
            };
            items.push(AudioHealthItem {
                id: "render-default".to_string(),
                label: "Reprodução Padrão".to_string(),
                status: if ren_ok { "ok" } else { "warn" }.to_string(),
                current: cur_label,
                expected: exp_label,
                detail,
            });

            // Render Communications
            let cur_ren_com = query_default_endpoint(&enumerator, eRender, eCommunications);
            if let Some((_, ref n, Some(sr))) = cur_ren_com {
                if sr != 48_000 {
                    bad_rates.push(format!("{}: {} Hz", n, sr));
                }
            }
            let (com_ok, cur_label, exp_label, detail) = match (&cur_ren_com, &exp_call) {
                (Some((cid, cname, _)), Some(exp)) => {
                    let ok = cid.eq_ignore_ascii_case(&exp.id);
                    (
                        ok,
                        cname.clone(),
                        exp.name.clone(),
                        if ok {
                            "Chamadas/voz indo para o canal CALL.".to_string()
                        } else {
                            "Saída de comunicações desviada do canal CALL.".to_string()
                        },
                    )
                }
                (Some((_, cname, _)), None) => (
                    false,
                    cname.clone(),
                    "Line 1 (Virtual Audio Cable)".to_string(),
                    "Configure o canal CALL para separar chamadas.".to_string(),
                ),
                _ => (
                    false,
                    "Nenhum".to_string(),
                    "Line 1".to_string(),
                    "Não foi possível ler a saída de comunicações.".to_string(),
                ),
            };
            items.push(AudioHealthItem {
                id: "render-comms".to_string(),
                label: "Saída de Comunicações".to_string(),
                status: if com_ok { "ok" } else { "warn" }.to_string(),
                current: cur_label,
                expected: exp_label,
                detail,
            });

            // Capture Console + Communications (processed mic)
            let cur_cap_con = query_default_endpoint(&enumerator, eCapture, eConsole);
            let cur_cap_com = query_default_endpoint(&enumerator, eCapture, eCommunications);
            if let Some((_, ref n, Some(sr))) = cur_cap_con {
                if sr != 48_000 {
                    bad_rates.push(format!("{}: {} Hz", n, sr));
                }
            }
            let (cap_ok, cur_label, exp_label, detail) = match (&cur_cap_con, &exp_mic) {
                (Some((cid, cname, _)), Some(exp)) => {
                    let com_match = cur_cap_com
                        .as_ref()
                        .map(|(mid, _, _)| mid.eq_ignore_ascii_case(&exp.id))
                        .unwrap_or(false);
                    let ok = cid.eq_ignore_ascii_case(&exp.id) && com_match;
                    (
                        ok,
                        cname.clone(),
                        exp.name.clone(),
                        if ok {
                            "Jogos e calls usando o MIC processado (BUS 1).".to_string()
                        } else {
                            "Microfone padrão não está no cabo processado (BUS 1).".to_string()
                        },
                    )
                }
                (Some((_, cname, _)), None) => (
                    false,
                    cname.clone(),
                    "CABLE Output (VB-Audio Virtual Cable)".to_string(),
                    "Configure um cabo virtual no BUS 1.".to_string(),
                ),
                _ => (
                    false,
                    "Nenhum".to_string(),
                    "CABLE Output".to_string(),
                    "Não foi possível ler o microfone padrão.".to_string(),
                ),
            };
            items.push(AudioHealthItem {
                id: "capture-default".to_string(),
                label: "Microfone Padrão".to_string(),
                status: if cap_ok { "ok" } else { "warn" }.to_string(),
                current: cur_label,
                expected: exp_label,
                detail,
            });
        }
    }

    // Check active HW output sample rate too
    let hw_rates_bad = check_hw_sample_rates(cfg);
    bad_rates.extend(hw_rates_bad);
    bad_rates.dedup();

    let sr_ok = bad_rates.is_empty();
    items.push(AudioHealthItem {
        id: "sample-rate".to_string(),
        label: "Taxa de Amostragem (48 kHz)".to_string(),
        status: if sr_ok { "ok" } else { "warn" }.to_string(),
        current: if sr_ok {
            "48 kHz".to_string()
        } else {
            bad_rates.join(", ")
        },
        expected: "48000 Hz".to_string(),
        detail: if sr_ok {
            "Todos os dispositivos principais estão em 48 kHz (sem resampling).".to_string()
        } else {
            "Ajuste para 48000 Hz em mmsys.cpl → Avançado para menor latência.".to_string()
        },
    });

    let issues_count = items.iter().filter(|i| i.status != "ok").count();
    AudioHealthReport {
        all_ok: issues_count == 0,
        issues_count,
        items,
    }
}

fn check_hw_sample_rates(cfg: &MixerConfig) -> Vec<String> {
    let mut bad = Vec::new();
    unsafe {
        let Ok(enumerator) =
            CoCreateInstance::<_, IMMDeviceEnumerator>(&MMDeviceEnumerator, None, CLSCTX_ALL)
        else {
            return bad;
        };
        for hw in &cfg.hw_outputs {
            if let Some(ref id) = hw.device_id {
                let h = windows::core::HSTRING::from(id.as_str());
                if let Ok(dev) = enumerator.GetDevice(&h) {
                    let (_, name, sr) = read_device_info(&dev);
                    if let Some(rate) = sr {
                        if rate != 48_000 {
                            bad.push(format!("{}: {} Hz", name, rate));
                        }
                    }
                }
            }
        }
    }
    bad
}

pub fn fix_windows_audio_defaults(cfg: &MixerConfig) -> Result<AudioHealthReport, String> {
    let all_devs = list_audio_devices();
    let render_devs: Vec<AudioDeviceInfo> = all_devs
        .iter()
        .filter(|d| d.kind == "render")
        .cloned()
        .collect();
    let capture_devs: Vec<AudioDeviceInfo> = all_devs
        .iter()
        .filter(|d| d.kind == "capture")
        .cloned()
        .collect();

    let mut errors = Vec::new();

    if let Some(desktop) = find_expected_desktop(cfg, &render_devs) {
        if let Err(e) = set_windows_default_endpoint(&desktop.id, 0) {
            errors.push(e);
        }
        if let Err(e) = set_windows_default_endpoint(&desktop.id, 1) {
            errors.push(e);
        }
    }
    if let Some(call) = find_expected_call(cfg, &render_devs) {
        if let Err(e) = set_windows_default_endpoint(&call.id, 2) {
            errors.push(e);
        }
    }
    if let Some(mic) = find_expected_mic_capture(cfg, &capture_devs) {
        for role in [0, 1, 2] {
            if let Err(e) = set_windows_default_endpoint(&mic.id, role) {
                errors.push(e);
            }
        }
    }

    if !errors.is_empty() {
        return Err(errors.join("; "));
    }
    Ok(check_windows_audio_health(cfg))
}
