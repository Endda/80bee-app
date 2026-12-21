# Debt
Verify: `./gradlew testDebugUnitTest lintDebug --quiet`

## Open
- [ ] 1. libadb/.../AdbConnection.java:~544 - every IOException after STLS maps to "pairing required", including timeouts and Wi-Fi drops -> once Phase 2 shows the error, narrow it to TLS alerts, EOF and connection reset (check what adbd actually sends on device). · size S · from wireless-adb 2026-12-14
- [ ] 2. app/.../features/WirelessController.kt:62 - `pairWithQr` uses `service.hosts.first()`. On an API 30-33 host the legacy resolver gives one address, maybe IPv6 link-local with `%wlan0`, so pairing or the connect-port match may fail and the user lands in the port dialog -> check on an API 30-33 host. If it fails, strip the scope id or look up an IPv4 address. · size S · from wireless-adb 2026-12-14
- [ ] 7. features/DeviceTweaksController.kt `TYPE_HA_COMMAND_IF_TERMUX_FOCUSED` - prints TYPED even if `input` fails (e.g. injection refused under Shizuku) -> surface `input`'s error output · size S · from security-audit 2026-12-21
- [ ] 11. libadb `AdbConnection.lockForWriting` - the write lock is unfair and `AdbStream.write` retakes it per packet, so one large write lasting over 15 s could starve another sender and close a healthy connection (unlikely: the app writes 4096-byte chunks that each wait for OKAY) -> fair `ReentrantLock(true)`, and note that the untimed `tryLock()` still barges · size S · from debt #10 2026-12-21
- [ ] 12. libadb `AdbStream.read` - BUG, confirmed with a throwaway test: if the peer's CLSE arrives while data is still queued (`mPendingClose`), the read after the last chunk waits forever instead of ending, so the command hangs until the 10 min idle timeout. More likely with a slow reader, e.g. a pull -> stop waiting once `mPendingClose` is set and the queue is empty, and add a test (addPayload, `notifyClose(true)`, read to the end) · size S · from debt #9 2026-12-21

## Done
- [x] 9. Streams hold back OKAY once 8 packets are unread, until the reader catches up; a peer that sends anyway is disconnected. Not "OKAY only after each read", because `pushFile` never reads its stream - 2026-12-21
- [x] 10. A sender waits at most 15 s for the libadb write lock, then closes the socket (not on idle expiry, so a healthy connection survives a silent command) - 2026-12-21
- [x] 8. Shell output is decoded with `Utf8ChunkDecoder`, so split characters stay whole - 2026-12-21
- [x] 6. Extracted `markConnecting()` / `markConnected(): Int` next to `markDisconnected()`; all connection-state writes now live in those three helpers - 2026-12-14
- [x] 5. `markDisconnected()` now takes `stateLock`, and `connect()`'s failure path uses it, so every connection-state write goes through the lock - 2026-12-14
- [x] 3. Wireless drop guarded by `connectGeneration` + `stateLock`, so a stale failing command can no longer drop a newer connection - 2026-12-14
- [x] 4. Hoisted Bouncy Castle version into root `extra["bouncyCastleVersion"]` (build.gradle.kts:7) - 2026-12-14
