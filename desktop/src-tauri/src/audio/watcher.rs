use super::devices::{
    ensure_com, is_third_party_audio_app_device, list_active_audio_apps, list_audio_devices,
};
use super::routing;
use crate::remote::SharedApp;
use crate::state::{AudioAppInfo, AudioDeviceInfo, InputSource, MixerConfig};
use std::collections::{HashMap, HashSet};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::thread::{self, JoinHandle};
use std::time::Duration;

fn is_disallowed_silent_sink(name: &str) -> bool {
    let l = name.to_lowercase();
    l.contains("patchd") || l.contains("16ch") || l.contains("16 ch")
}

pub fn pick_best_silent_sink(cfg: &MixerConfig, devices: &[AudioDeviceInfo]) -> Option<String> {
    let mut reserved: HashSet<String> = HashSet::new();
    for hw in &cfg.hw_outputs {
        if let Some(ref id) = hw.device_id {
            reserved.insert(id.to_lowercase());
        }
        for ex in &hw.extra_devices {
            reserved.insert(ex.device_id.to_lowercase());
        }
    }
    for bus in &cfg.buses {
        if let Some(ref id) = bus.device_id {
            reserved.insert(id.to_lowercase());
        }
    }
    for ch in &cfg.inputs {
        if let InputSource::SystemLoopback { ref device_id, .. } = ch.source {
            reserved.insert(device_id.to_lowercase());
        }
        for ex in &ch.extra_sources {
            if let InputSource::SystemLoopback { ref device_id, .. } = ex {
                reserved.insert(device_id.to_lowercase());
            }
        }
    }

    let is_explicit_eligible = |d: &&AudioDeviceInfo| {
        d.kind == "render"
            && !reserved.contains(&d.id.to_lowercase())
            && !is_disallowed_silent_sink(&d.name)
    };

    if let Some(ref pref) = cfg.silent_sink_device_id {
        if let Some(dev) = devices
            .iter()
            .filter(is_explicit_eligible)
            .find(|d| d.id.eq_ignore_ascii_case(pref))
        {
            return Some(dev.id.clone());
        }
    }

    let hide_tp = cfg.hide_third_party_audio_devices;
    let mut candidates: Vec<&AudioDeviceInfo> = devices
        .iter()
        .filter(is_explicit_eligible)
        .filter(|d| !hide_tp || !is_third_party_audio_app_device(&d.name))
        .collect();
    candidates.sort_by_key(|d| {
        let l = d.name.to_lowercase();
        let tier = if l.contains("digital") || l.contains("s/pdif") || l.contains("spdif") || l.contains("optical") {
            0u8
        } else if l.contains("vb-audio") || l.contains("cable") || l.contains("voicemeeter") || l.contains("virtual") {
            1u8
        } else {
            2u8
        };
        (tier, l)
    });
    candidates.first().map(|d| d.id.clone())
}

pub fn sync_rules_into_config(
    cfg: &mut MixerConfig,
    live_apps: &[AudioAppInfo],
    running_pids_by_exe: &HashMap<String, Vec<u32>>,
) -> bool {
    let mut changed = false;

    let rules_snapshot = cfg.lasso_rules.clone();
    for rule in &rules_snapshot {
        let Some(target_idx) = cfg.inputs.iter().position(|c| c.id == rule.channel_id) else {
            continue;
        };
        if matches!(cfg.inputs[target_idx].source, InputSource::SystemLoopback { .. }) {
            continue;
        }

        let live = live_apps.iter().find(|a| {
            a.is_open && a.pid > 0 && a.process_name.eq_ignore_ascii_case(&rule.process_name)
        });

        if let Some(app) = live {
            let desired = InputSource::AppProcess {
                pid: app.pid,
                process_name: app.process_name.clone(),
                display_name: app.display_name.clone(),
            };

            // Remove this process from all non-target channels
            for (i, ch) in cfg.inputs.iter_mut().enumerate() {
                if i == target_idx {
                    continue;
                }
                let prev_extras = ch.extra_sources.len();
                ch.extra_sources.retain(|s| match s {
                    InputSource::AppProcess { process_name, .. } => {
                        !process_name.eq_ignore_ascii_case(&rule.process_name)
                    }
                    _ => true,
                });
                if ch.extra_sources.len() != prev_extras {
                    changed = true;
                }
                let remove_primary = match &ch.source {
                    InputSource::AppProcess { process_name, .. } => {
                        process_name.eq_ignore_ascii_case(&rule.process_name)
                    }
                    _ => false,
                };
                if remove_primary {
                    ch.source = if let Some(pos) = ch
                        .extra_sources
                        .iter()
                        .position(|s| matches!(s, InputSource::AppProcess { .. }))
                    {
                        ch.extra_sources.remove(pos)
                    } else if !ch.extra_sources.is_empty() {
                        ch.extra_sources.remove(0)
                    } else {
                        InputSource::None
                    };
                    changed = true;
                }
            }

            // Ensure target channel holds exactly one up-to-date AppProcess entry for this exe
            let target = &mut cfg.inputs[target_idx];
            let primary_matches = match &target.source {
                InputSource::AppProcess { process_name, .. } => {
                    process_name.eq_ignore_ascii_case(&rule.process_name)
                }
                _ => false,
            };

            if primary_matches {
                if target.source != desired {
                    target.source = desired;
                    changed = true;
                }
                let prev_len = target.extra_sources.len();
                target.extra_sources.retain(|s| match s {
                    InputSource::AppProcess { process_name, .. } => {
                        !process_name.eq_ignore_ascii_case(&rule.process_name)
                    }
                    _ => true,
                });
                if target.extra_sources.len() != prev_len {
                    changed = true;
                }
            } else if matches!(target.source, InputSource::None) {
                target.source = desired;
                target.extra_sources.retain(|s| match s {
                    InputSource::AppProcess { process_name, .. } => {
                        !process_name.eq_ignore_ascii_case(&rule.process_name)
                    }
                    _ => true,
                });
                changed = true;
            } else {
                let mut found_in_extras = false;
                let mut new_extras = Vec::with_capacity(target.extra_sources.len() + 1);
                for s in target.extra_sources.drain(..) {
                    match &s {
                        InputSource::AppProcess { process_name, .. }
                            if process_name.eq_ignore_ascii_case(&rule.process_name) =>
                        {
                            if !found_in_extras {
                                if s != desired {
                                    changed = true;
                                }
                                new_extras.push(desired.clone());
                                found_in_extras = true;
                            } else {
                                changed = true;
                            }
                        }
                        _ => new_extras.push(s),
                    }
                }
                if !found_in_extras {
                    new_extras.push(desired);
                    changed = true;
                }
                target.extra_sources = new_extras;
            }
        } else {
            let exe_lower = rule.process_name.to_lowercase();
            let still_running = running_pids_by_exe
                .get(&exe_lower)
                .map(|pids| !pids.is_empty())
                .unwrap_or(false);
            if !still_running {
                for ch in &mut cfg.inputs {
                    let prev_extras = ch.extra_sources.len();
                    ch.extra_sources.retain(|s| match s {
                        InputSource::AppProcess { process_name, .. } => {
                            !process_name.eq_ignore_ascii_case(&rule.process_name)
                        }
                        _ => true,
                    });
                    if ch.extra_sources.len() != prev_extras {
                        changed = true;
                    }
                    let prune_primary = match &ch.source {
                        InputSource::AppProcess { process_name, .. } => {
                            process_name.eq_ignore_ascii_case(&rule.process_name)
                        }
                        _ => false,
                    };
                    if prune_primary {
                        ch.source = if !ch.extra_sources.is_empty() {
                            ch.extra_sources.remove(0)
                        } else {
                            InputSource::None
                        };
                        changed = true;
                    }
                }
            }
        }
    }

    changed
}

pub fn spawn_lasso_watcher(shared: Arc<SharedApp>, stop_flag: Arc<AtomicBool>) -> JoinHandle<()> {
    thread::Builder::new()
        .name("sf-lasso-watcher".to_string())
        .spawn(move || {
            ensure_com();
            while !stop_flag.load(Ordering::Acquire) {
                for _ in 0..10 {
                    if stop_flag.load(Ordering::Acquire) {
                        return;
                    }
                    thread::sleep(Duration::from_millis(200));
                }

                let cfg = shared.config.read().clone();
                if cfg.lasso_rules.is_empty() {
                    continue;
                }

                let devices = list_audio_devices();
                let live_apps = list_active_audio_apps();
                let silent_sink_id = pick_best_silent_sink(&cfg, &devices);
                let running_pids_by_exe = routing::snapshot_all_running_pids();

                for rule in &cfg.lasso_rules {

                    let Some(target_ch) = cfg.inputs.iter().find(|c| c.id == rule.channel_id) else {
                        continue;
                    };
                    if matches!(target_ch.source, InputSource::SystemLoopback { .. }) {
                        continue;
                    }

                    if let Some(app) = live_apps.iter().find(|a| {
                        a.is_open
                            && a.pid > 0
                            && a.process_name.eq_ignore_ascii_case(&rule.process_name)
                    }) {
                        if let Some(ref sink) = silent_sink_id {
                            let already_on_sink = app
                                .routed_device_id
                                .as_deref()
                                .map(|s| s.eq_ignore_ascii_case(sink))
                                .unwrap_or(false);
                            if !already_on_sink {
                                let _ = routing::set_app_windows_audio_output(
                                    Some(app.pid),
                                    Some(&rule.process_name),
                                    app.registry_key
                                        .as_deref()
                                        .or(rule.registry_key.as_deref()),
                                    Some(sink),
                                );
                            }
                        }
                    }
                }

                let mut probe = cfg.clone();
                if sync_rules_into_config(&mut probe, &live_apps, &running_pids_by_exe) {
                    shared.apply_mutation(|c| {
                        sync_rules_into_config(c, &live_apps, &running_pids_by_exe);
                    });
                }
            }
        })
        .expect("failed to spawn lasso watcher thread")
}

pub fn restore_all_lassoed_apps(shared: &Arc<SharedApp>) {
    let cfg = shared.config.read().clone();
    let _ = thread::Builder::new()
        .name("sf-lasso-restore".to_string())
        .spawn(move || {
            ensure_com();
            let persisted = routing::list_persisted_audio_apps();
            let mut apps_to_restore: HashMap<String, (String, Vec<String>)> = HashMap::new();

            for rule in &cfg.lasso_rules {
                let is_cable = cfg
                    .inputs
                    .iter()
                    .find(|c| c.id == rule.channel_id)
                    .map(|c| matches!(c.source, InputSource::SystemLoopback { .. }))
                    .unwrap_or(false);
                if is_cable {
                    continue;
                }
                let lower = rule.process_name.to_lowercase();
                let entry = apps_to_restore
                    .entry(lower)
                    .or_insert_with(|| (rule.process_name.clone(), Vec::new()));
                if let Some(ref rk) = rule.registry_key {
                    if !rk.trim().is_empty() && !entry.1.contains(rk) {
                        entry.1.push(rk.clone());
                    }
                }
            }

            for ch in &cfg.inputs {
                for src in std::iter::once(&ch.source).chain(ch.extra_sources.iter()) {
                    if let InputSource::AppProcess { process_name, .. } = src {
                        let lower = process_name.to_lowercase();
                        apps_to_restore
                            .entry(lower)
                            .or_insert_with(|| (process_name.clone(), Vec::new()));
                    }
                }
            }

            for (lower, (proc_name, mut reg_keys)) in apps_to_restore {
                for p in &persisted {
                    if p.process_name.eq_ignore_ascii_case(&lower)
                        && !reg_keys.contains(&p.registry_key)
                    {
                        reg_keys.push(p.registry_key.clone());
                    }
                }
                if reg_keys.is_empty() {
                    let _ =
                        routing::set_app_windows_audio_output(None, Some(&proc_name), None, None);
                } else {
                    for rk in &reg_keys {
                        let _ = routing::set_app_windows_audio_output(
                            None,
                            Some(&proc_name),
                            Some(rk.as_str()),
                            None,
                        );
                    }
                }
            }
        })
        .map(|h| h.join());
}

#[cfg(test)]
mod tests {
    use super::{pick_best_silent_sink, sync_rules_into_config};
    use crate::state::{AudioAppInfo, AudioDeviceInfo, InputSource, LassoRule, MixerConfig};
    use std::collections::HashMap;

    #[test]
    fn pick_best_silent_sink_avoids_hw_and_bus_and_picks_digital() {
        let mut cfg = MixerConfig::default();
        cfg.hw_outputs[0].device_id = Some("hw-fuxi".to_string());
        cfg.hw_outputs[0].device_name = "Fones de ouvido (Fuxi-H3 )".to_string();
        cfg.buses[0].device_id = Some("bus-cable".to_string());
        cfg.buses[0].device_name = "CABLE Input (VB-Audio Virtual Cable)".to_string();

        let devices = vec![
            AudioDeviceInfo {
                id: "hw-fuxi".to_string(),
                name: "Fones de ouvido (Fuxi-H3 )".to_string(),
                kind: "render".to_string(),
                is_default: true,
            },
            AudioDeviceInfo {
                id: "bus-cable".to_string(),
                name: "CABLE Input (VB-Audio Virtual Cable)".to_string(),
                kind: "render".to_string(),
                is_default: false,
            },
            AudioDeviceInfo {
                id: "cable-16ch".to_string(),
                name: "CABLE In 16ch (VB-Audio Virtual Cable)".to_string(),
                kind: "render".to_string(),
                is_default: false,
            },
            AudioDeviceInfo {
                id: "patchd-1".to_string(),
                name: "Patchd Cable 1 (Patchd Cable 1)".to_string(),
                kind: "render".to_string(),
                is_default: false,
            },
            AudioDeviceInfo {
                id: "realtek-digital".to_string(),
                name: "Realtek Digital Output (Realtek(R) Audio)".to_string(),
                kind: "render".to_string(),
                is_default: false,
            },
        ];

        assert_eq!(
            pick_best_silent_sink(&cfg, &devices),
            Some("realtek-digital".to_string())
        );

        // Even if user previously saved a reserved bus ID, never pick it
        cfg.silent_sink_device_id = Some("bus-cable".to_string());
        assert_eq!(
            pick_best_silent_sink(&cfg, &devices),
            Some("realtek-digital".to_string())
        );
    }

    #[test]
    fn pick_best_silent_sink_respects_hide_third_party_flag() {
        let mut cfg = MixerConfig::default();
        cfg.hide_third_party_audio_devices = true;
        let devices = vec![
            AudioDeviceInfo {
                id: "patchd-1".to_string(),
                name: "Patchd Cable 1".to_string(),
                kind: "render".to_string(),
                is_default: false,
            },
            AudioDeviceInfo {
                id: "sonar-gaming".to_string(),
                name: "SteelSeries Sonar - Gaming".to_string(),
                kind: "render".to_string(),
                is_default: false,
            },
            AudioDeviceInfo {
                id: "vm-vaio".to_string(),
                name: "Voicemeeter Input (VB-Audio Voicemeeter VAIO)".to_string(),
                kind: "render".to_string(),
                is_default: false,
            },
            AudioDeviceInfo {
                id: "vb-cable".to_string(),
                name: "CABLE Input (VB-Audio Virtual Cable)".to_string(),
                kind: "render".to_string(),
                is_default: false,
            },
        ];

        // With hide_third_party = true, skips Patchd/Sonar/Voicemeeter and picks VB-CABLE
        assert_eq!(
            pick_best_silent_sink(&cfg, &devices),
            Some("vb-cable".to_string())
        );

        // If only third-party devices exist when hide_third_party = true, auto-pick returns None
        let only_tp = vec![
            devices[0].clone(),
            devices[1].clone(),
            devices[2].clone(),
        ];
        assert_eq!(pick_best_silent_sink(&cfg, &only_tp), None);

        // Explicit user selection of Voicemeeter is still honored (not patchd/16ch)
        cfg.silent_sink_device_id = Some("vm-vaio".to_string());
        assert_eq!(
            pick_best_silent_sink(&cfg, &only_tp),
            Some("vm-vaio".to_string())
        );

        // Explicit Patchd selection is still rejected
        cfg.silent_sink_device_id = Some("patchd-1".to_string());
        assert_eq!(pick_best_silent_sink(&cfg, &only_tp), None);

        // With hide_third_party = false, automatic selection allows Voicemeeter
        cfg.silent_sink_device_id = None;
        cfg.hide_third_party_audio_devices = false;
        assert_eq!(
            pick_best_silent_sink(&cfg, &only_tp),
            Some("vm-vaio".to_string())
        );
    }

    #[test]
    fn sync_rules_rebinds_new_pid_and_prunes_dead_pid() {
        let mut cfg = MixerConfig::default();
        cfg.lasso_rules.push(LassoRule {
            process_name: "chrome.exe".to_string(),
            display_name: "Google Chrome".to_string(),
            channel_id: "in-2".to_string(),
            registry_key: None,
        });
        cfg.inputs[1].source = InputSource::AppProcess {
            pid: 1001,
            process_name: "chrome.exe".to_string(),
            display_name: "Google Chrome".to_string(),
        };

        // Case 1: app restarted with new PID 2002
        let live_apps = vec![AudioAppInfo {
            pid: 2002,
            process_name: "chrome.exe".to_string(),
            display_name: "Google Chrome".to_string(),
            is_playing: true,
            device_name: "Realtek Digital Output".to_string(),
            is_open: true,
            routed_device_id: None,
            routed_device_name: None,
            registry_key: None,
            volume: 1.0,
            muted: false,
            peak_db: -60.0,
        }];
        let mut pids = HashMap::new();
        pids.insert("chrome.exe".to_string(), vec![2002]);

        assert!(sync_rules_into_config(&mut cfg, &live_apps, &pids));
        assert_eq!(
            cfg.inputs[1].source,
            InputSource::AppProcess {
                pid: 2002,
                process_name: "chrome.exe".to_string(),
                display_name: "Google Chrome".to_string(),
            }
        );

        // Idempotent when nothing changed
        assert!(!sync_rules_into_config(&mut cfg, &live_apps, &pids));

        // Case 2: app closed completely -> source pruned, rule preserved
        pids.insert("chrome.exe".to_string(), vec![]);
        assert!(sync_rules_into_config(&mut cfg, &[], &pids));
        assert_eq!(cfg.inputs[1].source, InputSource::None);
        assert_eq!(cfg.lasso_rules.len(), 1);
    }
}
