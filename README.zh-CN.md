<p align="center">
  <img src="assets/branding/opl-link-logo.png" alt="OPL Link Android logo" width="120" />
</p>

<p align="center">
  <a href="./README.md">English</a> | <a href="./README.zh-CN.md"><strong>中文</strong></a>
</p>

<h1 align="center">OPL Link Android</h1>

<p align="center"><strong>One Person Lab App 的原生 Android 客户端 — 手机、折叠屏与平板远程伴侣</strong></p>
<p align="center">延续电脑端实时任务 · 审阅变更并回复审批 · 发送附件与分享成果 · 未来可选本机节点与平板工作台</p>

<p align="center">
  <img src="https://img.shields.io/badge/status-%E6%97%A9%E6%9C%9F%E7%A0%94%E5%8F%91%20%C2%B7%20WP--1.1-946013.svg" alt="早期研发 · WP-1.1" />
  <img src="https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-4c65ad.svg" alt="Android 10+ (API 29+)" />
  <img src="https://img.shields.io/badge/form%20factors-%E6%89%8B%E6%9C%BA%20%C2%B7%20%E6%8A%98%E5%8F%A0%E5%B1%8F%20%C2%B7%20%E5%B9%B3%E6%9D%BF-black.svg" alt="手机、折叠屏与平板" />
  <a href="https://github.com/gaofeng21cn/one-person-lab-app"><img src="https://img.shields.io/badge/companion-OPL%20App-0969da.svg" alt="OPL App 伴侣" /></a>
</p>

<p align="center">
  <a href="#核心功能">核心功能</a> ·
  <a href="#三步连接方式">三步连接方式</a> ·
  <a href="#隐私与安全">隐私与安全</a> ·
  <a href="#下载与研发进度">下载与研发进度</a> ·
  <a href="#开发者与贡献者">开发者与贡献者</a>
</p>

> [!NOTE]
> **早期研发 · WP-1.1 源码已验证。**
> 五个 Gradle 模块已可编译，纯 JVM 协议核心通过 Noise IK 固定向量及 Node 实时互通验证。Android 应用当前为占位壳，尚无公开 APK。如果你正在寻找 iPhone / iPad 客户端，请前往 [`opl-link`](https://github.com/gaofeng21cn/opl-link)（TestFlight 外部测试 / Xcode 源码构建）。

OPL Link Android 是 [One Person Lab App](https://github.com/gaofeng21cn/one-person-lab-app) 面向 Android 手机、折叠屏与平板的原生客户端。Phase 1 以**远程伴侣**为核心：登录与电脑相同的 OPL Gateway 账号，即可在离开桌面后继续既有的电脑端 Codex 对话、浏览工作区文件、处理操作审批与提问，并随时插话或中断运行，同时电脑始终保留全部历史记录、模型凭据与执行权威。Phase 2 将进一步带来可选的**本机独立节点**与**平板便携工作台**，在离线或移动场景下也能独立运转。

<table>
  <tr>
    <td width="33%" valign="top">
      <strong>远程伴侣（Phase 1）</strong><br/>
      手机与电脑登录同一个 OPL Gateway 账号即可自动发现并连接在线的 Mac、Windows、Linux 或 Docker 主机；也支持 120 秒一次性扫码配对。
    </td>
    <td width="33%" valign="top">
      <strong>完整对话、审批与文件交付</strong><br/>
      接续同一会话、审阅完整 diff 后决定允许或拒绝、支持最多 5 个（单个 ≤ 10 MiB）附件，并在手机、折叠屏与平板上自适应浏览与分享成果。
    </td>
    <td width="33%" valign="top">
      <strong>未来可选本机节点与平板工作台（Phase 2）</strong><br/>
      按需开启隔离的 Android 本机节点离线执行轻量 Codex 任务；平板大屏端支持一键切入内置完整 Studio WebUI 工作台。
    </td>
  </tr>
</table>

---

## 核心功能

### Phase 1 — 远程伴侣

- **多机聚合与单机筛选**：默认在「全部电脑」中按主机分组浏览项目、对话与待审批事项，也可以切换筛选单台 Mac、Windows、Linux 或 Docker 电脑；继续对话时请求始终发往所属电脑的原始 `threadId`，手机端不维护第二套远程历史权威。
- **手机、折叠屏与平板自适应**：采用一套原生的多形态自适应布局，分别覆盖手机单栏、折叠屏双栏与平板多栏浏览；支持浅深色主题、`1.0x–2.0x` 系统大字体、TalkBack 无障碍，且在横竖屏旋转、折叠开合与分屏拖拽时完整保持当前主机、对话、草稿与滚动位置。
- **正文优先的移动端阅读与交互**：助手回复采用原生 Markdown 渲染（支持标题、列表、表格与一键复制代码块），命令、工具调用与推理过程默认折叠；支持在轮次运行中插话（`steer`）、中断停止（`interrupt`），以及一次附带最多 5 个图片或文件附件（单个 `<= 10 MiB`）。
- **审慎的底部审批与结构化提问**：文件修改与命令执行审批会在底部面板展示清晰原因、影响范围与完整可读 diff 后才允许单次同意；超出手机安全边界的高权限动作可直接在手机拒绝或留回电脑处理。结构化单选/多选/自由文本提问支持逐题填写与显式提交。
- **工作区文件下载与系统分享**：浏览当前会话的工作区产出，支持断点校验分段下载（最高 256 MiB、`If-Match` 校验）、Markdown 原生渲染预览，以及调用 Android 系统查看器与 Share Sheet 分享导出。

### Phase 2 — 未来可选本机节点与平板工作台

- **隔离的「本机（Android 本地运行）」节点**：用户主动开启并下载精简 ARM64 运行时后，设备列表中会出现独立的「本机」节点（基于 `PRoot` 运行精简 ARM64 rootfs 中的 headless `opl-studio` 与官方 `@openai/codex`）。它拥有独立的设备标识、`CODEX_HOME` 与受控私有工作区目录，**绝不与远程电脑历史混杂**；即使本地运行时未启用或异常，也不会影响远程伴侣主链路。
- **平板完整 Studio 工作台**：在宽屏平板（`>= 840dp`）上，可从原生对话一键切入受限内置 WebView 挂载的本机 `opl-studio` 完整网页工作台，管理插件、调整设置或进行高级工作区浏览，并接入 Android 原生 SAF 文件选择器。
- **清晰的移动能力边界**：本机节点专注问答、代码与文档编辑、轻量 CLI/Git/Skill 及离线草稿，明确不包含视频渲染、Playwright 浏览器自动化或桌面 CUA 等重型桌面管线。

### Phase 3 — 可选手机扩展（按需规划）

- **默认关闭、仅单次触发**：日历、提醒事项、位置、相册选图、系统分享输入以及可选通知/无障碍上下文均默认关闭，仅在发送某一条消息时显式选取，发送成功后立即清除，不向普通对话全局注入工具。

---

## 三步连接方式

规划中的日常使用流程如下：

1. **电脑端保持 OPL App 运行**：在你的电脑或 Docker 主机上打开 [One Person Lab App](https://github.com/gaofeng21cn/one-person-lab-app)，登录 OPL Gateway 账号（桌面端默认开启手机访问）。
2. **Android 端登录同一账号**：在手机、折叠屏或平板上打开 OPL Link Android，登录**同一个 OPL Gateway 账号**即可自动发现并连接在线主机；也可扫码桌面生成的 120 秒一次性二维码（`opllink://pair?...`）并核对电脑公钥指纹。
3. **随时无缝接续**：打开任意项目对话或临时对话，查看进度、回复审批与提问，切回前台时自动重新同步最新状态。

> **免配置自动选路**：客户端按 `局域网/P2P (WebRTC DataChannel) -> TURN -> 加密 WSS Relay` 自动协商传输通道，无需配置 VPN 或路由器端口映射。

---

## 隐私与安全

- **电脑端保留数据与执行权威**：远程会话数据库、模型 API 凭据与工具执行边界始终留在你自己的电脑上，手机不保存远程历史副本或桌面模型密钥（Phase 2 本机节点仅在本地私有目录与受随机 token 保护的 `127.0.0.1` 回环上运行）。
- **全程 `Noise_IK` 端到端加密**：每次远程连接都会建立基于电脑固定身份公钥的 `Noise_IK_25519_ChaChaPoly_SHA256` 加密通道；中继服务仅转发密文，无法读取对话内容。
- **每主机独立 Android Keystore 隔离**：传输私钥与主机凭据按服务器原点、账号范围与主机设备 ID 隔离保存在 Android Keystore 加密存储中。
- **断网绝不静默重放**：断线时保留当前画面与本地草稿并禁用写入动作；对于发送、插话、停止或审批等结果不确定的操作，会展示独立的不确定提示横幅，直至从主机确认状态后才允许解除，绝不自动重发。
- **私有 POSIX 工作区隔离（Phase 2）**：本机节点工作区保存在应用私有 POSIX 目录（`context.filesDir`），通过 `DocumentsProvider` 与 SAF 导入/导出与系统文件应用互通，不在 `/sdcard` 上直接执行 `git` 或 `codex`。

---

## 下载与研发进度

| 阶段 / 平台 | 当前状态 | 说明 |
| --- | --- | --- |
| **当前仓库** | WP-1.1 源码已验证 | 已有五个 Gradle 模块和纯 JVM 协议核心，尚无公开 APK。 |
| **Phase 1 — 远程伴侣（`base` APK）** | 规划中 | 纯远程伴侣首发版本，计划通过 **GitHub Releases APK 灰度**分发（遵循商店合规架构） |
| **Phase 2 — 本机节点与平板工作台（`localHost` APK）** | 规划中 | 计划通过 **GitHub Releases 侧载 APK** 分发，按需启用本机 ARM64 运行时与平板 WebUI（前置门禁为 Phase 0 PoC 与上游合同） |
| **iPhone & iPad (`opl-link`)** | 外部测试 / 源码构建 | 由独立仓库 [`gaofeng21cn/opl-link`](https://github.com/gaofeng21cn/opl-link) 维护与分发 |

> Phase 1 不承诺后台 FCM 系统推送，回到前台时自动重连并同步最新状态。本地开发与自动化门禁在 Apple Silicon ARM64 Android 15/16 AVD 上执行（结论标注为 `emulator_qualified`），小米 HyperOS 后台策略等厂商 ROM 真机行为将在后续灰度期通过 [设备测试模板](.github/ISSUE_TEMPLATE/beta-device-report.md) 收集实测验证。

---

## 开发者与贡献者

<details>
<summary>开发者与贡献者指南（工程架构、蓝图规范与本地校验）</summary>

### 当前仓库状态

Android 工程蓝图已记录 WP-1.1 源码与构建验证结果。`localHost` 变体接入了占位模块。Phase 0 PoC 和模拟器验收待执行。 [Android 工程蓝图](contracts/android-blueprint.json) · [Phase 0 PoC 手册](docs/phase-0-poc-plan.md)

### 已拍板工程基线

1. **仓库分工与跨仓 SSOT**：`gaofeng21cn/opl-link-android` 与 iOS/Relay 仓 [`opl-link`](https://github.com/gaofeng21cn/opl-link) 分离维护；跨端产品、业务 Wire、互联网接入与手机扩展的唯一合同权威由 [`one-person-lab-app`](https://github.com/gaofeng21cn/one-person-lab-app) 持有。
2. **UI 技术栈与平台约束**：`Kotlin + Jetpack Compose + Material 3 Adaptive`，一套自适应布局覆盖 `Compact (<600dp)` 手机、`Medium (600–840dp)` 折叠屏与 `Expanded (>=840dp)` 平板；`minSdk = 29`、`compileSdk = 35`、`targetSdk = 35`、主 ABI `arm64-v8a`，所有 `.so` 强制满足 **16KB ELF 页对齐**。构建变体严格区分为 `base`（Phase 1 商店合规，零 `PRoot`）与 `localHost`（Phase 2 侧载增强）。
3. **协议与安全对等**：实现 `opl_link_studio_wire.v2`（严格 13 方法 `/api/link/invoke` 白名单，单一 Codex 权威且禁止第二套 DSH agent loop）、`RTCH`（12-byte header / 8 KiB chunk）+ `DSHF`（17-byte header / 48 KiB chunk）分片、`Noise_IK_25519_ChaChaPoly_SHA256` 固定公钥通道、严格 JSON 解析、Android Keystore 分主机隔离（`serverOrigin | accountScope | hostDeviceId`），以及每次切路重建 `epoch` 的 `LAN/P2P -> TURN -> WSS Relay` 选路。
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
