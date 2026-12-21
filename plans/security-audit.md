# Security audit (2026-12-20, base 92b1067)

## Status
- Base: 146be5e
- Items 1-6 done 2026-12-21. Next: hardening #7 (AUTH token length) and #8 (plaintext CNXN on wireless).
- Verify: `./gradlew testDebugUnitTest lintDebug --quiet`

## Reuse map
- `apkSignerSha256` - features/FeatureUtils.kt - verified signer cert hashes of an APK file
- `AdbProtocol.clampPeerMaxData` - libadb - bounds the peer's CNXN max data
- `AdbStreamOps.withStream` / `IdleTimeoutPort` - connection/AdbStreamOps.kt - every ADB stream goes through it; fails after 10 min with no read or write
- `AdbStreamOps.readShellOutput` - connection/AdbStreamOps.kt - shell output capped at `MAX_SHELL_OUTPUT_BYTES`

## Decisions
- A Magisk APK with any other signer is blocked, with no "unofficial build" override.
- Shell output past 1 MiB fails instead of being truncated, because callers would act on a partial package list.
- The stream idle limit is 10 min and counts reads and writes, because installs and `pm compile` stay silent for minutes and uploads print nothing.
- OTG waits 2 min for CNXN, since the user may have to accept the USB debugging prompt first.

## Debt
- [ ] features/DeviceTweaksController.kt `TYPE_HA_COMMAND_IF_TERMUX_FOCUSED` - prints TYPED even if `input` fails (e.g. injection refused under Shizuku) -> surface `input`'s error output
- [ ] connection/AdbStreamOps.kt `readShellOutput` - decodes UTF-8 per chunk, so a character split across two chunks is garbled -> decode incrementally
- [ ] adblib and libadb `AdbStream.addPayload` - acknowledges data before it is read, so the queue of an open stream is unbounded if the reader is slow (e.g. a pull to slow storage) -> send OKAY after the reader takes the data
- [ ] libadb `AdbConnection.sendPacket` - a socket write has no timeout and holds `mLock`, so a peer that stops reading TCP also blocks the idle watchdog's close -> close the connection on idle expiry

## Manual checks
- [ ] Run the Home Assistant deploy against a device with Termux: it should run `/data/local/tmp/setup_ha.sh` (AOSP SELinux policy allows the read; not tried in Termux itself).
- [ ] OTG: connect a phone that hasn't trusted this one, wait a minute, then accept the prompt: it should still connect.

## Before next release
Items 1-3 (Magisk APK signer check, libadb `maxData` clamp, Home Assistant installer) - done 2026-12-21 (detail in security-audit-archive.md).

## Hardening (DoS from a malicious target/peer; crash or hang, no data exposure)
Items 4-6 (shell output cap, pairing and connection timeouts) - done 2026-12-21 (detail in security-audit-archive.md).
7. The AUTH token is signed whatever its length (adblib `AdbCrypto.java:209`, libadb `AndroidPubkey.java:89`). Reject unless it is 20 bytes, as adb does.
8. libadb accepts a plaintext CNXN with no STLS on wireless (`AdbConnection.java:323`). Refuse it when `!mIsTls` on wireless.
9. Fastboot `DATA` reply size isn't compared with the requested size (`connection/FastbootUsbClient.kt:135`).
10. `features/BackgroundOperationCoordinator.kt:79` puts package names from `pm list packages` into `pm compile` without `PackageDatabase.isValidPackageName` (every other path checks it).

## Checked and fine
Manifest: only the launcher activity and the Shizuku provider are exported; the provider is guarded by `INTERACT_ACROSS_USERS_FULL`. Backups are fully off. The USB-permission receiver is `RECEIVER_NOT_EXPORTED`, and its mutable PendingIntent has an explicit package. Release builds strip v/d/i logs. Shell inputs are checked: package-name regex, DNS-host regex, DPI range, single-quoted remote paths. Sideload zip blocks zip-slip and caps entry count and size. Magisk component names are fixed. Pull respects `maxBytes`. The ADB key is 2048-bit RSA in private `filesDir` and never logged. Pairing is bound to TLS through exported keying material, and the QR secrets use SecureRandom. mDNS results are matched to the host the user entered. CI: actions pinned to SHAs, `persist-credentials: false`, minimal permissions, signing material deleted before the third-party release step. No keys in git history.
