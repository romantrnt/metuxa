# Metuxa 0.5.1: build and verify a candidate

This page describes unsigned engineering outputs. For installation use the
[official release](https://github.com/romantrnt/metuxa/releases/tag/v0.5.0) built from [64174b69](https://github.com/romantrnt/metuxa/commit/64174b69c59ef309a893ffde75e7a659fac012f9).

Both platforms must point to the same full 40-character source commit. The output
of these jobs is unsigned engineering material. Never attach an unsigned APK to a
release, upload signing files to CI, install over a user's headset or change a
published tag to fix an artifact.

On separate clean x86-64 Linux builders, with the SDK/JDK/Gradle versions in
[RELEASING](RELEASING.md) and the locked container prerequisites in
[APPIMAGE](APPIMAGE.md), use fresh output paths outside the checkout:

    bash scripts/build-candidate.sh android "$(git rev-parse HEAD)" /tmp/metuxa-android
    bash scripts/build-candidate.sh appimage "$(git rev-parse HEAD)" /tmp/metuxa-linux

Each BUILD.txt records the SHA, platform, code 9 and version 0.5.1. Verify both
SHA256SUMS in their respective directories. Repeated AppImage assembly compares
bytes from the same inputs, not reproducibility of a full network rebuild.
A retired dependency, missing source, runtime hash drift, bad smoke test or
signature mismatch is a build failure, not permission to relax verification.

## Check the exact pair offline

The push workflow builds on main and release staging branches. A manual run
on main can reproduce the candidates. There is no dependency on retaining a
staging branch, no signing job and no publication token. Download both
platform ZIPs from one green run. The Linux UI ZIP is separate. Obtain the
**outer ZIP SHA-256** for each artifact from that same Actions run. Do not
substitute the file hashes inside the ZIPs.

From an unmodified checkout at the exact source commit, on a trusted
machine with Python 3.10+, Git, JDK 17 and Android build-tools 34.0.0:

```sh
python3 -B scripts/prepare-release.py "$SOURCE_SHA" \
  --android "$ANDROID_ZIP" --android-sha256 "$ANDROID_ZIP_SHA256" \
  --linux "$LINUX_ZIP" --linux-sha256 "$LINUX_ZIP_SHA256"
```

This does not sign, install, publish or launch the downloaded binaries.
It checks the archives, identity, original runtime prefix, repository
source tar, notices, dependency recipes, hashes and locked sources.
An isolated release owner can repeat the same command with the additional
argument `--sign-into /absolute/new/staging-directory` after reviewing the
checkout. Signing is refused on CI or under root. Use the existing 0.4.2
identity with the permissions described in [RELEASING](RELEASING.md).
The APK changes during signing. The new checksum file covers the verified
binary pair and supporting materials; finish the signed update manifest
and final checksums only after hardware tests.

## Promotion remains manual

1. Require green checks, matching source IDs, updated screenshots, a full source
   archive, a dependency source archive and notices. Keep the verified 0.5.0 package as the release fallback; Android does not permit an in-place downgrade.
2. On the owner's private signer run the existing sign-android-release helper.
   Verify the resulting signer against the public SHA-256 pin in RELEASING.
   No alternative/debug identity can replace the 0.4.2 signing key.
3. Install on a clean test device, then separately update 0.5.0 code 8 in place
   to 0.5.1 code 9 using the same application ID and verified signer. Preserve user
   settings. A profile or old token never silently becomes a trusted device.
   Do not remove a debug-signed app or the earlier dev.metuxa.quest app.
4. On supported hardware test consent, connection, input release, cancellation,
   reconnect, pairing/revocation, media, sound, app lifecycle and rollback.
   Compare local Wi-Fi, scoped USB and owner-controlled WAN separately per
   [LATENCY](LATENCY.md). Record failure as well as success. An IPv6 loopback
   connection is not Quest USB acceptance. A flat panel is not a SteamVR driver.
5. After verifying both final binaries, use the existing signed manifest helper
   for version 0.5.1 / code 9 / protocol 5..5. Verify it offline with 0.5.0 / 8
   as previous baseline, recompute final checksums (the signed APK has changed),
   and verify all files again after uploading to a draft. Promote only after the
   full acceptance matrix has passed, with exact-commit provenance.

### AppImage runtime provenance

The desktop application, media server, SquashFS and licenses are rebuilt from
this commit. The small ELF Type 2 **loader** is reused from the official
signed Metuxa v0.4.2 image because the Alpine 3.21 repository retired nine
locked packages, including static zstd. This is not a fresh runtime rebuild.
The original source, license files, Alpine recipes, checksums and dependency
inventory are retained. The candidate verifier checks three pinned release
assets, the original signed update manifest, ELF class/architecture, and
the exact independent loader hash in sources.lock.json. Only the authenticated
prefix before the SquashFS boundary is used, along with its package inventory
for provenance. The old app and APK are never launched or bundled. RUNTIME.txt
records the hashes and source; the same note is in the new AppImage. A changed
runtime or a missing inventory fails the build rather than bypassing any check.
