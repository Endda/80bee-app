# Security audit (2026-12-20, base 92b1067)

## Status
- Base: 5931266
- Status: complete. Items 1-10 done 2026-12-21. Open debt moved to debt.md; the manual checks below still need real devices.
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
- libadb refuses AUTH and CNXN before TLS when the target API is 30+, which is what wireless mode always sets. This also rules out plain `adb tcpip` targets; wireless mode only supports Wireless debugging (Android 11+).

## Debt
Moved to debt.md #7-10.

## Manual checks
- [ ] Run the Home Assistant deploy against a device with Termux: it should run `/data/local/tmp/setup_ha.sh` (AOSP SELinux policy allows the read; not tried in Termux itself).
- [ ] OTG: connect a phone that hasn't trusted this one, wait a minute, then accept the prompt: it should still connect.

## Before next release
Items 1-3 (Magisk APK signer check, libadb `maxData` clamp, Home Assistant installer) - done 2026-12-21 (detail in security-audit-archive.md).

## Hardening (DoS from a malicious target/peer; crash or hang, no data exposure)
Items 4-6 (shell output cap, pairing and connection timeouts) - done 2026-12-21 (detail in security-audit-archive.md).
Items 7-10 (AUTH token length, TLS required on wireless, fastboot size check, package names before `pm compile`) - done 2026-12-21 (detail in security-audit-archive.md).

## Checked and fine
Manifest: only the launcher activity and the Shizuku provider are exported; the provider is guarded by `INTERACT_ACROSS_USERS_FULL`. Backups are fully off. The USB-permission receiver is `RECEIVER_NOT_EXPORTED`, and its mutable PendingIntent has an explicit package. Release builds strip v/d/i logs. Shell inputs are checked: package-name regex, DNS-host regex, DPI range, single-quoted remote paths. Sideload zip blocks zip-slip and caps entry count and size. Magisk component names are fixed. Pull respects `maxBytes`. The ADB key is 2048-bit RSA in private `filesDir` and never logged. Pairing is bound to TLS through exported keying material, and the QR secrets use SecureRandom. mDNS results are matched to the host the user entered. CI: actions pinned to SHAs, `persist-credentials: false`, minimal permissions, signing material deleted before the third-party release step. No keys in git history.
