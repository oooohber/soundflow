use super::{db_to_lin, Biquad, SAMPLE_RATE};
use crate::state::SaturatorType;

pub struct SaturatorNode {
    drive_lin: f32,
    warmth: f32,
    tone: Biquad,
    mix: f32,
    output_lin: f32,
    sat_type: SaturatorType,
    bias: f32,
    oversampling: bool,
    prev_l: f32,
    prev_r: f32,
}

impl SaturatorNode {
    #[allow(clippy::too_many_arguments)]
    pub fn new(
        drive_db: f32,
        warmth: f32,
        tone_hz: f32,
        mix: f32,
        output_db: f32,
        sat_type: SaturatorType,
        bias: f32,
        oversampling: bool,
    ) -> Self {
        let mut node = Self {
            drive_lin: 1.0,
            warmth: 0.35,
            tone: Biquad::identity(),
            mix: 0.5,
            output_lin: 1.0,
            sat_type,
            bias: 0.0,
            oversampling: false,
            prev_l: 0.0,
            prev_r: 0.0,
        };
        node.update(drive_db, warmth, tone_hz, mix, output_db, sat_type, bias, oversampling);
        node
    }

    #[allow(clippy::too_many_arguments)]
    pub fn update(
        &mut self,
        drive_db: f32,
        warmth: f32,
        tone_hz: f32,
        mix: f32,
        output_db: f32,
        sat_type: SaturatorType,
        bias: f32,
        oversampling: bool,
    ) {
        self.drive_lin = db_to_lin(drive_db.clamp(0.0, 24.0));
        self.warmth = warmth.clamp(0.0, 1.0);
        self.tone.set_lowpass(tone_hz.clamp(2000.0, 20000.0), 0.707, SAMPLE_RATE);
        self.mix = mix.clamp(0.0, 1.0);
        self.output_lin = db_to_lin(output_db.clamp(-18.0, 12.0));
        self.sat_type = sat_type;
        self.bias = bias.clamp(-1.0, 1.0);
        self.oversampling = oversampling;
    }

    #[inline]
    fn shape(&self, x: f32) -> f32 {
        let b = self.bias * 0.45 + self.warmth * 0.12;
        let d = self.drive_lin;
        let norm = d.sqrt().max(1.0);
        let u = x * d + b;
        match self.sat_type {
            SaturatorType::Tape => {
                // Soft warm tape saturation with gentle cubic compression
                let y = u / (1.0 + u.abs() * 0.55);
                let dc = b / (1.0 + b.abs() * 0.55);
                (y - dc) / norm
            }
            SaturatorType::Tube => {
                // Asymmetric even-harmonic tube curve
                let asym = if u >= 0.0 {
                    (u * 0.95).tanh()
                } else {
                    (u * 1.15).tanh() * 0.92
                };
                let dc = if b >= 0.0 {
                    (b * 0.95).tanh()
                } else {
                    (b * 1.15).tanh() * 0.92
                };
                (asym - dc) / norm
            }
            SaturatorType::Transistor => {
                // Tight crisp odd-harmonic tanh knee
                ((u * 1.35).tanh() - (b * 1.35).tanh()) / norm
            }
            SaturatorType::HardClip => {
                let y = u.clamp(-0.85, 0.85);
                let dc = b.clamp(-0.85, 0.85);
                (y - dc) / norm
            }
        }
    }

    pub fn process(&mut self, left: &mut [f32], right: &mut [f32]) {
        for (l, r) in left.iter_mut().zip(right.iter_mut()) {
            let dry_l = *l;
            let dry_r = *r;
            let shaped_l = if self.oversampling {
                let mid = (self.prev_l + dry_l) * 0.5;
                self.prev_l = dry_l;
                (self.shape(mid) + self.shape(dry_l)) * 0.5
            } else {
                self.shape(dry_l)
            };
            let shaped_r = if self.oversampling {
                let mid = (self.prev_r + dry_r) * 0.5;
                self.prev_r = dry_r;
                (self.shape(mid) + self.shape(dry_r)) * 0.5
            } else {
                self.shape(dry_r)
            };

            let wet_l = self.tone.process_sample_l(shaped_l) * self.output_lin;
            let wet_r = self.tone.process_sample_r(shaped_r) * self.output_lin;
            *l = dry_l * (1.0 - self.mix) + wet_l * self.mix;
            *r = dry_r * (1.0 - self.mix) + wet_r * self.mix;
        }
    }
}
