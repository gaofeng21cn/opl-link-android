# OPL Link Android 架构蓝图

本文档定义 `opl-link-android` 的模块边界、跨端协议、凭据与会话生命周期。Android 统一以 OPL Link 作为产品入口，基础形态是通用多 Harness 远程伴侣，电脑端可使用独立 OPL Link Host 或 OPL App 内置 Host。显式启用的 Android 本机节点作为同一设备列表中的独立 Host，仍需单独通过上游合同和 AVD 运行时资格；平板 Studio 是该本机节点的可选工作台入口。

跨端机器合同权威位于 `one-person-lab-app`：[`app-remote-companion.json`](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion.json)、[`app-remote-companion-wire.json`](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-wire.json)、[`app-remote-companion-internet.json`](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-internet.json) 与 [`app-remote-companion-extensions.json`](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-extensions.json)。本地蓝图清单见 [`contracts/android-blueprint.json`](../contracts/android-blueprint.json)。

---

## 1. Gradle 多模块工程蓝图

工程采用 Kotlin + Gradle Kotlin DSL（`settings.gradle.kts`），严格隔离纯协议逻辑、平台传输层、可选本机容器宿主与自适应 Compose UI：

```mermaid
flowchart TB
    App["app (base / localHost flavors, AndroidManifest, DI, MainActivity)"]
    UI["feature:companion-ui (Compose + M3 Adaptive, Markdown, QR, Tablet WebView)"]
    Transport["core:link-transport (WSS, WebRTC DataChannel, Noise_IK, Keystore, Gateway)"]
    LocalRuntime["core:local-runtime (optional localHost qualification: runtime adapter, DNS, FGS, DocumentsProvider)"]
    Protocol["core:link-protocol (Pure Kotlin JVM: Wire v2, Strict JSON, RTCH/DSHF, Projections)"]

    App --> UI
    App --> Transport
    App -.->|"仅 localHost flavor 编译接入"| LocalRuntime
    UI --> Protocol
    UI --> Transport
    Transport --> Protocol
    LocalRuntime --> Protocol
```

### 模块边界硬规则

| Gradle 模块 | 允许依赖 | 严禁依赖与职责边界 |
| --- | --- | --- |
| **`:core:link-protocol`** | 纯 Kotlin 标准库、加密原语抽象/纯 JVM 单元测试库 | **禁止导入任何 `android.*` 类**；保证所有 wire 解析、分片、Noise 状态机校验与 canonical 投影在本地 JVM 与 Linux CI 秒级跑通，并直接对接 [`fixtures/protocol/noise-ik.json`](../fixtures/protocol/noise-ik.json) |
| **`:core:link-transport`** | `:core:link-protocol`、Android Keystore、`ConnectivityManager`、WSS、WebRTC DataChannel | 持有 `HostSession` 状态机、epoch 隔离、Noise 通道、ICE/TURN 调度、分段上传/下载与 Gateway HTTP 客户端；禁止包含 UI 组件 |
| **`:core:local-runtime`** | `:core:link-protocol`、Android Service / SAF / `DocumentsProvider` / `libproot.so` | **仅接入 `localHost` flavor，绝不进入 `base` 商店合规构建**；封装 `LocalHostRuntimeAdapter`，绝不包含第二套对话模型或历史数据库 |
| **`:feature:companion-ui`** | `:core:link-protocol`、`:core:link-transport`（只读抽象状态接口）、Jetpack Compose + M3 Adaptive | 持有 ViewModel、三态窗口自适应布局、Markdown 渲染、审批/问题面板、文件卡片、诊断页与平板受限 WebView 桥 |
| **`:app`** | 全部目标模块（按 `base` / `localHost` flavor 组装） | 提供 `Application`、`MainActivity`（`enableEdgeToEdge`）、依赖注入根与 BuildConfig 标志 |

### 构建规格与变体

- `minSdk = 29`（Android 10+）、`compileSdk = 35`、`targetSdk = 35`
- 主 ABI：`arm64-v8a`（所有打包 `.so` 必须通过 **16KB 内存页对齐**校验）
- Product Flavors（`distribution` 维度）：
  - `base`：Phase 1 首发，不含 `libproot.so` 与动态二进制下载器，满足 Google Play 与主流商店合规基线；
  - `localHost`：可选侧载资格轨道，只有本机节点合同、可信运行时 manifest、Phase 0 Go 与 AVD 资格均通过后才允许启用；当前存在该构建变体不代表本机执行器已验收。

---

## 2. 跨端协议与安全传输规范（与 iOS `LinkCore` 严格对等）

### 2.1 服务端点与认证隔离

- 固定默认服务原点（Release 不可由前端配置修改，且拒绝全部 HTTP 重定向）：
  - OPL Gateway：`https://gateway.medopl.com`
  - OPL Link Relay：`https://link.medopl.com`（控制信道 `WSS /ws/v1/connect`，带 `X-OPL-Account` 路由提示头）
- 账号发现换证仅允许额外的固定请求 `POST https://cloud.medopl.com/api/v2/client/service-grant`。它只把 Gateway access token 换为 `link_relay` 的 `device:enroll` grant；Android 只将 grant 交给 Relay。Cloud 不开放其他客户端业务路由或重定向。
- Debug loopback 例外：仅允许显式开关打开 `http://127.0.0.1:<port>` 用于本地/AVD 联调与 Phase 2 本机节点，**绝不放行普通局域网明文 HTTP**。

**Relay & 账号发现路由（`opl_link_internet.v1`）**：
- `GET /api/v1/link/account/hosts`（Relay service grant）-> `{ accountScope, items: [{ deviceId, name, identityKey, online, lastSeenAt }] }`
- `POST /api/v1/link/account/enroll`（Relay service grant，body：`{ hostDeviceId, device }`）-> `{ serverUrl, accountScope, hostDeviceId, ...credentials }`
- `POST /api/v1/link/enroll`（备用扫码，`X-OPL-Account` header，body：`enrollmentToken + device`）
- `POST /api/v1/auth/refresh`（`X-OPL-Account` header）
- `DELETE /api/v1/link/account/session/:clientId`（账号退出时停用授权并作废传输凭据）
- `DELETE /api/v1/link/devices/:id`（撤销客户端授权）
- `GET /api/v1/me`、`GET /api/v1/devices`、`GET /api/v1/devices/:id`、`GET /api/v1/devices/:id/presence`
- `GET /api/v1/turn/credentials?connection_id=<id>`（获取短期 TURN 凭据，绝不持久化或打印日志）

### 2.2 加密隧道内的 Loopback 业务路由（`opl_link_studio_wire.v2`）

所有加密业务请求经 `DSH Remote v1` loopback 隧道发往虚拟目标 `http://127.0.0.1:43177`（严格校验路径前缀 `/api/link/`，禁止通用端口代理）：

- 客户端业务路由：
  - `POST /api/link/account/claim`（`{ deviceName }`，校验 pinned Noise peer 与精确主机授权）
  - `POST /api/link/claim`（扫码单次 code 兑换 `{ code, deviceName }` -> `{ schema, token, expiresAt, device, host }`）
  - `GET /api/link/bootstrap`、`POST /api/link/invoke`、`GET /api/link/events`（SSE）、`POST /api/link/disconnect`
  - `POST /api/link/uploads`、`PUT /api/link/uploads/:id`、`GET /api/link/uploads/:id`、`DELETE /api/link/uploads/:id`
  - `GET /api/link/download`（带 `threadId, relativePath, offset, length` 分段下载，首片后必带 `If-Match`，文件变更返回 `412` 并删 `.part`）
- **`POST /api/link/invoke` 严格方法闭集白名单**：
  1. `listThreads`
  2. `readThread`
  3. `startTurn`
  4. `steerTurn`
  5. `interruptTurn`
  6. `listPendingServerRequests`
  7. `respondToServerRequest`
  8. `readCodexModels`
  9. `listThreadWorkspace`
  10. `readThreadWorkspaceFile`
  11. `readThreadWorkspaceGit`
  12. `renameThread`
  13. `setArchived`
  14. `readThreadItem`（按需读取指定 Harness 的单个过程项）
- `/bootstrap.harnesses` 是独立 Host 的在线能力权威。线程目录和操作均按 `hostDeviceId + harnessId + canonicalThreadId` 路由，不能仅按 `threadId` 全局合并。显示和提交操作必须遵循 Harness 的 `capabilities`、`online`、`mode` 及线程 `readOnly` 属性。Antigravity Desktop 只读，获准时由独立 Antigravity CLI 接力开启新会话。旧 Studio Host 可回退到顶层能力声明。
- 移动性能增量兼容项：按需启用 `readThreadSlim`、`readThreadWindow` 与 `gzipResponse` 能力；读取最近窗口、分页读取旧轮次、按 revision 条件刷新，用户点开截断过程项时调用 `readThreadItem` 读取完整项目。Keystore 加密的只读缓存以 `serverOrigin | accountScope | hostDeviceId | harnessId | canonicalThreadId` 隔离；服务端实时快照仍是写入、审批和未确认操作的唯一权威。

### 2.3 自动选路、分片与严格解码指标（数值不得漂移）

| 机制 | 精确协议约束 |
| --- | --- |
| **选路瀑布流** | 1) Direct（`STUN + host` 候选，直连超时 `6–12s`，无 STUN/TURN 限 `4s`）-> 2) `TURN-only`（仅服务下发 TURN 能力时启用）-> 3) `WSS Relay-only`。**每次降级或切路必须关闭旧连接，重建全新 `connectionId`、`Noise` 握手与 `epoch`** |
| **WebRTC DataChannel** | 仅创建可靠有序的 `dsh` DataChannel，**禁止创建音视频轨道或申请麦克风/摄像头权限**（扫码相机权限单独隔离）。`RTCH` 封装：`12-byte` header、`8 KiB` chunk、`4 MiB` 最大消息 / `8` 并行重组 / `30s` 超时、发送积压保护与 `15s` 发送超时 |
| **Noise_IK 通道** | `Noise_IK_25519_ChaChaPoly_SHA256`；Prologue 严格遵循 DSH Remote v1 绑定 `connectionId`、`hostDeviceId`、`clientDeviceId`（见 [`fixtures/protocol/noise-ik.json`](../fixtures/protocol/noise-ik.json)）；`65,535 B` 帧上限；`DSHF` 分片 `17-byte` header、`48 KiB`（`49,152 B`）chunk、`4 MiB`（`4,194,304 B`）上限 / `8` 并行 / `30s`；单连接发送严格串行，失败立即关闭绝不复用 nonce |
| **控制 WSS 保活** | DataChannel 期间保持控制 WSS 在线；超过 `75s` 无控制帧或连接关闭立即销毁当前会话并按新 epoch 重连 |
| **严格 JSON 解析** | 解码前拒绝重复 JSON key、非法 UTF-8、超深嵌套、非规范 Base64 / Base64URL；Relay counter 必须严格递增为安全整数 |
| **附件上传与下载** | 每条消息最多 `5` 个附件，单个最大 `10 MiB`；上传 receipt 按设备与 thread/workspace 精确绑定，thread 与 `cwd` scope 二选一；校验 `uploading` 与最终 `complete` 状态、偏移及尺寸；托管路径单次追加 `128 KiB`（`131,072 B`），序列化 JSON 不额外转义 `/`，整体编码请求不超过 `256 KiB`（`262,144 B`）以适应 30s RPC 预算；直接 HTTP 单片 `512 KiB`（`524,288 B`）；下载最大 `256 MiB`（`268,435,456 B`），单块 `512 KiB` |
| **SSE 与事件同步** | `15s` 心跳、`20s` 读空闲、`64 MiB`（`67,108,864 B`）流上限后重开；新连接收到 `host/ready` 并回读目录/当前线程/待处理请求前禁止写入；无游标文本增量以 `350 ms` 合并触发 canonical 重读，绝不直接向恢复快照追加 delta |
| **路径证据统计** | 仅从实际成功的 `selected/nominated ICE candidate pair`（host/private -> `lan`，公网直连 -> `p2p`，含 relay 候选 -> `turn`）或确认的 `relay` 帧累计加密业务字节数；日志绝不输出 IP、SDP、candidate ID 或凭据 |

---

## 3. Android 凭据、网络与状态恢复设计

1. **Android Keystore 加密存储**：
   - 使用 Android Keystore（硬件强支持优先）保护本地加密偏好或数据库密钥；
   - 凭据上下文按 `serverOrigin | accountScope | hostDeviceId` 严格隔离保存（设备 X25519 私钥/ID、Relay token、固定主机公钥 `hostIdentityKey`、本机业务 bearer）；
   - 凭证刷新必须先原子落盘成功后才切换使用；仅在用户明确重配且服务端返回 `DEVICE_REVOKED` 时更换传输身份；自动重连绝不静默替换已固定的主机公钥。
2. **网络切换与前后台恢复**：
   - 注册 `ConnectivityManager.NetworkCallback` 监听前台路由变化，网络迁移时销毁旧 `HostSession` 连接周期并触发新 `epoch` 重建；
   - 退到后台或被系统杀进程后，未确认的写入（含 `requestId`、目标 `hostDeviceId`、`threadId`、动作摘要）保存在受保护本地存储中；回到前台连接恢复后强制提示用户核对 canonical owner 状态后再解除横幅。

---

## 4. 可选 Android 本机节点架构（`:core:local-runtime`）

Android 本机节点合同由 `one-person-lab-app` 持有。本机节点默认关闭，生产启用仍要求可信分发的 `opl_studio_android_runtime.v1` manifest、匹配的产物 SHA-256、完整 Phase 0 Go 回执，以及合格的 `localHost` 构建。Studio owner 已构建 ARM64 Studio 0.1.19 运行时并以合同 pinned Ed25519 SSHSIG 身份验签。`:core:local-runtime` 的固定公钥验签、manifest/归档摘要、tar/gzip 路径及 symlink/PAX 校验均已实现，JVM 单测已扫描真实归档；API 35 ARM64 instrumentation 已覆盖有效签名接受和篡改拒绝。`RuntimeInstallStore`、`RuntimeImportActivity` 与 `AndroidLocalRuntimeManager` 接通了 SAF 导入、应用私有目录安装、启动、health、停止和卸载。2026-12-01，Android 应用已在 API 35 ARM64 AVD 导入并启动真实签名归档，Studio health、`/api/link/bootstrap`、Framework `app.state.get(profile=fast)` 和 Codex app-server 初始化通过。未登录 `account/read` 正确报告需 OpenAI 身份验证；真实 Codex 登录回合、DNS 变化、断网恢复和升级回滚仍待验证。真实归档启停、受限 `/first-run` WebView、通知 Stop、进程清理和 15 分钟 Doze 恢复已通过 AVD 验收。`:DocumentsProvider` 私有工作区、SAF 和符号链接隔离已有 API 35 AVD 覆盖。AVD 证据限定为 `emulator_qualified`，Phase 0 尚无 Go 结论。

```mermaid
flowchart LR
    UI["Compose UI / Tablet WebView"]
    Manager["LocalHostManager (lifecycle, health, disk quota)"]
    Adapter["LocalHostRuntimeAdapter (interface)"]
    PRoot["Candidate PRootRuntimeAdapter (trusted ARM64 runtime payload)"]
    FGS["LocalHostForegroundService (onTimeout + child monitor)"]
    DNS["LinkProperties DNS -> /etc/resolv.conf"]
    Studio["opl-studio headless (127.0.0.1 + per-boot token)"]
    Codex["@openai/codex app-server + opl-framework"]
    DocProvider["OplWorkspaceDocumentsProvider (filesDir <-> SAF)"]

    UI <-->|"Loopback /api/link + token"| Studio
    UI --> Manager
    Manager --> Adapter
    Adapter --> PRoot
    Manager --> FGS
    Manager --> DNS
    PRoot --> Studio
    Studio <--> Codex
    DocProvider <-->|"filesDir/workspaces"| Codex
```

### 核心设计要点

1. **`LocalHostRuntimeAdapter` 抽象边界**：
   - 定义 `install(manifest)`、`verify()`、`start(config)`、`stop()`、`health()`、`uninstall()` 标准接口；
   - PRoot 是当前已接入并在 API 35 AVD 上启动签名 Studio 归档的本机运行时路径，尚未获准为生产默认实现。Studio health、Link bootstrap、Framework 状态读取、Codex app-server 初始化和 15 分钟 Doze 恢复已通过；Phase 0 Go 仍取决于登录后的真实 Codex 对话、联网与文件操作，以及 DNS 变化、断网恢复和升级回滚验证。
2. **回环安全隔离**：
   - 本机 `opl-studio` headless 必须绑定 `127.0.0.1:<ephemeral-or-guarded-port>`（严禁监听 `0.0.0.0`）；
   - 每次拉起由客户端生成一次性 CSPRNG token 注入环境，仅允许同一 App 进程内的 `LocalHostClient` 与受控平板 WebView 携带访问，避免手机同机其他 App 越权调用本地 Codex。
3. **DNS 与进程治理**：
   - `LinkProperties` 监听实时将当前系统 DNS 写入 rootfs 内 `/etc/resolv.conf`，并在配置开关开启时写入 `options no-aaaa` 规避双栈 Wi-Fi `EAI_AGAIN`；
   - `LocalHostForegroundService` 仅在本机节点处于运行或有活跃 turn 时持有前台通知，严格实现 `onTimeout()`（`Service.stopSelf()`）防止 Android 15+ 6 小时配额强杀崩溃；实时监测派生子进程水位，靠近 Android 32 子进程上限时主动限流并提醒。
4. **POSIX 工作区与外部互通**：
   - 工作区根目录放在 `context.filesDir/workspaces/<workspace-id>`，保证 `chmod +x`、软链接、文件锁与 `git`/`codex` 性能；
   - 实现 `OplWorkspaceDocumentsProvider`（`android.content.action.DOCUMENTS_PROVIDER`），并配套界面级 SAF 文件/文件夹导入与交付成果导出功能。
