use super::dsp::{db_to_lin, lin_to_db, lufs::LoudnessTracker, DspChain};
use super::soundboard::SoundboardPlayer;
use super::wasapi::{spawn_capture_worker, spawn_render_worker, CaptureMode, WorkerHandle};
use crate::state::{
    AppMixEntry, ChannelMeter, ChannelStripConfig, DeviceLatencyEntry, InputSource,
    LatencyBreakdown, LatencyProfile, MeterFrame, MixerConfig, StereoMeter,
};
use parking_lot::{Mutex, RwLock};
use rtrb::{Consumer, Producer, RingBuffer};
use std::collections::HashMap;
use std::sync::atomic::{AtomicBool, AtomicU32, Ordering};
use std::sync::Arc;
use std::thread::{self, JoinHandle};
use std::time::{Duration, Instant};

const BLOCK_FRAMES: usize = 240; // 5 ms at 48 kHz
const RING_SAMPLES: usize = 48_000 * 2 / 4; // 250 ms capacity

struct ActiveCaptureSlot {
    sig: String,
    source: InputSource,
    consumer: Option<Consumer<f32>>,
    worker: Option<WorkerHandle>,
    primed: bool,
    smoothed_gain: f32,
}

struct ActiveInput {
    cfg: ChannelStripConfig,
    slots: Vec<ActiveCaptureSlot>,
    dsp: DspChain,
    left: Vec<f32>,
    right: Vec<f32>,
    smoothed_gain: f32,
    gr_map: HashMap<String, f32>,
    route_smoothed_gains: HashMap<String, f32>,
    pre_spec: Vec<f32>,
    post_spec: Vec<f32>,
    lufs: LoudnessTracker,
}

struct ActiveRenderSlot {
    device_id: String,
    exclusive_mode: bool,
    latency_profile: LatencyProfile,
    producer: Option<Producer<f32>>,
    worker: Option<WorkerHandle>,
    latency_bits: Arc<AtomicU32>,
    stalled_blocks: u32,
}

struct ActiveOutput {
    id: String,
    name: String,
    device_name: String,
    targets: Vec<ActiveRenderSlot>,
    volume_db: f32,
    muted: bool,
    smoothed_gain: f32,
    target_lufs: Option<f32>,
    lufs: LoudnessTracker,
    mix_l: Vec<f32>,
    mix_r: Vec<f32>,
    interleaved: Vec<f32>,
}

pub struct AudioEngine {
    desired_config: Arc<RwLock<MixerConfig>>,
    config_dirty: Arc<AtomicBool>,
    latest_meters: Arc<RwLock<MeterFrame>>,
    reset_bus_queue: Arc<Mutex<Vec<String>>>,
    device_change_hint: Arc<AtomicBool>,
    stop_flag: Arc<AtomicBool>,
    join_handle: Option<JoinHandle<()>>,
}

fn source_signature(src: &InputSource) -> String {
    match src {
        InputSource::None => "none".to_string(),
        InputSource::HardwareMic { device_id, .. } => format!("mic:{}", device_id),
        InputSource::AppProcess { pid, .. } => format!("pid:{}", pid),
        InputSource::SystemLoopback { device_id, .. } => format!("sys:{}", device_id),
        InputSource::Soundboard => "soundboard".to_string(),
    }
}

pub(crate) fn compute_slot_gain(
    src: &InputSource,
    app_mix: &HashMap<String, AppMixEntry>,
) -> f32 {
    match src {
        InputSource::AppProcess { process_name, .. } => {
            let key = process_name.to_lowercase();
            match app_mix.get(&key) {
                Some(m) if m.muted => 0.0,
                Some(m) => db_to_lin(m.gain_db.clamp(-60.0, 12.0)),
                None => 1.0,
            }
        }
        _ => 1.0,
    }
}

fn spawn_input_worker(src: &InputSource) -> (Option<Consumer<f32>>, Option<WorkerHandle>) {
    match src {
        InputSource::None => (None, None),
        InputSource::HardwareMic { device_id, .. } => {
            let (prod, cons) = RingBuffer::new(RING_SAMPLES);
            let h = spawn_capture_worker(Some(device_id.clone()), CaptureMode::HardwareMic, prod);
            (Some(cons), Some(h))
        }
        InputSource::AppProcess { pid, .. } => {
            let (prod, cons) = RingBuffer::new(RING_SAMPLES);
            let h = spawn_capture_worker(None, CaptureMode::ProcessLoopback(*pid), prod);
            (Some(cons), Some(h))
        }
        InputSource::SystemLoopback { device_id, .. } => {
            let (prod, cons) = RingBuffer::new(RING_SAMPLES);
            let h = spawn_capture_worker(
                Some(device_id.clone()),
                CaptureMode::SystemLoopback,
                prod,
            );
            (Some(cons), Some(h))
        }
        InputSource::Soundboard => (None, None),
    }
}

fn spawn_output_worker(
    device_id: &str,
    exclusive_mode: bool,
    profile: LatencyProfile,
    latency_bits: Arc<AtomicU32>,
) -> (Option<Producer<f32>>, Option<WorkerHandle>) {
    if device_id.is_empty() {
        return (None, None);
    }
    let (prod, cons) = RingBuffer::new(RING_SAMPLES);
    let h = spawn_render_worker(
        device_id.to_string(),
        exclusive_mode,
        profile,
        cons,
        latency_bits,
    );
    (Some(prod), Some(h))
}

fn collect_channel_sources(ch: &ChannelStripConfig) -> Vec<InputSource> {
    let mut out = Vec::new();
    if !matches!(ch.source, InputSource::None) {
        out.push(ch.source.clone());
    }
    for extra in &ch.extra_sources {
        if !matches!(extra, InputSource::None) {
            let sig = source_signature(extra);
            if !out.iter().any(|x| source_signature(x) == sig) {
                out.push(extra.clone());
            }
        }
    }
    out
}

#[inline]
pub(crate) fn sanitize_and_clamp(v: f32) -> f32 {
    if v.is_finite() {
        v.clamp(-1.0, 1.0)
    } else {
        0.0
    }
}

pub(crate) fn compute_route_send_gain(route_gains: &HashMap<String, f32>, target_id: &str) -> f32 {
    let send_db = route_gains.get(target_id).copied().unwrap_or(0.0);
    if send_db <= -59.5 {
        0.0
    } else {
        db_to_lin(send_db.clamp(-60.0, 12.0))
    }
}

pub(crate) fn apply_route_send_accum(
    dst_l: &mut [f32],
    dst_r: &mut [f32],
    src_l: &[f32],
    src_r: &[f32],
    start_gain: f32,
    target_gain: f32,
) {
    let n = dst_l.len().min(dst_r.len()).min(src_l.len()).min(src_r.len());
    if n == 0 {
        return;
    }
    if start_gain == 0.0 && target_gain == 0.0 {
        return;
    }
    if (target_gain - start_gain).abs() < 1e-5 {
        if (target_gain - 1.0).abs() < 1e-5 {
            for i in 0..n {
                dst_l[i] += src_l[i];
                dst_r[i] += src_r[i];
            }
        } else {
            for i in 0..n {
                dst_l[i] += src_l[i] * target_gain;
                dst_r[i] += src_r[i] * target_gain;
            }
        }
        return;
    }
    let step = (target_gain - start_gain) / (n as f32);
    let mut g = start_gain;
    for i in 0..n {
        g += step;
        dst_l[i] += src_l[i] * g;
        dst_r[i] += src_r[i] * g;
    }
}

pub(crate) fn apply_smoothed_gain_stereo(
    left: &mut [f32],
    right: &mut [f32],
    start_gain: f32,
    target_gain: f32,
) {
    let n = left.len().min(right.len());
    if n == 0 {
        return;
    }
    if (target_gain - start_gain).abs() < 1e-5 {
        if target_gain == 0.0 {
            left[..n].fill(0.0);
            right[..n].fill(0.0);
        } else if (target_gain - 1.0).abs() > 1e-5 {
            for i in 0..n {
                left[i] *= target_gain;
                right[i] *= target_gain;
            }
        }
        return;
    }
    let step = (target_gain - start_gain) / (n as f32);
    let mut g = start_gain;
    for i in 0..n {
        g += step;
        left[i] *= g;
        right[i] *= g;
    }
}

fn sync_capture_slots(old: Vec<ActiveCaptureSlot>, desired: &[InputSource]) -> Vec<ActiveCaptureSlot> {
    let mut old_map: HashMap<String, ActiveCaptureSlot> =
        old.into_iter().map(|s| (s.sig.clone(), s)).collect();
    let mut next = Vec::with_capacity(desired.len());
    for src in desired {
        let sig = source_signature(src);
        if let Some(existing) = old_map.remove(&sig) {
            next.push(existing);
        } else {
            let (consumer, worker) = spawn_input_worker(src);
            next.push(ActiveCaptureSlot {
                sig,
                source: src.clone(),
                consumer,
                worker,
                primed: false,
                smoothed_gain: 1.0,
            });
        }
    }
    next
}

fn sync_render_slots(
    old: Vec<ActiveRenderSlot>,
    desired_ids: &[String],
    exclusive_mode: bool,
    profile: LatencyProfile,
) -> Vec<ActiveRenderSlot> {
    let mut old_map: HashMap<String, ActiveRenderSlot> =
        old.into_iter().map(|s| (s.device_id.clone(), s)).collect();
    let mut next = Vec::with_capacity(desired_ids.len());
    for id in desired_ids {
        if let Some(mut existing) = old_map.remove(id) {
            if existing.exclusive_mode != exclusive_mode || existing.latency_profile != profile {
                drop(existing.worker.take());
                let (p, w) =
                    spawn_output_worker(id, exclusive_mode, profile, existing.latency_bits.clone());
                existing.producer = p;
                existing.worker = w;
                existing.exclusive_mode = exclusive_mode;
                existing.latency_profile = profile;
                existing.stalled_blocks = 0;
            }
            next.push(existing);
        } else {
            let latency_bits = Arc::new(AtomicU32::new(0.0f32.to_bits()));
            let (producer, worker) =
                spawn_output_worker(id, exclusive_mode, profile, latency_bits.clone());
            next.push(ActiveRenderSlot {
                device_id: id.clone(),
                exclusive_mode,
                latency_profile: profile,
                producer,
                worker,
                latency_bits,
                stalled_blocks: 0,
            });
        }
    }
    next
}

fn compute_stereo_meter(left: &[f32], right: &[f32], prev: Option<&StereoMeter>) -> StereoMeter {
    let mut peak_l = 0.0f32;
    let mut peak_r = 0.0f32;
    let mut sum_l = 0.0f32;
    let mut sum_r = 0.0f32;
    for (&l, &r) in left.iter().zip(right.iter()) {
        peak_l = peak_l.max(l.abs());
        peak_r = peak_r.max(r.abs());
        sum_l += l * l;
        sum_r += r * r;
    }
    let n = left.len().max(1) as f32;
    let new_pl = lin_to_db(peak_l).clamp(-60.0, 12.0);
    let new_pr = lin_to_db(peak_r).clamp(-60.0, 12.0);
    let new_rl = lin_to_db((sum_l / n).sqrt()).clamp(-60.0, 12.0);
    let new_rr = lin_to_db((sum_r / n).sqrt()).clamp(-60.0, 12.0);

    if let Some(p) = prev {
        StereoMeter {
            peak_l_db: if new_pl > p.peak_l_db { new_pl } else { p.peak_l_db * 0.85 + new_pl * 0.15 },
            peak_r_db: if new_pr > p.peak_r_db { new_pr } else { p.peak_r_db * 0.85 + new_pr * 0.15 },
            rms_l_db: p.rms_l_db * 0.75 + new_rl * 0.25,
            rms_r_db: p.rms_r_db * 0.75 + new_rr * 0.25,
        }
    } else {
        StereoMeter {
            peak_l_db: new_pl,
            peak_r_db: new_pr,
            rms_l_db: new_rl,
            rms_r_db: new_rr,
        }
    }
}

impl AudioEngine {
    pub fn start(initial_config: MixerConfig, soundboard: Arc<SoundboardPlayer>) -> Self {
        let desired_config = Arc::new(RwLock::new(initial_config));
        let config_dirty = Arc::new(AtomicBool::new(true));
        let latest_meters = Arc::new(RwLock::new(MeterFrame {
            sample_rate: 48_000,
            online: true,
            ..Default::default()
        }));
        let reset_bus_queue = Arc::new(Mutex::new(Vec::<String>::new()));
        let device_change_hint = Arc::new(AtomicBool::new(false));
        let stop_flag = Arc::new(AtomicBool::new(false));

        let cfg_ref = desired_config.clone();
        let dirty_ref = config_dirty.clone();
        let meters_ref = latest_meters.clone();
        let reset_ref = reset_bus_queue.clone();
        let hint_ref = device_change_hint.clone();
        let stop_ref = stop_flag.clone();
        let sb_ref = soundboard;

        let join_handle = thread::Builder::new()
            .name("sf-mixer-clock".to_string())
            .spawn(move || {
                let _rt_guard = super::rt::RtAudioGuard::enter_pro_audio(true);
                let mut inputs: Vec<ActiveInput> = Vec::new();
                let mut hw_outs: Vec<ActiveOutput> = Vec::new();
                let mut buses: Vec<ActiveOutput> = Vec::new();
                let mut prev_in_meters: HashMap<String, StereoMeter> = HashMap::new();
                let mut prev_hw_meters: HashMap<String, StereoMeter> = HashMap::new();
                let mut prev_bus_meters: HashMap<String, StereoMeter> = HashMap::new();

                let block_dur = Duration::from_micros(5_000);
                let sleep_margin = Duration::from_micros(1_200);
                let spin_threshold = Duration::from_micros(1_500);
                let max_behind = Duration::from_millis(40);
                let mut next_tick = Instant::now();
                let mut tmp_interleaved = vec![0.0f32; BLOCK_FRAMES * 2];
                let mut sfx_l = vec![0.0f32; BLOCK_FRAMES];
                let mut sfx_r = vec![0.0f32; BLOCK_FRAMES];
                let mut prev_input_audio: HashMap<String, (Vec<f32>, Vec<f32>)> = HashMap::new();
                let mut block_count: u64 = 0;
                let mut smoothed_proc_ms: f32 = 0.2;
                let mut current_profile = cfg_ref.read().latency_profile;

                while !stop_ref.load(Ordering::Acquire) {
                    block_count = block_count.wrapping_add(1);
                    let publish_meters = block_count % 6 == 0;

                    // Hot-plug & dropout auto-reconnect:
                    // - Immediately on IMMNotificationClient lock-free hint
                    // - Every ~250ms (50 blocks): fast-reconnect workers that were actively streaming and died
                    // - Every ~2s (400 blocks): retry workers that failed to start (e.g. unplugged headset)
                    let hotplug_triggered = hint_ref.swap(false, Ordering::AcqRel);
                    if hotplug_triggered || block_count % 50 == 0 {
                        let retry_unstarted = hotplug_triggered || block_count % 400 == 0;
                        for inp in &mut inputs {
                            for slot in &mut inp.slots {
                                if matches!(slot.source, InputSource::Soundboard) {
                                    continue;
                                }
                                let should_reconnect = match slot.worker.as_ref() {
                                    None => retry_unstarted,
                                    Some(w) => !w.is_alive() && (w.was_started() || retry_unstarted),
                                };
                                if should_reconnect {
                                    drop(slot.worker.take());
                                    let (c, w) = spawn_input_worker(&slot.source);
                                    slot.consumer = c;
                                    slot.worker = w;
                                    slot.primed = false;
                                }
                            }
                        }
                        for out in hw_outs.iter_mut().chain(buses.iter_mut()) {
                            for t in &mut out.targets {
                                let should_reconnect = match t.worker.as_ref() {
                                    None => retry_unstarted,
                                    Some(w) => !w.is_alive() && (w.was_started() || retry_unstarted),
                                };
                                if should_reconnect {
                                    drop(t.worker.take());
                                    let (p, w) = spawn_output_worker(
                                        &t.device_id,
                                        t.exclusive_mode,
                                        t.latency_profile,
                                        t.latency_bits.clone(),
                                    );
                                    t.producer = p;
                                    t.worker = w;
                                    t.stalled_blocks = 0;
                                }
                            }
                        }
                    }

                    if dirty_ref.swap(false, Ordering::AcqRel) {
                        let snap = cfg_ref.read().clone();
                        current_profile = snap.latency_profile;

                        // Sync inputs (supporting multiple paired devices per strip)
                        let mut old_in: HashMap<String, ActiveInput> =
                            inputs.drain(..).map(|x| (x.cfg.id.clone(), x)).collect();
                        for ch in snap.inputs {
                            let desired_srcs = collect_channel_sources(&ch);
                            if let Some(mut existing) = old_in.remove(&ch.id) {
                                existing.slots = sync_capture_slots(existing.slots, &desired_srcs);
                                existing.dsp.sync(&ch.dsp_chain);
                                existing.cfg = ch;
                                inputs.push(existing);
                            } else {
                                let slots = sync_capture_slots(Vec::new(), &desired_srcs);
                                let dsp = DspChain::from_configs(&ch.dsp_chain);
                                let init_gain = db_to_lin(ch.volume_db.clamp(-60.0, 12.0));
                                inputs.push(ActiveInput {
                                    cfg: ch,
                                    slots,
                                    dsp,
                                    left: vec![0.0; BLOCK_FRAMES],
                                    right: vec![0.0; BLOCK_FRAMES],
                                    smoothed_gain: init_gain,
                                    gr_map: HashMap::new(),
                                    route_smoothed_gains: HashMap::new(),
                                    pre_spec: Vec::new(),
                                    post_spec: Vec::new(),
                                    lufs: LoudnessTracker::new(),
                                });
                            }
                        }

                        // Sync HW outputs (supporting multiple paired render devices per strip)
                        let mut old_hw: HashMap<String, ActiveOutput> =
                            hw_outs.drain(..).map(|x| (x.id.clone(), x)).collect();
                        for hw in snap.hw_outputs {
                            let mut dev_ids = Vec::new();
                            if let Some(ref primary) = hw.device_id {
                                if !primary.is_empty() {
                                    dev_ids.push(primary.clone());
                                }
                            }
                            for ex in &hw.extra_devices {
                                if !ex.device_id.is_empty() && !dev_ids.contains(&ex.device_id) {
                                    dev_ids.push(ex.device_id.clone());
                                }
                            }
                            if let Some(mut existing) = old_hw.remove(&hw.id) {
                                existing.targets = sync_render_slots(
                                    existing.targets,
                                    &dev_ids,
                                    hw.exclusive_mode,
                                    current_profile,
                                );
                                existing.name = hw.name;
                                existing.device_name = hw.device_name;
                                existing.volume_db = hw.volume_db;
                                existing.muted = hw.muted;
                                hw_outs.push(existing);
                            } else {
                                let targets = sync_render_slots(
                                    Vec::new(),
                                    &dev_ids,
                                    hw.exclusive_mode,
                                    current_profile,
                                );
                                hw_outs.push(ActiveOutput {
                                    id: hw.id,
                                    name: hw.name,
                                    device_name: hw.device_name,
                                    targets,
                                    volume_db: hw.volume_db,
                                    muted: hw.muted,
                                    smoothed_gain: if hw.muted {
                                        0.0
                                    } else {
                                        db_to_lin(hw.volume_db.clamp(-60.0, 12.0))
                                    },
                                    target_lufs: None,
                                    lufs: LoudnessTracker::new(),
                                    mix_l: vec![0.0; BLOCK_FRAMES],
                                    mix_r: vec![0.0; BLOCK_FRAMES],
                                    interleaved: vec![0.0; BLOCK_FRAMES * 2],
                                });
                            }
                        }

                        // Sync Buses
                        let mut old_bus: HashMap<String, ActiveOutput> =
                            buses.drain(..).map(|x| (x.id.clone(), x)).collect();
                        for bus in snap.buses {
                            let mut dev_ids = Vec::new();
                            if let Some(ref id) = bus.device_id {
                                if !id.is_empty() {
                                    dev_ids.push(id.clone());
                                }
                            }
                            if let Some(mut existing) = old_bus.remove(&bus.id) {
                                existing.targets = sync_render_slots(
                                    existing.targets,
                                    &dev_ids,
                                    false,
                                    current_profile,
                                );
                                existing.name = bus.name;
                                existing.device_name = bus.device_name;
                                existing.volume_db = bus.volume_db;
                                existing.muted = bus.muted;
                                existing.target_lufs = bus.target_lufs;
                                buses.push(existing);
                            } else {
                                let targets =
                                    sync_render_slots(Vec::new(), &dev_ids, false, current_profile);
                                buses.push(ActiveOutput {
                                    id: bus.id,
                                    name: bus.name,
                                    device_name: bus.device_name,
                                    targets,
                                    volume_db: bus.volume_db,
                                    muted: bus.muted,
                                    smoothed_gain: if bus.muted {
                                        0.0
                                    } else {
                                        db_to_lin(bus.volume_db.clamp(-60.0, 12.0))
                                    },
                                    target_lufs: bus.target_lufs,
                                    lufs: LoudnessTracker::new(),
                                    mix_l: vec![0.0; BLOCK_FRAMES],
                                    mix_r: vec![0.0; BLOCK_FRAMES],
                                    interleaved: vec![0.0; BLOCK_FRAMES * 2],
                                });
                            }
                        }
                    }

                    // Handle pending bus stats resets without blocking
                    if let Some(mut q) = reset_ref.try_lock() {
                        if !q.is_empty() {
                            for reset_id in q.drain(..) {
                                if let Some(b) = buses.iter_mut().find(|x| x.id == reset_id) {
                                    b.lufs.reset();
                                }
                            }
                        }
                    }

                    let proc_start = Instant::now();

                    for o in &mut hw_outs {
                        o.mix_l.fill(0.0);
                        o.mix_r.fill(0.0);
                    }
                    for b in &mut buses {
                        b.mix_l.fill(0.0);
                        b.mix_r.fill(0.0);
                    }

                    let any_solo = inputs.iter().any(|i| i.cfg.solo);
                    let mut frame_meters = if publish_meters {
                        Some(MeterFrame {
                            sample_rate: 48_000,
                            online: true,
                            ..Default::default()
                        })
                    } else {
                        None
                    };

                    // Render active soundboard SFX voices once per 5ms block (non-blocking try_lock)
                    sb_ref.render_block(&mut sfx_l, &mut sfx_r);

                    // Process each input (summing all paired capture slots with jitter cushion & smooth gain)
                    for inp in &mut inputs {
                        inp.left.fill(0.0);
                        inp.right.fill(0.0);

                        for slot in &mut inp.slots {
                            if matches!(slot.source, InputSource::Soundboard) {
                                for f in 0..BLOCK_FRAMES {
                                    inp.left[f] += sfx_l[f];
                                    inp.right[f] += sfx_r[f];
                                }
                                continue;
                            }
                            if let Some(cons) = slot.consumer.as_mut() {
                                let queued = cons.slots();
                                // Drift trim only if backed up > 60 ms (5760 stereo samples), trim cleanly to 20 ms
                                if queued > 5760 {
                                    let drop_n = (queued - BLOCK_FRAMES * 8) & !1;
                                    if let Ok(c) = cons.read_chunk(drop_n) {
                                        c.commit_all();
                                    }
                                }
                                let needed = BLOCK_FRAMES * 2;
                                let avail = cons.slots();
                                if !slot.primed {
                                    // Cushion based on selected latency profile
                                    if avail >= current_profile.capture_prime_samples(BLOCK_FRAMES) {
                                        slot.primed = true;
                                    } else {
                                        continue;
                                    }
                                }

                                let target_slot_gain =
                                    compute_slot_gain(&slot.source, &inp.cfg.app_mix);
                                let start_slot_gain = slot.smoothed_gain;
                                let avail_after = cons.slots();

                                if avail_after >= needed {
                                    if let Ok(chunk) = cons.read_chunk(needed) {
                                        let (s1, s2) = chunk.as_slices();
                                        let split = s1.len();
                                        tmp_interleaved[..split].copy_from_slice(s1);
                                        tmp_interleaved[split..needed].copy_from_slice(s2);
                                        chunk.commit_all();
                                        slot.smoothed_gain = target_slot_gain;
                                        if target_slot_gain > 0.0 || start_slot_gain > 0.0 {
                                            let step = (target_slot_gain - start_slot_gain)
                                                / (BLOCK_FRAMES as f32);
                                            let mut g = start_slot_gain;
                                            for f in 0..BLOCK_FRAMES {
                                                g += step;
                                                inp.left[f] += tmp_interleaved[f * 2] * g;
                                                inp.right[f] += tmp_interleaved[f * 2 + 1] * g;
                                            }
                                        }
                                    }
                                } else if avail_after >= 2 {
                                    // Partial block grace: drain what's available with a short fade-out ramp
                                    let take = avail_after.min(needed) & !1;
                                    let frames = take / 2;
                                    if let Ok(chunk) = cons.read_chunk(take) {
                                        let (s1, s2) = chunk.as_slices();
                                        let split = s1.len();
                                        tmp_interleaved[..split].copy_from_slice(s1);
                                        tmp_interleaved[split..take].copy_from_slice(s2);
                                        chunk.commit_all();
                                        slot.smoothed_gain = target_slot_gain;
                                        if target_slot_gain > 0.0 || start_slot_gain > 0.0 {
                                            let fade_len = frames.min(32);
                                            let fade_start = frames - fade_len;
                                            let step = (target_slot_gain - start_slot_gain)
                                                / (BLOCK_FRAMES as f32);
                                            let mut g = start_slot_gain;
                                            for f in 0..frames {
                                                g += step;
                                                let fade = if f >= fade_start && fade_len > 0 {
                                                    1.0 - ((f - fade_start) as f32 / fade_len as f32)
                                                } else {
                                                    1.0
                                                };
                                                inp.left[f] += tmp_interleaved[f * 2] * g * fade;
                                                inp.right[f] +=
                                                    tmp_interleaved[f * 2 + 1] * g * fade;
                                            }
                                        }
                                    }
                                    slot.primed = false;
                                } else {
                                    slot.primed = false;
                                }
                            }
                        }

                        // Snapshot dry raw input for external sidechain keying by other channels
                        let entry = prev_input_audio
                            .entry(inp.cfg.id.clone())
                            .or_insert_with(|| (vec![0.0; BLOCK_FRAMES], vec![0.0; BLOCK_FRAMES]));
                        entry.0.copy_from_slice(&inp.left);
                        entry.1.copy_from_slice(&inp.right);

                        // Run DSP chain if FX enabled
                        let gate_open = if inp.cfg.fx_enabled {
                            let open = inp.dsp.process_with_spectrum(
                                &mut inp.left,
                                &mut inp.right,
                                &prev_input_audio,
                                &mut inp.gr_map,
                                &mut inp.pre_spec,
                                &mut inp.post_spec,
                            );
                            // Guard against any DSP NaN/Inf poisoning downstream mixes
                            for s in inp.left.iter_mut().chain(inp.right.iter_mut()) {
                                if !s.is_finite() {
                                    *s = 0.0;
                                }
                            }
                            open
                        } else {
                            inp.gr_map.clear();
                            inp.pre_spec.clear();
                            inp.post_spec.clear();
                            true
                        };

                        let audible = !inp.cfg.muted && (!any_solo || inp.cfg.solo);
                        let target_ch_gain = if audible {
                            db_to_lin(inp.cfg.volume_db.clamp(-60.0, 12.0))
                        } else {
                            0.0
                        };
                        let start_ch_gain = inp.smoothed_gain;
                        inp.smoothed_gain = target_ch_gain;
                        apply_smoothed_gain_stereo(
                            &mut inp.left,
                            &mut inp.right,
                            start_ch_gain,
                            target_ch_gain,
                        );
                        inp.lufs.push_block(&inp.left, &inp.right);

                        let st = compute_stereo_meter(
                            &inp.left,
                            &inp.right,
                            prev_in_meters.get(&inp.cfg.id),
                        );
                        prev_in_meters.insert(inp.cfg.id.clone(), st.clone());
                        if let Some(fm) = frame_meters.as_mut() {
                            fm.inputs.insert(
                                inp.cfg.id.clone(),
                                ChannelMeter {
                                    peak_l_db: st.peak_l_db,
                                    peak_r_db: st.peak_r_db,
                                    rms_l_db: st.rms_l_db,
                                    rms_r_db: st.rms_r_db,
                                    dsp_gr_db: inp.gr_map.clone(),
                                    gate_open,
                                    pre_spectrum: inp.pre_spec.clone(),
                                    post_spectrum: inp.post_spec.clone(),
                                    lufs_momentary: inp.lufs.momentary_lufs(),
                                },
                            );
                        }

                        if audible || start_ch_gain > 0.0 {
                            for hw in &mut hw_outs {
                                if inp.cfg.hw_routes.iter().any(|r| r == &hw.id) {
                                    let target_send =
                                        compute_route_send_gain(&inp.cfg.route_gains, &hw.id);
                                    let start_send = inp
                                        .route_smoothed_gains
                                        .get(&hw.id)
                                        .copied()
                                        .unwrap_or(target_send);
                                    inp.route_smoothed_gains.insert(hw.id.clone(), target_send);
                                    apply_route_send_accum(
                                        &mut hw.mix_l,
                                        &mut hw.mix_r,
                                        &inp.left,
                                        &inp.right,
                                        start_send,
                                        target_send,
                                    );
                                }
                            }
                            for bus in &mut buses {
                                if inp.cfg.bus_routes.iter().any(|r| r == &bus.id) {
                                    let target_send =
                                        compute_route_send_gain(&inp.cfg.route_gains, &bus.id);
                                    let start_send = inp
                                        .route_smoothed_gains
                                        .get(&bus.id)
                                        .copied()
                                        .unwrap_or(target_send);
                                    inp.route_smoothed_gains.insert(bus.id.clone(), target_send);
                                    apply_route_send_accum(
                                        &mut bus.mix_l,
                                        &mut bus.mix_r,
                                        &inp.left,
                                        &inp.right,
                                        start_send,
                                        target_send,
                                    );
                                }
                            }
                        }
                    }

                    let proc_ms = proc_start.elapsed().as_secs_f32() * 1000.0;
                    smoothed_proc_ms = smoothed_proc_ms * 0.92 + proc_ms * 0.08;
                    let engine_ms = 5.0 + smoothed_proc_ms;

                    // Finalize HW outputs (pushing to all paired render targets in each strip)
                    let mut min_hw_out = 0.0f32;
                    let mut hw_devices = if publish_meters {
                        Vec::with_capacity(hw_outs.len())
                    } else {
                        Vec::new()
                    };
                    for hw in &mut hw_outs {
                        let target_g = if hw.muted {
                            0.0
                        } else {
                            db_to_lin(hw.volume_db.clamp(-60.0, 12.0))
                        };
                        let start_g = hw.smoothed_gain;
                        hw.smoothed_gain = target_g;
                        apply_smoothed_gain_stereo(
                            &mut hw.mix_l,
                            &mut hw.mix_r,
                            start_g,
                            target_g,
                        );
                        for i in 0..BLOCK_FRAMES {
                            hw.mix_l[i] = sanitize_and_clamp(hw.mix_l[i]);
                            hw.mix_r[i] = sanitize_and_clamp(hw.mix_r[i]);
                            hw.interleaved[i * 2] = hw.mix_l[i];
                            hw.interleaved[i * 2 + 1] = hw.mix_r[i];
                        }
                        let mut dev_out_ms = 0.0f32;
                        for t in &mut hw.targets {
                            let mut stalled = false;
                            if let Some(prod) = t.producer.as_mut() {
                                let need = hw.interleaved.len();
                                if prod.slots() >= need {
                                    if let Ok(mut chunk) = prod.write_chunk(need) {
                                        let (s1, s2) = chunk.as_mut_slices();
                                        let split = s1.len();
                                        s1.copy_from_slice(&hw.interleaved[..split]);
                                        s2.copy_from_slice(&hw.interleaved[split..]);
                                        chunk.commit_all();
                                    }
                                    t.stalled_blocks = 0;
                                } else if t.worker.as_ref().map(|w| w.is_alive()).unwrap_or(false) {
                                    t.stalled_blocks = t.stalled_blocks.saturating_add(1);
                                    if t.stalled_blocks >= 100 {
                                        stalled = true;
                                    }
                                }
                            }
                            if stalled {
                                log::warn!("HW render worker stalled on {} (~500ms ring full), respawning", t.device_id);
                                drop(t.worker.take());
                                let (p, w) = spawn_output_worker(
                                    &t.device_id,
                                    t.exclusive_mode,
                                    t.latency_profile,
                                    t.latency_bits.clone(),
                                );
                                t.producer = p;
                                t.worker = w;
                                t.stalled_blocks = 0;
                            }
                            if publish_meters {
                                let l = f32::from_bits(t.latency_bits.load(Ordering::Relaxed));
                                if l > dev_out_ms {
                                    dev_out_ms = l;
                                }
                            }
                        }
                        let st = compute_stereo_meter(
                            &hw.mix_l,
                            &hw.mix_r,
                            prev_hw_meters.get(&hw.id),
                        );
                        prev_hw_meters.insert(hw.id.clone(), st.clone());
                        if let Some(fm) = frame_meters.as_mut() {
                            if dev_out_ms > 0.0 && (min_hw_out == 0.0 || dev_out_ms < min_hw_out) {
                                min_hw_out = dev_out_ms;
                            }
                            hw_devices.push(DeviceLatencyEntry {
                                id: hw.id.clone(),
                                name: hw.name.clone(),
                                device_name: hw.device_name.clone(),
                                engine_ms,
                                output_ms: dev_out_ms,
                                total_ms: engine_ms + dev_out_ms,
                            });
                            fm.hw_outputs.insert(hw.id.clone(), st);
                        }
                    }

                    let mut min_bus_out = 0.0f32;
                    let mut bus_devices = if publish_meters {
                        Vec::with_capacity(buses.len())
                    } else {
                        Vec::new()
                    };
                    for bus in &mut buses {
                        let target_g = if bus.muted {
                            0.0
                        } else {
                            db_to_lin(bus.volume_db.clamp(-60.0, 12.0))
                        };
                        let start_g = bus.smoothed_gain;
                        bus.smoothed_gain = target_g;
                        apply_smoothed_gain_stereo(
                            &mut bus.mix_l,
                            &mut bus.mix_r,
                            start_g,
                            target_g,
                        );
                        for i in 0..BLOCK_FRAMES {
                            bus.mix_l[i] = sanitize_and_clamp(bus.mix_l[i]);
                            bus.mix_r[i] = sanitize_and_clamp(bus.mix_r[i]);
                            bus.interleaved[i * 2] = bus.mix_l[i];
                            bus.interleaved[i * 2 + 1] = bus.mix_r[i];
                        }
                        bus.lufs.push_block(&bus.mix_l, &bus.mix_r);
                        let mut dev_out_ms = 0.0f32;
                        for t in &mut bus.targets {
                            let mut stalled = false;
                            if let Some(prod) = t.producer.as_mut() {
                                let need = bus.interleaved.len();
                                if prod.slots() >= need {
                                    if let Ok(mut chunk) = prod.write_chunk(need) {
                                        let (s1, s2) = chunk.as_mut_slices();
                                        let split = s1.len();
                                        s1.copy_from_slice(&bus.interleaved[..split]);
                                        s2.copy_from_slice(&bus.interleaved[split..]);
                                        chunk.commit_all();
                                    }
                                    t.stalled_blocks = 0;
                                } else if t.worker.as_ref().map(|w| w.is_alive()).unwrap_or(false) {
                                    t.stalled_blocks = t.stalled_blocks.saturating_add(1);
                                    if t.stalled_blocks >= 100 {
                                        stalled = true;
                                    }
                                }
                            }
                            if stalled {
                                log::warn!("Bus render worker stalled on {} (~500ms ring full), respawning", t.device_id);
                                drop(t.worker.take());
                                let (p, w) = spawn_output_worker(
                                    &t.device_id,
                                    t.exclusive_mode,
                                    t.latency_profile,
                                    t.latency_bits.clone(),
                                );
                                t.producer = p;
                                t.worker = w;
                                t.stalled_blocks = 0;
                            }
                            if publish_meters {
                                let l = f32::from_bits(t.latency_bits.load(Ordering::Relaxed));
                                if l > dev_out_ms {
                                    dev_out_ms = l;
                                }
                            }
                        }
                        let st = compute_stereo_meter(
                            &bus.mix_l,
                            &bus.mix_r,
                            prev_bus_meters.get(&bus.id),
                        );
                        prev_bus_meters.insert(bus.id.clone(), st.clone());
                        if let Some(fm) = frame_meters.as_mut() {
                            if dev_out_ms > 0.0 && (min_bus_out == 0.0 || dev_out_ms < min_bus_out) {
                                min_bus_out = dev_out_ms;
                            }
                            bus_devices.push(DeviceLatencyEntry {
                                id: bus.id.clone(),
                                name: bus.name.clone(),
                                device_name: bus.device_name.clone(),
                                engine_ms,
                                output_ms: dev_out_ms,
                                total_ms: engine_ms + dev_out_ms,
                            });
                            fm.buses.insert(bus.id.clone(), st);
                            fm.bus_stats
                                .insert(bus.id.clone(), bus.lufs.snapshot(bus.target_lufs));
                        }
                    }

                    if let Some(mut fm) = frame_meters {
                        let hw_total_ms = engine_ms + min_hw_out;
                        let bus_total_ms = engine_ms + min_bus_out;
                        fm.engine_latency_ms = hw_total_ms;
                        fm.bus_latency_ms = bus_total_ms;
                        fm.latency = LatencyBreakdown {
                            engine_ms,
                            hw_output_ms: min_hw_out,
                            hw_total_ms,
                            hw_devices,
                            bus_output_ms: min_bus_out,
                            bus_total_ms,
                            bus_devices,
                        };
                        if let Some(mut guard) = meters_ref.try_write() {
                            *guard = fm;
                        }
                    }

                    // Hybrid high-precision clock pacing: sleep most of the wait, spin the final ~1.2ms
                    next_tick += block_dur;
                    let now = Instant::now();
                    if next_tick > now {
                        let rem = next_tick - now;
                        if rem > spin_threshold {
                            thread::sleep(rem - sleep_margin);
                        }
                        while Instant::now() < next_tick {
                            std::hint::spin_loop();
                        }
                    } else if now - next_tick > max_behind {
                        next_tick = now;
                    }
                }
            })
            .ok();

        Self {
            desired_config,
            config_dirty,
            latest_meters,
            reset_bus_queue,
            device_change_hint,
            stop_flag,
            join_handle,
        }
    }

    pub fn notify_device_change(&self) {
        self.device_change_hint.store(true, Ordering::Release);
    }

    pub fn reset_bus_stats(&self, bus_id: String) {
        self.reset_bus_queue.lock().push(bus_id);
    }

    pub fn update_config(&self, cfg: MixerConfig) {
        *self.desired_config.write() = cfg;
        self.config_dirty.store(true, Ordering::Release);
    }

    pub fn get_meters(&self) -> MeterFrame {
        self.latest_meters.read().clone()
    }
}

impl Drop for AudioEngine {
    fn drop(&mut self) {
        self.stop_flag.store(true, Ordering::Release);
        if let Some(j) = self.join_handle.take() {
            let _ = j.join();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::{
        apply_route_send_accum, apply_smoothed_gain_stereo, compute_route_send_gain,
        compute_slot_gain, sanitize_and_clamp,
    };
    use crate::state::{AppMixEntry, InputSource};
    use std::collections::HashMap;

    #[test]
    fn route_send_gain_scales_and_mutes_independently() {
        let mut gains = HashMap::new();
        assert_eq!(compute_route_send_gain(&gains, "hw-1"), 1.0);

        gains.insert("hw-1".to_string(), -6.0);
        let g = compute_route_send_gain(&gains, "hw-1");
        assert!((g - 0.501187).abs() < 1e-3, "got {}", g);

        gains.insert("bus-1".to_string(), -60.0);
        assert_eq!(compute_route_send_gain(&gains, "bus-1"), 0.0);

        let src_l = vec![1.0f32; 16];
        let src_r = vec![-1.0f32; 16];
        let mut dst_l = vec![0.0f32; 16];
        let mut dst_r = vec![0.0f32; 16];
        apply_route_send_accum(&mut dst_l, &mut dst_r, &src_l, &src_r, g, g);
        assert!((dst_l[0] - g).abs() < 1e-5);
        assert!((dst_r[0] + g).abs() < 1e-5);

        // Muted route adds nothing
        apply_route_send_accum(&mut dst_l, &mut dst_r, &src_l, &src_r, 0.0, 0.0);
        assert!((dst_l[0] - g).abs() < 1e-5);
    }

    #[test]
    fn sanitize_and_clamp_guards_non_finite_and_bounds() {
        assert_eq!(sanitize_and_clamp(f32::NAN), 0.0);
        assert_eq!(sanitize_and_clamp(f32::INFINITY), 0.0);
        assert_eq!(sanitize_and_clamp(f32::NEG_INFINITY), 0.0);
        assert_eq!(sanitize_and_clamp(2.5), 1.0);
        assert_eq!(sanitize_and_clamp(-3.2), -1.0);
        assert_eq!(sanitize_and_clamp(0.42), 0.42);
        assert_eq!(sanitize_and_clamp(-0.75), -0.75);
        assert_eq!(sanitize_and_clamp(0.0), 0.0);
    }

    #[test]
    fn gain_ramp_is_smooth_and_finite() {
        let mut l = vec![1.0f32; 240];
        let mut r = vec![1.0f32; 240];
        apply_smoothed_gain_stereo(&mut l, &mut r, 1.0, 0.0);
        assert!(l.iter().all(|x| x.is_finite()));
        assert!(l[0] > 0.99 && l[239] < 0.01);
        for w in l.windows(2) {
            assert!(w[1] <= w[0]);
        }
    }

    #[test]
    fn slot_gain_applies_per_app_volume_and_mute() {
        let src = InputSource::AppProcess {
            pid: 1234,
            process_name: "Chrome.exe".to_string(),
            display_name: "Google Chrome".to_string(),
        };
        let mut mix = HashMap::new();
        assert!((compute_slot_gain(&src, &mix) - 1.0).abs() < 1e-4);

        mix.insert(
            "chrome.exe".to_string(),
            AppMixEntry {
                gain_db: -6.0,
                muted: false,
            },
        );
        let g_minus6 = compute_slot_gain(&src, &mix);
        assert!((g_minus6 - 0.501187).abs() < 1e-3, "got {}", g_minus6);

        mix.insert(
            "chrome.exe".to_string(),
            AppMixEntry {
                gain_db: 6.0,
                muted: false,
            },
        );
        let g_plus6 = compute_slot_gain(&src, &mix);
        assert!((g_plus6 - 1.99526).abs() < 1e-2, "got {}", g_plus6);

        mix.insert(
            "chrome.exe".to_string(),
            AppMixEntry {
                gain_db: 0.0,
                muted: true,
            },
        );
        assert_eq!(compute_slot_gain(&src, &mix), 0.0);

        let mic = InputSource::HardwareMic {
            device_id: "mic-1".to_string(),
            device_name: "Mic".to_string(),
        };
        assert_eq!(compute_slot_gain(&mic, &mix), 1.0);
    }
}
