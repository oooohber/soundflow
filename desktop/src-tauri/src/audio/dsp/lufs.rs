use super::lin_to_db;
use crate::state::BusStatsSnapshot;
use std::collections::VecDeque;
use std::time::Instant;

// Exact ITU-R BS.1770-4 48 kHz K-weighting Stage 1 (pre-filter shelf) & Stage 2 (RLB high-pass)
#[derive(Clone, Copy)]
struct Df2Biquad {
    b0: f64,
    b1: f64,
    b2: f64,
    a1: f64,
    a2: f64,
    z1: f64,
    z2: f64,
}

impl Df2Biquad {
    fn stage1_48k() -> Self {
        Self {
            b0: 1.53512485958697,
            b1: -2.69169618940638,
            b2: 1.19839281085285,
            a1: -1.69065929318241,
            a2: 0.73248077421585,
            z1: 0.0,
            z2: 0.0,
        }
    }

    fn stage2_48k() -> Self {
        Self {
            b0: 1.0,
            b1: -2.0,
            b2: 1.0,
            a1: -1.99004745483398,
            a2: 0.99007225036621,
            z1: 0.0,
            z2: 0.0,
        }
    }

    #[inline]
    fn process(&mut self, x: f64) -> f64 {
        let y = self.b0 * x + self.z1;
        self.z1 = self.b1 * x - self.a1 * y + self.z2;
        self.z2 = self.b2 * x - self.a2 * y;
        if y.is_finite() { y } else { 0.0 }
    }

    fn reset(&mut self) {
        self.z1 = 0.0;
        self.z2 = 0.0;
    }
}

pub struct KWeightFilter {
    s1_l: Df2Biquad,
    s2_l: Df2Biquad,
    s1_r: Df2Biquad,
    s2_r: Df2Biquad,
}

impl KWeightFilter {
    pub fn new() -> Self {
        Self {
            s1_l: Df2Biquad::stage1_48k(),
            s2_l: Df2Biquad::stage2_48k(),
            s1_r: Df2Biquad::stage1_48k(),
            s2_r: Df2Biquad::stage2_48k(),
        }
    }

    #[inline]
    pub fn process_sample(&mut self, l: f32, r: f32) -> (f64, f64) {
        let kl = self.s2_l.process(self.s1_l.process(l as f64));
        let kr = self.s2_r.process(self.s1_r.process(r as f64));
        (kl, kr)
    }

    pub fn reset(&mut self) {
        self.s1_l.reset();
        self.s2_l.reset();
        self.s1_r.reset();
        self.s2_r.reset();
    }
}

const MOMENTARY_BLOCKS: usize = 80; // 80 * 5 ms = 400 ms
const BLOCKS_PER_SEC: usize = 200; // 200 * 5 ms = 1.0 s
const HISTORY_MAX: usize = 150; // 150 * 2 s = 5 min
const LAST_10M_MAX: usize = 600; // 600 * 1 s = 10 min

fn energy_to_lufs(energy: f64) -> f32 {
    if energy <= 1e-14 {
        -140.0
    } else {
        (-0.691 + 10.0 * energy.log10()).clamp(-140.0, 0.0) as f32
    }
}

pub struct LoudnessTracker {
    kw: KWeightFilter,
    momentary_ring: VecDeque<f64>,
    momentary_sum: f64,
    momentary_lufs: f32,

    sec_accum_energy: f64,
    sec_block_count: usize,
    sec_counter: usize,

    last_10m_energies: VecDeque<f64>,
    session_energy_sum: f64,
    session_energy_count: usize,
    session_peak_lin: f32,
    session_started: Instant,
    history_5m: VecDeque<f32>,
}

impl LoudnessTracker {
    pub fn new() -> Self {
        Self {
            kw: KWeightFilter::new(),
            momentary_ring: VecDeque::with_capacity(MOMENTARY_BLOCKS),
            momentary_sum: 0.0,
            momentary_lufs: -140.0,
            sec_accum_energy: 0.0,
            sec_block_count: 0,
            sec_counter: 0,
            last_10m_energies: VecDeque::with_capacity(LAST_10M_MAX),
            session_energy_sum: 0.0,
            session_energy_count: 0,
            session_peak_lin: 0.0,
            session_started: Instant::now(),
            history_5m: VecDeque::with_capacity(HISTORY_MAX),
        }
    }

    pub fn push_block(&mut self, left: &[f32], right: &[f32]) {
        let n = left.len().min(right.len()).max(1);
        let mut sum_sq_l = 0.0f64;
        let mut sum_sq_r = 0.0f64;
        let mut peak = 0.0f32;

        for (&l, &r) in left.iter().zip(right.iter()) {
            peak = peak.max(l.abs()).max(r.abs());
            let (kl, kr) = self.kw.process_sample(l, r);
            sum_sq_l += kl * kl;
            sum_sq_r += kr * kr;
        }

        if peak > self.session_peak_lin {
            self.session_peak_lin = peak;
        }

        let block_energy = (sum_sq_l + sum_sq_r) / (n as f64);

        if self.momentary_ring.len() >= MOMENTARY_BLOCKS {
            if let Some(old) = self.momentary_ring.pop_front() {
                self.momentary_sum = (self.momentary_sum - old).max(0.0);
            }
        }
        self.momentary_ring.push_back(block_energy);
        self.momentary_sum += block_energy;
        let mean_energy = self.momentary_sum / (self.momentary_ring.len().max(1) as f64);
        self.momentary_lufs = energy_to_lufs(mean_energy);

        self.sec_accum_energy += block_energy;
        self.sec_block_count += 1;
        if self.sec_block_count >= BLOCKS_PER_SEC {
            let avg_1s = self.sec_accum_energy / (self.sec_block_count as f64);
            self.sec_accum_energy = 0.0;
            self.sec_block_count = 0;
            self.sec_counter += 1;

            let lufs_1s = energy_to_lufs(avg_1s);
            if lufs_1s > -70.0 {
                if self.last_10m_energies.len() >= LAST_10M_MAX {
                    self.last_10m_energies.pop_front();
                }
                self.last_10m_energies.push_back(avg_1s);
                self.session_energy_sum += avg_1s;
                self.session_energy_count += 1;
            }

            if self.sec_counter % 2 == 0 {
                if self.history_5m.len() >= HISTORY_MAX {
                    self.history_5m.pop_front();
                }
                self.history_5m.push_back(self.momentary_lufs);
            }
        }
    }

    pub fn momentary_lufs(&self) -> f32 {
        self.momentary_lufs
    }

    pub fn reset(&mut self) {
        self.kw.reset();
        self.last_10m_energies.clear();
        self.session_energy_sum = 0.0;
        self.session_energy_count = 0;
        self.session_peak_lin = 0.0;
        self.session_started = Instant::now();
        self.history_5m.clear();
        self.sec_accum_energy = 0.0;
        self.sec_block_count = 0;
        self.sec_counter = 0;
    }

    pub fn snapshot(&self, target_lufs: Option<f32>) -> BusStatsSnapshot {
        let peak_db = if self.session_peak_lin <= 1e-5 {
            None
        } else {
            Some(lin_to_db(self.session_peak_lin).clamp(-99.9, 6.0))
        };

        let last_10m_lufs = if self.last_10m_energies.is_empty() {
            None
        } else {
            let sum: f64 = self.last_10m_energies.iter().sum();
            Some(energy_to_lufs(sum / (self.last_10m_energies.len() as f64)))
        };

        let session_lufs = if self.session_energy_count == 0 {
            None
        } else {
            Some(energy_to_lufs(
                self.session_energy_sum / (self.session_energy_count as f64),
            ))
        };

        let drift_db = match (last_10m_lufs, target_lufs, session_lufs) {
            (Some(recent), Some(target), _) => Some(recent - target),
            (Some(recent), None, Some(sess)) => Some(recent - sess),
            _ => None,
        };

        BusStatsSnapshot {
            momentary_lufs: self.momentary_lufs,
            peak_db,
            last_10m_lufs,
            session_lufs,
            session_secs: self.session_started.elapsed().as_secs(),
            drift_db,
            history_5m: self.history_5m.iter().copied().collect(),
        }
    }
}
