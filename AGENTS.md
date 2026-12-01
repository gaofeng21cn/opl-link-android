# OPL Link Android

始终用中文沟通。当前任务、上游跨端合同、本地蓝图与真实运行证据决定范围和事实。源码 SSOT 在远端 canonical `main`；`bootstrap_ssot_ready`、AVD 模拟器结果或局部草稿不等同于真机验收或公开发布。

对外新建的 Git commit message、PR 标题与正文、Issue（代码/PR 场景）及 Release Notes 使用英文；仓库文档与日常沟通保持中文。

## 维护级别与对齐节奏（P2）

- **非日常维护（不定期对齐）**：OPL Link 开发以 [`opl-link`](https://github.com/gaofeng21cn/opl-link) 的 Cloud 端（P0）为主、iOS 端（P1）次之；Android 端仅面向少量外部用户需求，**不属于日常维护或每次必同步的发布范围**。
- 仅在用户明确要求阶段性对齐上游改动与打包 APK 时，以 `opl-link`（Cloud / iOS）已验证方案为基线批量同步并发布测试版。

## Owner 与 SSOT 边界

- **跨端权威在 [`one-person-lab-app`](https://github.com/gaofeng21cn/one-person-lab-app)**：[`app-remote-companion.json`](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion.json)、[`app-remote-companion-wire.json`](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-wire.json)、[`app-remote-companion-internet.json`](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-internet.json)、[`app-remote-companion-extensions.json`](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-extensions.json) 与 [`opl-link-android-plan.md`](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/docs/product/opl-link-android-plan.md) 持有跨端产品、业务 wire、互联网接入及扩展权威。**本仓绝不复制或悄悄改写上述上游合同**。
- **本仓（`gaofeng21cn/opl-link-android`）职责**：原生 Android 客户端（`Kotlin + Jetpack Compose + Material 3 Adaptive`）、协议与传输实现（`:core:link-protocol`、`:core:link-transport`）、Android Keystore 凭据存储、Phase 2 可选本机节点宿主（`:core:local-runtime` via `LocalHostRuntimeAdapter`）、`DocumentsProvider` + SAF 工作区桥接、平板内置 WebView 桥接，以及 ARM64 AVD 验证夹具。
- **关联仓库分工**：
  - `opl-link`：独立多 Harness Host、Web 和 iOS/iPadOS 客户端，以及 `service/` 一体化 Node Relay/coturn 容器；
  - `opl-instance-medopl`：`https://link.medopl.com` 域名、TLS、TURN 与单 writer 部署；
  - `opl-studio`：`/api/link`、桌面授权与 Phase 2 消费的精简 `linux/arm64` headless 产物清单；
  - `one-person-lab`（Framework）：`opl` CLI 核心、Gateway 账号认证（`https://gateway.medopl.com`）。
- **Phase 2 合同边界**：Android 本机节点机器合同与安全边界已存在于 `one-person-lab-app`。本仓生产实现必须遵循其运行时清单来源与校验、显式启用、应用私有工作区和局部失败降级要求，不得削弱既有 iOS `local_ios_runtime: false` 约束。跨仓合同的变更仍由 `one-person-lab-app` 负责。

## 核心架构与安全红线

1. **单一 Codex 权威（禁止第二套 Agent Loop）**：
   - 严禁嵌入或引入 DSH JS `session` / `llm` / `agent-loop` 作为本机对话执行器（违背 `app-shell-adapter.json`）。
   - 远程通过 `/api/link` 路由至所选电脑和 Harness。Codex 对话由官方 Codex 执行，Antigravity CLI、Antigravity Desktop（只读）与 DSH 各自持有历史与权限。可选本机 Codex 节点由 Studio 的 `opl-codex-native` 接入官方 `codex app-server`。
2. **传输与加密对等**：
   - Release 构建仅接受系统信任证书的 `https://link.medopl.com` 与 `https://gateway.medopl.com`。账号换证另允许唯一固定 `POST https://cloud.medopl.com/api/v2/client/service-grant`，通用客户端不放开 Cloud 的其他路径。**拒绝全部 HTTP 重定向**；Debug loopback HTTP 必须有显式编译/运行时开关，绝不放行普通局域网明文 HTTP。
   - 所有跨端业务数据走固定公钥的 `Noise_IK_25519_ChaChaPoly_SHA256`，严格遵循 `DSHF`（17-byte header、48 KiB chunk、4 MiB / 8 inflight / 30s）与 `RTCH`（12-byte header、8 KiB chunk、4 MiB / 8 inflight / 30s）分片。
   - 严格 JSON 解码器在解析前拒绝重复键、无效 UTF-8、超深嵌套与非规范 Base64/Base64URL；每次重试或切路必须建立新的 `connectionId`、Noise 会话与 `epoch`，**严禁复用 nonce**。
3. **凭据与状态安全**：
   - 所有账号 token、传输私钥与每主机 bearer 凭据存入 Android Keystore 加密存储，严格按 `serverOrigin | accountScope | hostDeviceId` 隔离；日志与消息历史绝不写入密钥、二维码原始内容、IP、SDP 或 ICE 凭据。
   - **严禁离线命令队列**：断线保留本地草稿并禁用写入；未知结果的 `startTurn` / `steerTurn` / `interruptTurn` / `respondToServerRequest` **禁止自动重发**，保留不确定横幅直至 canonical owner 回读确认。
4. **Android 平台硬约束**：
   - `minSdk = 29`、`compileSdk = 35`、`targetSdk = 35`、主 ABI `arm64-v8a`，所有 `.so` 动态库强制 **16KB 内存页对齐**。
   - 构建变体严格分离：**`base`**（Phase 1，商店合规，零 `proot` / 动态二进制下载）与 **`localHost`**（Phase 2 侧载增强，含 `libproot.so`）。
5. **UI 自适应与工作区存储约束**：
   - 布局仅以当前窗口 `WindowSizeClass`（`Compact <600dp`、`Medium 600–840dp`、`Expanded >=840dp`）分支，禁止按机型名或 phone/tablet idiom 硬编码；旋转、折叠/展开与分屏必须保持同一 Host、`canonical_thread_id`、草稿、待处理请求与滚动位置。
   - 品牌、连接与运行状态**不使用绿色强调**（规范见 [`DESIGN.md`](DESIGN.md)）。
   - Phase 2 本机工作区**必须**存放在 `context.filesDir` 受控 POSIX 目录中，通过 `DocumentsProvider` + SAF 导入导出 + 系统分享打通外部文件访问，禁止让 `git` / `codex` 直接操作 `/sdcard` FUSE 或 `content://` URI。
6. **可选手机扩展（Phase 3）**：
   - 严格执行 `app-remote-companion-extensions.json`：默认关闭、仅当前请求显式选择、发送后立即清除、不向普通对话全局注册 Codex 工具、局部失败不阻塞远端主链路。

## 验证口径与工作流

- **无本地安卓真机**：本仓所有本地测试与门禁基于 Apple Silicon Mac 上的 **ARM64 Android 15/16 AVD**（按最新款小米旗舰手机与小米平板硬件规格配置 Profile，详见 [`docs/testing-and-avd.md`](docs/testing-and-avd.md)）。
- **诚实标注证据等级**：本地 AVD 通过一律标注为 **`emulator_qualified`**；**严禁**宣称已通过真机、HyperOS 后台保活或真实厂商内核验证。厂商 ROM 边界通过 GitHub Releases 灰度反馈收集。
- **必跑验证**：
  - 任何文档、合同清单、夹具或代码改动提交前必须运行：`npm test`（执行 [`scripts/validate.mjs`](scripts/validate.mjs)）。
  - 后续引入 Gradle 模块后，改动对应模块必须同步运行 `./gradlew :core:link-protocol:test`、对应单元测试及受影响 AVD Compose UI/构建检查，并使用 [`fixtures/protocol/noise-ik.json`](fixtures/protocol/noise-ik.json) 与 [`fixtures/protocol/node-noise-peer.mjs`](fixtures/protocol/node-noise-peer.mjs) 验证跨语言 Noise 互通。

## 文档导航

| 文档 | 用途 |
| --- | --- |
| [`README.md`](README.md) | 仓库概览、当前状态、校验命令与跨仓索引 |
| [`PRODUCT.md`](PRODUCT.md) | 产品入口（路由至本仓与上游产品 SSOT，不维护第二份副本） |
| [`DESIGN.md`](DESIGN.md) | Material 3 Adaptive 色彩、字体、三态布局、图标与交互规范 |
| [`docs/product.md`](docs/product.md) | Android 产品体验与本机节点边界 SSOT |
| [`docs/architecture.md`](docs/architecture.md) | Gradle 模块拓扑、Wire v2 / Noise 详规、Keystore 与 Phase 2 LocalHost 架构蓝图 |
| [`docs/delivery-plan.md`](docs/delivery-plan.md) | Phase 0–3 Work Packages、验收门禁与证据分级 |
| [`docs/phase-0-poc-plan.md`](docs/phase-0-poc-plan.md) | Phase 0 ARM64 AVD + PRoot + Codex PoC 执行手册与 Go/No-Go 指标 |
| [`docs/testing-and-avd.md`](docs/testing-and-avd.md) | 小米手机/平板规格 AVD 配置、测试分层与真机灰度边界 |
| [`contracts/android-blueprint.json`](contracts/android-blueprint.json) | 机器可读的本地工程蓝图清单 |
| [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) | 固定上游来源与依赖准入规则 |
