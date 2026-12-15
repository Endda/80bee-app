# Debt
Verify: `./gradlew testDebugUnitTest lintDebug --quiet`

## Open
- [ ] 1. libadb/.../AdbConnection.java:~544 - every IOException after STLS maps to "pairing required", including timeouts and Wi-Fi drops -> once Phase 2 shows the error, narrow it to TLS alerts, EOF and connection reset (check what adbd actually sends on device). Â· size S Â· from wireless-adb 2026-12-14
- [ ] 2. app/.../features/WirelessController.kt:62 - `pairWithQr` uses `service.hosts.first()`. On an API 30-33 host the legacy resolver gives one address, maybe IPv6 link-local with `%wlan0`, so pairing or the connect-port match may fail and the user lands in the port dialog -> check on an API 30-33 host. If it fails, strip the scope id or look up an IPv4 address. Â· size S Â· from wireless-adb 2026-12-14
- [ ] 5. app/.../connection/WirelessConnectionManager.kt `disconnect()` / `close()` - call `markDisconnected` outside `stateLock`; harmless today (result is Disconnected either way) -> route every connection-state write through `stateLock` so there is one rule · size S · from debt #3 review 2026-12-14

## Done
- [x] 3. Wireless drop guarded by `connectGeneration` + `stateLock`, so a stale failing command can no longer drop a newer connection - 2026-12-14
- [x] 4. Hoisted Bouncy Castle version into root `extra["bouncyCastleVersion"]` (build.gradle.kts:7) - 2026-12-14
