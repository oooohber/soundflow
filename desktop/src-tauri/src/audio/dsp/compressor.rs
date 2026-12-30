use super::{coeff_from_ms, db_to_lin, lin_to_db, Biquad, SAMPLE_RATE};

pub struct CompressorNode {
    threshold_db: f32,
    ratio: f32,
    attack_coeff: f32,
    release_coeff: f32,
    knee_db: f32,
    makeup_lin: f32,
    sc_hp: Biquad,
    sc_lp: Biquad,
    env_db: f32,
}

impl CompressorNode {
    #[allow(clippy::too_many_arguments)]
    pub fn new(
        threshold_db: f32,
        ratio: f32,
        attack_ms: f32,
        release_ms: f32,
        knee_db: f32,
        makeup_db: f32,
        auto_makeup: bool,
        sidechain_hp_hz: f32,
        sidechain_lp_hz: f32,
    ) -> Self {
        let mut node = Self {
            threshold_db: -20.0,
            ratio: 3.5,
            attack_coeff: 0.9,
            release_coeff: 0.99,
            knee_db: 6.0,
            makeup_lin: 1.0,
            sc_hp: Biquad::identity(),
            sc_lp: Biquad::identity(),
            env_db: 0.0,
        };
        node.update(
            threshold_db,
            ratio,
            attack_ms,
            release_ms,
            knee_db,
            makeup_db,
            auto_makeup,
            sidechain_hp_hz,
            sidechain_lp_hz,
        );
        node
    }

    #[allow(clippy::too_many_arguments)]
    pub fn update(
        &mut self,
        threshold_db: f32,
        ratio: f32,
        attack_ms: f32,
        release_ms: f32,
        knee_db: f32,
        makeup_db: f32,
        auto_makeup: bool,
        sidechain_hp_hz: f32,
        sidechain_lp_hz: f32,
    ) {
        self.threshold_db = threshold_db.clamp(-60.0, 0.0);
        self.ratio = ratio.clamp(1.0, 20.0);
        self.attack_coeff = coeff_from_ms(attack_ms, SAMPLE_RATE);
        self.release_coeff = coeff_from_ms(release_ms, SAMPLE_RATE);
        self.knee_db = knee_db.clamp(0.0, 24.0);
        let auto_db = if auto_makeup {
            (-self.threshold_db * (1.0 - 1.0 / self.ratio) * 0.4).clamp(0.0, 18.0)
        } else {
            0.0
        };
        self.makeup_lin = db_to_lin((makeup_db.clamp(-12.0, 24.0) + auto_db).clamp(-12.0, 24.0));
        self.sc_hp.set_highpass(sidechain_hp_hz.clamp(20.0, 2000.0), 0.707, SAMPLE_RATE);
        self.sc_lp.set_lowpass(sidechain_lp_hz.clamp(1000.0, 20000.0), 0.707, SAMPLE_RATE);
    }

    pub fn process_with_key(
        &mut self,
        left: &mut [f32],
        right: &mut [f32],
        key_l: &[f32],
        key_r: &[f32],
    ) -> f32 {
        let mut max_gr_db = 0.0f32;
        let half_knee = self.knee_db * 0.5;
        let slope = 1.0 - 1.0 / self.ratio;

        for ((l, r), (&kl, &kr)) in left
            .iter_mut()
            .zip(right.iter_mut())
            .zip(key_l.iter().zip(key_r.iter()))
        {
            let sc_l = self.sc_lp.process_sample_l(self.sc_hp.process_sample_l(kl));
            let sc_r = self.sc_lp.process_sample_r(self.sc_hp.process_sample_r(kr));
            let det_db = lin_to_db(sc_l.abs().max(sc_r.abs())).max(-90.0);

            let over_db = det_db - self.threshold_db;
            let target_gr_db = if self.knee_db > 0.01 && over_db.abs() < half_knee {
                let x = over_db + half_knee;
                -slope * (x * x) / (2.0 * self.knee_db)
            } else if over_db > 0.0 {
                -slope * over_db
            } else {
                0.0
            };

            let coeff = if target_gr_db < self.env_db {
                self.attack_coeff
            } else {
                self.release_coeff
            };
            self.env_db = coeff * self.env_db + (1.0 - coeff) * target_gr_db;
            max_gr_db = max_gr_db.min(self.env_db);

            let gain = db_to_lin(self.env_db) * self.makeup_lin;
            *l *= gain;
            *r *= gain;
        }

        max_gr_db
    }

    pub fn process(&mut self, left: &mut [f32], right: &mut [f32]) -> f32 {
        let mut max_gr_db = 0.0f32;
        let half_knee = self.knee_db * 0.5;
        let slope = 1.0 - 1.0 / self.ratio;

        for (l, r) in left.iter_mut().zip(right.iter_mut()) {
            let sc_l = self.sc_lp.process_sample_l(self.sc_hp.process_sample_l(*l));
            let sc_r = self.sc_lp.process_sample_r(self.sc_hp.process_sample_r(*r));
            let det_db = lin_to_db(sc_l.abs().max(sc_r.abs())).max(-90.0);

            let over_db = det_db - self.threshold_db;
            let target_gr_db = if self.knee_db > 0.01 && over_db.abs() < half_knee {
                let x = over_db + half_knee;
                -slope * (x * x) / (2.0 * self.knee_db)
            } else if over_db > 0.0 {
                -slope * over_db
            } else {
                0.0
            };

            let coeff = if target_gr_db < self.env_db {
                self.attack_coeff
            } else {
                self.release_coeff
            };
            self.env_db = coeff * self.env_db + (1.0 - coeff) * target_gr_db;
            max_gr_db = max_gr_db.min(self.env_db);

            let gain = db_to_lin(self.env_db) * self.makeup_lin;
            *l *= gain;
            *r *= gain;
        }

        max_gr_db
    }
}
