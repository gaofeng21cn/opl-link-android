# Third-Party Notices

This document records the pinned upstream protocol/design references and third-party dependency admission policy for `opl-link-android`.

## Pinned Protocol & Reference Origins

1. **DSH Remote v1**
   - Source: `https://github.com/liguobao/ds-harness-remote` @ `f214c5abb39434d0e8358956bfca8d4529981fee` (MIT)
   - Scope: Wire protocol semantics (`RTCH` 12-byte DataChannel header, `DSHF` 17-byte Noise fragmentation header, `Noise_IK` prologue layout, and selected ICE candidate pair classification rules). No DSH Remote UI code is included.
2. **Cross-Language Noise Interop Test Peer (`@lukeburns/clatterjs`)**
   - Package: `@lukeburns/clatterjs@1.0.0` (MIT)
   - Scope: Test-only Node peer in `fixtures/protocol/node-noise-peer.mjs`, executed exclusively during protocol verification when `OPL_NOISE_NODE_MODULE_ROOT` is configured. Never bundled in any Android APK.
3. **Design & Interaction References (Zero Source Copied)**
   - **DSH Go** (`https://github.com/ccch1mneyyy/dsh-Go`): Visual hierarchy, neutral palette, mobile workflow, and on-device PRoot engineering lessons studied for design reference only. No source code, trademarks, or restricted media assets are copied.
   - **Fish Pocket** (`https://github.com/imsai-sh/fish-pocket`) and **Agents Anywhere** (`https://github.com/anywhere-labs/Agents-Anywhere`): Conversation-first reading and multi-device context design references only.

## Android Dependency Admission Policy

`opl-link-android` is currently in `bootstrap_ssot_ready` stage with no Gradle dependencies added yet. Before shipping any third-party library or prebuilt native binary in Phase 1 or Phase 2 (for example: WebRTC Android AAR, Noise_IK crypto library, Markdown Compose renderer, ML Kit / ZXing QR scanner, or `libproot.so` + ARM64 rootfs components), the introducing PR MUST record:

1. Exact Maven/Git revision or release tag and SHA-256 checksum;
2. License identifier and full license text stored under `licenses/` (compatible with `16KB` ELF alignment for all `.so` payloads);
3. Verification that no hidden DSH agent loop, model credentials store, or unpinned remote binary downloader is introduced.
