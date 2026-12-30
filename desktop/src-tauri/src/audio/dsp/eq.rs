use super::{Biquad, SpectrumAnalyzer, SAMPLE_RATE};
use crate::state::{EqBand, EqFilterType};

pub struct EqNode {
    hpf_enabled: bool,
    hpf: Biquad,
    bands: Vec<(bool, Biquad)>,
    pre_analyzer: SpectrumAnalyzer,
    post_analyzer: SpectrumAnalyzer,
}

impl EqNode {
    pub fn new(hpf_enabled: bool, hpf_hz: f32, band_cfgs: &[EqBand]) -> Self {
        let mut node = Self {
            hpf_enabled,
            hpf: Biquad::identity(),
            bands: Vec::new(),
            pre_analyzer: SpectrumAnalyzer::new(),
            post_analyzer: SpectrumAnalyzer::new(),
        };
        node.update(hpf_enabled, hpf_hz, band_cfgs);
        node
    }

    pub fn update(&mut self, hpf_enabled: bool, hpf_hz: f32, band_cfgs: &[EqBand]) {
        self.hpf_enabled = hpf_enabled;
        self.hpf.set_highpass(hpf_hz.clamp(20.0, 500.0), 0.707, SAMPLE_RATE);
        let len = band_cfgs.len();
        if self.bands.len() != len {
            self.bands = vec![(true, Biquad::identity()); len];
        }
        for (idx, cfg) in band_cfgs.iter().enumerate() {
            let mut bq = self.bands[idx].1;
            match cfg.filter_type {
                EqFilterType::Peak => bq.set_peaking(cfg.freq_hz, cfg.gain_db, cfg.q, SAMPLE_RATE),
                EqFilterType::LowShelf => bq.set_low_shelf(cfg.freq_hz, cfg.gain_db, cfg.q, SAMPLE_RATE),
                EqFilterType::HighShelf => bq.set_high_shelf(cfg.freq_hz, cfg.gain_db, cfg.q, SAMPLE_RATE),
                EqFilterType::HighPass => bq.set_highpass(cfg.freq_hz, cfg.q, SAMPLE_RATE),
                EqFilterType::LowPass => bq.set_lowpass(cfg.freq_hz, cfg.q, SAMPLE_RATE),
                EqFilterType::Notch => bq.set_notch(cfg.freq_hz, cfg.q, SAMPLE_RATE),
                EqFilterType::BandPass => bq.set_bandpass(cfg.freq_hz, cfg.q, SAMPLE_RATE),
                EqFilterType::AllPass => bq.set_allpass(cfg.freq_hz, cfg.q, SAMPLE_RATE),
            }
            self.bands[idx] = (cfg.enabled, bq);
        }
    }

    pub fn process(&mut self, left: &mut [f32], right: &mut [f32]) {
        self.pre_analyzer.push_stereo(left, right);
        if self.hpf_enabled {
            self.hpf.process_stereo(left, right);
        }
        for (enabled, bq) in &mut self.bands {
            if *enabled {
                bq.process_stereo(left, right);
            }
        }
        self.post_analyzer.push_stereo(left, right);
    }

    pub fn latest_spectra(&self) -> (&[f32], &[f32]) {
        (self.pre_analyzer.bins(), self.post_analyzer.bins())
    }
}
