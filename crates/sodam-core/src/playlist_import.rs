//! 外部歌单解析与汽水曲库匹配评分。
//!
//! 支持：
//! 1. 网易云音乐歌单链接 / 分享文案（自动补全未登录被截断的 `trackIds` 全量曲目）；
//! 2. QQ 音乐歌单公开链接；
//! 3. 纯文本 / CSV / JSON 曲目清单（`歌名 - 歌手` 等多格式兼容）。

use anyhow::{bail, Context, Result};
use serde::Deserialize;
use std::time::Duration;

/// 解析得到的单首外部曲目线索。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ImportedSourceTrack {
    pub title: String,
    pub artists: Vec<String>,
    pub duration_ms: i64,
}

/// 解析外部歌单输入（链接/口令/文本）后的结果。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ImportedPlaylistSource {
    pub source_name: String,
    pub playlist_title: String,
    pub tracks: Vec<ImportedSourceTrack>,
}

/// 匹配分级：`Exact` 可直接默认勾选；`Fuzzy` 提示用户核对候选；`None` 未命中。
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
pub enum ImportMatchTier {
    None,
    Fuzzy,
    Exact,
}

impl ImportMatchTier {
    pub fn as_str(self) -> &'static str {
        match self {
            ImportMatchTier::Exact => "exact",
            ImportMatchTier::Fuzzy => "fuzzy",
            ImportMatchTier::None => "none",
        }
    }
}

/// 自动根据用户输入判定外部歌单链接或纯文本清单并解析出曲目列表。
pub fn parse_import_input(raw: &str) -> Result<ImportedPlaylistSource> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        bail!("请先输入歌单链接、分享文案或歌曲清单");
    }

    if let Some(url) = extract_first_url(trimmed) {
        return fetch_playlist_from_url(&url);
    }

    // 兼容用户只输入纯网易云歌单 ID（全数字 6~15 位）
    if (5..=16).contains(&trimmed.len()) && trimmed.chars().all(|c| c.is_ascii_digit()) {
        return fetch_netease_playlist(trimmed);
    }

    parse_plain_text_playlist(trimmed)
}

fn fetch_playlist_from_url(url: &str) -> Result<ImportedPlaylistSource> {
    let resolved = if is_short_redirect_url(url) {
        resolve_redirect_url(url).unwrap_or_else(|_| url.to_string())
    } else {
        url.to_string()
    };

    if let Some(id) = extract_netease_playlist_id(&resolved) {
        return fetch_netease_playlist(&id);
    }
    if let Some(id) = extract_qq_playlist_id(&resolved) {
        return fetch_qq_playlist(&id);
    }

    bail!(
        "暂不支持该链接格式，请粘贴网易云 / QQ 音乐歌单链接，或改用「纯文本」每行输入 歌名 - 歌手"
    )
}

fn is_short_redirect_url(url: &str) -> bool {
    let lower = url.to_ascii_lowercase();
    lower.contains("163cn.tv/")
        || lower.contains("163.fm/")
        || lower.contains("c6.y.qq.com/")
        || lower.contains("t.cn/")
        || lower.contains("url.cn/")
}

fn resolve_redirect_url(url: &str) -> Result<String> {
    let agent = http_agent();
    let resp = agent
        .get(url)
        .set("User-Agent", BROWSER_UA)
        .call()
        .context("解析短链跳转失败")?;
    Ok(resp.get_url().to_string())
}

fn http_agent() -> ureq::Agent {
    ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(8))
        .timeout_read(Duration::from_secs(12))
        .build()
}

const BROWSER_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";

/// 从文本中提取首个 HTTP/HTTPS URL 并剥离尾部标点。
pub fn extract_first_url(text: &str) -> Option<String> {
    let start = text.find("https://").or_else(|| text.find("http://"))?;
    let tail = &text[start..];
    let raw: String = tail
        .chars()
        .take_while(|c| !c.is_whitespace() && !is_url_terminator(*c))
        .collect();
    if raw.len() > 10 {
        Some(raw)
    } else {
        None
    }
}

fn is_url_terminator(c: char) -> bool {
    matches!(
        c,
        '"' | '\'' | '<' | '>' | '`' | '）' | ')' | ']' | '】' | '》' | '，' | '。' | '！' | '？'
    )
}

/// 解析网易云歌单 ID（支持 `#/playlist?id=`、`/playlist/123/`、`?id=123`）。
pub fn extract_netease_playlist_id(url: &str) -> Option<String> {
    let lower = url.to_ascii_lowercase();
    if !lower.contains("163.com") && !lower.contains("163.fm") {
        return None;
    }
    extract_query_digits(url, "id").or_else(|| extract_path_digits_after(url, "playlist/"))
}

/// 解析 QQ 音乐歌单 ID（支持 `disstid=`、`id=`、`/playlist/123`）。
pub fn extract_qq_playlist_id(url: &str) -> Option<String> {
    let lower = url.to_ascii_lowercase();
    if !lower.contains("qq.com") {
        return None;
    }
    extract_query_digits(url, "id")
        .or_else(|| extract_query_digits(url, "disstid"))
        .or_else(|| extract_path_digits_after(url, "playlist/"))
}

fn extract_query_digits(url: &str, key: &str) -> Option<String> {
    for sep in ['?', '&', '#'] {
        let mut search_from = 0usize;
        while let Some(rel) = url[search_from..].find(sep) {
            let after_sep = search_from + rel + sep.len_utf8();
            if let Some(sub) = url[after_sep..].strip_prefix(key) {
                if let Some(val_part) = sub.strip_prefix('=') {
                    let digits: String = val_part
                        .chars()
                        .take_while(|c| c.is_ascii_digit())
                        .collect();
                    if !digits.is_empty() {
                        return Some(digits);
                    }
                }
            }
            search_from = after_sep;
        }
    }
    None
}

fn extract_path_digits_after(url: &str, marker: &str) -> Option<String> {
    let idx = url.to_ascii_lowercase().find(marker)?;
    let rest = &url[idx + marker.len()..];
    let digits: String = rest.chars().take_while(|c| c.is_ascii_digit()).collect();
    if digits.is_empty() {
        None
    } else {
        Some(digits)
    }
}

#[derive(Deserialize)]
struct NeteasePlaylistResponse {
    #[serde(default)]
    code: i64,
    playlist: Option<NeteasePlaylistBody>,
}

#[derive(Deserialize)]
struct NeteasePlaylistBody {
    #[serde(default)]
    name: String,
    #[serde(default)]
    tracks: Vec<NeteaseSongJson>,
    #[serde(default, rename = "trackIds")]
    track_ids: Vec<NeteaseTrackIdJson>,
}

#[derive(Deserialize)]
struct NeteaseTrackIdJson {
    #[serde(default)]
    id: i64,
}

#[derive(Deserialize)]
struct NeteaseSongDetailResponse {
    #[serde(default)]
    songs: Vec<NeteaseSongJson>,
}

#[derive(Deserialize)]
struct NeteaseSongJson {
    #[serde(default)]
    name: String,
    #[serde(default)]
    ar: Vec<NeteaseArtistJson>,
    #[serde(default)]
    artists: Vec<NeteaseArtistJson>,
    #[serde(default)]
    dt: i64,
    #[serde(default)]
    duration: i64,
}

#[derive(Deserialize)]
struct NeteaseArtistJson {
    #[serde(default)]
    name: String,
}

impl NeteaseSongJson {
    fn into_source_track(self) -> Option<ImportedSourceTrack> {
        let title = self.name.trim().to_string();
        if title.is_empty() {
            return None;
        }
        let artist_src = if !self.ar.is_empty() {
            self.ar
        } else {
            self.artists
        };
        let artists: Vec<String> = artist_src
            .into_iter()
            .map(|a| a.name.trim().to_string())
            .filter(|a| !a.is_empty())
            .collect();
        let duration_ms = if self.dt > 0 {
            self.dt
        } else {
            self.duration.max(0)
        };
        Some(ImportedSourceTrack {
            title,
            artists,
            duration_ms,
        })
    }
}

fn fetch_json<T: serde::de::DeserializeOwned>(
    agent: &ureq::Agent,
    url: &str,
    referer: &str,
    query: &[(&str, &str)],
    what: &str,
) -> Result<T> {
    let mut req = agent
        .get(url)
        .set("User-Agent", BROWSER_UA)
        .set("Referer", referer);
    for &(k, v) in query {
        req = req.query(k, v);
    }
    let body = req
        .call()
        .with_context(|| format!("请求{what}失败"))?
        .into_string()
        .with_context(|| format!("读取{what}响应文本失败"))?;
    serde_json::from_str(&body).with_context(|| format!("解析{what}回包失败"))
}

fn fetch_netease_playlist(playlist_id: &str) -> Result<ImportedPlaylistSource> {
    let agent = http_agent();
    let detail_url =
        format!("https://music.163.com/api/v6/playlist/detail?id={playlist_id}&n=1000");
    let detail: NeteasePlaylistResponse = fetch_json(
        &agent,
        &detail_url,
        "https://music.163.com/",
        &[],
        "网易云歌单接口",
    )?;

    if detail.code != 200 {
        bail!(
            "网易云歌单读取失败（code={}，请确认歌单公开可见）",
            detail.code
        );
    }
    let Some(playlist) = detail.playlist else {
        bail!("未找到该网易云歌单信息，请确认链接是否正确或歌单是否设为公开");
    };

    let playlist_title = playlist.name.trim().to_string();
    let track_ids: Vec<i64> = playlist
        .track_ids
        .into_iter()
        .map(|t| t.id)
        .filter(|&id| id > 0)
        .collect();

    // 网易云未登录状态下 playlist.tracks 常被截断为前 10 首，若 trackIds 更长则分批走 song/detail 补全。
    let tracks = if track_ids.len() > playlist.tracks.len() {
        let mut full = Vec::with_capacity(track_ids.len());
        for chunk in track_ids.chunks(200) {
            let c_items: Vec<serde_json::Value> = chunk
                .iter()
                .map(|id| serde_json::json!({ "id": id }))
                .collect();
            let c_json = serde_json::to_string(&c_items)?;
            let song_resp: NeteaseSongDetailResponse = fetch_json(
                &agent,
                "https://music.163.com/api/v3/song/detail",
                "https://music.163.com/",
                &[("c", &c_json)],
                "网易云曲目详情",
            )?;
            for song in song_resp.songs {
                if let Some(parsed) = song.into_source_track() {
                    full.push(parsed);
                }
            }
        }
        if full.is_empty() {
            playlist
                .tracks
                .into_iter()
                .filter_map(NeteaseSongJson::into_source_track)
                .collect()
        } else {
            full
        }
    } else {
        playlist
            .tracks
            .into_iter()
            .filter_map(NeteaseSongJson::into_source_track)
            .collect()
    };

    if tracks.is_empty() {
        bail!("该网易云歌单内暂无可用曲目（可能是私密歌单）");
    }

    Ok(ImportedPlaylistSource {
        source_name: "网易云音乐".to_string(),
        playlist_title,
        tracks,
    })
}

#[derive(Deserialize)]
struct QqPlaylistResponse {
    #[serde(default)]
    code: i64,
    #[serde(default)]
    cdlist: Vec<QqCdItem>,
}

#[derive(Deserialize)]
struct QqCdItem {
    #[serde(default)]
    dissname: String,
    #[serde(default)]
    songlist: Vec<QqSongItem>,
}

#[derive(Deserialize)]
struct QqSongItem {
    #[serde(default)]
    songname: String,
    #[serde(default)]
    singer: Vec<QqSingerItem>,
    #[serde(default)]
    interval: i64,
}

#[derive(Deserialize)]
struct QqSingerItem {
    #[serde(default)]
    name: String,
}

fn fetch_qq_playlist(playlist_id: &str) -> Result<ImportedPlaylistSource> {
    let agent = http_agent();
    let resp: QqPlaylistResponse = fetch_json(
        &agent,
        "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg",
        "https://y.qq.com/",
        &[
            ("type", "1"),
            ("json", "1"),
            ("utf8", "1"),
            ("onlysong", "0"),
            ("disstid", playlist_id),
            ("format", "json"),
        ],
        "QQ 音乐歌单",
    )?;

    if resp.code != 0 {
        bail!(
            "QQ 音乐歌单读取失败（code={}），请尝试改用文本导入",
            resp.code
        );
    }
    let Some(cd) = resp.cdlist.into_iter().next() else {
        bail!("未找到该 QQ 音乐歌单信息");
    };
    let tracks: Vec<ImportedSourceTrack> = cd
        .songlist
        .into_iter()
        .filter_map(|song| {
            let title = song.songname.trim().to_string();
            if title.is_empty() {
                return None;
            }
            let artists = song
                .singer
                .into_iter()
                .map(|s| s.name.trim().to_string())
                .filter(|s| !s.is_empty())
                .collect();
            Some(ImportedSourceTrack {
                title,
                artists,
                duration_ms: song.interval.max(0) * 1000,
            })
        })
        .collect();
    if tracks.is_empty() {
        bail!("该 QQ 音乐歌单为空或受加密限制，请改用「纯文本」导入");
    }
    Ok(ImportedPlaylistSource {
        source_name: "QQ音乐".to_string(),
        playlist_title: cd.dissname.trim().to_string(),
        tracks,
    })
}

/// 解析纯文本 / JSON 清单，兼容每行 `歌名 - 歌手`、`1. 歌名 / 歌手`、`歌名` 等格式。
pub fn parse_plain_text_playlist(raw: &str) -> Result<ImportedPlaylistSource> {
    let trimmed = raw.trim();
    if trimmed.starts_with('[') || trimmed.starts_with('{') {
        if let Ok(parsed) = parse_json_playlist(trimmed) {
            return Ok(parsed);
        }
    }

    let mut tracks = Vec::new();
    for line in trimmed.lines() {
        let cleaned = strip_list_prefix(line.trim());
        if cleaned.is_empty() || cleaned.starts_with('#') || cleaned.starts_with("//") {
            continue;
        }
        if let Some((title, artist_str)) = split_title_and_artists(cleaned) {
            let artists = split_artist_names(artist_str);
            tracks.push(ImportedSourceTrack {
                title: title.to_string(),
                artists,
                duration_ms: 0,
            });
        } else {
            tracks.push(ImportedSourceTrack {
                title: cleaned.to_string(),
                artists: Vec::new(),
                duration_ms: 0,
            });
        }
    }

    if tracks.is_empty() {
        bail!("未从文本中解析出有效歌曲行，请按每行「歌名 - 歌手」输入");
    }

    Ok(ImportedPlaylistSource {
        source_name: "文本清单".to_string(),
        playlist_title: "导入的歌单".to_string(),
        tracks,
    })
}

#[derive(Deserialize)]
struct JsonTrackFallback {
    #[serde(default)]
    name: String,
    #[serde(default)]
    title: String,
    #[serde(default)]
    artist: String,
}

fn parse_json_playlist(raw: &str) -> Result<ImportedPlaylistSource> {
    let val: serde_json::Value = serde_json::from_str(raw)?;
    let arr = val
        .as_array()
        .or_else(|| val.get("tracks").and_then(serde_json::Value::as_array))
        .context("JSON 不包含曲目数组")?;
    let mut tracks = Vec::new();
    for item in arr {
        let Ok(entry) = serde_json::from_value::<JsonTrackFallback>(item.clone()) else {
            continue;
        };
        let title = if !entry.name.trim().is_empty() {
            entry.name.trim().to_string()
        } else {
            entry.title.trim().to_string()
        };
        if title.is_empty() {
            continue;
        }
        tracks.push(ImportedSourceTrack {
            title,
            artists: split_artist_names(entry.artist.trim()),
            duration_ms: 0,
        });
    }
    if tracks.is_empty() {
        bail!("JSON 中没有有效曲目");
    }
    let title = val
        .get("name")
        .or_else(|| val.get("title"))
        .and_then(serde_json::Value::as_str)
        .unwrap_or("导入的歌单")
        .trim()
        .to_string();
    Ok(ImportedPlaylistSource {
        source_name: "JSON 导入".to_string(),
        playlist_title: title,
        tracks,
    })
}

fn strip_list_prefix(line: &str) -> &str {
    let trimmed = line.trim();
    let bytes = trimmed.as_bytes();
    let mut i = 0usize;
    while i < bytes.len() && bytes[i].is_ascii_digit() {
        i += 1;
    }
    if i > 0 && i < bytes.len() {
        let rest = &trimmed[i..];
        if let Some(after) = rest
            .strip_prefix(". ")
            .or_else(|| rest.strip_prefix("、"))
            .or_else(|| rest.strip_prefix(") "))
            .or_else(|| rest.strip_prefix("）"))
            .or_else(|| rest.strip_prefix('.'))
            .or_else(|| rest.strip_prefix(' '))
        {
            return after.trim();
        }
    }
    trimmed
        .strip_prefix("•")
        .or_else(|| trimmed.strip_prefix("- "))
        .or_else(|| trimmed.strip_prefix("* "))
        .map(str::trim)
        .unwrap_or(trimmed)
}

fn split_title_and_artists(line: &str) -> Option<(&str, &str)> {
    for sep in [" - ", " — ", " – ", "\t", " / ", " | "] {
        if let Some((left, right)) = line.split_once(sep) {
            let l = left.trim();
            let r = right.trim();
            if !l.is_empty() && !r.is_empty() {
                return Some((l, r));
            }
        }
    }
    if let Some((left, right)) = line.split_once(',') {
        let l = left.trim();
        let r = right.trim();
        if !l.is_empty() && !r.is_empty() {
            return Some((l, r));
        }
    }
    None
}

fn split_artist_names(raw: &str) -> Vec<String> {
    raw.split(['/', '、', '&', ',', ';', '；'])
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_string)
        .collect()
}

pub fn normalize_match_token(text: &str) -> String {
    text.chars()
        .filter(|c| c.is_alphanumeric() || ('\u{4e00}'..='\u{9fff}').contains(c))
        .flat_map(|c| c.to_lowercase())
        .collect()
}

pub fn strip_bracket_suffixes(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let mut depth = 0i32;
    for ch in text.chars() {
        match ch {
            '(' | '（' | '[' | '【' => depth += 1,
            ')' | '）' | ']' | '】' => {
                if depth > 0 {
                    depth -= 1;
                }
            }
            _ if depth == 0 => out.push(ch),
            _ => {}
        }
    }
    out
}

/// 对候选曲目打分（匹配标题、歌手与时长误差），返回 `(分级, 分数)`。
pub fn score_import_candidate(
    src_title: &str,
    src_artists: &[String],
    src_duration_ms: i64,
    cand_title: &str,
    cand_artist: &str,
    cand_duration_sec: i64,
) -> (ImportMatchTier, i32) {
    let src_norm = normalize_match_token(src_title);
    let src_base = normalize_match_token(&strip_bracket_suffixes(src_title));
    let cand_norm = normalize_match_token(cand_title);
    let cand_base = normalize_match_token(&strip_bracket_suffixes(cand_title));

    let title_exact = !src_norm.is_empty()
        && (cand_norm == src_norm || (!src_base.is_empty() && cand_base == src_base));
    let title_partial = !title_exact
        && !src_base.is_empty()
        && !cand_base.is_empty()
        && (cand_base.contains(&src_base) || src_base.contains(&cand_base));

    if !title_exact && !title_partial {
        return (ImportMatchTier::None, 0);
    }

    let cand_artist_norm = normalize_match_token(cand_artist);
    let has_src_artist = src_artists
        .iter()
        .any(|a| !normalize_match_token(a).is_empty());
    let artist_match = has_src_artist
        && src_artists.iter().any(|a| {
            let an = normalize_match_token(a);
            !an.is_empty() && (cand_artist_norm.contains(&an) || an.contains(&cand_artist_norm))
        });

    let src_sec = src_duration_ms / 1000;
    let dur_diff = if src_sec > 0 && cand_duration_sec > 0 {
        (src_sec - cand_duration_sec).abs()
    } else {
        0
    };
    let dur_close = src_sec == 0 || cand_duration_sec == 0 || dur_diff <= 15;

    let mut score = if title_exact { 100 } else { 55 };
    if artist_match {
        score += 45;
    }
    if dur_close {
        score += 20 - (dur_diff.min(15) as i32);
    } else {
        score -= (dur_diff.min(60) / 3) as i32;
    }

    if title_exact && (!has_src_artist || artist_match) && dur_close {
        (ImportMatchTier::Exact, score)
    } else if (title_exact && (artist_match || dur_close)) || (title_partial && artist_match) {
        (ImportMatchTier::Fuzzy, score)
    } else {
        (ImportMatchTier::None, 0)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn extracts_urls_and_playlist_ids_from_share_text() {
        let share = "分享歌单《倾听自然 · 海之遐想》: https://music.163.com/#/playlist?id=819618896 (来自@网易云音乐)";
        let url = extract_first_url(share).expect("url");
        assert_eq!(url, "https://music.163.com/#/playlist?id=819618896");
        assert_eq!(
            extract_netease_playlist_id(&url).as_deref(),
            Some("819618896")
        );

        let qq = "https://y.qq.com/n/ryqq/playlist/9023456789?foo=bar";
        assert_eq!(extract_qq_playlist_id(qq).as_deref(), Some("9023456789"));
    }

    #[test]
    fn parses_plain_text_with_prefixes_and_hyphenated_titles() {
        let text = "1. 晴天 - 周杰伦\n02、T-Rex - Marc Bolan / Tony\n• 稻香\n# 注释忽略";
        let parsed = parse_plain_text_playlist(text).expect("plain text");
        assert_eq!(parsed.tracks.len(), 3);
        assert_eq!(parsed.tracks[0].title, "晴天");
        assert_eq!(parsed.tracks[0].artists, vec!["周杰伦"]);
        assert_eq!(parsed.tracks[1].title, "T-Rex");
        assert_eq!(parsed.tracks[1].artists, vec!["Marc Bolan", "Tony"]);
        assert_eq!(parsed.tracks[2].title, "稻香");
        assert!(parsed.tracks[2].artists.is_empty());
    }

    #[test]
    fn scores_exact_fuzzy_and_mismatched_candidates_cleanly() {
        let (tier, _) = score_import_candidate(
            "Ocean Dreams",
            &["David Arkenstone".to_string()],
            240_000,
            "Ocean Dreams (Remastered)",
            "David Arkenstone",
            242,
        );
        assert_eq!(tier, ImportMatchTier::Exact);

        // 同名不同歌手只能算 Fuzzy，防止纯音乐被错导成翻唱
        let (tier, _) = score_import_candidate(
            "Sea of Love",
            &["Dan Gibson".to_string()],
            265_000,
            "Sea of Love",
            "Fly To The Sky",
            263,
        );
        assert_eq!(tier, ImportMatchTier::Fuzzy);

        let (tier, _) = score_import_candidate(
            "Seaside Retreat",
            &["Dan Gibson".to_string()],
            449_000,
            "Completely Different Song",
            "Another Artist",
            200,
        );
        assert_eq!(tier, ImportMatchTier::None);
    }
}
