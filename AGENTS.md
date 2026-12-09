# OPL Link Android

中文沟通；Git commit、PR 与 Release Notes 用英文。

## P2 定位与上游合同

- **非日常维护**：以 [`opl-link-ios`](https://github.com/gaofeng21cn/opl-link-ios)（Cloud P0 / iOS P1）为主，本仓仅按需对齐发版。
- **上游 SSOT**（[`one-person-lab-app`](https://github.com/gaofeng21cn/one-person-lab-app)，不复制改写）：[产品](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion.json) · [wire](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-wire.json) · [网络](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-internet.json) · [扩展](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-extensions.json) · [规划](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/docs/product/opl-link-android-plan.md)

## 核心红线

1. **纯净远程定位**：本仓定位为轻快、全合规的**纯远程伴侣客户端（`cn.onepersonlab.opl.link`，唯一风味 `base`，严禁打包 PRoot / 本机运行环境）**，通过 `link.medopl.com`（`Noise_IK` + WebRTC/TURN/WSS）远程控制 Mac、Linux 及运行独立版 `One Person Lab Android`（位于 [`one-person-lab-app/android/`](https://github.com/gaofeng21cn/one-person-lab-app/tree/main/android)）的平板宿主。
2. **单一 Codex 与宿主权威**：禁 DSH JS agent loop；一切对话归属所选远程 Host（`/api/link`），Android 端不持有第二套本地执行器。
3. **Keystore 与 Noise**：凭据按 `serverOrigin | accountScope | hostDeviceId` 存 Keystore；传输走 `Noise_IK_25519_ChaChaPoly_SHA256`（`DSHF`/`RTCH`，禁复用 nonce 与离线重放）；Release 仅信任系统 HTTPS 并拒重定向。
4. **16KB 页对齐与合规**：`minSdk 29 / compileSdk 35 / targetSdk 35 / arm64-v8a`，`.so` 强制 **16KB 对齐**，APK 内严禁包含 `libproot.so`/`libloader.so`。
5. **AVD / 实机口径**：本地自动化门禁在 ARM64 AVD（`emulator_qualified`）运行；实机特性仅依据已签名真机验证记录标注，不虚构未测设备。

## 校验

- `npm test` · `./gradlew :core:link-protocol:test :core:link-transport:testDebugUnitTest :feature:companion-ui:testDebugUnitTest :app:assembleBaseDebug`
- 索引：[`README.md`](README.md) · [`docs/architecture.md`](docs/architecture.md) · [`docs/testing-and-avd.md`](docs/testing-and-avd.md) · [`contracts/android-blueprint.json`](contracts/android-blueprint.json)
