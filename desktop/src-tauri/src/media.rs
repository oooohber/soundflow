use crate::audio::devices::ensure_com;
use crate::state::MediaState;
use base64::{engine::general_purpose::STANDARD as B64, Engine as _};
use parking_lot::RwLock;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::thread::{self, JoinHandle};
use std::time::{Duration, SystemTime, UNIX_EPOCH};
use windows::Media::Control::{
    GlobalSystemMediaTransportControlsSession, GlobalSystemMediaTransportControlsSessionManager,
    GlobalSystemMediaTransportControlsSessionPlaybackStatus,
};
use windows::Storage::Streams::{DataReader, InputStreamOptions};

pub struct MediaController {
    state: Arc<RwLock<MediaState>>,
    stop_flag: Arc<AtomicBool>,
    join_handle: Option<JoinHandle<()>>,
}

fn now_unix_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

pub fn friendly_source_label(app_id: &str) -> String {
    let l = app_id.to_lowercase();
    if l.contains("spotify") {
        "Spotify".to_string()
    } else if l.contains("applemusic") || l.contains("itunes") {
        "Apple Music".to_string()
    } else if l.contains("tidal") {
        "Tidal".to_string()
    } else if l.contains("deezer") {
        "Deezer".to_string()
    } else if l.contains("youtube music") || l.contains("ytm") {
        "YT Music".to_string()
    } else if l.contains("chrome")
        || l.contains("msedge")
        || l.contains("brave")
        || l.contains("firefox")
        || l.contains("opera")
    {
        "YT Music".to_string()
    } else {
        let base = app_id
            .rsplit('\\')
            .next()
            .unwrap_or(app_id)
            .split('!')
            .last()
            .unwrap_or(app_id);
        let clean = base
            .strip_suffix(".exe")
            .or_else(|| base.strip_suffix(".EXE"))
            .unwrap_or(base)
            .trim();
        if clean.is_empty() {
            "Media".to_string()
        } else {
            let mut chars = clean.chars();
            match chars.next() {
                Some(f) => format!("{}{}", f.to_ascii_uppercase(), chars.as_str()),
                None => "Media".to_string(),
            }
        }
    }
}

fn score_session(
    session: &GlobalSystemMediaTransportControlsSession,
    current_app_id: &str,
) -> i32 {
    let app_id = session
        .SourceAppUserModelId()
        .map(|h| h.to_string().to_lowercase())
        .unwrap_or_default();

    let is_playing = session
        .GetPlaybackInfo()
        .and_then(|p| p.PlaybackStatus())
        .map(|st| st == GlobalSystemMediaTransportControlsSessionPlaybackStatus::Playing)
        .unwrap_or(false);

    let has_title = session
        .TryGetMediaPropertiesAsync()
        .ok()
        .and_then(|o| o.get().ok())
        .and_then(|p| p.Title().ok())
        .map(|t| !t.to_string().trim().is_empty())
        .unwrap_or(false);

    let is_music_app = app_id.contains("spotify")
        || app_id.contains("applemusic")
        || app_id.contains("itunes")
        || app_id.contains("tidal")
        || app_id.contains("deezer")
        || app_id.contains("youtube music")
        || app_id.contains("ytm")
        || app_id.contains("music");

    let is_browser = app_id.contains("chrome")
        || app_id.contains("msedge")
        || app_id.contains("brave")
        || app_id.contains("firefox")
        || app_id.contains("opera");

    let mut score = 0;
    if is_playing {
        score += 1000;
    }
    if is_music_app {
        score += 100;
    } else if is_browser {
        score += 50;
    }
    if has_title {
        score += 20;
    }
    if !current_app_id.is_empty() && app_id == current_app_id {
        score += 10;
    }
    score
}

fn pick_preferred_session(
    mgr: &GlobalSystemMediaTransportControlsSessionManager,
) -> Option<GlobalSystemMediaTransportControlsSession> {
    let current_app_id = mgr
        .GetCurrentSession()
        .ok()
        .and_then(|s| s.SourceAppUserModelId().ok())
        .map(|h| h.to_string().to_lowercase())
        .unwrap_or_default();

    if let Ok(sessions) = mgr.GetSessions() {
        let count = sessions.Size().unwrap_or(0);
        let mut best: Option<(i32, GlobalSystemMediaTransportControlsSession)> = None;
        for i in 0..count {
            if let Ok(s) = sessions.GetAt(i) {
                let sc = score_session(&s, &current_app_id);
                if best.as_ref().map(|(b, _)| sc > *b).unwrap_or(true) {
                    best = Some((sc, s));
                }
            }
        }
        if let Some((_, session)) = best {
            return Some(session);
        }
    }
    mgr.GetCurrentSession().ok()
}

fn read_thumbnail_b64(session: &GlobalSystemMediaTransportControlsSession) -> Option<String> {
    let props = session.TryGetMediaPropertiesAsync().ok()?.get().ok()?;
    let thumb = props.Thumbnail().ok()?;
    let stream = thumb.OpenReadAsync().ok()?.get().ok()?;
    let size = stream.Size().ok()? as u32;
    if size == 0 || size > 1_500_000 {
        return None;
    }
    let reader = DataReader::CreateDataReader(&stream).ok()?;
    let _ = reader.SetInputStreamOptions(InputStreamOptions::ReadAhead);
    let loaded = reader.LoadAsync(size).ok()?.get().ok()?;
    if loaded == 0 {
        return None;
    }
    let mut buf = vec![0u8; loaded as usize];
    reader.ReadBytes(&mut buf).ok()?;
    let mime = if buf.starts_with(&[0x89, 0x50, 0x4E, 0x47]) {
        "image/png"
    } else {
        "image/jpeg"
    };
    Some(format!("data:{};base64,{}", mime, B64.encode(&buf)))
}

struct PollTracker {
    last_key: String,
    last_thumb: Option<String>,
    last_raw_pos_ms: u64,
    last_raw_pos_at_ms: u64,
    last_playing: bool,
}

impl Default for PollTracker {
    fn default() -> Self {
        Self {
            last_key: String::new(),
            last_thumb: None,
            last_raw_pos_ms: 0,
            last_raw_pos_at_ms: 0,
            last_playing: false,
        }
    }
}

fn smtc_universal_time_to_unix_ms(universal_time: i64) -> Option<u64> {
    if universal_time <= 0 {
        return None;
    }
    const FILETIME_TO_UNIX_EPOCH_MS: u64 = 11_644_473_600_000;
    let filetime_ms = (universal_time as u64) / 10_000;
    filetime_ms.checked_sub(FILETIME_TO_UNIX_EPOCH_MS)
}

fn compute_effective_position_ms(
    raw_pos_ms: u64,
    duration_ms: u64,
    last_updated_ms: Option<u64>,
    fallback_anchor_ms: u64,
    now_ms: u64,
    is_playing: bool,
) -> u64 {
    let base = if is_playing {
        let valid_smtc_ts = last_updated_ms.filter(|&ts| {
            ts <= now_ms.saturating_add(2_000) && now_ms.saturating_sub(ts) <= 600_000
        });
        let anchor_ms = valid_smtc_ts.unwrap_or(fallback_anchor_ms);
        let elapsed = now_ms.saturating_sub(anchor_ms);
        raw_pos_ms.saturating_add(elapsed)
    } else {
        raw_pos_ms
    };
    if duration_ms > 0 {
        base.min(duration_ms)
    } else {
        base
    }
}

fn poll_once(tracker: &mut PollTracker) -> MediaState {
    let Ok(op) = GlobalSystemMediaTransportControlsSessionManager::RequestAsync() else {
        return MediaState::default();
    };
    let Ok(mgr) = op.get() else {
        return MediaState::default();
    };
    let Some(session) = pick_preferred_session(&mgr) else {
        *tracker = PollTracker::default();
        return MediaState::default();
    };

    let source_app = session
        .SourceAppUserModelId()
        .map(|h| h.to_string())
        .unwrap_or_else(|_| "Media".to_string());
    let source_label = friendly_source_label(&source_app);
    let is_playing = session
        .GetPlaybackInfo()
        .and_then(|p| p.PlaybackStatus())
        .map(|st| st == GlobalSystemMediaTransportControlsSessionPlaybackStatus::Playing)
        .unwrap_or(false);

    let (title, artist, album) = if let Ok(op) = session.TryGetMediaPropertiesAsync() {
        if let Ok(props) = op.get() {
            (
                props.Title().map(|h| h.to_string()).unwrap_or_default(),
                props.Artist().map(|h| h.to_string()).unwrap_or_default(),
                props.AlbumTitle().map(|h| h.to_string()).unwrap_or_default(),
            )
        } else {
            (String::new(), String::new(), String::new())
        }
    } else {
        (String::new(), String::new(), String::new())
    };

    let (raw_pos_ms, duration_ms, last_updated_ms) = session
        .GetTimelineProperties()
        .ok()
        .map(|tl| {
            let pos = tl.Position().map(|ts| (ts.Duration.max(0) / 10_000) as u64).unwrap_or(0);
            let end = tl.EndTime().map(|ts| (ts.Duration.max(0) / 10_000) as u64).unwrap_or(0);
            let updated = tl
                .LastUpdatedTime()
                .ok()
                .and_then(|dt| smtc_universal_time_to_unix_ms(dt.UniversalTime));
            (pos, end, updated)
        })
        .unwrap_or((0, 0, None));

    let now_ms = now_unix_ms();
    let key = format!("{}|{}|{}", source_app, title, artist);
    let track_changed = key != tracker.last_key;

    if track_changed {
        tracker.last_key = key;
        tracker.last_thumb = read_thumbnail_b64(&session);
        tracker.last_raw_pos_ms = raw_pos_ms;
        tracker.last_raw_pos_at_ms = now_ms;
        tracker.last_playing = is_playing;
    } else if raw_pos_ms != tracker.last_raw_pos_ms || is_playing != tracker.last_playing {
        tracker.last_raw_pos_ms = raw_pos_ms;
        tracker.last_raw_pos_at_ms = now_ms;
        tracker.last_playing = is_playing;
    }

    let position_ms = compute_effective_position_ms(
        tracker.last_raw_pos_ms,
        duration_ms,
        last_updated_ms,
        tracker.last_raw_pos_at_ms,
        now_ms,
        is_playing,
    );

    MediaState {
        available: !title.is_empty() || is_playing,
        source_app,
        source_label,
        title,
        artist,
        album,
        is_playing,
        thumbnail_b64: tracker.last_thumb.clone(),
        position_ms,
        duration_ms,
        position_updated_at_ms: now_ms,
    }
}

impl MediaController {
    pub fn start() -> Self {
        let state = Arc::new(RwLock::new(MediaState::default()));
        let stop_flag = Arc::new(AtomicBool::new(false));
        let state_ref = state.clone();
        let stop_ref = stop_flag.clone();

        let join_handle = thread::Builder::new()
            .name("sf-smtc".to_string())
            .spawn(move || {
                ensure_com();
                let mut tracker = PollTracker::default();
                while !stop_ref.load(Ordering::Acquire) {
                    let next = poll_once(&mut tracker);
                    *state_ref.write() = next;
                    thread::sleep(Duration::from_millis(250));
                }
            })
            .ok();

        Self {
            state,
            stop_flag,
            join_handle,
        }
    }

    pub fn get_state(&self) -> MediaState {
        let mut snap = self.state.read().clone();
        let now = now_unix_ms();
        if snap.is_playing && snap.position_updated_at_ms > 0 {
            let elapsed = now.saturating_sub(snap.position_updated_at_ms);
            let interp = snap.position_ms.saturating_add(elapsed);
            snap.position_ms = if snap.duration_ms > 0 {
                interp.min(snap.duration_ms)
            } else {
                interp
            };
        }
        snap.position_updated_at_ms = now;
        snap
    }

    pub fn send_command(&self, action: &str) -> bool {
        ensure_com();
        let Ok(op) = GlobalSystemMediaTransportControlsSessionManager::RequestAsync() else {
            return false;
        };
        let Ok(mgr) = op.get() else {
            return false;
        };
        let Some(session) = pick_preferred_session(&mgr) else {
            return false;
        };
        match action {
            "play_pause" => session
                .TryTogglePlayPauseAsync()
                .ok()
                .and_then(|o| o.get().ok())
                .unwrap_or(false),
            "next" => session
                .TrySkipNextAsync()
                .ok()
                .and_then(|o| o.get().ok())
                .unwrap_or(false),
            "previous" => session
                .TrySkipPreviousAsync()
                .ok()
                .and_then(|o| o.get().ok())
                .unwrap_or(false),
            _ => false,
        }
    }

    pub fn seek_to(&self, position_ms: u64) -> bool {
        ensure_com();
        let Ok(op) = GlobalSystemMediaTransportControlsSessionManager::RequestAsync() else {
            return false;
        };
        let Ok(mgr) = op.get() else {
            return false;
        };
        let Some(session) = pick_preferred_session(&mgr) else {
            return false;
        };
        let ok = session
            .TryChangePlaybackPositionAsync((position_ms as i64) * 10_000)
            .ok()
            .and_then(|o| o.get().ok())
            .unwrap_or(false);
        if ok {
            let mut st = self.state.write();
            st.position_ms = if st.duration_ms > 0 {
                position_ms.min(st.duration_ms)
            } else {
                position_ms
            };
            st.position_updated_at_ms = now_unix_ms();
        }
        ok
    }
}

impl Drop for MediaController {
    fn drop(&mut self) {
        self.stop_flag.store(true, Ordering::Release);
        if let Some(j) = self.join_handle.take() {
            let _ = j.join();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::{compute_effective_position_ms, smtc_universal_time_to_unix_ms};

    #[test]
    fn smtc_universal_time_converts_filetime_to_unix_ms() {
        assert_eq!(smtc_universal_time_to_unix_ms(0), None);
        assert_eq!(smtc_universal_time_to_unix_ms(-5), None);
        // 1970-01-01T00:00:01Z -> 1_000 ms
        let ticks = (11_644_473_600_000i64 + 1_000) * 10_000;
        assert_eq!(smtc_universal_time_to_unix_ms(ticks), Some(1_000));
    }

    #[test]
    fn compute_effective_position_uses_smtc_timestamp_and_clamps() {
        let now = 100_000;
        // SMTC updated 2.5s ago -> add 2500ms
        assert_eq!(
            compute_effective_position_ms(30_000, 180_000, Some(now - 2_500), now, now, true),
            32_500
        );
        // Clamp to duration
        assert_eq!(
            compute_effective_position_ms(178_000, 180_000, Some(now - 5_000), now, now, true),
            180_000
        );
        // Stale/bogus future SMTC timestamp falls back to local anchor
        assert_eq!(
            compute_effective_position_ms(40_000, 180_000, Some(now + 10_000), now - 300, now, true),
            40_300
        );
        // Paused never advances
        assert_eq!(
            compute_effective_position_ms(40_000, 180_000, Some(now - 5_000), now - 5_000, now, false),
            40_000
        );
    }
}
