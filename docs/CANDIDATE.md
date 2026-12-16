# Metuxa 0.5.0 candidate (not a release)

Both platforms must point to the same full 40-character source commit. The output
of these jobs is unsigned engineering material. Never attach an unsigned APK to a
release, upload signing files to CI, install over a user's headset or change a
published tag to fix an artifact.

On separate clean x86-64 Linux builders, with the SDK/JDK/Gradle versions in
[RELEASING](RELEASING.md) and the locked container prerequisites in
[APPIMAGE](APPIMAGE.md), use fresh output paths outside the checkout:

    bash scripts/build-candidate.sh android "$(git rev-parse HEAD)" /tmp/metuxa-android
    bash scripts/build-candidate.sh appimage "$(git rev-parse HEAD)" /tmp/metuxa-linux

Each BUILD.txt records the SHA, platform, code 8 and version 0.5.0. Verify both
SHA256SUMS in their respective directories. Repeated AppImage assembly compares
bytes from the same inputs, not reproducibility of a full network rebuild.
A retired dependency, missing source, runtime hash drift, bad smoke test or
signature mismatch is a build failure, not permission to relax verification.

## Promotion remains manual

1. Require green checks, matching source IDs, updated screenshots, a full source
   archive, a dependency source archive and notices. Keep 0.4.2 as rollback.
2. On the owner's private signer run the existing sign-android-release helper.
   Verify the resulting signer against the public SHA-256 pin in RELEASING.
   No alternative/debug identity can replace the 0.4.2 signing key.
3. Install on a clean test device, then separately update 0.4.2 code 7 in place
   to code 8 using the same application ID and verified signer. Preserve user
   settings. A profile or old token never silently becomes a trusted device.
   Do not remove a debug-signed app or the earlier dev.metuxa.quest app.
4. On supported hardware test consent, connection, input release, cancellation,
   reconnect, pairing/revocation, media, sound, app lifecycle and rollback.
   Compare local Wi-Fi, scoped USB and owner-controlled WAN separately per
   [LATENCY](LATENCY.md). Record failure as well as success. An IPv6 loopback
   connection is not Quest USB acceptance. A flat panel is not a SteamVR driver.
5. After verifying both final binaries, use the existing signed manifest helper
   for version 0.5.0 / code 8 / protocol 5..5. Verify it offline with 0.4.2 / 7
   as previous baseline, recompute final checksums (the signed APK has changed),
   and verify all files again after uploading to a draft. Promote only after the
   full acceptance matrix has passed, with exact-commit provenance.
