use super::dsp::db_to_lin;
use crate::state::SfxClip;
use parking_lot::{Mutex, RwLock};
use std::collections::HashMap;
use std::io::Cursor;
use std::path::{Path, PathBuf};
use std::sync::Arc;
use symphonia::core::audio::SampleBuffer;
use symphonia::core::codecs::{DecoderOptions, CODEC_TYPE_NULL};
use symphonia::core::errors::Error as SymphoniaError;
use symphonia::core::formats::FormatOptions;
use symphonia::core::io::MediaSourceStream;
use symphonia::core::meta::MetadataOptions;
use symphonia::core::probe::Hint;
use uuid::Uuid;

pub const SFX_SAMPLE_RATE: u32 = 48_000;
pub const MAX_SFX_FILE_BYTES: usize = 25 * 1024 * 1024;
pub const MAX_POLYPHONY: usize = 32;
pub const ALLOWED_SFX_EXTENSIONS: &[&str] = &["mp3", "wav", "ogg", "flac", "m4a", "aac"];

#[derive(Debug, Clone)]
pub struct DecodedSfx {
    pub left: Vec<f32>,
    pub right: Vec<f32>,
    pub duration_ms: u64,
}

struct ActiveVoice {
    clip_id: String,
    audio: Arc<DecodedSfx>,
    cursor: usize,
    gain: f32,
}

pub struct SoundboardPlayer {
    cache: RwLock<HashMap<String, Arc<DecodedSfx>>>,
    active_voices: Mutex<Vec<ActiveVoice>>,
}

impl Default for SoundboardPlayer {
    fn default() -> Self {
        Self::new()
    }
}

pub fn sfx_storage_dir() -> PathBuf {
    dirs::config_dir()
        .unwrap_or_else(|| PathBuf::from("."))
        .join("SoundFlow")
        .join("sfx")
}

pub fn generate_clip_id() -> String {
    format!("sfx-{}", &Uuid::new_v4().simple().to_string()[..8])
}

pub fn validate_sfx_filename(file_name: &str) -> Result<String, String> {
    if file_name.contains('\0') {
        return Err("Invalid file name".to_string());
    }
    let trimmed = file_name.trim();
    if trimmed.is_empty() {
        return Err("File name cannot be empty".to_string());
    }
    if trimmed.contains("..") || trimmed.contains('/') || trimmed.contains('\\') {
        return Err("File name cannot contain path separators or traversal".to_string());
    }
    let ext = Path::new(trimmed)
        .extension()
        .and_then(|e| e.to_str())
        .map(|e| e.to_ascii_lowercase())
        .ok_or_else(|| "File must have an audio extension".to_string())?;
    if !ALLOWED_SFX_EXTENSIONS.contains(&ext.as_str()) {
        return Err(format!("Unsupported SFX audio extension: .{}", ext));
    }
    Ok(ext)
}

#[inline]
fn sanitize_sample(s: f32) -> f32 {
    if s.is_finite() {
        s
    } else {
        0.0
    }
}

fn linear_resample(src: &[f32], src_rate: u32, dst_rate: u32) -> Vec<f32> {
    if src.is_empty() || src_rate == 0 || src_rate == dst_rate {
        return src.to_vec();
    }
    let ratio = src_rate as f64 / dst_rate as f64;
    let out_len = ((src.len() as f64) * (dst_rate as f64) / (src_rate as f64))
        .round()
        .max(1.0) as usize;
    let mut out = Vec::with_capacity(out_len);
    let last_idx = src.len() - 1;
    for i in 0..out_len {
        let pos = i as f64 * ratio;
        let idx = (pos as usize).min(last_idx);
        let next_idx = (idx + 1).min(last_idx);
        let frac = (pos - idx as f64).clamp(0.0, 1.0) as f32;
        let a = sanitize_sample(src[idx]);
        let b = sanitize_sample(src[next_idx]);
        out.push(a + (b - a) * frac);
    }
    out
}

pub fn decode_audio_bytes(bytes: &[u8], ext_hint: &str) -> Result<DecodedSfx, String> {
    if bytes.is_empty() {
        return Err("Audio file is empty".to_string());
    }
    if bytes.len() > MAX_SFX_FILE_BYTES {
        return Err(format!(
            "Audio file exceeds maximum size of {} MB",
            MAX_SFX_FILE_BYTES / (1024 * 1024)
        ));
    }

    let mut hint = Hint::new();
    let clean_ext = ext_hint.trim().trim_start_matches('.').to_ascii_lowercase();
    if !clean_ext.is_empty() {
        if !ALLOWED_SFX_EXTENSIONS.contains(&clean_ext.as_str()) {
            return Err(format!("Unsupported SFX audio extension: .{}", clean_ext));
        }
        hint.with_extension(&clean_ext);
    }

    let mss = MediaSourceStream::new(Box::new(Cursor::new(bytes.to_vec())), Default::default());
    let probed = symphonia::default::get_probe()
        .format(
            &hint,
            mss,
            &FormatOptions::default(),
            &MetadataOptions::default(),
        )
        .map_err(|e| format!("Failed to probe audio format: {}", e))?;

    let mut format = probed.format;
    let track = format
        .default_track()
        .filter(|t| t.codec_params.codec != CODEC_TYPE_NULL)
        .or_else(|| {
            format
                .tracks()
                .iter()
                .find(|t| t.codec_params.codec != CODEC_TYPE_NULL)
        })
        .ok_or_else(|| "No decodable audio track found".to_string())?;

    let track_id = track.id;
    let mut source_rate = track.codec_params.sample_rate;
    let mut decoder = symphonia::default::get_codecs()
        .make(&track.codec_params, &DecoderOptions::default())
        .map_err(|e| format!("Failed to create audio decoder: {}", e))?;

    let mut raw_l = Vec::<f32>::new();
    let mut raw_r = Vec::<f32>::new();
    let mut sample_buf: Option<SampleBuffer<f32>> = None;

    loop {
        let packet = match format.next_packet() {
            Ok(p) => p,
            Err(SymphoniaError::IoError(ref e))
                if e.kind() == std::io::ErrorKind::UnexpectedEof =>
            {
                break;
            }
            Err(SymphoniaError::ResetRequired) => {
                decoder.reset();
                continue;
            }
            Err(SymphoniaError::DecodeError(_)) => continue,
            Err(e) => {
                if raw_l.is_empty() {
                    return Err(format!("Audio read error: {}", e));
                }
                break;
            }
        };

        if packet.track_id() != track_id {
            continue;
        }

        let decoded = match decoder.decode(&packet) {
            Ok(d) => d,
            Err(SymphoniaError::DecodeError(_)) => continue,
            Err(SymphoniaError::IoError(ref e))
                if e.kind() == std::io::ErrorKind::UnexpectedEof =>
            {
                break;
            }
            Err(SymphoniaError::ResetRequired) => {
                decoder.reset();
                continue;
            }
            Err(e) => {
                if raw_l.is_empty() {
                    return Err(format!("Audio decode error: {}", e));
                }
                break;
            }
        };

        let spec = *decoded.spec();
        let channels = spec.channels.count();
        if channels == 0 {
            continue;
        }
        if source_rate.is_none() || raw_l.is_empty() {
            source_rate = Some(spec.rate);
        }

        let cap = decoded.capacity() as u64;
        let need_new_buf = match sample_buf.as_ref() {
            None => true,
            Some(buf) => buf.capacity() < decoded.frames() * channels,
        };
        if need_new_buf {
            sample_buf = Some(SampleBuffer::<f32>::new(cap, spec));
        }

        if let Some(buf) = sample_buf.as_mut() {
            buf.copy_interleaved_ref(decoded);
            let samples = buf.samples();
            let frames = samples.len() / channels;
            raw_l.reserve(frames);
            raw_r.reserve(frames);
            if channels == 1 {
                for &s in samples {
                    let clean = sanitize_sample(s);
                    raw_l.push(clean);
                    raw_r.push(clean);
                }
            } else {
                for chunk in samples.chunks_exact(channels) {
                    raw_l.push(sanitize_sample(chunk[0]));
                    raw_r.push(sanitize_sample(chunk[1]));
                }
            }
        }
    }

    if raw_l.is_empty() {
        return Err("Decoded audio contains no samples".to_string());
    }

    let rate = source_rate.unwrap_or(SFX_SAMPLE_RATE);
    let (left, right) = if rate != SFX_SAMPLE_RATE {
        (
            linear_resample(&raw_l, rate, SFX_SAMPLE_RATE),
            linear_resample(&raw_r, rate, SFX_SAMPLE_RATE),
        )
    } else {
        (raw_l, raw_r)
    };

    let duration_ms = (left.len() as u64 * 1000) / SFX_SAMPLE_RATE as u64;
    Ok(DecodedSfx {
        left,
        right,
        duration_ms,
    })
}

pub fn decode_audio_file(path: &Path) -> Result<DecodedSfx, String> {
    let path_str = path.to_str().ok_or_else(|| "Invalid UTF-8 path".to_string())?;
    if path_str.contains('\0') {
        return Err("Invalid path".to_string());
    }
    let file_name = path
        .file_name()
        .and_then(|n| n.to_str())
        .ok_or_else(|| "Path has no file name".to_string())?;
    let ext = validate_sfx_filename(file_name)?;
    let meta = std::fs::metadata(path).map_err(|e| format!("Failed to stat SFX file: {}", e))?;
    if !meta.is_file() {
        return Err("SFX path is not a regular file".to_string());
    }
    if meta.len() as usize > MAX_SFX_FILE_BYTES {
        return Err(format!(
            "Audio file exceeds maximum size of {} MB",
            MAX_SFX_FILE_BYTES / (1024 * 1024)
        ));
    }
    let bytes = std::fs::read(path).map_err(|e| format!("Failed to read SFX file: {}", e))?;
    decode_audio_bytes(&bytes, &ext)
}

impl SoundboardPlayer {
    pub fn new() -> Self {
        Self {
            cache: RwLock::new(HashMap::new()),
            active_voices: Mutex::new(Vec::new()),
        }
    }

    /// Real-time safe block renderer: never blocks the 5ms audio thread.
    pub fn render_block(&self, out_l: &mut [f32], out_r: &mut [f32]) {
        out_l.fill(0.0);
        out_r.fill(0.0);
        let Some(mut voices) = self.active_voices.try_lock() else {
            return;
        };
        if voices.is_empty() {
            return;
        }
        let n = out_l.len().min(out_r.len());
        for voice in voices.iter_mut() {
            let total = voice.audio.left.len().min(voice.audio.right.len());
            if voice.cursor >= total {
                continue;
            }
            let avail = (total - voice.cursor).min(n);
            let src_l = &voice.audio.left[voice.cursor..voice.cursor + avail];
            let src_r = &voice.audio.right[voice.cursor..voice.cursor + avail];
            let g = voice.gain;
            for i in 0..avail {
                out_l[i] += src_l[i] * g;
                out_r[i] += src_r[i] * g;
            }
            voice.cursor += avail;
        }
        voices.retain(|v| v.cursor < v.audio.left.len().min(v.audio.right.len()));
    }

    pub fn preload_clips(&self, clips: &[SfxClip]) {
        for clip in clips {
            if self.cache.read().contains_key(&clip.id) {
                continue;
            }
            if let Ok(decoded) = decode_audio_file(Path::new(&clip.file_path)) {
                self.cache.write().insert(clip.id.clone(), Arc::new(decoded));
            } else {
                log::warn!("Failed to preload SFX clip '{}' ({})", clip.name, clip.file_path);
            }
        }
    }

    pub fn insert_cached(&self, clip_id: String, audio: Arc<DecodedSfx>) {
        self.cache.write().insert(clip_id, audio);
    }

    /// Triggers an SFX clip (must be called off the real-time audio thread).
    pub fn trigger(&self, clip_id: &str, clips: &[SfxClip]) -> Result<(), String> {
        let clip = clips
            .iter()
            .find(|c| c.id == clip_id)
            .ok_or_else(|| format!("SFX clip not found: {}", clip_id))?;

        let cached = self.cache.read().get(clip_id).cloned();
        let audio = if let Some(cached) = cached {
            cached
        } else {
            let decoded = Arc::new(decode_audio_file(Path::new(&clip.file_path))?);
            self.cache
                .write()
                .insert(clip_id.to_string(), decoded.clone());
            decoded
        };

        let clamped_db = if clip.volume_db.is_finite() {
            clip.volume_db.clamp(-60.0, 12.0)
        } else {
            0.0
        };
        let gain = db_to_lin(clamped_db);
        let gain = if gain.is_finite() { gain } else { 1.0 };

        let mut voices = self.active_voices.lock();
        while voices.len() >= MAX_POLYPHONY {
            voices.remove(0);
        }
        voices.push(ActiveVoice {
            clip_id: clip_id.to_string(),
            audio,
            cursor: 0,
            gain,
        });
        Ok(())
    }

    pub fn stop_all(&self) {
        self.active_voices.lock().clear();
    }

    pub fn remove_cached(&self, clip_id: &str) {
        self.cache.write().remove(clip_id);
        self.active_voices
            .lock()
            .retain(|v| v.clip_id != clip_id);
    }

    pub fn active_voice_count(&self) -> usize {
        self.active_voices.lock().len()
    }
}

pub fn import_clip_from_bytes(
    name: Option<&str>,
    file_name: &str,
    bytes: &[u8],
    volume_db: f32,
    color_key: Option<String>,
    storage_dir: &Path,
) -> Result<(SfxClip, Arc<DecodedSfx>), String> {
    let ext = validate_sfx_filename(file_name)?;
    if bytes.is_empty() {
        return Err("Audio file is empty".to_string());
    }
    if bytes.len() > MAX_SFX_FILE_BYTES {
        return Err(format!(
            "Audio file exceeds maximum size of {} MB",
            MAX_SFX_FILE_BYTES / (1024 * 1024)
        ));
    }

    // Decode first so invalid audio never leaves orphan files on disk
    let decoded = Arc::new(decode_audio_bytes(bytes, &ext)?);

    std::fs::create_dir_all(storage_dir)
        .map_err(|e| format!("Failed to create SFX storage directory: {}", e))?;

    let clip_id = generate_clip_id();
    let stored_path = storage_dir.join(format!("{}.{}", clip_id, ext));
    std::fs::write(&stored_path, bytes)
        .map_err(|e| format!("Failed to save SFX file: {}", e))?;

    let display_name = name
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_string)
        .or_else(|| {
            Path::new(file_name.trim())
                .file_stem()
                .and_then(|s| s.to_str())
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(str::to_string)
        })
        .unwrap_or_else(|| clip_id.clone());

    let clean_vol = if volume_db.is_finite() {
        volume_db.clamp(-60.0, 12.0)
    } else {
        0.0
    };
    let clean_color = color_key
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty());

    let clip = SfxClip {
        id: clip_id,
        name: display_name,
        file_path: stored_path.to_string_lossy().to_string(),
        volume_db: clean_vol,
        color_key: clean_color,
        duration_ms: decoded.duration_ms,
    };
    Ok((clip, decoded))
}

pub fn import_clip_from_path(
    name: Option<&str>,
    source_path: &Path,
    volume_db: f32,
    color_key: Option<String>,
    storage_dir: &Path,
) -> Result<(SfxClip, Arc<DecodedSfx>), String> {
    let path_str = source_path
        .to_str()
        .ok_or_else(|| "Invalid UTF-8 source path".to_string())?;
    if path_str.contains('\0') {
        return Err("Invalid source path".to_string());
    }
    let file_name = source_path
        .file_name()
        .and_then(|n| n.to_str())
        .ok_or_else(|| "Source path has no file name".to_string())?;
    let _ext = validate_sfx_filename(file_name)?;
    let meta =
        std::fs::metadata(source_path).map_err(|e| format!("Failed to stat source file: {}", e))?;
    if !meta.is_file() {
        return Err("Source path is not a regular file".to_string());
    }
    if meta.len() as usize > MAX_SFX_FILE_BYTES {
        return Err(format!(
            "Audio file exceeds maximum size of {} MB",
            MAX_SFX_FILE_BYTES / (1024 * 1024)
        ));
    }
    let bytes =
        std::fs::read(source_path).map_err(|e| format!("Failed to read source file: {}", e))?;
    import_clip_from_bytes(name, file_name, &bytes, volume_db, color_key, storage_dir)
}

pub fn delete_managed_clip_file(file_path: &str, storage_dir: &Path) {
    let target = Path::new(file_path);
    let Ok(canon_dir) = std::fs::canonicalize(storage_dir) else {
        return;
    };
    let Ok(canon_file) = std::fs::canonicalize(target) else {
        return;
    };
    if canon_file != canon_dir && canon_file.starts_with(&canon_dir) && canon_file.is_file() {
        let _ = std::fs::remove_file(&canon_file);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn make_wav_pcm16(sample_rate: u32, channels: u16, frames: &[Vec<i16>]) -> Vec<u8> {
        let num_frames = frames.len() as u32;
        let bytes_per_sample = 2u16;
        let block_align = channels * bytes_per_sample;
        let byte_rate = sample_rate * block_align as u32;
        let data_size = num_frames * block_align as u32;
        let riff_size = 36 + data_size;

        let mut buf = Vec::with_capacity((44 + data_size) as usize);
        buf.extend_from_slice(b"RIFF");
        buf.extend_from_slice(&riff_size.to_le_bytes());
        buf.extend_from_slice(b"WAVE");
        buf.extend_from_slice(b"fmt ");
        buf.extend_from_slice(&16u32.to_le_bytes());
        buf.extend_from_slice(&1u16.to_le_bytes()); // PCM
        buf.extend_from_slice(&channels.to_le_bytes());
        buf.extend_from_slice(&sample_rate.to_le_bytes());
        buf.extend_from_slice(&byte_rate.to_le_bytes());
        buf.extend_from_slice(&block_align.to_le_bytes());
        buf.extend_from_slice(&(bytes_per_sample * 8).to_le_bytes());
        buf.extend_from_slice(b"data");
        buf.extend_from_slice(&data_size.to_le_bytes());
        for frame in frames {
            for ch in 0..channels as usize {
                let s = frame.get(ch).copied().unwrap_or(0);
                buf.extend_from_slice(&s.to_le_bytes());
            }
        }
        buf
    }

    #[test]
    fn decode_wav_stereo_48k_preserves_channels_and_duration() {
        let frames: Vec<Vec<i16>> = (0..480).map(|_| vec![16384, -16384]).collect();
        let wav = make_wav_pcm16(48_000, 2, &frames);
        let decoded = decode_audio_bytes(&wav, "wav").expect("decode stereo 48k wav");
        assert_eq!(decoded.left.len(), 480);
        assert_eq!(decoded.right.len(), 480);
        assert_eq!(decoded.duration_ms, 10);
        assert!((decoded.left[100] - 0.5).abs() < 0.01);
        assert!((decoded.right[100] + 0.5).abs() < 0.01);
    }

    #[test]
    fn decode_wav_mono_44k1_resamples_to_48k_stereo() {
        let frames: Vec<Vec<i16>> = (0..4410).map(|_| vec![16384]).collect();
        let wav = make_wav_pcm16(44_100, 1, &frames);
        let decoded = decode_audio_bytes(&wav, "wav").expect("decode mono 44.1k wav");
        // 4410 / 44100 = 0.1s -> 4800 frames at 48kHz
        assert!((decoded.left.len() as i64 - 4800).abs() <= 2);
        assert_eq!(decoded.left.len(), decoded.right.len());
        assert!((decoded.left[100] - decoded.right[100]).abs() < 1e-6);
        assert!((decoded.left[100] - 0.5).abs() < 0.02);
        assert_eq!(decoded.duration_ms, 100);
    }

    #[test]
    fn validate_sfx_filename_rejects_traversal_and_bad_extensions() {
        assert_eq!(validate_sfx_filename("airhorn.MP3").unwrap(), "mp3");
        assert_eq!(validate_sfx_filename("boom.wav").unwrap(), "wav");
        assert_eq!(validate_sfx_filename("ping.ogg").unwrap(), "ogg");
        assert_eq!(validate_sfx_filename("chime.flac").unwrap(), "flac");
        assert_eq!(validate_sfx_filename("clip.m4a").unwrap(), "m4a");
        assert_eq!(validate_sfx_filename("beep.aac").unwrap(), "aac");

        assert!(validate_sfx_filename("").is_err());
        assert!(validate_sfx_filename("   ").is_err());
        assert!(validate_sfx_filename("../evil.mp3").is_err());
        assert!(validate_sfx_filename("..\\evil.mp3").is_err());
        assert!(validate_sfx_filename("sub/clip.wav").is_err());
        assert!(validate_sfx_filename("sub\\clip.wav").is_err());
        assert!(validate_sfx_filename("evil\0.mp3").is_err());
        assert!(validate_sfx_filename("foo.exe").is_err());
        assert!(validate_sfx_filename("noext").is_err());
    }

    #[test]
    fn trigger_render_volume_polyphony_and_stop_all() {
        let player = SoundboardPlayer::new();
        let audio = Arc::new(DecodedSfx {
            left: vec![1.0; 480],
            right: vec![0.5; 480],
            duration_ms: 10,
        });
        let clip = SfxClip {
            id: "sfx-test01".to_string(),
            name: "Tone".to_string(),
            file_path: "unused.wav".to_string(),
            volume_db: -6.0,
            color_key: None,
            duration_ms: 10,
        };
        player.insert_cached(clip.id.clone(), audio);
        player.trigger(&clip.id, std::slice::from_ref(&clip)).unwrap();
        assert_eq!(player.active_voice_count(), 1);

        let mut out_l = vec![99.0f32; 240];
        let mut out_r = vec![99.0f32; 240];
        player.render_block(&mut out_l, &mut out_r);
        let expected_gain = 10.0f32.powf(-6.0 / 20.0);
        assert!((out_l[0] - expected_gain).abs() < 0.01);
        assert!((out_r[0] - 0.5 * expected_gain).abs() < 0.01);
        assert_eq!(player.active_voice_count(), 1);

        // Second block finishes the 480-frame clip
        player.render_block(&mut out_l, &mut out_r);
        assert_eq!(player.active_voice_count(), 0);

        // Third block zeroes output buffers
        player.render_block(&mut out_l, &mut out_r);
        assert_eq!(out_l[0], 0.0);
        assert_eq!(out_r[0], 0.0);

        // Polyphony cap
        for _ in 0..(MAX_POLYPHONY + 5) {
            player.trigger(&clip.id, std::slice::from_ref(&clip)).unwrap();
        }
        assert_eq!(player.active_voice_count(), MAX_POLYPHONY);

        // remove_cached drops voices for that clip
        player.remove_cached(&clip.id);
        assert_eq!(player.active_voice_count(), 0);

        // Stop all clears active voices
        player.insert_cached(
            clip.id.clone(),
            Arc::new(DecodedSfx {
                left: vec![1.0; 480],
                right: vec![1.0; 480],
                duration_ms: 10,
            }),
        );
        player.trigger(&clip.id, std::slice::from_ref(&clip)).unwrap();
        assert_eq!(player.active_voice_count(), 1);
        player.stop_all();
        assert_eq!(player.active_voice_count(), 0);

        // Trigger missing clip errors cleanly
        assert!(player.trigger("missing-id", &[clip]).is_err());
    }

    #[test]
    fn import_clip_from_bytes_enforces_size_and_deletes_managed_only() {
        let temp_dir =
            std::env::temp_dir().join(format!("soundflow-sfx-test-{}", uuid::Uuid::new_v4()));
        let outside_dir =
            std::env::temp_dir().join(format!("soundflow-sfx-outside-{}", uuid::Uuid::new_v4()));
        std::fs::create_dir_all(&outside_dir).unwrap();
        let outside_file = outside_dir.join("keep.wav");
        std::fs::write(&outside_file, b"keep-me").unwrap();

        let frames: Vec<Vec<i16>> = (0..240).map(|_| vec![1000, 1000]).collect();
        let wav = make_wav_pcm16(48_000, 2, &frames);

        let (clip, decoded) = import_clip_from_bytes(
            Some("Boom"),
            "boom.wav",
            &wav,
            -3.0,
            Some("amber".to_string()),
            &temp_dir,
        )
        .expect("import valid wav");
        assert!(clip.id.starts_with("sfx-"));
        assert_eq!(clip.name, "Boom");
        assert_eq!(clip.duration_ms, 5);
        assert_eq!(clip.color_key.as_deref(), Some("amber"));
        assert_eq!(decoded.left.len(), 240);
        assert!(Path::new(&clip.file_path).exists());

        // Triggering from a fresh player decodes lazily from disk
        let fresh = SoundboardPlayer::new();
        fresh.trigger(&clip.id, std::slice::from_ref(&clip)).unwrap();
        assert_eq!(fresh.active_voice_count(), 1);

        // Reject oversize
        let big = vec![0u8; MAX_SFX_FILE_BYTES + 1];
        assert!(import_clip_from_bytes(None, "big.wav", &big, 0.0, None, &temp_dir).is_err());

        // Refuse deleting outside file
        delete_managed_clip_file(outside_file.to_str().unwrap(), &temp_dir);
        assert!(outside_file.exists());

        // Delete managed file
        delete_managed_clip_file(&clip.file_path, &temp_dir);
        assert!(!Path::new(&clip.file_path).exists());

        let _ = std::fs::remove_dir_all(&temp_dir);
        let _ = std::fs::remove_dir_all(&outside_dir);
    }

    #[test]
    fn decode_audio_bytes_rejects_empty_and_corrupt_input() {
        assert!(decode_audio_bytes(&[], "wav").is_err());
        assert!(decode_audio_bytes(b"not a real wav", "wav").is_err());
        assert!(decode_audio_bytes(b"data", "exe").is_err());
    }
}
