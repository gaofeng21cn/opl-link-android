<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/branding/opl-link-logo-dark.webp" />
    <source media="(prefers-color-scheme: light)" srcset="assets/branding/opl-link-logo.webp" />
    <img src="assets/branding/opl-link-logo.webp" alt="OPL Link Android logo" width="120" decoding="async" />
  </picture>
</p>

<p align="center">
  <a href="./README.md">English</a> | <a href="./README.zh-CN.md"><strong>中文</strong></a>
</p>

<h1 align="center">OPL Link Android</h1>

<p align="center"><strong>面向 Codex、Claude Code 与 Antigravity 的通用 Android 伴侣与可选端侧 OPL Studio 节点</strong></p>
<p align="center">接续电脑与 CLI 会话 · 手机/折叠屏/平板自适应界面 · 可选 ARM64 本机宿主 · 全程端到端加密</p>

<p align="center">
  <a href="https://github.com/gaofeng21cn/opl-link-android/releases"><img src="https://img.shields.io/github/v/release/gaofeng21cn/opl-link-android?include_prereleases&amp;label=Latest%20release" alt="最新发布版本" /></a>
  <img src="https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-4c65ad.svg" alt="Android 10+ (API 29+)" />
  <img src="https://img.shields.io/badge/form%20factors-%E6%89%8B%E6%9C%BA%20%C2%B7%20%E6%8A%98%E5%8F%A0%E5%B1%8F%20%C2%B7%20%E5%B9%B3%E6%9D%BF-black.svg" alt="手机、折叠屏与平板" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache--2.0-blue.svg" alt="Apache-2.0 许可证" /></a>
  <a href="https://github.com/gaofeng21cn/one-person-lab-app"><img src="https://img.shields.io/badge/ecosystem-One%20Person%20Lab-0969da.svg" alt="One Person Lab 生态" /></a>
</p>

<p align="center">
  <a href="#版本选择与快速上手">安装方式</a> ·
  <a href="#核心功能">核心功能</a> ·
  <a href="#支持的多-harness-范围">支持引擎</a> ·
  <a href="#系统架构">系统架构</a> ·
  <a href="#隐私与安全">隐私与安全</a> ·
  <a href="#开发者与贡献者">开发者指南</a>
</p>

OPL Link Android 将你的 **[One Person Lab](https://github.com/gaofeng21cn/one-person-lab-app)** 工作流无缝带到 Android 手机、折叠屏和平板。你可以只用轻量**远程伴侣版（`base`）**随时远控运行 **[OPL Fleet Bridge](https://github.com/gaofeng21cn/opl-fleet-bridge)** 或 **[One Person Lab App](https://github.com/gaofeng21cn/one-person-lab-app)** 的 Mac、Windows 和 Linux 主机；也可以选择**本机宿主增强版（`localHost`）**，在安卓平板本机跑起通过加密验签的 Linux ARM64 **OPL App Core**（`opl-studio` + `Codex` + `Antigravity CLI`），并通过 **`link.medopl.com`** 让其他设备反向远控这台平板上的本机节点。

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/branding/opl-link-android-overview-dark.webp" />
    <source media="(prefers-color-scheme: light)" srcset="assets/branding/opl-link-android-overview.webp" />
    <img src="assets/branding/opl-link-android-overview.webp" alt="OPL Link Android 端到端架构总览" width="100%" decoding="async" loading="lazy" />
  </picture>
</p>

<table>
  <tr>
    <td width="33%" valign="top">
      <strong>多电脑、多 Harness 统一聚合</strong><br/>
      一台终端汇聚所有电脑上的 Codex、Claude Code、Antigravity CLI 与只读 Antigravity Desktop 会话，也可一键切入本机端侧节点。
    </td>
    <td width="33%" valign="top">
      <strong>移动端极速体验优化</strong><br/>
      R8 全量编译压缩、ART <code>speed-profile</code> 编译、尾窗分页加载、Noise 隧道 <code>gzip</code> 压缩、按需 <code>readThreadItem</code> 与加密磁盘缓存。
    </td>
    <td width="33%" valign="top">
      <strong>脱离 USB 独立自更新</strong><br/>
      支持校验 SHA-256 与签名证书锁定的 APK OTA 自升级，以及 Ed25519 SSHSIG 验签、带原子回滚槽的 ARM64 运行时在线更新。
    </td>
  </tr>
</table>

---

## 版本选择与快速上手

| 形态 / 版本 | 分发渠道 | 适用场景 | 核心能力说明 |
| --- | --- | --- | --- |
| **Cloud Web PWA** | **[`https://remote.medopl.com`](https://remote.medopl.com)**（浏览器添加到主屏幕） | 零安装即开即用，功能与云端主线实时同步 | 远程驾驶舱、WebRTC 直连/TURN/WSS 中继、浏览器端 `Noise_IK` 端到端加密 |
| **原生远程伴侣（`base`）** | [`app-base-release.apk`](https://github.com/gaofeng21cn/opl-link-android/releases) | 专注连接电脑与 Linux 主机的手机与平板 | 轻量合规包（`targetSdk 35`、16 KiB 页对齐、无 PRoot）、Keystore 凭据隔离、Share Sheet 分享、离线草稿与内建 APK OTA |
| **本机宿主增强版（`localHost`）** | [`app-localHost-release.apk`](https://github.com/gaofeng21cn/opl-link-android/releases) | 需要在安卓平板端侧自托管并支持远程接入 | 包含 `base` 全部能力，内置 Linux ARM64 OPL Studio 运行时（`Node.js` + `Codex` + `Antigravity CLI`）、平板 Studio 内嵌工作台、`link.medopl.com` 反向远控接入、SSHSIG 运行时在线 OTA 与原子回滚 |

> iPhone / iPad 客户端与 Relay 服务请前往 [`gaofeng21cn/opl-link`](https://github.com/gaofeng21cn/opl-link)。

---

## 系统架构

OPL Link Android 既可以作为**桌面与服务器主机的远程控制端**，也可以在 `localHost` 版下作为**独立运行的端侧 AI 宿主节点**，或两者同时工作（支持用手机或 [`remote.medopl.com`](https://remote.medopl.com) 经 `link.medopl.com` 远程操作平板本机的 OPL App Core）：

```mermaid
flowchart LR
    U["Android 原生端<br/>(手机 · 折叠屏 · 平板)"]
    GW["OPL Gateway<br/>(账号设备发现 · Scoped Service Grant)"]
    RELAY["OPL Link 加密路由<br/>(WebRTC P2P / TURN / WSS Relay)<br/>Noise_IK_25519_ChaChaPoly_SHA256"]
    HOST["远程电脑宿主<br/>(OPL Fleet Bridge · OPL App)"]
    LOCAL["安卓端侧本机宿主 (localHost)<br/>(PRoot ARM64 · OPL App Core · WebView)<br/>Codex · Antigravity CLI (agy)"]
    OTA["GitHub Releases OTA<br/>(SHA-256 + 证书钉扎 APK<br/>与 Ed25519 SSHSIG 运行时)"]

    U -->|"受限授权交换"| GW
    U <-->|"端到端加密通道"| RELAY
    RELAY <-->|"DTLS / WSS 密文转发"| HOST
    LOCAL <-->|"作为远程节点接入 link.medopl.com"| RELAY
    U <-->|"127.0.0.1 鉴权回环直连"| LOCAL
    OTA -.->|"独立在线升级 APK 与 Linux 运行时"| U
```

---

## 核心功能

### 全形态自适应远程伴侣

- **多电脑与多引擎筛选**：聚合 Mac、Windows、Linux 与安卓本机节点上的历史会话，一键筛选 `全部` · `Codex` · `Claude Code` · `Antigravity`，新会话自动路由至所属电脑和目标引擎。
- **三态自适应布局**：同一套 Jetpack Compose Material 3 Adaptive 架构无缝覆盖 `Compact (<600dp)` 手机单栏、`Medium (600–840dp)` 折叠屏双栏与 `Expanded (>=840dp)` 平板三栏驾驶舱，旋转、折叠开合、分屏拖拽、浅深色及 `1.0x–2.0x` 大字体下完整保留上下文与草稿。
- **移动端极速加载**：先拉最近轮次窗（`tailTurns`），上滑按 `beforeTurnId` 分页补全；Noise 回环链路启用 `gzip` 压缩，超大日志按需通过 `readThreadItem` 展开，并配合加密磁盘缓存实现秒开与 `revision` 校验刷新。
- **正文优先与审慎审批**：原生 GFM Markdown（宽表与代码块局部横向滚动）、过程与推理默认折叠、运行中 `steer` 插话与 `interrupt` 中断、最多 5 个附件（单个 `<= 10 MiB`）；命令与文件修改审批显示完整可读 diff（`<= 64 KiB`）后方可放行，工作区产物支持校验断点下载与系统 Share Sheet 导出。

### 可选端侧 OPL App Core（`localHost`）

- **已验签 ARM64 运行时**：仅信任固定公钥 Ed25519 SSHSIG 签名的 `opl-studio-android` 归档，流式单遍边解压边校验 SHA-256 落盘至应用私有 POSIX 目录（`context.filesDir`）。
- **双引擎并发就绪（`Codex` + `Antigravity CLI`）**：端侧同时托管官方 `codex app-server` 与原生 `agy`（`OPL_AGY_BIN=/opt/agy/bin/agy`），一次 OPL Gateway 登录（`POST /api/opl-runtime/gateway-account-login`）即可同时下发双后端凭据并接入 Link。
- **本机优化与远程被控**：启动前自动同步 Android DNS 至 `/etc/resolv.conf`、自动探测 PRoot `seccomp-bpf` 加速、复用跨启动 `NODE_COMPILE_CACHE`、`NODE_OPTIONS=--max-old-space-size=1536` 与 WakeLock / 低延迟 Wi-Fi 锁，可通过 `link.medopl.com` 接收远端配对或账号直连访问。
- **系统文件协同（`DocumentsProvider` & SAF）**：无需 root，即可在系统「文件」应用中直接读写本机工作区目录并导入/导出交付物。

### 独立 OTA 自维护链路

- **应用内 APK 在线更新**：严格限制 HTTPS GitHub 白名单域名，依次核对大小、SHA-256 与硬编码维护者签名证书指纹（`PINNED_RELEASE_CERT_SHA256`）后拉起系统安装器升级。
- **运行时在线更新与原子回滚**：在线发现并校验最新运行时归档与签名，提取失败或启动异常时自动保留并回滚至上一稳定版本槽位（`previous`）。

---

## 支持的多 Harness 范围

各个远程电脑宿主及端侧 `localHost` 节点均根据目标引擎真实能力开放交互边界：

| Harness | 权限模式 | 底层对接机制 | 手机 / 平板端能力 |
| --- | --- | --- | --- |
| **Codex / OPL App** | 完整读写 | `codex app-server daemon`（`proxy --sock` / `--stdio`） | 历史列表、正文、新建/续聊、run 中插话（`steer`）、停止、审批/问答、模型切换、工作区下载、重命名与归档 |
| **Claude Code (`claude`)** | 完整读写 | `~/.claude/projects` + `claude -p --output-format stream-json` | 历史读取、新建与 `--resume` 续聊、切换模型、实时流式响应与工作区文件预览 |
| **Antigravity CLI (`agy`)** | 完整读写 | 官方 `agy acp --stdio`（`session/list` / `load` / `new` / `prompt` / `cancel`） | 列出历史、新建与续聊、实时思考/工具过程流、取消停止、工作区文件与接力 |
| **Antigravity 桌面端 2.0** | 实时只读监控 | 只读追踪桌面会话 `transcript.jsonl` | 实时只读监看任务与产物，并在同机 `agy CLI` 在线时提供一键**「CLI 接力」** |

---

## 安装与使用步骤

1. **安装 Android 端**：
   - **纯远控免装推荐**：直接在手机或平板 Chrome 打开 [`https://remote.medopl.com`](https://remote.medopl.com) 并「添加到主屏幕」。
   - **原生安装包**：前往 [GitHub Releases](https://github.com/gaofeng21cn/opl-link-android/releases) 下载 [`app-base-release.apk`](https://github.com/gaofeng21cn/opl-link-android/releases/latest)（纯远程伴侣）或 [`app-localHost-release.apk`](https://github.com/gaofeng21cn/opl-link-android/releases/latest)（含本机端侧节点）以及 `SHA256SUMS.txt` 校验：
     ```sh
     shasum -a 256 -c SHA256SUMS.txt --ignore-missing
     ```
2. **准备宿主**：
   - **连接电脑**：在 Mac / Linux 启动 **[OPL Fleet Bridge](https://github.com/gaofeng21cn/opl-fleet-bridge)** 或 **[One Person Lab App](https://github.com/gaofeng21cn/one-person-lab-app)**。
   - **启用平板本机节点（`localHost`）**：在「本机工作台」卡片中在线检查并安装已验签运行时，点击「启动本机节点」，并在内嵌工作台中登录 OPL Gateway 账号（同时开启 Link 远程访问）。
3. **随时无线自更新**：
   - 后续直接在应用内点击「更新」及「在线更新运行时」即可全自动验证并升级，无需再次连接数据线。

---

## 隐私与安全

- **权威永远留在宿主端**：远程会话库、模型凭据、执行循环与工具权限归属于所属电脑或隔离的端侧 `localHost` POSIX 沙箱；客户端不建立第二套远程历史权威。
- **受限 OPL Cloud 凭据交换**：账号设备发现仅向 `POST https://cloud.medopl.com/api/v2/client/service-grant` 申请 Relay 专用短期授权；Gateway 主令牌绝不发送给中继节点。
- **端到端 `Noise_IK` 加密**：每次传输连接均建立绑定宿主公钥的 `Noise_IK_25519_ChaChaPoly_SHA256` 加密隧道，中继服务仅转发密文。
- **Android Keystore 每主机隔离**：传输私钥与单机凭据按 `serverOrigin | accountScope | hostDeviceId` 分仓加密保存。
- **断网零静默重放**：断线立即冻结写入操作、保留本地草稿，对结果未知的发送或审批显示确定性校验横幅，需回读宿主确认状态后方可解除。
- **交付链双签名防篡改**：APK 自升级强校验维护者签名证书指纹；ARM64 运行时强制校验固定公钥 Ed25519 SSHSIG；本机工作台严格限定在带每次启动随机 Token 的 `127.0.0.1` 回环原点。

---

## 开发者与贡献者

<details>
<summary><strong>工程架构、构建变体与本地校验命令</strong></summary>

### 工具链与工程基线

- **环境要求**：JDK 21、Android SDK（`compileSdk = 35`、`targetSdk = 35`、`minSdk = 29`、主 ABI `arm64-v8a`，全部 `.so` 满足 **16 KiB ELF 页对齐**）、Node.js 22+/24+。
- **模块拓扑**：`:app`（`base` 与 `localHost` 双风味）、`:core:link-protocol`（纯 JVM，零 `android.*` 依赖）、`:core:link-transport`（`Noise_IK`、WebRTC `DataChannel`、`AppUpdater`）、`:core:local-runtime`（仅 `localHost` 接入 — PRoot、SSHSIG 验签、`RuntimeOnlineUpdater`）、`:feature:companion-ui`（Compose Material 3 Adaptive）。
- **图标生成**：启动图标与官方 OPL Link iOS Liquid Glass 图标同源，由 [`scripts/android/sync-launcher-icon.sh`](scripts/android/sync-launcher-icon.sh) 生成自适应前景/背景与传统圆角/圆形位图。

### 本地校验

```sh
export JAVA_HOME=/path/to/jdk-21
export ANDROID_HOME=/path/to/android-sdk

# 1. 校验 JSON、所有相对 Markdown 链接、Noise 夹具与纯 JVM 边界
npm test

# 2. 运行全部单元测试套件
./gradlew :core:link-protocol:test :core:link-transport:testDebugUnitTest :core:local-runtime:testDebugUnitTest :feature:companion-ui:testDebugUnitTest

# 3. 编译双风味代码
./gradlew :app:compileBaseDebugKotlin :app:compileLocalHostDebugKotlin

# 4. 打包 Release APK 并执行 16 KiB ELF/ZIP 对齐校验
./scripts/android/build-release.sh
```

### 工程文档索引

| 文档 | 内容说明 |
| --- | --- |
| [`AGENTS.md`](AGENTS.md) | 工程约束、能力边界与红线 |
| [`PRODUCT.md`](PRODUCT.md) | 产品入口索引（路由至本仓与上游产品 SSOT） |
| [`DESIGN.md`](DESIGN.md) | 视觉色彩、三态窗口布局、图标管线与无障碍规范 |
| [`docs/product.md`](docs/product.md) | Android 原生产品体验与端侧节点边界 SSOT |
| [`docs/architecture.md`](docs/architecture.md) | Gradle 多模块蓝图、`opl_link_studio_wire.v2` / `Noise_IK` 与本机宿主架构 |
| [`docs/delivery-plan.md`](docs/delivery-plan.md) | 分阶段交付工作包、发版门禁与证据分级 |
| [`docs/phase-0-poc-plan.md`](docs/phase-0-poc-plan.md) | Phase 0 ARM64 AVD + PRoot + Codex PoC 验收规程 |
| [`docs/testing-and-avd.md`](docs/testing-and-avd.md) | AVD 配置、单元测试及真机验收指南 |
| [`contracts/android-blueprint.json`](contracts/android-blueprint.json) | 机器可读的本地工程蓝图清单 |
| [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) | 第三方组件固定版本与开源许可声明（`WebRTC Android SDK`、`Bouncy Castle`、`Termux PRoot`） |

### 上游跨仓 SSOT

- [Android 规划总纲（`opl-link-android-plan.md`）](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/docs/product/opl-link-android-plan.md)
- [伴侣产品合同（`app-remote-companion.json`）](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion.json)
- [业务 Wire 合同（`app-remote-companion-wire.json`）](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-wire.json)
- [互联网接入合同（`app-remote-companion-internet.json`）](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-internet.json)
- [同源参考实现（`gaofeng21cn/opl-link`）](https://github.com/gaofeng21cn/opl-link)

</details>

---

## 开源协议

OPL Link Android 采用 [Apache License 2.0](./LICENSE) 开源协议；第三方开源组件保留各自许可证，详情见 [`THIRD_PARTY_NOTICES.md`](./THIRD_PARTY_NOTICES.md) 与 [`licenses/`](./licenses)。
