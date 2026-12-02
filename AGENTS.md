# OPL Link Android

中文沟通；Git commit、PR 与 Release Notes 用英文。

## P2 定位与上游合同

- **非日常维护**：以 [`opl-link`](https://github.com/gaofeng21cn/opl-link)（Cloud P0 / iOS P1）为主，本仓仅按需对齐发版。
- **上游 SSOT**（[`one-person-lab-app`](https://github.com/gaofeng21cn/one-person-lab-app)，不复制改写）：[产品](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion.json) · [wire](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-wire.json) · [网络](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-internet.json) · [扩展](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-extensions.json) · [规划](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/docs/product/opl-link-android-plan.md)

## 核心红线

1. **单一 Codex**：禁 DSH JS agent loop；远程经 `/api/link` 路由所选 Host，本机走官方 `codex app-server`。
2. **Keystore 与 Noise**：凭据按 `serverOrigin | accountScope | hostDeviceId` 存 Keystore；传输走 `Noise_IK_25519_ChaChaPoly_SHA256`（`DSHF`/`RTCH`，禁复用 nonce 与离线重放）；Release 仅信任系统 HTTPS 并拒重定向。
3. **16KB 与变体**：`minSdk 29 / compileSdk 35 / targetSdk 35 / arm64-v8a`，`.so` 强制 **16KB 对齐**；`base`（无 PRoot）与 `localHost`（工作区限 `context.filesDir` + `DocumentsProvider`/SAF）隔离。
4. **AVD 口径**：无本地真机，AVD 仅标 `emulator_qualified`，禁宣称真机或 HyperOS 验证。

## 校验

- `npm test` · `./gradlew :core:link-protocol:test :feature:companion-ui:testDebugUnitTest :app:compileLocalHostDebugKotlin`
- 索引：[`README.md`](README.md) · [`docs/architecture.md`](docs/architecture.md) · [`docs/testing-and-avd.md`](docs/testing-and-avd.md) · [`contracts/android-blueprint.json`](contracts/android-blueprint.json)
