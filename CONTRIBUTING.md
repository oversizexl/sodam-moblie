# 参与 SodaM Mobile 开发

**SodaM Mobile** 是汽水音乐的第三方 Android 客户端（与官方无关），基于 Jetpack Compose + Media3 + Rust（UniFFI）。
欢迎提交 issue、修复补丁与功能改进。动手前先读本文档。

## 环境要求

| 项目 | 要求 |
| --- | --- |
| JDK | JDK 17（Android Gradle 插件运行环境） |
| Android SDK | Platform 36（Compile SDK 36，Min SDK 26） |
| Rust（改 Rust 层时需要） | `1.85+` + Android target（如 `aarch64-linux-android`） |
| NDK（改 Rust 层时需要） | Android NDK + [`cargo-ndk`](https://github.com/bbqsrc/cargo-ndk) |

## 构建与校验

```bash
# 1. Rust workspace 校验（check + fmt + clippy + test）
./scripts/check.sh

# 2. 修改 crates/ 后重新生成 Android 原生库与 UniFFI Kotlin 绑定
./scripts/android-ffi.sh arm64-v8a release

# 3. 构建 Android Debug APK
./android/gradlew -p android :app:assembleDebug
```

## 目录结构

| 路径 | 职责 |
| --- | --- |
| `android/` | Jetpack Compose + Material 3 + Media3 原生 Android 工程 |
| `crates/sodam-ffi/` | 面向 Android 的 UniFFI 桥接层、故障顺延签名器与测速探活 |
| `crates/sodam-core/` | 共享核心配置、音质计算与状态/错误模型 |
| `scripts/` | Android FFI 交叉编译脚本（`android-ffi.sh`）与 Rust 检查脚本（`check.sh`） |
| `docs/` | 架构说明（`ARCHITECTURE.md`）与 README 界面截图（`img/`） |

## 开发约定

1. **网络与 FFI 调用放后台**：所有 `SodaClient`、HTTP 和文件 I/O 均放在 `Dispatchers.IO` 或服务后台线程中。
2. **凭据不入库、不入日志**：Cookie、完整签名 Token、抓包头和真实设备指纹禁止提交仓库或写入普通日志。
3. **修改 Rust 后同步重编 FFI**：涉及 `crates/sodam-core` 或 `crates/sodam-ffi` 的接口/实现变更，需跑 `scripts/android-ffi.sh` 更新 `.so` 与 `sodam_ffi.kt`。
4. **提交前验证**：提交前跑通 `./scripts/check.sh` 与 `./android/gradlew -p android :app:assembleDebug`。

## 提交 Pull Request

1. 从 `main` 切出分支：`feat/…`、`fix/…`、`docs/…`、`chore/…`。
2. commit message 采用类型前缀 + 中文简述，例如：
   - `feat(android): 新增签名服务管理页与故障自动顺延`
   - `fix(android): 修复冷启动首页刷新态卡死问题`
3. 请尽量附上验证方式（单测结果、构建日志或模拟器/真机截图）。

## 发布流程（维护者）

Tag（`v*` 或 `x.y.z`）推送后会由 [`.github/workflows/android-release.yml`](.github/workflows/android-release.yml) 自动完成：
1. 安装 Rust `aarch64-linux-android` 目标工具链与 NDK；
2. 执行 `scripts/android-ffi.sh arm64-v8a release` 构建最新原生库；
3. 使用 Secrets 中的 Release 密钥签名打包 `:app:assembleRelease` 并校验签名证书；
4. 自动生成 SHA-256 校验文件并发布 GitHub Release。
