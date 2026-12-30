use crate::remote::SharedApp;
use crate::state::{GlobalHotkey, MixerConfig};
use std::collections::HashMap;
use std::sync::atomic::{AtomicU32, Ordering};
use std::sync::Arc;
use std::thread::{self, JoinHandle};

const WM_QUIT: u32 = 0x0012;
const WM_HOTKEY: u32 = 0x0312;
const WM_APP_RELOAD: u32 = 0x8001;
const MOD_NOREPEAT: u32 = 0x4000;

#[repr(C)]
#[derive(Default)]
struct WinPoint {
    x: i32,
    y: i32,
}

#[repr(C)]
#[derive(Default)]
struct WinMsg {
    hwnd: isize,
    message: u32,
    wparam: usize,
    lparam: isize,
    time: u32,
    pt: WinPoint,
}

#[link(name = "user32")]
extern "system" {
    fn RegisterHotKey(hwnd: isize, id: i32, fs_modifiers: u32, vk: u32) -> i32;
    fn UnregisterHotKey(hwnd: isize, id: i32) -> i32;
    fn GetMessageW(lp_msg: *mut WinMsg, hwnd: isize, w_msg_filter_min: u32, w_msg_filter_max: u32) -> i32;
    fn PostThreadMessageW(id_thread: u32, msg: u32, wparam: usize, lparam: isize) -> i32;
}

#[link(name = "kernel32")]
extern "system" {
    fn GetCurrentThreadId() -> u32;
}

pub(crate) fn apply_hotkey_action_to_config(cfg: &mut MixerConfig, hk: &GlobalHotkey) -> Option<String> {
    match hk.action_type.as_str() {
        "TOGGLE_INPUT_MUTE" => {
            if let Some(ch) = cfg.inputs.iter_mut().find(|c| c.id == hk.target_id) {
                ch.muted = !ch.muted;
            }
            None
        }
        "TOGGLE_INPUT_FX" => {
            if let Some(ch) = cfg.inputs.iter_mut().find(|c| c.id == hk.target_id) {
                ch.fx_enabled = !ch.fx_enabled;
            }
            None
        }
        "TOGGLE_OUTPUT_MUTE" => {
            if hk.target_kind == "bus" {
                if let Some(bus) = cfg.buses.iter_mut().find(|b| b.id == hk.target_id) {
                    bus.muted = !bus.muted;
                }
            } else if let Some(hw) = cfg.hw_outputs.iter_mut().find(|h| h.id == hk.target_id) {
                hw.muted = !hw.muted;
            }
            None
        }
        "ADJUST_INPUT_VOLUME" => {
            if let Some(ch) = cfg.inputs.iter_mut().find(|c| c.id == hk.target_id) {
                ch.volume_db = (ch.volume_db + hk.value_db).clamp(-60.0, 12.0);
            }
            None
        }
        "APPLY_USER_PRESET" => {
            let preset = cfg
                .user_presets
                .iter()
                .find(|p| p.id == hk.target_id)
                .cloned();
            if let Some(p) = preset {
                cfg.inputs = p.inputs;
                cfg.hw_outputs = p.hw_outputs;
                cfg.buses = p.buses;
                cfg.active_user_preset = Some(p.id);
            }
            None
        }
        "MEDIA" => {
            if !hk.secondary_id.is_empty() {
                Some(hk.secondary_id.clone())
            } else {
                None
            }
        }
        _ => None,
    }
}

fn dispatch_hotkey(shared: &Arc<SharedApp>, hk: &GlobalHotkey) {
    if hk.action_type == "MEDIA" {
        if !hk.secondary_id.is_empty() {
            shared.media.send_command(&hk.secondary_id);
        }
        return;
    }
    shared.apply_mutation(|cfg| {
        let _ = apply_hotkey_action_to_config(cfg, hk);
    });
}

fn register_all(hotkeys: &[GlobalHotkey]) -> HashMap<i32, GlobalHotkey> {
    let mut active = HashMap::new();
    let mut next_id = 1i32;
    for hk in hotkeys {
        if !hk.enabled || hk.vk_code == 0 {
            continue;
        }
        let ok = unsafe { RegisterHotKey(0, next_id, MOD_NOREPEAT | hk.modifiers, hk.vk_code) };
        if ok != 0 {
            active.insert(next_id, hk.clone());
            next_id += 1;
        } else {
            log::warn!(
                "Failed to register global hotkey '{}' ({})",
                hk.label,
                hk.key_display
            );
        }
    }
    active
}

fn unregister_all(active: &mut HashMap<i32, GlobalHotkey>) {
    for id in active.keys() {
        unsafe {
            let _ = UnregisterHotKey(0, *id);
        }
    }
    active.clear();
}

pub struct HotkeyManager {
    thread_id: Arc<AtomicU32>,
    join_handle: Option<JoinHandle<()>>,
}

impl HotkeyManager {
    pub fn spawn(shared: Arc<SharedApp>) -> Self {
        let thread_id = Arc::new(AtomicU32::new(0));
        let tid_clone = thread_id.clone();

        let join_handle = thread::Builder::new()
            .name("sf-hotkeys".to_string())
            .spawn(move || unsafe {
                let tid = GetCurrentThreadId();
                tid_clone.store(tid, Ordering::Release);

                let initial = shared.config.read().hotkeys.clone();
                let mut active = register_all(&initial);
                let mut msg = WinMsg::default();

                loop {
                    let rc = GetMessageW(&mut msg, 0, 0, 0);
                    if rc <= 0 {
                        break;
                    }
                    match msg.message {
                        WM_APP_RELOAD => {
                            unregister_all(&mut active);
                            let latest = shared.config.read().hotkeys.clone();
                            active = register_all(&latest);
                        }
                        WM_HOTKEY => {
                            let id = msg.wparam as i32;
                            if let Some(hk) = active.get(&id).cloned() {
                                dispatch_hotkey(&shared, &hk);
                            }
                        }
                        _ => {}
                    }
                }

                unregister_all(&mut active);
            })
            .ok();

        Self {
            thread_id,
            join_handle,
        }
    }

    pub fn reload_fn(&self) -> Arc<dyn Fn() + Send + Sync> {
        let tid = self.thread_id.clone();
        Arc::new(move || {
            let t = tid.load(Ordering::Acquire);
            if t != 0 {
                unsafe {
                    let _ = PostThreadMessageW(t, WM_APP_RELOAD, 0, 0);
                }
            }
        })
    }

    pub fn stop(mut self) {
        let t = self.thread_id.load(Ordering::Acquire);
        if t != 0 {
            unsafe {
                let _ = PostThreadMessageW(t, WM_QUIT, 0, 0);
            }
        }
        if let Some(j) = self.join_handle.take() {
            let _ = j.join();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::apply_hotkey_action_to_config;
    use crate::state::{GlobalHotkey, MixerConfig};

    #[test]
    fn hotkey_actions_toggle_and_adjust_cleanly() {
        let mut cfg = MixerConfig::default();
        assert!(!cfg.inputs[0].muted);

        let hk_mute = GlobalHotkey {
            id: "1".to_string(),
            label: "Mute Mic".to_string(),
            modifiers: 6,
            vk_code: 0x4D,
            key_display: "Ctrl + Shift + M".to_string(),
            enabled: true,
            action_type: "TOGGLE_INPUT_MUTE".to_string(),
            target_id: "in-1".to_string(),
            target_kind: "hw".to_string(),
            secondary_id: String::new(),
            value_db: 0.0,
        };
        assert_eq!(apply_hotkey_action_to_config(&mut cfg, &hk_mute), None);
        assert!(cfg.inputs[0].muted);

        let hk_vol = GlobalHotkey {
            action_type: "ADJUST_INPUT_VOLUME".to_string(),
            target_id: "in-1".to_string(),
            value_db: 20.0,
            ..hk_mute.clone()
        };
        apply_hotkey_action_to_config(&mut cfg, &hk_vol);
        assert_eq!(cfg.inputs[0].volume_db, 12.0); // clamped

        let hk_out = GlobalHotkey {
            action_type: "TOGGLE_OUTPUT_MUTE".to_string(),
            target_id: "bus-1".to_string(),
            target_kind: "bus".to_string(),
            ..hk_mute.clone()
        };
        apply_hotkey_action_to_config(&mut cfg, &hk_out);
        assert!(cfg.buses[0].muted);

        let hk_media = GlobalHotkey {
            action_type: "MEDIA".to_string(),
            secondary_id: "play_pause".to_string(),
            ..hk_mute
        };
        assert_eq!(
            apply_hotkey_action_to_config(&mut cfg, &hk_media),
            Some("play_pause".to_string())
        );
    }
}
