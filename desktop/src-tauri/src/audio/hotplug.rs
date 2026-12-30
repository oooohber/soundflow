use super::devices::ensure_com;
use crate::remote::SharedApp;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::thread::{self, JoinHandle};
use std::time::Duration;
use tauri::Emitter;
use windows::core::{implement, PCWSTR};
use windows::Win32::Media::Audio::{
    EDataFlow, ERole, IMMDeviceEnumerator, IMMNotificationClient, IMMNotificationClient_Impl,
    MMDeviceEnumerator, DEVICE_STATE,
};
use windows::Win32::System::Com::{CoCreateInstance, CLSCTX_ALL};
use windows::Win32::UI::Shell::PropertiesSystem::PROPERTYKEY;

#[implement(IMMNotificationClient)]
struct EndpointNotifier {
    shared: Arc<SharedApp>,
    pending_ui_notify: Arc<AtomicBool>,
}

impl EndpointNotifier {
    fn trigger(&self) {
        // Lock-free hint to AudioEngine — zero latency impact on real-time audio threads
        self.shared.engine.notify_device_change();
        self.pending_ui_notify.store(true, Ordering::Release);
    }
}

impl IMMNotificationClient_Impl for EndpointNotifier_Impl {
    fn OnDeviceStateChanged(
        &self,
        _pwstrdeviceid: &PCWSTR,
        _dwnewstate: DEVICE_STATE,
    ) -> windows::core::Result<()> {
        self.trigger();
        Ok(())
    }

    fn OnDeviceAdded(&self, _pwstrdeviceid: &PCWSTR) -> windows::core::Result<()> {
        self.trigger();
        Ok(())
    }

    fn OnDeviceRemoved(&self, _pwstrdeviceid: &PCWSTR) -> windows::core::Result<()> {
        self.trigger();
        Ok(())
    }

    fn OnDefaultDeviceChanged(
        &self,
        _flow: EDataFlow,
        _role: ERole,
        _pwstrdefaultdeviceid: &PCWSTR,
    ) -> windows::core::Result<()> {
        self.trigger();
        Ok(())
    }

    fn OnPropertyValueChanged(
        &self,
        _pwstrdeviceid: &PCWSTR,
        _key: &PROPERTYKEY,
    ) -> windows::core::Result<()> {
        Ok(())
    }
}

pub fn spawn_hotplug_watcher(shared: Arc<SharedApp>, stop_flag: Arc<AtomicBool>) -> Option<JoinHandle<()>> {
    thread::Builder::new()
        .name("sf-hotplug".to_string())
        .spawn(move || {
            ensure_com();
            let pending_ui_notify = Arc::new(AtomicBool::new(false));
            unsafe {
                let Ok(enumerator): Result<IMMDeviceEnumerator, _> =
                    CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL)
                else {
                    log::warn!("Hot-plug watcher: failed to create IMMDeviceEnumerator");
                    return;
                };

                let client: IMMNotificationClient = EndpointNotifier {
                    shared: shared.clone(),
                    pending_ui_notify: pending_ui_notify.clone(),
                }
                .into();

                if enumerator
                    .RegisterEndpointNotificationCallback(&client)
                    .is_err()
                {
                    log::warn!("Hot-plug watcher: failed to register IMMNotificationClient");
                    return;
                }

                while !stop_flag.load(Ordering::Acquire) {
                    thread::sleep(Duration::from_millis(300));
                    if pending_ui_notify.swap(false, Ordering::AcqRel) {
                        if let Some(handle) = shared.app_handle.read().as_ref() {
                            let _ = handle.emit("audio-devices-changed", ());
                        }
                    }
                }

                let _ = enumerator.UnregisterEndpointNotificationCallback(&client);
            }
        })
        .ok()
}
