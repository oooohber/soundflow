use crate::state::{LyricsLine, LyricsPayload};
use parking_lot::RwLock;
use serde::Deserialize;
use std::collections::HashMap;
use std::time::Duration;

#[derive(Debug, Deserialize)]
struct LrcLibItem {
    #[serde(rename = "trackName")]
    track_name: Option<String>,
    #[serde(rename = "artistName")]
    artist_name: Option<String>,
    duration: Option<f64>,
    instrumental: Option<bool>,
    #[serde(rename = "syncedLyrics")]
    synced_lyrics: Option<String>,
    #[serde(rename = "plainLyrics")]
    plain_lyrics: Option<String>,
}

#[derive(Debug, Deserialize)]
struct LyricsOvhResp {
    lyrics: Option<String>,
}

pub struct LyricsService {
    client: reqwest::Client,
    cache: RwLock<HashMap<String, LyricsPayload>>,
}

impl Default for LyricsService {
    fn default() -> Self {
        Self::new()
    }
}

fn percent_encode_path(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for b in s.bytes() {
        if b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_' | b'.' | b'~') {
            out.push(b as char);
        } else {
            out.push_str(&format!("%{:02X}", b));
        }
    }
    out
}

fn form_encode_component(s: &str) -> String {
    percent_encode_path(s)
}

fn parse_clients5_response(
    json: &serde_json::Value,
    expected_count: usize,
) -> Option<(Vec<String>, Option<String>)> {
    let arr = json.as_array()?;
    if arr.is_empty() {
        return None;
    }

    if arr.iter().all(|v| v.is_array()) {
        let mut texts = Vec::with_capacity(arr.len());
        let mut detected_src: Option<String> = None;
        for item in arr {
            let pair = item.as_array()?;
            let text = pair.first().and_then(|v| v.as_str())?;
            texts.push(text.to_string());
            if detected_src.is_none() {
                detected_src = pair
                    .get(1)
                    .and_then(|v| v.as_str())
                    .map(str::trim)
                    .filter(|s| !s.is_empty())
                    .map(|s| s.to_string());
            }
        }
        return Some((texts, detected_src));
    }

    if expected_count == 1 && arr.len() == 2 && arr[0].is_string() && arr[1].is_string() {
        let text = arr[0].as_str()?.to_string();
        let detected_src = arr[1]
            .as_str()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .map(|s| s.to_string());
        return Some((vec![text], detected_src));
    }

    if arr.iter().all(|v| v.is_string()) {
        let texts: Vec<String> = arr
            .iter()
            .filter_map(|v| v.as_str().map(|s| s.to_string()))
            .collect();
        return Some((texts, None));
    }

    None
}

fn strip_bracket_noise(s: &str) -> String {
    let mut out = s.to_string();
    loop {
        let lower = out.to_lowercase();
        let mut removed = false;
        for (open, close) in [('(', ')'), ('[', ']')] {
            if let Some(start) = out.rfind(open) {
                if let Some(rel_end) = out[start..].find(close) {
                    let end = start + rel_end;
                    let inner = &lower[start + 1..end];
                    let is_noise = inner.contains("official")
                        || inner.contains("video")
                        || inner.contains("audio")
                        || inner.contains("lyric")
                        || inner.contains("visualizer")
                        || inner.contains("remaster")
                        || inner.contains("hd")
                        || inner.contains("4k")
                        || inner.contains("music video");
                    if is_noise {
                        out.replace_range(start..=end, "");
                        removed = true;
                        break;
                    }
                }
            }
        }
        if !removed {
            break;
        }
    }
    out.split_whitespace().collect::<Vec<_>>().join(" ")
}

pub fn normalize_track_meta(raw_title: &str, raw_artist: &str) -> (String, String) {
    let mut title = strip_bracket_noise(raw_title.trim());
    let mut artist = raw_artist.trim().to_string();

    // Remove YouTube Music "- Topic" / "VEVO" suffixes from artist
    if let Some(pos) = artist.to_lowercase().find(" - topic") {
        artist.truncate(pos);
    }
    if artist.to_lowercase().ends_with("vevo") && artist.len() > 4 {
        artist.truncate(artist.len() - 4);
    }
    artist = artist.trim().to_string();

    // If artist is empty and title looks like "Artist - Track", split it
    if artist.is_empty() {
        if let Some((left, right)) = title.split_once(" - ") {
            let l = left.trim();
            let r = right.trim();
            if !l.is_empty() && !r.is_empty() {
                artist = l.to_string();
                title = strip_bracket_noise(r);
            }
        }
    }

    (title, artist)
}

fn parse_timestamp_ms(tag: &str) -> Option<u64> {
    let (mm_str, sec_part) = tag.split_once(':')?;
    let mm: u64 = mm_str.trim().parse().ok()?;
    let (ss_str, frac_str) = match sec_part.split_once('.') {
        Some((s, f)) => (s, f),
        None => (sec_part, "0"),
    };
    let ss: u64 = ss_str.trim().parse().ok()?;
    let frac_trim = frac_str.trim();
    let ms: u64 = match frac_trim.len() {
        0 => 0,
        1 => frac_trim.parse::<u64>().ok()? * 100,
        2 => frac_trim.parse::<u64>().ok()? * 10,
        _ => frac_trim[..3].parse::<u64>().ok()?,
    };
    Some(mm * 60_000 + ss * 1_000 + ms)
}

pub fn parse_lrc(lrc: &str) -> Vec<LyricsLine> {
    let mut lines: Vec<LyricsLine> = Vec::new();
    for raw_line in lrc.lines() {
        let mut rest = raw_line.trim();
        let mut timestamps: Vec<u64> = Vec::new();
        while rest.starts_with('[') {
            if let Some(close_idx) = rest.find(']') {
                let tag = &rest[1..close_idx];
                if let Some(ms) = parse_timestamp_ms(tag) {
                    timestamps.push(ms);
                    rest = rest[close_idx + 1..].trim_start();
                    continue;
                }
                // Metadata tag like [ti:...] or [ar:...], skip entire line
                if tag.contains(':') && timestamps.is_empty() {
                    rest = "";
                    break;
                }
            }
            break;
        }
        let text = rest.trim().to_string();
        if text.is_empty() || timestamps.is_empty() {
            continue;
        }
        for ms in timestamps {
            lines.push(LyricsLine {
                time_ms: Some(ms),
                text: text.clone(),
                translation: None,
            });
        }
    }
    lines.sort_by_key(|l| l.time_ms.unwrap_or(u64::MAX));
    lines
}

fn plain_to_lines(plain: &str) -> Vec<LyricsLine> {
    plain
        .lines()
        .map(|l| LyricsLine {
            time_ms: None,
            text: l.trim().to_string(),
            translation: None,
        })
        .collect()
}

fn normalized_cmp(s: &str) -> String {
    s.chars()
        .filter(|c| c.is_alphanumeric())
        .flat_map(|c| c.to_lowercase())
        .collect()
}

fn langs_match(detected: &str, target: &str) -> bool {
    let base = |tag: &str| tag.trim().split(['-', '_']).next().unwrap_or("").to_lowercase();
    let d = base(detected);
    let t = base(target);
    !d.is_empty() && !t.is_empty() && d == t
}

fn apply_chunk_translations(
    lines: &mut [LyricsLine],
    chunk_idxs: &[usize],
    parts: &[&str],
) -> usize {
    if parts.len() != chunk_idxs.len() {
        return 0;
    }
    let mut assigned = 0usize;
    for (&line_idx, &raw_part) in chunk_idxs.iter().zip(parts.iter()) {
        let t = raw_part.trim();
        if t.is_empty() {
            continue;
        }
        if let Some(line) = lines.get_mut(line_idx) {
            if normalized_cmp(t) != normalized_cmp(&line.text) {
                line.translation = Some(t.to_string());
                assigned += 1;
            }
        }
    }
    assigned
}

impl LyricsService {
    pub fn new() -> Self {
        let client = reqwest::Client::builder()
            .user_agent("SoundFlow/0.1.0 (https://github.com/soundflow)")
            .timeout(Duration::from_secs(8))
            .build()
            .unwrap_or_else(|_| reqwest::Client::new());
        Self {
            client,
            cache: RwLock::new(HashMap::new()),
        }
    }

    async fn fetch_lrclib_get(
        &self,
        title: &str,
        artist: &str,
        album: Option<&str>,
        duration_secs: Option<u64>,
    ) -> Option<LrcLibItem> {
        let mut params: Vec<(&str, String)> = vec![
            ("track_name", title.to_string()),
            ("artist_name", artist.to_string()),
        ];
        if let Some(alb) = album.map(str::trim).filter(|s| !s.is_empty()) {
            params.push(("album_name", alb.to_string()));
        }
        if let Some(dur) = duration_secs.filter(|&d| d > 0) {
            params.push(("duration", dur.to_string()));
        }
        let resp = self
            .client
            .get("https://lrclib.net/api/get")
            .query(&params)
            .send()
            .await
            .ok()?;
        if !resp.status().is_success() {
            return None;
        }
        resp.json::<LrcLibItem>().await.ok()
    }

    async fn fetch_lrclib_search(
        &self,
        title: &str,
        artist: &str,
        duration_secs: Option<u64>,
    ) -> Option<LrcLibItem> {
        let q = if artist.is_empty() {
            title.to_string()
        } else {
            format!("{} {}", artist, title)
        };
        let resp = self
            .client
            .get("https://lrclib.net/api/search")
            .query(&[("q", q)])
            .send()
            .await
            .ok()?;
        if !resp.status().is_success() {
            return None;
        }
        let items = resp.json::<Vec<LrcLibItem>>().await.ok()?;
        items.into_iter().max_by_key(|item| {
            let mut score: i64 = 0;
            if item
                .synced_lyrics
                .as_deref()
                .map(|s| !s.trim().is_empty())
                .unwrap_or(false)
            {
                score += 1000;
            } else if item
                .plain_lyrics
                .as_deref()
                .map(|s| !s.trim().is_empty())
                .unwrap_or(false)
            {
                score += 200;
            }
            if let (Some(target), Some(dur)) = (duration_secs, item.duration) {
                let diff = (target as f64 - dur).abs();
                score -= (diff * 5.0) as i64;
            }
            if item
                .track_name
                .as_deref()
                .map(|t| t.to_lowercase().contains(&title.to_lowercase()))
                .unwrap_or(false)
            {
                score += 100;
            }
            if !artist.is_empty()
                && item
                    .artist_name
                    .as_deref()
                    .map(|a| a.to_lowercase().contains(&artist.to_lowercase()))
                    .unwrap_or(false)
            {
                score += 100;
            }
            score
        })
    }

    async fn fetch_lyrics_ovh(&self, title: &str, artist: &str) -> Option<String> {
        if artist.is_empty() {
            return None;
        }
        let url = format!(
            "https://api.lyrics.ovh/v1/{}/{}",
            percent_encode_path(artist),
            percent_encode_path(title)
        );
        let resp = self.client.get(&url).send().await.ok()?;
        if !resp.status().is_success() {
            return None;
        }
        let body = resp.json::<LyricsOvhResp>().await.ok()?;
        body.lyrics.filter(|s| !s.trim().is_empty())
    }

    async fn translate_batch_clients5(
        &self,
        texts: &[&str],
        target_lang: &str,
    ) -> Option<(Vec<String>, Option<String>)> {
        if texts.is_empty() {
            return None;
        }
        let url = format!(
            "https://clients5.google.com/translate_a/t?client=dict-chrome-ex&sl=auto&tl={}",
            form_encode_component(target_lang)
        );
        let body = texts
            .iter()
            .map(|t| format!("q={}", form_encode_component(t)))
            .collect::<Vec<_>>()
            .join("&");
        let resp = self
            .client
            .post(&url)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .header(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
            )
            .body(body)
            .send()
            .await
            .ok()?;
        if !resp.status().is_success() {
            return None;
        }
        let json = resp.json::<serde_json::Value>().await.ok()?;
        parse_clients5_response(&json, texts.len())
    }

    async fn translate_chunk_text(
        &self,
        texts: &[&str],
        target_lang: &str,
    ) -> Option<(Vec<String>, Option<String>)> {
        if texts.is_empty() {
            return None;
        }
        let joined = texts.join("\n");
        let resp = self
            .client
            .get("https://translate.googleapis.com/translate_a/single")
            .query(&[
                ("client", "gtx"),
                ("sl", "auto"),
                ("tl", target_lang),
                ("dt", "t"),
                ("q", joined.as_str()),
            ])
            .send()
            .await
            .ok()?;
        if !resp.status().is_success() {
            return None;
        }
        let json = resp.json::<serde_json::Value>().await.ok()?;
        let mut translated = String::new();
        if let Some(arr) = json.get(0).and_then(|v| v.as_array()) {
            for seg in arr {
                if let Some(part) = seg.get(0).and_then(|v| v.as_str()) {
                    translated.push_str(part);
                }
            }
        }
        if translated.is_empty() {
            return None;
        }
        let detected_src = json
            .get(2)
            .and_then(|v| v.as_str())
            .map(|s| s.to_string());
        let parts = translated.split('\n').map(|s| s.to_string()).collect();
        Some((parts, detected_src))
    }

    async fn translate_lines(
        &self,
        lines: &mut [LyricsLine],
        target_lang: &str,
    ) -> (usize, Option<String>) {
        const MAX_CHUNK_LINES: usize = 30;
        const MAX_CHUNK_CHARS: usize = 1800;
        const SUB_CHUNK_SIZE: usize = 4;
        const MAX_SINGLE_LINE_FALLBACKS: usize = 24;

        let non_empty_indices: Vec<usize> = lines
            .iter()
            .enumerate()
            .filter_map(|(i, l)| (!l.text.trim().is_empty()).then_some(i))
            .collect();
        if non_empty_indices.is_empty() {
            return (0, None);
        }

        let mut total_translated = 0usize;
        let mut detected_src_lang: Option<String> = None;
        let mut single_line_calls = 0usize;

        let mut chunk_start = 0usize;
        while chunk_start < non_empty_indices.len() {
            let mut chunk_len = 0usize;
            let mut chunk_texts: Vec<String> = Vec::new();
            let mut chunk_idxs: Vec<usize> = Vec::new();

            while chunk_start + chunk_idxs.len() < non_empty_indices.len() {
                let idx = non_empty_indices[chunk_start + chunk_idxs.len()];
                let txt = lines[idx].text.trim();
                let next_len = chunk_len + txt.len() + 1;
                if !chunk_texts.is_empty()
                    && (chunk_texts.len() >= MAX_CHUNK_LINES || next_len > MAX_CHUNK_CHARS)
                {
                    break;
                }
                chunk_len = next_len;
                chunk_texts.push(txt.to_string());
                chunk_idxs.push(idx);
            }

            let chunk_refs: Vec<&str> = chunk_texts.iter().map(String::as_str).collect();
            let mut handled_by_clients5 = false;
            if let Some((parts, src)) = self.translate_batch_clients5(&chunk_refs, target_lang).await
            {
                if parts.len() == chunk_idxs.len() {
                    if detected_src_lang.is_none() {
                        detected_src_lang = src;
                    }
                    let part_refs: Vec<&str> = parts.iter().map(String::as_str).collect();
                    total_translated += apply_chunk_translations(lines, &chunk_idxs, &part_refs);
                    handled_by_clients5 = true;
                }
            }

            if !handled_by_clients5 {
                if let Some((parts, src)) =
                    self.translate_chunk_text(&chunk_refs, target_lang).await
                {
                    if detected_src_lang.is_none() {
                        detected_src_lang = src;
                    }
                    if parts.len() == chunk_idxs.len() {
                        let part_refs: Vec<&str> = parts.iter().map(String::as_str).collect();
                        total_translated +=
                            apply_chunk_translations(lines, &chunk_idxs, &part_refs);
                    } else if chunk_idxs.len() == 1 {
                        let merged = parts.join(" ");
                        total_translated +=
                            apply_chunk_translations(lines, &chunk_idxs, &[merged.as_str()]);
                    } else {
                        for (sub_idxs, sub_texts) in chunk_idxs
                            .chunks(SUB_CHUNK_SIZE)
                            .zip(chunk_refs.chunks(SUB_CHUNK_SIZE))
                        {
                            if let Some((sub_parts, sub_src)) =
                                self.translate_chunk_text(sub_texts, target_lang).await
                            {
                                if detected_src_lang.is_none() {
                                    detected_src_lang = sub_src;
                                }
                                if sub_parts.len() == sub_idxs.len() {
                                    let part_refs: Vec<&str> =
                                        sub_parts.iter().map(String::as_str).collect();
                                    total_translated +=
                                        apply_chunk_translations(lines, sub_idxs, &part_refs);
                                } else if sub_idxs.len() == 1 {
                                    let merged = sub_parts.join(" ");
                                    total_translated += apply_chunk_translations(
                                        lines,
                                        sub_idxs,
                                        &[merged.as_str()],
                                    );
                                } else {
                                    for (&line_idx, &line_txt) in
                                        sub_idxs.iter().zip(sub_texts.iter())
                                    {
                                        if single_line_calls >= MAX_SINGLE_LINE_FALLBACKS {
                                            break;
                                        }
                                        single_line_calls += 1;
                                        if let Some((single_parts, single_src)) = self
                                            .translate_chunk_text(&[line_txt], target_lang)
                                            .await
                                        {
                                            if detected_src_lang.is_none() {
                                                detected_src_lang = single_src;
                                            }
                                            let merged = single_parts.join(" ");
                                            total_translated += apply_chunk_translations(
                                                lines,
                                                &[line_idx],
                                                &[merged.as_str()],
                                            );
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            chunk_start += chunk_idxs.len().max(1);
        }

        (total_translated, detected_src_lang)
    }

    pub async fn fetch_lyrics(
        &self,
        title: &str,
        artist: &str,
        album: Option<&str>,
        duration_ms: Option<u64>,
        target_lang: Option<&str>,
    ) -> LyricsPayload {
        let (clean_title, clean_artist) = normalize_track_meta(title, artist);
        let lang_opt = target_lang
            .map(str::trim)
            .filter(|s| !s.is_empty() && !s.eq_ignore_ascii_case("off") && !s.eq_ignore_ascii_case("none"))
            .map(|s| s.to_string());

        let track_key = format!(
            "{}|{}|{}",
            clean_artist.to_lowercase(),
            clean_title.to_lowercase(),
            lang_opt.as_deref().unwrap_or("none")
        );

        if clean_title.is_empty() {
            return LyricsPayload {
                track_key,
                title: String::new(),
                artist: String::new(),
                synced: false,
                instrumental: false,
                provider: String::new(),
                target_lang: lang_opt,
                lines: Vec::new(),
                error: Some("Nenhuma música tocando no momento".to_string()),
            };
        }

        if let Some(cached) = self.cache.read().get(&track_key).cloned() {
            return cached;
        }

        let duration_secs = duration_ms.filter(|&d| d > 0).map(|d| (d + 500) / 1000);

        let mut payload = LyricsPayload {
            track_key: track_key.clone(),
            title: clean_title.clone(),
            artist: clean_artist.clone(),
            synced: false,
            instrumental: false,
            provider: String::new(),
            target_lang: lang_opt.clone(),
            lines: Vec::new(),
            error: None,
        };

        let mut found = false;
        let lrc_item = match self
            .fetch_lrclib_get(&clean_title, &clean_artist, album, duration_secs)
            .await
        {
            Some(item) => Some(item),
            None => {
                self.fetch_lrclib_search(&clean_title, &clean_artist, duration_secs)
                    .await
            }
        };

        if let Some(item) = lrc_item {
            if item.instrumental == Some(true) {
                payload.instrumental = true;
                payload.provider = "LRCLIB".to_string();
                found = true;
            } else if let Some(ref synced) = item.synced_lyrics {
                let parsed = parse_lrc(synced);
                if !parsed.is_empty() {
                    payload.synced = true;
                    payload.provider = "LRCLIB".to_string();
                    payload.lines = parsed;
                    found = true;
                }
            } else if let Some(ref plain) = item.plain_lyrics {
                let parsed = plain_to_lines(plain);
                if parsed.iter().any(|l| !l.text.is_empty()) {
                    payload.synced = false;
                    payload.provider = "LRCLIB".to_string();
                    payload.lines = parsed;
                    found = true;
                }
            }
        }

        if !found {
            if let Some(plain) = self.fetch_lyrics_ovh(&clean_title, &clean_artist).await {
                let parsed = plain_to_lines(&plain);
                if parsed.iter().any(|l| !l.text.is_empty()) {
                    payload.synced = false;
                    payload.provider = "Lyrics.ovh".to_string();
                    payload.lines = parsed;
                    found = true;
                }
            }
        }

        if !found {
            payload.error = Some("Letra não encontrada para esta faixa.".to_string());
            return payload;
        }

        let should_cache = if let Some(ref lang) = lang_opt {
            if !payload.instrumental && !payload.lines.is_empty() {
                let (translated_count, detected_src) =
                    self.translate_lines(&mut payload.lines, lang).await;
                let same_lang = detected_src
                    .as_deref()
                    .map(|d| langs_match(d, lang))
                    .unwrap_or(false);
                translated_count > 0 || same_lang
            } else {
                true
            }
        } else {
            true
        };

        if should_cache {
            self.cache.write().insert(track_key, payload.clone());
        }
        payload
    }
}

#[cfg(test)]
mod tests {
    use super::{
        apply_chunk_translations, form_encode_component, langs_match, normalize_track_meta,
        parse_clients5_response, parse_lrc, LyricsLine,
    };

    #[test]
    fn normalize_cleans_yt_music_metadata() {
        let (t, a) = normalize_track_meta(
            "Blinding Lights (Official Video) [HD]",
            "The Weeknd - Topic",
        );
        assert_eq!(t, "Blinding Lights");
        assert_eq!(a, "The Weeknd");

        let (t2, a2) = normalize_track_meta("Daft Punk - One More Time (Official Audio)", "");
        assert_eq!(t2, "One More Time");
        assert_eq!(a2, "Daft Punk");

        let (t3, a3) = normalize_track_meta("Starboy (Remastered 2023)", "TheWeekndVEVO");
        assert_eq!(t3, "Starboy");
        assert_eq!(a3, "TheWeeknd");
    }

    #[test]
    fn parse_lrc_handles_multi_timestamps_and_sorts() {
        let raw = "[ti:Test]\n[00:12.50][01:02.00]Chorus line\n[00:05.250]Intro line\n";
        let lines = parse_lrc(raw);
        assert_eq!(lines.len(), 3);
        assert_eq!(lines[0].time_ms, Some(5_250));
        assert_eq!(lines[0].text, "Intro line");
        assert_eq!(lines[1].time_ms, Some(12_500));
        assert_eq!(lines[1].text, "Chorus line");
        assert_eq!(lines[2].time_ms, Some(62_000));
        assert_eq!(lines[2].text, "Chorus line");
    }

    #[test]
    fn langs_match_compares_base_subtags() {
        assert!(langs_match("pt", "pt-BR"));
        assert!(langs_match("pt", "pt_br"));
        assert!(langs_match("en-US", "en"));
        assert!(langs_match("  EN_gb ", "en-US"));
        assert!(!langs_match("es", "pt"));
        assert!(!langs_match("", "pt"));
        assert!(!langs_match("pt", ""));
    }

    #[test]
    fn apply_chunk_translations_filters_identical_and_blank_parts() {
        let mut lines = vec![
            LyricsLine {
                time_ms: Some(1000),
                text: "Hello world".to_string(),
                translation: None,
            },
            LyricsLine {
                time_ms: Some(2000),
                text: "Baby!".to_string(),
                translation: None,
            },
            LyricsLine {
                time_ms: Some(3000),
                text: "Good night".to_string(),
                translation: None,
            },
            LyricsLine {
                time_ms: Some(4000),
                text: "See you soon".to_string(),
                translation: None,
            },
        ];

        let count = apply_chunk_translations(
            &mut lines,
            &[0, 1, 2, 3],
            &["  Olá mundo  ", "baby", "   ", "Até logo"],
        );

        assert_eq!(count, 2);
        assert_eq!(lines[0].translation.as_deref(), Some("Olá mundo"));
        assert_eq!(lines[1].translation, None);
        assert_eq!(lines[2].translation, None);
        assert_eq!(lines[3].translation.as_deref(), Some("Até logo"));

        // Mismatched length must assign nothing
        let count_mismatch =
            apply_chunk_translations(&mut lines, &[0, 1], &["Only one"]);
        assert_eq!(count_mismatch, 0);
    }

    #[test]
    fn parse_clients5_response_handles_all_shapes() {
        // Multi-line pairs
        let multi = serde_json::json!([["Olá mundo", "en"], ["Tudo bem", "en"]]);
        assert_eq!(
            parse_clients5_response(&multi, 2),
            Some((
                vec!["Olá mundo".to_string(), "Tudo bem".to_string()],
                Some("en".to_string())
            ))
        );

        // Single-line flat pair
        let single_pair = serde_json::json!(["Olá mundo", "en"]);
        assert_eq!(
            parse_clients5_response(&single_pair, 1),
            Some((vec!["Olá mundo".to_string()], Some("en".to_string())))
        );

        // Single-line nested pair
        let single_nested = serde_json::json!([["Olá mundo", "en"]]);
        assert_eq!(
            parse_clients5_response(&single_nested, 1),
            Some((vec!["Olá mundo".to_string()], Some("en".to_string())))
        );

        // Flat string array
        let flat = serde_json::json!(["Olá", "Mundo", "Hoje"]);
        assert_eq!(
            parse_clients5_response(&flat, 3),
            Some((
                vec!["Olá".to_string(), "Mundo".to_string(), "Hoje".to_string()],
                None
            ))
        );
    }

    #[test]
    fn form_encode_component_encodes_reserved_and_utf8() {
        assert_eq!(form_encode_component("a&b=c+d"), "a%26b%3Dc%2Bd");
        assert_eq!(form_encode_component("olá mundo!"), "ol%C3%A1%20mundo%21");
        assert_eq!(form_encode_component("line1\nline2?#%"), "line1%0Aline2%3F%23%25");
        assert_eq!(form_encode_component("safe-_.~123"), "safe-_.~123");
    }
}
