# OPL Link Android 产品体验

`OPL Link Android` 是 One Person Lab App 的原生 Android 客户端，定位为 **「原生远程伴侣 + 可选本机 `OPL Studio / Codex` 节点 + 平板便携工作台」**。基础形态让用户离开电脑后在手机或平板上延续既有的电脑 Codex 对话；当需要离线或在移动端独立执行轻量任务时，可按需开启本机节点运行真实的 Codex 运行时。

## 1. 核心定位与多端统一心智

- **Phase 1 主功能（纯远程伴侣）**：登录与电脑相同的 OPL Gateway 账号（`gateway.medopl.com` 认证），自动发现开启了手机访问的在线电脑，并为在线电脑分别建立连接。用户在「全部电脑」聚合查看各电脑的项目、会话与待处理请求，或筛选单台电脑；继续对话时请求始终发往所属电脑的 canonical `threadId`，手机不建立第二套历史权威，也不保存模型凭据。
- **备用扫码配对**：保留桌面生成 120 秒有效一次性二维码/链接（`opllink://pair?...`）、手机扫码并核对电脑公钥指纹后连接的备用入口。
- **Phase 2 扩展（可选「本机节点」）**：用户显式开启并下载本机运行时后，设备列表里会多出一台名为 **「本机（Android 本地运行）」** 的节点，与 Mac / Windows / Linux / Docker 电脑平级并列：
  - 本机节点拥有独立的 `hostDeviceId`、独立的本机 `CODEX_HOME` 与受控工作区目录，**绝不与任何远端电脑的对话历史静默合并或互相污染**；
  - 本机节点定位为移动独立 Codex 引擎（问答、代码与文档编辑、轻量 CLI/Git/Skill、离线草稿与本地文件交付），明确不承诺桌面重型领域管线（如 `med-autocast` 视频渲染、Playwright 浏览器自动化、桌面 CUA 操控或重型 LaTeX/Quarto 编译）；
  - 当本地 PRoot 运行时不可用或初始化异常时，仅局部禁用或提示「本机节点」状态，**绝不影响远程连接主链路**。
- **平板完整 Studio 工作台（Phase 2）**：在宽度 `>= 840dp` 的安卓平板上，用户可在原生对话界面点击「打开完整工作台」，通过内置受限 WebView 进入本机 `opl-studio` React 完整界面，完成插件查看、设置调整与高级工作区浏览。

## 2. 对话、审批与文件交付闭环

- **目录与项目分组**：按桌面 canonical 项目标识分组展示会话；显式临时工作区与托管 scratch 目录统一归入「临时对话」。按 `canonical_thread_id` 去重保留最新 owner 快照，同名不同 ID 的对话分别保留；置顶与未发送草稿仅为设备本地元数据。
- **对话交互**：正文优先，命令、工具调用与推理过程默认折叠；流式输出自动追随但允许手动翻阅保留位置并提供「回到最新」入口；支持发送文字及最多 5 个（单个 `<= 10 MiB`）图片/文件附件、轮次运行中插话（`steer`）以及中断停止（`interrupt`）；重命名与归档直写 canonical owner。
- **底部审批与结构化问题**：审批面板清楚展示动作原因、对象、作用域及完整文件 diff 后才允许单次同意；支持结构化单选/多选/自由文本问题逐题填写与显式提交；大字体下操作按钮纵向排列，不可支持的高权限动作引导回电脑处理（手机仍可拒绝）。
- **工作区文件与本机存储互通**：
  - 区分对话引用与本轮交付成果，点击从精确 thread 工作区以 512 KiB 分段校验下载（`ETag`/`If-Match`），支持 Markdown 原生渲染（<= 2 MiB）、系统预览及系统 Share Sheet 分享；
  - Phase 2 本机工作区存放在应用私有高速 POSIX 目录（`context.filesDir`），通过 **`DocumentsProvider`** 让系统「文件」App 与第三方编辑器安全浏览编辑，并在会话与工作区面板提供 **SAF 导入/导出**。

## 3. 断网恢复、后台边界与可选手机扩展

- **无离线写队列与不重播原则**：断网时保留当前画面与本地草稿并禁用所有写入动作；切网或重连后先重新建立连接与 SSE，再回读目录、当前对话和待处理请求。`startTurn` / `steerTurn` / `interruptTurn` / `respondToServerRequest` 结果未知时显示独立不确定横幅，直到从 owner 读回确认后才可解除，**严禁自动重发**。
- **后台推送边界**：Phase 1 无 FCM 推送承诺，应用在后台挂起后不保证实时弹窗进度，回到前台后自动重连并同步最新 canonical 状态。Phase 2 仅在本机节点执行活跃轮次时按需启用受控 Foreground Service。
- **Phase 3 可选手机扩展**：严格遵循 [`app-remote-companion-extensions.json`](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-extensions.json)，日历、提醒、位置、选图、系统分享输入与可选通知/无障碍上下文均**默认关闭、仅当前请求显式选择、发送成功立即清除**，不向普通对话全局注册工具。

## 4. 验证与分发口径

- 本地开发与自动化门禁在 **Apple Silicon Mac ARM64 Android 15/16 AVD**（按最新款小米旗舰手机与小米平板规格配置）执行，本地结论记为 `emulator_qualified`；
- Phase 1 纯远程伴侣通过本仓 **GitHub Releases APK 灰度**首发，借助用户反馈与 [设备测试模板](../.github/ISSUE_TEMPLATE/beta-device-report.md) 逐步收集 HyperOS 等厂商 ROM 的真机行为与网络穿透证据。
