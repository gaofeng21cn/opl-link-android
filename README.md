<p align="center">
  <img src="assets/branding/opl-link-logo.png" alt="OPL Link Android logo" width="120" />
</p>

<p align="center">
  <a href="./README.md"><strong>English</strong></a> | <a href="./README.zh-CN.md">中文</a>
</p>

<h1 align="center">OPL Link Android</h1>

<p align="center"><strong>Native Android companion for One Person Lab App — Remote control from phone, foldable, and tablet</strong></p>
<p align="center">Continue live desktop runs · Review diffs &amp; approvals · Attach files &amp; share outputs · Future optional on-device node</p>

<p align="center">
  <img src="https://img.shields.io/badge/status-Early%20Development%20%C2%B7%20Blueprint%20Ready-946013.svg" alt="Early Development · Blueprint Ready" />
  <img src="https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-4c65ad.svg" alt="Android 10+ (API 29+)" />
  <img src="https://img.shields.io/badge/form%20factors-Phone%20%C2%B7%20Foldable%20%C2%B7%20Tablet-black.svg" alt="Phone, Foldable, and Tablet" />
  <a href="https://github.com/gaofeng21cn/one-person-lab-app"><img src="https://img.shields.io/badge/companion-OPL%20App-0969da.svg" alt="Companion for OPL App" /></a>
</p>

<p align="center">
  <a href="#features">Features</a> ·
  <a href="#how-it-works">How It Works</a> ·
  <a href="#privacy--security">Privacy &amp; Security</a> ·
  <a href="#availability--roadmap">Availability &amp; Roadmap</a> ·
  <a href="#for-developers--contributors">For Developers &amp; Contributors</a>
</p>

> [!NOTE]
> **Early Development · Blueprint Ready — No public APK yet.**
> This repository currently holds the locked product specifications, architecture blueprint, and protocol fixtures. There is no buildable Android source code or downloadable APK yet; implementation begins with the Phase 0 PoC after the ongoing OPL refactor concludes. Looking for iPhone or iPad today? See [`opl-link`](https://github.com/gaofeng21cn/opl-link) (TestFlight external beta / Xcode source build).

OPL Link Android is designed to bring your [One Person Lab App](https://github.com/gaofeng21cn/one-person-lab-app) desktop workflows to Android phones, foldables, and tablets. In Phase 1, sign in with your OPL Gateway account to continue active Codex conversations, inspect workspace files, answer approvals and structured questions, and steer or stop desktop runs on the go — while your computer keeps all files, credentials, and execution authority. In Phase 2, an optional on-device node and tablet Studio workbench will let you work offline directly on Android when needed.

<table>
  <tr>
    <td width="33%" valign="top">
      <strong>Remote Companion (Phase 1)</strong><br/>
      Sign in with your OPL Gateway account on desktop and Android to discover and connect to online Mac, Windows, Linux, or Docker hosts in one view — or scan a 120s QR code as fallback.
    </td>
    <td width="33%" valign="top">
      <strong>Approvals, Files &amp; Multi-Form UI</strong><br/>
      Continue desktop Codex threads, review exact file diffs before approving, attach up to 5 files (10 MiB each), and deliver workspace outputs across phone, foldable, and tablet layouts.
    </td>
    <td width="33%" valign="top">
      <strong>Future On-Device &amp; Tablet Workbench (Phase 2)</strong><br/>
      Optionally run an isolated local Codex node on Android for offline or mobile tasks, and open the full embedded Studio WebUI on wide tablet screens.
    </td>
  </tr>
</table>

---

## Features

### Phase 1 — Remote Companion

- **All Computers or Single Host**: Browse projects, threads, and pending approvals across **All Computers** grouped by device, or filter down to a specific Mac, Windows, Linux, or Docker host. Follow-ups always route to that host's canonical `threadId` with zero duplicate history on your phone.
- **Adaptive Across Phone, Foldable & Tablet**: Built with native single-column phone layouts, two-pane foldable navigation, and multi-pane tablet views, supporting Light/Dark modes, `1.0x–2.0x` system font scaling, TalkBack accessibility, and full continuity across rotations, foldable postures, and split-screen resizing.
- **Conversation-First Reading & Controls**: Assistant responses render natively with GitHub Flavored Markdown (tables, headings, copyable code blocks), while commands, tool calls, and reasoning remain collapsed by default. Send mid-run steering instructions, interrupt active turns, or attach up to 5 images/files (`<= 10 MiB` each).
- **Safe Approvals & Structured Questions**: File-change and command approvals appear in a dedicated bottom sheet showing the reason, scope, and exact readable file diff before allowing one-time approval; unsupported high-privilege actions can be rejected on mobile and handled back on desktop.
- **Workspace File Delivery**: Browse thread workspace deliverables, download outputs in verified chunks (up to 256 MiB via `If-Match`), read Markdown natively, or open and share files through Android's system viewer and Share Sheet.

### Phase 2 — Future Optional On-Device Node & Tablet Workbench

- **Isolated Local Node ("This Device")**: When explicitly enabled and downloaded, a local node powered by `PRoot` + a slim ARM64 rootfs (headless `opl-studio` + official `@openai/codex`) appears alongside your remote computers in the device list. It keeps its own separate device ID, `CODEX_HOME`, and private POSIX workspace (accessible via Android Files / `DocumentsProvider` and SAF import/export) — never merging with or overwriting remote desktop threads, and never blocking remote companion features if disabled or unavailable.
- **Tablet Full Studio Workbench**: On wide tablet screens (`>= 840dp`), switch directly from native chat to an embedded, touch-friendly Studio WebUI (`dist/webui`) for inspecting plugins, adjusting settings, and browsing advanced workspaces with native SAF file picking.
- **Right-Sized Scope**: Designed for mobile Q&A, code and document edits, lightweight CLI/Git/Skill tasks, and offline drafting — explicitly excluding heavy desktop pipelines such as video rendering, Playwright browser automation, or desktop CUA.

### Phase 3 — Optional Phone Extensions (Planned On Demand)

- **Off by Default, Single-Turn Only**: Optional context from Calendar, Reminders, Location, Photo Picker, Share Sheet input, and notification/accessibility context stays disabled by default, attaches only to the individual message you choose, and clears immediately after sending without registering global tools into normal desktop sessions.

---

## How It Works

The planned companion experience connects in three steps:

1. **Keep OPL App running on your computer**: Open [One Person Lab App](https://github.com/gaofeng21cn/one-person-lab-app) on your desktop or Docker host and sign in with your OPL Gateway account (Mobile Access enabled by default).
2. **Sign in on Android**: Open OPL Link Android on your phone, foldable, or tablet and sign in with the **same OPL Gateway account** to auto-discover online computers — or scan the 120-second one-time QR code (`opllink://pair?...`) and verify your computer's public-key fingerprint.
3. **Continue seamlessly anywhere**: Pick up active projects or temporary threads, respond to approvals and questions, and return to the foreground anytime to re-sync automatically.

> **Automatic encrypted routing**: OPL Link Android tries direct local-network or P2P connections (`WebRTC DataChannel`) first, falls back through `TURN`, and uses encrypted `WSS Relay` seamlessly — no VPN or manual port forwarding needed.

---

## Privacy & Security

- **Desktop remains the source of truth**: Remote conversation databases, model credentials, and execution authority remain on your computer; the mobile companion does not maintain a second remote history database or store desktop model API keys.
- **End-to-end encrypted (`Noise_IK`)**: Every remote session establishes a `Noise_IK_25519_ChaChaPoly_SHA256` encrypted channel pinned to your computer's public identity key; Relay servers forward ciphertext only.
- **Per-host Android Keystore isolation**: Transport keys and per-host bearer credentials are isolated per server, account, and host device ID inside Android Keystore.
- **No silent offline replays**: If connectivity drops, drafts stay safe locally and write actions pause; sends, steers, interrupts, or approvals with unknown outcomes show a dedicated uncertain-state banner until verified from the host rather than auto-replaying.
- **Strictly isolated on-device storage (Phase 2)**: Local node workspaces stay inside app-private POSIX storage (`context.filesDir`) exposed safely via Android `DocumentsProvider` and SAF import/export, and the local Studio loopback server (`127.0.0.1`) requires a per-launch random token.

---

## Availability & Roadmap

| Track / Platform | Status | Notes |
| --- | --- | --- |
| **Repository (`main`)** | `Early Development · Blueprint Ready` | **No public APK yet** — locked blueprint, product/architecture specs, and protocol fixtures only; Phase 0 PoC starts after ongoing OPL refactor |
| **Phase 1 — Remote Companion (`base` APK)** | Planned | Store-compliant pure remote companion delivered first via **GitHub Releases Beta APK** |
| **Phase 2 — On-Device & Tablet Workbench (`localHost` APK)** | Planned | Sideload APK via **GitHub Releases** adding optional local ARM64 runtime + tablet WebView (gated on Phase 0 PoC & upstream contract) |
| **iPhone & iPad (`opl-link`)** | External Beta / Source Build | Tracked and distributed separately in [`gaofeng21cn/opl-link`](https://github.com/gaofeng21cn/opl-link) |

> Background push notifications (FCM) are not promised for Phase 1; bringing the app back to the foreground automatically reconnects and syncs latest host state. Local engineering checks use ARM64 Android 15/16 AVDs (`emulator_qualified`), while OEM ROM behavior (such as Xiaomi HyperOS background policies) will be validated via GitHub Releases beta device reports ([`.github/ISSUE_TEMPLATE/beta-device-report.md`](.github/ISSUE_TEMPLATE/beta-device-report.md)).

---

## For Developers & Contributors

<details>
<summary>For Developers & Contributors (Architecture, Blueprint & Verification)</summary>

### Current Repository State

`bootstrap_ssot_ready` (`phase_0_pending` in [`contracts/android-blueprint.json`](contracts/android-blueprint.json)): cross-repo SSOT references, local engineering blueprint, protocol fixtures, and delivery gates are locked, with no Gradle/Kotlin Android source files committed yet. Once the current OPL refactor finishes, implementation begins directly from the [Phase 0 PoC Plan](docs/phase-0-poc-plan.md).

### Locked Engineering Baseline

1. **Repository & Cross-Repo SSOT Boundaries**: `gaofeng21cn/opl-link-android` is maintained separately from the iOS/Relay repo [`opl-link`](https://github.com/gaofeng21cn/opl-link). Canonical cross-repo product, wire, internet, and companion-extension SSOT lives in [`one-person-lab-app`](https://github.com/gaofeng21cn/one-person-lab-app).
2. **UI, Toolchain & Binary Compliance**: `Kotlin + Jetpack Compose + Material 3 Adaptive` covers `Compact (<600dp)` phones, `Medium (600–840dp)` foldables, and `Expanded (>=840dp)` tablets from one adaptive layout (`minSdk = 29`, `compileSdk = 35`, `targetSdk = 35`, primary ABI `arm64-v8a`, mandatory **16KB ELF alignment** for all `.so` libraries). Build flavors strictly separate `base` (Phase 1 store-compliant, zero `PRoot`) from `localHost` (Phase 2 sideload).
3. **Protocol & Security Parity**: Implements `opl_link_studio_wire.v2` (strict 13-method `/api/link/invoke` allowlist, single Codex authority with no DSH agent loop), `RTCH` (`12-byte` header, `8 KiB` chunk) + `DSHF` (`17-byte` header, `48 KiB` chunk) framing over `Noise_IK_25519_ChaChaPoly_SHA256`, strict JSON parsing, Android Keystore isolation (`serverOrigin | accountScope | hostDeviceId`), and `LAN/P2P -> TURN -> WSS Relay` fallback with fresh epoch/nonce per path switch.
4. **Workspace Storage**: Phase 2 local workspaces reside in app-private POSIX storage (`context.filesDir/workspaces`) bridged externally via `OplWorkspaceDocumentsProvider`, System Share, and SAF import/export (no direct `git`/`codex` execution on `/sdcard` FUSE).
5. **AVD Profiles & Honest Evidence Tiers**: With no local Android physical devices, development and local gates run on Apple Silicon Mac **ARM64 Android 15/16 AVDs** configured after flagship Xiaomi phone (`xiaomi-flagship-phone-api35`) and tablet (`xiaomi-flagship-tablet-api35`) profiles, strictly labeled `emulator_qualified`. Real OEM ROM, HyperOS background policy, and cellular NAT behavior require `beta_physical_device_readback` via [`.github/ISSUE_TEMPLATE/beta-device-report.md`](.github/ISSUE_TEMPLATE/beta-device-report.md).

### Local Verification

```sh
npm test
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
