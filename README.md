# OPL Link Android

`OPL Link Android` 是 One Person Lab App 的原生 Android 客户端，定位为 **「原生远程伴侣 + 可选本机 `OPL Studio / Codex` 节点 + 平板便携工作台」**：

- **远程伴侣（Phase 1）**：登录与电脑相同的 OPL Gateway 账号，在手机、折叠屏与平板上发现并并发连接在线的 Mac / Windows / Linux / Docker OPL Studio 主机（`LAN/P2P -> TURN -> WSS Relay` + `Noise_IK`），延续同一个 canonical Codex 对话、审批、结构化问题与工作区文件交付。
- **可选本机 Codex 节点（Phase 2）**：在需要离线或移动独立执行时，可选启用由 `PRoot` + 精简 ARM64 rootfs 承载的本机 `opl-studio` headless + 官方 `@openai/codex` 节点，在设备列表里与远端电脑平级出现；平板大屏端支持一键内置 WebView 切入本机完整 Studio WebUI。

> **当前仓库状态**：`bootstrap_ssot_ready`（已锁定规划、跨仓 SSOT、工程蓝图与跨端协议夹具；待近期 OPL 大重构收尾后直接从 [Phase 0 PoC 手册](docs/phase-0-poc-plan.md) 启动验证，当前未包含待构建的 Android 源码产物）。

## 已拍板工程基线

1. **独立仓库**：`gaofeng21cn/opl-link-android` 与 iOS/Relay 仓 `opl-link` 分离维护，跨端协议与产品契约统一由 [`one-person-lab-app`](https://github.com/gaofeng21cn/one-person-lab-app) 持有。
2. **UI 与技术栈**：`Kotlin + Jetpack Compose + Material 3 Adaptive`，一套自适应布局覆盖 `Compact (<600dp)` 手机、`Medium (600–840dp)` 折叠屏与 `Expanded (>=840dp)` 平板。
3. **存储方案**：Phase 2 本机工作区采用应用私有高速 POSIX 目录（`filesDir`）+ Termux 同款 `DocumentsProvider` + 系统分享 + SAF 导入/导出。
4. **验证与分发**：本地无安卓真机，开发与门禁基于 Apple Silicon Mac 上的 **ARM64 Android 15/16 AVD**（按最新款小米旗舰手机与小米平板规格建立 Profile），本地通过标记为 `emulator_qualified`；Phase 1 纯远程伴侣通过 **GitHub Releases APK 灰度**首发（同时保持 `targetSdk = 35` 与 16KB 页对齐，保留未来上架商店的合规能力）。

## 本地校验

```sh
npm test
```

`npm test` 运行 [`scripts/validate.mjs`](scripts/validate.mjs)，校验本仓所有 JSON 格式、Markdown 本地相对链接、必需蓝图与协议夹具文件及 [`contracts/android-blueprint.json`](contracts/android-blueprint.json) 核心字段约束。

## 文档索引

| 文档 | 内容说明 |
| --- | --- |
| [`AGENTS.md`](AGENTS.md) | 面向后续开发 Agent（如 Codex）的约束、边界与工程红线 |
| [`PRODUCT.md`](PRODUCT.md) | 产品入口说明 |
| [`DESIGN.md`](DESIGN.md) | 视觉色彩、三态窗口布局、自适应图标、平板 WebView 与交互规范 |
| [`docs/product.md`](docs/product.md) | Android 产品体验与本机节点边界 SSOT |
| [`docs/architecture.md`](docs/architecture.md) | Gradle 多模块蓝图、`opl_link_studio_wire.v2` / `Noise_IK` 详规与 Phase 2 本机宿主设计 |
| [`docs/delivery-plan.md`](docs/delivery-plan.md) | Phase 0–3 Work Packages、验收门禁与证据分级 |
| [`docs/phase-0-poc-plan.md`](docs/phase-0-poc-plan.md) | Phase 0 ARM64 AVD + PRoot + Codex PoC 操作步骤与 Go/No-Go 指标 |
| [`docs/testing-and-avd.md`](docs/testing-and-avd.md) | 小米手机/平板规格 ARM64 AVD 配置、测试分层与真机灰度边界 |
| [`contracts/android-blueprint.json`](contracts/android-blueprint.json) | 机器可读的本地工程蓝图清单 |
| [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) | 上游开源来源固定版本与依赖准入规则 |

## 上游跨仓 SSOT

- 产品规划总纲：[opl-link-android-plan.md](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/docs/product/opl-link-android-plan.md)
- 伴侣产品合同：[app-remote-companion.json](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion.json)
- 业务 Wire 合同：[app-remote-companion-wire.json](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-wire.json)
- 互联网接入合同：[app-remote-companion-internet.json](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-internet.json)
- 手机能力扩展合同：[app-remote-companion-extensions.json](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-extensions.json)
- 同源参考实现：[opl-link（iOS + Relay Service）](https://github.com/gaofeng21cn/opl-link)
