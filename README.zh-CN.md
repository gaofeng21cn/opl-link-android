<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/branding/opl-link-logo-dark.webp" />
    <source media="(prefers-color-scheme: light)" srcset="assets/branding/opl-link-logo.webp" />
    <img src="assets/branding/opl-link-logo.webp" alt="OPL Link Android logo" width="132" decoding="async" />
  </picture>
</p>

<p align="center">
  <a href="./README.md">English</a> | <a href="./README.zh-CN.md"><strong>中文</strong></a>
</p>

> [!IMPORTANT]
> **仓库已合并归档**：OPL Link Android（`cn.onepersonlab.opl.link`）现已正式收敛合并至三端同构单仓 **[`gaofeng21cn/opl-link`](https://github.com/gaofeng21cn/opl-link)**（`android/` 目录），与 Web（`https://link.medopl.com`）和 iOS 共享同一套 `web/` 核心。`v0.5.0-beta.1` 及后续所有新版本和自更新（OTA）均改由 [`gaofeng21cn/opl-link`](https://github.com/gaofeng21cn/opl-link/releases) 发布。

<h1 align="center">OPL Link Android</h1>

<p align="center"><strong>纯正轻量、全程端到端加密的 One Person Lab Android 远程伴侣</strong></p>
<p align="center">随时随地接续桌面端 / Linux / 平板 One Person Lab 会话 · 手机/折叠屏/平板三态自适应 · 应用商店合规（无 PRoot）</p>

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

OPL Link Android 是 **[One Person Lab](https://github.com/gaofeng21cn/one-person-lab-app)** 的轻量纯远程伴侣客户端（`cn.onepersonlab.opl.link`），卸载端侧容器包袱，专注在 Android 手机、折叠屏与平板上通过 **`link.medopl.com`**（`Noise_IK` + WebRTC P2P / TURN / WSS 中继）安全远控 Mac、Linux 主机以及独立运行的平板端 **[One Person Lab Android](https://github.com/gaofeng21cn/one-person-lab-app/tree/main/android)**（`cn.onepersonlab.opl`）。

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
      <strong>脱离 USB 独立 OTA 自升级</strong><br/>
      内置校验 SHA-256 与签名证书锁定的 GitHub Releases 在线自升级（支持限频降级），无需再次连接数据线。
    </td>
  </tr>
</table>

---

## 版本选择与快速上手

| 形态 / 版本 | 分发渠道 | 适用场景 | 核心能力说明 |
| --- | --- | --- | --- |
| **Cloud Web PWA** | **[`https://remote.medopl.com`](https://remote.medopl.com)**（浏览器添加到主屏幕） | 零安装即开即用，功能与云端主线实时同步 | 远程驾驶舱、WebRTC 直连/TURN/WSS 中继、浏览器端 `Noise_IK` 端到端加密 |
| **原生远程伴侣（`app-base-release.apk`）** | [`app-base-release.apk`](https://github.com/gaofeng21cn/opl-link-android/releases) | 手机、折叠屏与平板远程连接所有 OPL 宿主 | 轻量应用商店合规包（`targetSdk 35`、16 KiB 页对齐、无 PRoot）、Keystore 凭据隔离、OPL Gateway 余额用量展示、Share Sheet 分享与内建 APK OTA |
| **独立安卓全屏工作台（`One Person Lab`）** | **[`one-person-lab-app/android/`](https://github.com/gaofeng21cn/one-person-lab-app/tree/main/android)** | 在安卓平板本机全屏运行完整 OPL App（`Codex` + `Antigravity`） | 独立包名 `cn.onepersonlab.opl`、启动直入全屏 WebUI、Ed25519 SSHSIG 运行时 OTA 与原子回滚，并可被 OPL Link 远控 |

> iPhone / iPad 客户端与 Relay 服务请前往 [`gaofeng21cn/opl-link-ios`](https://github.com/gaofeng21cn/opl-link-ios)。

---

## 系统架构

OPL Link Android 保持纯粹的**端到端加密远程客户端**职责，通过 `Noise_IK` 隧道统一接入你的 Mac、Linux 服务器与独立运行在平板上的 **[One Person Lab Android](https://github.com/gaofeng21cn/one-person-lab-app/tree/main/android)**：

```mermaid
flowchart LR
    U["OPL Link Android<br/>(手机 · 折叠屏 · 平板)"]
    GW["OPL Gateway<br/>(余额用量 · 设备发现)"]
    RELAY["OPL Link 加密路由<br/>(WebRTC P2P / TURN / WSS Relay)<br/>Noise_IK_25519_ChaChaPoly_SHA256"]
    HOST["电脑 / Linux 宿主<br/>(OPL Fleet Bridge · OPL App)"]
    PAD["平板独立工作台<br/>(One Person Lab Android · cn.onepersonlab.opl)"]
    OTA["GitHub Releases OTA<br/>(SHA-256 + 证书钉扎 APK)"]

    U -->|"受限授权交换"| GW
    U <-->|"端到端加密通道"| RELAY
    RELAY <-->|"DTLS / WSS 密文转发"| HOST
    RELAY <-->|"DTLS / WSS 密文转发"| PAD
    OTA -.->|"独立在线升级 APK"| U
```

---

## 核心功能

### 全形态自适应远程伴侣

- **多电脑与多引擎筛选**：聚合 Mac、Windows、Linux 与安卓本机节点上的历史会话，一键筛选 `全部` · `Codex` · `Claude Code` · `Antigravity`，新会话自动路由至所属电脑和目标引擎。
- **三态自适应布局**：同一套 Jetpack Compose Material 3 Adaptive 架构无缝覆盖 `Compact (<600dp)` 手机单栏、`Medium (600–840dp)` 折叠屏双栏与 `Expanded (>=840dp)` 平板三栏驾驶舱，旋转、折叠开合、分屏拖拽、浅深色及 `1.0x–2.0x` 大字体下完整保留上下文与草稿。
- **移动端极速加载**：先拉最近轮次窗（`tailTurns`），上滑按 `beforeTurnId` 分页补全；Noise 回环链路启用 `gzip` 压缩，超大日志按需通过 `readThreadItem` 展开，并配合加密磁盘缓存实现秒开与 `revision` 校验刷新。
- **正文优先与审慎审批**：原生 GFM Markdown（宽表与代码块局部横向滚动）、过程与推理默认折叠、运行中 `steer` 插话与 `interrupt` 中断、最多 5 个附件（单个 `<= 10 MiB`）；命令与文件修改审批显示完整可读 diff（`<= 64 KiB`）后方可放行，工作区产物支持校验断点下载与系统 Share Sheet 导出。

### 独立 OTA 自维护链路

- **应用内 APK 在线更新（`app-base-release.apk`）**：严格限制 HTTPS GitHub 白名单域名（并内置 `releases.atom` + `expanded_assets` 限频兜底），依次核对大小、SHA-256 与硬编码维护者签名证书指纹（`PINNED_RELEASE_CERT_SHA256`）后拉起系统安装器升级。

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
   - **原生安装包**：前往 [GitHub Releases](https://github.com/gaofeng21cn/opl-link-android/releases) 下载 [`app-base-release.apk`](https://github.com/gaofeng21cn/opl-link-android/releases/latest) 以及 `SHA256SUMS.txt` 校验：
     ```sh
     shasum -a 256 -c SHA256SUMS.txt --ignore-missing
     ```
2. **准备宿主**：
   - **连接电脑**：在 Mac / Linux 启动 **[OPL Fleet Bridge](https://github.com/gaofeng21cn/opl-fleet-bridge)** 或 **[One Person Lab App](https://github.com/gaofeng21cn/one-person-lab-app)**。
   - **连接安卓平板端 OPL App**：在平板上运行独立的 **[One Person Lab Android](https://github.com/gaofeng21cn/one-person-lab-app/tree/main/android)** 并开启跨设备远控。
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
- **模块拓扑**：`:app`（唯一纯净 `base` 远程客户端）、`:core:link-protocol`（纯 JVM，零 `android.*` 依赖）、`:core:link-transport`（`Noise_IK`、WebRTC `DataChannel`、`AppUpdater`）、`:feature:companion-ui`（Compose Material 3 Adaptive）。
- **图标生成**：启动图标与官方 OPL Link iOS Liquid Glass 图标同源，由 [`scripts/android/sync-launcher-icon.sh`](scripts/android/sync-launcher-icon.sh) 生成自适应前景/背景与传统圆角/圆形位图。

### 本地校验

```sh
export JAVA_HOME=/path/to/jdk-21
export ANDROID_HOME=/path/to/android-sdk

# 1. 校验 JSON、所有相对 Markdown 链接、Noise 夹具与纯 JVM 边界
npm test

# 2. 运行全部单元测试套件
./gradlew :core:link-protocol:test :core:link-transport:testDebugUnitTest :feature:companion-ui:testDebugUnitTest

# 3. 编译纯远程 Debug APK
./gradlew :app:assembleBaseDebug

# 4. 打包 Release APK 并执行零 PRoot 与 16 KiB ELF/ZIP 对齐校验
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
- [同源参考实现（`gaofeng21cn/opl-link-ios`）](https://github.com/gaofeng21cn/opl-link-ios)

</details>

---

## 开源协议

OPL Link Android 采用 [Apache License 2.0](./LICENSE) 开源协议；第三方开源组件保留各自许可证，详情见 [`THIRD_PARTY_NOTICES.md`](./THIRD_PARTY_NOTICES.md) 与 [`licenses/`](./licenses)。
