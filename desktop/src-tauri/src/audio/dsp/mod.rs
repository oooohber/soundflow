use crate::state::{DspNodeConfig, DspParams};
use rustfft::{num_complex::Complex, Fft, FftPlanner};
use std::collections::HashMap;
use std::f32::consts::PI;
use std::sync::Arc;

pub const SAMPLE_RATE: f32 = 48_000.0;

#[inline]
pub fn db_to_lin(db: f32) -> f32 {
    if db <= -90.0 {
        0.0
    } else {
        10.0f32.powf(db / 20.0)
    }
}

#[inline]
pub fn lin_to_db(lin: f32) -> f32 {
    if lin <= 1e-5 {
        -100.0
    } else {
        20.0 * lin.log10()
    }
}

#[inline]
pub fn coeff_from_ms(ms: f32, sample_rate: f32) -> f32 {
    let secs = (ms.max(0.05)) * 0.001;
    (-1.0 / (secs * sample_rate)).exp()
}

#[derive(Debug, Clone, Copy, Default)]
pub struct Biquad {
    b0: f32,
    b1: f32,
    b2: f32,
    a1: f32,
    a2: f32,
    z1_l: f32,
    z2_l: f32,
    z1_r: f32,
    z2_r: f32,
}

impl Biquad {
    pub fn identity() -> Self {
        Self {
            b0: 1.0,
            ..Default::default()
        }
    }

    pub fn set_highpass(&mut self, freq_hz: f32, q: f32, sample_rate: f32) {
        let f = freq_hz.clamp(10.0, sample_rate * 0.45);
        let q = q.clamp(0.1, 20.0);
        let w0 = 2.0 * PI * f / sample_rate;
        let cos_w0 = w0.cos();
        let alpha = w0.sin() / (2.0 * q);
        let a0 = 1.0 + alpha;
        self.b0 = ((1.0 + cos_w0) * 0.5) / a0;
        self.b1 = -(1.0 + cos_w0) / a0;
        self.b2 = ((1.0 + cos_w0) * 0.5) / a0;
        self.a1 = (-2.0 * cos_w0) / a0;
        self.a2 = (1.0 - alpha) / a0;
    }

    pub fn set_lowpass(&mut self, freq_hz: f32, q: f32, sample_rate: f32) {
        let f = freq_hz.clamp(20.0, sample_rate * 0.48);
        let q = q.clamp(0.1, 20.0);
        let w0 = 2.0 * PI * f / sample_rate;
        let cos_w0 = w0.cos();
        let alpha = w0.sin() / (2.0 * q);
        let a0 = 1.0 + alpha;
        self.b0 = ((1.0 - cos_w0) * 0.5) / a0;
        self.b1 = (1.0 - cos_w0) / a0;
        self.b2 = ((1.0 - cos_w0) * 0.5) / a0;
        self.a1 = (-2.0 * cos_w0) / a0;
        self.a2 = (1.0 - alpha) / a0;
    }

    pub fn set_bandpass(&mut self, freq_hz: f32, q: f32, sample_rate: f32) {
        let f = freq_hz.clamp(20.0, sample_rate * 0.48);
        let q = q.clamp(0.1, 20.0);
        let w0 = 2.0 * PI * f / sample_rate;
        let cos_w0 = w0.cos();
        let alpha = w0.sin() / (2.0 * q);
        let a0 = 1.0 + alpha;
        self.b0 = alpha / a0;
        self.b1 = 0.0;
        self.b2 = -alpha / a0;
        self.a1 = (-2.0 * cos_w0) / a0;
        self.a2 = (1.0 - alpha) / a0;
    }

    pub fn set_peaking(&mut self, freq_hz: f32, gain_db: f32, q: f32, sample_rate: f32) {
        let f = freq_hz.clamp(20.0, sample_rate * 0.48);
        let q = q.clamp(0.1, 20.0);
        let a = 10.0f32.powf(gain_db.clamp(-24.0, 24.0) / 40.0);
        let w0 = 2.0 * PI * f / sample_rate;
        let cos_w0 = w0.cos();
        let alpha = w0.sin() / (2.0 * q);
        let a0 = 1.0 + alpha / a;
        self.b0 = (1.0 + alpha * a) / a0;
        self.b1 = (-2.0 * cos_w0) / a0;
        self.b2 = (1.0 - alpha * a) / a0;
        self.a1 = (-2.0 * cos_w0) / a0;
        self.a2 = (1.0 - alpha / a) / a0;
    }

    pub fn set_low_shelf(&mut self, freq_hz: f32, gain_db: f32, q: f32, sample_rate: f32) {
        let f = freq_hz.clamp(20.0, sample_rate * 0.48);
        let a = 10.0f32.powf(gain_db.clamp(-24.0, 24.0) / 40.0);
        let w0 = 2.0 * PI * f / sample_rate;
        let cos_w0 = w0.cos();
        let sin_w0 = w0.sin();
        let alpha = sin_w0 / 2.0 * ((a + 1.0 / a) * (1.0 / q.clamp(0.2, 4.0) - 1.0) + 2.0).max(0.01).sqrt();
        let two_sqrt_a_alpha = 2.0 * a.sqrt() * alpha;
        let a0 = (a + 1.0) + (a - 1.0) * cos_w0 + two_sqrt_a_alpha;
        self.b0 = (a * ((a + 1.0) - (a - 1.0) * cos_w0 + two_sqrt_a_alpha)) / a0;
        self.b1 = (2.0 * a * ((a - 1.0) - (a + 1.0) * cos_w0)) / a0;
        self.b2 = (a * ((a + 1.0) - (a - 1.0) * cos_w0 - two_sqrt_a_alpha)) / a0;
        self.a1 = (-2.0 * ((a - 1.0) + (a + 1.0) * cos_w0)) / a0;
        self.a2 = ((a + 1.0) + (a - 1.0) * cos_w0 - two_sqrt_a_alpha) / a0;
    }

    pub fn set_high_shelf(&mut self, freq_hz: f32, gain_db: f32, q: f32, sample_rate: f32) {
        let f = freq_hz.clamp(20.0, sample_rate * 0.48);
        let a = 10.0f32.powf(gain_db.clamp(-24.0, 24.0) / 40.0);
        let w0 = 2.0 * PI * f / sample_rate;
        let cos_w0 = w0.cos();
        let sin_w0 = w0.sin();
        let alpha = sin_w0 / 2.0 * ((a + 1.0 / a) * (1.0 / q.clamp(0.2, 4.0) - 1.0) + 2.0).max(0.01).sqrt();
        let two_sqrt_a_alpha = 2.0 * a.sqrt() * alpha;
        let a0 = (a + 1.0) - (a - 1.0) * cos_w0 + two_sqrt_a_alpha;
        self.b0 = (a * ((a + 1.0) + (a - 1.0) * cos_w0 + two_sqrt_a_alpha)) / a0;
        self.b1 = (-2.0 * a * ((a - 1.0) + (a + 1.0) * cos_w0)) / a0;
        self.b2 = (a * ((a + 1.0) + (a - 1.0) * cos_w0 - two_sqrt_a_alpha)) / a0;
        self.a1 = (2.0 * ((a - 1.0) - (a + 1.0) * cos_w0)) / a0;
        self.a2 = ((a + 1.0) - (a - 1.0) * cos_w0 - two_sqrt_a_alpha) / a0;
    }

    pub fn set_notch(&mut self, freq_hz: f32, q: f32, sample_rate: f32) {
        let f = freq_hz.clamp(20.0, sample_rate * 0.48);
        let q = q.clamp(0.1, 20.0);
        let w0 = 2.0 * PI * f / sample_rate;
        let cos_w0 = w0.cos();
        let alpha = w0.sin() / (2.0 * q);
        let a0 = 1.0 + alpha;
        self.b0 = 1.0 / a0;
        self.b1 = (-2.0 * cos_w0) / a0;
        self.b2 = 1.0 / a0;
        self.a1 = (-2.0 * cos_w0) / a0;
        self.a2 = (1.0 - alpha) / a0;
    }

    pub fn set_allpass(&mut self, freq_hz: f32, q: f32, sample_rate: f32) {
        let f = freq_hz.clamp(20.0, sample_rate * 0.48);
        let q = q.clamp(0.1, 20.0);
        let w0 = 2.0 * PI * f / sample_rate;
        let cos_w0 = w0.cos();
        let alpha = w0.sin() / (2.0 * q);
        let a0 = 1.0 + alpha;
        self.b0 = (1.0 - alpha) / a0;
        self.b1 = (-2.0 * cos_w0) / a0;
        self.b2 = (1.0 + alpha) / a0;
        self.a1 = (-2.0 * cos_w0) / a0;
        self.a2 = (1.0 - alpha) / a0;
    }

    #[inline]
    pub fn process_sample_l(&mut self, x: f32) -> f32 {
        let y = self.b0 * x + self.z1_l;
        self.z1_l = self.b1 * x - self.a1 * y + self.z2_l;
        self.z2_l = self.b2 * x - self.a2 * y;
        if y.is_finite() { y } else { 0.0 }
    }

    #[inline]
    pub fn process_sample_r(&mut self, x: f32) -> f32 {
        let y = self.b0 * x + self.z1_r;
        self.z1_r = self.b1 * x - self.a1 * y + self.z2_r;
        self.z2_r = self.b2 * x - self.a2 * y;
        if y.is_finite() { y } else { 0.0 }
    }

    #[inline]
    pub fn process_stereo(&mut self, left: &mut [f32], right: &mut [f32]) {
        for (l, r) in left.iter_mut().zip(right.iter_mut()) {
            *l = self.process_sample_l(*l);
            *r = self.process_sample_r(*r);
        }
    }
}

pub const SPECTRUM_BINS: usize = 64;
const FFT_SIZE: usize = 1024;

pub struct SpectrumAnalyzer {
    ring: [f32; FFT_SIZE],
    write_pos: usize,
    hann: [f32; FFT_SIZE],
    fft: Arc<dyn Fft<f32>>,
    fft_buf: Vec<Complex<f32>>,
    bins_db: Vec<f32>,
    block_counter: usize,
}

impl SpectrumAnalyzer {
    pub fn new() -> Self {
        let mut planner = FftPlanner::<f32>::new();
        let fft = planner.plan_fft_forward(FFT_SIZE);
        let mut hann = [0.0f32; FFT_SIZE];
        for (i, w) in hann.iter_mut().enumerate() {
            *w = 0.5 * (1.0 - (2.0 * PI * (i as f32) / ((FFT_SIZE - 1) as f32)).cos());
        }
        Self {
            ring: [0.0; FFT_SIZE],
            write_pos: 0,
            hann,
            fft,
            fft_buf: vec![Complex::new(0.0, 0.0); FFT_SIZE],
            bins_db: vec![-72.0; SPECTRUM_BINS],
            block_counter: 0,
        }
    }

    pub fn push_stereo(&mut self, left: &[f32], right: &[f32]) {
        for (&l, &r) in left.iter().zip(right.iter()) {
            self.ring[self.write_pos] = (l + r) * 0.5;
            self.write_pos = (self.write_pos + 1) % FFT_SIZE;
        }
        self.block_counter = self.block_counter.wrapping_add(1);
        if self.block_counter % 8 == 0 {
            self.compute_bins();
        }
    }

    pub fn compute_bins(&mut self) {
        for i in 0..FFT_SIZE {
            let idx = (self.write_pos + i) % FFT_SIZE;
            self.fft_buf[i] = Complex::new(self.ring[idx] * self.hann[i], 0.0);
        }
        self.fft.process(&mut self.fft_buf);

        let scale = 2.0 / (FFT_SIZE as f32 * 0.5); // compensate Hann coherent gain
        let min_f = 20.0f32;
        let max_f = 20_000.0f32;
        let ratio = max_f / min_f;

        for b in 0..SPECTRUM_BINS {
            let f0 = min_f * ratio.powf((b as f32) / (SPECTRUM_BINS as f32));
            let f1 = min_f * ratio.powf(((b + 1) as f32) / (SPECTRUM_BINS as f32));
            let k0 = ((f0 * FFT_SIZE as f32) / SAMPLE_RATE).floor().max(1.0) as usize;
            let k1 = ((f1 * FFT_SIZE as f32) / SAMPLE_RATE)
                .ceil()
                .max((k0 + 1) as f32)
                .min((FFT_SIZE / 2 - 1) as f32) as usize;

            let mut max_mag = 0.0f32;
            for k in k0..=k1 {
                let m = self.fft_buf[k].norm() * scale;
                if m > max_mag {
                    max_mag = m;
                }
            }
            let db = lin_to_db(max_mag).clamp(-72.0, 0.0);
            let prev = self.bins_db[b];
            self.bins_db[b] = if db > prev {
                prev * 0.45 + db * 0.55
            } else {
                prev * 0.80 + db * 0.20
            };
        }
    }

    pub fn bins(&self) -> &[f32] {
        &self.bins_db
    }
}

pub mod compressor;
pub mod deesser;
pub mod eq;
pub mod gain;
pub mod gate;
pub mod limiter;
pub mod lufs;
pub mod noise_suppression;
pub mod reverb;
pub mod saturator;

pub enum DspInstance {
    Gain(gain::GainNode),
    NoiseSuppression(noise_suppression::NoiseSuppressionNode),
    Gate(gate::GateNode),
    Compressor(compressor::CompressorNode),
    Limiter(limiter::LimiterNode),
    DeEsser(deesser::DeEsserNode),
    Eq(eq::EqNode),
    Saturator(saturator::SaturatorNode),
    Reverb(reverb::ReverbNode),
}

pub struct DspSlot {
    pub id: String,
    pub bypassed: bool,
    pub sidechain_source_id: Option<String>,
    pub processor: DspInstance,
}

impl DspSlot {
    pub fn from_config(cfg: &DspNodeConfig) -> Self {
        let mut sidechain_source_id = None;
        let processor = match &cfg.params {
            DspParams::Gain { gain_db, pan, mono } => {
                DspInstance::Gain(gain::GainNode::new(*gain_db, *pan, *mono))
            }
            DspParams::NoiseSuppression { strength, mix } => {
                DspInstance::NoiseSuppression(noise_suppression::NoiseSuppressionNode::new(*strength, *mix))
            }
            DspParams::Gate {
                threshold_db,
                attack_ms,
                hold_ms,
                release_ms,
                range_db,
                hysteresis_db,
                downward_expander,
                sidechain_hp_hz,
                sidechain_lp_hz,
                sidechain_source_id: sc_id,
            } => {
                sidechain_source_id = sc_id.clone();
                DspInstance::Gate(gate::GateNode::new(
                    *threshold_db,
                    *attack_ms,
                    *hold_ms,
                    *release_ms,
                    *range_db,
                    *hysteresis_db,
                    *downward_expander,
                    *sidechain_hp_hz,
                    *sidechain_lp_hz,
                ))
            }
            DspParams::Compressor {
                threshold_db,
                ratio,
                attack_ms,
                release_ms,
                knee_db,
                makeup_db,
                auto_makeup,
                sidechain_hp_hz,
                sidechain_lp_hz,
                sidechain_source_id: sc_id,
            } => {
                sidechain_source_id = sc_id.clone();
                DspInstance::Compressor(compressor::CompressorNode::new(
                    *threshold_db,
                    *ratio,
                    *attack_ms,
                    *release_ms,
                    *knee_db,
                    *makeup_db,
                    *auto_makeup,
                    *sidechain_hp_hz,
                    *sidechain_lp_hz,
                ))
            }
            DspParams::Limiter { ceiling_db, release_ms } => {
                DspInstance::Limiter(limiter::LimiterNode::new(*ceiling_db, *release_ms))
            }
            DspParams::DeEsser {
                freq_hz,
                threshold_db,
                range_db,
            } => DspInstance::DeEsser(deesser::DeEsserNode::new(*freq_hz, *threshold_db, *range_db)),
            DspParams::Eq {
                hpf_enabled,
                hpf_hz,
                bands,
            } => DspInstance::Eq(eq::EqNode::new(*hpf_enabled, *hpf_hz, bands)),
            DspParams::Saturator {
                drive_db,
                warmth,
                tone_hz,
                mix,
                output_db,
                sat_type,
                bias,
                oversampling,
            } => DspInstance::Saturator(saturator::SaturatorNode::new(
                *drive_db,
                *warmth,
                *tone_hz,
                *mix,
                *output_db,
                *sat_type,
                *bias,
                *oversampling,
            )),
            DspParams::Reverb {
                room_size,
                damping,
                pre_delay_ms,
                width,
                low_cut_hz,
                mix,
            } => DspInstance::Reverb(reverb::ReverbNode::new(
                *room_size,
                *damping,
                *pre_delay_ms,
                *width,
                *low_cut_hz,
                *mix,
            )),
        };

        Self {
            id: cfg.id.clone(),
            bypassed: cfg.bypassed,
            sidechain_source_id,
            processor,
        }
    }

    pub fn update_from_config(&mut self, cfg: &DspNodeConfig) {
        self.bypassed = cfg.bypassed;
        self.sidechain_source_id = match &cfg.params {
            DspParams::Gate { sidechain_source_id, .. }
            | DspParams::Compressor { sidechain_source_id, .. } => sidechain_source_id.clone(),
            _ => None,
        };
        match (&mut self.processor, &cfg.params) {
            (DspInstance::Gain(n), DspParams::Gain { gain_db, pan, mono }) => n.update(*gain_db, *pan, *mono),
            (DspInstance::NoiseSuppression(n), DspParams::NoiseSuppression { strength, mix }) => {
                n.update(*strength, *mix)
            }
            (
                DspInstance::Gate(n),
                DspParams::Gate {
                    threshold_db,
                    attack_ms,
                    hold_ms,
                    release_ms,
                    range_db,
                    hysteresis_db,
                    downward_expander,
                    sidechain_hp_hz,
                    sidechain_lp_hz,
                    ..
                },
            ) => n.update(
                *threshold_db,
                *attack_ms,
                *hold_ms,
                *release_ms,
                *range_db,
                *hysteresis_db,
                *downward_expander,
                *sidechain_hp_hz,
                *sidechain_lp_hz,
            ),
            (
                DspInstance::Compressor(n),
                DspParams::Compressor {
                    threshold_db,
                    ratio,
                    attack_ms,
                    release_ms,
                    knee_db,
                    makeup_db,
                    auto_makeup,
                    sidechain_hp_hz,
                    sidechain_lp_hz,
                    ..
                },
            ) => n.update(
                *threshold_db,
                *ratio,
                *attack_ms,
                *release_ms,
                *knee_db,
                *makeup_db,
                *auto_makeup,
                *sidechain_hp_hz,
                *sidechain_lp_hz,
            ),
            (DspInstance::Limiter(n), DspParams::Limiter { ceiling_db, release_ms }) => {
                n.update(*ceiling_db, *release_ms)
            }
            (
                DspInstance::DeEsser(n),
                DspParams::DeEsser {
                    freq_hz,
                    threshold_db,
                    range_db,
                },
            ) => n.update(*freq_hz, *threshold_db, *range_db),
            (
                DspInstance::Eq(n),
                DspParams::Eq {
                    hpf_enabled,
                    hpf_hz,
                    bands,
                },
            ) => n.update(*hpf_enabled, *hpf_hz, bands),
            (
                DspInstance::Saturator(n),
                DspParams::Saturator {
                    drive_db,
                    warmth,
                    tone_hz,
                    mix,
                    output_db,
                    sat_type,
                    bias,
                    oversampling,
                },
            ) => n.update(
                *drive_db,
                *warmth,
                *tone_hz,
                *mix,
                *output_db,
                *sat_type,
                *bias,
                *oversampling,
            ),
            (
                DspInstance::Reverb(n),
                DspParams::Reverb {
                    room_size,
                    damping,
                    pre_delay_ms,
                    width,
                    low_cut_hz,
                    mix,
                },
            ) => n.update(*room_size, *damping, *pre_delay_ms, *width, *low_cut_hz, *mix),
            _ => {
                *self = Self::from_config(cfg);
            }
        }
    }

    pub fn process_with_sidechain(
        &mut self,
        left: &mut [f32],
        right: &mut [f32],
        sidechain_map: &HashMap<String, (Vec<f32>, Vec<f32>)>,
    ) -> (f32, Option<bool>) {
        if self.bypassed {
            return (0.0, None);
        }
        let ext_key = self
            .sidechain_source_id
            .as_ref()
            .and_then(|id| sidechain_map.get(id))
            .filter(|(kl, kr)| kl.len() >= left.len() && kr.len() >= right.len());

        match &mut self.processor {
            DspInstance::Gain(n) => {
                n.process(left, right);
                (0.0, None)
            }
            DspInstance::NoiseSuppression(n) => {
                n.process(left, right);
                (0.0, None)
            }
            DspInstance::Gate(n) => {
                let gr = if let Some((kl, kr)) = ext_key {
                    n.process_with_key(left, right, &kl[..left.len()], &kr[..right.len()])
                } else {
                    n.process(left, right)
                };
                (gr, Some(n.is_open()))
            }
            DspInstance::Compressor(n) => {
                let gr = if let Some((kl, kr)) = ext_key {
                    n.process_with_key(left, right, &kl[..left.len()], &kr[..right.len()])
                } else {
                    n.process(left, right)
                };
                (gr, None)
            }
            DspInstance::Limiter(n) => (n.process(left, right), None),
            DspInstance::DeEsser(n) => (n.process(left, right), None),
            DspInstance::Eq(n) => {
                n.process(left, right);
                (0.0, None)
            }
            DspInstance::Saturator(n) => {
                n.process(left, right);
                (0.0, None)
            }
            DspInstance::Reverb(n) => {
                n.process(left, right);
                (0.0, None)
            }
        }
    }
}

pub struct DspChain {
    pub slots: Vec<DspSlot>,
}

impl DspChain {
    pub fn from_configs(configs: &[DspNodeConfig]) -> Self {
        Self {
            slots: configs.iter().map(DspSlot::from_config).collect(),
        }
    }

    pub fn sync(&mut self, configs: &[DspNodeConfig]) {
        let mut old_map: HashMap<String, DspSlot> =
            self.slots.drain(..).map(|s| (s.id.clone(), s)).collect();
        for cfg in configs {
            if let Some(mut existing) = old_map.remove(&cfg.id) {
                existing.update_from_config(cfg);
                self.slots.push(existing);
            } else {
                self.slots.push(DspSlot::from_config(cfg));
            }
        }
    }

    pub fn process_with_spectrum(
        &mut self,
        left: &mut [f32],
        right: &mut [f32],
        sidechain_map: &HashMap<String, (Vec<f32>, Vec<f32>)>,
        gr_out: &mut HashMap<String, f32>,
        pre_spec_out: &mut Vec<f32>,
        post_spec_out: &mut Vec<f32>,
    ) -> bool {
        gr_out.clear();
        pre_spec_out.clear();
        post_spec_out.clear();
        let mut gate_open = true;
        for slot in &mut self.slots {
            let (gr, g_open) = slot.process_with_sidechain(left, right, sidechain_map);
            gr_out.insert(slot.id.clone(), gr);
            if let Some(open) = g_open {
                gate_open = open;
            }
            if let DspInstance::Eq(ref eq_node) = slot.processor {
                let (pre, post) = eq_node.latest_spectra();
                pre_spec_out.clear();
                pre_spec_out.extend_from_slice(pre);
                post_spec_out.clear();
                post_spec_out.extend_from_slice(post);
            }
        }
        gate_open
    }

    pub fn process(
        &mut self,
        left: &mut [f32],
        right: &mut [f32],
        gr_out: &mut HashMap<String, f32>,
    ) -> bool {
        let empty = HashMap::new();
        let mut pre = Vec::new();
        let mut post = Vec::new();
        self.process_with_spectrum(left, right, &empty, gr_out, &mut pre, &mut post)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::state::{DspNodeKind, EqBand, EqFilterType, SaturatorType};

    fn sine_wave(freq: f32, amp: f32, len: usize) -> Vec<f32> {
        (0..len)
            .map(|i| amp * (2.0 * PI * freq * (i as f32) / SAMPLE_RATE).sin())
            .collect()
    }

    fn rms(buf: &[f32]) -> f32 {
        let sum: f32 = buf.iter().map(|x| x * x).sum();
        (sum / buf.len().max(1) as f32).sqrt()
    }

    #[test]
    fn gate_attenuates_quiet_and_opens_on_loud() {
        let mut gate = gate::GateNode::new(-30.0, 1.0, 50.0, 50.0, -80.0, 2.0, false, 20.0, 20000.0);
        let mut quiet_l = sine_wave(440.0, db_to_lin(-50.0), 2400);
        let mut quiet_r = quiet_l.clone();
        let gr_quiet = gate.process(&mut quiet_l, &mut quiet_r);
        assert!(gr_quiet < -20.0, "expected gate reduction, got {}", gr_quiet);
        assert!(rms(&quiet_l[1200..]) < db_to_lin(-60.0));

        let mut loud_l = sine_wave(440.0, db_to_lin(-10.0), 2400);
        let mut loud_r = loud_l.clone();
        let _ = gate.process(&mut loud_l, &mut loud_r);
        assert!(gate.is_open(), "expected gate to open on -10 dB signal");
        assert!(rms(&loud_l[1200..]) > db_to_lin(-16.0));
    }

    #[test]
    fn compressor_and_limiter_control_peaks() {
        let mut comp = compressor::CompressorNode::new(
            -20.0, 6.0, 1.0, 50.0, 2.0, 0.0, false, 20.0, 20000.0,
        );
        let mut lim = limiter::LimiterNode::new(-3.0, 40.0);

        let mut l = sine_wave(1000.0, 0.9, 4800);
        let mut r = l.clone();
        let gr_comp = comp.process(&mut l, &mut r);
        assert!(gr_comp < -2.0);
        assert!(l.iter().all(|x| x.is_finite()));

        let _ = lim.process(&mut l, &mut r);
        let peak = l[1000..].iter().map(|x| x.abs()).fold(0.0f32, f32::max);
        assert!(peak <= db_to_lin(-2.5), "limiter peak too high: {}", peak);
    }

    #[test]
    fn eq_and_saturator_and_deesser_are_finite() {
        let mut eq = eq::EqNode::new(true, 100.0, &[
            EqBand { enabled: true, freq_hz: 200.0, gain_db: 4.0, q: 0.8, filter_type: EqFilterType::LowShelf, color: None },
            EqBand { enabled: true, freq_hz: 3000.0, gain_db: -3.0, q: 1.2, filter_type: EqFilterType::Peak, color: None },
        ]);
        for sat_type in [
            SaturatorType::Tape,
            SaturatorType::Tube,
            SaturatorType::Transistor,
            SaturatorType::HardClip,
        ] {
            let mut sat = saturator::SaturatorNode::new(
                10.0, 0.5, 12000.0, 0.85, -1.0, sat_type, 0.15, true,
            );
            let mut sl = sine_wave(440.0, 0.5, 960);
            let mut sr = sl.clone();
            sat.process(&mut sl, &mut sr);
            assert!(sl.iter().chain(sr.iter()).all(|x| x.is_finite()));
        }
        let mut sat = saturator::SaturatorNode::new(
            8.0, 0.5, 12000.0, 0.8, -1.0, SaturatorType::Transistor, 0.0, false,
        );
        let mut de = deesser::DeEsserNode::new(6500.0, -24.0, -12.0);

        let mut l = sine_wave(6500.0, 0.5, 2400);
        let mut r = l.clone();
        eq.process(&mut l, &mut r);
        sat.process(&mut l, &mut r);
        let gr = de.process(&mut l, &mut r);
        assert!(gr <= 0.0);
        assert!(l.iter().chain(r.iter()).all(|x| x.is_finite()));
    }

    #[test]
    fn eq_all_eight_filter_types_work_and_shape_signal() {
        let bands = vec![
            EqBand { enabled: true, freq_hz: 150.0, gain_db: 0.0, q: 0.707, filter_type: EqFilterType::HighPass, color: None },
            EqBand { enabled: true, freq_hz: 250.0, gain_db: 3.0, q: 0.8, filter_type: EqFilterType::LowShelf, color: None },
            EqBand { enabled: true, freq_hz: 500.0, gain_db: -4.0, q: 1.5, filter_type: EqFilterType::Peak, color: None },
            EqBand { enabled: true, freq_hz: 1000.0, gain_db: 0.0, q: 4.0, filter_type: EqFilterType::Notch, color: None },
            EqBand { enabled: true, freq_hz: 2500.0, gain_db: 0.0, q: 0.707, filter_type: EqFilterType::BandPass, color: None },
            EqBand { enabled: true, freq_hz: 4000.0, gain_db: 0.0, q: 1.0, filter_type: EqFilterType::AllPass, color: None },
            EqBand { enabled: true, freq_hz: 8000.0, gain_db: 2.0, q: 0.7, filter_type: EqFilterType::HighShelf, color: None },
            EqBand { enabled: true, freq_hz: 12000.0, gain_db: 0.0, q: 0.707, filter_type: EqFilterType::LowPass, color: None },
        ];
        let mut eq_all = eq::EqNode::new(false, 80.0, &bands);
        let mut l = sine_wave(2500.0, 0.5, 2400);
        let mut r = l.clone();
        eq_all.process(&mut l, &mut r);
        assert!(l.iter().chain(r.iter()).all(|x| x.is_finite()));
        let (pre, post) = eq_all.latest_spectra();
        assert_eq!(pre.len(), SPECTRUM_BINS);
        assert_eq!(post.len(), SPECTRUM_BINS);

        // Verify HighPass attenuates 40 Hz strongly and passes 2000 Hz
        let mut hp = eq::EqNode::new(false, 80.0, &[
            EqBand { enabled: true, freq_hz: 300.0, gain_db: 0.0, q: 0.707, filter_type: EqFilterType::HighPass, color: None },
        ]);
        let mut low_l = sine_wave(40.0, 0.5, 4800);
        let mut low_r = low_l.clone();
        hp.process(&mut low_l, &mut low_r);
        assert!(rms(&low_l[2400..]) < 0.05, "expected 40 Hz attenuated by 300 Hz HPF");

        // Verify Notch attenuates 1000 Hz
        let mut notch = eq::EqNode::new(false, 80.0, &[
            EqBand { enabled: true, freq_hz: 1000.0, gain_db: 0.0, q: 4.0, filter_type: EqFilterType::Notch, color: None },
        ]);
        let mut mid_l = sine_wave(1000.0, 0.5, 4800);
        let mut mid_r = mid_l.clone();
        notch.process(&mut mid_l, &mut mid_r);
        assert!(rms(&mid_l[2400..]) < 0.05, "expected 1 kHz notched out");
    }

    #[test]
    fn lufs_meter_measures_reference_sine_accurately() {
        let mut tracker = lufs::LoudnessTracker::new();
        let amp = db_to_lin(-20.0);
        let block_l = sine_wave(1000.0, amp, 240);
        let block_r = block_l.clone();

        // Feed 2.5 seconds (500 x 5ms blocks)
        for _ in 0..500 {
            tracker.push_block(&block_l, &block_r);
        }
        let snap = tracker.snapshot(Some(-18.0));
        assert!(
            snap.momentary_lufs > -20.0 && snap.momentary_lufs < -15.0,
            "expected dual -20 dBFS 1kHz sine ~ -17 LUFS, got {}",
            snap.momentary_lufs
        );
        assert!(snap.session_lufs.is_some());
        assert!(snap.last_10m_lufs.is_some());
        assert!(snap.peak_db.is_some());
        assert!(!snap.history_5m.is_empty());

        tracker.reset();
        let after_reset = tracker.snapshot(None);
        assert!(after_reset.session_lufs.is_none());
        assert!(after_reset.peak_db.is_none());
        assert!(after_reset.history_5m.is_empty());
    }

    #[test]
    fn external_sidechain_ducks_target_channel() {
        let mut cfg = DspNodeConfig::new(DspNodeKind::Compressor);
        if let DspParams::Compressor {
            ref mut threshold_db,
            ref mut ratio,
            ref mut attack_ms,
            ref mut sidechain_source_id,
            ref mut makeup_db,
            ..
        } = cfg.params
        {
            *threshold_db = -30.0;
            *ratio = 10.0;
            *attack_ms = 0.5;
            *makeup_db = 0.0;
            *sidechain_source_id = Some("in-mic".to_string());
        }
        let mut chain = DspChain::from_configs(&[cfg]);

        let mut target_l = sine_wave(440.0, db_to_lin(-12.0), 480);
        let mut target_r = target_l.clone();

        // Silent external key -> no ducking
        let mut sc_map = HashMap::new();
        sc_map.insert("in-mic".to_string(), (vec![0.0; 480], vec![0.0; 480]));
        let mut gr = HashMap::new();
        let mut pre = Vec::new();
        let mut post = Vec::new();
        chain.process_with_spectrum(&mut target_l, &mut target_r, &sc_map, &mut gr, &mut pre, &mut post);
        let rms_unducked = rms(&target_l[240..]);

        // Loud external key (-6 dBFS) -> target must duck strongly
        let loud_key = sine_wave(250.0, db_to_lin(-6.0), 480);
        sc_map.insert("in-mic".to_string(), (loud_key.clone(), loud_key));
        let mut target2_l = sine_wave(440.0, db_to_lin(-12.0), 480);
        let mut target2_r = target2_l.clone();
        chain.process_with_spectrum(&mut target2_l, &mut target2_r, &sc_map, &mut gr, &mut pre, &mut post);
        let rms_ducked = rms(&target2_l[240..]);

        assert!(
            rms_ducked < rms_unducked * 0.4,
            "expected external sidechain ducking: unducked={} ducked={}",
            rms_unducked,
            rms_ducked
        );
    }

    #[test]
    fn rnnoise_scales_and_processes_without_nan() {
        let mut ns = noise_suppression::NoiseSuppressionNode::new(1.0, 1.0);
        // Modulated multi-harmonic signal (speech-like) across 10 RNNoise frames
        let mut l: Vec<f32> = (0..4800)
            .map(|i| {
                let t = (i as f32) / SAMPLE_RATE;
                let env = 0.5 + 0.5 * (2.0 * PI * 5.0 * t).sin();
                let sig = 0.22 * (2.0 * PI * 220.0 * t).sin()
                    + 0.16 * (2.0 * PI * 440.0 * t).sin()
                    + 0.10 * (2.0 * PI * 880.0 * t).sin()
                    + 0.06 * (2.0 * PI * 1320.0 * t).sin();
                sig * env
            })
            .collect();
        let mut r = l.clone();
        ns.process(&mut l, &mut r);
        assert!(l.iter().chain(r.iter()).all(|x| x.is_finite()));
        assert!(rms(&l[1440..]) > 0.01);
    }

    #[test]
    fn chain_sync_preserves_and_processes() {
        let mut cfg = vec![
            DspNodeConfig::new(DspNodeKind::Gain),
            DspNodeConfig::new(DspNodeKind::Gate),
        ];
        let mut chain = DspChain::from_configs(&cfg);
        cfg.push(DspNodeConfig::new(DspNodeKind::Limiter));
        chain.sync(&cfg);
        assert_eq!(chain.slots.len(), 3);
        let mut l = sine_wave(440.0, 0.4, 480);
        let mut r = l.clone();
        let mut gr = HashMap::new();
        chain.process(&mut l, &mut r, &mut gr);
        assert_eq!(gr.len(), 3);
        assert!(l.iter().all(|x| x.is_finite()));
    }

    #[test]
    fn reverb_produces_finite_stereo_tail_and_scales_with_room_size() {
        let make_impulse = || {
            let mut l = vec![0.0f32; 24000];
            let mut r = vec![0.0f32; 24000];
            l[0] = 0.8;
            r[0] = 0.8;
            (l, r)
        };

        let mut small = reverb::ReverbNode::new(0.20, 0.35, 10.0, 0.85, 120.0, 0.5);
        let (mut sl, mut sr) = make_impulse();
        small.process(&mut sl, &mut sr);

        let mut large = reverb::ReverbNode::new(0.85, 0.35, 10.0, 0.85, 120.0, 0.5);
        let (mut ll, mut lr) = make_impulse();
        large.process(&mut ll, &mut lr);

        assert!(sl.iter().chain(sr.iter()).all(|x| x.is_finite()));
        assert!(ll.iter().chain(lr.iter()).all(|x| x.is_finite()));

        let small_tail = rms(&sl[12000..]);
        let large_tail = rms(&ll[12000..]);
        assert!(large_tail > 1e-4, "expected audible reverb tail, got {}", large_tail);
        assert!(
            large_tail > small_tail * 2.0,
            "expected larger room tail ({}) > 2x small room tail ({})",
            large_tail,
            small_tail
        );
    }
}
