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

<p align="center"><strong>OPL Link 通用 Android 伴侣 — 支持 Codex、Claude Code、Antigravity、手机、折叠屏与平板</strong></p>
<p align="center">接续原电脑与 Harness 会话 · 按能力开放操作 · 移动端快速加载 · 端到端加密</p>

<p align="center">
  <img src="https://img.shields.io/badge/status-%E8%BF%9C%E7%A8%8B%E4%BC%B4%E4%BE%A3%E5%AE%9E%E7%8E%B0%E4%B8%AD-946013.svg" alt="远程伴侣实现中" />
  <img src="https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-4c65ad.svg" alt="Android 10+ (API 29+)" />
  <img src="https://img.shields.io/badge/form%20factors-%E6%89%8B%E6%9C%BA%20%C2%B7%20%E6%8A%98%E5%8F%A0%E5%B1%8F%20%C2%B7%20%E5%B9%B3%E6%9D%BF-black.svg" alt="手机、折叠屏与平板" />
  <a href="https://github.com/gaofeng21cn/one-person-lab-app"><img src="https://img.shields.io/badge/hosts-Link%20Host%20%2B%20OPL%20App-0969da.svg" alt="OPL Link Host 与 OPL App 内置 Host" /></a>
</p>

<p align="center">
  <a href="#核心功能">核心功能</a> ·
  <a href="#三步连接方式">三步连接方式</a> ·
  <a href="#隐私与安全">隐私与安全</a> ·
  <a href="#下载与研发进度">下载与研发进度</a> ·
  <a href="#开发者与贡献者">开发者与贡献者</a>
</p>

> [!NOTE]
> **Android 端首选方案（推荐）**：直接在手机/平板浏览器打开 **[`https://remote.medopl.com`](https://remote.medopl.com)**（P0 主力 Cloud Web），在浏览器菜单中选择「添加到主屏幕」（PWA 独立窗口模式），即可零安装获得与主线同步的远程驾驶舱、WebRTC 直连/TURN/WSS Relay 与多 Harness 能力。
>
> **原生 Android 客户端（P2 按需对齐发版）**：签名 `app-base-release.apk`（`targetSdk 35`、未压缩 16 KiB 对齐）通过 [GitHub Releases](https://github.com/gaofeng21cn/opl-link-android/releases) 分发，适合需要原生 Keystore 凭据存储、系统 Share Sheet 分享与离线草稿的用户。实验性本机 PRoot 节点（`localHost`）已在 API 35 AVD 验证技术可行（`emulator_qualified`，`localHostRelease` 维持禁用），目前随规划调整**暂缓投入产品化**，待明确外部离线需求或 Android AVF 成熟后重启。iPhone / iPad 客户端请前往 [`opl-link`](https://github.com/gaofeng21cn/opl-link)。

OPL Link Android 以一个统一的 Android OPL Link 产品入口承载手机、折叠屏和平板上的 Codex、Claude Code 与 Antigravity 会话。基础形态连接运行独立 OPL Link Host 或 OPL App 内置 Host 的电脑，显式启用的本机节点会作为同一 OPL Link 设备列表中的另一台 Host 出现。手机始终把会话与操作路由回所属电脑和 Harness，由其保留历史、模型凭据、执行循环与权限。[通用宿主设计](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/docs/product/opl-link-universal-host.md)。

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/branding/opl-link-android-overview-dark.webp" />
    <source media="(prefers-color-scheme: light)" srcset="assets/branding/opl-link-android-overview.webp" />
    <img src="assets/branding/opl-link-android-overview.webp" alt="OPL Link Android 远程伴侣总览" width="100%" decoding="async" loading="lazy" />
  </picture>
</p>

<table>
  <tr>
    <td width="33%" valign="top">
      <strong>多 Harness 远程伴侣</strong><br/>
      使用 OPL Gateway 账号发现或一次性二维码连接电脑；各 Host 按自身能力提供 Codex、Claude Code、Antigravity CLI 与只读 Antigravity Desktop。
    </td>
    <td width="33%" valign="top">
      <strong>能力驱动的操作与文件交付</strong><br/>
      接续所选 Harness 会话、查看其可用的审批与操作、附加最多 5 个文件（单个 ≤ 10 MiB），并在不同屏幕上分享成果。
    </td>
    <td width="33%" valign="top">
      <strong>单独验收的 Android 运行时</strong><br/>
      本机 Codex 节点和平板 Studio 工作台都要单独通过上游合同、可信运行时来源与完整性校验、ARM64 AVD 验收，不影响远程伴侣交付。
    </td>
  </tr>
</table>

---

## 核心功能

### 远程伴侣

- **电脑与 Harness 聚合**：按电脑、项目与 Harness 浏览会话。独立 OPL Link Host 可提供 Codex、Claude Code、Antigravity CLI 与只读 Antigravity Desktop。OPL App 内置 Host 继续受支持。操作路由至所属电脑、Harness 与 canonical 会话。
- **按宿主能力显示操作**：依据 `/api/link/bootstrap` 的 Harness 能力、在线状态与 `readOnly` 属性展示操作。Antigravity Desktop 作为只读监看入口；宿主允许时可显式接力到独立 Antigravity CLI 会话。
- **移动端快速阅读**：优先读取最近轮次，分页读取旧内容，按 revision 刷新，仅在展开时读取完整过程项，读取缓存使用 Keystore 加密。
- **手机、折叠屏与平板自适应**：采用一套原生的多形态自适应布局，分别覆盖手机单栏、折叠屏双栏与平板多栏浏览；支持浅深色主题、`1.0x–2.0x` 系统大字体、TalkBack 无障碍，且在横竖屏旋转、折叠开合与分屏拖拽时完整保持当前主机、对话、草稿与滚动位置。
- **正文优先的移动端阅读与交互**：助手回复采用原生 Markdown 渲染（支持标题、列表、表格与一键复制代码块），命令、工具调用与推理过程默认折叠；支持在轮次运行中插话（`steer`）、中断停止（`interrupt`），以及一次附带最多 5 个图片或文件附件（单个 `<= 10 MiB`）。
- **审慎的底部审批与结构化提问**：文件修改与命令执行审批会在底部面板展示清晰原因、影响范围与完整可读 diff 后才允许单次同意；超出手机安全边界的高权限动作可直接在手机拒绝或留回电脑处理。结构化单选/多选/自由文本提问支持逐题填写与显式提交。
- **工作区文件下载与系统分享**：浏览当前会话的工作区产出，支持断点校验分段下载（最高 256 MiB、`If-Match` 校验）、Markdown 原生渲染预览，以及调用 Android 系统查看器与 Share Sheet 分享导出。

### 可选 Android 本机节点与平板工作台

- **独立的资格轨道**：Android 本机 Codex 执行与平板 Studio WebUI 是可选目标。发布前必须具备上游 Android 本机节点机器合同，并在 ARM64 AVD 实际验证已打包运行时。仅存在 `localHost` 构建变体不能证明运行时可用。
- **私有工作区边界**：通过资格验证的本机节点应把工作区放在应用私有 POSIX 目录，并通过 `DocumentsProvider` 与 SAF 访问。`hostDeviceId`、`CODEX_HOME`、历史和权限均与远程电脑隔离。
- **清晰的移动能力边界**：本机节点专注问答、代码与文档编辑、轻量 CLI/Git/Skill 及离线草稿，明确不包含视频渲染、Playwright 浏览器自动化或桌面 CUA 等重型桌面管线。

### Phase 3 — 可选手机扩展（按需规划）

- **默认关闭、仅单次触发**：日历、提醒事项、位置、相册选图、系统分享输入以及可选通知/无障碍上下文均默认关闭，仅在发送某一条消息时显式选取，发送成功后立即清除，不向普通对话全局注入工具。

---

## 三步连接方式

日常使用流程如下：

1. **启动支持的 Host**：在电脑运行独立 OPL Link Host，或在 OPL App 开启 Link 访问。Host 只公开自身已支持的 Harness。
2. **连接 Android**：登录同一 OPL Gateway 账号发现注册电脑，或扫描 120 秒二维码并核对主机公钥指纹。账号发现通过固定的 OPL Cloud service-grant 端点换取 Relay 专用授权。
3. **选择会话所有者**：选择电脑与 Harness，再打开既有会话；只有在线且具有写入能力的 Harness 才显示相应写入操作。

> **加密传输**：客户端使用可用的局域网/P2P、TURN 或 WSS Relay 路径。切换路径时会创建新的连接与 Noise 会话；Relay 只转发密文。

---

## 隐私与安全

- **各 Harness 保留权威**：远程会话库、模型凭据、执行循环和权限仍由所选电脑与 Harness 持有。Android 不运行竞争性的 Agent Loop，也不建立第二套远程历史权威。
- **受限的 OPL Cloud 凭据交换**：账号发现时，Android 使用 `POST https://cloud.medopl.com/api/v2/client/service-grant` 把 OPL Gateway access token 换为 Relay 专用授权，并仅向 Relay 发送该授权，不发送 Gateway access token。
- **全程 `Noise_IK` 端到端加密**：每次远程连接都会建立基于电脑固定身份公钥的 `Noise_IK_25519_ChaChaPoly_SHA256` 加密通道；中继服务仅转发密文，无法读取对话内容。
- **每主机独立 Android Keystore 隔离**：传输私钥与主机凭据按服务器原点、账号范围与主机设备 ID 隔离保存在 Android Keystore 加密存储中。
- **断网绝不静默重放**：断线时保留当前画面与本地草稿并禁用写入动作；对于发送、插话、停止或审批等结果不确定的操作，会展示独立的不确定提示横幅，直至从主机确认状态后才允许解除，绝不自动重发。
- **私有 POSIX 工作区隔离（Phase 2）**：本机节点工作区保存在应用私有 POSIX 目录（`context.filesDir`），通过 `DocumentsProvider` 与 SAF 导入/导出与系统文件应用互通，不在 `/sdcard` 上直接执行 `git` 或 `codex`。

---

## 下载与研发进度

Android OPL Link 以一个原生入口承载通用多 Harness 远程伴侣，连接独立 OPL Link Host 或 OPL App 内置 Host。本机 Linux 节点是可选独立 Host，不作为远程主链路依赖。远程账号发现、生产 Host 授权、TURN/P2P 选路与恢复仍需线上验收。本机节点合同、Studio 0.1.19 ARM64 归档和固定公钥 SSHSIG 已具备。Android 应用已在 API 35 AVD 中导入、验签、安装并启动真实签名归档，Studio health、Link bootstrap、Framework `app.state.get(profile=fast)`、Codex app-server 初始化、鉴权 `/first-run` WebView 渲染、进程清理和 15 分钟 Doze 恢复均通过。真实 Codex 回合仍需在 Studio `/first-run` 配置 OpenAI 账号。Phase 0 尚无 Go 结论，`localHostRelease` 仍禁用，公开 APK 尚未发布。

| 阶段 / 平台 | 当前状态 | 说明 |
| --- | --- | --- |
| **Cloud Web PWA (`remote.medopl.com`)** | **P0 日常主力首选（推荐）** | 由 [`opl-link`](https://github.com/gaofeng21cn/opl-link) `web/` 承载，支持 PWA 安装到主屏幕、移动端抽屉、远程驾驶舱与 WebRTC + Noise IK。 |
| **原生远程伴侣（`base` APK）** | **P2 公开灰度（`GitHub Releases`）** | 正式签名 `v0.2.x-beta` APK（`targetSdk 35`、16 KiB 对齐与未压缩 `.so`），按需批量同步发版，不做日常高频跟进。 |
| **本机 Codex 节点（`localHost` APK）** | **已证可行 / 暂缓推进（`Deferred`）** | 已在 API 35 ARM64 AVD 通过 Studio 0.1.19 导入、启动、Codex 初始化与 15 分钟 Doze 恢复；`localHostRelease` 维持禁用直至触发解冻条件。 |
| **iPhone & iPad (`opl-link`)** | P1 外部测试 / 源码构建 | 由独立仓库 [`gaofeng21cn/opl-link`](https://github.com/gaofeng21cn/opl-link) 维护与分发。 |

> Phase 1 不承诺后台 FCM 系统推送，回到前台时自动重连并同步最新状态。本地开发与自动化门禁在 Apple Silicon ARM64 Android 15/16 AVD 上执行（结论标注为 `emulator_qualified`），小米 HyperOS 后台策略等厂商 ROM 真机行为将在后续灰度期通过 [设备测试模板](.github/ISSUE_TEMPLATE/beta-device-report.md) 收集实测验证。

---

## 开发者与贡献者

<details>
<summary>开发者与贡献者指南（工程架构、蓝图规范与本地校验）</summary>

### 当前仓库状态

Android 蓝图记录了五模块工程与协议基线。远程伴侣和本机节点分别核对实现与验收状态，见[Android 蓝图](contracts/android-blueprint.json)、[交付计划](docs/delivery-plan.md)与[Phase 0 PoC 手册](docs/phase-0-poc-plan.md)。

### 已拍板工程基线

1. **仓库分工与跨仓 SSOT**：`gaofeng21cn/opl-link-android` 与 iOS/Relay 仓 [`opl-link`](https://github.com/gaofeng21cn/opl-link) 分离维护；跨端产品、业务 Wire、互联网接入与手机扩展的唯一合同权威由 [`one-person-lab-app`](https://github.com/gaofeng21cn/one-person-lab-app) 持有。
2. **UI 技术栈与平台约束**：`Kotlin + Jetpack Compose + Material 3 Adaptive`，一套自适应布局覆盖 `Compact (<600dp)` 手机、`Medium (600–840dp)` 折叠屏与 `Expanded (>=840dp)` 平板；`minSdk = 29`、`compileSdk = 35`、`targetSdk = 35`、主 ABI `arm64-v8a`，所有 `.so` 强制满足 **16KB ELF 页对齐**。构建变体严格区分为 `base`（Phase 1 商店合规，零 `PRoot`）与 `localHost`（Phase 2 侧载增强）。
3. **协议与安全**：使用 `opl_link_studio_wire.v2` 的 14 方法闭集白名单（含按需读取的 `readThreadItem`），并把操作路由至所选电脑和 Harness。采用 `RTCH`（12-byte header / 8 KiB chunk）、`DSHF`（17-byte header / 48 KiB chunk）与固定公钥 `Noise_IK_25519_ChaChaPoly_SHA256`。凭据按 `serverOrigin | accountScope | hostDeviceId` 隔离；每次切路创建新连接、Noise 会话与 `epoch`。
4. **存储与文件互通**：Phase 2 本机工作区存放在应用私有高速 POSIX 目录（`context.filesDir/workspaces`），配合 `OplWorkspaceDocumentsProvider`、系统分享与 SAF 导入/导出，禁止在 `/sdcard` FUSE 上直接执行 `git` 或 `codex`。
5. **AVD 硬件 Profile 与证据口径**：本地无安卓真机，所有本地门禁在 Apple Silicon Mac 上的 **ARM64 Android 15/16 AVD** 执行（按最新款小米旗舰手机 `xiaomi-flagship-phone-api35` 与小米平板 `xiaomi-flagship-tablet-api35` 规格建立 Profile），本地通过一律标注为 `emulator_qualified`；厂商 ROM 后台保活与蜂窝网络真机表现需经由 GitHub Releases 灰度反馈模板（[`.github/ISSUE_TEMPLATE/beta-device-report.md`](.github/ISSUE_TEMPLATE/beta-device-report.md)）获取 `beta_physical_device_readback` 证据。

### 本地校验

```sh
npm test
# 运行 Gradle 前，将 JAVA_HOME 设为 JDK 21，将 ANDROID_HOME 设为 Android SDK。
./gradlew :core:link-protocol:test
./gradlew :app:compileBaseDebugKotlin :app:compileLocalHostDebugKotlin
```

`npm test` 运行 [`scripts/validate.mjs`](scripts/validate.mjs)，校验本仓所有 JSON 格式、全部 Markdown 文件的本地相对路径链接、必需蓝图与品牌资产存在性、[`contracts/android-blueprint.json`](contracts/android-blueprint.json) 核心不变量，以及跨语言 Noise 夹具（[`fixtures/protocol/noise-ik.json`](fixtures/protocol/noise-ik.json)、[`fixtures/protocol/node-noise-peer.mjs`](fixtures/protocol/node-noise-peer.mjs)）。

### 工程文档索引

| 文档 | 内容说明 |
| --- | --- |
| [`AGENTS.md`](AGENTS.md) | 面向后续开发 Agent（如 Codex）的约束、边界与工程红线 |
| [`PRODUCT.md`](PRODUCT.md) | 产品入口索引（路由至本仓与上游产品 SSOT） |
| [`DESIGN.md`](DESIGN.md) | 视觉色彩、三态窗口布局、自适应图标、平板 WebView 与交互规范 |
| [`docs/product.md`](docs/product.md) | Android 产品体验与本机节点边界 SSOT |
| [`docs/architecture.md`](docs/architecture.md) | Gradle 多模块蓝图、`opl_link_studio_wire.v2` / `Noise_IK` 详规、Keystore 与 Phase 2 本机宿主设计 |
| [`docs/delivery-plan.md`](docs/delivery-plan.md) | Phase 0–3 Work Packages、验收门禁与证据分级 |
| [`docs/phase-0-poc-plan.md`](docs/phase-0-poc-plan.md) | Phase 0 ARM64 AVD + PRoot + Codex PoC 操作步骤与 Go/No-Go 指标 |
| [`docs/testing-and-avd.md`](docs/testing-and-avd.md) | 小米手机/平板规格 ARM64 AVD 配置、测试分层与真机灰度边界 |
| [`contracts/android-blueprint.json`](contracts/android-blueprint.json) | 机器可读的本地工程蓝图清单 |
| [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) | 上游开源来源固定版本与依赖准入规则 |

### 上游跨仓 SSOT

- 产品规划总纲：[opl-link-android-plan.md](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/docs/product/opl-link-android-plan.md)
- 伴侣产品合同：[app-remote-companion.json](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion.json)
- 业务 Wire 合同：[app-remote-companion-wire.json](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-wire.json)
- 互联网接入合同：[app-remote-companion-internet.json](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-internet.json)
- 手机能力扩展合同：[app-remote-companion-extensions.json](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-extensions.json)
- 同源参考实现：[opl-link（iOS + Relay Service）](https://github.com/gaofeng21cn/opl-link)

</details>
