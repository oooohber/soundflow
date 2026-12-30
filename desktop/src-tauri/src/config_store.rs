use crate::state::{prune_orphaned_references, MixerConfig};
use std::fs;
use std::path::PathBuf;

pub fn config_path() -> PathBuf {
    let base = dirs::config_dir().unwrap_or_else(|| PathBuf::from("."));
    base.join("SoundFlow").join("config.json")
}

pub fn load_config() -> MixerConfig {
    let path = config_path();
    if let Ok(raw) = fs::read_to_string(&path) {
        let clean = raw.trim_start_matches('\u{feff}');
        if let Ok(mut cfg) = serde_json::from_str::<MixerConfig>(clean) {
            let mut dirty = prune_orphaned_references(&mut cfg);
            // Existing setups created before onboarding existed skip the wizard automatically
            if !clean.contains("\"onboarding_completed\"")
                && cfg.hw_outputs.first().and_then(|h| h.device_id.as_ref()).is_some()
            {
                cfg.onboarding_completed = true;
                dirty = true;
            }
            if dirty {
                save_config(&cfg);
            }
            return cfg;
        }
    }
    let def = MixerConfig::default();
    save_config(&def);
    def
}

pub fn save_config(cfg: &MixerConfig) {
    let path = config_path();
    if let Some(parent) = path.parent() {
        let _ = fs::create_dir_all(parent);
    }
    if let Ok(json) = serde_json::to_string_pretty(cfg) {
        let _ = fs::write(path, json);
    }
}
