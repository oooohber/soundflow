use super::{coeff_from_ms, db_to_lin, lin_to_db, SAMPLE_RATE};

pub struct LimiterNode {
    ceiling_lin: f32,
    release_coeff: f32,
    env_gain: f32,
}

impl LimiterNode {
    pub fn new(ceiling_db: f32, release_ms: f32) -> Self {
        let mut node = Self {
            ceiling_lin: db_to_lin(-1.0),
            release_coeff: coeff_from_ms(60.0, SAMPLE_RATE),
            env_gain: 1.0,
        };
        node.update(ceiling_db, release_ms);
        node
    }

    pub fn update(&mut self, ceiling_db: f32, release_ms: f32) {
        self.ceiling_lin = db_to_lin(ceiling_db.clamp(-18.0, 0.0));
        self.release_coeff = coeff_from_ms(release_ms.clamp(5.0, 500.0), SAMPLE_RATE);
    }

    pub fn process(&mut self, left: &mut [f32], right: &mut [f32]) -> f32 {
        let mut min_gain = 1.0f32;
        for (l, r) in left.iter_mut().zip(right.iter_mut()) {
            let peak = l.abs().max(r.abs());
            let desired_gain = if peak > self.ceiling_lin && peak > 1e-6 {
                self.ceiling_lin / peak
            } else {
                1.0
            };

            if desired_gain < self.env_gain {
                // Instant attack for brickwall protection
                self.env_gain = desired_gain;
            } else {
                self.env_gain =
                    self.release_coeff * self.env_gain + (1.0 - self.release_coeff) * desired_gain;
            }

            min_gain = min_gain.min(self.env_gain);
            *l = (*l * self.env_gain).clamp(-self.ceiling_lin, self.ceiling_lin);
            *r = (*r * self.env_gain).clamp(-self.ceiling_lin, self.ceiling_lin);
        }
        lin_to_db(min_gain).clamp(-36.0, 0.0)
    }
}
