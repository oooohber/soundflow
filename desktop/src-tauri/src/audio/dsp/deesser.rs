use super::{coeff_from_ms, db_to_lin, lin_to_db, Biquad, SAMPLE_RATE};

pub struct DeEsserNode {
    sc_bp: Biquad,
    threshold_db: f32,
    range_db: f32,
    env_db: f32,
    attack_coeff: f32,
    release_coeff: f32,
}

impl DeEsserNode {
    pub fn new(freq_hz: f32, threshold_db: f32, range_db: f32) -> Self {
        let mut node = Self {
            sc_bp: Biquad::identity(),
            threshold_db: -24.0,
            range_db: -12.0,
            env_db: 0.0,
            attack_coeff: coeff_from_ms(1.5, SAMPLE_RATE),
            release_coeff: coeff_from_ms(45.0, SAMPLE_RATE),
        };
        node.update(freq_hz, threshold_db, range_db);
        node
    }

    pub fn update(&mut self, freq_hz: f32, threshold_db: f32, range_db: f32) {
        self.sc_bp.set_bandpass(freq_hz.clamp(2500.0, 12000.0), 1.8, SAMPLE_RATE);
        self.threshold_db = threshold_db.clamp(-50.0, 0.0);
        self.range_db = range_db.clamp(-24.0, 0.0);
    }

    pub fn process(&mut self, left: &mut [f32], right: &mut [f32]) -> f32 {
        let mut max_gr = 0.0f32;
        for (l, r) in left.iter_mut().zip(right.iter_mut()) {
            let sl = self.sc_bp.process_sample_l(*l);
            let sr = self.sc_bp.process_sample_r(*r);
            let det_db = lin_to_db(sl.abs().max(sr.abs()));
            let target_gr = if det_db > self.threshold_db {
                (-(det_db - self.threshold_db) * 0.75).max(self.range_db)
            } else {
                0.0
            };

            let c = if target_gr < self.env_db {
                self.attack_coeff
            } else {
                self.release_coeff
            };
            self.env_db = c * self.env_db + (1.0 - c) * target_gr;
            max_gr = max_gr.min(self.env_db);

            let g = db_to_lin(self.env_db);
            *l *= g;
            *r *= g;
        }
        max_gr
    }
}
