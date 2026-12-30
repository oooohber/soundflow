use super::{coeff_from_ms, db_to_lin, lin_to_db, Biquad, SAMPLE_RATE};

pub struct GateNode {
    threshold_db: f32,
    attack_coeff: f32,
    release_coeff: f32,
    hold_samples: usize,
    range_db: f32,
    hysteresis_db: f32,
    downward_expander: bool,
    sc_hp: Biquad,
    sc_lp: Biquad,
    env_lin: f32,
    gain_smooth: f32,
    hold_counter: usize,
    open: bool,
    last_gr_db: f32,
}

impl GateNode {
    #[allow(clippy::too_many_arguments)]
    pub fn new(
        threshold_db: f32,
        attack_ms: f32,
        hold_ms: f32,
        release_ms: f32,
        range_db: f32,
        hysteresis_db: f32,
        downward_expander: bool,
        sidechain_hp_hz: f32,
        sidechain_lp_hz: f32,
    ) -> Self {
        let mut node = Self {
            threshold_db: -38.0,
            attack_coeff: 0.9,
            release_coeff: 0.99,
            hold_samples: 0,
            range_db: -80.0,
            hysteresis_db: 2.0,
            downward_expander: false,
            sc_hp: Biquad::identity(),
            sc_lp: Biquad::identity(),
            env_lin: 0.0,
            gain_smooth: db_to_lin(range_db.clamp(-90.0, 0.0)),
            hold_counter: 0,
            open: false,
            last_gr_db: range_db.clamp(-90.0, 0.0),
        };
        node.update(
            threshold_db,
            attack_ms,
            hold_ms,
            release_ms,
            range_db,
            hysteresis_db,
            downward_expander,
            sidechain_hp_hz,
            sidechain_lp_hz,
        );
        node
    }

    #[allow(clippy::too_many_arguments)]
    pub fn update(
        &mut self,
        threshold_db: f32,
        attack_ms: f32,
        hold_ms: f32,
        release_ms: f32,
        range_db: f32,
        hysteresis_db: f32,
        downward_expander: bool,
        sidechain_hp_hz: f32,
        sidechain_lp_hz: f32,
    ) {
        self.threshold_db = threshold_db.clamp(-80.0, 0.0);
        self.attack_coeff = coeff_from_ms(attack_ms, SAMPLE_RATE);
        self.release_coeff = coeff_from_ms(release_ms, SAMPLE_RATE);
        self.hold_samples = ((hold_ms.clamp(0.0, 2000.0) * 0.001) * SAMPLE_RATE) as usize;
        self.range_db = range_db.clamp(-90.0, 0.0);
        self.hysteresis_db = hysteresis_db.clamp(0.0, 18.0);
        self.downward_expander = downward_expander;
        self.sc_hp.set_highpass(sidechain_hp_hz, 0.707, SAMPLE_RATE);
        self.sc_lp.set_lowpass(sidechain_lp_hz, 0.707, SAMPLE_RATE);
    }

    pub fn is_open(&self) -> bool {
        self.open
    }

    #[inline]
    fn step_sample(&mut self, kl: f32, kr: f32, det_atk: f32, det_rel: f32, range_lin: f32) -> f32 {
        let sc_l = self.sc_lp.process_sample_l(self.sc_hp.process_sample_l(kl));
        let sc_r = self.sc_lp.process_sample_r(self.sc_hp.process_sample_r(kr));
        let det = sc_l.abs().max(sc_r.abs());

        if det > self.env_lin {
            self.env_lin = det_atk * self.env_lin + (1.0 - det_atk) * det;
        } else {
            self.env_lin = det_rel * self.env_lin + (1.0 - det_rel) * det;
        }

        let level_db = lin_to_db(self.env_lin);
        let close_thresh = self.threshold_db - self.hysteresis_db;

        let target_gain = if self.downward_expander {
            if level_db >= self.threshold_db {
                self.open = true;
                self.hold_counter = self.hold_samples;
                1.0
            } else if self.hold_counter > 0 {
                self.hold_counter -= 1;
                self.open = true;
                1.0
            } else {
                self.open = false;
                let diff = (self.threshold_db - level_db).max(0.0);
                let att_db = (-diff * 1.5).max(self.range_db);
                db_to_lin(att_db)
            }
        } else if level_db >= self.threshold_db {
            self.open = true;
            self.hold_counter = self.hold_samples;
            1.0
        } else if self.open && level_db >= close_thresh {
            self.hold_counter = self.hold_samples;
            1.0
        } else if self.hold_counter > 0 {
            self.hold_counter -= 1;
            1.0
        } else {
            self.open = false;
            range_lin
        };

        let c = if target_gain > self.gain_smooth {
            self.attack_coeff
        } else {
            self.release_coeff
        };
        self.gain_smooth = c * self.gain_smooth + (1.0 - c) * target_gain;
        self.gain_smooth
    }

    pub fn process_with_key(
        &mut self,
        left: &mut [f32],
        right: &mut [f32],
        key_l: &[f32],
        key_r: &[f32],
    ) -> f32 {
        let range_lin = db_to_lin(self.range_db);
        let det_atk = coeff_from_ms(2.0, SAMPLE_RATE);
        let det_rel = coeff_from_ms(40.0, SAMPLE_RATE);
        let mut min_gain = 1.0f32;

        for ((l, r), (&kl, &kr)) in left
            .iter_mut()
            .zip(right.iter_mut())
            .zip(key_l.iter().zip(key_r.iter()))
        {
            let g = self.step_sample(kl, kr, det_atk, det_rel, range_lin);
            min_gain = min_gain.min(g);
            *l *= g;
            *r *= g;
        }

        self.last_gr_db = lin_to_db(min_gain).clamp(-90.0, 0.0);
        self.last_gr_db
    }

    pub fn process(&mut self, left: &mut [f32], right: &mut [f32]) -> f32 {
        let range_lin = db_to_lin(self.range_db);
        let det_atk = coeff_from_ms(2.0, SAMPLE_RATE);
        let det_rel = coeff_from_ms(40.0, SAMPLE_RATE);
        let mut min_gain = 1.0f32;

        for (l, r) in left.iter_mut().zip(right.iter_mut()) {
            let g = self.step_sample(*l, *r, det_atk, det_rel, range_lin);
            min_gain = min_gain.min(g);
            *l *= g;
            *r *= g;
        }

        self.last_gr_db = lin_to_db(min_gain).clamp(-90.0, 0.0);
        self.last_gr_db
    }
}
