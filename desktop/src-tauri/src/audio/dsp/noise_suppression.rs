use nnnoiseless::DenoiseState;

const FRAME_SIZE: usize = DenoiseState::FRAME_SIZE; // 480 samples at 48 kHz

pub struct NoiseSuppressionNode {
    state_l: Box<DenoiseState<'static>>,
    state_r: Box<DenoiseState<'static>>,
    in_buf_l: [f32; FRAME_SIZE],
    in_buf_r: [f32; FRAME_SIZE],
    out_buf_l: [f32; FRAME_SIZE],
    out_buf_r: [f32; FRAME_SIZE],
    pos: usize,
    strength: f32,
    mix: f32,
}

impl NoiseSuppressionNode {
    pub fn new(strength: f32, mix: f32) -> Self {
        Self {
            state_l: DenoiseState::new(),
            state_r: DenoiseState::new(),
            in_buf_l: [0.0; FRAME_SIZE],
            in_buf_r: [0.0; FRAME_SIZE],
            out_buf_l: [0.0; FRAME_SIZE],
            out_buf_r: [0.0; FRAME_SIZE],
            pos: 0,
            strength: strength.clamp(0.0, 1.0),
            mix: mix.clamp(0.0, 1.0),
        }
    }

    pub fn update(&mut self, strength: f32, mix: f32) {
        self.strength = strength.clamp(0.0, 1.0);
        self.mix = mix.clamp(0.0, 1.0);
    }

    pub fn process(&mut self, left: &mut [f32], right: &mut [f32]) {
        let blend = (self.strength * self.mix).clamp(0.0, 1.0);
        if blend <= 0.001 {
            return;
        }

        for (l, r) in left.iter_mut().zip(right.iter_mut()) {
            let dry_l = *l;
            let dry_r = *r;
            // nnnoiseless expects 16-bit PCM scale [-32768.0, 32767.0]
            self.in_buf_l[self.pos] = dry_l * 32768.0;
            self.in_buf_r[self.pos] = dry_r * 32768.0;

            let wet_l = self.out_buf_l[self.pos] / 32768.0;
            let wet_r = self.out_buf_r[self.pos] / 32768.0;

            *l = dry_l * (1.0 - blend) + wet_l * blend;
            *r = dry_r * (1.0 - blend) + wet_r * blend;

            self.pos += 1;
            if self.pos >= FRAME_SIZE {
                let mut tmp_out_l = [0.0f32; FRAME_SIZE];
                let mut tmp_out_r = [0.0f32; FRAME_SIZE];
                self.state_l.process_frame(&mut tmp_out_l, &self.in_buf_l);
                self.state_r.process_frame(&mut tmp_out_r, &self.in_buf_r);
                self.out_buf_l = tmp_out_l;
                self.out_buf_r = tmp_out_r;
                self.pos = 0;
            }
        }
    }
}
