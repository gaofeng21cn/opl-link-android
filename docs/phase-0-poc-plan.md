# Phase 0：ARM64 AVD 本机 Codex + OPL Studio PoC 执行手册

**目标**：在大重构收尾后第一时间启动，用 **2–3 天** 在 Apple Silicon Mac 的 ARM64 Android 15/16 AVD 上以最小代价验证物理底线，确定 Phase 2 本机节点（`PRoot` + 精简 ARM64 rootfs + `opl-studio` + `@openai/codex`）的 **Go / No-Go** 结论。

> 本阶段不编写完整产品 UI，只验证运行时、网络 DNS、进程稳定性与资源开销；所有验证结论按 [`testing-and-avd.md`](testing-and-avd.md) 标注为 `emulator_qualified`。

---

## 1. 精简 ARM64 Rootfs 构建清单

在 Mac（Docker buildx `linux/arm64`）上基于 `node:26-bookworm-slim` 构建最小验证 tarball，严禁打包任何桌面重依赖：

| 类别 | 精确组件清单 | 裁剪说明 |
| --- | --- | --- |
| **基础层** | Debian Bookworm slim (`linux/arm64`) + `ca-certificates` + `git` + `curl` | 体积最小且完全对齐 `opl-studio/Dockerfile` ABI |
| **Node 运行时** | Node.js 26 (`linux-arm64`) | 驱动 `opl-studio` headless 与 `opl` CLI |
| **Codex 执行器** | `@openai/codex`（精确锁定版本，`aarch64-unknown-linux-musl`） | 必须与当前 `one-person-lab-app` 冻结清单一致 |
| **Studio 核心** | `opl-studio` 剥离桌面重包：`src/host/`、`scripts/headless/`、`packages/`、`plugins/core/{opl-codex-native,opl-dsh-tool-mcp,opl-framework-bridge,opl-host-core,opl-web-routes,opl-studio-client}`、`dist/webui` | v2 已移除 Temporal 与 Playwright；继续**剔除**：`electron`、`@deepseek-ai/dsh-cua-*`、`@deepseek-ai/libreoffice-kit`、`@roamhq/wrtc`、`sherpa-onnx` 与大型媒体素材 |
| **Framework** | `opl-framework` v2（`>= 0.3.29`，仅 6 个纯 JS 生产依赖，无原生 `.node` 插件） | 提供 `opl` CLI 与本机 `opld` daemon，不拉取 Chromium / Python 全家桶 |

---

## 2. AVD 宿主拉起验证（最小 Kotlin Shell 或 `adb shell` 验证器）

1. **准备两套标准 AVD**：按 [`testing-and-avd.md`](testing-and-avd.md) 创建 `xiaomi-flagship-phone-api35` 与 `xiaomi-flagship-tablet-api35`（`arm64-v8a`）。
2. **模拟真实应用沙箱约束**：
   - rootfs 解包至应用私有目录 `filesDir/rootfs/`（绝不放 `/sdcard`）；
   - 通过应用 `nativeLibraryDir`（`jniLibs/arm64-v8a/libproot.so` + loader）在 `targetSdk = 35` 下拉起 PRoot 进程（验证高 `targetSdk` + `W^X` 是否阻断 `execve`，记录是否需要特殊装载器）。
3. **DNS 与环境注入**：
   - 将 AVD 当前 DNS 动态写入 rootfs `/etc/resolv.conf`；
   - 分别测试默认双栈解析与追加 `options no-aaaa` 的稳定性。

---

## 3. 必跑 4 项技术探针

| 探针编号 | 验证步骤 | 观测数据与采样方法 |
| --- | --- | --- |
| **Probe-1**<br>Studio Headless 启动 | 在 PRoot 内执行 `node scripts/headless/run.mjs`（绑定 `127.0.0.1` 随机端口），请求 `/healthz` 与 `/api/link/bootstrap` | 记录冷启动耗时（进程拉起到 `/healthz` 返回 `200 OK`）与首次解包后磁盘总占用 |
| **Probe-2**<br>Codex 10 轮实跑 | 通过 `opl-codex-native` 拉起 `codex app-server`（`:danger-full-access`），在 `filesDir/workspaces/poc` 执行 **10 轮连续真实对话**（包含 HTTPS 访问大模型 API、`git status`、写入并读取工作区文件） | 检查是否有 `EAI_AGAIN`、TLS 证书错误、`seccomp` 死循环、`getcwd()` 失败或编码乱码 |
| **Probe-3**<br>Framework v2 `opld` 连通与延迟 | 验证 `opl-framework-bridge` 在 PRoot 内自动拉起 `opld`、生成 `opld.session.json` 并通过本地 socket 调用 `app.state.get`（`profile: "fast"`）；检查 `filesDir/rootfs/...` 下 Unix domain socket 路径是否超 Linux 108 字节 `sun_path` 上限（必要时映射至短 `/tmp` 或显式 `OPL_STATE_DIR`） | 记录退出码、完整 JSON 有效性、socket 路径长度及单次延迟 |
| **Probe-4**<br>后台 15 分钟保活与水位 | 保持本机节点挂起并将 AVD 切至后台 + `adb shell dumpsys deviceidle force-idle` 模拟 Doze 15 分钟，恢复前台并再次执行 1 轮对话 | 记录 `adb shell dumpsys meminfo <pkg>` RSS 内存、`ps` 峰值子进程数（对比 Android 32 上限）与恢复耗时 |

---

## 4. Go / No-Go 量化门槛

| 指标项 | Go（通过门槛） | 触发降级或重评估条件 |
| --- | --- | --- |
| **冷启动耗时** | `< 10 秒`（理想 `< 8 秒`） | `> 15 秒` 须调查 Node/Studio 预热裁剪 |
| **空闲常驻内存 (RSS)** | `< 500 MiB`（对话峰值 `< 1.2 GiB`） | 空闲即超过 `700 MiB` 须进一步剥离 Studio 内存常驻插件 |
| **DNS / 内核致命错误** | `0` 次不可恢复 `EAI_AGAIN` / `seccomp` 崩溃 | 若高 `targetSdk=35` 下无法拉起 PRoot 子二进制，记录精确 `errno` / SELinux avc 日志并决策调整装载策略或变体边界 |
| **峰值子进程数** | `<= 16`（远低于 Android 32 上限，留足 50% 余量） | `>= 22` 须收紧 MCP/工具并发并关闭后台辅助进程 |
| **15 分钟后台存活与恢复** | 不崩溃，回前台可在 `5 秒` 内恢复对话或干净重启接管原 `threadId` | 出现历史文件损坏或端口死锁为 **No-Go 阻塞项** |

### PoC 验收回执格式

Phase 0 结束后在本地临时目录（勿提交敏感 Token）保存如下结构化 JSON 回执并在 PR 中汇总指标：

```json
{
  "schema": "opl_link_android_phase0_poc.v1",
  "qualification_scope": "emulator_qualified",
  "avd_profile": "xiaomi-flagship-phone-api35",
  "android_api": 35,
  "target_sdk": 35,
  "codex_version": "<exact-version>",
  "cold_start_ms": 0,
  "idle_rss_mb": 0,
  "peak_rss_mb": 0,
  "peak_child_processes": 0,
  "probe_results": {
    "studio_healthz": "pass",
    "codex_10_turn_io_https": "pass",
    "opld_app_state_fast": "pass",
    "doze_15m_recovery": "pass"
  },
  "verdict": "go"
}
```

---

## 2026-11-30 实测补充（部分 PoC，`emulator_qualified`）

在 `xiaomi-flagship-phone-api35` 的 Android 15 / API 35 ARM64 AVD
（`emulator-5558`）中，使用非调试 APK 的 `android.app.Instrumentation`，
从目标应用 `untrusted_app` 域启动 Termux PRoot 5.1.107.102。SELinux
保持 `Enforcing`，没有 root 或更改系统策略。

- `nativeLibraryDir/libproot.so --version` 在目标应用 UID 下运行成功。
- 最小 PRoot guest 曾在 `filesDir/rootfs` 下成功运行 Debian Bookworm ARM64
  `/usr/bin/true`。本次 Node 探针使用 Termux Android ARM64 Node 包和依赖，
  构造最小 guest rootfs，不包含 Debian 完整用户空间。
- PRoot、loader、`libtalloc` 和 `libandroid-shmem` 的 ELF `PT_LOAD` 均为
  `0x4000`（16 KiB）对齐。
- API 35、target SDK 35、arm64-v8a 和 `untrusted_app` 域均为运行时回读。
- Node.js v26.13.1 在应用域和 PRoot guest 内均通过版本检查，且从两处
  请求 `https://gateway.medopl.com/api/v1/auth/login` 均收到公网 HTTP 404，
  证明 TLS 和网络可达。

这组结果证明 API 35 AVD 中 PRoot、最小 guest rootfs 内的 Android ARM64
Node 与 HTTPS 探针通过。它不代表 Debian 用户空间上的 Node 兼容性。Studio
健康检查、Codex 十轮联网与文件操作、Framework
`opld` socket 和 Doze 15 分钟恢复尚未验证，Phase 0 Go/No-Go 尚未完成。
候选运行时的 SHA256 清单来自本机构建，未提供跨设备来源认证。HTTPS 提供
候选 tar 包与同源清单不能替代独立发布签名、可信来源或固定期望值；App
不得把未认证候选自动下载并执行。

本次分项探针结构化回执位于 `/tmp/opl-android-poc1130/receipt.json`，完整原始
输出位于 `/tmp/opl-android-poc1130/run-native-node-default-final.log`，均不含账号
凭据。该回执记录脚本退出码 `0` 和 guest Node/HTTPS 结果，不能代替 Phase 0
完整 Go 回执。
可用以下命令重跑 PRoot、guest Node 与 HTTPS 探针。官方 Termux 仓库较慢时，
可通过 `TERMUX_REPOSITORY` 指定镜像，下载内容仍逐包校验固定 SHA-256：

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
TERMUX_REPOSITORY=https://termux.librehat.com/apt/termux-main \
  scripts/phase0/run-native-node.sh emulator-5558
```

脚本对下载的测试依赖校验 SHA-256，构建并签署临时非调试探针 APK，
在指定 AVD 安装、执行后卸载。验收同时要求应用域与 guest Node 版本和
HTTPS 探针通过。脚本拒绝非模拟器串号、非 API 35、非 ARM64、SELinux
非 Enforcing 或已安装的同名探针。

## 2026-12-01 实际 Studio 运行时接入（局部 PoC，`emulator_qualified`）

Studio owner 在修正归档展开字节数后构建并签署 Studio 0.1.19 ARM64
运行时。Android `localHostDebug` 应用在 API 35 ARM64 AVD 中实际完成 manifest
固定公钥验签、归档长度与 SHA-256 校验、应用私有目录解包、active pointer
激活、PRoot 启动和 Studio `/healthz` 检查。归档 SHA-256 为
`2f88fe5313086984dcddfef7717de17d2c1e507f8a5e6d563247f2f73dee9fbe`，签名
manifest 声明 `rootfsBytes=2,589,962,240`。运行时由 APK 自带的 ARM64
PRoot 与 loader 启动，Studio 只监听 Android 私有回环端口。

真实 Studio `/api/link/bootstrap` 已经由 Android 本机 Host 授权链路回读，
返回 Codex Harness。Framework v2 `opld` 读取
`app.state.get(profile=fast)` 成功，探针约 75 ms。官方 Codex 0.172.0
app-server 的 `initialize` 与 `account/read` 返回成功；后者确认当前隔离
`CODEX_HOME` 尚无账号并要求 OpenAI 身份验证。没有配置测试账号，因此未执行
真实 Codex 回合，不能据此声称十轮联网或文件操作通过。

`LocalRuntimeArchiveSmokeTest` 已完成真实归档的五轮启动/停止、health、回环
端口释放、Host 授权与 bootstrap、`/first-run` WebView 同源资源渲染、前台通知
Stop 和子进程清理。导航仅允许活跃本机节点的受限 Studio 路由，CSP 按本次
认证 HTML 中动态 inline script 内容生成 SHA-256 白名单，`base-uri` 与
`connect-src` 限定在精确 loopback origin。第二个 API 35 ARM64 AVD 上的 15 分钟
强制 Doze 回归也通过：深度待机 900,001 ms，期间 app UID 下 PRoot、Studio、Node
和 Codex 子进程保持运行；恢复后 health、Link bootstrap 与 app-server
`initialize/account/read` 通过，测试收尾后进程归零、Foreground Service 退出。

以上均限定为 AVD 探针。Phase 0 Go 仍需已授权账号下的真实多轮对话、联网与
工作区文件操作，以及尚未完成的 DNS、断网和升级回滚覆盖。由于本机没有预配置
Codex 登录，本轮 `account/read` 的成功结果是无账号状态下要求 OpenAI
身份验证，没有伪造实际对话验收。
