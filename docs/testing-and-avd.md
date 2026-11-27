# 测试策略与 ARM64 AVD 验收规范

`opl-link-android` 在本地开发阶段**没有安卓真机**，所有本地端到端与 UI 验证均在 Apple Silicon Mac 的 **ARM64 Android 15/16 AVD（Android Virtual Device）** 上完成；厂商 ROM（小米 HyperOS 等）与真机硬件差异则通过 Phase 1 / Phase 2 的 **GitHub Releases 灰度反馈** 闭环验证。

---

## 1. 标准 AVD Device Profile（仿最新款小米手机与平板硬件规格）

在 Android Studio Device Manager / `avdmanager` 中建立以下两套常驻 ARM64（`arm64-v8a`）虚拟机配置，覆盖 Android 15（API 35）与 Android 16（API 36）系统镜像：

| Profile 名称 | 模拟硬件规格参考 | 屏幕与 DPI 参数 | 覆盖的 `WindowSizeClass` 与验收场景 |
| --- | --- | --- | --- |
| **`xiaomi-flagship-phone-api35`** | 最新款小米旗舰手机（6.36"–6.73" 级直屏/微曲屏，8–12 GB 内存） | `1200 x 2670 px`、`460 dpi`（约 `417 x 928 dp`） | 竖屏覆盖 **`Compact (<600dp)`**；横屏旋转覆盖宽度变化；测试软键盘 `imePadding()`、底部审批 Sheet、挖孔/手势导航栏安全区、1.5x/2.0x 大字体与深浅色 |
| **`xiaomi-flagship-tablet-api35`** | 最新款小米旗舰平板（11.2"–12.4" 级 3:2 生产力大屏，8–12 GB 内存） | `3200 x 2136 px`、`345 dpi`（约 `1484 x 990 dp` 横屏 / `990 x 1484 dp` 竖屏） | 横屏与竖屏覆盖 **`Expanded (>=840dp)`**；开启系统分屏（1/2 与 1/3 窗口）同步覆盖 **`Medium (600–840dp)`** 与 `Compact`；验证三栏/双栏切换状态连续性与 Phase 2 平板内置 Studio WebView |

---

## 2. 测试分层与运行命令

1. **第一层：仓库合同与文档门禁（任意宿主，CI 必跑）**
   - 命令：`npm test`
   - 覆盖：全部 JSON 语法与 `contracts/android-blueprint.json` 关键不变量、所有 Markdown 相对路径链接、必需夹具与图标资产存在性。
2. **第二层：协议与加密核心 JVM 单测（无 Android 运行时依赖，秒级）**
   - 目标命令（Phase 1 落位后）：`./gradlew :core:link-protocol:test`
   - 覆盖：严格 JSON 解码（拒绝重复键、非法 UTF-8、超深嵌套）、`RTCH` 12 字节与 `DSHF` 17 字节分片/乱序/超时边界、[`fixtures/protocol/noise-ik.json`](../fixtures/protocol/noise-ik.json) 确定性向量、通过 [`fixtures/protocol/node-noise-peer.mjs`](../fixtures/protocol/node-noise-peer.mjs) 与 `@lukeburns/clatterjs@1.0.0` 执行双向 Noise 握手与加解密互通、canonical 投影去重。
3. **第三层：真机/Studio 联调测试（可控环境，显式开启）**
   - 仿照 `opl-link` 的 `RemoteLiveTests` 约定：在本地启动真实 `opl-studio` 与托管 `opl-link/service`，验证同账号发现、120s 扫码配对、Noise 内 claim、`1 MiB` 多段上传/检视/删除、`If-Match` 512 KiB 下载、SSE ready、断线重连恢复与授权撤销（不自动发送消费性模型 turn）。
4. **第四层：ARM64 AVD UI 与运行时门禁（`emulator_qualified`）**
   - 在上述 `xiaomi-flagship-phone-api35` 与 `xiaomi-flagship-tablet-api35` 上执行 Instrumentation / Compose UI Tests：
     - 浅色 / 深色主题与 `1.5x` / `2.0x` 字体缩放截图核验；
     - 横竖屏旋转、平板分屏缩放时 `HostSession`、草稿、`threadId`、未确认横幅零丢失；
     - `adb shell cmd connectivity airplane-mode` 切网与断网恢复验证未知 mutation 不重播；
     - `readelf -l` / `zipalign` 校验所有打包 `.so` 满足 16KB 对齐要求；
     - Phase 2：执行 `DocumentsProvider` 读写、SAF 导入导出、平板 WebView 桥接与 `LocalHostRuntimeAdapter` 一键卸载清理验证。

---

## 3. 模拟器（AVD）与灰度真机边界声明

| 验证项 | 本地 ARM64 AVD 能否覆盖 | 真实应对策略 |
| --- | --- | --- |
| 三态 UI 布局、安全区、软键盘、分屏/旋转状态延续 | **完全覆盖** | 本地 AVD 必须 100% 通过并人工审看关键截图 |
| Gateway / Relay WSS / TURN 中继 / Noise_IK / Studio 协议闭环 | **完全覆盖** | AVD 内使用宿主机与公网 `link.medopl.com` 实测 |
| `targetSdk=35` 沙箱权限、16KB 页对齐、`DocumentsProvider` / SAF | **完全覆盖** | 本地 AVD + APK 二进制检查直接拦截 |
| 标准 Linux ARM64 PRoot + Node + Codex 基本功能与内存水位 | **可代表 AOSP 内核** | Phase 0 在 API 35/36 AVD 跑通并留存 PoC receipt |
| **小米 HyperOS 神隐模式杀后台 / 厂商自启动白名单策略** | **不可覆盖**（AVD 跑 AOSP） | 严禁宣称通过；通过 GitHub Releases 灰度收集真机报告 |
| **华为鸿蒙内核 / 特定厂商魔改内核 `proot`/`seccomp` 兼容性** | **不可覆盖** | PRoot 探测失败时自动降级关闭本机节点，收集灰度报错建兼容清单 |
| **真实 4G/5G 蜂窝双栈 NAT 下的 P2P 直连打洞成功率** | **仅限 Wi-Fi/虚拟网段** | 依赖灰度期连接诊断页面上报的无敏感字节路径统计 |
