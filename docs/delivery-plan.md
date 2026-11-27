# OPL Link Android 交付计划与验收门禁

本计划将 Android 端开发拆分为可由 Codex 或研发代理按 PR 独立推进的 Work Packages（WP），并严格区分不同层级的验收证据。跨仓总体决策见 [`opl-link-android-plan.md`](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/docs/product/opl-link-android-plan.md)。

---

## 1. Work Packages 拆分蓝图

| 阶段 | WP 编号 | 交付内容与模块范围 | 退出门禁（Exit Gate） |
| --- | --- | --- | --- |
| **Phase 0**<br>*(2–3 天)* | `WP-0.1` | 按 [`phase-0-poc-plan.md`](phase-0-poc-plan.md) 组装精简 ARM64 rootfs，在小米手机/平板规格 ARM64 AVD 通过 `proot` 跑通 `opl-studio` headless + `@openai/codex` + `opl` | 达到全部 Go/No-Go 量化指标，输出 PoC receipt（标注 `emulator_qualified`） |
| **Phase 1**<br>*(3–5 周)* | `WP-1.1` | 初始化 Gradle 多模块工程骨架与 `:core:link-protocol`（wire v2 编解码、严格 JSON、RTCH/DSHF 分片、Noise 状态机封装、canonical 投影） | `./gradlew :core:link-protocol:test` 通过，含 [`fixtures/protocol/noise-ik.json`](../fixtures/protocol/noise-ik.json) 与 `clatterjs` 跨语言互通校验 |
| **Phase 1** | `WP-1.2` | 实现 `:core:link-transport`（Gateway 登录发现、120s 二维码、Android Keystore、`LAN/P2P -> TURN -> WSS Relay`、`NetworkCallback` 重建、128 KiB 上传与 `If-Match` 下载、未知 mutation 不重播） | 对接真实 `opl-link/service` + `opl-studio` 完成可控联调测试（非 Turn 发送），验证路径切换、分段上传下载与设备撤销 |
| **Phase 1** | `WP-1.3` | 实现 `:feature:companion-ui` + `:app`（`base` flavor，Compose M3 Adaptive 三态布局、Markdown/表格/代码块、折叠过程、审批/问题底部面板、连接诊断与字节统计、Adaptive Icon） | 通过 `base` flavor 调试/Release 构建，Compose 单元测试覆盖断点切换与状态连续性 |
| **Phase 1** | `WP-1.4` | 在小米手机与小米平板规格 ARM64 AVD 执行 UI/恢复全链路回归，建立 APK 发布检查（`targetSdk=35`、16KB 页对齐）与 GitHub Releases 灰度流水线 | 发布 Phase 1 纯远程伴侣 APK 灰度版，说明中如实披露 `emulator_qualified` 边界，附带 [`beta-device-report.md`](../.github/ISSUE_TEMPLATE/beta-device-report.md) 反馈入口 |
| **Phase 2**<br>*(4–8 周)* | `WP-2.0` | **前置合同 PR**：在 `one-person-lab-app` 新增 Android 本机节点机器合同与安全边界（保持 iOS `local_ios_runtime: false` 不变） | `one-person-lab-app` 的 `npm run test:source && npm run test:smoke` 通过并合入 `main` |
| **Phase 2** | `WP-2.1` | 在 `opl-studio` 建立 Android ARM64 精简 headless 产物构建与 SHA-256 冻结清单（剔除桌面重依赖，锁定 `@openai/codex` 版本） | 产出的 ARM64 tarball 在 AVD `proot` 下免修改直接启动并过健康检查 |
| **Phase 2** | `WP-2.2` | 实现 `:core:local-runtime`（`LocalHostRuntimeAdapter`、`PRootRuntimeAdapter`、rootfs 下载校验/升级/回滚/卸载、`LinkProperties` DNS 同步、Foreground Service `onTimeout` 与子进程监控、127.0.0.1 回环 Token 鉴权） | 在 `localHost` flavor 中通过生命周期、DNS 断网切网恢复、OOM/退出局部降级不阻塞远程伴侣测试 |
| **Phase 2** | `WP-2.3` | 实现 `OplWorkspaceDocumentsProvider` + SAF 导入/导出、「本机」节点并入设备目录、平板 `Expanded` 内置 Studio WebView 桥接 | AVD 小米平板完成「本机完整工作台 WebUI + SAF 文件选择器 + 返回手势 + 并发切换零串线程」闭环 |
| **Phase 2** | `WP-2.4` | ARM64 AVD 离线工作、15 分钟 Doze 保活、一键清理与完整卸载验收，发布 Phase 2 `localHost` 侧载灰度版 | 通过 GitHub Releases 发布 `localHost` APK 灰度并收集厂商 ROM / PRoot 真机兼容反馈 |
| **Phase 3**<br>*(按需)* | `WP-3.x` | 按 [`app-remote-companion-extensions.json`](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-extensions.json) 分批实现请求级手机扩展（日历、提醒、位置、选图、Share Sheet、可选通知/无障碍上下文） | 证明普通桌面/远程对话工具目录不变，且任何扩展超时/拒绝仅局部失败 |

---

## 2. 证据分级与诚实披露口径

为防止把模拟器构建混同于真机或厂商系统验证，本仓所有状态报告、PR 与 Release Notes 必须严格使用以下 4 个分级标签：

| 证据等级 | 证明什么 | 典型检查手段 | **不能**证明什么 |
| --- | --- | --- | --- |
| **`source_verified`** | 文档链接、JSON 合同字段、蓝图边界完整且自洽 | `npm test`（CI 必过） | 不能证明 Kotlin/Android 可编译或协议正确 |
| **`jvm_protocol_verified`** | Wire 编解码、严格校验、Noise_IK 握手与分片、状态机恢复逻辑正确 | `./gradlew :core:link-protocol:test` + `node-noise-peer.mjs` 互通 + 联调测试 | 不能证明 UI 排版、Keystore、WebRTC 真机通道或 PRoot 可运行 |
| **`emulator_qualified`** | 在标准 AOSP Android 15/16 ARM64 AVD（小米手机/平板硬件规格 Profile）上 UI、交互、状态连续性、16KB 对齐、`proot` + Codex 基础运行达标 | AVD Compose UI 测试、真实连接联调、截图审查、Phase 0 PoC receipt | **不能证明 Xiaomi HyperOS 后台保活、华为鸿蒙内核 `proot` 兼容、或真实蜂窝网络 NAT P2P 成功率** |
| **`beta_physical_device_readback`** | 真实品牌机型、厂商 ROM 后台策略与真实网络环境下端到端可用 | GitHub Releases 灰度用户提交的结构化真机反馈与实测日志 | 未覆盖的品牌/系统版本仍不可外推为全机型兼容 |
