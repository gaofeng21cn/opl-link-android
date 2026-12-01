# OPL Link Android 产品体验

OPL Link Android 面向手机、折叠屏和平板。电脑可以运行独立 OPL Link Host，也可以使用 OPL App 内置的 Studio 宿主。独立 Host 将 Codex、Antigravity CLI、Antigravity Desktop 和 OPL DSH 的对话分别路由回原执行器。Android 本机 Codex 节点与平板 Studio 工作台是独立验收的可选目标。[通用宿主产品设计](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/docs/product/opl-link-universal-host.md)

## 1. 核心定位与多端统一心智

- **远程伴侣主功能**：使用 OPL Gateway 账号发现已登记的在线电脑，并为每台电脑分别建立连接。发现时，Android 通过唯一固定 OPL Cloud `POST /api/v2/client/service-grant` 端点换取 Relay 专用 grant，之后只向 Relay 出示该 grant。用户在「全部电脑」中聚合查看各电脑的项目、会话与待处理请求，或筛选单台电脑；请求始终发送给所属电脑和 Harness 的 canonical 会话。手机不创建第二套历史权威或保存模型凭据。
- **多 Harness 目录**：按电脑、项目与 Harness 浏览。线程、草稿、缓存和待处理请求按账号、主机与 Harness 隔离。根据 `bootstrap.harnesses`、能力列表、在线状态及线程的 `readOnly` 显示操作。Antigravity Desktop 可监看，可显式接力到可写的 CLI；旧版 Studio 使用其顶层能力。
- **移动加载**：与支持该增量功能的 Host 协商后，先读取最近轮次，向上翻页，按 revision 回读，点开截断过程项才读取全文，并协商 gzip 压缩。旧版 Studio Host 继续使用原有目录与线程读取能力。加密读穿缓存按 `accountScope | hostDeviceId | harnessId | canonicalThreadId` 隔离，并在解除配对、账号退出时清理。
- **备用扫码配对**：保留桌面生成 120 秒有效一次性二维码/链接（`opllink://pair?...`）、手机扫码并核对电脑公钥指纹后连接的备用入口。
- **可选 Android 本机 Codex 节点与平板工作台**：上游 Android 本机节点合同已生效。真实签名 Studio 0.1.19 ARM64 归档已由 Android 应用在 API 35 AVD 完成导入、验签、安装、启动和 health；Link bootstrap、Framework `app.state.get(profile=fast)`、Codex app-server 初始化、鉴权 `/first-run` WebView 渲染、通知停止、进程清理和 15 分钟 Doze 恢复均通过。未登录的 `account/read` 正确要求 OpenAI 身份验证，真实对话仍需在 Studio `/first-run` 登录。Phase 0 尚无 Go 结论，生产启用仍要求可信 manifest、匹配的 SHA-256、完整 Phase 0 Go 回执，以及合格的 `localHost` 构建。该节点使用独立的 `hostDeviceId`、`CODEX_HOME`、历史和权限，本机运行时也不作为远程伴侣交付前置条件。

## 2. 对话、审批与文件交付闭环

- **目录与项目分组**：按电脑、Harness 与桌面 canonical 项目标识分组展示会话；显式临时工作区与托管 scratch 目录统一归入「临时对话」。仅对相同 owner（电脑、Harness）下相同的 `canonical_thread_id` 去重，保留最新快照；不同 Harness 的同 ID 会话仍分开。置顶与未发送草稿仅为设备本地元数据。
- **对话交互**：正文优先，命令、工具调用与推理过程默认折叠；流式输出自动追随但允许手动翻阅保留位置并提供「回到最新」入口；支持发送文字及最多 5 个（单个 `<= 10 MiB`）图片/文件附件、轮次运行中插话（`steer`）以及中断停止（`interrupt`）；重命名与归档直写 canonical owner。
- **底部审批与结构化问题**：审批面板清楚展示动作原因、对象、作用域及完整文件 diff 后才允许单次同意；支持结构化单选/多选/自由文本问题逐题填写与显式提交；大字体下操作按钮纵向排列，不可支持的高权限动作引导回电脑处理（手机仍可拒绝）。每个操作必须符合所选 Harness 的 `capabilities`、`online` 与 `readOnly` 声明；只读的 Antigravity Desktop 不能提交写操作。
- **工作区文件与本机存储互通**：
  - 区分对话引用与本轮交付成果，点击从精确 thread 工作区以 512 KiB 分段校验下载（`ETag`/`If-Match`），支持 Markdown 原生渲染（<= 2 MiB）、系统预览及系统 Share Sheet 分享；
  - Phase 2 本机工作区存放在应用私有高速 POSIX 目录（`context.filesDir`），通过 **`DocumentsProvider`** 让系统「文件」App 与第三方编辑器安全浏览编辑，并在会话与工作区面板提供 **SAF 导入/导出**。

## 3. 断网恢复、后台边界与可选手机扩展

- **无离线写队列与不重播原则**：断网时保留当前画面与本地草稿并禁用所有写入动作；切网或重连后先重新建立连接与 SSE，再回读目录、当前对话和待处理请求。`startTurn` / `steerTurn` / `interruptTurn` / `respondToServerRequest` 结果未知时显示独立不确定横幅，直到从 owner 读回确认后才可解除，**严禁自动重发**。
- **后台推送边界**：Phase 1 无 FCM 推送承诺，应用在后台挂起后不保证实时弹窗进度，回到前台后自动重连并同步最新 canonical 状态。Phase 2 仅在本机节点执行活跃轮次时按需启用受控 Foreground Service。
- **Phase 3 可选手机扩展**：严格遵循 [`app-remote-companion-extensions.json`](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-extensions.json)，日历、提醒、位置、选图、系统分享输入与可选通知/无障碍上下文均**默认关闭、仅当前请求显式选择、发送成功立即清除**，不向普通对话全局注册工具。

## 4. 验证与分发口径

- 本地开发与自动化门禁在 **Apple Silicon Mac ARM64 Android 15/16 AVD**（按最新款小米旗舰手机与小米平板规格配置）执行，本地结论记为 `emulator_qualified`；
- 远程伴侣完成账号发现或扫码、Host/Harness 选择、适配其能力的对话路由、Android 手机和平板 AVD 验收后，才进入 **GitHub Releases APK 灰度**。其后借助用户反馈与 [设备测试模板](../.github/ISSUE_TEMPLATE/beta-device-report.md) 收集厂商 ROM 行为与真实网络穿透证据。
