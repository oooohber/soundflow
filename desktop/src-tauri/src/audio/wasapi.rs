use super::devices::ensure_com;
use crate::state::LatencyProfile;
use rtrb::{Consumer, Producer};
use std::sync::atomic::{AtomicBool, AtomicU32, Ordering};
use std::sync::Arc;
use std::thread::{self, JoinHandle};
use windows::core::{implement, w, Interface, HSTRING, HRESULT};
use windows::Win32::Foundation::{CloseHandle, HANDLE, WAIT_OBJECT_0};
use windows::Win32::Media::Audio::{
    ActivateAudioInterfaceAsync, eCapture, eRender, IActivateAudioInterfaceAsyncOperation,
    IActivateAudioInterfaceCompletionHandler, IActivateAudioInterfaceCompletionHandler_Impl,
    IAudioCaptureClient, IAudioClient, IAudioClient3, IAudioRenderClient, IMMDevice,
    IMMDeviceEnumerator, MMDeviceEnumerator, AUDCLNT_BUFFERFLAGS_SILENT,
    AUDCLNT_SHAREMODE_EXCLUSIVE, AUDCLNT_SHAREMODE_SHARED, AUDCLNT_STREAMFLAGS_AUTOCONVERTPCM,
    AUDCLNT_STREAMFLAGS_EVENTCALLBACK, AUDCLNT_STREAMFLAGS_LOOPBACK,
    AUDCLNT_STREAMFLAGS_SRC_DEFAULT_QUALITY, AUDIOCLIENT_ACTIVATION_PARAMS,
    AUDIOCLIENT_ACTIVATION_PARAMS_0, AUDIOCLIENT_ACTIVATION_TYPE_PROCESS_LOOPBACK,
    AUDIOCLIENT_PROCESS_LOOPBACK_PARAMS, PROCESS_LOOPBACK_MODE_INCLUDE_TARGET_PROCESS_TREE,
    VIRTUAL_AUDIO_DEVICE_PROCESS_LOOPBACK, WAVEFORMATEX, WAVEFORMATEXTENSIBLE,
};
use windows::Win32::System::Com::{CoCreateInstance, CoTaskMemFree, CLSCTX_ALL};
use windows::Win32::System::Threading::{CreateEventW, SetEvent, WaitForSingleObject};
use windows_core::imp::{
    BLOB, PROPVARIANT as RAW_PROPVARIANT, PROPVARIANT_0, PROPVARIANT_0_0, PROPVARIANT_0_0_0,
};
use windows::Win32::System::Variant::VT_BLOB;

const SAMPLE_RATE: u32 = 48_000;
const CHANNELS: u16 = 2;
const WAVE_FORMAT_IEEE_FLOAT_TAG: u16 = 3;
const WAVE_FORMAT_EXTENSIBLE: u16 = 0xFFFE;
const KSDATAFORMAT_SUBTYPE_IEEE_FLOAT: windows::core::GUID =
    windows::core::GUID::from_u128(0x00000003_0000_0010_8000_00aa00389b71);

const AUDCLNT_E_NOT_INITIALIZED_HR: i32 = 0x88890001u32 as i32;
const AUDCLNT_E_ALREADY_INITIALIZED_HR: i32 = 0x88890002u32 as i32;
const AUDCLNT_E_DEVICE_INVALIDATED_HR: i32 = 0x88890004u32 as i32;
const AUDCLNT_E_BUFFER_ERROR_HR: i32 = 0x8889000Eu32 as i32;
const AUDCLNT_E_SERVICE_NOT_RUNNING_HR: i32 = 0x88890010u32 as i32;
const AUDCLNT_E_RESOURCES_INVALIDATED_HR: i32 = 0x88890026u32 as i32;

pub(crate) fn is_fatal_wasapi_hr(hr: i32) -> bool {
    matches!(
        hr,
        AUDCLNT_E_DEVICE_INVALIDATED_HR
            | AUDCLNT_E_RESOURCES_INVALIDATED_HR
            | AUDCLNT_E_SERVICE_NOT_RUNNING_HR
            | AUDCLNT_E_NOT_INITIALIZED_HR
            | AUDCLNT_E_ALREADY_INITIALIZED_HR
            | AUDCLNT_E_BUFFER_ERROR_HR
    )
}

pub(crate) fn align_shared_period(min_p: u32, max_p: u32, fund_p: u32, target: u32) -> u32 {
    if max_p <= min_p {
        return min_p;
    }
    let base = target.max(min_p);
    if fund_p == 0 {
        return base.min(max_p);
    }
    let rounded_up = ((base.saturating_add(fund_p - 1)) / fund_p).saturating_mul(fund_p);
    if rounded_up <= max_p {
        rounded_up.max(min_p)
    } else {
        let rounded_down = (max_p / fund_p) * fund_p;
        if rounded_down >= min_p {
            rounded_down
        } else {
            min_p
        }
    }
}

struct AliveGuard(Arc<AtomicBool>);
impl Drop for AliveGuard {
    fn drop(&mut self) {
        self.0.store(false, Ordering::Release);
    }
}

pub struct WorkerHandle {
    stop_flag: Arc<AtomicBool>,
    alive_flag: Arc<AtomicBool>,
    started_flag: Arc<AtomicBool>,
    join_handle: Option<JoinHandle<()>>,
}

impl WorkerHandle {
    pub fn is_alive(&self) -> bool {
        self.alive_flag.load(Ordering::Acquire)
    }

    pub fn was_started(&self) -> bool {
        self.started_flag.load(Ordering::Acquire)
    }

    pub fn stop(mut self) {
        self.stop_flag.store(true, Ordering::Release);
        if let Some(j) = self.join_handle.take() {
            let _ = j.join();
        }
    }
}

impl Drop for WorkerHandle {
    fn drop(&mut self) {
        self.stop_flag.store(true, Ordering::Release);
        if let Some(j) = self.join_handle.take() {
            let _ = j.join();
        }
    }
}

fn make_stereo_float_waveformat() -> WAVEFORMATEX {
    WAVEFORMATEX {
        wFormatTag: WAVE_FORMAT_IEEE_FLOAT_TAG,
        nChannels: CHANNELS,
        nSamplesPerSec: SAMPLE_RATE,
        nAvgBytesPerSec: SAMPLE_RATE * (CHANNELS as u32) * 4,
        nBlockAlign: CHANNELS * 4,
        wBitsPerSample: 32,
        cbSize: 0,
    }
}

unsafe fn is_native_48k_stereo_float(pwfx: *const WAVEFORMATEX) -> bool {
    if pwfx.is_null() {
        return false;
    }
    let wf = &*pwfx;
    if wf.nSamplesPerSec != SAMPLE_RATE || wf.nChannels != 2 || wf.wBitsPerSample != 32 {
        return false;
    }
    if wf.wFormatTag == WAVE_FORMAT_IEEE_FLOAT_TAG {
        return true;
    }
    if wf.wFormatTag == WAVE_FORMAT_EXTENSIBLE {
        let ext = &*(pwfx as *const WAVEFORMATEXTENSIBLE);
        let sub_fmt = std::ptr::addr_of!(ext.SubFormat).read_unaligned();
        return sub_fmt == KSDATAFORMAT_SUBTYPE_IEEE_FLOAT;
    }
    false
}

unsafe fn open_device_by_id(device_id: &str) -> Option<IMMDevice> {
    let enumerator: IMMDeviceEnumerator =
        CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL).ok()?;
    let h_id = HSTRING::from(device_id);
    enumerator.GetDevice(&h_id).ok()
}

#[implement(IActivateAudioInterfaceCompletionHandler)]
struct ActivationHandler {
    event: HANDLE,
}

impl IActivateAudioInterfaceCompletionHandler_Impl for ActivationHandler_Impl {
    fn ActivateCompleted(
        &self,
        _operation: Option<&IActivateAudioInterfaceAsyncOperation>,
    ) -> windows::core::Result<()> {
        unsafe {
            let _ = SetEvent(self.event);
        }
        Ok(())
    }
}

unsafe fn activate_process_loopback_client(pid: u32) -> Option<IAudioClient> {
    let mut params = AUDIOCLIENT_ACTIVATION_PARAMS {
        ActivationType: AUDIOCLIENT_ACTIVATION_TYPE_PROCESS_LOOPBACK,
        Anonymous: AUDIOCLIENT_ACTIVATION_PARAMS_0 {
            ProcessLoopbackParams: AUDIOCLIENT_PROCESS_LOOPBACK_PARAMS {
                TargetProcessId: pid,
                ProcessLoopbackMode: PROCESS_LOOPBACK_MODE_INCLUDE_TARGET_PROCESS_TREE,
            },
        },
    };

    let mut prop = std::mem::ManuallyDrop::new(RAW_PROPVARIANT {
        Anonymous: PROPVARIANT_0 {
            Anonymous: PROPVARIANT_0_0 {
                vt: VT_BLOB.0,
                wReserved1: 0,
                wReserved2: 0,
                wReserved3: 0,
                Anonymous: PROPVARIANT_0_0_0 {
                    blob: BLOB {
                        cbSize: std::mem::size_of::<AUDIOCLIENT_ACTIVATION_PARAMS>() as u32,
                        pBlobData: (&mut params as *mut AUDIOCLIENT_ACTIVATION_PARAMS) as *mut u8,
                    },
                },
            },
        },
    });

    let event = CreateEventW(None, false, false, None).ok()?;
    let handler: IActivateAudioInterfaceCompletionHandler = ActivationHandler { event }.into();
    let prop_ptr = (&*prop as *const RAW_PROPVARIANT) as *const windows::core::PROPVARIANT;
    let op = ActivateAudioInterfaceAsync(
        VIRTUAL_AUDIO_DEVICE_PROCESS_LOOPBACK,
        &IAudioClient::IID,
        Some(prop_ptr),
        &handler,
    )
    .ok();

    let Some(op) = op else {
        let _ = CloseHandle(event);
        return None;
    };

    let wait = WaitForSingleObject(event, 3000);
    let _ = CloseHandle(event);
    if wait != WAIT_OBJECT_0 {
        return None;
    }

    let mut hr = HRESULT(0);
    let mut unk = None;
    if op.GetActivateResult(&mut hr, &mut unk).is_err() || hr.is_err() {
        return None;
    }
    let client = unk?.cast::<IAudioClient>().ok();
    let _ = &mut prop;
    client
}

#[derive(Clone, Copy)]
pub enum CaptureMode {
    HardwareMic,
    SystemLoopback,
    ProcessLoopback(u32),
}

pub fn spawn_capture_worker(
    device_id: Option<String>,
    mode: CaptureMode,
    mut producer: Producer<f32>,
) -> WorkerHandle {
    let stop_flag = Arc::new(AtomicBool::new(false));
    let stop_clone = stop_flag.clone();
    let alive_flag = Arc::new(AtomicBool::new(true));
    let alive_clone = alive_flag.clone();
    let started_flag = Arc::new(AtomicBool::new(false));
    let started_clone = started_flag.clone();

    let join_handle = thread::Builder::new()
        .name("sf-capture".to_string())
        .spawn(move || {
            let _alive_guard = AliveGuard(alive_clone);
            ensure_com();
            unsafe {
                let _rt_guard = super::rt::RtAudioGuard::enter_pro_audio(false);

                let client: Option<IAudioClient> = match mode {
                    CaptureMode::ProcessLoopback(pid) => activate_process_loopback_client(pid),
                    CaptureMode::HardwareMic | CaptureMode::SystemLoopback => {
                        let dev = if let Some(ref id) = device_id {
                            open_device_by_id(id)
                        } else {
                            let enumerator: Option<IMMDeviceEnumerator> =
                                CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL).ok();
                            let flow = match mode {
                                CaptureMode::HardwareMic => eCapture,
                                _ => eRender,
                            };
                            enumerator.and_then(|e| {
                                e.GetDefaultAudioEndpoint(
                                    flow,
                                    windows::Win32::Media::Audio::eConsole,
                                )
                                .ok()
                            })
                        };
                        dev.and_then(|d| d.Activate::<IAudioClient>(CLSCTX_ALL, None).ok())
                    }
                };

                let Some(client) = client else {
                    log::warn!("Failed to activate WASAPI capture client");
                    return;
                };

                let desired_fmt = make_stereo_float_waveformat();
                let init_res = match mode {
                    CaptureMode::ProcessLoopback(_) => {
                        let base_flags =
                            AUDCLNT_STREAMFLAGS_LOOPBACK | AUDCLNT_STREAMFLAGS_EVENTCALLBACK;
                        let first = client.Initialize(
                            AUDCLNT_SHAREMODE_SHARED,
                            base_flags,
                            200_000,
                            0,
                            &desired_fmt,
                            None,
                        );
                        if first.is_ok() {
                            first
                        } else {
                            let fallback_flags = base_flags
                                | AUDCLNT_STREAMFLAGS_AUTOCONVERTPCM
                                | AUDCLNT_STREAMFLAGS_SRC_DEFAULT_QUALITY;
                            client.Initialize(
                                AUDCLNT_SHAREMODE_SHARED,
                                fallback_flags,
                                200_000,
                                0,
                                &desired_fmt,
                                None,
                            )
                        }
                    }
                    CaptureMode::SystemLoopback => {
                        let flags = AUDCLNT_STREAMFLAGS_LOOPBACK
                            | AUDCLNT_STREAMFLAGS_EVENTCALLBACK
                            | AUDCLNT_STREAMFLAGS_AUTOCONVERTPCM
                            | AUDCLNT_STREAMFLAGS_SRC_DEFAULT_QUALITY;
                        client.Initialize(
                            AUDCLNT_SHAREMODE_SHARED,
                            flags,
                            200_000,
                            0,
                            &desired_fmt,
                            None,
                        )
                    }
                    CaptureMode::HardwareMic => {
                        let flags = AUDCLNT_STREAMFLAGS_EVENTCALLBACK
                            | AUDCLNT_STREAMFLAGS_AUTOCONVERTPCM
                            | AUDCLNT_STREAMFLAGS_SRC_DEFAULT_QUALITY;
                        client.Initialize(
                            AUDCLNT_SHAREMODE_SHARED,
                            flags,
                            200_000,
                            0,
                            &desired_fmt,
                            None,
                        )
                    }
                };

                if init_res.is_err() {
                    log::warn!("Failed to initialize WASAPI capture client");
                    return;
                }

                let Ok(event) = CreateEventW(None, false, false, None) else {
                    return;
                };
                if client.SetEventHandle(event).is_err() {
                    let _ = CloseHandle(event);
                    return;
                }

                let Ok(capture_client) = client.GetService::<IAudioCaptureClient>() else {
                    let _ = CloseHandle(event);
                    return;
                };

                if client.Start().is_err() {
                    let _ = CloseHandle(event);
                    return;
                }
                started_clone.store(true, Ordering::Release);

                let mut invalidated = false;
                let mut consecutive_errs: u32 = 0;
                while !stop_clone.load(Ordering::Acquire) && !invalidated {
                    let _ = WaitForSingleObject(event, 40);
                    if stop_clone.load(Ordering::Acquire) {
                        break;
                    }

                    loop {
                        let pkt_frames = match capture_client.GetNextPacketSize() {
                            Ok(n) => {
                                consecutive_errs = 0;
                                n
                            }
                            Err(e) => {
                                let hr = e.code().0;
                                if matches!(
                                    hr,
                                    AUDCLNT_E_DEVICE_INVALIDATED_HR
                                        | AUDCLNT_E_RESOURCES_INVALIDATED_HR
                                        | AUDCLNT_E_SERVICE_NOT_RUNNING_HR
                                ) {
                                    log::warn!("Capture GetNextPacketSize fatal error: 0x{:08X}", hr);
                                    invalidated = true;
                                } else {
                                    consecutive_errs = consecutive_errs.saturating_add(1);
                                    if consecutive_errs >= 5 {
                                        log::warn!("Capture GetNextPacketSize repeated errors (last=0x{:08X}), restarting", hr);
                                        invalidated = true;
                                    }
                                }
                                break;
                            }
                        };
                        if pkt_frames == 0 {
                            break;
                        }
                        let mut data_ptr = std::ptr::null_mut();
                        let mut num_frames = 0u32;
                        let mut buf_flags = 0u32;
                        if let Err(e) = capture_client
                            .GetBuffer(&mut data_ptr, &mut num_frames, &mut buf_flags, None, None)
                        {
                            let hr = e.code().0;
                            if matches!(
                                hr,
                                AUDCLNT_E_DEVICE_INVALIDATED_HR
                                    | AUDCLNT_E_RESOURCES_INVALIDATED_HR
                                    | AUDCLNT_E_SERVICE_NOT_RUNNING_HR
                            ) {
                                log::warn!("Capture GetBuffer fatal error: 0x{:08X}", hr);
                                invalidated = true;
                            } else {
                                consecutive_errs = consecutive_errs.saturating_add(1);
                                if consecutive_errs >= 5 {
                                    log::warn!("Capture GetBuffer repeated errors (last=0x{:08X}), restarting", hr);
                                    invalidated = true;
                                }
                            }
                            break;
                        }

                        let samples_needed = (num_frames as usize) * 2;
                        let to_write = samples_needed.min(producer.slots()) & !1;
                        let is_silent = (buf_flags & (AUDCLNT_BUFFERFLAGS_SILENT.0 as u32)) != 0
                            || data_ptr.is_null();

                        if to_write >= 2 {
                            if let Ok(mut chunk) = producer.write_chunk(to_write) {
                                let len = chunk.len();
                                let (s1, s2) = chunk.as_mut_slices();
                                if is_silent {
                                    s1.fill(0.0);
                                    s2.fill(0.0);
                                } else {
                                    let src = std::slice::from_raw_parts(data_ptr as *const f32, len);
                                    let split = s1.len();
                                    s1.copy_from_slice(&src[..split]);
                                    s2.copy_from_slice(&src[split..]);
                                }
                                chunk.commit_all();
                            }
                        }

                        if let Err(e) = capture_client.ReleaseBuffer(num_frames) {
                            let hr = e.code().0;
                            if matches!(
                                hr,
                                AUDCLNT_E_DEVICE_INVALIDATED_HR
                                    | AUDCLNT_E_RESOURCES_INVALIDATED_HR
                                    | AUDCLNT_E_SERVICE_NOT_RUNNING_HR
                            ) {
                                log::warn!("Capture ReleaseBuffer fatal error: 0x{:08X}", hr);
                                invalidated = true;
                            } else {
                                consecutive_errs = consecutive_errs.saturating_add(1);
                                if consecutive_errs >= 5 {
                                    log::warn!("Capture ReleaseBuffer repeated errors (last=0x{:08X}), restarting", hr);
                                    invalidated = true;
                                }
                            }
                            break;
                        }
                        consecutive_errs = 0;
                    }
                }

                let _ = client.Stop();
                let _ = CloseHandle(event);
            }
        })
        .ok();

    WorkerHandle {
        stop_flag,
        alive_flag,
        started_flag,
        join_handle,
    }
}

pub fn spawn_render_worker(
    device_id: String,
    exclusive_mode: bool,
    profile: LatencyProfile,
    mut consumer: Consumer<f32>,
    latency_ms_out: Arc<AtomicU32>,
) -> WorkerHandle {
    let stop_flag = Arc::new(AtomicBool::new(false));
    let stop_clone = stop_flag.clone();
    let alive_flag = Arc::new(AtomicBool::new(true));
    let alive_clone = alive_flag.clone();
    let started_flag = Arc::new(AtomicBool::new(false));
    let started_clone = started_flag.clone();

    let join_handle = thread::Builder::new()
        .name("sf-render".to_string())
        .spawn(move || {
            let _alive_guard = AliveGuard(alive_clone);
            ensure_com();
            unsafe {
                let _rt_guard = super::rt::RtAudioGuard::enter_pro_audio(false);

                let Some(device) = open_device_by_id(&device_id) else {
                    log::warn!("Render device not found: {}", device_id);
                    return;
                };

                let Ok(client) = device.Activate::<IAudioClient>(CLSCTX_ALL, None) else {
                    log::warn!("Failed to activate IAudioClient for render {}", device_id);
                    return;
                };

                let desired_fmt = make_stereo_float_waveformat();
                let mut initialized = false;
                let mut effective_period_frames: Option<u32> = None;

                // Try IAudioClient3 ultra-low-latency shared mode if not exclusive and native is 48kHz stereo float
                if !exclusive_mode {
                    if let Ok(client3) = client.cast::<IAudioClient3>() {
                        if let Ok(mix_ptr) = client3.GetMixFormat() {
                            if is_native_48k_stereo_float(mix_ptr) {
                                let mut def_p = 0u32;
                                let mut fund_p = 0u32;
                                let mut min_p = 0u32;
                                let mut max_p = 0u32;
                                if client3
                                    .GetSharedModeEnginePeriod(
                                        mix_ptr,
                                        &mut def_p,
                                        &mut fund_p,
                                        &mut min_p,
                                        &mut max_p,
                                    )
                                    .is_ok()
                                {
                                    let chosen = align_shared_period(
                                        min_p,
                                        max_p,
                                        fund_p,
                                        profile.iaudioclient3_target_frames(),
                                    );
                                    if client3
                                        .InitializeSharedAudioStream(
                                            AUDCLNT_STREAMFLAGS_EVENTCALLBACK,
                                            chosen,
                                            mix_ptr,
                                            None,
                                        )
                                        .is_ok()
                                    {
                                        initialized = true;
                                        effective_period_frames = Some(chosen);
                                    }
                                }
                            }
                            CoTaskMemFree(Some(mix_ptr as *const _));
                        }
                    }
                } else {
                    // Attempt exclusive mode 5ms
                    if client
                        .Initialize(
                            AUDCLNT_SHAREMODE_EXCLUSIVE,
                            AUDCLNT_STREAMFLAGS_EVENTCALLBACK,
                            50_000,
                            50_000,
                            &desired_fmt,
                            None,
                        )
                        .is_ok()
                    {
                        initialized = true;
                        effective_period_frames = Some(240);
                    }
                }

                // Fallback to event-driven shared mode with AUTOCONVERTPCM using selected profile buffer
                if !initialized {
                    let flags = AUDCLNT_STREAMFLAGS_EVENTCALLBACK
                        | AUDCLNT_STREAMFLAGS_AUTOCONVERTPCM
                        | AUDCLNT_STREAMFLAGS_SRC_DEFAULT_QUALITY;
                    if client
                        .Initialize(
                            AUDCLNT_SHAREMODE_SHARED,
                            flags,
                            profile.fallback_buffer_hns(),
                            0,
                            &desired_fmt,
                            None,
                        )
                        .is_err()
                    {
                        log::warn!("Failed to initialize WASAPI render client {}", device_id);
                        return;
                    }
                }

                let Ok(buffer_frames) = client.GetBufferSize() else {
                    return;
                };
                let lat_ms = if let Some(period_frames) = effective_period_frames {
                    (period_frames as f32 / SAMPLE_RATE as f32) * 1000.0
                } else {
                    (buffer_frames as f32 / SAMPLE_RATE as f32) * 500.0
                };
                latency_ms_out.store(lat_ms.to_bits(), Ordering::Relaxed);

                let Ok(event) = CreateEventW(None, false, false, None) else {
                    return;
                };
                if client.SetEventHandle(event).is_err() {
                    let _ = CloseHandle(event);
                    return;
                }

                let Ok(render_client) = client.GetService::<IAudioRenderClient>() else {
                    let _ = CloseHandle(event);
                    return;
                };

                // Pre-fill silence
                if let Ok(ptr) = render_client.GetBuffer(buffer_frames) {
                    std::ptr::write_bytes(ptr, 0, (buffer_frames as usize) * 8);
                    let _ = render_client.ReleaseBuffer(buffer_frames, 0);
                }

                if client.Start().is_err() {
                    let _ = CloseHandle(event);
                    return;
                }
                started_clone.store(true, Ordering::Release);

                let mut last_l = 0.0f32;
                let mut last_r = 0.0f32;
                let mut was_underrun = false;
                let mut consecutive_errs: u32 = 0;
                let mut zero_avail_streak: u32 = 0;

                while !stop_clone.load(Ordering::Acquire) {
                    let _ = WaitForSingleObject(event, 40);
                    if stop_clone.load(Ordering::Acquire) {
                        break;
                    }

                    let padding = match client.GetCurrentPadding() {
                        Ok(p) => p,
                        Err(e) => {
                            let hr = e.code().0;
                            if is_fatal_wasapi_hr(hr) {
                                log::warn!("Render GetCurrentPadding fatal error on {}: 0x{:08X}", device_id, hr);
                                break;
                            }
                            consecutive_errs = consecutive_errs.saturating_add(1);
                            if consecutive_errs >= 5 {
                                log::warn!("Render GetCurrentPadding repeated errors on {} (last=0x{:08X}), restarting", device_id, hr);
                                break;
                            }
                            continue;
                        }
                    };
                    let avail_frames = buffer_frames.saturating_sub(padding);
                    if avail_frames == 0 {
                        zero_avail_streak = zero_avail_streak.saturating_add(1);
                        if zero_avail_streak >= 16 {
                            log::warn!("Render stream stalled on {} (zero available frames for ~640ms), restarting", device_id);
                            break;
                        }
                        continue;
                    }
                    zero_avail_streak = 0;

                    let out_ptr = match render_client.GetBuffer(avail_frames) {
                        Ok(ptr) => ptr,
                        Err(e) => {
                            let hr = e.code().0;
                            if is_fatal_wasapi_hr(hr) {
                                log::warn!("Render GetBuffer fatal error on {}: 0x{:08X}", device_id, hr);
                                break;
                            }
                            consecutive_errs = consecutive_errs.saturating_add(1);
                            if consecutive_errs >= 5 {
                                log::warn!("Render GetBuffer repeated errors on {} (last=0x{:08X}), restarting", device_id, hr);
                                break;
                            }
                            continue;
                        }
                    };
                    let out_samples = (avail_frames as usize) * 2;
                    let dst = std::slice::from_raw_parts_mut(out_ptr as *mut f32, out_samples);

                    // Drift-control using selected latency profile limits
                    let (trim_hi, trim_target) = profile.render_drift_limits();
                    let queued = consumer.slots();
                    if queued > trim_hi {
                        let drop_n = (queued - trim_target) & !1;
                        if let Ok(chunk) = consumer.read_chunk(drop_n) {
                            chunk.commit_all();
                        }
                    }

                    let avail = consumer.slots();
                    let take = avail.min(out_samples) & !1;
                    if take > 0 {
                        if let Ok(chunk) = consumer.read_chunk(take) {
                            let (s1, s2) = chunk.as_slices();
                            let split = s1.len();
                            dst[..split].copy_from_slice(s1);
                            dst[split..take].copy_from_slice(s2);
                            chunk.commit_all();
                        }
                        if was_underrun {
                            let frames_got = take / 2;
                            let fade = frames_got.min(32);
                            for f in 0..fade {
                                let g = (f + 1) as f32 / (fade as f32);
                                dst[f * 2] *= g;
                                dst[f * 2 + 1] *= g;
                            }
                            was_underrun = false;
                        }
                        last_l = dst[take - 2];
                        last_r = dst[take - 1];
                    }
                    if take < out_samples {
                        let missing_frames = (out_samples - take) / 2;
                        let fade = missing_frames.min(32);
                        let start_f = take / 2;
                        for f in 0..fade {
                            let g = 1.0 - ((f + 1) as f32 / (fade as f32));
                            dst[(start_f + f) * 2] = last_l * g;
                            dst[(start_f + f) * 2 + 1] = last_r * g;
                        }
                        if fade < missing_frames {
                            dst[(take + fade * 2)..].fill(0.0);
                        }
                        last_l = 0.0;
                        last_r = 0.0;
                        was_underrun = true;
                    }

                    if let Err(e) = render_client.ReleaseBuffer(avail_frames, 0) {
                        let hr = e.code().0;
                        if is_fatal_wasapi_hr(hr) {
                            log::warn!("Render ReleaseBuffer fatal error on {}: 0x{:08X}", device_id, hr);
                            break;
                        }
                        consecutive_errs = consecutive_errs.saturating_add(1);
                        if consecutive_errs >= 5 {
                            log::warn!("Render ReleaseBuffer repeated errors on {} (last=0x{:08X}), restarting", device_id, hr);
                            break;
                        }
                    } else {
                        consecutive_errs = 0;
                    }
                }

                let _ = client.Stop();
                let _ = CloseHandle(event);
            }
        })
        .ok();

    WorkerHandle {
        stop_flag,
        alive_flag,
        started_flag,
        join_handle,
    }
}

pub fn unused_silent_hint() {
    let _ = w!("unused");
}

#[cfg(test)]
mod tests {
    use super::{
        align_shared_period, is_fatal_wasapi_hr, AUDCLNT_E_ALREADY_INITIALIZED_HR,
        AUDCLNT_E_BUFFER_ERROR_HR, AUDCLNT_E_DEVICE_INVALIDATED_HR, AUDCLNT_E_NOT_INITIALIZED_HR,
        AUDCLNT_E_RESOURCES_INVALIDATED_HR, AUDCLNT_E_SERVICE_NOT_RUNNING_HR,
    };

    #[test]
    fn align_shared_period_respects_fundamental_and_bounds() {
        // Exact multiple stays unchanged
        assert_eq!(align_shared_period(120, 480, 48, 240), 240);
        // Non-multiple rounds up to fundamental period
        assert_eq!(align_shared_period(128, 512, 64, 240), 256);
        // Target smaller than min_p lifts to min_p (aligned)
        assert_eq!(align_shared_period(300, 960, 48, 240), 336);
        // Round-up exceeding max_p falls back to rounded-down max_p
        assert_eq!(align_shared_period(120, 260, 48, 240), 240);
        assert_eq!(align_shared_period(100, 230, 64, 240), 192);
        // Zero fundamental just clamps
        assert_eq!(align_shared_period(120, 480, 0, 240), 240);
        assert_eq!(align_shared_period(300, 480, 0, 240), 300);
        assert_eq!(align_shared_period(120, 200, 0, 240), 200);
        // Degenerate bounds
        assert_eq!(align_shared_period(480, 480, 48, 240), 480);
    }

    #[test]
    fn fatal_wasapi_hr_detects_all_fatal_codes() {
        for hr in [
            AUDCLNT_E_DEVICE_INVALIDATED_HR,
            AUDCLNT_E_RESOURCES_INVALIDATED_HR,
            AUDCLNT_E_SERVICE_NOT_RUNNING_HR,
            AUDCLNT_E_NOT_INITIALIZED_HR,
            AUDCLNT_E_ALREADY_INITIALIZED_HR,
            AUDCLNT_E_BUFFER_ERROR_HR,
        ] {
            assert!(is_fatal_wasapi_hr(hr), "expected 0x{:08X} to be fatal", hr);
        }
        assert!(!is_fatal_wasapi_hr(0));
        assert!(!is_fatal_wasapi_hr(0x80070057u32 as i32)); // E_INVALIDARG
    }
}
