use super::{Biquad, SAMPLE_RATE};

const COMB_TUNING_L: [usize; 8] = [1215, 1293, 1390, 1476, 1548, 1624, 1696, 1760];
const COMB_OFFSET_R: usize = 25;
const ALLPASS_TUNING_L: [usize; 4] = [605, 480, 371, 245];
const ALLPASS_OFFSET_R: usize = 25;
const MAX_PRE_DELAY_SAMPLES: usize = 4800; // 100 ms at 48 kHz

#[inline]
fn flush_denormal(x: f32) -> f32 {
    if x.abs() < 1e-20 || !x.is_finite() {
        0.0
    } else {
        x
    }
}

struct Comb {
    buffer: Vec<f32>,
    idx: usize,
    filterstore: f32,
}

impl Comb {
    fn new(size: usize) -> Self {
        Self {
            buffer: vec![0.0; size.max(1)],
            idx: 0,
            filterstore: 0.0,
        }
    }

    #[inline]
    fn process(&mut self, input: f32, feedback: f32, damp1: f32, damp2: f32) -> f32 {
        let output = self.buffer[self.idx];
        self.filterstore = flush_denormal(output * damp2 + self.filterstore * damp1);
        self.buffer[self.idx] = flush_denormal(input + self.filterstore * feedback);
        self.idx += 1;
        if self.idx >= self.buffer.len() {
            self.idx = 0;
        }
        output
    }
}

struct Allpass {
    buffer: Vec<f32>,
    idx: usize,
}

impl Allpass {
    fn new(size: usize) -> Self {
        Self {
            buffer: vec![0.0; size.max(1)],
            idx: 0,
        }
    }

    #[inline]
    fn process(&mut self, input: f32) -> f32 {
        let bufout = self.buffer[self.idx];
        let output = -input + bufout;
        self.buffer[self.idx] = flush_denormal(input + bufout * 0.5);
        self.idx += 1;
        if self.idx >= self.buffer.len() {
            self.idx = 0;
        }
        output
    }
}

pub struct ReverbNode {
    room_size: f32,
    damping: f32,
    pre_delay_ms: f32,
    width: f32,
    low_cut_hz: f32,
    mix: f32,

    comb_l: [Comb; 8],
    comb_r: [Comb; 8],
    allpass_l: [Allpass; 4],
    allpass_r: [Allpass; 4],

    pre_buf_l: Vec<f32>,
    pre_buf_r: Vec<f32>,
    pre_write_idx: usize,
    wet_hpf: Biquad,
}

impl ReverbNode {
    pub fn new(
        room_size: f32,
        damping: f32,
        pre_delay_ms: f32,
        width: f32,
        low_cut_hz: f32,
        mix: f32,
    ) -> Self {
        let comb_l = std::array::from_fn(|i| Comb::new(COMB_TUNING_L[i]));
        let comb_r = std::array::from_fn(|i| Comb::new(COMB_TUNING_L[i] + COMB_OFFSET_R));
        let allpass_l = std::array::from_fn(|i| Allpass::new(ALLPASS_TUNING_L[i]));
        let allpass_r = std::array::from_fn(|i| Allpass::new(ALLPASS_TUNING_L[i] + ALLPASS_OFFSET_R));

        let mut node = Self {
            room_size: 0.45,
            damping: 0.40,
            pre_delay_ms: 15.0,
            width: 0.85,
            low_cut_hz: 120.0,
            mix: 0.25,
            comb_l,
            comb_r,
            allpass_l,
            allpass_r,
            pre_buf_l: vec![0.0; MAX_PRE_DELAY_SAMPLES + 1],
            pre_buf_r: vec![0.0; MAX_PRE_DELAY_SAMPLES + 1],
            pre_write_idx: 0,
            wet_hpf: Biquad::identity(),
        };
        node.update(room_size, damping, pre_delay_ms, width, low_cut_hz, mix);
        node
    }

    pub fn update(
        &mut self,
        room_size: f32,
        damping: f32,
        pre_delay_ms: f32,
        width: f32,
        low_cut_hz: f32,
        mix: f32,
    ) {
        self.room_size = room_size.clamp(0.05, 1.0);
        self.damping = damping.clamp(0.0, 1.0);
        self.pre_delay_ms = pre_delay_ms.clamp(0.0, 100.0);
        self.width = width.clamp(0.0, 1.0);
        self.low_cut_hz = low_cut_hz.clamp(20.0, 600.0);
        self.mix = mix.clamp(0.0, 1.0);
        self.wet_hpf.set_highpass(self.low_cut_hz, 0.707, SAMPLE_RATE);
    }

    pub fn process(&mut self, left: &mut [f32], right: &mut [f32]) {
        let feedback = 0.50 + self.room_size * 0.46; // 0.523..=0.96 (always stable)
        let damp1 = self.damping * 0.65;
        let damp2 = 1.0 - damp1;
        let wet1 = 0.5 * (1.0 + self.width);
        let wet2 = 0.5 * (1.0 - self.width);
        let mix = self.mix;
        let dry_gain = 1.0 - mix * 0.55;
        let wet_gain = mix * 0.85;
        let delay_samples = ((self.pre_delay_ms * 0.001 * SAMPLE_RATE) as usize)
            .min(MAX_PRE_DELAY_SAMPLES);
        let buf_len = self.pre_buf_l.len();

        for i in 0..left.len().min(right.len()) {
            let dry_l = left[i];
            let dry_r = right[i];

            self.pre_buf_l[self.pre_write_idx] = dry_l;
            self.pre_buf_r[self.pre_write_idx] = dry_r;
            let read_idx = (self.pre_write_idx + buf_len - delay_samples) % buf_len;
            let pre_l = self.pre_buf_l[read_idx];
            let pre_r = self.pre_buf_r[read_idx];
            self.pre_write_idx += 1;
            if self.pre_write_idx >= buf_len {
                self.pre_write_idx = 0;
            }

            let mono_in = (pre_l + pre_r) * 0.015;
            let mut out_l = 0.0f32;
            let mut out_r = 0.0f32;

            for c in &mut self.comb_l {
                out_l += c.process(mono_in, feedback, damp1, damp2);
            }
            for c in &mut self.comb_r {
                out_r += c.process(mono_in, feedback, damp1, damp2);
            }

            for ap in &mut self.allpass_l {
                out_l = ap.process(out_l);
            }
            for ap in &mut self.allpass_r {
                out_r = ap.process(out_r);
            }

            // High-pass the wet reverb tail so low-end stays clean
            let hp_l = self.wet_hpf.process_sample_l(out_l);
            let hp_r = self.wet_hpf.process_sample_r(out_r);
            let wet_l = (hp_l * wet1 + hp_r * wet2) * 3.0;
            let wet_r = (hp_r * wet1 + hp_l * wet2) * 3.0;

            let final_l = dry_l * dry_gain + wet_l * wet_gain;
            let final_r = dry_r * dry_gain + wet_r * wet_gain;
            left[i] = final_l.clamp(-4.0, 4.0);
            right[i] = final_r.clamp(-4.0, 4.0);
        }
    }
}
