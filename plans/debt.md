# Debt
Verify: `./gradlew testDebugUnitTest lintDebug --quiet`

## Open
- [ ] 1. libadb/.../AdbConnection.java:~544 - every IOException after STLS maps to "pairing required", including timeouts and Wi-Fi drops -> once Phase 2 shows the error, narrow it to TLS alerts, EOF and connection reset (check what adbd actually sends on device). Â· size S Â· from wireless-adb 2026-12-14
- [ ] 2. app/.../features/WirelessController.kt:62 - `pairWithQr` uses `service.hosts.first()`. On an API 30-33 host the legacy resolver gives one address, maybe IPv6 link-local with `%wlan0`, so pairing or the connect-port match may fail and the user lands in the port dialog -> check on an API 30-33 host. If it fails, strip the scope id or look up an IPv4 address. Â· size S Â· from wireless-adb 2026-12-14
- [ ] 3. app/.../connection/WirelessConnectionManager.kt `requireConnectedClient` - a stale failing command calls `markDroppedIfConnected` (which now closes the socket) without `lifecycleMutex`, so in a narrow window it could drop a just-re-established connection -> tag each connect with a generation and only drop if it still matches. Â· size M Â· from wireless-adb 2026-12-14

## Done
- [x] 4. Hoisted Bouncy Castle version into root `extra["bouncyCastleVersion"]` (build.gradle.kts:7) - 2026-12-14
