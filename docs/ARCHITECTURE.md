# 架构说明（SodaM Mobile）

本文描述 Android 客户端的模块分层与异步线程边界。

## 分层总览

```text
┌──────────────────────── android/（Jetpack Compose + Media3）─────────────────────────┐
│ MainActivity / SodamApp                                                                │
│  ├── ui/*              主题、播放主页、全屏歌词、发现、搜索、电台、设置、调试、下载管理  │
│  ├── PlaybackHub       进程内统一播放队列、播放模式、缓冲/匹配状态 Flow                  │
│  └── PlaybackService   Media3 ExoPlayer + MediaSession 后台播放、B站兜底流解析、电台重连 │
└──────────────────────────────────────┬──────────────────────────────────────────────────┘
                                       │ UniFFI（uniffi.sodam_ffi.SodaClient）
┌──────────────────────────────────────▼──────────────────────────────────────────────────┐
│ crates/sodam-ffi/（Rust FFI 桥接层）                                                     │
│  ├── FailoverSignature 多签名服务故障顺延重试与探活测速（probe_signer）                    │
│  ├── 曲目缓存索引、细粒度下载互斥锁、歌词 LRC 解析与账号/认证错误映射                      │
│  └── 依赖 libresoda（接口/取流/解密/登录）与 sodam-core（默认配置与音质分档逻辑）         │
└──────────────────────────────────────────────────────────────────────────────────────────┘
```

## 线程与状态约束

1. **禁止在 Compose 主线程做阻塞 I/O**：所有 UniFFI 调用（推荐、搜索、取流、测速、登录校验）和 B站/电台 HTTP 请求必须放在 `Dispatchers.IO` 协程或后台服务线程中。
2. **播放状态单一来源**：队列、播放下标、曲目实际音质与播放模式由 `PlaybackHub` 与 `PlaybackService` 统一维护，UI 订阅对应 `StateFlow`。
3. **原生内存生命周期**：`SodaClient` 长期驻留在进程级对象中，供 `PlaybackService` 与 UI 共用，避免 Activity 重建时重复初始化或悬空引用。
4. **凭据隔离**：汽水 Cookie、B站 Cookie、自定义签名 Token 与设备身份文件均保存在应用私有目录，调试日志自动脱敏且禁止落盘敏感凭据。
