# Security audit (2026-12-20, base 92b1067)

## Status
- Base: 92b1067
- Items 1-3 done 2026-12-21. Next: the hardening list, starting with #4.
- Verify: `./gradlew testDebugUnitTest lintDebug --quiet`

## Reuse map
- `apkSignerSha256` - features/FeatureUtils.kt - verified signer cert hashes of an APK file
- `AdbProtocol.clampPeerMaxData` - libadb - bounds the peer's CNXN max data

## Decisions
- A Magisk APK with any other signer is blocked, with no "unofficial build" override.

## Debt
- [ ] features/DeviceTweaksController.kt `TYPE_HA_COMMAND_IF_TERMUX_FOCUSED` - prints TYPED even if `input` fails (e.g. injection refused under Shizuku) -> surface `input`'s error output

## Manual checks
- [ ] Run the Home Assistant deploy against a device with Termux: it should run `/data/local/tmp/setup_ha.sh` (AOSP SELinux policy allows the read; not tried in Termux itself).

## Before next release
Items 1-3 (Magisk APK signer check, libadb `maxData` clamp, Home Assistant installer) - done 2026-12-21 (detail in security-audit-archive.md).

## Hardening (DoS from a malicious target/peer; crash or hang, no data exposure)
4. Shell output is unbounded: `connection/AdbStreamOps.kt:66-70` (`readStreamText`) and the live line buffer at `:131-139`. Cap at ~1 MiB.
5. Pairing socket has no connect or read timeout: `libadb/.../PairingConnectionCtx.java:112`. It holds `mLock` and `lifecycleMutex`, so a silent peer wedges wireless until the app is killed. Use `connect(addr, 10s)` plus `setSoTimeout(15s)`.
6. OPEN/CNXN waits and shell reads have no timeout: adblib `AdbConnection.java:263,307`; libadb `AdbConnection.java:501,511`; `AdbStreamOps.kt:72-77`.
7. The AUTH token is signed whatever its length (adblib `AdbCrypto.java:209`, libadb `AndroidPubkey.java:89`). Reject unless it is 20 bytes, as adb does.
8. libadb accepts a plaintext CNXN with no STLS on wireless (`AdbConnection.java:323`). Refuse it when `!mIsTls` on wireless.
9. Fastboot `DATA` reply size isn't compared with the requested size (`connection/FastbootUsbClient.kt:135`).
10. `features/BackgroundOperationCoordinator.kt:79` puts package names from `pm list packages` into `pm compile` without `PackageDatabase.isValidPackageName` (every other path checks it).

## Checked and fine
Manifest: only the launcher activity and the Shizuku provider are exported; the provider is guarded by `INTERACT_ACROSS_USERS_FULL`. Backups are fully off. The USB-permission receiver is `RECEIVER_NOT_EXPORTED`, and its mutable PendingIntent has an explicit package. Release builds strip v/d/i logs. Shell inputs are checked: package-name regex, DNS-host regex, DPI range, single-quoted remote paths. Sideload zip blocks zip-slip and caps entry count and size. Magisk component names are fixed. Pull respects `maxBytes`. The ADB key is 2048-bit RSA in private `filesDir` and never logged. Pairing is bound to TLS through exported keying material, and the QR secrets use SecureRandom. mDNS results are matched to the host the user entered. CI: actions pinned to SHAs, `persist-credentials: false`, minimal permissions, signing material deleted before the third-party release step. No keys in git history.
