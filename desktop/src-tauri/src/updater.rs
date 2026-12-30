use crate::state::UpdateCheckResult;
use serde::Deserialize;
use sha2::{Digest, Sha256};
use std::fs;
use std::path::PathBuf;
use std::process::Command;
use std::time::Duration;

pub const DEFAULT_GITHUB_REPO: &str = "oooohber/soundflow";
const LEGACY_PLACEHOLDER_REPO: &str = "SEU_USUARIO/SEU_REPO";
const USER_AGENT: &str = "SoundFlow-Updater";
const GITHUB_ACCEPT: &str = "application/vnd.github+json";

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum UpdateSource {
    GitHubReleases { api_url: String },
    CustomManifest { url: String },
}

#[derive(Debug, Clone, Deserialize)]
pub struct GitHubReleaseAsset {
    pub name: String,
    pub browser_download_url: String,
    #[serde(default)]
    pub digest: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
struct GitHubReleaseResponse {
    tag_name: String,
    #[serde(default)]
    body: String,
    #[serde(default)]
    assets: Vec<GitHubReleaseAsset>,
}

#[derive(Debug, Deserialize)]
struct DesktopManifest {
    version: String,
    #[serde(default)]
    notes: String,
    url: String,
    #[serde(default)]
    sha256: Option<String>,
}

fn parse_semver(v: &str) -> (u32, u32, u32) {
    let clean = v
        .trim()
        .trim_start_matches(['v', 'V'])
        .split(['-', '+'])
        .next()
        .unwrap_or("");
    let mut parts = clean.split('.');
    let major = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
    let minor = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
    let patch = parts.next().and_then(|s| s.parse().ok()).unwrap_or(0);
    (major, minor, patch)
}

pub fn is_newer_version(current: &str, latest: &str) -> bool {
    parse_semver(latest) > parse_semver(current)
}

fn is_valid_github_segment(segment: &str) -> bool {
    !segment.is_empty()
        && segment != "."
        && segment != ".."
        && segment
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'.' || b == b'-')
}

fn is_github_host(host: &str) -> bool {
    let lower = host.to_ascii_lowercase();
    lower == "github.com" || lower == "www.github.com" || lower == "api.github.com"
}

fn extract_url_host_and_port(rest: &str) -> Option<(&str, Option<u16>)> {
    let authority = rest.split(['/', '?', '#']).next()?;
    if authority.is_empty() || authority.contains('@') {
        return None;
    }
    if let Some(after_open) = authority.strip_prefix('[') {
        let end = after_open.find(']')?;
        let host = &authority[..=end + 1];
        let tail = &after_open[end + 1..];
        let port = if tail.is_empty() {
            None
        } else {
            let p = tail.strip_prefix(':')?;
            if p.is_empty() || !p.bytes().all(|b| b.is_ascii_digit()) {
                return None;
            }
            Some(p.parse().ok()?)
        };
        Some((host, port))
    } else {
        let mut parts = authority.split(':');
        let host = parts.next()?;
        if host.is_empty() {
            return None;
        }
        let port = if let Some(p) = parts.next() {
            if p.is_empty() || !p.bytes().all(|b| b.is_ascii_digit()) {
                return None;
            }
            Some(p.parse().ok()?)
        } else {
            None
        };
        if parts.next().is_some() {
            return None;
        }
        Some((host, port))
    }
}

fn extract_url_host(rest: &str) -> Option<&str> {
    extract_url_host_and_port(rest).map(|(host, _)| host)
}

fn extract_url_path_query_frag(rest: &str) -> (&str, &str, &str) {
    let authority_end = rest.find(['/', '?', '#']).unwrap_or(rest.len());
    let tail = &rest[authority_end..];
    let frag_start = tail.find('#').unwrap_or(tail.len());
    let frag = &tail[frag_start..];
    let before_frag = &tail[..frag_start];
    let query_start = before_frag.find('?').unwrap_or(before_frag.len());
    let query = &before_frag[query_start..];
    let path = &before_frag[..query_start];
    (path, query, frag)
}

fn is_loopback_or_private_host(host: &str) -> bool {
    let lower = host.to_ascii_lowercase();
    if lower == "localhost"
        || (lower.ends_with(".local") && lower.len() > ".local".len())
        || lower == "[::1]"
    {
        return true;
    }
    if let Ok(v4) = lower.parse::<std::net::Ipv4Addr>() {
        let octets = v4.octets();
        return octets[0] == 127
            || octets[0] == 10
            || (octets[0] == 192 && octets[1] == 168)
            || (octets[0] == 172 && (16..=31).contains(&octets[1]));
    }
    false
}

pub fn is_https_url(raw: &str) -> bool {
    if raw.chars().any(|c| c.is_ascii_control()) {
        return false;
    }
    let trimmed = raw.trim();
    if trimmed.is_empty() || trimmed.chars().any(|c| c.is_whitespace()) {
        return false;
    }
    if trimmed.len() >= 8 && trimmed[..8].eq_ignore_ascii_case("https://") {
        return extract_url_host(&trimmed[8..]).is_some();
    }
    false
}

pub fn is_allowed_update_url(raw: &str) -> bool {
    if raw.chars().any(|c| c.is_ascii_control()) {
        return false;
    }
    let trimmed = raw.trim();
    if trimmed.is_empty() || trimmed.chars().any(|c| c.is_whitespace()) {
        return false;
    }
    let lower = trimmed.to_ascii_lowercase();
    if lower.starts_with("https://") {
        return extract_url_host(&trimmed[8..]).is_some();
    }
    if lower.starts_with("http://") {
        let Some(host) = extract_url_host(&trimmed[7..]) else {
            return false;
        };
        return is_loopback_or_private_host(host);
    }
    false
}

pub fn resolve_update_source(raw: &str) -> Result<UpdateSource, String> {
    if raw.chars().any(|c| c.is_ascii_control()) {
        return Err("Fonte de atualização inválida.".to_string());
    }
    let trimmed = raw.trim();
    if trimmed.is_empty() || trimmed.eq_ignore_ascii_case(LEGACY_PLACEHOLDER_REPO) {
        return Ok(UpdateSource::GitHubReleases {
            api_url: format!(
                "https://api.github.com/repos/{}/releases/latest",
                DEFAULT_GITHUB_REPO
            ),
        });
    }
    if trimmed.chars().any(|c| c.is_whitespace()) {
        return Err("Fonte de atualização inválida: não use espaços.".to_string());
    }

    if !trimmed.contains("://") {
        if trimmed.contains('?') || trimmed.contains('#') {
            return Err("Repositório GitHub inválido: use o formato usuario/repo.".to_string());
        }
        let mut parts = trimmed.split('/');
        let (Some(owner), Some(repo), None) = (parts.next(), parts.next(), parts.next()) else {
            return Err("Repositório GitHub inválido: use o formato usuario/repo.".to_string());
        };
        if !is_valid_github_segment(owner) || !is_valid_github_segment(repo) {
            return Err("Repositório GitHub inválido: use o formato usuario/repo.".to_string());
        }
        return Ok(UpdateSource::GitHubReleases {
            api_url: format!(
                "https://api.github.com/repos/{}/{}/releases/latest",
                owner, repo
            ),
        });
    }

    let lower = trimmed.to_ascii_lowercase();
    if lower.starts_with("http://") {
        let Some((host, _)) = extract_url_host_and_port(&trimmed[7..]) else {
            return Err("URL inválida.".to_string());
        };
        if is_github_host(host) {
            return Err("URL do GitHub bloqueada: use https://.".to_string());
        }
        if is_loopback_or_private_host(host) {
            return Ok(UpdateSource::CustomManifest {
                url: trimmed.to_string(),
            });
        }
        return Err(
            "URL do manifesto bloqueada: use usuario/repo (GitHub), https:// ou http:// apenas em rede local/loopback."
                .to_string(),
        );
    }

    if lower.starts_with("https://") {
        let rest = &trimmed[8..];
        let Some((host, port)) = extract_url_host_and_port(rest) else {
            return Err("URL inválida.".to_string());
        };
        let host_lower = host.to_ascii_lowercase();
        let (path, query, frag) = extract_url_path_query_frag(rest);

        if host_lower == "github.com" || host_lower == "www.github.com" {
            if port.is_some() && port != Some(443) {
                return Err("URL do GitHub inválida.".to_string());
            }
            let trimmed_path = path.trim_end_matches('/');
            let normalized = trimmed_path
                .strip_suffix("/releases/latest")
                .or_else(|| trimmed_path.strip_suffix("/releases"))
                .unwrap_or(trimmed_path)
                .trim_start_matches('/');
            let parts: Vec<&str> = if normalized.is_empty() {
                Vec::new()
            } else {
                normalized.split('/').collect()
            };
            if parts.iter().any(|p| *p == "." || *p == "..") {
                return Err("URL do GitHub inválida.".to_string());
            }
            if parts.len() == 2 && query.is_empty() && frag.is_empty() {
                let owner = parts[0];
                let repo = parts[1].strip_suffix(".git").unwrap_or(parts[1]);
                if !is_valid_github_segment(owner) || !is_valid_github_segment(repo) {
                    return Err("URL do GitHub inválida.".to_string());
                }
                return Ok(UpdateSource::GitHubReleases {
                    api_url: format!(
                        "https://api.github.com/repos/{}/{}/releases/latest",
                        owner, repo
                    ),
                });
            }
            if parts.len() < 3 {
                return Err("URL do GitHub inválida: informe usuario/repo.".to_string());
            }
        }

        if host_lower == "api.github.com" {
            if port.is_some() && port != Some(443) {
                return Err("URL da API do GitHub inválida.".to_string());
            }
            let trimmed_path = path.trim_matches('/');
            let parts: Vec<&str> = if trimmed_path.is_empty() {
                Vec::new()
            } else {
                trimmed_path.split('/').collect()
            };
            if parts.iter().any(|p| *p == "." || *p == "..") {
                return Err("URL da API do GitHub inválida.".to_string());
            }
            if parts.len() == 5
                && parts[0] == "repos"
                && parts[3] == "releases"
                && parts[4] == "latest"
            {
                let owner = parts[1];
                let repo = parts[2];
                if !is_valid_github_segment(owner) || !is_valid_github_segment(repo) {
                    return Err("URL da API do GitHub inválida.".to_string());
                }
                return Ok(UpdateSource::GitHubReleases {
                    api_url: format!(
                        "https://api.github.com/repos/{}/{}/releases/latest",
                        owner, repo
                    ),
                });
            }
        }

        return Ok(UpdateSource::CustomManifest {
            url: trimmed.to_string(),
        });
    }

    Err(
        "URL do manifesto bloqueada: use usuario/repo (GitHub), https:// ou http:// apenas em rede local/loopback."
            .to_string(),
    )
}

pub fn is_valid_sha256_hex(s: &str) -> bool {
    s.len() == 64 && s.bytes().all(|b| b.is_ascii_hexdigit())
}

pub fn extract_sha256_from_digest(digest: Option<&str>) -> Option<String> {
    let trimmed = digest?.trim();
    let candidate = if trimmed.len() >= 7 && trimmed[..7].eq_ignore_ascii_case("sha256:") {
        trimmed[7..].trim()
    } else {
        trimmed
    };
    if is_valid_sha256_hex(candidate) {
        Some(candidate.to_ascii_lowercase())
    } else {
        None
    }
}

pub fn extract_sha256_from_sums(sums_text: &str, asset_name: &str) -> Option<String> {
    let target = asset_name
        .trim()
        .strip_prefix("./")
        .unwrap_or(asset_name.trim())
        .to_ascii_lowercase();

    let lines: Vec<&str> = sums_text
        .strip_prefix('\u{FEFF}')
        .unwrap_or(sums_text)
        .lines()
        .map(str::trim)
        .filter(|l| !l.is_empty() && !l.starts_with('#'))
        .collect();

    for line in &lines {
        if let Some(ws_idx) = line.find(char::is_whitespace) {
            let hash_part = &line[..ws_idx];
            let file_raw = line[ws_idx..].trim();
            let file_no_star = file_raw.strip_prefix('*').unwrap_or(file_raw);
            let file_clean = file_no_star
                .strip_prefix("./")
                .unwrap_or(file_no_star)
                .to_ascii_lowercase();
            if is_valid_sha256_hex(hash_part) && file_clean == target {
                return Some(hash_part.to_ascii_lowercase());
            }
        }
    }

    if lines.len() == 1 && is_valid_sha256_hex(lines[0]) {
        return Some(lines[0].to_ascii_lowercase());
    }
    None
}

pub fn select_desktop_asset(assets: &[GitHubReleaseAsset]) -> Option<&GitHubReleaseAsset> {
    if let Some(preferred) = assets.iter().find(|a| {
        let lower = a.name.to_ascii_lowercase();
        lower.starts_with("soundflow_") && lower.ends_with("_x64-setup.exe")
    }) {
        return Some(preferred);
    }
    if let Some(setup_exe) = assets.iter().find(|a| {
        let lower = a.name.to_ascii_lowercase();
        lower.ends_with(".exe") && lower.contains("setup")
    }) {
        return Some(setup_exe);
    }
    assets
        .iter()
        .find(|a| a.name.to_ascii_lowercase().ends_with(".exe"))
}

fn find_checksum_asset<'a>(
    assets: &'a [GitHubReleaseAsset],
    target_asset_name: &str,
) -> Option<&'a GitHubReleaseAsset> {
    let exact = format!("{}.sha256", target_asset_name.to_ascii_lowercase());
    assets
        .iter()
        .find(|a| a.name.to_ascii_lowercase() == exact)
        .or_else(|| {
            assets
                .iter()
                .find(|a| a.name.to_ascii_lowercase() == "sha256sums.txt")
        })
        .or_else(|| {
            assets
                .iter()
                .find(|a| a.name.to_ascii_lowercase() == "checksums.txt")
        })
}

pub fn sha256_hex(bytes: &[u8]) -> String {
    let mut hasher = Sha256::new();
    hasher.update(bytes);
    let digest = hasher.finalize();
    let mut out = String::with_capacity(digest.len() * 2);
    for b in digest {
        out.push_str(&format!("{:02x}", b));
    }
    out
}

pub async fn check_desktop_update(manifest_url: &str) -> Result<UpdateCheckResult, String> {
    let source = resolve_update_source(manifest_url)?;

    let client = reqwest::Client::builder()
        .timeout(Duration::from_secs(8))
        .build()
        .map_err(|e| format!("Falha ao inicializar HTTP: {}", e))?;

    let current = env!("CARGO_PKG_VERSION").to_string();

    match source {
        UpdateSource::GitHubReleases { api_url } => {
            let resp = client
                .get(&api_url)
                .header(reqwest::header::USER_AGENT, USER_AGENT)
                .header(reqwest::header::ACCEPT, GITHUB_ACCEPT)
                .send()
                .await
                .map_err(|e| format!("Não foi possível conectar ao GitHub: {}", e))?;

            if !resp.status().is_success() {
                if resp.status().as_u16() == 404 {
                    return Err(
                        "Nenhuma release publicada encontrada no repositório (HTTP 404)."
                            .to_string(),
                    );
                }
                return Err(format!("GitHub retornou HTTP {}", resp.status()));
            }

            let release: GitHubReleaseResponse = resp
                .json()
                .await
                .map_err(|e| format!("Resposta da release GitHub inválida: {}", e))?;

            let latest_version = release
                .tag_name
                .trim()
                .trim_start_matches(['v', 'V'])
                .to_string();
            if latest_version.is_empty() {
                return Err("Release do GitHub sem tag_name válido.".to_string());
            }

            let asset = select_desktop_asset(&release.assets)
                .ok_or_else(|| "Nenhum instalador .exe encontrado na release.".to_string())?;

            let download_url = asset.browser_download_url.trim().to_string();
            if !is_https_url(&download_url) {
                return Err("URL do instalador no GitHub bloqueada: use https://.".to_string());
            }

            let update_available = is_newer_version(&current, &latest_version);
            let mut sha256 = extract_sha256_from_digest(asset.digest.as_deref());

            if update_available && sha256.is_none() {
                if let Some(checksum_asset) = find_checksum_asset(&release.assets, &asset.name) {
                    let checksum_url = checksum_asset.browser_download_url.trim();
                    if !is_https_url(checksum_url) {
                        return Err(
                            "URL de checksums no GitHub bloqueada: use https://.".to_string()
                        );
                    }
                    let sums_resp = client
                        .get(checksum_url)
                        .header(reqwest::header::USER_AGENT, USER_AGENT)
                        .send()
                        .await
                        .map_err(|e| format!("Falha ao baixar checksums: {}", e))?;
                    if !sums_resp.status().is_success() {
                        return Err(format!(
                            "Falha ao baixar checksums (HTTP {})",
                            sums_resp.status()
                        ));
                    }
                    let sums_text = sums_resp
                        .text()
                        .await
                        .map_err(|e| format!("Falha ao ler checksums: {}", e))?;
                    sha256 = extract_sha256_from_sums(&sums_text, &asset.name);
                }
            }

            Ok(UpdateCheckResult {
                current_version: current,
                latest_version,
                update_available,
                notes: release.body,
                download_url,
                sha256,
            })
        }
        UpdateSource::CustomManifest { url } => {
            let resp = client
                .get(&url)
                .header(reqwest::header::USER_AGENT, USER_AGENT)
                .send()
                .await
                .map_err(|e| format!("Não foi possível conectar ao servidor: {}", e))?;

            if !resp.status().is_success() {
                return Err(format!("Servidor retornou HTTP {}", resp.status()));
            }

            let manifest: DesktopManifest = resp
                .json()
                .await
                .map_err(|e| format!("Manifesto JSON inválido: {}", e))?;

            let update_available = is_newer_version(&current, &manifest.version);

            Ok(UpdateCheckResult {
                current_version: current,
                latest_version: manifest.version,
                update_available,
                notes: manifest.notes,
                download_url: manifest.url,
                sha256: manifest.sha256,
            })
        }
    }
}

pub async fn download_and_launch_update(
    download_url: &str,
    expected_sha256: Option<&str>,
) -> Result<PathBuf, String> {
    let trimmed = download_url.trim();
    if !is_allowed_update_url(trimmed) {
        return Err(
            "URL de download bloqueada: use https:// (ou http:// apenas em rede local/loopback)."
                .to_string(),
        );
    }

    let expected = expected_sha256
        .map(str::trim)
        .filter(|s| is_valid_sha256_hex(s))
        .ok_or_else(|| "Atualização bloqueada: manifesto sem hash SHA-256 válido.".to_string())?;

    let client = reqwest::Client::builder()
        .timeout(Duration::from_secs(120))
        .build()
        .map_err(|e| format!("Falha ao inicializar download: {}", e))?;

    let resp = client
        .get(trimmed)
        .header(reqwest::header::USER_AGENT, USER_AGENT)
        .send()
        .await
        .map_err(|e| format!("Erro ao baixar atualização: {}", e))?;

    if !resp.status().is_success() {
        return Err(format!("Falha no download (HTTP {})", resp.status()));
    }

    let bytes = resp
        .bytes()
        .await
        .map_err(|e| format!("Erro ao ler instalador: {}", e))?;

    let actual = sha256_hex(&bytes);
    if !actual.eq_ignore_ascii_case(expected) {
        return Err("Falha na verificação SHA-256 do instalador".to_string());
    }

    let path = std::env::temp_dir().join(format!("SoundFlow-Update-{}.exe", uuid::Uuid::new_v4()));
    fs::write(&path, &bytes).map_err(|e| format!("Falha ao salvar instalador: {}", e))?;

    Command::new(&path)
        .spawn()
        .map_err(|e| format!("Falha ao executar instalador: {}", e))?;

    Ok(path)
}

#[cfg(test)]
mod tests {
    use super::{
        extract_sha256_from_digest, extract_sha256_from_sums, is_allowed_update_url,
        is_newer_version, is_valid_sha256_hex, resolve_update_source, select_desktop_asset,
        sha256_hex, GitHubReleaseAsset, UpdateSource, DEFAULT_GITHUB_REPO,
    };

    const VALID_HASH: &str = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
    const OTHER_HASH: &str = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

    #[test]
    fn semver_comparison_handles_v_prefix_and_prerelease() {
        assert!(is_newer_version("0.2.0", "0.2.1"));
        assert!(is_newer_version("0.2.0", "v0.3.0"));
        assert!(is_newer_version("0.9.9", "1.0.0"));
        assert!(!is_newer_version("0.2.0", "0.2.0"));
        assert!(!is_newer_version("0.3.0", "0.2.9"));
        assert!(!is_newer_version("0.2.0", "0.2.0-beta.1"));
        assert!(!is_newer_version("1.0.0", "v1.0-beta.1"));
    }

    #[test]
    fn sha256_hex_matches_known_digest() {
        assert_eq!(sha256_hex(b""), OTHER_HASH);
        assert_eq!(sha256_hex(b"abc"), VALID_HASH);
    }

    #[test]
    fn allowed_update_url_enforces_https_and_local_http_only() {
        assert!(is_allowed_update_url(
            "https://updates.soundflow.app/manifest.json"
        ));
        assert!(is_allowed_update_url(
            "https://example.com:8443/SoundFlow.exe"
        ));
        assert!(is_allowed_update_url("http://localhost:8080/manifest.json"));
        assert!(is_allowed_update_url("http://studio.local/update.json"));
        assert!(is_allowed_update_url("http://127.0.0.1:9000/manifest.json"));
        assert!(is_allowed_update_url("http://10.0.0.5/manifest.json"));
        assert!(is_allowed_update_url("http://192.168.15.10/manifest.json"));
        assert!(is_allowed_update_url("http://172.16.0.1/manifest.json"));
        assert!(is_allowed_update_url("http://172.31.255.254/manifest.json"));
        assert!(is_allowed_update_url("http://[::1]:8080/manifest.json"));

        assert!(!is_allowed_update_url(""));
        assert!(!is_allowed_update_url("http://example.com/manifest.json"));
        assert!(!is_allowed_update_url("http://172.15.0.1/manifest.json"));
        assert!(!is_allowed_update_url("http://172.32.0.1/manifest.json"));
        assert!(!is_allowed_update_url("file:///C:/temp/evil.exe"));
        assert!(!is_allowed_update_url("ftp://example.com/update.exe"));
        assert!(!is_allowed_update_url("https://"));
        assert!(!is_allowed_update_url("https://bad host.com/manifest.json"));
        assert!(!is_allowed_update_url("https://ok.com/a\nb"));
        assert!(!is_allowed_update_url("https://trusted.com@evil.com/x.exe"));
    }

    #[test]
    fn valid_sha256_hex_checks_length_and_charset() {
        assert!(is_valid_sha256_hex(VALID_HASH));
        assert!(is_valid_sha256_hex(&VALID_HASH.to_ascii_uppercase()));
        assert!(!is_valid_sha256_hex(""));
        assert!(!is_valid_sha256_hex("abcd"));
        assert!(!is_valid_sha256_hex(
            "za7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        ));
        assert!(!is_valid_sha256_hex(
            " ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015a"
        ));
    }

    #[test]
    fn resolve_update_source_normalizes_github_and_custom_urls() {
        let default_api = format!(
            "https://api.github.com/repos/{}/releases/latest",
            DEFAULT_GITHUB_REPO
        );
        assert_eq!(
            resolve_update_source("").unwrap(),
            UpdateSource::GitHubReleases {
                api_url: default_api.clone()
            }
        );
        assert_eq!(
            resolve_update_source("   ").unwrap(),
            UpdateSource::GitHubReleases {
                api_url: default_api
            }
        );
        assert_eq!(
            resolve_update_source("heber-dev/soundflow.app").unwrap(),
            UpdateSource::GitHubReleases {
                api_url: "https://api.github.com/repos/heber-dev/soundflow.app/releases/latest"
                    .to_string()
            }
        );
        for input in [
            "https://github.com/acme/soundflow",
            "https://github.com/acme/soundflow/",
            "https://github.com/acme/soundflow.git",
            "https://github.com/acme/soundflow/releases",
            "https://github.com/acme/soundflow/releases/",
            "https://github.com/acme/soundflow/releases/latest",
            "https://github.com/acme/soundflow/releases/latest/",
            "https://api.github.com/repos/acme/soundflow/releases/latest",
            "https://api.github.com/repos/acme/soundflow/releases/latest/",
        ] {
            assert_eq!(
                resolve_update_source(input).unwrap(),
                UpdateSource::GitHubReleases {
                    api_url: "https://api.github.com/repos/acme/soundflow/releases/latest"
                        .to_string()
                },
                "failed for input: {}",
                input
            );
        }

        assert_eq!(
            resolve_update_source("https://updates.soundflow.app/desktop-latest.json").unwrap(),
            UpdateSource::CustomManifest {
                url: "https://updates.soundflow.app/desktop-latest.json".to_string()
            }
        );
        assert_eq!(
            resolve_update_source("http://192.168.15.10:8080/desktop-latest.json").unwrap(),
            UpdateSource::CustomManifest {
                url: "http://192.168.15.10:8080/desktop-latest.json".to_string()
            }
        );
    }

    #[test]
    fn resolve_update_source_blocks_insecure_github_and_invalid_inputs() {
        for bad in [
            "http://github.com/acme/soundflow",
            "http://github.com/acme/soundflow/releases/latest",
            "http://api.github.com/repos/acme/soundflow/releases/latest",
            "http://example.com/desktop-latest.json",
            "../soundflow",
            "acme/..",
            "./soundflow",
            "acme/.",
            "acme/repo/extra",
            "acme/repo?foo=bar",
            "acme/repo#frag",
            "https://github.com/../soundflow",
            "https://github.com/acme/..",
            "https://github.com/acme/.",
            "https://github.com/user@evil/repo",
            "https://api.github.com/repos/acme/../releases/latest",
            "https://api.github.com/repos/user@evil/repo/releases/latest",
            "ftp://example.com/manifest.json",
        ] {
            assert!(
                resolve_update_source(bad).is_err(),
                "expected rejection for input: {}",
                bad
            );
        }
    }

    #[test]
    fn select_desktop_asset_prefers_x64_setup_installer() {
        let mk = |name: &str| GitHubReleaseAsset {
            name: name.to_string(),
            browser_download_url: format!(
                "https://github.com/acme/soundflow/releases/download/v0.3.0/{}",
                name
            ),
            digest: None,
        };
        let assets = vec![
            mk("SHA256SUMS.txt"),
            mk("SoundFlow-0.3.0-release.apk"),
            mk("SoundFlow-portable.exe"),
            mk("SoundFlow_setup_helper.exe"),
            mk("SoundFlow_0.3.0_x64-setup.exe"),
        ];
        assert_eq!(
            select_desktop_asset(&assets).unwrap().name,
            "SoundFlow_0.3.0_x64-setup.exe"
        );

        let fallback_setup = vec![mk("OtherTool.exe"), mk("MyApp-Setup.exe")];
        assert_eq!(
            select_desktop_asset(&fallback_setup).unwrap().name,
            "MyApp-Setup.exe"
        );

        let fallback_any = vec![mk("SHA256SUMS.txt"), mk("SoundFlow.exe")];
        assert_eq!(
            select_desktop_asset(&fallback_any).unwrap().name,
            "SoundFlow.exe"
        );

        let no_exe = vec![mk("SoundFlow-0.3.0-release.apk"), mk("SHA256SUMS.txt")];
        assert!(select_desktop_asset(&no_exe).is_none());
    }

    #[test]
    fn extract_sha256_from_digest_supports_prefix_and_bare_hex() {
        assert_eq!(
            extract_sha256_from_digest(Some(&format!("sha256:{}", VALID_HASH))),
            Some(VALID_HASH.to_string())
        );
        assert_eq!(
            extract_sha256_from_digest(Some(&format!(
                "SHA256:{}",
                VALID_HASH.to_ascii_uppercase()
            ))),
            Some(VALID_HASH.to_string())
        );
        assert_eq!(
            extract_sha256_from_digest(Some(VALID_HASH)),
            Some(VALID_HASH.to_string())
        );
        assert_eq!(extract_sha256_from_digest(Some("sha256:invalid")), None);
        assert_eq!(extract_sha256_from_digest(Some("md5:abc")), None);
        assert_eq!(extract_sha256_from_digest(None), None);
    }

    #[test]
    fn extract_sha256_from_sums_parses_gnu_and_bare_formats() {
        let multi = format!(
            "\u{FEFF}# Release checksums\r\n{}  SoundFlow-0.8.2-release.apk\r\n{} *./SoundFlow_0.2.0_x64-setup.exe\r\n",
            OTHER_HASH,
            VALID_HASH.to_ascii_uppercase()
        );
        assert_eq!(
            extract_sha256_from_sums(&multi, "SoundFlow_0.2.0_x64-setup.exe"),
            Some(VALID_HASH.to_string())
        );
        assert_eq!(
            extract_sha256_from_sums(&multi, "soundflow-0.8.2-release.apk"),
            Some(OTHER_HASH.to_string())
        );
        assert_eq!(extract_sha256_from_sums(&multi, "missing.exe"), None);

        let single_space = format!("{} SoundFlow_0.2.0_x64-setup.exe\n", VALID_HASH);
        assert_eq!(
            extract_sha256_from_sums(&single_space, "SoundFlow_0.2.0_x64-setup.exe"),
            Some(VALID_HASH.to_string())
        );

        let bare = format!("  {}\n", VALID_HASH.to_ascii_uppercase());
        assert_eq!(
            extract_sha256_from_sums(&bare, "SoundFlow_0.2.0_x64-setup.exe"),
            Some(VALID_HASH.to_string())
        );

        let multi_bare = format!("{}\n{}\n", VALID_HASH, OTHER_HASH);
        assert_eq!(
            extract_sha256_from_sums(&multi_bare, "SoundFlow_0.2.0_x64-setup.exe"),
            None
        );

        let bad_hash = "notahash  SoundFlow_0.2.0_x64-setup.exe\n";
        assert_eq!(
            extract_sha256_from_sums(bad_hash, "SoundFlow_0.2.0_x64-setup.exe"),
            None
        );
    }

    #[test]
    fn legacy_placeholder_repo_migrates_to_default() {
        let expected = UpdateSource::GitHubReleases {
            api_url: "https://api.github.com/repos/oooohber/soundflow/releases/latest".to_string(),
        };
        assert_eq!(resolve_update_source("").unwrap(), expected);
        assert_eq!(resolve_update_source("SEU_USUARIO/SEU_REPO").unwrap(), expected);
        assert_eq!(resolve_update_source("seu_usuario/seu_repo").unwrap(), expected);
    }
}
