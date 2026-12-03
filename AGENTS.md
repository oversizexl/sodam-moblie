# AGENTS.md — SodaM Mobile 开发约定

面向在本仓库工作的 AI agent / 协作者。动代码前先读本文件。

## 项目定位

`SodaM Mobile` 是基于 **Jetpack Compose + Media3 + Rust (`sodam-ffi`)** 的汽水音乐 Android 客户端。
音乐能力来自 [libresoda](https://github.com/sodahub-org/libresoda)（接口、取流、解密、扫码登录），
应用签名来自 [libmssdk](https://github.com/sodahub-org/libmssdk)（内置默认节点 + 自定义 HTTP 签名服务与故障顺延）。

## 目录

```text
android/app/src/main/java/org/sodahub/sodam/   Android 应用主源码
  MainActivity.kt                              入口、权限与持久化文件路径初始化
  SodamApp.kt                                  应用导航根容器、状态恢复与全局动作接线
  PlaybackHub.kt                               进程级队列、播放模式与状态流
  PlaybackService.kt                           Media3 后台播放服务（汽水直出 / B站兜底 / FM 电台）
  ui/                                          页面、主题、下载器、B站仓库、电台仓库、日志与工具
crates/sodam-core/                             核心领域层（默认签名配置、音质计算、配置/失败模型，不依赖 UI/rodio）
crates/sodam-ffi/                              面向 Android 的 UniFFI 桥接层（编译 libsodam_ffi.so 与 Kotlin 绑定）
scripts/android-ffi.sh                         交叉编译 arm64-v8a/x86_64 动态库并生成 UniFFI Kotlin 绑定
scripts/check.sh                               Rust workspace 格式、clippy 与单元测试检查脚本
docs/ARCHITECTURE.md                           分层与线程边界说明
```

## 硬性约定

1. **`sodam-core` 保持轻量**：Android FFI 通过 `default-features = false` 引入 `sodam-core`，不要给默认关闭的特性增加桌面 GUI 或桌面音频引擎强依赖。
2. **不阻塞 UI / 渲染线程**：`SodaClient` 的网络、取流与磁盘读写为阻塞操作，Kotlin 侧必须通过 `withContext(Dispatchers.IO)` 或后台线程调用。
3. **错误不崩溃**：网络/签名/接口异常应转化为状态胶囊提示或页面报错，不直接抛未捕获异常导致闪退。
4. **凭据不入库、不入日志**：Cookie、完整签名 Token、抓包签名头、真实设备指纹禁止提交或打印。
5. **改动 Rust FFI 后必须重编绑定**：修改 `crates/` 代码后需执行 `scripts/android-ffi.sh arm64-v8a release` 同步 `.so` 与 `sodam_ffi.kt`，再打包 APK。
6. **提交前校验**：提交前运行 `scripts/check.sh`（check + fmt + clippy + test）及 Android 工程编译（`./android/gradlew -p android :app:compileDebugKotlin` 或 `:app:assembleDebug`）。
7. **接口能力先在 libresoda 对齐**：汽水音乐业务接口通过 `libresoda` 调用，不绕过底层库自行拼凑核心业务协议。
8. **不要引入个人数据**：不要提交真实 Cookie、抓包数据、本机绝对路径或临时调试数据库。
