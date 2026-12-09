# OPL Link Android 设计规范

OPL Link 的 iOS、Web 与 Android 客户端共用相同的移动体验方向：低饱和中性冷灰底色、清晰高对比正文、轻量折叠的过程与文件卡、蓝色仅承担交互操作与选中态。Android 端采用 **Kotlin + Jetpack Compose + Material 3 Adaptive** 原生组件。宽屏平板上的本机 Studio WebView 属于单独验收的可选 Android 运行时范围。

## 色彩与视觉层级

与 iOS 端 [`opl-link-ios/DESIGN.md`](https://github.com/gaofeng21cn/opl-link-ios/blob/main/DESIGN.md) 保持同一套品牌视觉系统：

| 语义角色 | 浅色 (`Light`) | 深色 (`Dark`) | 用途与可访问性约束 |
| --- | --- | --- | --- |
| 页面画布 (`Canvas`) | `#F6F7F9` | `#0C0D10` | Swiss 纸感冷灰 / Obsidian 深黑底色 |
| 内容表面 (`Surface`) | `#FFFFFF` | `#161921` | 输入栏、文件卡片、底部面板、局部阅读容器 |
| 内嵌表面 (`SurfaceEmbedded`) | `#F0F0F0` | `#1C202B` | 代码块、行内过程区、次级卡片 |
| 用户消息气泡 (`UserBubble`) | `#EAF5FC` | `#142233` | 与助手正文自然区分 |
| 操作蓝 (`AccentInteractive`) | `#0369A1` | `#38BDF8`（按钮实色 `#0284C7`） | 主要动作按钮、选中态、链接（唯一主强调色） |
| 次级文本 (`TextSecondary`) | `#575757` | `#B4BAC8` | 说明、元信息、时间戳；相对画布对比度至少 4.5:1 |
| 待处理琥珀 (`PendingAmber`) | `#B45309` | `#FBBF24` | 配合文字与图标提示待审批/等待用户回答 |
| 危险告警 (`DangerRed`) | `#B91C1C` | `#F87171` | 不可逆删除、失败告警 |

- **禁绿原则**：设备名称、在线标记、连接状态与运行中状态**严禁使用绿色强调**。连接路径与运行进度使用中性符号（Material Symbols 规范的 link / wifi / 进度指示）+ 明确文字状态表达；用户内容图片与代码语法高亮不受界面限色影响。
- **自适应应用图标**：源图标与官方 iOS 版对齐，直接复用 `opl-link-ios` 官方 Liquid Glass 应用图标原稿（通过 [`scripts/android/sync-launcher-icon.sh`](scripts/android/sync-launcher-icon.sh) 生成满幅无接缝 Adaptive Icon 前景/渐变背景与传统 `mipmap` 资源，并保留 `monochrome` 适配 Android 13+ 主题图标），严禁包含 DSH Go 商标、拟人角色或任何第三方受限素材。

## WindowSizeClass 三态自适应导航

布局完全依据当前窗口 `WindowSizeClass` 与可用空间决策，**禁止按机型名称、品牌或 phone/tablet idiom 做分支**：

| 窗口断点 | 典型设备形态 | 导航与宽度预算 |
| --- | --- | --- |
| **Compact (`width < 600dp`)** | 手机竖屏、折叠屏外屏、窄分屏 | 单列栈导航；列表与对话切换；工具过程默认折叠；审批、结构化问题与附件面板采用 Material 3 `ModalBottomSheet`（严格适配导航栏与 `imePadding()`） |
| **Medium (`600dp <= width < 840dp`)** | 折叠屏展开态、小平板竖屏、分屏 | 左侧 `NavigationRail` + `ListDetailPaneScaffold` 双栏自适应；保证输入栏与动作按钮在键盘弹出时始终可达 |
| **Expanded (`width >= 840dp`)** | 小米平板横/竖宽屏、桌面模式 / DeX | 常驻设备与会话侧栏（宽度 `240dp – 320dp`）+ 主对话区（正文最大宽度 `760dp`）+ 可选右侧辅助栏（文件预览、Git 变更、审批详情）；本机工作台入口仅在 Android 本机节点通过资格验收后启用 |

- **内容宽度上限**：审批正文最大 `640dp`、底部动作区最大 `680dp`、对话正文最大 `760dp`，避免大屏平板上出现过长单行阅读疲劳。
- **状态连续性**：屏幕旋转、折叠屏开合、多窗口拖拽缩放、深浅色切换及系统字体缩放切换时，**不得重建宿主 `ViewModel` / `AppModel` 或赋新页面 identity**；选中的电脑（含「本机」）、`canonical_thread_id`、输入框草稿、未确认提示横幅、待处理请求状态及滚动位置必须原样保持。
- **系统边衬与返回手势**：全程启用 `enableEdgeToEdge()`，所有可滚动列表、底部输入栏与 BottomSheet 消费系统 `WindowInsets`（状态栏、手势导航条、屏幕圆角挖孔、IME 软键盘）；全面适配 Android 预测性返回手势（`Predictive Back`）。

## 阅读、输入、决策与无障碍

- **对话正文优先**：助手正文使用原生 Compose Markdown 渲染（支持 GFM 标题、列表、表格与一键复制代码块；宽表格与长代码仅在自身容器内横向滚动，不撑破外层布局）；命令、工具调用与推理过程默认折叠为过程行，当前活跃轮次与待决策请求保持高可见性。
- **回落与追随**：流式输出时默认自动滚至最新，一旦用户主动上滑翻阅即停止强制追随，并显示「回到最新」浮动按钮；动画需尊重系统 `ANIMATOR_DURATION_SCALE`（减少动态效果）。
- **审批与结构化问题**：
  - 审批理由、操作范围、命令或文件变更 diff 在上方，单次允许/拒绝动作固定在底部安全区；
  - 文件变更只有在精确 `threadId`、`turnId` 与 `itemId` 对应的完整可读 diff 已同步时才允许点击允许；大字体模式下动作按钮自动改为纵向排列；无法完整审阅或超限授权提示用户回电脑处理（手机仍可拒绝）；
  - 结构化问题支持单选/多选/自由输入逐题翻页（保留已填输入）并显式提交。
- **无障碍规范**：支持系统 `fontScale` `1.0x – 2.0x` 不截断关键按钮文字、所有可点击控件满足最低 `48dp x 48dp` 触控热区、完整配置 TalkBack `contentDescription` 与语义角色。

## Android 本机节点与平板 Studio WebUI（可选资格轨道）

本机 Codex 执行和平板 WebView 独立于远程伴侣交付。只有在上游 Android 本机节点合同生效、打包运行时的 ARM64 AVD 实测通过后，才呈现本机节点或工作台入口。启用时，在 `Expanded` 宽屏下通过受限内嵌 WebView 挂载本机 `opl-studio` `dist/webui`，并满足：
1. 注入或启用粗指针触控友好的样式提示（`pointer: coarse` 下显性化原本依赖 hover 出现的编辑/归档/删除操作，保证触控目标可达）；
2. 重写 `WebChromeClient.onShowFileChooser`，接入 Android 原生 SAF 文件/目录选择器；
3. 拦截系统返回手势：先通知前端关闭弹出层/抽屉，再退回原生对话界面；
4. 仅允许加载受鉴权的本机 loopback 原点，禁止任意外部跳转或明文非回环连接。

## 连接状态、错误提示与验收范围

- 首次引导优先呈现 OPL Cloud 同账号登录与在线设备列表（「连接」或直接进入会话），同时保留「拍摄设备二维码」（调用系统相机并展示设备公钥指纹确认）与粘贴配对链接备用入口；原始二维码参数、token 与底层端口不暴露给普通设置页。
- 断网、桌面离线、身份公钥变更或授权撤销使用集中清晰且可操作的文字提示；发送/审批/停止结果未知时显示独立不确定横幅，直到从 owner 成功回读状态后才允许确认解除。
- **AVD 视觉与交互验收**：无本地真机阶段，使用[`docs/testing-and-avd.md`](docs/testing-and-avd.md) 定义的**最新款小米手机与最新款小米平板规格 ARM64 AVD** 验收浅/深色、横竖屏、分屏、软键盘遮挡、1.5x/2.0x 大字体与状态连续性，并实事求是标注 `emulator_qualified`。
