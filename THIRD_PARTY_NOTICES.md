# Third-Party Notices

This document records the pinned upstream protocol/design references and third-party dependency admission policy for `opl-link-android`.

## Pinned Protocol & Reference Origins

1. **DSH Remote v1**
   - Source: `https://github.com/liguobao/ds-harness-remote` @ `f214c5abb39434d0e8358956bfca8d4529981fee` (MIT)
   - Scope: Wire protocol semantics (`RTCH` 12-byte DataChannel header, `DSHF` 17-byte Noise fragmentation header, `Noise_IK` prologue layout, and selected ICE candidate pair classification rules). No DSH Remote UI code is included.
2. **Cross-Language Noise Interop Test Peer (`@lukeburns/clatterjs`)**
   - Package: `@lukeburns/clatterjs@1.0.0` (MIT)
   - Scope: Test-only Node peer in `fixtures/protocol/node-noise-peer.mjs`, executed exclusively during protocol verification when `OPL_NOISE_NODE_MODULE_ROOT` is configured. Never bundled in any Android APK.
   - License: [ClatterJS MIT](licenses/ClatterJS-MIT.txt)
3. **Design & Interaction References (Zero Source Copied)**
   - **DSH Go** (`https://github.com/ccch1mneyyy/dsh-Go`): Visual hierarchy, neutral palette, mobile workflow, and on-device PRoot engineering lessons studied for design reference only. No source code, trademarks, or restricted media assets are copied.
   - **Fish Pocket** (`https://github.com/imsai-sh/fish-pocket`) and **Agents Anywhere** (`https://github.com/anywhere-labs/Agents-Anywhere`): Conversation-first reading and multi-device context design references only.

## Android Dependency Admission Policy

Before shipping any third-party library or prebuilt native binary in Phase 1 or Phase 2 (for example: WebRTC Android AAR, Noise_IK crypto library, Markdown Compose renderer, ML Kit / ZXing QR scanner, or `libproot.so` + ARM64 rootfs components), the introducing PR MUST record:

1. Exact Maven/Git revision or release tag and SHA-256 checksum;
2. License identifier and full license text stored under `licenses/` (compatible with `16KB` ELF alignment for all `.so` payloads);
3. Verification that no hidden DSH agent loop, model credentials store, or unpinned remote binary downloader is introduced.

## Android WebRTC

The Android transport uses [WebRTC Android SDK](https://github.com/webrtc-sdk/android) `io.github.webrtc-sdk:android:150.7871.09` for ICE, DTLS and ordered SCTP DataChannels. The source revision is `ceabf1aaee9a83bb571fb4e27dc591cc30123832`. The AAR SHA-256 is `a8698a45acc3e796b0a37b1abc89f662527c52093f473320428e55c0ca67c905`. All three ARM64 ELF LOAD segments use 16 KiB alignment. The Android integration creates one data channel and uses the packaged JNI binary. [License and bundled third-party notices](licenses/WebRTC-Android.txt)

## WP-1.1 Gradle Dependencies

The [version catalog](gradle/libs.versions.toml) pins direct dependencies and plugins. The [verification metadata](gradle/verification-metadata.xml) records SHA-256 for their resolved artifacts and transitive dependencies. The [Wrapper properties](gradle/wrapper/gradle-wrapper.properties) pin the Gradle 8.14.6 distribution and its SHA-256.

| Component | Version | Scope and license |
| --- | --- | --- |
| Bouncy Castle `bcprov-jdk18on` | 1.87 | Pure-JVM X25519, Ed25519, and ChaCha20-Poly1305 primitives. The JAR contains zero native libraries. [MIT](licenses/BouncyCastle-MIT.txt) |
| Kotlin standard library, Gradle plugins and Compose compiler | 2.1.21 | JVM language runtime and build tooling. [Apache 2.0](licenses/Apache-2.0.txt) |
| AndroidX Activity Compose, Material 3 and Material 3 Adaptive | 1.10.1, 1.3.2 and 1.1.0 | Android shell and UI. AndroidX Graphics Path 1.0.1 supplies the ARM64 library. Both debug APKs pass ELF and ZIP 16 KiB alignment checks. [Apache 2.0](licenses/Apache-2.0.txt) |
| Kotlinx Coroutines | 1.7.3 | Transitive Android runtime dependency. [Apache 2.0](licenses/Apache-2.0.txt) |
| Android Gradle Plugin | 8.10.1 | Android build tooling. [Apache 2.0](licenses/Apache-2.0.txt) |
| JUnit and Hamcrest Core | 4.13.2 and 1.3 | JVM tests only. [EPL 1.0](licenses/JUnit-EPL-1.0.txt) and [BSD 3-Clause](licenses/Hamcrest-BSD-3-Clause.txt) |

The dependency graph supports cryptography, Android UI and build verification. The `:core:local-runtime` Android library is wired only into the `localHost` flavor and contains the private-workspace bridge, signed runtime artifact verifier, SAF importer, and PRoot lifecycle owner. The installed runtime remains gated by the Phase 0 Studio/Codex/Framework/Doze qualification described in the delivery plan.

## LocalHost PRoot launcher

The `localHost` flavor contains the ARM64 PRoot launcher and its native dependencies from the Termux main repository. These files are copied by [`scripts/local-runtime/prepare-proot-libs.sh`](scripts/local-runtime/prepare-proot-libs.sh), with each Debian archive verified against the pinned SHA-256 before extraction. The Android app never downloads these files.

| Component | Pinned archive | License |
| --- | --- | --- |
| PRoot 5.1.107.102 | `proot_5.1.107.102_aarch64.deb` · `10a394b585c2fc2b2c8502544f4e5f1be581dc8bfff79e8ba62f16207423e030` | GPL-2.0-or-later · [`licenses/Termux-Proot-GPL-2.0.txt`](licenses/Termux-Proot-GPL-2.0.txt) |
| talloc 2.5.0 | `libtalloc_2.5.0_aarch64.deb` · `556591f43bb773ad8777e1a29522640866a55f95dab71914418b94a8c58ad5a7` | LGPL-3.0-or-later · [`licenses/Termux-LGPL-3.0.txt`](licenses/Termux-LGPL-3.0.txt) |
| android-shmem 0.7 | `libandroid-shmem_0.7_aarch64.deb` · `0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6` | BSD-3-Clause · [`licenses/Termux-BSD-3-Clause.txt`](licenses/Termux-BSD-3-Clause.txt) |

The committed ARM64 files are verified again by the APK checker for AArch64 and 16 KiB-compatible ELF LOAD segments.
