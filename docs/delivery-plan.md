# OPL Link Android 交付计划与验收门禁

跨仓产品定位与机器合同以 [`one-person-lab-app`](https://github.com/gaofeng21cn/one-person-lab-app) 为准。Android 的首要交付是面向独立 OPL Link Host 和 OPL App 内置 Host 的多 Harness 远程伴侣。本机 Codex 节点和平板 Studio 工作台是可选能力，单独满足上游合同和运行时资格后启用。路线依据见[通用宿主设计](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/docs/product/opl-link-universal-host.md)、[Android 本机节点合同](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-android-local-host.json)与[跨仓规划](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/docs/product/opl-link-android-plan.md)。

## 当前基线

截至 2026-11-30，Android 的五模块工程与 JVM 协议核心已随 PR #2 合入 `main`。本轮已完成远程伴侣主线实现，并形成经签名和 AVD 验证的本地候选。线上账号发现、OPL App 内置 Host、TURN/P2P 与断线恢复仍待实际验收，公开灰度尚未发布。账号发现已明确允许 Android 仅调用固定的 `POST https://cloud.medopl.com/api/v2/client/service-grant`，以 Gateway 账号凭据换取 Relay 专用授权。扫码配对保留为独立入口。

远程主线按电脑、Harness 与 canonical thread 路由，并兼容独立 OPL Link Host 和 OPL App 内置 Host。Antigravity Desktop 保持只读，用户显式接力时由 Antigravity CLI 创建自己的会话。操作入口服从 Host 的 Harness 能力、在线状态和会话 `readOnly`。移动端按需读取、分页、压缩与加密只读缓存只影响加载方式，不改变 Host 的会话权威。

2026-11-30，API 35 ARM64 手机 AVD 的基础界面测试通过 3/3，平板 AVD 的基础界面、连接表单与 WebRTC native smoke 通过 4/4。隔离的真实 Host/Relay fixture 通过扫码配对、连接、bootstrap、读取 Antigravity Desktop 只读 transcript、拒绝写操作、向临时 Harness 上传 300 KB 附件并回读长度与 SHA-256，以及按 `If-Match` 分段下载 1.1 MB 工作区文件并核对长度与 SHA-256。签名 `baseRelease` APK 已通过证书、包名、SDK、ARM64 ELF/ZIP 对齐检查，并在平板 AVD 安装启动。以上属于 `emulator_qualified`，不是实体机证据。账号登录与 Cloud service-grant 已有 mock/单测覆盖，尚未用专用测试账号完成线上发现闭环。

上游 `app-android-local-host.json` 已合入 `one-person-lab-app`。2026-11-30 的 API 35 ARM64 AVD 探针已在 `untrusted_app` 域启动 PRoot，并在最小 guest rootfs 内运行 Termux Android ARM64 Node.js v26.13.1 和 HTTPS 请求；应用域与 guest 均收到公网合法 HTTP 404，证明探针范围内的 TLS 与网络可达。相关 ELF `PT_LOAD` 段满足 16 KiB 对齐。该探针不验证 Debian 用户空间兼容性。Studio 健康检查、Codex 十轮联网与文件操作、Framework 通信和 Doze 恢复均未验证，因此 Phase 0 尚无 Go 结论。本机节点的生产激活还要求来自可信分发的已验证运行时 manifest、匹配 SHA-256、完整 Phase 0 Go 结果和合格的 `localHost` 构建。

## Work Packages 与当前状态

| 范围 | 工作包 | 当前状态与交付内容 | 验收条件 |
| --- | --- | --- | --- |
| **远程伴侣基础** | `WP-1.1` | **已合入 `main`**。五模块工程与 JVM 协议核心。 | `:core:link-protocol:test`、Node Noise 互通和 `npm test` 通过。 |
| **远程连接与账号** | `WP-1.2` | **实现完成，线上账号闭环待补**。Gateway 登录、双重验证、固定 Cloud service-grant、电脑发现、120 秒扫码配对、Keystore、Noise、WSS Relay、路径切换与未知写入保护已实现；真实隔离 Host/Relay 已验证扫码配对和只读会话读取。 | 专用测试账号验证 Cloud grant 发现、授权撤销和刷新；使用独立 Host 与 OPL App 内置 Host 补齐授权生命周期、直连/TURN 路径及断线恢复回读。 |
| **原生会话体验** | `WP-1.3` | **实现完成，交互覆盖持续补齐**。多 Harness 目录、线程分页/按需读取、审批和结构化问题、模型选择、附件、工作区浏览/下载分享、自适应布局已实现；手机/平板基础 UI instrumentation、远端多片上传、`If-Match` 分段下载及本机 DocumentsProvider/SAF instrumentation 通过。 | 继续覆盖真实 Host 能力矩阵、审批与结构化提问交互、工作区系统文件保存/分享，并验证旋转/窗口变化时会话、草稿与滚动状态连续。 |
| **远程伴侣资格** | `WP-1.4` | **候选已验证，公开灰度未发布**。本机 `baseRelease` 已由固定 JKS 签名并通过 APK 检查，在平板 API 35 AVD 安装启动；手机/平板基础 UI 和真实隔离 Host/Relay 流程通过。当前没有公开 APK 或 Release。 | 用专用账号完成线上发现，补齐设备/网络路径与状态恢复覆盖后，按用户明确的发布指令运行 `publish-beta.sh` 并回读 Release 附件。 |
| **本机节点合同** | `WP-2.0` | **已完成**。上游 Android 本机节点合同已合入 `one-person-lab-app`，并与远程伴侣能力解耦。 | 生产实现遵循合同的运行时清单信任、私有工作区、独立设备身份、局部失败降级和显式启用约束。 |
| **本机运行时产物** | `WP-2.1` | **ARM64 产物、manifest 与来源签名已生成并验签**。`opl-studio` canonical main `0cd0d361f4bf55ac1e61611936ece4357d6042df` 已交付 Studio 0.1.19 / Codex 0.172.0 运行时；manifest 记录实际镜像源码提交，SSHSIG 以固定 Ed25519 身份验证通过。rootfs 压缩包为 834,893,034 bytes，SHA-256 `13138f28e8e77f8488708da2fd42b9ca7e36206822e7c7315357c99cdacc22b3`。当前归档、manifest 和签名在构建机临时目录，尚未发布 runtime tag 或 Release。 | Android 端下载/导入实际产物，独立校验 pinned SSHSIG、manifest 字段和归档 SHA-256，并在安装前拒绝无效来源或不匹配产物。 |
| **本机节点与工作区** | `WP-2.2` | **工作区层通过 AVD，执行运行时待验**。私有工作区、严格 `DocumentsProvider` / SAF 与符号链接隔离已在 API 35 ARM64 AVD instrumentation 通过 4/4；Android 端尚未接入运行时产物验证、下载、安装和启动，本机 Codex 执行、生命周期和局部失败处理仍待验。 | 在合格 `localHost` 构建中完成签名 manifest 与归档校验、启动、停止、升级回滚、工作区读写、DNS、断网和进程清理检查；启动失败不影响远程电脑。 |
| **平板工作台** | `WP-2.3` | **待实现与验收**。宽屏内嵌 Studio WebView 和受控文件选择桥接单独交付。 | ARM64 平板 AVD 验证本机鉴权 WebView、SAF 文件选择、返回手势和主机切换状态隔离。 |
| **本机节点发布** | `WP-2.4` | **被资格门禁阻塞**。离线工作、保活、完整卸载和侧载灰度等完整门禁尚未开始验收。 | 只有运行时 manifest、Phase 0 Go 与本机节点 AVD 验收全部通过后，才可启用生产入口或发布 `localHost` 灰度。 |
| **手机扩展** | `WP-3.x` | **按需规划**。按上游扩展合同逐项加入请求级手机能力。 | 扩展默认关闭、逐请求显式选择、发送后清除，局部失败不阻塞远程会话主链路。 |

远程伴侣是当前主线。本机节点的 PRoot、ARM64 rootfs 和 WebView 不作为远程伴侣的启动或发布前置条件。

## Phase 0 本机运行时门禁

Phase 0 仍按 [`phase-0-poc-plan.md`](phase-0-poc-plan.md) 执行。当前已完成 PRoot 入口、最小 guest 命令、guest Node v26.13.1 和应用域及 guest HTTPS 可达性探针。Studio `/healthz` 与 `/api/link/bootstrap`、Codex 十轮真实联网与文件操作、`opld` 状态接口以及 15 分钟 Doze 恢复尚未验证。Studio 0.1.19 ARM64 产物与签名 manifest 已由 owner 构建和验签，但 Android 客户端还未消费该产物。不得将这些局部结果表述为完整 PRoot + Studio + Codex Go，或据此启用面向用户的本机节点。

AVD 结果只标注为 `emulator_qualified`，并且限定到实际执行的探针、构建和 API 版本。真机、HyperOS 后台策略、厂商内核兼容和真实蜂窝网络路径仍需各自的设备证据。

## 证据分级

| 证据等级 | 可以证明 | 仍需其他证据的事项 |
| --- | --- | --- |
| **`source_verified`** | 文档链接、JSON 合同字段、蓝图边界和仓库静态门禁有效。 | Android 编译、运行时行为和产品验收。 |
| **`jvm_protocol_verified`** | Wire 编解码、严格校验、Noise 握手与分片，以及覆盖到的状态逻辑正确。 | UI、Android Keystore、WebRTC 实际路径和 PRoot 客体运行。 |
| **`emulator_qualified`** | 指定 Android ARM64 AVD 上，明确执行的应用、构建和探针通过。当前 Phase 0 局部覆盖 API 35 PRoot 启动、最小 guest 命令、应用域与 guest Node v26.13.1 及 HTTPS 可达性、ELF 对齐。 | Android 内消费已验签 Studio 运行时、Studio/Codex 完整运行、`opld`、Doze 探针，以及厂商 ROM 和真机行为。 |
| **`beta_physical_device_readback`** | 指定实体机、系统版本和网络环境下，反馈记录所覆盖的端到端行为。 | 未覆盖的设备、系统版本及网络场景。 |

任何 Release、PR 或状态说明均须按证据覆盖范围表述，不将局部通过推及整条产品链路。
