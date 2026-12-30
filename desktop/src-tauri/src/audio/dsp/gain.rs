use super::db_to_lin;

pub struct GainNode {
    gain_lin: f32,
    pan: f32,
    mono: bool,
}

impl GainNode {
    pub fn new(gain_db: f32, pan: f32, mono: bool) -> Self {
        Self {
            gain_lin: db_to_lin(gain_db.clamp(-24.0, 24.0)),
            pan: pan.clamp(-1.0, 1.0),
            mono,
        }
    }

    pub fn update(&mut self, gain_db: f32, pan: f32, mono: bool) {
        self.gain_lin = db_to_lin(gain_db.clamp(-24.0, 24.0));
        self.pan = pan.clamp(-1.0, 1.0);
        self.mono = mono;
    }

    pub fn process(&mut self, left: &mut [f32], right: &mut [f32]) {
        let pan_l = if self.pan > 0.0 { 1.0 - self.pan } else { 1.0 };
        let pan_r = if self.pan < 0.0 { 1.0 + self.pan } else { 1.0 };
        let g = self.gain_lin;

        for (l, r) in left.iter_mut().zip(right.iter_mut()) {
            let (sl, sr) = if self.mono {
                let m = (*l + *r) * 0.5;
                (m, m)
            } else {
                (*l, *r)
            };
            *l = sl * g * pan_l;
            *r = sr * g * pan_r;
        }
    }
}
