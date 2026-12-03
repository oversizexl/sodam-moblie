<div align="center">
  <img src="android/app/src/main/res/drawable-xxxhdpi/ic_launcher_logo.png" width="96" alt="SodaM Mobile logo">
  <h1>SodaM Mobile</h1>
  <p>基于 Jetpack Compose + Rust（<code>sodam-ffi</code>）的原生汽水音乐 Android 客户端</p>
  <p>
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-AGPL%203.0%20or%20later-blue.svg" alt="License: AGPL-3.0-or-later"></a>
    <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3DDC84.svg" alt="Android 8.0+">
    <img src="https://img.shields.io/badge/ABI-arm64--v8a-informational.svg" alt="ABI arm64-v8a">
    <img src="https://img.shields.io/badge/UI-Jetpack%20Compose%20%2B%20Material%203-4285F4.svg" alt="Jetpack Compose + Material 3">
    <a href="https://www.rust-lang.org/"><img src="https://img.shields.io/badge/Core-Rust%20%2B%20UniFFI-orange.svg" alt="Rust + UniFFI"></a>
  </p>
  <p>
    核心音乐引擎复用自上游 <a href="https://github.com/sodahub-org/sodam">sodahub-org/sodam</a>；
    接口与解密能力来自 <a href="https://github.com/sodahub-org/libresoda">libresoda</a>；
    应用签名服务可对接 <a href="https://github.com/sodahub-org/libmssdk">libmssdk</a>。
  </p>
  <p>
    <a href="PRIVACY.md">隐私政策</a> ·
    <a href="CONTRIBUTING.md">参与贡献</a> ·
    <a href="docs/ARCHITECTURE.md">架构文档</a> ·
    <a href="https://github.com/sodahub-org/sodam">上游桌面端仓库</a>
  </p>
</div>

**SodaM Mobile** 是面向 Android 设备的第三方汽水音乐客户端（`minSdk 26` / `targetSdk 36`，默认 `arm64-v8a`）。应用采用 **Jetpack Compose + Material 3 + Media3** 构建原生移动端交互，并通过 **UniFFI（`sodam-ffi`）** 直接调用 Rust 领域层 [`sodam-core`](crates/sodam-core) 与 [`libresoda`](https://github.com/sodahub-org/libresoda)，兼顾流畅的移动端手势体验、无损音质取流、FM 广播直播、B 站音源兜底与多签名节点容灾能力。

> **非官方项目声明**：本项目由社区开发维护，与汽水音乐官方无关；账号登录、歌单与曲库服务均来自汽水音乐官方接口。

---

## 界面预览

<div align="center">
  <table>
    <tr>
      <td align="center" width="33%">
        <img src="docs/img/android-01.jpeg" width="240" alt="SodaM Mobile 播放主页"><br>
        <sub><b>播放主页</b> · 动态封面渐变与双行歌词</sub>
      </td>
      <td align="center" width="33%">
        <img src="docs/img/android-02.jpeg" width="240" alt="SodaM Mobile 全屏歌词页"><br>
        <sub><b>全屏歌词</b> · 右滑直达与胶囊返回</sub>
      </td>
      <td align="center" width="33%">
        <img src="docs/img/android-14.jpeg" width="240" alt="SodaM Mobile 发现页"><br>
        <sub><b>发现页</b> · FM 电台与推荐歌单</sub>
      </td>
    </tr>
    <tr>
      <td align="center" width="33%">
        <img src="docs/img/android-09.jpeg" width="240" alt="SodaM Mobile FM 广播播放"><br>
        <sub><b>FM 广播直播</b> · 声波律动、定时与回听</sub>
      </td>
      <td align="center" width="33%">
        <img src="docs/img/android-05.jpeg" width="240" alt="SodaM Mobile 全国电台地区筛选"><br>
        <sub><b>全国电台筛选</b> · 央广与 32 地区频道</sub>
      </td>
      <td align="center" width="33%">
        <img src="docs/img/android-11.jpeg" width="240" alt="SodaM Mobile 签名服务管理"><br>
        <sub><b>签名服务</b> · 多节点测速与故障自动顺延</sub>
      </td>
    </tr>
  </table>
</div>

<details>
  <summary>展开查看更多界面截图（歌手详情、电台节目单、发现页全览、综合搜索）</summary>
  <br>
  <div align="center">
    <table>
      <tr>
        <td align="center" width="25%" valign="top">
          <img src="docs/img/android-06.jpeg" width="190" alt="SodaM Mobile 歌手详情页"><br>
          <sub><b>歌手详情</b> · 一键播放全部与批量下载</sub>
        </td>
        <td align="center" width="25%" valign="top">
          <img src="docs/img/android-08.jpeg" width="190" alt="SodaM Mobile 广播节目单"><br>
          <sub><b>今日节目单</b> · 直播状态与节目回听</sub>
        </td>
        <td align="center" width="25%" valign="top">
          <img src="docs/img/android-04.jpeg" width="190" alt="SodaM Mobile 发现页全览"><br>
          <sub><b>发现页（长图）</b> · 包含底部个人歌单视图</sub>
        </td>
        <td align="center" width="25%" valign="top">
          <img src="docs/img/android-07.jpeg" width="190" alt="SodaM Mobile 综合搜索结果"><br>
          <sub><b>综合搜索（长图）</b> · 艺人、单曲、歌单与专辑</sub>
        </td>
      </tr>
    </table>
  </div>
</details>

---

## 核心特性

### 沉浸式全屏播放与播控
- **Edge-to-Edge 动态渐变背景**：内容自然延伸至状态栏与导航栏；基于当前播放封面实时提取主色生成动态渐变背景（兼容 Android 8–16），支持在设置页调节流光背景透明度。
- **手势切歌与歌词联动**：
  - 首页支持上下滑动切歌并带封面视差动效，配备双点指示器与封面加载过渡；
  - 首页向右横滑直接进入全屏歌词页，右下角提供「封面」返回胶囊；
  - 更多菜单内置**定时关闭**与**歌词时间偏移校准**（`-0.5s` / `-0.1s` / 归零 / `+0.1s` / `+0.5s`，按曲目自动记忆）；
  - 点击歌名、歌手名或音质标签可直达对应专辑详情、歌手详情或设置页。
- **可定制动效与触感**：
  - **4 种播放按钮形变动效（`PlayButtonStyle`）**：支持热切换 `ProgressRing`（环绕进度）、`FrostedPulse`（磨砂呼吸）、`CapsuleMorph`（宽胶囊态）与 `MinimalContrast`（纯粹高反差）；
  - **流体细轨进度条（`FluidSeekBar`）** 与 **分级切歌触感反馈（`HapticLevel`）**。

### 主题系统与双风格导航
- **外观与个性化**：内置跟随系统/浅色/深色模式、多款主题主色（默认青绿）及 Material 调色板风格切换。
- **双风格底部导航栏**：支持**简洁模式**（悬浮液态玻璃胶囊底栏，基于背景采样模糊与透镜折射，支持长按后左右滑动切页）与 **Material You 模式**（贴底融合并带 `Crossfade` 过渡）。

### 发现、搜索、FM 广播与离线下载
- **发现与资源详情**：支持「我喜欢的音乐」云端同步、两行横滑推荐歌单与个人歌单；「本地已下载」自动校验磁盘文件一致性；歌手、专辑与歌单详情页支持单曲与批量下载（可通过系统 SAF 自定义保存目录）。
- **FM 广播电台**：覆盖全国/央广及 32 个省市地区频道，支持电台收藏、实时节目单刷新、往期节目回听、定时关闭及直播流过期自动重连刷新。
- **多维综合搜索**：聚合展示「你可能想搜」艺人、单曲、歌单与专辑，支持持久化搜索历史胶囊与后台媒体通知栏/锁屏播放控制（Media3 `ExoPlayer` + `MediaSession`）。

### 签名服务高可用与 Bilibili 兜底
- **多节点签名与故障自动转移**：默认内置公共 [`libmssdk`](https://github.com/sodahub-org/libmssdk) 签名节点，支持在「设置 -> 播放与内容 -> 签名服务」中查看列表、单行或并发「全部测速」、增删自定义节点，并在主节点异常时自动顺延切换至下一个可用节点。
- **非 VIP 自动 Bilibili 音源兜底**：当非 VIP 账号遇到 VIP 曲目时，支持自动跳过试听片段，改用 B站公开 WBI 音频流与 CC/字幕兜底完整播放（支持在播放更多菜单中手动切换候选 B站搜索结果，或选填个人 B站 Cookie）。

### 账号鉴权与开发者调试
- **扫码与 Cookie 登录**：支持汽水音乐 App 扫码（含二维码倒计时与安全二次验证 WebView 闭环）或直接粘贴 Cookie 登录，冷启动校验会话并在失效时统一引导重登。
- **隐藏调试模式**：在关于页连点版本号 5 次即可解锁「调试」Tab，提供非 VIP 模拟开关、汽水 / Bilibili 接口在线测试及脱敏日志导出功能。

---

## 架构与目录

```text
SodaM Mobile
├── android/                  Jetpack Compose + Material 3 + Media3 原生应用
│   └── app/src/main/         界面、播放器服务、电台/B站模块、下载器与 UniFFI 绑定
├── crates/sodam-ffi/         UniFFI 桥接层（含多签名节点容灾、测速与 libsodam_ffi.so 导出）
└── crates/sodam-core/        配置、会话、队列、音乐库与音频流封装（纯 Rust）
    └── libresoda             汽水接口、取流、解密与扫码登录
        └── libmssdk          外部签名服务协议对接
```

| 路径 | 说明 |
| --- | --- |
| [`android/`](android/) | Android Gradle 工程（`org.sodahub.sodam`，Java 17，Jetpack Compose） |
| [`crates/sodam-ffi/`](crates/sodam-ffi/) | 面向 Android 的 Rust FFI 导出层与 `uniffi-bindgen` 生成入口 |
| [`crates/sodam-core/`](crates/sodam-core/) | 与上游共享的核心业务逻辑层 |
| [`scripts/android-ffi.sh`](scripts/android-ffi.sh) | 交叉编译 `libsodam_ffi.so` 并同步 Kotlin 绑定的自动化脚本 |

---

## 构建与安装

### 环境要求
- **Android 打包**：JDK 17、Android SDK（Platform 36）、Android Gradle 插件环境（工程内含 `./gradlew`）。
- **Rust FFI 重编（仅改动 Rust 层或首次拉取未包含 `.so` 时需要）**：
  - Rust `stable`（`1.85+`）及对应 Android target（如 `aarch64-linux-android`）
  - [`cargo-ndk`](https://github.com/bbqsrc/cargo-ndk) 与完整版 Android NDK（脚本会自动检索 `$ANDROID_HOME/ndk/*` 或 `$ANDROID_NDK_HOME`）

### 1. 编译 Rust FFI 与 Kotlin 绑定（可选）

如果尚未生成 `libsodam_ffi.so` 或修改了 `crates/` 下的 Rust 代码，先执行脚本将产物铺入 `android/app/src/main/jniLibs/` 与 `android/app/src/main/java/uniffi/sodam_ffi/`：

```bash
# 真机默认架构（arm64-v8a，release 模式）
./scripts/android-ffi.sh arm64-v8a release

# 如需在 x86_64 模拟器运行，额外编译 x86_64 并在 android/app/build.gradle.kts 的 abiFilters 中加入 "x86_64"
./scripts/android-ffi.sh x86_64 debug
```

### 2. 构建 APK

```bash
cd android

# 构建 Debug APK
./gradlew assembleDebug
# 输出路径: android/app/build/outputs/apk/debug/app-debug.apk

# 构建 Release APK
./gradlew assembleRelease
```

> **签名说明**：`assembleRelease` 通过环境变量 `SODAM_KEYSTORE_PATH`、`SODAM_KEYSTORE_PASSWORD`、`SODAM_KEY_ALIAS`、`SODAM_KEY_PASSWORD` 读取 release 签名；本地未配置时会回退到 debug 签名，便于直接安装调试。

### 3. 发布签名（GitHub Actions）

CI 发布必须使用固定的 release 密钥。否则每次构建都会生成不同的 debug 证书，用户无法覆盖安装升级。首次配置：

1. 生成密钥并妥善备份（密钥丢失后无法再覆盖发布）：
   ```bash
   keytool -genkeypair -keystore sodam-release.jks -alias sodam \
     -keyalg RSA -keysize 2048 -validity 10000
   ```
2. 编码为 base64：Linux 用 `base64 -w0 sodam-release.jks`，macOS 用 `base64 -i sodam-release.jks`。
3. 在仓库 Settings → Secrets and variables → Actions 添加：
   - `SODAM_KEYSTORE_BASE64`：上一步输出的 base64 内容
   - `SODAM_KEYSTORE_PASSWORD`：keystore 密码
   - `SODAM_KEY_ALIAS`：`sodam`
   - `SODAM_KEY_PASSWORD`：密钥密码（与 keystore 密码一致即可）

工作流会在构建前检查 Secrets，缺失时直接失败；构建后用 `apksigner` 校验证书，若发现仍是 debug 签名则拒绝发布。切换签名后的第一个版本需要用户卸载旧包重装一次，之后即可正常覆盖升级。

---

## 配置与使用说明

- **账号与签名服务**：支持扫码或粘贴 Cookie 登录；「设置 -> 播放与内容 -> 签名服务」支持查看内置节点、并发测速、热切换、自定义添加/删除签名节点，以及异常时自动顺延切换到下一个可用节点。
- **音质与播放内容**：支持自动（`auto`）、Hi-Res 无损（`hires`）、无损（`lossless`）、杜比全景声（`dolby`）、极高（`highest`）、较高（`medium`）、流畅（`low`）档位切换并即时生效；支持设置每次刷新页数与开启/配置 Bilibili 音源兜底。
- **外观、存储与更新**：动态背景透明度、播放按钮样式、主题风格、切歌触感、缓存上限、SAF 下载目录及「关于」页的 GitHub Release 代理与在线检查更新均收拢在对应二级设置页面，改动自动持久化。
- **隐私安全**：请勿在公共仓库或日志中提交个人 Cookie、完整签名 Token、抓包签名头或真实设备指纹。

---

## 致谢

感谢以下社区与开源项目对本项目的启发与支持：

- [**LINUX DO 社区**](https://linux.do) —— 开源交流与反馈社区支持
- [**sodahub-org/sodam**](https://github.com/sodahub-org/sodam) —— 提供上游桌面端项目、`sodam-core` 核心逻辑与 `libresoda` 音乐能力基础
- [**cwuom/NeriPlayer**](https://github.com/cwuom/NeriPlayer) —— 优秀的客户端交互设计与视觉体验参考

---

## 相关文档

- 分层与线程架构：[`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)
- 隐私说明：[`PRIVACY.md`](PRIVACY.md)
- 贡献指南：[`CONTRIBUTING.md`](CONTRIBUTING.md)

## 许可与合规

本项目基于 [`AGPL-3.0-or-later`](LICENSE) 协议开源。

SodaM 是独立开源项目，与字节跳动、抖音或汽水音乐官方无关。本工具仅面向个人播放自己有权访问的音频内容；不得用于公共代理、批量抓取、绕过付费限制或分发账号凭据。
