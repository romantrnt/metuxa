# Linux AppImage build and compatibility

These commands build the Linux package from source. For Metuxa 0.5.0, use [release source 64174b69](https://github.com/romantrnt/metuxa/commit/64174b69c59ef309a893ffde75e7a659fac012f9) or download the [official AppImage](https://github.com/romantrnt/metuxa/releases/download/v0.5.0/metuxa-0.5.0-x86_64.AppImage).

## Contents and requirements

`metuxa-0.5.0-x86_64.AppImage` contains the GTK control application, server, Tux artwork, runtime libraries, GTK icon/schema data, SVG loader, PipeWire client modules/SPA plugins and full license inventories. It does not install a service, change system packages or share the desktop until explicitly started.

Requires **x86_64 Linux with glibc 2.39 or newer**. The build uses Ubuntu 24.04; Ubuntu 22.04 and older are not supported.

The host supplies the kernel, glibc/loader, desktop session, fonts, Wayland desktop portal, PipeWire service and GPU vendor drivers. Software encoding is bundled. Hardware encoding requires a compatible GPU and driver.

The GUI defaults to GTK's Cairo renderer to avoid depending on a particular host GPU stack. This does not disable hardware video encoding. Set `GSK_RENDERER` explicitly to opt into another GTK renderer. Matching Fontconfig rules are bundled, plus a documented environment-path patch for its otherwise hardcoded passive template scan. Host fonts remain available. No host configuration is rewritten.

## Usage

```sh
chmod +x metuxa-0.5.0-x86_64.AppImage
./metuxa-0.5.0-x86_64.AppImage                   # Control panel
./metuxa-0.5.0-x86_64.AppImage --help            # CLI options; no capture
./metuxa-0.5.0-x86_64.AppImage --validate        # No capture/network/input
./metuxa-0.5.0-x86_64.AppImage --server --help   # Explicit server dispatch
```

If FUSE is unavailable, use `--appimage-extract-and-run` before the application options. No FUSE helper or device is installed by metuxa. Manual extraction is also supported by the standard `--appimage-extract` runtime option. An AppImage is a packaging format, not a security sandbox.

## Source and license assets

Always distribute both `metuxa-0.5.0-source.tar.gz` and `metuxa-0.5.0-dependency-sources.tar.gz` with the binary. The first is a Git archive of the exact published source revision. The second holds original dependency archives, distribution patches/build recipes and checksums. The GPL-enabled server's combined distribution is GPL-3.0-or-later; original project source retains its MIT notice. See [THIRD-PARTY-NOTICES.md](../THIRD-PARTY-NOTICES.md).

Inside the AppImage, `usr/share/metuxa/` contains:

- `ubuntu-packages.json`: actual Ubuntu binary/source package correspondence.
- `bundled-files.json` and `FILES.sha256`: dependency origins and final file hashes.
- `sources.lock.json`: pinned upstream commits and the pinned loader hash.
- `ubuntu-build-packages.lock`, `alpine-build-packages.lock`: exact build-environment packages.
- `application-source.sha256`: application source inputs for comparison with the Git source archive.
- `SOURCE-INDEX.json`: hashes and sizes of the dependency source files.

Full license texts are included, including referenced Debian common licenses and the separately linked static runtime libraries. NVIDIA headers are MIT; proprietary GPU drivers are not bundled. The 0.5.0 AppImage reuses **only the ELF loader prefix** from the verified 0.4.2 AppImage. Its exact SHA-256 matches the original locally built loader in the lock, not an upstream-signed executable. See `runtime-provenance.txt` inside the image, `RUNTIME.txt` alongside it and [the provenance checks](CANDIDATE.md#appimage-runtime-provenance).

## Repeatable build recipe

Use an isolated x86-64 Linux builder with rootless Podman, Git, Python 3.10+,
curl, gzip, tar, a JDK 17, FFmpeg, iproute2, Python cryptography, squashfs-tools
and enough space for source archives plus the container and two assemblies.
The job uses a pinned Ubuntu base, its signed archival package snapshot and
exact source hashes. Retired Alpine packages are **not** resolved to newer
versions. Stop on any provenance failure.

The Ubuntu container reads both binary and source metadata from the
[official snapshot](https://snapshot.ubuntu.com/) dated `20261108T000000Z`.
Its sole URI includes that ID. The Deb822 `Snapshot: no` flag disables
automatic discovery of a second archive, not signature or TLS checks. The
build retains Ubuntu's keyring, the locked versions and hard failures on
index or checksum mismatches. The separate CI runner's host packages are
not part of this image.

```sh
export REVISION="$(git rev-parse HEAD)"
destination="$(mktemp -d)/linux"
bash scripts/build-candidate.sh appimage "$REVISION" "$destination"
python3 -B scripts/test-candidate.py --linux "$destination" "$REVISION"
(cd "$destination" && sha256sum --check --strict SHA256SUMS)
```

The committed files are exported to a temporary build tree; no private
settings, untracked files or signing keys are copied. Two assemblies from
identical inputs must match byte-for-byte. This does not assert bit-for-bit
reproducibility across fresh dependency builds. The packaged server is
checked through AppRun, not a host FFmpeg installation, and its synthetic
stream test runs inside a loopback-only network namespace.

### Optional independent loader rebuild

The retained `scripts/appimage/build-runtime.sh` is for a toolchain that
already has the locked historical packages. It is not the active candidate
path. If the loader changes, review the source, build recipe and output
before intentionally updating the lock. Never remove verification.

`build-runtime.sh` preserves the upstream runtime implementation and FUSE patch. Its build-only change disables installing setuid helpers, service scripts or device nodes. The runtime's static source closure includes libfuse, squashfuse, musl, mimalloc, zstd and zlib; Alpine package patches are retained in the exact `aports` snapshot. Fontconfig's small relocation patch and its exact Ubuntu source are included as well.

## Package checks

Before publishing, check the AppImage's linked libraries, desktop entry, source and license inventories, CLI validation and isolated UI. Verify `FILES.sha256` against the extracted package and compare repeated assembly from identical AppDir/runtime inputs. Keep build logs with CI or local release artifacts.

The app checks for signed GitHub updates while open. Installation verifies the file, saves a backup and replaces the AppImage atomically. See [Updates](UPDATES.md) for installation and recovery.
