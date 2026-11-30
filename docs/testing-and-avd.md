# 测试策略与 ARM64 AVD 验收规范

`opl-link-android` 在本地开发阶段**没有安卓真机**，所有本地端到端与 UI 验证均在 Apple Silicon Mac 的 **ARM64 Android 15/16 AVD（Android Virtual Device）** 上完成；厂商 ROM（小米 HyperOS 等）与真机硬件差异则通过 Phase 1 / Phase 2 的 **GitHub Releases 灰度反馈** 闭环验证。

---

## 1. 标准 AVD Device Profile（仿最新款小米手机与平板硬件规格）

在 Android Studio Device Manager / `avdmanager` 中建立以下两套常驻 ARM64（`arm64-v8a`）虚拟机配置，覆盖 Android 15（API 35）与 Android 16（API 36）系统镜像：

| Profile 名称 | 模拟硬件规格参考 | 屏幕与 DPI 参数 | 覆盖的 `WindowSizeClass` 与验收场景 |
| --- | --- | --- | --- |
| **`xiaomi-flagship-phone-api35`** | 最新款小米旗舰手机（6.36"–6.73" 级直屏/微曲屏，8–12 GB 内存） | `1200 x 2670 px`、`460 dpi`（约 `417 x 928 dp`） | 竖屏覆盖 **`Compact (<600dp)`**；横屏旋转覆盖宽度变化；测试软键盘 `imePadding()`、底部审批 Sheet、挖孔/手势导航栏安全区、1.5x/2.0x 大字体与深浅色 |
| **`xiaomi-flagship-tablet-api35`** | 最新款小米旗舰平板（11.2"–12.4" 级 3:2 生产力大屏，8–12 GB 内存） | `3200 x 2136 px`、`345 dpi`（约 `1484 x 990 dp` 横屏 / `990 x 1484 dp` 竖屏） | 横屏与竖屏覆盖 **`Expanded (>=840dp)`**；开启系统分屏（1/2 与 1/3 窗口）同步覆盖 **`Medium (600–840dp)`** 与 `Compact`；验证三栏/双栏切换状态连续性与 Phase 2 平板内置 Studio WebView |

---

### 本机配置与安装烟测

安装了 Android API 35 Google APIs ARM64 镜像和 build-tools 35.0.0 后，可从仓库根目录运行：

```sh
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
python3 scripts/android/create-avds.py
./gradlew :app:assembleBaseDebug :app:assembleLocalHostDebug
scripts/android/check-apk.sh app/build/outputs/apk/base/debug/app-base-debug.apk
scripts/android/avd-smoke.sh emulator-5554 app/build/outputs/apk/base/debug/app-base-debug.apk
scripts/android/avd-smoke.sh emulator-5556 app/build/outputs/apk/base/debug/app-base-debug.apk
```

AVD 用 Android 15 Google APIs ARM64 系统映像，屏幕像素、DPI、内存和方向按表中手机和平板配置。API 35 本机不提供 MIUI 或 HyperOS。AVD 的 `wm size` 可用于复现平板 Medium 和 Compact 窗宽：

```sh
adb -s emulator-5556 shell wm size 1600x2136   # 约 743dp，Medium
adb -s emulator-5556 shell wm size 1280x2136   # 约 594dp，Compact
adb -s emulator-5556 shell wm size reset       # 恢复原始 Expanded 分辨率
```

`scripts/android/check-apk.sh` 校验签名语法、Android 16KB zip 对齐、包名、版本和仅 ARM64 的原生库。它适用于 CI 产物检查，不证明厂商 ROM 上的 ELF 加载。检查器逐个读取 APK 内 ARM64 ELF 的 `LOAD` 段，确认映射对齐至少 16 KiB。本次 AOSP 15 AVD 报告 4096-byte 页，本机没有通过该 AVD 模拟 16KB 页面。

### 首发灰度前的签名门禁

Release APK 只由维护者本机通过 `scripts/android/build-release.sh` 签名构建。该脚本从 macOS Keychain 读取密码，使用本机保管的 JKS，并锁定首发发布证书指纹 `06656ff9f6f32d4e42670b3128391a8f6d5d350057ad816e049114b41923e814`。签名私钥及其恢复副本不上传 GitHub；CI 继续运行仓库源校验、协议测试和 `base` / `localHost` debug APK 构建，不持有发布密钥。

2026-11-30 已由 `scripts/android/build-release.sh` 构建 `baseRelease` APK，并通过 `scripts/android/check-apk.py --release-certificate` 回读证书指纹和 APK 检查。JKS 口令保存在 macOS Keychain，恢复副本以密码加密后保存在外置备份盘。`scripts/android/publish-beta.sh` 只接受使用该固定证书签名的 `base` Release APK、匹配的证书指纹和指向当前 canonical `main` 的版本标签，发布后会回读 Release 附件。公开灰度 Release 尚未发布。

发布证书不可替换。后续更新必须延续这一证书身份；不得使用其他密钥签名的 APK 覆盖已交付包。

## 2. 测试分层与运行命令

1. **第一层：仓库合同与文档门禁（任意宿主，CI 必跑）**
   - 命令：`npm test`
   - 覆盖：全部 JSON 语法与 `contracts/android-blueprint.json` 关键不变量、所有 Markdown 相对路径链接、必需夹具与图标资产存在性。
2. **第二层：协议与加密核心 JVM 单测（无 Android 运行时依赖，秒级）**
   - 目标命令（Phase 1 落位后）：`./gradlew :core:link-protocol:test`
   - 覆盖：严格 JSON 解码（拒绝重复键、非法 UTF-8、超深嵌套）、`RTCH` 12 字节与 `DSHF` 17 字节分片/乱序/超时边界、[`fixtures/protocol/noise-ik.json`](../fixtures/protocol/noise-ik.json) 确定性向量、通过 [`fixtures/protocol/node-noise-peer.mjs`](../fixtures/protocol/node-noise-peer.mjs) 与 `@lukeburns/clatterjs@1.0.0` 执行双向 Noise 握手与加解密互通、canonical 投影去重。
3. **第三层：PRoot 调用边界（AOSP API 35 ARM64 AVD）**
   - `scripts/phase0/run-native-node.sh emulator-5558` 在应用 UID 和 SELinux `untrusted_app` 域检查 PRoot 与 ARM64 guest。当前脚本覆盖 PRoot 版本、guest Node v26.13.1 及应用域和 guest HTTPS 探针；不能替代 Android 客户端对已验签运行时产物的接入、完整 Studio/Codex PoC 或 Doze 验收。
4. **第四层：真机/Studio 联调测试（可控环境，显式开启）**
   - 命令：`ANDROID_SERIAL=emulator-5556 ./scripts/android-link-live-test.sh`。脚本使用相邻 `opl-link` checkout 的真实 `host/` 与 `service/`，启动隔离 Relay 和 Host，再经 Android WSS、Noise IK 与 loopback 验证扫码配对、bootstrap、Antigravity Desktop 只读 transcript、写操作拒绝，以及 300 KB 分片附件上传和 staged 文件 SHA-256。该 fixture 不代表 Gateway 登录/Cloud grant 账号发现、TURN/P2P、断线恢复或真实用户 Host 均已验收。
5. **第五层：ARM64 AVD UI 与运行时门禁（`emulator_qualified`）**
   - 在上述 `xiaomi-flagship-phone-api35` 与 `xiaomi-flagship-tablet-api35` 上执行 Instrumentation / Compose UI Tests：
     - 浅色 / 深色主题与 `1.5x` / `2.0x` 字体缩放截图核验；
     - 横竖屏旋转、平板分屏缩放时 `HostSession`、草稿、`threadId`、未确认横幅零丢失；
     - `adb shell cmd connectivity airplane-mode` 切网与断网恢复验证未知 mutation 不重播；
     - `readelf -l` / `zipalign` 校验所有打包 `.so` 满足 16KB 对齐要求；
     - 当前 API 35 ARM64 AVD 已完成 `DocumentsProvider` / 私有目录读写、非法 document ID 拒绝、符号链接隔离和打开系统 DocumentsUI picker 的 4 项 instrumentation；应用端完整 SAF 导入导出、平板 Studio WebView 和本机运行时生命周期仍待验收。

---

## 3. 模拟器（AVD）与灰度真机边界声明

| 验证项 | 本地 ARM64 AVD 能否覆盖 | 真实应对策略 |
| --- | --- | --- |
| 三态 UI 布局、安全区、软键盘、分屏/旋转状态延续 | **完全覆盖** | 本地 AVD 必须 100% 通过并人工审看关键截图 |
| Gateway / Relay WSS / TURN 中继 / Noise_IK / Studio 协议闭环 | **部分覆盖** | 当前隔离 fixture 覆盖 QR、WSS Relay、Noise IK、Host 只读会话和附件分片；Cloud 账号发现、TURN/P2P 与真实 Studio 消费流仍需各自测试 |
| `targetSdk=35` 沙箱权限、16KB 页对齐、`DocumentsProvider` / SAF | **完全覆盖** | 本地 AVD + APK 二进制检查直接拦截 |
| 标准 Linux ARM64 PRoot + Node + Codex 基本功能与内存水位 | **可代表 AOSP 内核** | Phase 0 在 API 35/36 AVD 跑通并留存 PoC receipt |
| **小米 HyperOS 神隐模式杀后台 / 厂商自启动白名单策略** | **不可覆盖**（AVD 跑 AOSP） | 严禁宣称通过；通过 GitHub Releases 灰度收集真机报告 |
| **华为鸿蒙内核 / 特定厂商魔改内核 `proot`/`seccomp` 兼容性** | **不可覆盖** | PRoot 探测失败时自动降级关闭本机节点，收集灰度报错建兼容清单 |
| **真实 4G/5G 蜂窝双栈 NAT 下的 P2P 直连打洞成功率** | **仅限 Wi-Fi/虚拟网段** | 依赖灰度期连接诊断页面上报的无敏感字节路径统计 |
