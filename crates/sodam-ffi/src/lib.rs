//! Android 登录层 FFI：二维码登录全流程 + Cookie 校验。
//!
//! 刻意只依赖 `libresoda`，不依赖 `sodam-core`——后者无条件引入了 rodio，登录阶段用不到。
//! 这样本 crate 可以直接交叉编译到 Android，先在最容易出问题的登录链路上真机验证。
//!
//! 二次验证页地址由本机回环 HTTP 服务托管，Kotlin 侧把它放进应用内 WebView（或系统浏览器）打开。
//! **不要调用 `Soda::open_second_verify`**：它最后一步经 `open` crate 拉起系统浏览器，Android 不支持。

use std::collections::{BTreeMap, HashMap, HashSet};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};
use std::time::Instant;

use libresoda::model::{QRLoginStatus, Song};
use libresoda::soda::download::song_track_id;
use libresoda::soda::media_ref::MediaRef;
use libresoda::soda::playlist_edit::{response_error_message, response_is_ok};
use libresoda::soda::qr_login::QrDevice;
use libresoda::soda::signature::{
    sign_request_with_headers, HttpSignature, SignRequest, SignResponse, SignatureProvider,
};
use libresoda::soda::track::{build_song_from_track, fetch_web_track_v2};
use libresoda::soda::types::build_image_url;
use libresoda::soda::user_playlist::fetch_pc_me;
use libresoda::{ApplogIdentity, PlayAction, PlayEndReason, Soda};
use sodam_core::config::{
    BUILTIN_COMMUNITY_SIGNER_TOKEN, BUILTIN_COMMUNITY_SIGNER_URL, DEFAULT_SIGNER_TOKEN,
    DEFAULT_SIGNER_URL,
};
use sodam_core::models::{sanitize_lyric_lines, SanitizableLyricLine};
use sodam_core::playlist_import::{
    parse_import_input, score_import_candidate, strip_bracket_suffixes, ImportMatchTier,
};

uniffi::setup_scaffolding!();

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum SodaError {
    /// 传输层 / JSON / 解密等非鉴权错误。
    #[error("网络错误: {reason}")]
    Network { reason: String },
    /// 鉴权失败。`1000006` 单独成句，提示用户用汽水音乐 App 扫码。
    #[error("登录态无效: {reason}")]
    Auth { reason: String },
    /// 本地状态（设备身份文件、未启用验证页等）。
    #[error("内部错误: {reason}")]
    Internal { reason: String },
}

fn is_auth_api_code_or_msg(status_code: i64, status_msg: &str) -> bool {
    if matches!(status_code, 1_000_016 | 1_000_006 | 7 | 401) {
        return true;
    }
    let lower = status_msg.to_ascii_lowercase();
    lower.contains("need login")
        || lower.contains("not login")
        || lower.contains("require cookie")
        || lower.contains("requires cookie")
}

fn is_http_401(detail: &str) -> bool {
    detail
        .split("status ")
        .nth(1)
        .and_then(|rest| rest.chars().take(3).collect::<String>().parse::<u16>().ok())
        == Some(401)
}

fn is_auth_detail_text(detail: &str) -> bool {
    if is_http_401(detail) {
        return true;
    }
    let lower = detail.to_ascii_lowercase();
    lower.contains("1000016")
        || lower.contains("1000006")
        || lower.contains("need login")
        || lower.contains("not login")
        || lower.contains("require cookie")
        || lower.contains("requires cookie")
}

fn format_auth_reason(status_code: Option<i64>, detail: &str) -> String {
    if status_code == Some(1_000_006) || detail.contains("1000006") {
        return "该登录态不属于汽水音乐 App（1000006 拒绝），请用汽水音乐 App 扫码登录。"
            .to_string();
    }
    if let Some(code) = status_code {
        let msg = detail.trim();
        if msg.is_empty() || msg == "unknown error" {
            return format!("登录已失效（错误码 {code}），请重新登录");
        }
        return format!("登录已失效（{code}：{msg}），请重新登录");
    }
    if is_http_401(detail) {
        return "登录态已失效（HTTP 401），请重新登录".to_string();
    }
    let lower = detail.to_ascii_lowercase();
    if lower.contains("need login") || lower.contains("not login") {
        return "登录态已过期（need login），请重新登录".to_string();
    }
    "未登录或登录态已失效，请重新登录".to_string()
}

impl From<libresoda::SodaError> for SodaError {
    fn from(err: libresoda::SodaError) -> Self {
        match err {
            libresoda::SodaError::Api {
                status_code,
                status_msg,
            } => {
                if is_auth_api_code_or_msg(status_code, &status_msg) {
                    SodaError::Auth {
                        reason: format_auth_reason(Some(status_code), &status_msg),
                    }
                } else {
                    SodaError::Network {
                        reason: format!("接口异常（{status_code}）：{status_msg}"),
                    }
                }
            }
            other => {
                let raw = other.to_string();
                if other.is_cookie_required() || is_auth_detail_text(&raw) {
                    // 未登录 / 登录态过期（1000016、7/need login、HTTP 401、缺 Cookie）：
                    // 统一归为 Auth，方便上层立即判定失效并提示重登。
                    SodaError::Auth {
                        reason: format_auth_reason(None, &raw),
                    }
                } else {
                    let reason = if other.is_signer_failure() {
                        "签名服务暂时不可用，请稍后重试".to_string()
                    } else {
                        raw
                    };
                    SodaError::Network { reason }
                }
            }
        }
    }
}

#[derive(Debug, uniffi::Record)]
pub struct QrLogin {
    pub token: String,
    /// 服务端原样下发的 `qrcode_index_url`。用它渲染二维码，不要改写成 scan_login。
    pub scan_url: String,
    /// 服务端下发的二维码图片（data URL）。可直接显示，省掉客户端渲染。
    pub qr_image: String,
    /// 过期时间（Unix 秒；0 = 未知）。
    pub expire_time: i64,
}

#[derive(Debug, Clone, Copy, uniffi::Enum)]
pub enum LoginState {
    Waiting,
    Scanned,
    NeedSecondVerify,
    Success,
    Expired,
    Failed,
}

#[derive(Debug, uniffi::Record)]
pub struct LoginProgress {
    pub state: LoginState,
    pub message: String,
    /// 仅 `Success` 时非空。凭据——调用方不得打印或写入日志。
    pub cookie: String,
    pub rate_limited: bool,
}

#[derive(Debug, uniffi::Record)]
pub struct AccountInfo {
    pub user_id: String,
    pub nickname: String,
    pub vip: bool,
    /// 头像原图地址；可能为空（无头像/接口没下发）。
    pub avatar: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct Track {
    pub id: String,
    pub name: String,
    pub artist: String,
    pub album: String,
    pub duration: i64,
    pub cover: String,
    pub vip: bool,
}

/// 分页曲目列表（歌手歌曲、最近播放等共用）。
#[derive(Debug, Clone, uniffi::Record)]
pub struct TracksPage {
    pub tracks: Vec<Track>,
    pub next_cursor: String,
    pub has_more: bool,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct PlaylistSummary {
    pub id: String,
    pub name: String,
    pub cover: String,
    pub track_count: i64,
    pub creator: String,
    pub is_private: bool,
}

/// 搜索结果里的音乐人。
#[derive(Debug, Clone, uniffi::Record)]
pub struct ArtistSummary {
    pub id: String,
    pub name: String,
    pub avatar: String,
    pub track_count: i64,
    /// 关注人数。
    pub follower_count: i64,
}

/// 搜索结果里的专辑。
#[derive(Debug, Clone, uniffi::Record)]
pub struct AlbumSummary {
    pub id: String,
    pub name: String,
    pub cover: String,
    pub artist: String,
    pub track_count: i64,
}

/// 综合搜索结果。四类结果来自同一次带签名的 PC 综合请求。
#[derive(Debug, Clone, uniffi::Record)]
pub struct SearchResults {
    pub tracks: Vec<Track>,
    /// 官方的「你可能想搜」：综合结果最前面的相关音乐人。
    pub top_artists: Vec<ArtistSummary>,
    pub artists: Vec<ArtistSummary>,
    pub albums: Vec<AlbumSummary>,
    pub playlists: Vec<PlaylistSummary>,
}

/// 综合搜索分页结果。
#[derive(Debug, Clone, uniffi::Record)]
pub struct SearchResultsPage {
    pub results: SearchResults,
    pub has_more: bool,
}

/// 外部导入歌单里的单首源曲目。
#[derive(Debug, Clone, uniffi::Record)]
pub struct ImportedSourceTrack {
    pub title: String,
    pub artists: Vec<String>,
    pub duration_ms: i64,
}

/// 解析外部歌单输入后得到的源清单。
#[derive(Debug, Clone, uniffi::Record)]
pub struct ImportedPlaylistSource {
    pub source_name: String,
    pub playlist_title: String,
    pub tracks: Vec<ImportedSourceTrack>,
}

/// 单首外部曲目在汽水曲库中的匹配结果（`tier` = `"exact"` / `"fuzzy"` / `"none"`）。
#[derive(Debug, Clone, uniffi::Record)]
pub struct ImportTrackMatch {
    pub tier: String,
    pub best: Option<Track>,
    pub candidates: Vec<Track>,
}

/// 搜索实时联想条目（来自官方 `/luna/pc/sug`）。
#[derive(Debug, Clone, uniffi::Record)]
pub struct SearchSuggestion {
    /// 联想词文本。
    pub text: String,
    /// 内容类型标识（常见：`track` / `artist` / `playlist` / `album` / 空串）。
    pub content_type: String,
    /// 关联实体 ID（若接口下发了对应实体或分组 ID）。
    pub entity_id: String,
}

/// 官方热搜 / 推荐搜索词条目（来自 `/luna/suggest-words/default`）。
#[derive(Debug, Clone, uniffi::Record)]
pub struct HotSearchWord {
    pub keyword: String,
    pub content_type: String,
    pub group_id: String,
}

/// 听歌墙时长统计（来自 `/luna/me/music_wall`）。
#[derive(Debug, Clone, uniffi::Record)]
pub struct MusicWallStats {
    pub total_seconds: i64,
    pub week_seconds: i64,
}

/// 发现页的一组推荐歌单（按服务端的分组标题分类）。
#[derive(Debug, Clone, uniffi::Record)]
pub struct PlaylistGroup {
    pub title: String,
    pub playlists: Vec<PlaylistSummary>,
}

/// 听歌模式条目（对齐桌面端 `SceneItem`）。
#[derive(Debug, Clone, uniffi::Record)]
pub struct Scene {
    pub text: String,
    pub entry_type: String,
    pub scene_mode_id: i64,
    pub sub_queue_type: String,
    pub cover: String,
}

/// 下载并解密后的本地文件，可直接交给 Media3 播放。
#[derive(Debug, uniffi::Record)]
pub struct ResolvedTrack {
    pub path: String,
    /// 实际拉到的音质（例：`无损 871k`）。
    pub quality: String,
    /// 只是试听片段（账号无整曲权益或没配签名）。
    pub preview: bool,
}

/// 逐字歌词中的单个字/词时间片。
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct LyricWord {
    pub text: String,
    pub start_ms: i64,
    pub end_ms: i64,
}

/// 一行歌词（含行起始时间、可选时长与可选逐字时间轴）。
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct LyricLine {
    pub start_ms: i64,
    pub duration_ms: i64,
    pub text: String,
    pub words: Vec<LyricWord>,
}

impl SanitizableLyricLine for LyricLine {
    fn lyric_text(&self) -> &str {
        &self.text
    }

    fn strip_word_timeline(&mut self) {
        self.words.clear();
    }

    fn set_static_timing(&mut self) {
        self.start_ms = 0;
        self.duration_ms = 0;
    }
}

/// 签名服务条目（内置节点与自定义节点共用结构）。
#[derive(Debug, Clone, uniffi::Record)]
pub struct SignerEndpoint {
    pub id: String,
    pub url: String,
    pub token: String,
}

/// 签名服务连通性与耗时探测结果。
#[derive(Debug, Clone, uniffi::Record)]
pub struct SignerProbeResult {
    pub ok: bool,
    pub latency_ms: i64,
    pub message: String,
}

struct FailoverState {
    targets: Vec<SignerEndpoint>,
    active_index: usize,
}

/// 支持故障自动顺延切换的签名器：首选节点异常时依次用后续节点重试，并将活跃节点切换为命中的可用节点。
struct FailoverSignature {
    state: Mutex<FailoverState>,
}

impl FailoverSignature {
    fn new(targets: Vec<SignerEndpoint>, active_id: &str) -> Self {
        let active_index = targets.iter().position(|t| t.id == active_id).unwrap_or(0);
        Self {
            state: Mutex::new(FailoverState {
                targets,
                active_index,
            }),
        }
    }

    fn update(&self, targets: Vec<SignerEndpoint>, active_id: &str) {
        let active_index = targets.iter().position(|t| t.id == active_id).unwrap_or(0);
        let mut guard = self.state.lock().unwrap_or_else(|err| err.into_inner());
        guard.targets = targets;
        guard.active_index = active_index;
    }

    fn active_id(&self) -> String {
        let guard = self.state.lock().unwrap_or_else(|err| err.into_inner());
        guard
            .targets
            .get(guard.active_index)
            .map(|t| t.id.clone())
            .unwrap_or_default()
    }

    fn sign_with<F>(&self, mut attempt: F) -> libresoda::Result<SignResponse>
    where
        F: FnMut(&SignerEndpoint) -> libresoda::Result<SignResponse>,
    {
        let (snapshot, start_idx) = {
            let guard = self.state.lock().unwrap_or_else(|err| err.into_inner());
            (guard.targets.clone(), guard.active_index)
        };
        if snapshot.is_empty() {
            return Err(libresoda::SodaError::invalid_input(
                "signer error: 未配置可用签名服务",
            ));
        }
        let start = start_idx.min(snapshot.len() - 1);
        let mut first_err = None;
        for offset in 0..snapshot.len() {
            let idx = (start + offset) % snapshot.len();
            let target = &snapshot[idx];
            match attempt(target) {
                Ok(resp) => {
                    if offset > 0 {
                        let mut guard = self.state.lock().unwrap_or_else(|err| err.into_inner());
                        if let Some(new_idx) = guard.targets.iter().position(|t| t.id == target.id)
                        {
                            guard.active_index = new_idx;
                        }
                    }
                    return Ok(resp);
                }
                Err(err) => {
                    if first_err.is_none() {
                        first_err = Some(err);
                    }
                }
            }
        }
        Err(first_err
            .unwrap_or_else(|| libresoda::SodaError::http("signer error: 所有签名服务均不可用")))
    }
}

impl SignatureProvider for FailoverSignature {
    fn sign(&self, request: &SignRequest) -> libresoda::Result<SignResponse> {
        self.sign_with(|target| {
            HttpSignature::new(&target.url)
                .with_token(&target.token)
                .sign(request)
        })
    }

    fn name(&self) -> &'static str {
        "http-failover"
    }
}

fn normalize_signer_url(raw: &str) -> Result<String, SodaError> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Err(SodaError::Internal {
            reason: "签名服务地址不能为空".to_string(),
        });
    }
    let lower = trimmed.to_ascii_lowercase();
    if !lower.starts_with("http://") && !lower.starts_with("https://") {
        return Err(SodaError::Internal {
            reason: "签名服务地址必须以 http:// 或 https:// 开头".to_string(),
        });
    }
    Ok(trimmed.to_string())
}

fn classify_signer_probe_error(err: &libresoda::SodaError) -> String {
    let detail = err.to_string();
    let lower = detail.to_ascii_lowercase();
    if lower.contains("unauthorized") || lower.contains("bad token") || detail.contains("401") {
        "Token 鉴权失败".to_string()
    } else if detail.contains("403") {
        "访问受限 (403)".to_string()
    } else if detail.contains("404") {
        "接口路径不存在 (404)".to_string()
    } else if detail.contains("500") || detail.contains("502") || detail.contains("503") {
        "签名计算失败 (5xx)".to_string()
    } else if lower.contains("timed out") || lower.contains("timeout") {
        "连接超时".to_string()
    } else if lower.contains("dns")
        || lower.contains("failed to lookup")
        || lower.contains("connection refused")
        || lower.contains("connect")
    {
        "无法连接服务".to_string()
    } else {
        "服务不可用".to_string()
    }
}

fn build_signer_probe_request() -> SignRequest {
    let headers = [
        (
            "User-Agent".to_string(),
            "LunaPC/3.8.0(467160162)".to_string(),
        ),
        (
            "Content-Type".to_string(),
            "application/json; charset=utf-8".to_string(),
        ),
    ];
    sign_request_with_headers(
        "https://api.qishui.com/luna/pc/track_v2?aid=386088",
        "POST",
        r#"{"track_id":"1","media_type":"track"}"#,
        &headers,
    )
}

/// 返回内置签名服务列表，保持与桌面端配置常量一致。
#[uniffi::export]
pub fn builtin_signers() -> Vec<SignerEndpoint> {
    vec![
        SignerEndpoint {
            id: "builtin_default".to_string(),
            url: DEFAULT_SIGNER_URL.to_string(),
            token: DEFAULT_SIGNER_TOKEN.to_string(),
        },
        SignerEndpoint {
            id: "builtin_community".to_string(),
            url: BUILTIN_COMMUNITY_SIGNER_URL.to_string(),
            token: BUILTIN_COMMUNITY_SIGNER_TOKEN.to_string(),
        },
    ]
}

/// 对指定签名服务发一次轻量化签名探测请求，用于验证可达性、Token 鉴权并测算耗时。
#[uniffi::export]
pub fn probe_signer(url: String, token: String) -> SignerProbeResult {
    let clean_url = match normalize_signer_url(&url) {
        Ok(u) => u,
        Err(err) => {
            return SignerProbeResult {
                ok: false,
                latency_ms: -1,
                message: err.to_string(),
            };
        }
    };
    let provider = HttpSignature::new(clean_url)
        .timeout_ms(8_000)
        .with_token(token.trim());
    let req = build_signer_probe_request();
    let started = Instant::now();
    match provider.sign(&req) {
        Ok(_) => SignerProbeResult {
            ok: true,
            latency_ms: started.elapsed().as_millis().max(1) as i64,
            message: "可用".to_string(),
        },
        Err(err) => SignerProbeResult {
            ok: false,
            latency_ms: -1,
            message: classify_signer_probe_error(&err),
        },
    }
}

#[derive(serde::Deserialize, Default)]
struct PcWebSearchResponse {
    #[serde(default)]
    status_code: i64,
    #[serde(default)]
    status_info: PcWebStatus,
    #[serde(default)]
    result_groups: Vec<PcWebGroup>,
}

#[derive(serde::Deserialize, Default)]
struct PcWebStatus {
    #[serde(default)]
    status_msg: String,
}

#[derive(serde::Deserialize, Default)]
struct PcWebGroup {
    #[serde(default)]
    id: String,
    #[serde(default)]
    has_more: Option<bool>,
    #[serde(default)]
    data: Vec<PcWebItem>,
}

#[derive(serde::Deserialize, Default)]
struct PcWebItem {
    #[serde(default)]
    entity: PcWebEntity,
}

/// 综合搜索的 `entity` 里只有其中一种类型。
#[derive(serde::Deserialize, Default)]
struct PcWebEntity {
    #[serde(default)]
    track: Option<libresoda::soda::types::Track>,
    #[serde(default)]
    artist: Option<libresoda::soda::types::Artist>,
    #[serde(default)]
    album: Option<libresoda::soda::types::Album>,
    #[serde(default)]
    playlist: Option<libresoda::soda::types::UserPlaylistItem>,
}

/// 推荐流 / 最近播放里的 `track` JSON → `Song`（兼容字符串/数字 ID 与多种封面/时长结构）。
fn song_from_track_json(track: &serde_json::Value) -> Option<Song> {
    let id = json_id_string(
        track
            .get("id")
            .or_else(|| track.get("track_id"))
            .or_else(|| track.get("media_id")),
    );
    if id.is_empty() {
        return None;
    }
    let name = track
        .get("name")
        .or_else(|| track.get("title"))
        .or_else(|| track.get("track_name"))
        .and_then(|value| value.as_str())
        .map(str::trim)
        .filter(|value| !value.is_empty())
        .unwrap_or("未知曲目")
        .to_string();
    let artist = track
        .get("artists")
        .and_then(|value| value.as_array())
        .map(|artists| {
            artists
                .iter()
                .filter_map(|artist| {
                    artist
                        .as_str()
                        .or_else(|| artist.get("name").and_then(|value| value.as_str()))
                })
                .map(str::trim)
                .filter(|name| !name.is_empty())
                .collect::<Vec<_>>()
                .join(" / ")
        })
        .filter(|joined| !joined.is_empty())
        .or_else(|| {
            track
                .get("artist")
                .and_then(|value| value.as_str())
                .map(|s| s.trim().to_string())
        })
        .unwrap_or_default();
    let album = track
        .pointer("/album/name")
        .or_else(|| track.get("album_name"))
        .and_then(|value| value.as_str())
        .unwrap_or_default()
        .to_string();
    let album_id = json_id_string(track.pointer("/album/id").or_else(|| track.get("album_id")));
    let duration = if let Some(ms) = track
        .get("duration")
        .or_else(|| track.get("duration_ms"))
        .and_then(|value| value.as_f64())
    {
        (ms / 1000.0).round() as i64
    } else if let Some(sec) = track.get("duration_sec").and_then(|value| value.as_f64()) {
        sec.round() as i64
    } else {
        0
    };
    let vip = track
        .pointer("/label_info/only_vip_playable")
        .and_then(|value| value.as_bool())
        .unwrap_or(false);
    let cover = extract_track_cover_from_json(track);
    let mut extra = BTreeMap::new();
    extra.insert("track_id".to_string(), id.clone());
    Some(Song {
        id,
        name,
        artist,
        album,
        album_id,
        duration,
        cover,
        source: "soda".to_string(),
        extra,
        is_vip: vip,
        ..Default::default()
    })
}

fn json_id_string(value: Option<&serde_json::Value>) -> String {
    match value {
        Some(serde_json::Value::String(text)) => text.trim().to_string(),
        Some(serde_json::Value::Number(num)) => num.to_string(),
        _ => String::new(),
    }
}

fn extract_track_cover_from_json(track: &serde_json::Value) -> String {
    for candidate in [
        track.pointer("/album/url_cover"),
        track.get("url_cover"),
        track.pointer("/album/cover"),
        track.get("cover"),
    ]
    .into_iter()
    .flatten()
    {
        if let Some(url) = candidate.as_str().map(str::trim).filter(|s| !s.is_empty()) {
            return url.to_string();
        }
        if let Ok(image) =
            serde_json::from_value::<libresoda::soda::types::Image>(candidate.clone())
        {
            let built = build_image_url(&image, "~c5_300x300.jpg");
            if !built.is_empty() {
                return built;
            }
        }
        if let Some(built) = (|| {
            let _ = candidate.get("urls")?.as_array()?.first()?.as_str()?;
            let uri = candidate.get("uri")?.as_str()?;
            let template = candidate.get("template_prefix")?.as_str()?;
            Some(format!(
                "https://p3-luna.douyinpic.com/img/{uri}~{template}-resize:512:512.png"
            ))
        })() {
            return built;
        }
    }
    String::new()
}

#[derive(Default)]
struct DiscoverSeenState {
    exposure_ids: Vec<u64>,
    playlist_ids: HashSet<String>,
}

#[derive(uniffi::Object)]
pub struct SodaClient {
    soda: Arc<Soda>,
    cache_dir: PathBuf,
    signer: Arc<FailoverSignature>,
    /// 最近一次搜索/歌单里的曲目。`resolve_track` 靠它拿到完整 `Song`。
    songs: Mutex<HashMap<String, Song>>,
    /// 听歌模式变动不频繁，缓存一次，避免每次点开都等网络。
    scenes_cache: Mutex<Option<Vec<Scene>>>,
    /// 推荐分页计数（同一场景连续取页时递增，切换场景归零）。
    recommend_counter: Mutex<u64>,
    last_recommend_key: Mutex<Option<(i64, String)>>,
    /// 发现页已曝光卡片与已展示歌单 id，用于向后端要下一批并去重。
    discover_seen: Mutex<DiscoverSeenState>,
    /// 音频缓存上限（字节，0 = 不限制）。
    cache_limit: Mutex<u64>,
    /// 最近校验通过的用户 ID（applog 上报时携带）。
    user_id: Mutex<String>,
    /// 按曲目 id 细粒度互斥，避免 `prefetch` 与 `resolve_track` 并发抢占同一个 `.part.lock` 导致首播失败。
    track_locks: Arc<Mutex<HashMap<String, Arc<Mutex<()>>>>>,
}

fn track_download_lock(
    locks: &Mutex<HashMap<String, Arc<Mutex<()>>>>,
    track_id: &str,
) -> Arc<Mutex<()>> {
    let mut map = locks.lock().unwrap_or_else(|err| err.into_inner());
    Arc::clone(
        map.entry(track_id.to_string())
            .or_insert_with(|| Arc::new(Mutex::new(()))),
    )
}

/// 查回本地表里的原始 `Song`：收藏接口需要曲目媒体的 `Song::id`，而 UI 的 id 是
/// `song_track_id`（可能带额外 track_id），不能直接当媒体 id 用。
fn song_for(client: &SodaClient, track_id: &str) -> Result<Song, SodaError> {
    let table = client.songs.lock().unwrap_or_else(|err| err.into_inner());
    table.get(track_id).cloned().ok_or(SodaError::Internal {
        reason: "曲目不在本地列表里，请先播放或打开歌单".to_string(),
    })
}

#[uniffi::export]
impl SodaClient {
    /// `device_file`：Android 传 `context.filesDir/qr-device.json`。
    /// `cache_dir`：Android 传 `context.cacheDir/audio`，下载/解密的落盘位置。
    ///
    /// 设备身份要跨二维码复用，否则护照服务会把每次都当新设备，容易限流成 `error_code=7`。
    #[uniffi::constructor]
    pub fn new(device_file: String, cache_dir: String) -> Result<Arc<Self>, SodaError> {
        let soda = Soda::new("");
        // 装上 HttpLogin：它负责在 127.0.0.1 起验证页服务并代发页面请求。
        soda.enable_http_login();
        // 搜索/取流需要应用签名；默认装入内置列表，主节点异常时自动顺延至下一个签名服务。
        let signer = Arc::new(FailoverSignature::new(builtin_signers(), "builtin_default"));
        soda.set_signature_provider(Arc::clone(&signer) as Arc<dyn SignatureProvider>);
        let device = load_or_generate_device(Path::new(&device_file)).map_err(|err| {
            SodaError::Internal {
                reason: format!("登录设备身份读写失败: {err}"),
            }
        })?;
        soda.set_qr_device(device)?;
        let cache_dir = PathBuf::from(cache_dir);
        std::fs::create_dir_all(&cache_dir).map_err(|err| SodaError::Internal {
            reason: format!("缓存目录不可用: {err}"),
        })?;
        Ok(Arc::new(Self {
            soda: Arc::new(soda),
            cache_dir,
            signer,
            songs: Mutex::new(HashMap::new()),
            scenes_cache: Mutex::new(None),
            recommend_counter: Mutex::new(0),
            last_recommend_key: Mutex::new(None),
            discover_seen: Mutex::new(DiscoverSeenState::default()),
            cache_limit: Mutex::new(0),
            user_id: Mutex::new(String::new()),
            track_locks: Arc::new(Mutex::new(HashMap::new())),
        }))
    }

    pub fn create_qr(&self) -> Result<QrLogin, SodaError> {
        let qr = self.soda.create_qr()?;
        Ok(QrLogin {
            token: qr.token,
            scan_url: qr.scan_url,
            qr_image: qr.qr_image,
            expire_time: qr.expire_time,
        })
    }

    pub fn check_qr(&self, token: String) -> Result<LoginProgress, SodaError> {
        let result = self.soda.check_qr(&token)?;
        let flag = |key: &str| result.extra.get(key).map(String::as_str) == Some("true");
        let state = if flag("need_second_verify") {
            LoginState::NeedSecondVerify
        } else {
            match result.status {
                QRLoginStatus::Waiting => LoginState::Waiting,
                QRLoginStatus::Scanned => LoginState::Scanned,
                QRLoginStatus::Success => LoginState::Success,
                QRLoginStatus::Expired => LoginState::Expired,
                QRLoginStatus::Failed => LoginState::Failed,
            }
        };
        Ok(LoginProgress {
            state,
            message: result.message,
            cookie: result.cookie,
            rate_limited: flag("rate_limited"),
        })
    }

    /// 二次验证页地址，形如 `http://127.0.0.1:{port}/security_host.html?key=...&bridgeRoot=/verify`。
    ///
    /// 仅在 `check_qr` 返回 `NeedSecondVerify` 后调用。页面里的官方组件请求由本进程代发。
    pub fn second_verify_url(&self, token: String) -> Result<String, SodaError> {
        self.soda.second_verify_url(&token).map_err(Into::into)
    }

    /// 校验一串 Cookie：成功后返回账号信息。
    ///
    /// 区分 `1000016`（失效）与 `1000006`（会话有效但 app 不对），避免把无效凭据写进配置。
    /// 持久化由调用方负责——本函数不改动任何已保存的配置。
    pub fn verify_cookie(&self, cookie: String) -> Result<AccountInfo, SodaError> {
        self.soda.set_cookie(cookie);
        let me = fetch_pc_me(&self.soda)?;
        let info = me.my_info;
        *self.user_id.lock().unwrap_or_else(|err| err.into_inner()) = info.id.clone();
        let vip =
            info.is_vip || matches!(info.vip_stage.to_ascii_lowercase().as_str(), "vip" | "svip");
        let avatar = build_image_url(&info.larger_avatar_url, "");
        Ok(AccountInfo {
            user_id: info.id,
            nickname: info.nickname,
            vip,
            avatar,
        })
    }

    /// 搜索歌曲。结果同时记进本地曲目表，供 `resolve_track` 使用。
    ///
    /// libresoda 内部已统一走带应用签名的 PC 综合接口（没有签名器时才回退 Android 旧路径）。
    pub fn search(&self, keyword: String) -> Result<Vec<Track>, SodaError> {
        let songs = self.soda.search(&keyword)?;
        Ok(self.remember(songs))
    }

    /// 综合搜索：一次带签名的 PC 综合请求，同时返回歌曲 / 音乐人 / 专辑 / 歌单（首屏第 1 页）。
    pub fn search_all(&self, keyword: String) -> Result<SearchResults, SodaError> {
        Ok(self.search_all_page(keyword, 1)?.results)
    }

    /// 综合搜索分页：`page` 从 1 开始，返回本页四类结果与是否仍有更多结果。
    pub fn search_all_page(
        &self,
        keyword: String,
        page: i64,
    ) -> Result<SearchResultsPage, SodaError> {
        let page = page.max(1);
        let body = self.soda.fetch_search_all_body(&keyword, page, 30)?;
        let response: PcWebSearchResponse =
            serde_json::from_slice(&body).map_err(|err| SodaError::Network {
                reason: format!("搜索 JSON 解析失败: {err}"),
            })?;
        if response.status_code != 0 {
            let msg = if response.status_info.status_msg.trim().is_empty() {
                "unknown error".to_string()
            } else {
                response.status_info.status_msg
            };
            return Err(libresoda::SodaError::api(response.status_code, msg).into());
        }

        let mut songs = Vec::new();
        let mut song_ids = HashSet::new();
        let mut artists = Vec::new();
        let mut artist_ids = HashSet::new();
        let mut top_artists = Vec::new();
        let mut top_artist_ids = HashSet::new();
        let mut albums = Vec::new();
        let mut album_ids = HashSet::new();
        let mut playlists = Vec::new();
        let mut playlist_ids = HashSet::new();
        let mut saw_has_more_flag = false;
        let mut any_group_has_more = false;

        for group in response.result_groups {
            if let Some(flag) = group.has_more {
                saw_has_more_flag = true;
                if flag {
                    any_group_has_more = true;
                }
            }
            // 官方综合页把最匹配的相关歌手放在 `top_results` 组，对应「你可能想搜」。
            let is_top = group.id == "top_results";
            for item in group.data {
                let entity = item.entity;
                if let Some(track) = entity.track.filter(|track| !track.id.is_empty()) {
                    let song = build_song_from_track(&track);
                    if song_ids.insert(song_track_id(&song)) {
                        songs.push(song);
                    }
                }
                if let Some(artist) = entity.artist.filter(|artist| !artist.id.is_empty()) {
                    let summary = ArtistSummary {
                        id: artist.id,
                        name: artist.name,
                        avatar: build_image_url(&artist.url_avatar, "~c5_300x300.jpg"),
                        track_count: artist.count_tracks,
                        follower_count: artist.stats.count_collected,
                    };
                    if is_top && top_artist_ids.insert(summary.id.clone()) {
                        top_artists.push(summary.clone());
                    }
                    if artist_ids.insert(summary.id.clone()) {
                        artists.push(summary);
                    }
                }
                if let Some(album) = entity.album.filter(|album| !album.id.is_empty()) {
                    if album_ids.insert(album.id.clone()) {
                        albums.push(AlbumSummary {
                            id: album.id,
                            name: album.name,
                            cover: build_image_url(&album.url_cover, "~c5_300x300.jpg"),
                            artist: libresoda::soda::types::join_track_artists(&album.artists),
                            track_count: album.count_tracks,
                        });
                    }
                }
                if let Some(playlist) = entity.playlist.filter(|playlist| !playlist.id.is_empty()) {
                    if playlist_ids.insert(playlist.id.clone()) {
                        let name = if playlist.public_title.is_empty() {
                            playlist.title.clone()
                        } else {
                            playlist.public_title.clone()
                        };
                        let creator = if playlist.owner.public_name.is_empty() {
                            playlist.owner.nickname.clone()
                        } else {
                            playlist.owner.public_name.clone()
                        };
                        playlists.push(PlaylistSummary {
                            id: playlist.id,
                            name,
                            cover: build_image_url(&playlist.url_cover, "~c5_300x300.jpg"),
                            track_count: playlist.count_tracks,
                            creator,
                            is_private: false,
                        });
                    }
                }
            }
        }

        let any_items =
            !songs.is_empty() || !artists.is_empty() || !albums.is_empty() || !playlists.is_empty();
        let has_more = if saw_has_more_flag {
            any_group_has_more && any_items
        } else {
            any_items
        };

        Ok(SearchResultsPage {
            results: SearchResults {
                tracks: self.remember(songs),
                top_artists,
                artists,
                albums,
                playlists,
            },
            has_more,
        })
    }

    /// 实时搜索联想：调用官方 `/luna/pc/sug` 返回关键词补全与实体类型建议。
    pub fn search_suggest(&self, keyword: String) -> Result<Vec<SearchSuggestion>, SodaError> {
        let trimmed = keyword.trim();
        if trimmed.is_empty() {
            return Ok(Vec::new());
        }
        let value = self.soda.suggest(trimmed)?;
        check_api_status_code(&value)?;
        Ok(parse_search_suggestions(&value))
    }

    /// 官方热搜 / 推荐搜索词：调用 `/luna/suggest-words/default`。
    pub fn hot_search_words(&self) -> Result<Vec<HotSearchWord>, SodaError> {
        let value = self.soda.suggest_words("default")?;
        check_api_status_code(&value)?;
        Ok(parse_hot_search_words(&value))
    }

    /// 发现页推荐歌单：优先用官方发现流的歌单分组（按服务端标题分类），
    /// 没有分组时回退到「推荐歌单」接口。
    pub fn discover_playlists(&self) -> Result<Vec<PlaylistGroup>, SodaError> {
        // 发现流失败通常不致命（还有推荐歌单接口兜底），但鉴权失效必须立刻向上通知重登。
        let value = match self.soda.fetch_discover() {
            Ok(value) => Some(value),
            Err(err) => {
                let converted: SodaError = err.into();
                if matches!(converted, SodaError::Auth { .. }) {
                    return Err(converted);
                }
                None
            }
        };
        let mut groups = Vec::new();
        let mut seen = HashSet::new();
        let mut exposure = Vec::new();

        if let Some(blocks) = value
            .as_ref()
            .and_then(|value| value.get("blocks"))
            .and_then(serde_json::Value::as_array)
        {
            for block in blocks {
                let block_type = block
                    .get("type")
                    .and_then(serde_json::Value::as_str)
                    .unwrap_or_default();
                if block_type != "discover_feed_playlist" {
                    continue;
                }
                let title = block
                    .get("title")
                    .or_else(|| block.get("block_title"))
                    .and_then(serde_json::Value::as_str)
                    .unwrap_or("推荐歌单")
                    .trim()
                    .to_string();
                let items = block
                    .get("inner_block")
                    .and_then(serde_json::Value::as_array)
                    .map(Vec::as_slice)
                    .unwrap_or(&[]);
                let playlists =
                    collect_discover_playlists_from_items(items, &mut exposure, &mut seen);
                if !playlists.is_empty() {
                    groups.push(PlaylistGroup { title, playlists });
                }
            }
        }

        if groups.is_empty() {
            let list = self.soda.get_recommend_playlists()?;
            let mut playlists = Vec::new();
            for playlist in list {
                if playlist.id.is_empty() || !seen.insert(playlist.id.clone()) {
                    continue;
                }
                if let Ok(pid) = playlist.id.parse::<u64>() {
                    if !exposure.contains(&pid) {
                        exposure.push(pid);
                    }
                }
                playlists.push(PlaylistSummary {
                    id: playlist.id,
                    name: playlist.name,
                    cover: playlist.cover,
                    track_count: playlist.track_count,
                    creator: playlist.creator,
                    is_private: false,
                });
            }
            if !playlists.is_empty() {
                groups.push(PlaylistGroup {
                    title: "推荐歌单".to_string(),
                    playlists,
                });
            }
        }

        *self
            .discover_seen
            .lock()
            .unwrap_or_else(|err| err.into_inner()) = DiscoverSeenState {
            exposure_ids: exposure,
            playlist_ids: seen,
        };

        Ok(groups)
    }

    /// 发现页推荐歌单的下一批。
    ///
    /// 先以数字版 `exposure_radio_list` 依次请求 `discover/mix`（`discover_playlist_mix` /
    /// `discover_feed_playlist`）；若接口未吐出新歌单，则自动再拉一次 `fetch_discover` 并按
    /// 已有歌单去重增量追加，避免按钮点击后数量停滞。
    pub fn discover_playlists_more(&self) -> Result<Vec<PlaylistSummary>, SodaError> {
        let (mut exposure, mut known_ids) = {
            let guard = self
                .discover_seen
                .lock()
                .unwrap_or_else(|err| err.into_inner());
            (guard.exposure_ids.clone(), guard.playlist_ids.clone())
        };

        let mut last_err: Option<SodaError> = None;

        if !exposure.is_empty() {
            for block_type in ["discover_playlist_mix", "discover_feed_playlist"] {
                let body = build_discover_more_body(block_type, &exposure);
                match self.soda.fetch_discover_mix_body(&body) {
                    Ok(value) => {
                        let items = value
                            .get("inner_block")
                            .and_then(serde_json::Value::as_array)
                            .map(Vec::as_slice)
                            .unwrap_or(&[]);
                        let fresh = collect_discover_playlists_from_items(
                            items,
                            &mut exposure,
                            &mut known_ids,
                        );
                        if !fresh.is_empty() {
                            let mut guard = self
                                .discover_seen
                                .lock()
                                .unwrap_or_else(|err| err.into_inner());
                            guard.exposure_ids = exposure;
                            guard.playlist_ids = known_ids;
                            return Ok(fresh);
                        }
                    }
                    Err(err) => {
                        let converted: SodaError = err.into();
                        if matches!(converted, SodaError::Auth { .. }) {
                            return Err(converted);
                        }
                        last_err = Some(converted);
                    }
                }
            }
        }

        // 若 discover/mix 未返回未曝光歌单，复用 fetch_discover 换批接口挑出不重复条目增量追加。
        if let Ok(value) = self.soda.fetch_discover() {
            let mut fresh = Vec::new();
            for block in value
                .get("blocks")
                .and_then(serde_json::Value::as_array)
                .into_iter()
                .flatten()
            {
                let block_type = block
                    .get("type")
                    .and_then(serde_json::Value::as_str)
                    .unwrap_or_default();
                if block_type != "discover_feed_playlist" {
                    continue;
                }
                let items = block
                    .get("inner_block")
                    .and_then(serde_json::Value::as_array)
                    .map(Vec::as_slice)
                    .unwrap_or(&[]);
                fresh.extend(collect_discover_playlists_from_items(
                    items,
                    &mut exposure,
                    &mut known_ids,
                ));
            }
            if !fresh.is_empty() {
                let mut guard = self
                    .discover_seen
                    .lock()
                    .unwrap_or_else(|err| err.into_inner());
                guard.exposure_ids = exposure;
                guard.playlist_ids = known_ids;
                return Ok(fresh);
            }
        }

        if let Some(err) = last_err {
            return Err(err);
        }

        let mut guard = self
            .discover_seen
            .lock()
            .unwrap_or_else(|err| err.into_inner());
        guard.exposure_ids = exposure;
        guard.playlist_ids = known_ids;
        Ok(Vec::new())
    }

    /// 我创建的歌单（需要登录态，自动按 `has_more` / `next_cursor` 拉取全部页）。
    pub fn my_playlists(&self) -> Result<Vec<PlaylistSummary>, SodaError> {
        let mut cursor = String::new();
        let mut seen_cursors = HashSet::new();
        let mut seen_ids = HashSet::new();
        let mut out = Vec::new();

        for _ in 0..20 {
            let page = self.soda.get_my_playlists(&cursor, 100)?;
            for playlist in page.playlists {
                if playlist.id.is_empty() || !seen_ids.insert(playlist.id.clone()) {
                    continue;
                }
                let is_private = playlist.extra_get("is_private") == Some("true");
                out.push(PlaylistSummary {
                    id: playlist.id,
                    name: playlist.name,
                    cover: playlist.cover,
                    track_count: playlist.track_count,
                    creator: playlist.creator,
                    is_private,
                });
            }
            let next = page.next_cursor.trim().to_string();
            if !page.has_more
                || next.is_empty()
                || next == cursor
                || !seen_cursors.insert(next.clone())
            {
                break;
            }
            cursor = next;
        }
        Ok(out)
    }

    /// 歌单内的曲目。
    pub fn playlist_tracks(&self, playlist_id: String) -> Result<Vec<Track>, SodaError> {
        let songs = self.soda.get_playlist_songs(&playlist_id)?;
        Ok(self.remember(songs))
    }

    /// 新建歌单，可选同时添加首批歌曲；返回新歌单 ID。
    pub fn create_playlist(
        &self,
        name: String,
        is_private: bool,
        track_ids: Vec<String>,
    ) -> Result<String, SodaError> {
        let media = self.media_refs_for_track_ids(&track_ids);
        let id = if media.is_empty() {
            self.soda.create_playlist(&name, is_private, &[])?
        } else {
            self.soda
                .create_playlist_with_media(&name, is_private, &media)?
        };
        Ok(id)
    }

    /// 修改歌单名称与隐私设置（成功回包不含 `status_code`，走 `response_is_ok` 校验）。
    pub fn update_playlist_info(
        &self,
        playlist_id: String,
        name: String,
        is_private: bool,
    ) -> Result<(), SodaError> {
        let resp = self.soda.update_playlist_info(
            &playlist_id,
            Some(&name),
            None,
            Some(is_private),
            None,
        )?;
        ensure_playlist_write_ok(&resp)
    }

    /// 删除指定歌单。
    pub fn delete_playlist(&self, playlist_id: String) -> Result<(), SodaError> {
        let resp = self.soda.delete_playlists(&[playlist_id])?;
        ensure_playlist_write_ok(&resp)
    }

    /// 向歌单追加歌曲。
    pub fn append_playlist_tracks(
        &self,
        playlist_id: String,
        track_ids: Vec<String>,
    ) -> Result<(), SodaError> {
        let media = self.media_refs_for_track_ids(&track_ids);
        let resp = self.soda.append_playlist_media(&playlist_id, &media)?;
        ensure_playlist_write_ok(&resp)
    }

    /// 从歌单移除歌曲。
    pub fn delete_playlist_tracks(
        &self,
        playlist_id: String,
        track_ids: Vec<String>,
    ) -> Result<(), SodaError> {
        let media = self.media_refs_for_track_ids(&track_ids);
        let resp = self.soda.delete_playlist_media(&playlist_id, &media)?;
        ensure_playlist_write_ok(&resp)
    }

    /// 调整歌单内歌曲顺序（传入期望顺序的完整 track_id 列表）。
    pub fn sort_playlist_tracks(
        &self,
        playlist_id: String,
        track_ids: Vec<String>,
    ) -> Result<(), SodaError> {
        let media = self.media_refs_for_track_ids(&track_ids);
        let resp = self.soda.sort_playlist_media(&playlist_id, &media)?;
        ensure_playlist_write_ok(&resp)
    }

    /// 解析外部歌单链接、分享文案或纯文本曲目清单。
    pub fn parse_playlist_import_input(
        &self,
        raw_input: String,
    ) -> Result<ImportedPlaylistSource, SodaError> {
        let parsed = parse_import_input(&raw_input).map_err(|err| SodaError::Network {
            reason: err.to_string(),
        })?;
        Ok(ImportedPlaylistSource {
            source_name: parsed.source_name,
            playlist_title: parsed.playlist_title,
            tracks: parsed
                .tracks
                .into_iter()
                .map(|track| ImportedSourceTrack {
                    title: track.title,
                    artists: track.artists,
                    duration_ms: track.duration_ms,
                })
                .collect(),
        })
    }

    /// 为单首外部曲目检索并评估汽水曲库候选（同时缓存候选的 MediaRef 供建单写入）。
    pub fn match_imported_track(
        &self,
        title: String,
        artists: Vec<String>,
        duration_ms: i64,
    ) -> Result<ImportTrackMatch, SodaError> {
        let trimmed_title = title.trim().to_string();
        if trimmed_title.is_empty() {
            return Ok(ImportTrackMatch {
                tier: ImportMatchTier::None.as_str().to_string(),
                best: None,
                candidates: Vec::new(),
            });
        }
        let first_artist = artists
            .first()
            .map(String::as_str)
            .map(str::trim)
            .unwrap_or_default();
        let primary_query = if first_artist.is_empty() {
            trimmed_title.clone()
        } else {
            format!("{trimmed_title} {first_artist}")
        };

        let first_page = self.search_all_page(primary_query.clone(), 1)?;
        let mut pool = first_page.results.tracks;
        let initial = rank_import_candidates(&trimmed_title, &artists, duration_ms, pool.clone());

        if initial.tier != ImportMatchTier::Exact.as_str() {
            let bare_title = strip_bracket_suffixes(&trimmed_title).trim().to_string();
            let fallback_query = if bare_title.is_empty() {
                trimmed_title.clone()
            } else {
                bare_title
            };
            if fallback_query != primary_query {
                if let Ok(extra_page) = self.search_all_page(fallback_query, 1) {
                    let mut seen_ids: HashSet<String> =
                        pool.iter().map(|track| track.id.clone()).collect();
                    for track in extra_page.results.tracks {
                        if seen_ids.insert(track.id.clone()) {
                            pool.push(track);
                        }
                    }
                    return Ok(rank_import_candidates(
                        &trimmed_title,
                        &artists,
                        duration_ms,
                        pool,
                    ));
                }
            }
        }

        Ok(initial)
    }

    /// 读取账号云端最近播放曲目（首页/单页快捷入口）。
    pub fn recently_played(&self, count: i64) -> Result<Vec<Track>, SodaError> {
        Ok(self.recently_played_page(String::new(), count)?.tracks)
    }

    /// 分页读取账号云端最近播放曲目。
    pub fn recently_played_page(
        &self,
        cursor: String,
        count: i64,
    ) -> Result<TracksPage, SodaError> {
        let trimmed_cursor = cursor.trim().to_string();
        let value = self
            .soda
            .recently_played_media(&trimmed_cursor, count, "track", "")?;
        check_api_status_code(&value)?;
        let songs = parse_recently_played_songs(&value);
        let (next_cursor, raw_has_more) = extract_pagination_meta(&value);
        let has_more = raw_has_more
            && !songs.is_empty()
            && !next_cursor.is_empty()
            && next_cursor != trimmed_cursor;
        Ok(TracksPage {
            tracks: self.remember(songs),
            next_cursor,
            has_more,
        })
    }

    /// 诊断最近播放接口返回结构（脱敏，只返回字段名、状态码、列表长度与解析结果数量）。
    pub fn recently_played_probe(&self, count: i64) -> Result<String, SodaError> {
        let value = self.soda.recently_played_media("", count, "track", "")?;
        check_api_status_code(&value)?;
        let songs = parse_recently_played_songs(&value);
        Ok(describe_recently_played_shape(&value, &songs))
    }

    /// 从云端最近播放中移除指定曲目。
    pub fn delete_recently_played(&self, track_id: String) -> Result<(), SodaError> {
        let media = self.media_ref_for_track_id(&track_id);
        let resp = self.soda.delete_recently_played_media(&[media])?;
        ensure_playlist_write_ok(&resp)
    }

    /// 读取听歌墙统计（总听歌时长与本周听歌时长，单位：秒）。
    pub fn music_wall_stats(&self) -> Result<MusicWallStats, SodaError> {
        let value = self.soda.my_music_wall("", "")?;
        check_api_status_code(&value)?;
        Ok(parse_music_wall_stats(&value))
    }

    /// 仅向云端最近播放追加记录（带瞬时重试与写回包校验）。
    pub fn record_recently_played(&self, track_id: String) -> Result<(), SodaError> {
        if !self.has_cookie() || track_id.trim().is_empty() {
            return Ok(());
        }
        let media = self.media_ref_for_track_id(&track_id);
        self.append_recently_played_with_retry(&media)
    }

    /// 上报开播并同步记录至云端最近播放（未登录时静默跳过；applog/action 埋点异常不打断，
    /// 最近播放写接口异常时向上返回以便日志感知）。
    pub fn report_play_start(&self, track_id: String) -> Result<(), SodaError> {
        if !self.has_cookie() || track_id.trim().is_empty() {
            return Ok(());
        }
        let media = self.media_ref_for_track_id(&track_id);
        let identity = self.applog_identity();
        let _ = self.soda.report_play_start(&identity, &media);
        let _ = self
            .soda
            .report_play_action(&PlayAction::track(media.id.clone()));
        self.append_recently_played_with_retry(&media)
    }

    /// 上报首段播放进度（applog 埋点）。
    pub fn report_play_progress(
        &self,
        track_id: String,
        position_sec: f64,
        duration_sec: f64,
    ) -> Result<(), SodaError> {
        if !self.has_cookie() || track_id.trim().is_empty() || duration_sec <= 0.0 {
            return Ok(());
        }
        let media = self.media_ref_for_track_id(&track_id);
        let _ = self.soda.report_play_progress(
            &self.applog_identity(),
            &media,
            position_sec.max(0.0),
            duration_sec,
            true,
        );
        Ok(())
    }

    /// 上报单曲有效播放时长（暂停 / 切歌 / 播完时调用）。
    pub fn report_play_duration(
        &self,
        track_id: String,
        played_ms: i64,
        duration_sec: f64,
        finished: bool,
    ) -> Result<(), SodaError> {
        if !self.has_cookie() || track_id.trim().is_empty() || played_ms <= 0 {
            return Ok(());
        }
        let media = self.media_ref_for_track_id(&track_id);
        let reason = if finished {
            PlayEndReason::Finished
        } else {
            PlayEndReason::Next
        };
        let _ = self.soda.report_play_duration(
            &self.applog_identity(),
            &media,
            played_ms,
            duration_sec.max(0.0),
            reason,
            played_ms,
            0,
            true,
        );
        Ok(())
    }

    /// 专辑内的曲目。
    pub fn album_tracks(&self, album_id: String) -> Result<Vec<Track>, SodaError> {
        let songs = self.soda.get_album_songs(&album_id)?;
        Ok(self.remember(songs))
    }

    /// 分页获取音乐人歌曲。
    pub fn artist_tracks_page(
        &self,
        artist_id: String,
        cursor: String,
        count: i64,
    ) -> Result<TracksPage, SodaError> {
        let trimmed_cursor = cursor.trim().to_string();
        let page_size = if count <= 0 { 100 } else { count.min(100) };
        let value = self
            .soda
            .list_artist_tracks(&artist_id, &trimmed_cursor, page_size)?;
        let status_code = value
            .get("status_code")
            .and_then(serde_json::Value::as_i64)
            .unwrap_or(0);
        if status_code != 0 {
            let msg = value
                .pointer("/status_info/status_msg")
                .and_then(serde_json::Value::as_str)
                .unwrap_or("unknown error");
            return Err(libresoda::SodaError::api(status_code, msg).into());
        }
        let songs = parse_artist_tracks_array(&value);
        let (next_cursor, raw_has_more) = extract_pagination_meta(&value);
        let has_more = raw_has_more
            && !songs.is_empty()
            && !next_cursor.is_empty()
            && next_cursor != trimmed_cursor;
        Ok(TracksPage {
            tracks: self.remember(songs),
            next_cursor,
            has_more,
        })
    }

    /// 音乐人的全部歌曲（自动按 `has_more` / `next_cursor` 分页拉取，最多 20 页）。
    pub fn artist_tracks(&self, artist_id: String) -> Result<Vec<Track>, SodaError> {
        let mut cursor = String::new();
        let mut seen_cursors = HashSet::new();
        let mut seen_ids = HashSet::new();
        let mut all = Vec::new();
        for _ in 0..20 {
            let page = self.artist_tracks_page(artist_id.clone(), cursor.clone(), 100)?;
            for track in page.tracks {
                if seen_ids.insert(track.id.clone()) {
                    all.push(track);
                }
            }
            if !page.has_more
                || page.next_cursor.is_empty()
                || page.next_cursor == cursor
                || !seen_cursors.insert(page.next_cursor.clone())
            {
                break;
            }
            cursor = page.next_cursor;
        }
        Ok(all)
    }

    /// 听歌模式（场景模式）列表。首次成功后缓存，后续打开直接返回。
    pub fn feed_scenes(&self) -> Result<Vec<Scene>, SodaError> {
        if let Some(cached) = self
            .scenes_cache
            .lock()
            .unwrap_or_else(|err| err.into_inner())
            .as_ref()
        {
            return Ok(cached.clone());
        }
        let mode = self.soda.feed_mode()?;
        let scenes: Vec<Scene> = mode
            .scenes()
            .into_iter()
            .map(|scene| Scene {
                text: scene.text,
                entry_type: scene.entry_type,
                scene_mode_id: scene.scene_mode_id,
                sub_queue_type: scene.sub_queue_type,
                cover: scene.cover_url,
            })
            .collect();
        *self
            .scenes_cache
            .lock()
            .unwrap_or_else(|err| err.into_inner()) = Some(scenes.clone());
        Ok(scenes)
    }

    /// 一页推荐队列。
    ///
    /// `scene_mode_id >= 0` 走听歌模式；否则 `sub_queue_type` 为空表示首页推荐
    /// （`familiar` / `fresh` 是本地熟悉/新鲜模式）。
    pub fn recommend(
        &self,
        scene_mode_id: i64,
        sub_queue_type: String,
    ) -> Result<Vec<Track>, SodaError> {
        let now = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|elapsed| elapsed.as_secs())
            .unwrap_or(0);

        // 同一场景连续取页时递增时长计数；切换场景从 1 重新开始。
        let key = (scene_mode_id, sub_queue_type.clone());
        {
            let mut last = self
                .last_recommend_key
                .lock()
                .unwrap_or_else(|err| err.into_inner());
            if last.as_ref() != Some(&key) {
                *self
                    .recommend_counter
                    .lock()
                    .unwrap_or_else(|err| err.into_inner()) = 0;
            }
            *last = Some(key);
        }
        let counter = {
            let mut slot = self
                .recommend_counter
                .lock()
                .unwrap_or_else(|err| err.into_inner());
            *slot += 1;
            *slot
        };
        let first = counter == 1;

        let mut body = serde_json::json!({
            "played_media": [],
            "did_first_use_time": now,
            "is_first_request": first,
            "is_did_first_request": first,
            "feed_counts": { "mix_session_count": counter },
        });
        if scene_mode_id >= 0 {
            body["feed_preference"] = serde_json::json!({ "scene_mode_id": scene_mode_id });
        } else if !sub_queue_type.trim().is_empty() {
            body["feed_preference"] =
                serde_json::json!({ "preference_mode": sub_queue_type.trim() });
        }

        let value = self.soda.fetch_feed_song_tab(&body)?;
        let items = value
            .get("items")
            .and_then(|value| value.as_array())
            .ok_or(SodaError::Internal {
                reason: "推荐响应缺少 items".to_string(),
            })?;
        let songs = items
            .iter()
            .filter(|item| item.get("type").and_then(|value| value.as_str()) == Some("track"))
            .filter_map(|item| item.pointer("/entity/track_wrapper/track"))
            .filter_map(song_from_track_json)
            .collect::<Vec<_>>();
        Ok(self.remember(songs))
    }

    /// 下载并解密到本地缓存，返回可直接交给播放器的文件路径。
    ///
    /// 已存在的缓存直接返回。`preview=true` 表示只拿到试听片段（无整曲权益或没配签名）。
    pub fn resolve_track(&self, track_id: String) -> Result<ResolvedTrack, SodaError> {
        let song = {
            let table = self.songs.lock().unwrap_or_else(|err| err.into_inner());
            table.get(&track_id).cloned()
        };
        let Some(song) = song else {
            // 曲目不在内存表里（例如启动时优先播放的本地缓存曲目）：直接按缓存文件名找回
            // 已落盘的音频，避免“曲目不在本地列表里”而无法播放/续播。
            let preferred_tag = quality_tag(&self.soda.quality_preference());
            if let Some(resolved) = find_cached_track(&self.cache_dir, &track_id, &preferred_tag) {
                return Ok(resolved);
            }
            return Err(SodaError::Internal {
                reason: "曲目不在本地列表里，请重新搜索或打开歌单".to_string(),
            });
        };

        let ext = song.ext.trim();
        let ext = if ext.is_empty() { "m4a" } else { ext };
        let tag = quality_tag(&self.soda.quality_preference());
        let path = self.cache_dir.join(format!("{track_id}-{tag}.{ext}"));
        let track_lock = track_download_lock(&self.track_locks, &track_id);
        let _download_guard = track_lock.lock().unwrap_or_else(|err| err.into_inner());
        if path.is_file() {
            let cached_label = std::fs::read_to_string(quality_sidecar(&path))
                .ok()
                .map(|text| text.trim().to_string())
                .filter(|text| !text.is_empty());
            let quality = match cached_label {
                Some(label) => format!("{label} · 已缓存"),
                None => "已缓存".to_string(),
            };
            return Ok(ResolvedTrack {
                path: path.to_string_lossy().into_owned(),
                quality,
                preview: false,
            });
        }

        std::fs::create_dir_all(&self.cache_dir).map_err(|err| SodaError::Internal {
            reason: format!("缓存目录不可用: {err}"),
        })?;
        let info = download_with_retry(&self.soda, &song, &path)?;
        let quality = describe_quality(&info);
        // 与音频文件放一起，缓存命中时还能显示真实档位（和桌面端一致）。
        let _ = std::fs::write(quality_sidecar(&path), &quality);
        let limit = *self
            .cache_limit
            .lock()
            .unwrap_or_else(|err| err.into_inner());
        enforce_cache_limit(&self.cache_dir, limit);
        Ok(ResolvedTrack {
            path: path.to_string_lossy().into_owned(),
            quality,
            preview: info.is_preview,
        })
    }

    /// 后台预取：把列表里前几首下载解密到缓存，点播时直接命中。立即返回。
    ///
    /// 尽力而为：失败不抛，点播时会再走一次 `resolve_track`。
    pub fn prefetch(&self, track_ids: Vec<String>) {
        let songs: Vec<Song> = {
            let table = self.songs.lock().unwrap_or_else(|err| err.into_inner());
            track_ids
                .iter()
                .filter_map(|id| table.get(id).cloned())
                .collect()
        };
        if songs.is_empty() {
            return;
        }
        let soda = Arc::clone(&self.soda);
        let dir = self.cache_dir.clone();
        let tag = quality_tag(&self.soda.quality_preference());
        let limit = *self
            .cache_limit
            .lock()
            .unwrap_or_else(|err| err.into_inner());
        let track_locks = Arc::clone(&self.track_locks);
        std::thread::spawn(move || {
            for song in songs {
                let track_id = song_track_id(&song);
                let ext = song.ext.trim();
                let ext = if ext.is_empty() { "m4a" } else { ext };
                let path = dir.join(format!("{track_id}-{tag}.{ext}"));
                let track_lock = track_download_lock(&track_locks, &track_id);
                let _download_guard = track_lock.lock().unwrap_or_else(|err| err.into_inner());
                if path.is_file() {
                    continue;
                }
                let _ = std::fs::create_dir_all(&dir);
                if let Ok(info) = download_with_retry(&soda, &song, &path) {
                    let _ = std::fs::write(quality_sidecar(&path), describe_quality(&info));
                    enforce_cache_limit(&dir, limit);
                }
            }
        });
    }

    /// 设置音质档位：`""`/`auto` 不设上限；`hires`/`lossless`/`dolby`/`highest`/`medium`/`low`。
    pub fn set_quality_preference(&self, tier: String) {
        self.soda.set_quality_preference(tier);
    }

    /// 当前音质档位（空串表示自动）。
    pub fn quality_preference(&self) -> String {
        self.soda.quality_preference()
    }

    /// 喜欢一首歌：写入服务端「我喜欢的音乐」。
    ///
    /// `track_id` 是本地表的键（`song_track_id`）；收藏接口要的是曲目媒体的 `Song::id`，
    /// 所以查回原始 Song 再取 `id`。
    pub fn like_track(&self, track_id: String) -> Result<(), SodaError> {
        let song = song_for(self, &track_id)?;
        self.soda
            .collect_media(&[MediaRef::track(song.id.clone())])?;
        Ok(())
    }

    /// 取消喜欢。
    pub fn unlike_track(&self, track_id: String) -> Result<(), SodaError> {
        let song = song_for(self, &track_id)?;
        self.soda
            .uncollect_media(&[MediaRef::track(song.id.clone())])?;
        Ok(())
    }

    /// 取歌词（优先保留汽水原始逐字时间轴；普通 LRC 则逐行兜底）。
    ///
    /// 冷启动优先播放的缓存曲目不在内存曲目表里；歌词接口只按 `track_id` 取词，
    /// 缺表时直接使用传入 `track_id` 兜底，避免“曲目不在本地列表里”看不到歌词。
    pub fn lyrics(&self, track_id: String) -> Result<Vec<LyricLine>, SodaError> {
        let real_track_id = {
            let table = self.songs.lock().unwrap_or_else(|err| err.into_inner());
            table
                .get(&track_id)
                .and_then(|song| {
                    song.extra_get("track_id")
                        .filter(|v| !v.trim().is_empty())
                        .map(str::to_string)
                })
                .unwrap_or(track_id)
        };
        let response = fetch_web_track_v2(&self.soda, &real_track_id)?;
        if response.lyric.content.trim().is_empty() {
            return Ok(Vec::new());
        }
        Ok(parse_soda_rich_lyrics(&response.lyric.content))
    }

    /// 设置音频缓存上限（字节，0 = 不限制），设置后立即按需淘汰较旧的文件。
    pub fn set_cache_limit(&self, bytes: i64) {
        let limit = bytes.max(0) as u64;
        *self
            .cache_limit
            .lock()
            .unwrap_or_else(|err| err.into_inner()) = limit;
        enforce_cache_limit(&self.cache_dir, limit);
    }

    /// 当前音频缓存占用（字节）。
    pub fn cache_size_bytes(&self) -> i64 {
        directory_size(&self.cache_dir) as i64
    }

    /// 清空音频缓存，返回释放的字节数。
    pub fn clear_cache(&self) -> i64 {
        let freed = directory_size(&self.cache_dir);
        if let Ok(entries) = std::fs::read_dir(&self.cache_dir) {
            for entry in entries.flatten() {
                let path = entry.path();
                if path.is_file() {
                    let _ = std::fs::remove_file(&path);
                }
            }
        }
        freed as i64
    }

    /// 清空内存里的登录态。调用方负责删除自己保存的 Cookie 文件。
    pub fn logout(&self) {
        self.soda.set_cookie("");
        self.user_id
            .lock()
            .unwrap_or_else(|err| err.into_inner())
            .clear();
        *self
            .scenes_cache
            .lock()
            .unwrap_or_else(|err| err.into_inner()) = None;
        *self
            .recommend_counter
            .lock()
            .unwrap_or_else(|err| err.into_inner()) = 0;
        *self
            .last_recommend_key
            .lock()
            .unwrap_or_else(|err| err.into_inner()) = None;
    }

    /// 更新有序签名服务列表并指定首选节点；当首选节点异常时自动顺延尝试下一个节点。
    pub fn set_signers(
        &self,
        endpoints: Vec<SignerEndpoint>,
        active_id: String,
    ) -> Result<(), SodaError> {
        let mut normalized = Vec::with_capacity(endpoints.len());
        for ep in endpoints {
            let clean_url = normalize_signer_url(&ep.url)?;
            normalized.push(SignerEndpoint {
                id: ep.id,
                url: clean_url,
                token: ep.token.trim().to_string(),
            });
        }
        if normalized.is_empty() {
            return Err(SodaError::Internal {
                reason: "至少需要保留一个签名服务".to_string(),
            });
        }
        self.signer.update(normalized, &active_id);
        Ok(())
    }

    /// 返回当前实际使用的签名服务 id（如发生故障自动切换，会反映切换后的节点）。
    pub fn active_signer_id(&self) -> String {
        self.signer.active_id()
    }
}

impl SodaClient {
    /// 把 `Song` 记进本地表并映射成 UI 记录。
    fn remember(&self, songs: Vec<Song>) -> Vec<Track> {
        let mut table = self.songs.lock().unwrap_or_else(|err| err.into_inner());
        songs
            .into_iter()
            .map(|song| {
                let id = song_track_id(&song);
                let track = Track {
                    id: id.clone(),
                    name: song.name.clone(),
                    artist: song.artist.clone(),
                    album: song.album.clone(),
                    duration: song.duration,
                    cover: song.cover.clone(),
                    vip: song.is_vip,
                };
                table.insert(id, song);
                track
            })
            .collect()
    }

    fn has_cookie(&self) -> bool {
        !self.soda.cookie().trim().is_empty()
    }

    fn media_ref_for_track_id(&self, track_id: &str) -> MediaRef {
        let trimmed = track_id.trim();
        let table = self.songs.lock().unwrap_or_else(|err| err.into_inner());
        let id = table
            .get(trimmed)
            .map(|song| song.id.trim().to_string())
            .filter(|id| !id.is_empty())
            .unwrap_or_else(|| trimmed.to_string());
        MediaRef::track(id)
    }

    fn append_recently_played_with_retry(&self, media: &MediaRef) -> Result<(), SodaError> {
        let mut attempt = 0u8;
        loop {
            match self
                .soda
                .append_recently_played_media(std::slice::from_ref(media))
            {
                Ok(resp) => return ensure_playlist_write_ok(&resp),
                Err(err)
                    if attempt == 0
                        && (err.is_signer_failure()
                            || err.to_string().to_ascii_lowercase().contains("timed out")) =>
                {
                    attempt += 1;
                    std::thread::sleep(std::time::Duration::from_millis(300));
                }
                Err(err) => return Err(err.into()),
            }
        }
    }

    fn media_refs_for_track_ids(&self, track_ids: &[String]) -> Vec<MediaRef> {
        track_ids
            .iter()
            .map(String::as_str)
            .map(str::trim)
            .filter(|id| !id.is_empty())
            .map(|id| self.media_ref_for_track_id(id))
            .collect()
    }

    fn applog_identity(&self) -> ApplogIdentity {
        let mut identity = ApplogIdentity::from_soda(&self.soda);
        if identity.device_id.is_empty() {
            if let Some(qr) = self.soda.qr_device() {
                identity.device_id = qr.device_id;
            }
        }
        identity.user_id = self
            .user_id
            .lock()
            .unwrap_or_else(|err| err.into_inner())
            .clone();
        identity
    }
}

/// 优先解析汽水 `[起始ms,时长ms]<字偏移,字时长,...>字` 逐字格式；未命中则自动回退标准 LRC。
fn parse_soda_rich_lyrics(raw: &str) -> Vec<LyricLine> {
    let mut lines = Vec::new();
    for line in raw.lines() {
        let trimmed = line.trim();
        if trimmed.is_empty() {
            continue;
        }
        let Some((start_ms, duration_ms, content)) = parse_soda_line_header(trimmed) else {
            continue;
        };
        let (text, words) = parse_soda_line_words(content, start_ms);
        if text.trim().is_empty() {
            continue;
        }
        lines.push(LyricLine {
            start_ms,
            duration_ms: duration_ms.max(0),
            text,
            words,
        });
    }
    if !lines.is_empty() {
        lines.sort_by_key(|line| line.start_ms);
        lines.dedup_by(|a, b| a.start_ms == b.start_ms && a.text == b.text);
        sanitize_lyric_lines(&mut lines);
        return lines;
    }
    parse_lrc(raw)
}

fn parse_soda_line_header(line: &str) -> Option<(i64, i64, &str)> {
    let rest = line.strip_prefix('[')?;
    let (start_str, after_start) = rest.split_once(',')?;
    let (dur_str, content) = after_start.split_once(']')?;
    let start_ms: i64 = start_str.trim().parse().ok()?;
    let duration_ms: i64 = dur_str.trim().parse().ok()?;
    Some((start_ms, duration_ms, content))
}

fn parse_word_timing_tag(tag: &str) -> Option<(i64, i64)> {
    let mut parts = tag.split(',');
    let offset_ms: i64 = parts.next()?.trim().parse().ok()?;
    let dur_ms: i64 = parts.next()?.trim().parse().ok()?;
    Some((offset_ms, dur_ms))
}

fn parse_soda_line_words(content: &str, line_start_ms: i64) -> (String, Vec<LyricWord>) {
    let mut text = String::with_capacity(content.len());
    let mut words = Vec::new();
    let mut pos = 0usize;

    while pos < content.len() {
        let Some(open_rel) = content[pos..].find('<') else {
            text.push_str(&content[pos..]);
            break;
        };
        let open_idx = pos + open_rel;
        if open_idx > pos {
            text.push_str(&content[pos..open_idx]);
        }
        let Some(close_rel) = content[open_idx + 1..].find('>') else {
            text.push_str(&content[open_idx..]);
            break;
        };
        let close_idx = open_idx + 1 + close_rel;
        let tag = &content[open_idx + 1..close_idx];
        let after_tag = close_idx + 1;

        if let Some((offset_ms, dur_ms)) = parse_word_timing_tag(tag) {
            let next_open = content[after_tag..]
                .find('<')
                .map(|rel| after_tag + rel)
                .unwrap_or(content.len());
            let token = &content[after_tag..next_open];
            if !token.is_empty() {
                let start_ms = line_start_ms + offset_ms.max(0);
                let end_ms = start_ms + dur_ms.max(0);
                text.push_str(token);
                words.push(LyricWord {
                    text: token.to_string(),
                    start_ms,
                    end_ms,
                });
            }
            pos = next_open;
        } else {
            pos = after_tag;
        }
    }

    (text, words)
}

/// 解析 LRC。支持一行多个时间标签；没有时间标签时按纯文本逐行返回。
fn parse_lrc(raw: &str) -> Vec<LyricLine> {
    let mut lines = Vec::new();
    for line in raw.lines() {
        let line = line.trim();
        if line.is_empty() {
            continue;
        }
        let mut rest = line;
        let mut stamps = Vec::new();
        while let Some(stripped) = rest.strip_prefix('[') {
            let Some(end) = stripped.find(']') else { break };
            if let Some(ms) = parse_lrc_time(&stripped[..end]) {
                stamps.push(ms);
            }
            rest = &stripped[end + 1..];
        }
        let text = rest.trim();
        if text.is_empty() {
            continue;
        }
        for start_ms in stamps {
            lines.push(LyricLine {
                start_ms,
                duration_ms: 0,
                text: text.to_string(),
                words: Vec::new(),
            });
        }
    }
    if lines.is_empty() {
        let mut plain: Vec<LyricLine> = raw
            .lines()
            .map(str::trim)
            .filter(|line| !line.is_empty())
            .map(|line| LyricLine {
                start_ms: 0,
                duration_ms: 0,
                text: line.to_string(),
                words: Vec::new(),
            })
            .collect();
        sanitize_lyric_lines(&mut plain);
        return plain;
    }
    lines.sort_by_key(|line| line.start_ms);
    lines.dedup_by(|a, b| a.start_ms == b.start_ms && a.text == b.text);
    sanitize_lyric_lines(&mut lines);
    lines
}

fn parse_lrc_time(tag: &str) -> Option<i64> {
    let (minutes, rest) = tag.split_once(':')?;
    let minutes: i64 = minutes.trim().parse().ok()?;
    let (seconds, fraction) = match rest.split_once('.') {
        Some((seconds, fraction)) => (seconds, Some(fraction)),
        None => (rest, None),
    };
    let seconds: i64 = seconds.trim().parse().ok()?;
    let millis = fraction
        .map(|fraction| {
            let digits: String = fraction.chars().filter(char::is_ascii_digit).collect();
            match digits.len() {
                0 => 0,
                1 => digits.parse::<i64>().unwrap_or(0) * 100,
                2 => digits.parse::<i64>().unwrap_or(0) * 10,
                3 => digits.parse::<i64>().unwrap_or(0),
                _ => digits[..3].parse::<i64>().unwrap_or(0),
            }
        })
        .unwrap_or(0);
    Some(minutes * 60_000 + seconds * 1000 + millis)
}

/// 音频缓存总占用。
fn directory_size(dir: &Path) -> u64 {
    let Ok(entries) = std::fs::read_dir(dir) else {
        return 0;
    };
    entries
        .flatten()
        .filter_map(|entry| entry.metadata().ok())
        .filter(|meta| meta.is_file())
        .map(|meta| meta.len())
        .sum()
}

/// 超过上限时按最后修改时间从旧到新淘汰；跳过下载中的临时文件。
fn enforce_cache_limit(dir: &Path, limit: u64) {
    if limit == 0 {
        return;
    }
    let Ok(entries) = std::fs::read_dir(dir) else {
        return;
    };
    let mut files: Vec<(PathBuf, u64, std::time::SystemTime)> = Vec::new();
    let mut total = 0u64;
    for entry in entries.flatten() {
        let path = entry.path();
        if !path.is_file() {
            continue;
        }
        let name = path
            .file_name()
            .and_then(|name| name.to_str())
            .unwrap_or("");
        if name.ends_with(".part")
            || name.ends_with(".part.meta")
            || name.ends_with(".part.meta.tmp")
            || name.ends_with(".part.lock")
            || name.ends_with(".dec.tmp")
        {
            continue;
        }
        let Ok(meta) = entry.metadata() else { continue };
        let modified = meta.modified().unwrap_or(std::time::UNIX_EPOCH);
        total += meta.len();
        files.push((path, meta.len(), modified));
    }
    if total <= limit {
        return;
    }
    files.sort_by_key(|(_, _, modified)| *modified);
    for (path, len, _) in files {
        if total <= limit {
            break;
        }
        if std::fs::remove_file(&path).is_ok() {
            total = total.saturating_sub(len);
        }
    }
}

/// 把音质偏好归一成缓存文件名后缀；换档位自然 miss 并另存一份（对齐桌面端）。
fn quality_tag(preference: &str) -> String {
    match preference.trim().to_ascii_lowercase().as_str() {
        "" | "auto" | "best" => "auto".to_string(),
        "hi_res" | "hi-res" | "hires" => "hires".to_string(),
        "flac" | "lossless" => "lossless".to_string(),
        "dolby_atmos" | "dolby" => "dolby".to_string(),
        "hq" | "high" | "highest" => "highest".to_string(),
        "standard" | "320k" | "medium" => "medium".to_string(),
        "128k" | "saver" | "low" => "low".to_string(),
        other => other.to_string(),
    }
}

/// 音质旁注文件：与音频同目录，缓存命中时仍能显示真实档位。
fn quality_sidecar(path: &Path) -> PathBuf {
    let mut name = path.as_os_str().to_owned();
    name.push(".quality");
    PathBuf::from(name)
}

/// 在缓存目录里按 `{track_id}-{tag}.{ext}` 找回已落盘的音频。
///
/// 启动时优先播放的缓存曲目并不在内存 `songs` 表里；`resolve_track` 用它兜底，
/// 让这些曲目也能播放/续播。优先当前音质档位，其他档位命中也能播（曲目 id 为准）。
fn find_cached_track(
    cache_dir: &Path,
    track_id: &str,
    preferred_tag: &str,
) -> Option<ResolvedTrack> {
    let entries = std::fs::read_dir(cache_dir).ok()?;
    let mut best: Option<(u8, ResolvedTrack)> = None;
    for entry in entries.flatten() {
        let path = entry.path();
        let Ok(meta) = entry.metadata() else {
            continue;
        };
        if !meta.is_file() || meta.len() == 0 {
            continue;
        }
        let Some(ext) = path.extension().and_then(|ext| ext.to_str()) else {
            continue;
        };
        // 音频本体扩展名由曲目来源决定；这里只排除旁注、临时与备份文件。
        if matches!(ext, "quality" | "part" | "tmp" | "old" | "lock" | "meta") {
            continue;
        }
        let Some(stem) = path.file_stem().and_then(|stem| stem.to_str()) else {
            continue;
        };
        let Some((id, tag)) = sodam_core::cache::parse_audio_cache_stem(stem) else {
            continue;
        };
        if id != track_id {
            continue;
        }
        let label = std::fs::read_to_string(quality_sidecar(&path))
            .ok()
            .map(|text| text.trim().to_string())
            .filter(|text| !text.is_empty());
        let quality = match label {
            Some(label) => format!("{label} · 已缓存"),
            None => "已缓存".to_string(),
        };
        let preferred = u8::from(tag == preferred_tag);
        match &best {
            Some((top, _)) if *top >= preferred => {}
            _ => {
                best = Some((
                    preferred,
                    ResolvedTrack {
                        path: path.to_string_lossy().into_owned(),
                        quality,
                        preview: false,
                    },
                ))
            }
        }
    }
    best.map(|(_, resolved)| resolved)
}

/// 解析 `/luna/pc/sug` 返回的实时联想词列表并按（文本，类型）去重。
fn parse_search_suggestions(value: &serde_json::Value) -> Vec<SearchSuggestion> {
    let mut out = Vec::new();
    let mut seen = HashSet::new();
    let Some(sugs) = value.get("sugs").and_then(serde_json::Value::as_array) else {
        return out;
    };
    for item in sugs {
        let text = item
            .get("suggestion")
            .and_then(serde_json::Value::as_str)
            .unwrap_or_default()
            .trim()
            .to_string();
        if text.is_empty() {
            continue;
        }
        let content_type = item
            .get("content_type")
            .and_then(serde_json::Value::as_str)
            .unwrap_or_default()
            .trim()
            .to_ascii_lowercase();
        let entity_id = item
            .get("entity")
            .and_then(|entity| {
                entity
                    .get(content_type.as_str())
                    .or_else(|| entity.get("track"))
                    .or_else(|| entity.get("artist"))
                    .or_else(|| entity.get("playlist"))
                    .or_else(|| entity.get("album"))
            })
            .and_then(|inner| inner.get("id"))
            .and_then(serde_json::Value::as_str)
            .or_else(|| item.get("group_id").and_then(serde_json::Value::as_str))
            .unwrap_or_default()
            .trim()
            .to_string();
        if seen.insert((text.clone(), content_type.clone())) {
            out.push(SearchSuggestion {
                text,
                content_type,
                entity_id,
            });
        }
    }
    out
}

fn check_api_status_code(value: &serde_json::Value) -> Result<(), SodaError> {
    let Some(code) = value.get("status_code").and_then(serde_json::Value::as_i64) else {
        return Ok(());
    };
    if code == 0 {
        return Ok(());
    }
    let msg = value
        .pointer("/status_info/status_msg")
        .and_then(serde_json::Value::as_str)
        .unwrap_or("unknown error");
    Err(libresoda::SodaError::api(code, msg).into())
}

fn ensure_playlist_write_ok(value: &serde_json::Value) -> Result<(), SodaError> {
    if response_is_ok(value) {
        return Ok(());
    }
    let code = value
        .get("status_code")
        .and_then(serde_json::Value::as_i64)
        .unwrap_or(-1);
    let msg = response_error_message(value);
    if code == 1_000_014 || msg.to_ascii_uppercase().contains("HIT_SENSITIVE_WORD") {
        return Err(SodaError::Internal {
            reason: "歌单名称包含敏感词，请更换名称后再试".to_string(),
        });
    }
    Err(libresoda::SodaError::api(code, msg).into())
}

fn parse_hot_search_words(value: &serde_json::Value) -> Vec<HotSearchWord> {
    let mut out = Vec::new();
    let mut seen = HashSet::new();
    let Some(list) = value
        .get("suggest_words")
        .and_then(serde_json::Value::as_array)
    else {
        return out;
    };
    for item in list {
        let keyword = item
            .get("keyword")
            .and_then(serde_json::Value::as_str)
            .unwrap_or_default()
            .trim()
            .to_string();
        if keyword.is_empty() || !seen.insert(keyword.to_lowercase()) {
            continue;
        }
        let content_type = item
            .get("type")
            .and_then(serde_json::Value::as_str)
            .unwrap_or_default()
            .trim()
            .to_string();
        let group_id = item
            .get("group_id")
            .and_then(serde_json::Value::as_str)
            .unwrap_or_default()
            .trim()
            .to_string();
        out.push(HotSearchWord {
            keyword,
            content_type,
            group_id,
        });
    }
    out
}

fn try_parse_track_candidate(candidate: &serde_json::Value) -> Option<Song> {
    if !candidate.is_object() {
        return None;
    }
    if let Ok(track) = serde_json::from_value::<libresoda::soda::types::Track>(candidate.clone()) {
        if !track.id.trim().is_empty() {
            return Some(build_song_from_track(&track));
        }
    }
    song_from_track_json(candidate)
}

fn looks_like_standalone_track(item: &serde_json::Value) -> bool {
    item.get("name")
        .or_else(|| item.get("title"))
        .or_else(|| item.get("track_name"))
        .and_then(serde_json::Value::as_str)
        .is_some_and(|s| !s.trim().is_empty())
        || item.get("artists").is_some()
        || item.get("album").is_some()
}

fn song_from_any_recent_item(item: &serde_json::Value) -> Option<Song> {
    const POINTERS: &[&str] = &[
        "/entity/track_wrapper/track",
        "/entity/track",
        "/entity/playable/track",
        "/entity/playable",
        "/track_wrapper/track",
        "/playable/track",
        "/playable",
        "/resources/0/entity/track_wrapper/track",
        "/resources/0/entity/track",
        "/media/track_wrapper/track",
        "/media/track",
        "/media",
        "/track",
        "/track_info",
        "/item/entity/track_wrapper/track",
        "/item/entity/track",
        "/item/track",
        "/entity",
    ];
    for ptr in POINTERS {
        if let Some(candidate) = item.pointer(ptr) {
            if let Some(song) = try_parse_track_candidate(candidate) {
                return Some(song);
            }
        }
    }
    if looks_like_standalone_track(item) {
        return try_parse_track_candidate(item);
    }
    None
}

fn extract_songs_from_recent_array(items: &[serde_json::Value]) -> Vec<Song> {
    let mut out = Vec::new();
    let mut seen = HashSet::new();
    for item in items {
        let Some(song) = song_from_any_recent_item(item) else {
            continue;
        };
        if seen.insert(song_track_id(&song)) {
            out.push(song);
        }
    }
    out
}

fn extract_pagination_meta(value: &serde_json::Value) -> (String, bool) {
    let next_cursor = value
        .get("next_cursor")
        .or_else(|| value.pointer("/data/next_cursor"))
        .and_then(|v| {
            v.as_str()
                .map(|s| s.trim().to_string())
                .or_else(|| v.as_i64().map(|n| n.to_string()))
        })
        .unwrap_or_default();
    let has_more = value
        .get("has_more")
        .or_else(|| value.pointer("/data/has_more"))
        .and_then(serde_json::Value::as_bool)
        .unwrap_or(false);
    (next_cursor, has_more)
}

fn parse_artist_tracks_array(value: &serde_json::Value) -> Vec<Song> {
    value
        .get("tracks")
        .or_else(|| value.pointer("/data/tracks"))
        .and_then(serde_json::Value::as_array)
        .map(|tracks| {
            tracks
                .iter()
                .filter_map(try_parse_track_candidate)
                .collect::<Vec<_>>()
        })
        .unwrap_or_default()
}

fn scan_arrays_for_recent_songs(value: &serde_json::Value, depth: usize) -> Vec<Song> {
    if depth > 4 {
        return Vec::new();
    }
    match value {
        serde_json::Value::Array(items) => {
            let parsed = extract_songs_from_recent_array(items);
            if !parsed.is_empty() {
                return parsed;
            }
            for item in items {
                let nested = scan_arrays_for_recent_songs(item, depth + 1);
                if !nested.is_empty() {
                    return nested;
                }
            }
        }
        serde_json::Value::Object(map) => {
            for child in map.values() {
                let nested = scan_arrays_for_recent_songs(child, depth + 1);
                if !nested.is_empty() {
                    return nested;
                }
            }
        }
        _ => {}
    }
    Vec::new()
}

fn parse_recently_played_songs(value: &serde_json::Value) -> Vec<Song> {
    const LIST_POINTERS: &[&str] = &[
        "/media_resources",
        "/items",
        "/records",
        "/tracks",
        "/media",
        "/media_list",
        "/recently_played_media",
        "/recent_played_media",
        "/recently_played",
        "/recent_media",
        "/recent_tracks",
        "/resources",
        "/list",
        "/history",
        "/play_history",
        "/data/media_resources",
        "/data/items",
        "/data/records",
        "/data/tracks",
        "/data/media",
        "/data/media_list",
        "/data/recently_played_media",
        "/data/recent_played_media",
        "/data/recently_played",
        "/data/recent_media",
        "/data/recent_tracks",
        "/data/resources",
        "/data/list",
        "/data/history",
        "/data/play_history",
    ];
    for ptr in LIST_POINTERS {
        if let Some(items) = value.pointer(ptr).and_then(serde_json::Value::as_array) {
            let songs = extract_songs_from_recent_array(items);
            if !songs.is_empty() {
                return songs;
            }
        }
    }
    scan_arrays_for_recent_songs(value, 0)
}

fn describe_recently_played_shape(value: &serde_json::Value, songs: &[Song]) -> String {
    let status_code = value
        .get("status_code")
        .and_then(serde_json::Value::as_i64)
        .map(|c| c.to_string())
        .unwrap_or_else(|| "缺失".to_string());
    let status_msg = value
        .pointer("/status_info/status_msg")
        .and_then(serde_json::Value::as_str)
        .unwrap_or("");
    let top_keys: Vec<String> = value
        .as_object()
        .map(|obj| {
            obj.iter()
                .map(|(k, v)| match v {
                    serde_json::Value::Array(arr) => format!("{k}[{}]", arr.len()),
                    serde_json::Value::Object(sub) => {
                        let sub_keys = sub.keys().cloned().collect::<Vec<_>>().join(",");
                        format!("{k}{{{sub_keys}}}")
                    }
                    _ => k.clone(),
                })
                .collect()
        })
        .unwrap_or_default();
    let sample_keys = value
        .as_object()
        .and_then(|obj| {
            obj.values()
                .find_map(|v| v.as_array().and_then(|arr| arr.first()))
                .or_else(|| {
                    obj.get("data")
                        .and_then(serde_json::Value::as_object)
                        .and_then(|data| {
                            data.values()
                                .find_map(|v| v.as_array().and_then(|arr| arr.first()))
                        })
                })
        })
        .and_then(serde_json::Value::as_object)
        .map(|item| item.keys().cloned().collect::<Vec<_>>().join(", "))
        .unwrap_or_else(|| "无数组元素".to_string());

    let mut out = format!(
        "status_code={status_code} | status_msg=\"{status_msg}\"\n顶层字段: {}\n首元素键: {}\n解析曲目数: {}",
        if top_keys.is_empty() {
            "非对象".to_string()
        } else {
            top_keys.join(", ")
        },
        sample_keys,
        songs.len(),
    );
    if !songs.is_empty() {
        out.push_str("\n\n-- 解析曲目 --");
        for (idx, song) in songs.iter().take(20).enumerate() {
            out.push_str(&format!(
                "\n{}. [{}] {} - {} ({}s)",
                idx + 1,
                song_track_id(song),
                song.name,
                song.artist,
                song.duration
            ));
        }
    }
    out
}

fn rank_import_candidates(
    title: &str,
    artists: &[String],
    duration_ms: i64,
    candidates: Vec<Track>,
) -> ImportTrackMatch {
    let mut scored: Vec<(ImportMatchTier, i32, usize, Track)> = candidates
        .into_iter()
        .enumerate()
        .map(|(idx, cand)| {
            let (tier, score) = score_import_candidate(
                title,
                artists,
                duration_ms,
                &cand.name,
                &cand.artist,
                cand.duration,
            );
            (tier, score, idx, cand)
        })
        .collect();

    scored.sort_by(|a, b| b.0.cmp(&a.0).then(b.1.cmp(&a.1)).then(a.2.cmp(&b.2)));

    let top_tier = scored
        .first()
        .map(|(tier, _, _, _)| *tier)
        .unwrap_or(ImportMatchTier::None);
    let best = if top_tier == ImportMatchTier::None {
        None
    } else {
        scored.first().map(|(_, _, _, track)| track.clone())
    };
    let top_candidates = scored
        .into_iter()
        .take(6)
        .map(|(_, _, _, track)| track)
        .collect();

    ImportTrackMatch {
        tier: top_tier.as_str().to_string(),
        best,
        candidates: top_candidates,
    }
}

fn parse_music_wall_stats(value: &serde_json::Value) -> MusicWallStats {
    let block = value
        .get("listen_duration")
        .or_else(|| value.get("user_listen_duration"))
        .or_else(|| value.pointer("/data/listen_duration"));
    let total_seconds = block
        .and_then(|obj| obj.get("total_duration"))
        .and_then(serde_json::Value::as_i64)
        .unwrap_or(0)
        .max(0);
    let week_seconds = block
        .and_then(|obj| obj.get("week_duration"))
        .and_then(serde_json::Value::as_i64)
        .unwrap_or(0)
        .max(0);
    MusicWallStats {
        total_seconds,
        week_seconds,
    }
}

fn json_u64_id(value: Option<&serde_json::Value>) -> Option<u64> {
    let value = value?;
    value
        .as_u64()
        .or_else(|| value.as_i64().filter(|&n| n >= 0).map(|n| n as u64))
        .or_else(|| value.as_str().and_then(|s| s.trim().parse::<u64>().ok()))
}

fn build_discover_more_body(block_type: &str, exposure: &[u64]) -> serde_json::Value {
    serde_json::json!({
        "block_type": block_type,
        "sub_channel_id": -2,
        "exposure_radio_list": exposure,
    })
}

fn collect_discover_playlists_from_items(
    items: &[serde_json::Value],
    exposure_out: &mut Vec<u64>,
    seen_playlists: &mut HashSet<String>,
) -> Vec<PlaylistSummary> {
    let mut out = Vec::new();
    for item in items {
        let block_id = json_u64_id(item.get("inner_block_id"));
        if let Some(id) = block_id {
            if !exposure_out.contains(&id) {
                exposure_out.push(id);
            }
        }

        let mut candidates: Vec<&serde_json::Value> = Vec::new();
        if let Some(playlist) = item.pointer("/entity/playlist") {
            candidates.push(playlist);
        }
        if let Some(resources) = item.get("resources").and_then(serde_json::Value::as_array) {
            for res in resources {
                if let Some(playlist) = res.pointer("/entity/playlist") {
                    candidates.push(playlist);
                }
            }
        }

        for playlist in candidates {
            let Some(summary) = playlist_summary_from_value(playlist) else {
                continue;
            };
            if block_id.is_none() {
                if let Ok(pid) = summary.id.parse::<u64>() {
                    if !exposure_out.contains(&pid) {
                        exposure_out.push(pid);
                    }
                }
            }
            if seen_playlists.insert(summary.id.clone()) {
                out.push(summary);
            }
        }
    }
    out
}

/// 发现流/推荐接口里的歌单 JSON → UI 记录。
fn playlist_summary_from_value(playlist: &serde_json::Value) -> Option<PlaylistSummary> {
    let id = playlist
        .get("id")
        .and_then(|v| {
            v.as_str()
                .map(|s| s.trim().to_string())
                .or_else(|| v.as_u64().map(|n| n.to_string()))
                .or_else(|| v.as_i64().filter(|&n| n >= 0).map(|n| n.to_string()))
        })
        .unwrap_or_default();
    if id.is_empty() {
        return None;
    }
    let name = playlist
        .get("public_title")
        .or_else(|| playlist.get("title"))
        .and_then(serde_json::Value::as_str)
        .unwrap_or("歌单")
        .to_string();
    let cover = playlist
        .get("url_cover")
        .and_then(|image| {
            serde_json::from_value::<libresoda::soda::types::Image>(image.clone()).ok()
        })
        .map(|image| build_image_url(&image, "~c5_300x300.jpg"))
        .unwrap_or_default();
    let track_count = playlist
        .get("count_tracks")
        .and_then(serde_json::Value::as_i64)
        .unwrap_or(0);
    Some(PlaylistSummary {
        id,
        name,
        cover,
        track_count,
        creator: String::new(),
        is_private: false,
    })
}

/// 和桌面端 `describe_quality` 一致：实际档位 + 码率（例：`无损 850k`）。
///
/// 服务端 `DownloadInfo.quality` 只是档位键（如 `medium`），真正给人看的是
/// 质量分数对应的档名；码率单位是 bps。
fn describe_quality(info: &libresoda::soda::types::DownloadInfo) -> String {
    let bitrate = info.bitrate.max(0) / 1000;
    let tier = sodam_core::quality::tier_label(sodam_core::quality::stream_rank(info));
    if bitrate > 0 {
        format!("{tier} {bitrate}k")
    } else {
        tier.to_string()
    }
}

/// 下载并解密，签名服务偶发失败时短暂退避重试（最多 2 次）。
fn download_with_retry(
    soda: &Soda,
    song: &Song,
    path: &Path,
) -> std::result::Result<libresoda::soda::types::DownloadInfo, libresoda::SodaError> {
    let mut attempt = 0u32;
    loop {
        match soda.download_with_info(song, path) {
            Ok(info) => return Ok(info),
            Err(err) if err.is_signer_failure() && attempt < 2 => {
                attempt += 1;
                std::thread::sleep(std::time::Duration::from_millis(600 * attempt as u64));
            }
            Err(err) => return Err(err),
        }
    }
}

fn load_or_generate_device(path: &Path) -> std::io::Result<QrDevice> {
    if let Ok(text) = std::fs::read_to_string(path) {
        if let Ok(device) = serde_json::from_str::<QrDevice>(&text) {
            if device.is_valid() {
                return Ok(device);
            }
        }
    }
    let device = QrDevice::generate();
    if let Some(parent) = path.parent() {
        if !parent.as_os_str().is_empty() {
            std::fs::create_dir_all(parent)?;
        }
    }
    let text = serde_json::to_string(&device).map_err(std::io::Error::other)?;
    std::fs::write(path, text)?;
    Ok(device)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn maps_expired_and_unauthenticated_errors_to_auth() {
        assert!(matches!(
            SodaError::from(libresoda::SodaError::api(1_000_016, "session expired")),
            SodaError::Auth { .. }
        ));
        assert!(matches!(
            SodaError::from(libresoda::SodaError::api(1_000_006, "wrong app")),
            SodaError::Auth { .. }
        ));
        assert!(matches!(
            SodaError::from(libresoda::SodaError::api(7, "need login")),
            SodaError::Auth { .. }
        ));
        assert!(matches!(
            SodaError::from(libresoda::SodaError::api(99, "need login")),
            SodaError::Auth { .. }
        ));
        assert!(matches!(
            SodaError::from(libresoda::SodaError::http(
                "http request failed: status 401 (https://api.example/me)"
            )),
            SodaError::Auth { .. }
        ));
        assert!(matches!(
            SodaError::from(libresoda::SodaError::invalid_input("feed requires cookie")),
            SodaError::Auth { .. }
        ));
    }

    #[test]
    fn keeps_non_auth_errors_as_network() {
        assert!(matches!(
            SodaError::from(libresoda::SodaError::api(500, "internal server error")),
            SodaError::Network { .. }
        ));
        assert!(matches!(
            SodaError::from(libresoda::SodaError::http(
                "http request failed: status 502 (https://api.example/feed)"
            )),
            SodaError::Network { .. }
        ));
    }

    #[test]
    fn builtin_signers_expose_both_https_presets() {
        let presets = builtin_signers();
        assert_eq!(presets.len(), 2);
        assert_eq!(presets[0].url, DEFAULT_SIGNER_URL);
        assert_eq!(presets[1].url, BUILTIN_COMMUNITY_SIGNER_URL);
        assert!(presets.iter().all(|p| !p.token.is_empty()));
    }

    #[test]
    fn normalize_signer_url_rejects_empty_and_missing_scheme() {
        assert!(normalize_signer_url("   ").is_err());
        assert!(normalize_signer_url("signer.example.com/sign").is_err());
        assert_eq!(
            normalize_signer_url("  https://signer.example.com/sign  ").unwrap(),
            "https://signer.example.com/sign"
        );
    }

    #[test]
    fn failover_signature_switches_to_next_healthy_endpoint() {
        let endpoints = vec![
            SignerEndpoint {
                id: "s1".to_string(),
                url: "https://s1.example/sign".to_string(),
                token: "t1".to_string(),
            },
            SignerEndpoint {
                id: "s2".to_string(),
                url: "https://s2.example/sign".to_string(),
                token: "t2".to_string(),
            },
            SignerEndpoint {
                id: "s3".to_string(),
                url: "https://s3.example/sign".to_string(),
                token: "t3".to_string(),
            },
        ];
        let failover = FailoverSignature::new(endpoints, "s2");
        let mut tried = Vec::new();
        let res = failover.sign_with(|ep| {
            tried.push(ep.id.clone());
            if ep.id == "s3" {
                let mut resp = SignResponse::default();
                resp.headers
                    .insert("x-helios".to_string(), "ok-from-s3".to_string());
                Ok(resp)
            } else {
                Err(libresoda::SodaError::http("signer error: down"))
            }
        });
        assert!(res.is_ok());
        // 选中 s2 失败 -> 自动尝试下一个 s3 成功并切换活跃节点到 s3
        assert_eq!(tried, vec!["s2", "s3"]);
        assert_eq!(failover.active_id(), "s3");

        // 下次请求直接从切换后的 s3 开始，不再先撞已故障节点
        let mut second_tried = Vec::new();
        let second = failover.sign_with(|ep| {
            second_tried.push(ep.id.clone());
            let mut resp = SignResponse::default();
            resp.headers
                .insert("x-helios".to_string(), "ok-from-s3".to_string());
            Ok(resp)
        });
        assert!(second.is_ok());
        assert_eq!(second_tried, vec!["s3"]);
    }

    #[test]
    fn failover_signature_returns_error_when_all_fail() {
        let endpoints = builtin_signers();
        let failover = FailoverSignature::new(endpoints, "builtin_default");
        let mut tried = Vec::new();
        let res = failover.sign_with(|ep| {
            tried.push(ep.id.clone());
            Err(libresoda::SodaError::http("signer error: timeout"))
        });
        assert!(res.is_err());
        assert_eq!(tried, vec!["builtin_default", "builtin_community"]);
        assert_eq!(failover.active_id(), "builtin_default");
    }

    #[test]
    fn probe_sign_request_uses_qishui_track_v2_post() {
        let req = build_signer_probe_request();
        assert_eq!(req.method, "POST");
        assert!(req
            .url
            .starts_with("https://api.qishui.com/luna/pc/track_v2"));
        assert!(req.headers.contains_key("User-Agent"));
        assert!(req.headers.contains_key("Content-Type"));
    }

    #[test]
    fn parse_search_suggestions_extracts_types_ids_and_dedups() {
        let payload = serde_json::json!({
            "sugs": [
                {
                    "suggestion": "周杰伦",
                    "content_type": "artist",
                    "entity": { "artist": { "id": "artist-1" } },
                    "group_id": "g-1"
                },
                {
                    "suggestion": "周杰伦",
                    "content_type": "artist",
                    "entity": { "artist": { "id": "artist-dup" } }
                },
                {
                    "suggestion": "七里香(原版)",
                    "content_type": "TRACK",
                    "entity": { "track": { "id": "track-2" } }
                },
                {
                    "suggestion": "经典老歌精选",
                    "content_type": "playlist",
                    "group_id": "group-3"
                },
                {
                    "suggestion": "   ",
                    "content_type": "track"
                }
            ]
        });

        let list = parse_search_suggestions(&payload);
        assert_eq!(list.len(), 3);
        assert_eq!(list[0].text, "周杰伦");
        assert_eq!(list[0].content_type, "artist");
        assert_eq!(list[0].entity_id, "artist-1");
        assert_eq!(list[1].text, "七里香(原版)");
        assert_eq!(list[1].content_type, "track");
        assert_eq!(list[1].entity_id, "track-2");
        assert_eq!(list[2].text, "经典老歌精选");
        assert_eq!(list[2].content_type, "playlist");
        assert_eq!(list[2].entity_id, "group-3");
    }

    #[test]
    fn parse_soda_rich_lyrics_preserves_words_and_falls_back_to_lrc() {
        let rich = "[3150,5330]<0,410,0>隐<1160,410,0>去<1570,400,0>了\n[9670,4130]<0,390,0>如<390,380,0>霜";
        let lines = parse_soda_rich_lyrics(rich);
        assert_eq!(lines.len(), 2);
        assert_eq!(lines[0].start_ms, 3150);
        assert_eq!(lines[0].duration_ms, 5330);
        assert_eq!(lines[0].text, "隐去了");
        assert_eq!(lines[0].words.len(), 3);
        assert_eq!(
            lines[0].words[0],
            LyricWord {
                text: "隐".to_string(),
                start_ms: 3150,
                end_ms: 3560,
            }
        );
        assert_eq!(
            lines[0].words[1],
            LyricWord {
                text: "去".to_string(),
                start_ms: 4310,
                end_ms: 4720,
            }
        );

        let lrc = "[00:12.34]普通歌词一行\n[00:20.00]第二行";
        let fallback = parse_soda_rich_lyrics(lrc);
        assert_eq!(fallback.len(), 2);
        assert_eq!(fallback[0].start_ms, 12_340);
        assert_eq!(fallback[0].text, "普通歌词一行");
        assert!(fallback[0].words.is_empty());

        let repeated_empty_rich = "[0,2000]<0,500,0>暂<500,500,0>无<1000,500,0>歌<1500,500,0>词\n\
                                   [2000,2000]<0,500,0>暂<500,500,0>无<1000,500,0>歌<1500,500,0>词";
        assert!(
            parse_soda_rich_lyrics(repeated_empty_rich).is_empty(),
            "多行逐字暂无歌词应清空以回退单行静态提示"
        );

        let repeated_instrumental_rich =
            "[0,2000]<0,500,0>纯<500,500,0>音<1000,500,0>乐<1500,500,0>，请欣赏\n\
             [2000,2000]<0,500,0>纯<500,500,0>音<1000,500,0>乐<1500,500,0>，请欣赏";
        let instrumental = parse_soda_rich_lyrics(repeated_instrumental_rich);
        assert_eq!(instrumental.len(), 1);
        assert_eq!(instrumental[0].text, "纯音乐，请欣赏");
        assert!(instrumental[0].words.is_empty());
        assert_eq!(instrumental[0].start_ms, 0);
        assert_eq!(instrumental[0].duration_ms, 0);

        let plain_empty = "暂无歌词\n暂无歌词\n暂无动态歌词";
        assert!(parse_soda_rich_lyrics(plain_empty).is_empty());
    }

    #[test]
    fn parse_hot_search_words_extracts_and_dedups() {
        let payload = serde_json::json!({
            "suggest_words": [
                { "keyword": "盛夏的果实", "group_id": "g1", "type": "track" },
                { "keyword": "盛夏的果实", "group_id": "g2", "type": "track" },
                { "keyword": "  ", "group_id": "g3", "type": "track" },
                { "keyword": "周杰伦", "group_id": "g4", "type": "artist" }
            ]
        });
        let words = parse_hot_search_words(&payload);
        assert_eq!(words.len(), 2);
        assert_eq!(words[0].keyword, "盛夏的果实");
        assert_eq!(words[0].content_type, "track");
        assert_eq!(words[1].keyword, "周杰伦");
        assert_eq!(words[1].content_type, "artist");
    }

    #[test]
    fn parse_recently_played_and_music_wall_handle_expected_shapes() {
        let recent = serde_json::json!({
            "media_resources": [
                {
                    "entity": {
                        "track": {
                            "id": "t1",
                            "name": "晴天",
                            "duration": 269000,
                            "artists": [{ "name": "周杰伦" }],
                            "album": { "id": "a1", "name": "叶惠美" }
                        }
                    }
                },
                {
                    "track": {
                        "id": "t1",
                        "name": "晴天",
                        "duration": 269000
                    }
                }
            ]
        });
        let songs = parse_recently_played_songs(&recent);
        assert_eq!(songs.len(), 1);
        assert_eq!(songs[0].id, "t1");
        assert_eq!(songs[0].name, "晴天");

        let recent_alt = serde_json::json!({
            "recently_played_media": [
                {
                    "id": "wrapper-1",
                    "entity": {
                        "playable": {
                            "id": 99887766,
                            "name": "七里香",
                            "duration": 299000,
                            "artists": [{ "name": "周杰伦" }],
                            "album": { "id": 123, "name": "七里香" }
                        }
                    }
                },
                {
                    "media": {
                        "track": {
                            "id": "t3",
                            "name": "稻香",
                            "duration": 223000,
                            "artists": [{ "name": "周杰伦" }]
                        }
                    }
                }
            ]
        });
        let alt_songs = parse_recently_played_songs(&recent_alt);
        assert_eq!(alt_songs.len(), 2);
        assert_eq!(alt_songs[0].id, "99887766");
        assert_eq!(alt_songs[0].name, "七里香");
        assert_eq!(alt_songs[1].id, "t3");

        let wall = serde_json::json!({
            "listen_duration": {
                "total_duration": 18240,
                "week_duration": 3600
            }
        });
        let stats = parse_music_wall_stats(&wall);
        assert_eq!(stats.total_seconds, 18240);
        assert_eq!(stats.week_seconds, 3600);

        let paged = serde_json::json!({
            "has_more": true,
            "next_cursor": "cursor-50",
            "tracks": [
                {
                    "id": "a1",
                    "name": "以父之名",
                    "duration": 342000,
                    "artists": [{ "name": "周杰伦" }]
                }
            ]
        });
        let (next, more) = extract_pagination_meta(&paged);
        assert_eq!(next, "cursor-50");
        assert!(more);
        let artist_songs = parse_artist_tracks_array(&paged);
        assert_eq!(artist_songs.len(), 1);
        assert_eq!(artist_songs[0].id, "a1");
    }

    #[test]
    fn discover_more_builds_numeric_exposure_and_dedups_playlists() {
        let body = build_discover_more_body("discover_playlist_mix", &[101, 202]);
        assert_eq!(body["exposure_radio_list"], serde_json::json!([101, 202]));
        assert_eq!(body["sub_channel_id"], -2);

        let items = vec![
            serde_json::json!({
                "inner_block_id": "101",
                "entity": { "playlist": { "id": "101", "title": "歌单A", "count_tracks": 12 } }
            }),
            serde_json::json!({
                "inner_block_id": 202,
                "resources": [
                    { "entity": { "playlist": { "id": "101", "title": "重复A", "count_tracks": 12 } } },
                    { "entity": { "playlist": { "id": 303, "public_title": "歌单B", "count_tracks": 25 } } }
                ]
            }),
        ];
        let mut exposure = Vec::new();
        let mut seen = HashSet::new();
        let parsed = collect_discover_playlists_from_items(&items, &mut exposure, &mut seen);
        assert_eq!(exposure, vec![101, 202]);
        assert_eq!(parsed.len(), 2);
        assert_eq!(parsed[0].id, "101");
        assert_eq!(parsed[0].name, "歌单A");
        assert_eq!(parsed[1].id, "303");
        assert_eq!(parsed[1].name, "歌单B");
    }

    #[test]
    fn rank_import_candidates_picks_exact_over_cover_version() {
        let make_track = |id: &str, name: &str, artist: &str, dur: i64| Track {
            id: id.to_string(),
            name: name.to_string(),
            artist: artist.to_string(),
            album: String::new(),
            duration: dur,
            cover: String::new(),
            vip: false,
        };
        let ranked = rank_import_candidates(
            "Watersong",
            &["David Arkenstone".to_string()],
            245_000,
            vec![
                make_track("cover-1", "Watersong", "Other Cover", 245),
                make_track("orig-1", "Watersong", "David Arkenstone", 246),
            ],
        );
        assert_eq!(ranked.tier, "exact");
        assert_eq!(ranked.best.as_ref().map(|t| t.id.as_str()), Some("orig-1"));
        assert_eq!(ranked.candidates.len(), 2);
    }
}
