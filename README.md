<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/branding/opl-link-logo-dark.webp" />
    <source media="(prefers-color-scheme: light)" srcset="assets/branding/opl-link-logo.webp" />
    <img src="assets/branding/opl-link-logo.webp" alt="OPL Link Android logo" width="120" decoding="async" />
  </picture>
</p>

<p align="center">
  <a href="./README.md"><strong>English</strong></a> | <a href="./README.zh-CN.md">中文</a>
</p>

<h1 align="center">OPL Link Android</h1>

<p align="center"><strong>Universal OPL Link companion for Android — Codex, Claude Code, Antigravity, phones, foldables, and tablets</strong></p>
<p align="center">Continue sessions on their owning computers · Capability-aware controls · Fast mobile loading · End-to-end encrypted</p>

<p align="center">
  <img src="https://img.shields.io/badge/status-Remote%20Companion%20Implementation-946013.svg" alt="Remote Companion Implementation" />
  <img src="https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-4c65ad.svg" alt="Android 10+ (API 29+)" />
  <img src="https://img.shields.io/badge/form%20factors-Phone%20%C2%B7%20Foldable%20%C2%B7%20Tablet-black.svg" alt="Phone, Foldable, and Tablet" />
  <a href="https://github.com/gaofeng21cn/one-person-lab-app"><img src="https://img.shields.io/badge/hosts-Link%20Host%20%2B%20OPL%20App-0969da.svg" alt="OPL Link Host and OPL App integrated Host" /></a>
</p>

<p align="center">
  <a href="#features">Features</a> ·
  <a href="#how-it-works">How It Works</a> ·
  <a href="#privacy--security">Privacy &amp; Security</a> ·
  <a href="#availability--roadmap">Availability &amp; Roadmap</a> ·
  <a href="#for-developers--contributors">For Developers &amp; Contributors</a>
</p>

> [!NOTE]
> **Quickest way on Android (Recommended)**: Open **[`https://remote.medopl.com`](https://remote.medopl.com)** (P0 Cloud Web) in Chrome or your mobile browser and choose **"Add to Home Screen"** (PWA standalone mode) to get instant access to the latest Remote Cockpit, WebRTC direct/TURN/WSS Relay, and multi-Harness sessions with zero APK maintenance lag.
>
> **Native Android Companion (`P2` on-demand releases)**: Signed `app-base-release.apk` builds (`targetSdk 35`, uncompressed 16 KiB aligned `.so`) are distributed via [GitHub Releases](https://github.com/gaofeng21cn/opl-link-android/releases) for users who want native Android Keystore storage, Share Sheet intents, and offline drafts. The experimental PRoot local runtime (`localHost`) is AVD-proven (`emulator_qualified`, `localHostRelease` disabled) and currently **deferred** pending external offline demand or Android AVF maturity. For iPhone/iPad, see [`opl-link`](https://github.com/gaofeng21cn/opl-link).

OPL Link Android is the single Android OPL Link product entry for Codex, Claude Code, and Antigravity sessions on phones, foldables, and tablets. Its base experience connects to a computer running either the standalone OPL Link Host or the Link Host integrated with OPL App. An explicitly enabled local node appears as another Host in the same OPL Link device list. The phone routes each conversation and action to its owning computer and Harness. The computer keeps the conversation history, model credentials, execution loop, and permissions. See the [universal Host design](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/docs/product/opl-link-universal-host.md).

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/branding/opl-link-android-overview-dark.webp" />
    <source media="(prefers-color-scheme: light)" srcset="assets/branding/opl-link-android-overview.webp" />
    <img src="assets/branding/opl-link-android-overview.webp" alt="OPL Link Android architecture overview" width="100%" decoding="async" loading="lazy" />
  </picture>
</p>

<table>
  <tr>
    <td width="33%" valign="top">
      <strong>Multi-Harness Remote Companion</strong><br/>
      Connect to online computers through OPL Gateway account discovery or a one-time QR code. Browse Codex, Claude Code, Antigravity CLI, and read-only Antigravity Desktop when each Host offers them.
    </td>
    <td width="33%" valign="top">
      <strong>Approvals, Files &amp; Multi-Form UI</strong><br/>
      Continue the selected Harness's session, review available approvals, attach up to 5 files (10 MiB each), and share workspace outputs across adaptive layouts.
    </td>
    <td width="33%" valign="top">
      <strong>Optional Android Runtime (separately qualified)</strong><br/>
      A local Codex node and tablet Studio workbench require their own upstream contract and packaged-runtime AVD acceptance. They do not determine remote companion availability.
    </td>
  </tr>
</table>

---

## Features

### Remote Companion

- **All Computers, Harnesses, or One Host**: Browse projects and sessions grouped by computer and Harness. A standalone OPL Link Host can expose Codex, Claude Code, Antigravity CLI, and read-only Antigravity Desktop. OPL App's integrated Host remains supported. Follow-ups route to the owning computer, Harness, and canonical thread.
- **Controls Follow Host Capabilities**: Use each `/api/link/bootstrap` Harness descriptor, online state, and `readOnly` status to determine which actions are available. Antigravity Desktop is read-only. When the Host allows it, an explicit handoff starts a separate Antigravity CLI session.
- **Fast Mobile Reading**: Load recent turns first, paginate older turns, use revision checks for refresh, request truncated process details only when opened, and encrypt the read-through cache.
- **Adaptive Across Phone, Foldable & Tablet**: Built with native single-column phone layouts, two-pane foldable navigation, and multi-pane tablet views, supporting Light/Dark modes, `1.0x–2.0x` system font scaling, TalkBack accessibility, and full continuity across rotations, foldable postures, and split-screen resizing.
- **Conversation-First Reading & Controls**: Assistant responses render natively with GitHub Flavored Markdown (tables, headings, copyable code blocks), while commands, tool calls, and reasoning remain collapsed by default. Send mid-run steering instructions, interrupt active turns, or attach up to 5 images/files (`<= 10 MiB` each).
- **Safe Approvals & Structured Questions**: File-change and command approvals appear in a dedicated bottom sheet showing the reason, scope, and exact readable file diff before allowing one-time approval; unsupported high-privilege actions can be rejected on mobile and handled back on desktop.
- **Workspace File Delivery**: Browse thread workspace deliverables, download outputs in verified chunks (up to 256 MiB via `If-Match`), read Markdown natively, or open and share files through Android's system viewer and Share Sheet.

### Optional Android Node & Tablet Workbench

- **Separate qualification path**: Android local Codex execution and the tablet Studio WebUI remain optional goals. They require an upstream Android-node contract and successful validation of the packaged runtime on ARM64 AVD before release. A `localHost` build variant alone does not establish that the runtime works.
- **Private workspace boundary**: A qualified local node stores its workspace in app-private POSIX storage and exposes files through `DocumentsProvider` and SAF. Its `hostDeviceId`, `CODEX_HOME`, history, and permissions remain separate from remote computers.
- **Right-Sized Scope**: Designed for mobile Q&A, code and document edits, lightweight CLI/Git/Skill tasks, and offline drafting — explicitly excluding heavy desktop pipelines such as video rendering, Playwright browser automation, or desktop CUA.

### Phase 3 — Optional Phone Extensions (Planned On Demand)

- **Off by Default, Single-Turn Only**: Optional context from Calendar, Reminders, Location, Photo Picker, Share Sheet input, and notification/accessibility context stays disabled by default, attaches only to the individual message you choose, and clears immediately after sending without registering global tools into normal desktop sessions.

---

## How It Works

The planned companion experience connects in three steps:

1. **Start a supported Host**: Run the standalone OPL Link Host or enable Link access in OPL App. A Host exposes the Harnesses it supports.
2. **Connect Android**: Sign in with the same OPL Gateway account to discover registered computers, or scan the Host's 120-second QR code and verify its public-key fingerprint. Account discovery exchanges a limited Relay grant through the single fixed OPL Cloud service-grant endpoint.
3. **Choose the owner**: Select a computer and Harness, then open an existing session or start a new one when that Harness is online and writable.

> **Encrypted routing**: Connections use the available LAN/P2P, TURN, or WSS Relay route. Every path change creates a new connection and Noise session. Relay servers forward ciphertext.

---

## Privacy & Security

- **Each Harness remains its own source of truth**: Remote conversation databases, model credentials, execution loops, and permissions remain with the selected computer and Harness. Android does not start a competing agent loop or maintain a second remote history authority.
- **Scoped OPL Cloud exchange**: For account discovery, exchange the OPL Gateway access token using `POST https://cloud.medopl.com/api/v2/client/service-grant` for a Relay-specific grant. The Android client uses that exact Cloud endpoint and sends the grant to Relay. It does not send the Gateway access token to Relay.
- **End-to-end encrypted (`Noise_IK`)**: Every remote session establishes a `Noise_IK_25519_ChaChaPoly_SHA256` encrypted channel pinned to your computer's public identity key; Relay servers forward ciphertext only.
- **Per-host Android Keystore isolation**: Transport keys and per-host bearer credentials are isolated per server, account, and host device ID inside Android Keystore.
- **No silent offline replays**: If connectivity drops, drafts stay safe locally and write actions pause; sends, steers, interrupts, or approvals with unknown outcomes show a dedicated uncertain-state banner until verified from the host rather than auto-replaying.
- **Strictly isolated on-device storage (Phase 2)**: Local node workspaces stay inside app-private POSIX storage (`context.filesDir`) exposed safely via Android `DocumentsProvider` and SAF import/export, and the local Studio loopback server (`127.0.0.1`) requires a per-launch random token.

---

## Availability & Roadmap

The Android OPL Link product has one native entry. Its primary experience connects to standalone OPL Link Hosts and the Host integrated with OPL App, with Harness capability and read-only state controlling available operations. Remote account discovery, production Host authorization, TURN/P2P selection, and recovery still need live acceptance. The optional local node has a separate upstream contract and runtime gate and appears as a peer Host when enabled. The Android app has installed and started the signed Studio 0.1.19 ARM64 runtime on an API 35 AVD. Runtime health, local Link bootstrap, Framework state access, Codex app-server initialization, authenticated `/first-run` WebView rendering, process cleanup, and 15-minute Doze recovery have passed. The isolated Codex home has no OpenAI account, so a signed-in turn remains pending. Phase 0 has no Go result, and no APK has been publicly released.

| Track / Platform | Status | Notes |
| --- | --- | --- |
| **Cloud Web PWA (`remote.medopl.com`)** | **P0 Active Primary (Recommended)** | Served by [`opl-link`](https://github.com/gaofeng21cn/opl-link) `web/` with PWA manifest, mobile drawers, Remote Cockpit, and WebRTC + Noise IK. |
| **Native Remote Companion (`base` APK)** | **P2 Public Beta (`GitHub Releases`)** | Signed `v0.2.x-beta` APKs (`targetSdk 35`, 16 KiB aligned, uncompressed `.so`); updated in batches rather than daily sync. |
| **On-device Codex (`localHost` APK)** | **Deferred / Experimental (`AVD-proven`)** | Signed Studio 0.1.19 ARM64 flow passed API 35 AVD smoke (`emulator_qualified`); `localHostRelease` remains disabled until unfreeze triggers. |
| **iPhone & iPad (`opl-link`)** | P1 External Beta / Source Build | Tracked and distributed separately in [`gaofeng21cn/opl-link`](https://github.com/gaofeng21cn/opl-link). |

> Background push notifications (FCM) are not promised for Phase 1; bringing the app back to the foreground automatically reconnects and syncs latest host state. Local engineering checks use ARM64 Android 15/16 AVDs (`emulator_qualified`), while OEM ROM behavior (such as Xiaomi HyperOS background policies) will be validated via GitHub Releases beta device reports ([`.github/ISSUE_TEMPLATE/beta-device-report.md`](.github/ISSUE_TEMPLATE/beta-device-report.md)).

---

## For Developers & Contributors

<details>
<summary>For Developers & Contributors (Architecture, Blueprint & Verification)</summary>

### Current Repository State

The Android blueprint records the five-module project and protocol baseline. Report remote companion and local-node outcomes separately. [Android blueprint](contracts/android-blueprint.json) · [Delivery plan](docs/delivery-plan.md) · [Phase 0 PoC plan](docs/phase-0-poc-plan.md)

### Locked Engineering Baseline

1. **Repository & Cross-Repo SSOT Boundaries**: `gaofeng21cn/opl-link-android` is maintained separately from the iOS/Relay repo [`opl-link`](https://github.com/gaofeng21cn/opl-link). Canonical cross-repo product, wire, internet, and companion-extension SSOT lives in [`one-person-lab-app`](https://github.com/gaofeng21cn/one-person-lab-app).
2. **UI, Toolchain & Binary Compliance**: `Kotlin + Jetpack Compose + Material 3 Adaptive` covers `Compact (<600dp)` phones, `Medium (600–840dp)` foldables, and `Expanded (>=840dp)` tablets from one adaptive layout (`minSdk = 29`, `compileSdk = 35`, `targetSdk = 35`, primary ABI `arm64-v8a`, mandatory **16KB ELF alignment** for all `.so` libraries). Build flavors strictly separate `base` (Phase 1 store-compliant, zero `PRoot`) from `localHost` (Phase 2 sideload).
3. **Protocol & Security**: Uses the `opl_link_studio_wire.v2` 14-method allowlist, including on-demand `readThreadItem`, and routes actions to the selected Host and Harness. It uses `RTCH` (`12-byte` header, `8 KiB` chunk) and `DSHF` (`17-byte` header, `48 KiB` chunk) over pinned `Noise_IK_25519_ChaChaPoly_SHA256`. Credentials are isolated by `serverOrigin | accountScope | hostDeviceId`; each transport path change starts a fresh connection, Noise session, and epoch.
4. **Workspace Storage**: Phase 2 local workspaces reside in app-private POSIX storage (`context.filesDir/workspaces`) bridged externally via `OplWorkspaceDocumentsProvider`, System Share, and SAF import/export (no direct `git`/`codex` execution on `/sdcard` FUSE).
5. **AVD Profiles & Honest Evidence Tiers**: With no local Android physical devices, development and local gates run on Apple Silicon Mac **ARM64 Android 15/16 AVDs** configured after flagship Xiaomi phone (`xiaomi-flagship-phone-api35`) and tablet (`xiaomi-flagship-tablet-api35`) profiles, strictly labeled `emulator_qualified`. Real OEM ROM, HyperOS background policy, and cellular NAT behavior require `beta_physical_device_readback` via [`.github/ISSUE_TEMPLATE/beta-device-report.md`](.github/ISSUE_TEMPLATE/beta-device-report.md).

### Local Verification

```sh
npm test
# Set JAVA_HOME to JDK 21 and ANDROID_HOME to the Android SDK first.
./gradlew :core:link-protocol:test
./gradlew :app:compileBaseDebugKotlin :app:compileLocalHostDebugKotlin
```

`npm test` runs [`scripts/validate.mjs`](scripts/validate.mjs) to verify all JSON files, every local relative Markdown link across the repository, required blueprint/fixture/branding files, [`contracts/android-blueprint.json`](contracts/android-blueprint.json) invariants, and Noise test vectors ([`fixtures/protocol/noise-ik.json`](fixtures/protocol/noise-ik.json), [`fixtures/protocol/node-noise-peer.mjs`](fixtures/protocol/node-noise-peer.mjs)).

### Engineering Documentation Index

| Document | Purpose |
| --- | --- |
| [`AGENTS.md`](AGENTS.md) | Engineering constraints, ownership boundaries, and red lines for implementation agents |
| [`PRODUCT.md`](PRODUCT.md) | Product entry index routing to local and upstream product SSOT |
| [`DESIGN.md`](DESIGN.md) | Color palette, three-state WindowSizeClass layouts, adaptive icon, tablet WebView, and accessibility spec |
| [`docs/product.md`](docs/product.md) | Native Android product experience and Phase 2 local-node scope SSOT |
| [`docs/architecture.md`](docs/architecture.md) | Gradle multi-module topology, `opl_link_studio_wire.v2` / `Noise_IK` spec, Keystore, and Phase 2 local runtime design |
| [`docs/delivery-plan.md`](docs/delivery-plan.md) | Phase 0–3 Work Packages, exit gates, and evidence qualification tiers |
| [`docs/phase-0-poc-plan.md`](docs/phase-0-poc-plan.md) | Phase 0 ARM64 AVD + PRoot + Codex PoC procedures and Go/No-Go metrics |
| [`docs/testing-and-avd.md`](docs/testing-and-avd.md) | Xiaomi phone/tablet ARM64 AVD profiles, test tiers, and physical-device boundaries |
| [`contracts/android-blueprint.json`](contracts/android-blueprint.json) | Machine-readable local engineering blueprint manifest |
| [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) | Pinned upstream protocol/design references and dependency admission rules |

### Upstream Cross-Repo SSOT

- Android Roadmap: [`opl-link-android-plan.md`](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/docs/product/opl-link-android-plan.md)
- Companion Product Contract: [`app-remote-companion.json`](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion.json)
- Companion Wire Contract: [`app-remote-companion-wire.json`](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-wire.json)
- Internet Access Contract: [`app-remote-companion-internet.json`](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-internet.json)
- Phone Extensions Contract: [`app-remote-companion-extensions.json`](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-extensions.json)
- iOS & Relay Reference Repo: [`opl-link` (iOS + Relay Service)](https://github.com/gaofeng21cn/opl-link)

</details>
