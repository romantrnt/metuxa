# Remembered devices: opt-in TLS 1.3 transport

This layer is deliberately independent of route discovery and storage of addresses.
The default short-lived PAIR1 listener is unchanged. A remembered listener is a
separate mode, not fallback: an old AUTH token, saved address or PC name can
never authorize a remembered device. No enrollment happens on discovery. Do
not use this branch as proof of an Android hardware test.

## Identity and first use

The PC explicitly creates a new private directory. Loading an existing directory
never creates a missing file or replaces a key. The host key is PKCS#8 on local
storage protected by Linux owner permissions (0700 directory, 0600 files), not
a claim of hardware-backed or encrypted-at-rest storage. Disk encryption and a
protected user account are recommended. A local attacker controlling this user
can replace the trust store. It must not be on an untrusted or shared filesystem.
Changes are serialized using an exclusive directory lock. Missing, corrupt,
wrong-owner, group-readable, hard-linked or symlinked records are rejected.
The checksum catches accidental corruption; it is not authentication against
a malicious local user. Maximum 32 enrolled identities.

Quest generates a different signing handle for each proposed PC in Android
Keystore. Only a public PC pin, random alias and matching public key hash
belong in the private no-backup record. No per-launch token, private key,
comparison digits, IP or password is stored there. Abandoned aliases must be
discarded on cancel. A missing key means a new local pairing, never silent repair.

Both sides prove possession of a P-256 key using TLS 1.3 CertificateVerify.
The PC issues a fresh leaf with a fresh serial at each Start. The repeated
identity is SHA-256 of DER SubjectPublicKeyInfo, not a leaf hash, IP or hostname.
Resumption, tickets and early data are off. Self-signed client certs on this
dedicated listener have no rights until explicit approval or a previous pin
match. Every authenticated connection uses new directional MXG1 keys.

PAIR2 uses PAIR1's commitment, nonces, deadline, manual comparison and
single-use local decision gate. Input to the existing transcript, in place of
the old leaf fingerprint, is SHA-256 of the ASCII domain
'metuxa-pair2-mutual-tls' plus one NUL, the 32-byte TLS server leaf digest
and the 32-byte TLS client SPKI digest. All are taken from this handshake.
The local PC pairing gate must explicitly arm in remembering mode. After
PAIR_WAIT2 and both local comparison dialogs, PC approval sends PAIR_READY2.
Only a matching, separately confirmed headset sends PAIR_CONFIRM2.
The PC rechecks gate expiry, possession and the local store before persisting,
then sends PAIRED2 with no bearer credential. No stream or input on this channel.
If the last acknowledgement is lost, the PC may retain the already-approved
public key; the client must abandon that alias. The owner can revoke that pin.

## Reconnect and revocation

Reconnect validates the host SPKI and certificate expiry before TRUST2.
Only an enrolled client certificate can proceed to the ordinary HELLO and
READY exchange. New IPs are untrusted routing hints. Every stream, including
additional panels, needs its own mutual TLS session. Revocation terminates
all leases for that pin using duplicated socket handles, cancels new access
and shares the normal disconnect/input-release path. A revoked device must
pair again. A failed durable write disables the store in this process and
must be reported as failure; it is not a successful revocation. Forget on the
headset must close its connection before deleting the signing handle.

Run 'sh tests/trust/run.sh' with JDK 17 and OpenSSL. This uses two temporary
non-production EC keys, private test state, actual Linux signaling and media
session setup on loopback, and a Java approval harness. Existing PAIR1 tests
stay separate. Device Keystore behavior, OS consent, GUI lifecycle and input
release on physical disconnect remain separate acceptance tests.

## Pair a remembered headset

1. On Linux open **Connect**, choose the connection type and turn on
   **Remember headsets**. For USB, first approve USB networking on Quest.
   Choose **Start sharing** and pick the screen. When **Listening** appears,
   choose **Pair a headset** on the same page for a new headset.
2. On Quest choose **Local network → Connect or remember**, **USB cable →
   Connect to USB PC** or **Private VPN → Connect via VPN**. If no keys have
   been saved, comparison starts automatically after selecting the PC. If
   asked, choose **Pair a new PC**. Compare **all ten digits** and confirm on
   both devices only if they match. Reject any unexpected request. The
   comparison code is not a login or a token to save.
3. To reconnect, leave remembering on, start sharing and select the PC.
   **Remembered PCs** uses the last LAN address. A VPN address is stored
   separately under **Private VPN → Remembered VPN PCs**. On USB first approve
   the new link. If the address changed or several identities are available,
   select the current endpoint and choose **Connect to** with the short PC ID
   shown on Linux. The ID is a label, not proof of identity. Each screen and
   metadata probe verifies the saved identity. Only an authenticated connection
   updates the address hint. [Manual token profiles](PAIRING.md) remain separate.
4. Revoke a headset on the PC with **Forget** → **Disconnect and forget**.
   On Quest, **Forget** deletes the local key, not the PC's access list.
   If pairing was interrupted after host approval, revoke the stale entry
   there as well. Remote input is still opt-in per PC session.

If startup fails because the USB or VPN link is absent, fix the link before
trying again. A missing, previously saved PC identity is never regenerated
silently. Restore the original store if possible. **Set up a new PC identity**
is an explicit reset when no store exists and requires pairing again.

The optional launcher test takes a local server binary: run
`python3 tests/trust/launcher.py build/src/streamer/metuxa-server`.
It uses generated frames on loopback with audio, discovery and input disabled,
not the user's desktop.
