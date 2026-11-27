---
name: Beta Device Report (灰度真机反馈)
about: 反馈 GitHub Releases 灰度 APK 在真实安卓设备 / 平板 / 厂商系统上的运行与兼容性情况
title: "[Beta] <设备型号 / 系统版本>: <简要问题或测试结论>"
labels: ["beta-feedback"]
---

> **隐私提醒**：请勿在 Issue 中粘贴任何 Gateway Token、设备 Bearer、二维码原始链接、`opllink://pair` 字符串、公网 IP、SDP 或 ICE 凭据。

## 1. 设备与安装包信息
- **设备品牌与型号**：（例如：Xiaomi 15 / Xiaomi Pad 7 Pro）
- **系统版本与厂商 ROM**：（例如：Android 15 / HyperOS 2.0）
- **APK 变体与版本**：`base`（纯远程伴侣） / `localHost`（本地引擎增强），版本号 / Tag：
- **测试状态**：[ ] 一切正常（作为真机兼容性正向记录） / [ ] 遇到异常

## 2. 远程连接链路表现（Phase 1）
- **实际使用路径**（见「设置 -> 连接诊断」）：`lan` / `p2p` / `turn` / `relay` / 未知
- **网络环境**：同局域网 Wi-Fi / 跨 Wi-Fi / 4G-5G 蜂窝网络
- **切网与切后台恢复**：
  - 锁屏或切后台 5–15 分钟回前台后是否能自动重连并同步最新对话？
  - 是否出现厂商 ROM（如 HyperOS 神隐模式）强杀进程现象？

## 3. 本机 Codex 节点表现（仅 `localHost` 变体填写）
- **本机启动状态**：是否成功拉起 `opl-studio` 与 `codex app-server`？冷启动约几秒？
- **DNS 与联网**：Wi-Fi 与蜂窝下是否出现 `EAI_AGAIN` 或证书/超时错误？
- **内核 / PRoot 兼容性**：是否遇到 `getcwd()`、`seccomp` 或系统权限报错？
- **文件访问**：通过系统「文件」App（`DocumentsProvider`）及 SAF 导入/导出是否正常？

## 4. 现象描述与脱敏诊断截图
请附上问题复现步骤，或粘贴「设置 -> 连接诊断」中的脱敏路径统计信息。
