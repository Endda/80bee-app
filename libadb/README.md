# libadb (vendored)

A modified copy of [libadb-android](https://github.com/MuntashirAkon/libadb-android) by Muntashir Al-Islam,
tag `3.1.1` (commit `c849886ebc6d48e7b46d967e78a6bb65c90c3b74`). 80bee uses it for Wireless debugging:
pairing and the TLS connection to adbd. OTG uses the separate `adblib` module.

Upstream is licensed GPL-3.0-or-later OR Apache-2.0, and four files also carry BSD-3-Clause (see each
file's SPDX line). The license texts are in `COPYING` and `LICENSES/`.

## Changes from upstream (2026-12-14)

- **TLS on Bouncy Castle instead of Conscrypt.** New `AdbTls.java` replaces `SslUtils.java`. It runs the
  TLS 1.3 handshake and the keying-material exporter with Bouncy Castle's pure-Java TLS. Upstream needed the
  bundled Conscrypt (about 11 MB of native code across 4 ABIs) or the hidden platform Conscrypt (Android 10+).
  `PairingConnectionCtx.java` and `AdbConnection.java` call it. "Pairing required" is now detected from the
  TLS alert adbd sends, rather than from Conscrypt's error text.
- **No certificate trust manager.** adbd's self-signed certificate is accepted in `AdbTls`, as upstream did,
  but without an accept-all `X509TrustManager`.
- **The key survives a disconnect.** `AdbConnection.close()` no longer destroys the private key, because
  80bee reuses one key for every reconnect and for OTG. `AbsAdbConnectionManager.close()` still does.
- **Atomic stream ids.** `AdbConnection.mLastLocalId` is an `AtomicInteger`. 80bee's liveness ping calls
  `AdbConnection.open()` without the manager's lock, which used to serialize id allocation.
- **Bounded peer max data.** The size a peer announces in its CNXN message goes through
  `AdbProtocol.clampPeerMaxData` in `AdbConnection`. Upstream used it as is, so a huge value ran out of memory
  and 0 made `AdbStream.write` loop forever.
- **Bounded waits.** Pairing and connecting give up on a silent peer (10 s to connect the socket, 15 s per pairing
  read), and `AdbConnection.open()` waits at most 15 s for the reply. Upstream's `open()` could also miss a reply
  that arrived before it started waiting, and hang; `AdbStream.isOpened()` fixes that.
- **Stuck writes end the connection.** `AdbConnection.sendPacket` waits at most 15 s for another write to finish, then
  closes the socket. Upstream waited without limit, so if the peer stopped reading, closing a stream hung too.
- **Closed streams drop data.** `AdbStream.addPayload` ignores data for a closed stream, so a peer that keeps
  sending after our CLSE can't fill memory.
- **Slow readers pause the peer.** Once 8 packets are unread, `AdbStream` holds back the OKAY until the reader catches
  up, and a peer that sends anyway is disconnected. Upstream always sent it at once, so the queue had no limit.
- **Reads and writes end after a late close.** If the peer closes a stream while data is still queued, `AdbStream.read`
  returns that data and then -1, and `AdbStream.write` fails at once. Upstream waited forever in both.
  The write lock is also fair now, so one long write can't starve other senders.
- **Removed:** `android/AdbMdns.java` and `android/AndroidUtils.java` (80bee does its own discovery), the
  mDNS auto-connect methods in `AbsAdbConnectionManager.java`, `PRNGFixes.java` (unused, for Android 4.x),
  and the pairing server role, which was never used.
