<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/branding/opl-link-logo-dark.webp" />
    <source media="(prefers-color-scheme: light)" srcset="assets/branding/opl-link-logo.webp" />
    <img src="assets/branding/opl-link-logo.webp" alt="OPL Link Android logo" width="132" decoding="async" />
  </picture>
</p>

<p align="center">
  <a href="./README.md"><strong>English</strong></a> | <a href="./README.zh-CN.md">中文</a>
</p>

> [!IMPORTANT]
> **Repository Consolidated & Archived**: OPL Link Android (`cn.onepersonlab.opl.link`) has been consolidated into the unified tri-platform monorepo **[`gaofeng21cn/opl-link`](https://github.com/gaofeng21cn/opl-link)** (`android/`), sharing the isomorphic `web/` SPA + `Noise_IK` + WebRTC core with Web (`https://link.medopl.com`) and iOS. New releases (`v0.5.0-beta.1`+) and OTA updates are published from [`gaofeng21cn/opl-link`](https://github.com/gaofeng21cn/opl-link/releases).

<h1 align="center">OPL Link Android</h1>

<p align="center"><strong>Pure End-to-End Encrypted Android Remote Companion for One Person Lab</strong></p>
<p align="center">Continue live desktop, Linux &amp; tablet OPL App sessions · Adaptive Phone / Foldable / Tablet UI · Store-compliant (`base`) · `Noise_IK` E2EE</p>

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

OPL Link Android brings your **[One Person Lab](https://github.com/gaofeng21cn/one-person-lab-app)** workflows to Android phones, foldables, and tablets as a fast, lightweight, store-compliant **pure remote companion** (`cn.onepersonlab.opl.link`). Connect securely over **`link.medopl.com`** (`Noise_IK` + WebRTC P2P / TURN / WSS Relay) to Macs, Windows PCs, and Linux hosts running **[OPL Fleet Bridge](https://github.com/gaofeng21cn/opl-fleet-bridge)** or **[One Person Lab App](https://github.com/gaofeng21cn/one-person-lab-app)** — including Android tablets running the standalone fullscreen **[One Person Lab Android](https://github.com/gaofeng21cn/one-person-lab-app/tree/main/android)** app (`cn.onepersonlab.opl`).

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
      Self-updating signed APKs (SHA-256 + release-cert pinned, rate-limit-resilient Atom fallback) over `Noise_IK_25519_ChaChaPoly_SHA256` — no USB cable needed after first install.
    </td>
  </tr>
</table>

---

## Choose Your Android Experience

| Option | Distribution | Best For | Key Capabilities |
| --- | --- | --- | --- |
| **Cloud Web PWA** | **[`https://remote.medopl.com`](https://remote.medopl.com)** (Add to Home Screen) | Instant zero-install access synced with mainline | Remote Cockpit, WebRTC P2P/TURN/WSS Relay, `Noise_IK` encryption in browser, multi-Harness directory |
| **Native Remote Companion (`app-base-release.apk`)** | [`app-base-release.apk`](https://github.com/gaofeng21cn/opl-link-android/releases) | Phones, foldables &amp; tablets remotely controlling desktop/Linux/tablet OPL hosts | Pure store-compliant APK (`targetSdk 35`, 16 KiB aligned, zero PRoot), Android Keystore isolation, OPL Gateway quota/usage view, Share Sheet attachments, encrypted offline drafts, built-in OTA updates |
| **Standalone Tablet/Desktop Host (`One Person Lab`)** | **[`one-person-lab-app/android/`](https://github.com/gaofeng21cn/one-person-lab-app/tree/main/android)** | Running the full OPL Studio core (`Codex` + `Antigravity`) natively on Android tablet hardware | Separate app (`cn.onepersonlab.opl`), 100% fullscreen WebUI, Ed25519 SSHSIG Linux ARM64 runtime + OTA + rollback, controllable remotely from **OPL Link Android** via `link.medopl.com` |

> For iPhone, iPad, and the Relay service, see [`gaofeng21cn/opl-link-ios`](https://github.com/gaofeng21cn/opl-link-ios).

---

## Architecture

OPL Link Android stays strictly clean as a **pure remote client** communicating over end-to-end encrypted `Noise_IK` tunnels with your Macs, Linux servers, or an Android tablet running the separate **[One Person Lab Android](https://github.com/gaofeng21cn/one-person-lab-app/tree/main/android)** host:

```mermaid
flowchart LR
    U["OPL Link Android<br/>(Phone · Foldable · Tablet)"]
    GW["OPL Gateway<br/>(Profile · Quota · Device Discovery)"]
    RELAY["OPL Link Routing<br/>(WebRTC P2P / TURN / WSS Relay)<br/>Noise_IK_25519_ChaChaPoly_SHA256"]
    HOST["Desktop / Linux Hosts<br/>(OPL Fleet Bridge · OPL App)"]
    PAD["Standalone Tablet Host<br/>(One Person Lab Android · cn.onepersonlab.opl)"]
    OTA["GitHub Releases OTA<br/>(SHA-256 + Cert-Pinned APK)"]

    U -->|"Scoped grant exchange"| GW
    U <-->|"End-to-end encrypted tunnel"| RELAY
    RELAY <-->|"DTLS / WSS ciphertext"| HOST
    RELAY <-->|"DTLS / WSS ciphertext"| PAD
    OTA -.->|"Self-update APK"| U
```

---

## Features

### Adaptive Companion Across Phone, Foldable & Tablet

- **All Computers, Harnesses, or One Host**: Browse conversations across Mac, Windows, Linux, and your Android Local Node, filter by **All**, **Codex**, **Claude Code**, or **Antigravity**, and start new threads routed to the exact owning Harness.
- **Three-State Adaptive Layouts**: Single-column phone navigation (`Compact < 600dp`), two-pane foldable navigation (`Medium 600–840dp`), and permanent three-pane cockpit (`Expanded >= 840dp`) with zero state loss across rotation, folding postures, split-screen resizing, Light/Dark themes, and `1.0x–2.0x` font scaling.
- **Fast Mobile Loading**: Opens latest turn windows immediately (`tailTurns`), paginates older turns cleanly (`beforeTurnId`), uses `gzip` JSON compression over Noise loopback, fetches oversized logs on demand (`readThreadItem`), and accelerates repeat opens via an encrypted read-through disk cache.
- **Conversation-First Controls**: Native GFM Markdown (tables, headings, copyable horizontal code blocks), collapsed reasoning/tool trace rows, mid-run steering (`steer`), active-turn interrupt (`interrupt`), and up to 5 file/image attachments (`<= 10 MiB` each).
- **Safe Approvals & Deliverables**: File-change and command approvals open in a dedicated bottom sheet displaying the exact reason, scope, and complete readable diff (`<= 64 KiB`); verified workspace file downloads (up to 256 MiB via `If-Match`) open natively or via Android Share Sheet.

### Standalone Over-the-Air (OTA) Updates

- **In-App APK Updater (`app-base-release.apk`)**: Checks GitHub Releases over an HTTPS-only host allowlist (with rate-limit-resilient `releases.atom` + `expanded_assets` fallback), verifies exact byte length, `SHA-256` digest, and pinned maintainer signing certificate (`PINNED_RELEASE_CERT_SHA256`), then hands off cleanly to Android's package installer.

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
   - **Native APK**: Download [`app-base-release.apk`](https://github.com/gaofeng21cn/opl-link-android/releases/latest) along with `SHA256SUMS.txt` from [GitHub Releases](https://github.com/gaofeng21cn/opl-link-android/releases):
     ```sh
     shasum -a 256 -c SHA256SUMS.txt --ignore-missing
     ```
2. **Start a Host**:
   - On Mac/Linux, install **[OPL Fleet Bridge](https://github.com/gaofeng21cn/opl-fleet-bridge)** or launch **[One Person Lab App](https://github.com/gaofeng21cn/one-person-lab-app)**.
   - On an Android tablet, install standalone **[One Person Lab Android](https://github.com/gaofeng21cn/one-person-lab-app/tree/main/android)** and enable cross-device remote access.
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
- **Modules**: `:app` (`base` pure remote APK), `:core:link-protocol` (pure JVM, zero `android.*` imports), `:core:link-transport` (`Noise_IK`, WebRTC `DataChannel`, `AppUpdater`), `:feature:companion-ui` (Compose Material 3 Adaptive).
- **Icons**: Launcher resources sync directly from the official OPL Link iOS Liquid Glass icon via [`scripts/android/sync-launcher-icon.sh`](scripts/android/sync-launcher-icon.sh).

### Local Verification

```sh
export JAVA_HOME=/path/to/jdk-21
export ANDROID_HOME=/path/to/android-sdk

# 1. Validate JSON, relative doc links, protocol fixtures, and pure-JVM boundary
npm test

# 2. Run unit test suites
./gradlew :core:link-protocol:test :core:link-transport:testDebugUnitTest :feature:companion-ui:testDebugUnitTest

# 3. Compile pure remote debug APK
./gradlew :app:assembleBaseDebug

# 4. Build signed release APK and verify zero-PRoot & 16 KiB ELF/ZIP alignment
./scripts/android/build-release.sh
```

> Release automation: on-demand GitHub Releases (`v*` tags + `.github/workflows/release-android.yml`) build and verify `app-base-release.apk` + `SHA256SUMS.txt`. In-app OTA updates verify HTTPS allowlists (`github.com`, `objects.githubusercontent.com`, `release-assets.githubusercontent.com`, `dl.medopl.com`), SHA-256 digests, and pinned APK signing certificates.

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
- [iOS &amp; Relay Reference Repo (`gaofeng21cn/opl-link-ios`)](https://github.com/gaofeng21cn/opl-link-ios)

</details>

---

## License

OPL Link Android is licensed under the [Apache License 2.0](./LICENSE). Third-party components retain their respective licenses in [`THIRD_PARTY_NOTICES.md`](./THIRD_PARTY_NOTICES.md) and [`licenses/`](./licenses).
