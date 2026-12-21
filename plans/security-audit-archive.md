# Security audit archive

Items 1-3, done 2026-12-21. Signer lookup checked on API 26, 28 and 36 emulators: the official v31.1 APK gives the pinned cert, a tampered copy gives nothing. On API 28, `GET_SIGNING_CERTIFICATES` alone returns no signer, so `GET_SIGNATURES` has to stay.

## Before next release
1. **The Magisk APK is never authenticated.** `features/MagiskPatcherController.kt` (`extractMagiskComponentsFresh`, `installMagiskApk`) and `MagiskPatcherHelper.extractMagiskComponents` take any user-chosen APK. `boot_patch.sh` and its binaries from that APK run on the target and get flashed into boot, so a fake "Magisk" means persistent root malware. Fix: check the APK's signing cert (`getPackageArchiveInfo` with `GET_SIGNING_CERTIFICATES`, or `GET_SIGNATURES` below API 28) against the official Magisk cert SHA-256. Block on a mismatch; at minimum, require an explicit "unofficial build" confirmation.
2. **libadb trusts the peer's CNXN `maxData`.** In `libadb/.../AdbConnection.java:326`, `mMaxData = msg.arg1` is used as the allocation limit in `AdbProtocol.java:414` and `AdbStream.java:69`. A value of 0x7FFFFFFF causes an `OutOfMemoryError` (not caught by `catch (Exception)`), which crashes the app; a value of 0 makes `AdbStream.write` spin forever. Wireless peers aren't authenticated, so a LAN MITM can do this too. Fix: `Math.max(1, Math.min(msg.arg1, MAX_PAYLOAD_V3))`.
3. **Home Assistant installer** (`features/DeviceTweaksController.kt:306-366`):
   - It sets Termux `allow-external-apps=true`, which the script doesn't need. That widens Termux's attack surface for good. Drop it.
   - It stages the script in `/sdcard/Download`, which any storage-privileged app can rewrite before `bash` runs it (2 s gap, or later when the user re-runs it). Fix: stage it somewhere other apps can't write and pipe it in, or verify a hash before running.
   - `input text … ; keyevent 66` types and submits into whatever window has focus if Termux didn't come to the front.

## Hardening items 4-6 (done 2026-12-21)
4. Shell output is unbounded: `connection/AdbStreamOps.kt:66-70` (`readStreamText`) and the live line buffer at `:131-139`. Cap at ~1 MiB.
5. Pairing socket has no connect or read timeout: `libadb/.../PairingConnectionCtx.java:112`. It holds `mLock` and `lifecycleMutex`, so a silent peer wedges wireless until the app is killed. Use `connect(addr, 10s)` plus `setSoTimeout(15s)`.
6. OPEN/CNXN waits and shell reads have no timeout: adblib `AdbConnection.java:263,307`; libadb `AdbConnection.java:501,511`; `AdbStreamOps.kt:72-77`.

As built: cap and idle watchdog in `AdbStreamOps.kt`; connect and OPEN deadlines in both `AdbConnection.java` files; connect and read timeouts in `PairingConnectionCtx.java`, which now also closes its socket when the handshake fails. libadb's `open()` could lose the reply if it arrived before `wait()`; fixed with `isOpened()`. Its CNXN wait was already limited to 15 s by the manager. Tests: `AdbStreamOpsTest`, `SilentPeerTest`, `AdbStreamAndConnectionTest`.

## Hardening items 7-10 (done 2026-12-21)
7. The AUTH token is signed whatever its length (adblib `AdbCrypto.java:209`, libadb `AndroidPubkey.java:89`). Reject unless it is 20 bytes, as adb does.
8. libadb accepts a plaintext CNXN with no STLS on wireless (`AdbConnection.java:323`). Refuse it when `!mIsTls` on wireless.
9. Fastboot `DATA` reply size isn't compared with the requested size (`connection/FastbootUsbClient.kt:135`).
10. `features/BackgroundOperationCoordinator.kt:79` puts package names from `pm list packages` into `pm compile` without `PackageDatabase.isValidPackageName` (every other path checks it).

As built: length checks in `AdbCrypto.signAdbTokenPayload` and `AndroidPubkey.adbAuthSign`; `requireTlsIfExpected` in libadb `AdbConnection.java` covers AUTH as well as CNXN, so an unencrypted peer gets no signature either; size check in `FastbootUsbClient.flashImage`; filter in `startCompile`. Unit tests cover each one; not tried on real devices.
