# Isolated Android Relay Integration Test

`scripts/android-link-live-test.sh` starts a temporary TLS Relay and the real OPL Link Host implementation in a private temporary directory. It connects an Antigravity Desktop transcript adapter to that Host, enrolls an Android client, and performs a read-only `bootstrap`, thread listing, and thread read over the Android WSS, Noise IK, and Host loopback paths. The test checks the Android capability guard rejects starting a turn on the read-only Harness.

The same Host also exposes a fixture-only writable Harness backed by an isolated workspace. Android uploads a 300 KB text attachment in managed chunks, sends the returned `uploadId` reference through the Host staging path, and verifies that the fixture adapter receives the staged file with the expected size and SHA-256. It also downloads a 1.1 MB fixture file through multiple `GET /api/link/download` ranges, exercising `If-Match` after the first range, then verifies the downloaded size and SHA-256. This only invokes the temporary fixture adapter and does not submit a turn to Antigravity Desktop.

The Relay binds to `127.0.0.1` on an ephemeral port. The script forwards only that port to the connected ARM64 AVD with `adb reverse`. Android's normal hostname verifier still checks the test certificate's `link.medopl.com` SAN. A trust manager inside the instrumentation test accepts only the exact, temporary self-signed fixture certificate. This certificate and the invitation credentials are kept in the temporary state directory and removed after a successful run.

The script rebuilds `host/` and `service/` from the neighboring `opl-link` checkout before starting the fixture. Set `OPL_LINK_DIRECTORY` when that checkout is stored elsewhere. Start a Xiaomi-profiled ARM64 API 35 emulator first, then run:

```sh
./scripts/android-link-live-test.sh
```

If verification fails, the script leaves the temporary service and Gradle logs in the printed directory for diagnosis. Its invitation is bound to the temporary Host, and the test does not submit or replay turns.
