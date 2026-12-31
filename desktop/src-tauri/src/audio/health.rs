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

#[derive(Debug, Default, Clone)]
struct DefaultEndpointsSnapshot {
    render_console: Option<(String, String, Option<u32>)>,
    render_multimedia: Option<(String, String, Option<u32>)>,
    render_comms: Option<(String, String, Option<u32>)>,
    capture_console: Option<(String, String, Option<u32>)>,
    capture_comms: Option<(String, String, Option<u32>)>,
    active_device_rates: Vec<(String, u32)>,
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
    // 2. Any SystemLoopback explicitly configured with Hi-Fi Cable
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
    None
}

fn find_expected_call(cfg: &MixerConfig, render_devs: &[AudioDeviceInfo]) -> Option<AudioDeviceInfo> {
    // Only validate render-comms when the user explicitly linked a CALL/DISCORD/CHAT SystemLoopback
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
    None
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

fn collect_active_device_ids(cfg: &MixerConfig) -> Vec<String> {
    let mut ids: Vec<String> = Vec::new();
    let mut push_unique = |id: &str| {
        if !id.is_empty() && !ids.iter().any(|existing| existing.eq_ignore_ascii_case(id)) {
            ids.push(id.to_string());
        }
    };

    for hw in &cfg.hw_outputs {
        if let Some(ref id) = hw.device_id {
            push_unique(id);
        }
        for extra in &hw.extra_devices {
            push_unique(&extra.device_id);
        }
    }
    for bus in &cfg.buses {
        if let Some(ref id) = bus.device_id {
            push_unique(id);
        }
    }
    for ch in &cfg.inputs {
        if let InputSource::SystemLoopback { ref device_id, .. } = ch.source {
            push_unique(device_id);
        }
        for extra in &ch.extra_sources {
            if let InputSource::SystemLoopback { ref device_id, .. } = extra {
                push_unique(device_id);
            }
        }
    }
    ids
}

fn evaluate_audio_health(
    cfg: &MixerConfig,
    render_devs: &[AudioDeviceInfo],
    capture_devs: &[AudioDeviceInfo],
    snapshot: &DefaultEndpointsSnapshot,
) -> AudioHealthReport {
    let exp_desktop = find_expected_desktop(cfg, render_devs);
    let exp_call = find_expected_call(cfg, render_devs);
    let exp_mic = find_expected_mic_capture(cfg, capture_devs);

    let mut items = Vec::new();
    let mut bad_rates = Vec::new();

    // Render Console (default playback)
    if let Some((_, ref n, Some(sr))) = snapshot.render_console {
        if sr != 48_000 {
            bad_rates.push(format!("{}: {} Hz", n, sr));
        }
    }
    let (ren_ok, cur_label, exp_label, detail) = match (&snapshot.render_console, &exp_desktop) {
        (Some((cid, cname, _)), Some(exp)) => {
            let mul_match = snapshot
                .render_multimedia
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
            true,
            cname.clone(),
            "App Routing WASAPI".to_string(),
            "App Routing WASAPI ativo (sem cabos extras obrigatórios).".to_string(),
        ),
        (None, None) => (
            true,
            "Padrão do Windows".to_string(),
            "App Routing WASAPI".to_string(),
            "App Routing WASAPI ativo (sem cabos extras obrigatórios).".to_string(),
        ),
        (None, Some(exp)) => (
            false,
            "Nenhum".to_string(),
            exp.name.clone(),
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
    if let Some((_, ref n, Some(sr))) = snapshot.render_comms {
        if sr != 48_000 {
            bad_rates.push(format!("{}: {} Hz", n, sr));
        }
    }
    let (com_ok, cur_label, exp_label, detail) = match (&snapshot.render_comms, &exp_call) {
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
            true,
            cname.clone(),
            "App Routing WASAPI".to_string(),
            "App Routing WASAPI ativo (sem cabos extras obrigatórios).".to_string(),
        ),
        (None, None) => (
            true,
            "Padrão do Windows".to_string(),
            "App Routing WASAPI".to_string(),
            "App Routing WASAPI ativo (sem cabos extras obrigatórios).".to_string(),
        ),
        (None, Some(exp)) => (
            false,
            "Nenhum".to_string(),
            exp.name.clone(),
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
    if let Some((_, ref n, Some(sr))) = snapshot.capture_console {
        if sr != 48_000 {
            bad_rates.push(format!("{}: {} Hz", n, sr));
        }
    }
    let (cap_ok, cur_label, exp_label, detail) = match (&snapshot.capture_console, &exp_mic) {
        (Some((cid, cname, _)), Some(exp)) => {
            let com_match = snapshot
                .capture_comms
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

    // Check active HW outputs, buses, and SystemLoopback input sample rates
    for (name, rate) in &snapshot.active_device_rates {
        if *rate != 48_000 {
            bad_rates.push(format!("{}: {} Hz", name, rate));
        }
    }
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
            "Todos os dispositivos ativos estão em 48 kHz (sem resampling).".to_string()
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

    let mut snapshot = DefaultEndpointsSnapshot::default();
    unsafe {
        if let Ok(enumerator) =
            CoCreateInstance::<_, IMMDeviceEnumerator>(&MMDeviceEnumerator, None, CLSCTX_ALL)
        {
            snapshot.render_console = query_default_endpoint(&enumerator, eRender, eConsole);
            snapshot.render_multimedia = query_default_endpoint(&enumerator, eRender, eMultimedia);
            snapshot.render_comms = query_default_endpoint(&enumerator, eRender, eCommunications);
            snapshot.capture_console = query_default_endpoint(&enumerator, eCapture, eConsole);
            snapshot.capture_comms = query_default_endpoint(&enumerator, eCapture, eCommunications);
        }
    }
    snapshot.active_device_rates = check_active_device_sample_rates(cfg);

    evaluate_audio_health(cfg, &render_devs, &capture_devs, &snapshot)
}

fn check_active_device_sample_rates(cfg: &MixerConfig) -> Vec<(String, u32)> {
    let mut rates = Vec::new();
    let ids = collect_active_device_ids(cfg);
    unsafe {
        let Ok(enumerator) =
            CoCreateInstance::<_, IMMDeviceEnumerator>(&MMDeviceEnumerator, None, CLSCTX_ALL)
        else {
            return rates;
        };
        for id in ids {
            let h = windows::core::HSTRING::from(id.as_str());
            if let Ok(dev) = enumerator.GetDevice(&h) {
                let (_, name, sr) = read_device_info(&dev);
                if let Some(rate) = sr {
                    rates.push((name, rate));
                }
            }
        }
    }
    rates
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

#[cfg(test)]
mod tests {
    use super::*;

    fn dev(id: &str, name: &str, kind: &str) -> AudioDeviceInfo {
        AudioDeviceInfo {
            id: id.to_string(),
            name: name.to_string(),
            kind: kind.to_string(),
            is_default: false,
        }
    }

    #[test]
    fn vb_cable_only_setup_is_all_ok_without_hifi_or_line1() {
        let mut cfg = MixerConfig::default();
        cfg.hw_outputs[0].device_id = Some("ren-fuxi".to_string());
        cfg.buses[0].device_id = Some("ren-cable".to_string());
        cfg.buses[0].device_name = "CABLE Input (VB-Audio Virtual Cable)".to_string();

        // Even if Hi-Fi Cable and Line 1 exist in the OS, without explicit SystemLoopback links they are NOT required.
        let render_devs = vec![
            dev("ren-fuxi", "Fones de ouvido (Fuxi-H3)", "render"),
            dev("ren-cable", "CABLE Input (VB-Audio Virtual Cable)", "render"),
            dev("ren-hifi", "Hi-Fi Cable Input (VB-Audio Hi-Fi Cable)", "render"),
            dev("ren-line1", "Line 1 (Virtual Audio Cable)", "render"),
        ];
        let capture_devs = vec![
            dev("cap-mic", "Microfone (Fuxi-H3)", "capture"),
            dev("cap-cable", "CABLE Output (VB-Audio Virtual Cable)", "capture"),
        ];

        let snapshot = DefaultEndpointsSnapshot {
            render_console: Some(("ren-fuxi".to_string(), "Fones de ouvido (Fuxi-H3)".to_string(), Some(48_000))),
            render_multimedia: Some(("ren-fuxi".to_string(), "Fones de ouvido (Fuxi-H3)".to_string(), Some(48_000))),
            render_comms: Some(("ren-fuxi".to_string(), "Fones de ouvido (Fuxi-H3)".to_string(), Some(48_000))),
            capture_console: Some(("cap-cable".to_string(), "CABLE Output (VB-Audio Virtual Cable)".to_string(), Some(48_000))),
            capture_comms: Some(("cap-cable".to_string(), "CABLE Output (VB-Audio Virtual Cable)".to_string(), Some(48_000))),
            active_device_rates: vec![
                ("Fones de ouvido (Fuxi-H3)".to_string(), 48_000),
                ("CABLE Input (VB-Audio Virtual Cable)".to_string(), 48_000),
            ],
        };

        assert!(find_expected_desktop(&cfg, &render_devs).is_none());
        assert!(find_expected_call(&cfg, &render_devs).is_none());

        let report = evaluate_audio_health(&cfg, &render_devs, &capture_devs, &snapshot);
        assert!(report.all_ok, "expected all_ok, got items: {:?}", report.items);
        assert_eq!(report.issues_count, 0);
        let ren_def = report.items.iter().find(|i| i.id == "render-default").unwrap();
        let ren_com = report.items.iter().find(|i| i.id == "render-comms").unwrap();
        assert_eq!(ren_def.status, "ok");
        assert_eq!(ren_com.status, "ok");
        assert_eq!(ren_def.expected, "App Routing WASAPI");
        assert_eq!(ren_com.expected, "App Routing WASAPI");
    }

    #[test]
    fn explicit_system_loopback_channels_are_still_validated() {
        let mut cfg = MixerConfig::default();
        cfg.buses[0].device_id = Some("ren-cable".to_string());
        cfg.buses[0].device_name = "CABLE Input (VB-Audio Virtual Cable)".to_string();

        if let Some(desktop) = cfg.inputs.iter_mut().find(|c| c.name.eq_ignore_ascii_case("DESKTOP")) {
            desktop.source = InputSource::SystemLoopback {
                device_id: "ren-hifi".to_string(),
                device_name: "Hi-Fi Cable Input (VB-Audio Hi-Fi Cable)".to_string(),
            };
        }
        if let Some(call) = cfg.inputs.iter_mut().find(|c| {
            let up = c.name.to_uppercase();
            up.contains("CALL") || up.contains("DISCORD")
        }) {
            call.source = InputSource::SystemLoopback {
                device_id: "ren-line1".to_string(),
                device_name: "Line 1 (Virtual Audio Cable)".to_string(),
            };
        }

        let render_devs = vec![
            dev("ren-fuxi", "Fones de ouvido (Fuxi-H3)", "render"),
            dev("ren-cable", "CABLE Input (VB-Audio Virtual Cable)", "render"),
            dev("ren-hifi", "Hi-Fi Cable Input (VB-Audio Hi-Fi Cable)", "render"),
            dev("ren-line1", "Line 1 (Virtual Audio Cable)", "render"),
        ];
        let capture_devs = vec![
            dev("cap-cable", "CABLE Output (VB-Audio Virtual Cable)", "capture"),
        ];

        let snapshot = DefaultEndpointsSnapshot {
            render_console: Some(("ren-fuxi".to_string(), "Fones de ouvido (Fuxi-H3)".to_string(), Some(48_000))),
            render_multimedia: Some(("ren-fuxi".to_string(), "Fones de ouvido (Fuxi-H3)".to_string(), Some(48_000))),
            render_comms: Some(("ren-fuxi".to_string(), "Fones de ouvido (Fuxi-H3)".to_string(), Some(48_000))),
            capture_console: Some(("cap-cable".to_string(), "CABLE Output (VB-Audio Virtual Cable)".to_string(), Some(48_000))),
            capture_comms: Some(("cap-cable".to_string(), "CABLE Output (VB-Audio Virtual Cable)".to_string(), Some(48_000))),
            active_device_rates: vec![],
        };

        let report = evaluate_audio_health(&cfg, &render_devs, &capture_devs, &snapshot);
        assert!(!report.all_ok);
        let ren_def = report.items.iter().find(|i| i.id == "render-default").unwrap();
        let ren_com = report.items.iter().find(|i| i.id == "render-comms").unwrap();
        assert_eq!(ren_def.status, "warn");
        assert_eq!(ren_def.expected, "Hi-Fi Cable Input (VB-Audio Hi-Fi Cable)");
        assert_eq!(ren_com.status, "warn");
        assert_eq!(ren_com.expected, "Line 1 (Virtual Audio Cable)");
    }

    #[test]
    fn non_48khz_active_device_triggers_sample_rate_warning() {
        let mut cfg = MixerConfig::default();
        cfg.hw_outputs[0].device_id = Some("ren-fuxi".to_string());
        cfg.buses[0].device_id = Some("ren-cable".to_string());
        cfg.buses[0].device_name = "CABLE Input (VB-Audio Virtual Cable)".to_string();
        if let Some(desktop) = cfg.inputs.iter_mut().find(|c| c.name.eq_ignore_ascii_case("DESKTOP")) {
            desktop.source = InputSource::SystemLoopback {
                device_id: "ren-hifi".to_string(),
                device_name: "Hi-Fi Cable Input (VB-Audio Hi-Fi Cable)".to_string(),
            };
        }

        let ids = collect_active_device_ids(&cfg);
        assert!(ids.iter().any(|i| i == "ren-fuxi"));
        assert!(ids.iter().any(|i| i == "ren-cable"));
        assert!(ids.iter().any(|i| i == "ren-hifi"));

        let render_devs = vec![
            dev("ren-fuxi", "Fones de ouvido (Fuxi-H3)", "render"),
            dev("ren-cable", "CABLE Input (VB-Audio Virtual Cable)", "render"),
            dev("ren-hifi", "Hi-Fi Cable Input (VB-Audio Hi-Fi Cable)", "render"),
        ];
        let capture_devs = vec![
            dev("cap-cable", "CABLE Output (VB-Audio Virtual Cable)", "capture"),
        ];
        let snapshot = DefaultEndpointsSnapshot {
            render_console: Some(("ren-hifi".to_string(), "Hi-Fi Cable Input (VB-Audio Hi-Fi Cable)".to_string(), Some(48_000))),
            render_multimedia: Some(("ren-hifi".to_string(), "Hi-Fi Cable Input (VB-Audio Hi-Fi Cable)".to_string(), Some(48_000))),
            render_comms: Some(("ren-fuxi".to_string(), "Fones de ouvido (Fuxi-H3)".to_string(), Some(48_000))),
            capture_console: Some(("cap-cable".to_string(), "CABLE Output (VB-Audio Virtual Cable)".to_string(), Some(48_000))),
            capture_comms: Some(("cap-cable".to_string(), "CABLE Output (VB-Audio Virtual Cable)".to_string(), Some(48_000))),
            active_device_rates: vec![
                ("Hi-Fi Cable Input (VB-Audio Hi-Fi Cable)".to_string(), 44_100),
            ],
        };

        let report = evaluate_audio_health(&cfg, &render_devs, &capture_devs, &snapshot);
        assert!(!report.all_ok);
        let sr = report.items.iter().find(|i| i.id == "sample-rate").unwrap();
        assert_eq!(sr.status, "warn");
        assert!(sr.current.contains("44100 Hz"));
    }
}
