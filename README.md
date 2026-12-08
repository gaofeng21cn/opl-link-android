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

<p align="center"><strong>Universal Android companion &amp; optional on-device OPL Studio node for Codex, Claude Code, and Antigravity</strong></p>
<p align="center">Continue live desktop &amp; CLI sessions · Adaptive Phone / Foldable / Tablet UI · Optional ARM64 Local Host · End-to-end encrypted</p>

<p align="center">
  <a href="https://github.com/gaofeng21cn/opl-link-android/releases"><img src="https://img.shields.io/github/v/release/gaofeng21cn/opl-link-android?include_prereleases&amp;label=Latest%20release" alt="Latest release" /></a>
  <img src="https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-4c65ad.svg" alt="Android 10+ (API 29+)" />
  <img src="https://img.shields.io/badge/form%20factors-Phone%20%C2%B7%20Foldable%20%C2%B7%20Tablet-black.svg" alt="Phone, Foldable, and Tablet" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache--2.0-blue.svg" alt="Apache-2.0 License" /></a>
  <a href="https://github.com/gaofeng21cn/one-person-lab-app"><img src="https://img.shields.io/badge/ecosystem-One%20Person%20Lab-0969da.svg" alt="One Person Lab Ecosystem" /></a>
</p>

<p align="center">
  <a href="#choose-your-android-experience">Install</a> ·
  <a href="#features">Features</a> ·
  <a href="#supported-harnesses">Supported Harnesses</a> ·
  <a href="#architecture">Architecture</a> ·
  <a href="#privacy--security">Privacy &amp; Security</a> ·
  <a href="#for-developers--contributors">For Developers</a>
</p>

OPL Link Android brings your **[One Person Lab](https://github.com/gaofeng21cn/one-person-lab-app)** workflows to Android phones, foldables, and tablets. Use it as a fast, zero-lag **Remote Companion** (`base`) connected to your Macs, Windows PCs, and Linux hosts running **[OPL Fleet Bridge](https://github.com/gaofeng21cn/opl-fleet-bridge)** or **[One Person Lab App](https://github.com/gaofeng21cn/one-person-lab-app)** — or choose the **Local Host Edition** (`localHost`) to run an isolated, cryptographically verified ARM64 **OPL App Core** (`opl-studio` + `Codex` + `Antigravity CLI`) directly on your Android tablet and expose it remotely over **`link.medopl.com`**.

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
      <strong>Multi-Computer, Multi-Harness</strong><br/>
      Browse and control Codex, Claude Code, Antigravity CLI, and read-only Antigravity Desktop sessions across all your computers, or switch directly to an on-device tablet node.
    </td>
    <td width="33%" valign="top">
      <strong>Built for Speed &amp; Mobile Networks</strong><br/>
      R8 full-mode optimization, ART <code>speed-profile</code> readiness, tail-window turn pagination, <code>gzip</code> over Noise loopback, on-demand <code>readThreadItem</code>, and encrypted disk caching.
    </td>
    <td width="33%" valign="top">
      <strong>Standalone OTA &amp; E2EE</strong><br/>
      Self-updating signed APKs (SHA-256 + release-cert pinned) and Ed25519 SSHSIG-verified ARM64 runtime bundles with atomic rollback — no USB cable needed after first install.
    </td>
  </tr>
</table>

---

## Choose Your Android Experience

| Option | Distribution | Best For | Key Capabilities |
| --- | --- | --- | --- |
| **Cloud Web PWA** | **[`https://remote.medopl.com`](https://remote.medopl.com)** (Add to Home Screen) | Instant zero-install access synced with mainline | Remote Cockpit, WebRTC P2P/TURN/WSS Relay, `Noise_IK` encryption in browser, multi-Harness directory |
| **Native Companion (`base`)** | [`app-base-release.apk`](https://github.com/gaofeng21cn/opl-link-android/releases) | Phones &amp; tablets connecting to desktop/Linux hosts | Lightweight APK (`targetSdk 35`, 16 KiB aligned, zero PRoot), Android Keystore isolation, Share Sheet attachments, encrypted offline drafts, built-in OTA updates |
| **Local Host Edition (`localHost`)** | [`app-localHost-release.apk`](https://github.com/gaofeng21cn/opl-link-android/releases) | Android tablets / power users wanting local + remote self-hosting | Everything in `base` **plus** an isolated Linux ARM64 OPL Studio runtime (`Node.js` + `Codex` + `Antigravity CLI`), embedded Tablet Studio Workbench WebView, remote access over `link.medopl.com`, and signed runtime OTA + atomic rollback |

> For iPhone, iPad, and the Relay service, see [`gaofeng21cn/opl-link`](https://github.com/gaofeng21cn/opl-link).

---

## Architecture

OPL Link Android operates seamlessly as a **remote companion to your computers**, a **standalone on-device node**, or **both at once** (allowing another phone or Cloud browser at [`remote.medopl.com`](https://remote.medopl.com) to control your tablet's local OPL App Core over `link.medopl.com`):

```mermaid
flowchart LR
    U["Android Companion UI<br/>(Phone · Foldable · Tablet)"]
    GW["OPL Gateway<br/>(Account Discovery · Service Grant)"]
    RELAY["OPL Link Routing<br/>(WebRTC P2P / TURN / WSS Relay)<br/>Noise_IK_25519_ChaChaPoly_SHA256"]
    HOST["Remote Computers<br/>(OPL Fleet Bridge · OPL App)"]
    LOCAL["On-Device Local Host Edition<br/>(PRoot ARM64 · OPL App Core · WebView)<br/>Codex · Antigravity CLI (agy)"]
    OTA["GitHub Releases OTA<br/>(SHA-256 + Cert-Pinned APK<br/>&amp; Ed25519 SSHSIG Runtime)"]

    U -->|"Scoped grant exchange"| GW
    U <-->|"End-to-end encrypted tunnel"| RELAY
    RELAY <-->|"DTLS / WSS ciphertext"| HOST
    LOCAL <-->|"Publish Tablet Host via link.medopl.com"| RELAY
    U <-->|"Direct 127.0.0.1 loopback"| LOCAL
    OTA -.->|"Self-update APK &amp; Linux runtime"| U
```

---

## Features

### Adaptive Companion Across Phone, Foldable & Tablet

- **All Computers, Harnesses, or One Host**: Browse conversations across Mac, Windows, Linux, and your Android Local Node, filter by **All**, **Codex**, **Claude Code**, or **Antigravity**, and start new threads routed to the exact owning Harness.
- **Three-State Adaptive Layouts**: Single-column phone navigation (`Compact < 600dp`), two-pane foldable navigation (`Medium 600–840dp`), and permanent three-pane cockpit (`Expanded >= 840dp`) with zero state loss across rotation, folding postures, split-screen resizing, Light/Dark themes, and `1.0x–2.0x` font scaling.
- **Fast Mobile Loading**: Opens latest turn windows immediately (`tailTurns`), paginates older turns cleanly (`beforeTurnId`), uses `gzip` JSON compression over Noise loopback, fetches oversized logs on demand (`readThreadItem`), and accelerates repeat opens via an encrypted read-through disk cache.
- **Conversation-First Controls**: Native GFM Markdown (tables, headings, copyable horizontal code blocks), collapsed reasoning/tool trace rows, mid-run steering (`steer`), active-turn interrupt (`interrupt`), and up to 5 file/image attachments (`<= 10 MiB` each).
- **Safe Approvals & Deliverables**: File-change and command approvals open in a dedicated bottom sheet displaying the exact reason, scope, and complete readable diff (`<= 64 KiB`); verified workspace file downloads (up to 256 MiB via `If-Match`) open natively or via Android Share Sheet.

### Optional On-Device OPL App Core (`localHost`)

- **Signed Linux ARM64 Runtime**: Installs verified `opl-studio-android` runtime tarballs (`Ed25519` SSHSIG manifest verification paired with single-pass streaming SHA-256 extraction) into app-private POSIX storage (`context.filesDir`).
- **Dual-Backend Execution (`Codex` + `Antigravity CLI`)**: Runs official `codex app-server` alongside native `agy` (`OPL_AGY_BIN=/opt/agy/bin/agy`) backed by one OPL Gateway account sign-in (`POST /api/opl-runtime/gateway-account-login`).
- **Remotely Reachable Tablet Node**: Automatically bridges live Android DNS (`/etc/resolv.conf`), auto-probes PRoot `seccomp` acceleration, persists `NODE_COMPILE_CACHE` across boots, pairs with `link.medopl.com`, and accepts remote sessions over the same `Noise_IK` protocol.
- **Private Storage Bridge (`DocumentsProvider` & SAF)**: Exposes local node workspaces safely to the Android Files app without executing builds or Git on `/sdcard` FUSE.

### Standalone Over-the-Air (OTA) Updates

- **In-App APK Updater (`base` & `localHost`)**: Checks GitHub Releases over an HTTPS-only host allowlist, verifies exact byte length, `SHA-256` digest, and pinned maintainer signing certificate (`PINNED_RELEASE_CERT_SHA256`), then hands off cleanly to Android's package installer.
- **Online Runtime Updater (`localHost`)**: Checks, downloads, verifies via Ed25519 SSHSIG, extracts in a single pass, and maintains a `previous` slot for atomic rollback on failure.

---

## Supported Harnesses

Each computer Host (and the optional Android `localHost` node) exposes only the capabilities each underlying Harness supports:

| Harness | Mode | Local Backing | Mobile Capabilities |
| --- | --- | --- | --- |
| **Codex / OPL App** | Read / Write | `codex app-server daemon` (`proxy --sock` / `--stdio`) | List, read, start, steer, stop, approvals, questions, model switcher, workspace files, rename, archive |
| **Claude Code (`claude`)** | Read / Write | `~/.claude/projects` + `claude -p --output-format stream-json` | List, read, start &amp; continue (`--resume`), model switch, live partial message stream, workspace files |
| **Antigravity CLI (`agy`)** | Read / Write | Official `agy acp --stdio` (`session/list`, `load`, `new`, `prompt`, `cancel`) | List, read, start &amp; continue sessions, live tool/thinking stream, stop, workspace files, CLI handoff |
| **Antigravity Desktop 2.0** | Read-Only Monitor | Read-only tail watcher over desktop `transcript.jsonl` | Live read-only monitoring, history, workspace files, and one-tap **CLI Handoff** into `antigravity-cli` |

---

## Install & Quick Start

1. **Install OPL Link on Android**:
   - **Recommended for cloud-only mobile use**: Open [`https://remote.medopl.com`](https://remote.medopl.com) in Chrome and select **Add to Home Screen**.
   - **Native APK**: Download [`app-base-release.apk`](https://github.com/gaofeng21cn/opl-link-android/releases/latest) (Remote Companion) or [`app-localHost-release.apk`](https://github.com/gaofeng21cn/opl-link-android/releases/latest) (includes Local Host runtime support) along with `SHA256SUMS.txt` from [GitHub Releases](https://github.com/gaofeng21cn/opl-link-android/releases):
     ```sh
     shasum -a 256 -c SHA256SUMS.txt --ignore-missing
     ```
2. **Start a Host** (or enable the on-device node on `localHost`):
   - On Mac/Linux, install **[OPL Fleet Bridge](https://github.com/gaofeng21cn/opl-fleet-bridge)** or launch **[One Person Lab App](https://github.com/gaofeng21cn/one-person-lab-app)**.
   - On an Android tablet running `localHost`, tap **Install / Update Runtime** then **Start Local Node**, and sign into your OPL Gateway account inside the embedded Studio Workbench.
3. **Connect Anywhere**:
   - Sign into the same OPL Gateway account inside OPL Link Android, or scan the Host's 120-second pairing QR code and confirm its public-key fingerprint.
   - Check **App Updates** directly inside Settings at any time — no USB connection required for subsequent upgrades.

---

## Privacy & Security

- **Host-Owned Truth**: Conversation databases, credentials, execution loops, and workspace permissions remain on the owning Host (desktop or isolated `localHost` POSIX sandbox). Android maintains zero competing remote history authority.
- **Scoped Cloud Exchange**: Account discovery exchanges OPL Gateway tokens at `POST https://cloud.medopl.com/api/v2/client/service-grant` for Relay-scoped grants; Gateway tokens are never sent to Relay servers.
- **End-to-End Encrypted (`Noise_IK`)**: Every transport hop establishes a `Noise_IK_25519_ChaChaPoly_SHA256` encrypted session pinned to the Host's public identity key; Relay servers forward ciphertext only.
- **Per-Host Android Keystore Isolation**: Keys and per-host bearer tokens are isolated by `serverOrigin | accountScope | hostDeviceId` inside Android Keystore.
- **No Silent Offline Replays**: Disconnections preserve drafts locally and pause writes; uncertain mutations surface an explicit state-verification banner until confirmed from the Host.
- **Cryptographic Supply-Chain Checks**: APK updates enforce HTTPS allowlist + SHA-256 + signing certificate pinning (`PINNED_RELEASE_CERT_SHA256`); ARM64 runtime updates require pinned Ed25519 SSHSIG verification and enforce strict loopback origin checks (`127.0.0.1`) with per-launch random authentication tokens.

---

## For Developers & Contributors

<details>
<summary><strong>Architecture, Build Flavors &amp; Verification Commands</strong></summary>

### Prerequisites & Locked Engineering Baseline

- **Toolchain**: JDK 21, Android SDK (`compileSdk = 35`, `targetSdk = 35`, `minSdk = 29`, primary ABI `arm64-v8a`, mandatory **16 KiB ELF page alignment** for all `.so` libraries), Node.js 22+/24+.
- **Modules**: `:app` (`base` vs `localHost` flavors), `:core:link-protocol` (pure JVM, zero `android.*` imports), `:core:link-transport` (`Noise_IK`, WebRTC `DataChannel`, `AppUpdater`), `:core:local-runtime` (`localHost` only — PRoot, SSHSIG verifier, `RuntimeOnlineUpdater`), `:feature:companion-ui` (Compose Material 3 Adaptive).
- **Icons**: Launcher resources sync directly from the official OPL Link iOS Liquid Glass icon via [`scripts/android/sync-launcher-icon.sh`](scripts/android/sync-launcher-icon.sh).

### Local Verification

```sh
export JAVA_HOME=/path/to/jdk-21
export ANDROID_HOME=/path/to/android-sdk

# 1. Validate JSON, relative doc links, protocol fixtures, and pure-JVM boundary
npm test

# 2. Run unit test suites
./gradlew :core:link-protocol:test :core:link-transport:testDebugUnitTest :core:local-runtime:testDebugUnitTest :feature:companion-ui:testDebugUnitTest

# 3. Compile both flavors
./gradlew :app:compileBaseDebugKotlin :app:compileLocalHostDebugKotlin

# 4. Build release APKs and verify 16 KiB ELF/ZIP alignment
./scripts/android/build-release.sh
```

### Engineering Documentation Index

| Document | Purpose |
| --- | --- |
| [`AGENTS.md`](AGENTS.md) | Engineering constraints, ownership boundaries, and red lines |
| [`PRODUCT.md`](PRODUCT.md) | Product entry index routing to local and upstream product SSOT |
| [`DESIGN.md`](DESIGN.md) | Palette, adaptive `WindowSizeClass` layouts, icon pipeline, and accessibility spec |
| [`docs/product.md`](docs/product.md) | Native Android product experience and Phase 2 local-node SSOT |
| [`docs/architecture.md`](docs/architecture.md) | Gradle module topology, `opl_link_studio_wire.v2` / `Noise_IK`, Keystore, and PRoot runtime design |
| [`docs/delivery-plan.md`](docs/delivery-plan.md) | Phased work packages, release gates, and evidence qualification tiers |
| [`docs/phase-0-poc-plan.md`](docs/phase-0-poc-plan.md) | Phase 0 ARM64 AVD + PRoot + Codex PoC procedures and Go/No-Go metrics |
| [`docs/testing-and-avd.md`](docs/testing-and-avd.md) | AVD profiles, unit/instrumentation suites, and physical-device test procedures |
| [`contracts/android-blueprint.json`](contracts/android-blueprint.json) | Machine-readable local engineering blueprint manifest |
| [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) | Upstream protocol/dependency pins (`WebRTC Android SDK`, `Bouncy Castle`, `Termux PRoot`) |

### Upstream Cross-Repo SSOT

- [Android Plan (`opl-link-android-plan.md`)](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/docs/product/opl-link-android-plan.md)
- [Companion Product Contract (`app-remote-companion.json`)](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion.json)
- [Companion Wire Contract (`app-remote-companion-wire.json`)](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-wire.json)
- [Internet Access Contract (`app-remote-companion-internet.json`)](https://github.com/gaofeng21cn/one-person-lab-app/blob/main/contracts/app-remote-companion-internet.json)
- [iOS &amp; Relay Reference Repo (`gaofeng21cn/opl-link`)](https://github.com/gaofeng21cn/opl-link)

</details>

---

## License

OPL Link Android is licensed under the [Apache License 2.0](./LICENSE). Third-party components retain their respective licenses in [`THIRD_PARTY_NOTICES.md`](./THIRD_PARTY_NOTICES.md) and [`licenses/`](./licenses).
