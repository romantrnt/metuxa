#!/usr/bin/env python3
"""Check paired Actions ZIPs offline. Signing is separate, local and explicit.

Never downloads, publishes, installs or starts an AppImage/APK. Verify BOTH
outer checksums from the run itself, not from a file inside an artifact.
"""
import argparse
import gzip
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import stat
import subprocess
import tarfile
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
CERT = "5f5504991278b256e2f890c9b81f6fe5979c978225f24827000bd79c4e6cfdc7"
RAW = "metuxa-0.5.2-arm64-v8a-unsigned.apk"
APK = "metuxa-0.5.2-arm64-v8a.apk"
IMAGE = "metuxa-0.5.2-x86_64.AppImage"
SOURCE = "metuxa-0.5.2-source.tar.gz"
DEPS = "metuxa-0.5.2-dependency-sources.tar.gz"
MEDIA = {IMAGE, SOURCE, DEPS, "LICENSE", "THIRD-PARTY-NOTICES.md", "RUNTIME.txt"}
MIB = 1024 * 1024
EXPECTED_PACKAGE = "package: name='io.github.romantrnt.metuxa' versionCode='10' versionName='0.5.2'"
EXPECTED_CERT = "Signer #1 certificate SHA-256 digest: " + CERT
PREFIX_SIZE = 944632


def require(ok, label):
    if not ok:
        raise ValueError(label)


def digest(path):
    value = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(MIB), b""):
            value.update(block)
    return value.hexdigest()


def run(*args):
    return subprocess.run(args, cwd=ROOT, check=True, stdout=subprocess.PIPE).stdout


def metadata(sha, platform):
    return (f"source={sha}\nversion=0.5.2\nversion_code=10\nkind=unsigned-candidate\n"
            f"platform={platform}\n").encode("ascii")


def unpack(source, sha256, out, revision, platform):
    require(not source.is_symlink() and source.is_file(), "Regular ZIP required")
    require(0 < source.stat().st_size <= 3 * 1024 * MIB, "Unexpected archive size")
    require(re.fullmatch("[0-9a-f]{64}", sha256) and digest(source) == sha256, "ZIP digest mismatch")
    expected = {"BUILD.txt", "SHA256SUMS"} | ({RAW} if platform == "android" else MEDIA)
    out.mkdir(mode=0o700)
    with zipfile.ZipFile(source) as archive:
        require(len(archive.infolist()) == len(expected) and set(archive.namelist()) == expected,
                "Unexpected, missing or duplicate artifact members")
        for row in archive.infolist():
            require(row.orig_filename == row.filename and not row.is_dir() and not (row.flag_bits & 1)
                    and stat.S_IFMT(row.external_attr >> 16) in (0, stat.S_IFREG), "Invalid ZIP entry")
            limit = {IMAGE: 512, RAW: 256, SOURCE: 128, DEPS: 2048}.get(row.filename, 1) * MIB
            require(0 < row.file_size <= limit, "Unexpected member size")
            with archive.open(row) as src, (out / row.filename).open("xb") as dst:
                shutil.copyfileobj(src, dst, MIB)
                require(dst.tell() == row.file_size, "Incomplete decompression")
    require((out / "BUILD.txt").read_bytes() == metadata(revision, platform), "Version, platform or source mismatch")
    sums = (out / "SHA256SUMS").read_text("ascii").splitlines()
    wanted = sorted(digest(out / p) + "  " + p for p in expected if p != "SHA256SUMS")
    require(sorted(sums) == wanted, "Internal digest list mismatch")


def check_sources(path):
    """Hash dependency members in place. Never unpack or execute them."""
    recipes = set(run("git", "ls-files", "--", "scripts/appimage").decode("utf-8").splitlines())
    recipes.update(("LICENSE", "THIRD-PARTY-NOTICES.md", "docs/APPIMAGE.md"))
    seen, files, index, total = set(), {}, None, 0
    with tarfile.open(path, mode="r|gz") as archive:
        for entry in archive:
            name = entry.name
            require(name not in seen and len(seen) < 8192 and len(name) < 512 and
                    not set(name.split("/")).intersection({"", "..", "."}), "Invalid source member")
            seen.add(name)
            if entry.isdir():
                require(name in ("sources", "scripts/appimage") or
                        name.startswith(("sources/", "scripts/appimage/")), "Unexpected directory")
                continue
            require(entry.isfile() and 0 <= entry.size <= 1024 * MIB, "Expected a regular source file")
            total += entry.size
            require(total <= 4096 * MIB, "Source inputs too large")
            with archive.extractfile(entry) as stream:
                if name == "sources/SOURCE-INDEX.json":
                    require(0 < entry.size <= MIB, "Invalid source index size")
                    index = json.load(stream)
                    continue
                checksum = hashlib.sha256()
                for block in iter(lambda: stream.read(MIB), b""):
                    checksum.update(block)
            if name.startswith("sources/"):
                files[name[8:]] = (checksum.hexdigest(), entry.size)
            else:
                require(name in recipes and digest(ROOT / name) == checksum.hexdigest(),
                        "Unexpected or stale build recipe")
    require(recipes.issubset(seen), "Missing build recipe")
    require(isinstance(index, list) and len(index) == len(files) and
            {row["file"]: (row["sha256"], row["bytes"]) for row in index} == files, "Source index mismatch")
    required = {"alpine/source-packages.json", "ubuntu/source-packages.json", "ubuntu/SHA256SUMS"}
    require(required.issubset(files), "Missing attribution or source manifests")
    lock = json.loads((ROOT / "scripts/appimage/sources.lock.json").read_text())
    pinned = {row["file"]: row["sha256"] for row in lock["git_sources"]}
    runtime = lock["appimage_runtime"]
    pinned[runtime["source_file"]] = runtime["source_sha256"]
    require(all(name in files and files[name][0] == sha for name, sha in pinned.items()),
            "Pinned source mismatch")


def check_linux(linux, revision):
    check_sources(linux / DEPS)
    for legal in ("LICENSE", "THIRD-PARTY-NOTICES.md"):
        require(digest(linux / legal) == digest(ROOT / legal), "Notices differ from the checkout")
    expected = json.loads((ROOT / "scripts/appimage/sources.lock.json").read_text())["appimage_runtime"]
    with (linux / IMAGE).open("rb") as fp:
        prefix = fp.read(PREFIX_SIZE)
        require(len(prefix) == PREFIX_SIZE and fp.read(4) == b"hsqs" and
                hashlib.sha256(prefix).hexdigest() == expected["rebuilt_binary_sha256"], "Unverified loader")
    require(expected["rebuilt_binary_sha256"] in (linux / "RUNTIME.txt").read_text(), "Missing runtime record")
    # Compare the complete archive from this exact commit; never extract or
    # execute any member of the downloaded source archive on a signer.
    reference = run("git", "archive", "--format=tar", "--prefix=metuxa-0.5.2/", revision)
    with gzip.open(linux / SOURCE, "rb") as fp:
        require(fp.read(len(reference) + 1) == reference, "Source archive differs from checkout")


def check_package(tools, path):
    badging = run(tools / "aapt", "dump", "badging", path).decode("utf-8")
    require(badging.startswith(EXPECTED_PACKAGE + " ") and "application-debuggable" not in badging and
            "application-testOnly" not in badging and "sdkVersion:'32'" in badging and
            "targetSdkVersion:'34'" in badging, "Wrong APK package, version or SDK")
    with zipfile.ZipFile(path) as apk:
        names = apk.namelist()
        require(len(set(names)) == len(names) and "classes.dex" in names and
                "AndroidManifest.xml" in names, "APK contents missing or duplicated")
        require(all(not name.startswith("lib/") or name.startswith("lib/arm64-v8a/")
                    for name in names), "Unexpected native architecture")


def check_unsigned(tools, path):
    check_package(tools, path)
    check = subprocess.run([tools / "apksigner", "verify", path], stdout=subprocess.PIPE,
                           stderr=subprocess.STDOUT, cwd=ROOT)
    require(check.returncode == 1 and b"DOES NOT VERIFY" in check.stdout and
            b"Missing META-INF/MANIFEST.MF" in check.stdout,
            "Expected the unsigned Gradle output, not a previously signed or unreadable APK")


def check_private_identity():
    # No password or key material is ever sent to CI or to a command-line
    # argument. Ask keytool only for the public certificate digest first.
    directory = Path(os.getenv("METUXA_SIGNING_DIR", Path.home() / ".local/share/metuxa/signing"))
    require(directory.is_absolute() and directory.resolve() == directory, "Use a private directory without symlinks")
    for path in (directory, directory / "metuxa-release.p12", directory / "keystore.password"):
        info = path.lstat()
        if path == directory:
            require(stat.S_ISDIR(info.st_mode) and stat.S_IMODE(info.st_mode) == 0o700,
                    "Private release directory must be 0700")
        else:
            require(stat.S_ISREG(info.st_mode) and info.st_nlink == 1 and stat.S_IMODE(info.st_mode) == 0o600,
                    "Use single-owner regular release files with mode 0600")
        require(info.st_uid == os.getuid(), "Release identity must belong to this user")
    cert = run("keytool", "-exportcert", "-storetype", "PKCS12",
               "-keystore", directory / "metuxa-release.p12",
               "-storepass:file", directory / "keystore.password", "-alias", "metuxa-release")
    require(hashlib.sha256(cert).hexdigest() == CERT, "Not the v0.4.2 release identity")


def sign_local(tools, android, linux, dest, rev):
    require(not os.environ.get("CI") and not os.environ.get("GITHUB_ACTIONS") and os.getuid() != 0,
            "Use the owner's local signing machine, not CI or root")
    require(not dest.exists() and not dest.is_symlink() and not dest.resolve().is_relative_to(ROOT),
            "Use a new output directory outside Git")
    require(Path(os.getenv("METUXA_ANDROID_BUILD_TOOLS", tools)) == tools, "Use the same SDK tools throughout")
    check_private_identity()
    staged = android.parent / "signed"
    staged.mkdir(mode=0o700)
    signed = staged / APK
    subprocess.run(["bash", ROOT / "scripts/sign-android-release.sh", android / RAW, signed], check=True, cwd=ROOT)
    check_package(tools, signed)
    details = run(tools / "apksigner", "verify", "--verbose", "--print-certs", signed).decode("utf-8")
    require(EXPECTED_CERT in details.splitlines() and "Number of signers: 1" in details.splitlines()
            and "Verified using v3 scheme (APK Signature Scheme v3): true" in details.splitlines(),
            "Signer or signature scheme mismatch")
    for name in MEDIA:
        os.rename(linux / name, staged / name)
    (staged / IMAGE).chmod(0o755)
    (staged / "SOURCE.txt").write_text(f"source={rev}\nversion=0.5.2\nversion_code=10\n")
    checks = "".join(f"{digest(p)}  {p.name}\n" for p in sorted(staged.iterdir()))
    (staged / "SHA256SUMS").write_text(checks, encoding="ascii")
    # A newly created directory is private. Never replace a prior build.
    dest.mkdir(mode=0o700)
    for src in staged.iterdir():
        with src.open("rb") as inp, (dest / src.name).open("xb") as out:
            shutil.copyfileobj(inp, out, MIB)
        require(digest(src) == digest(dest / src.name), "Staging copy mismatch")
    (dest / IMAGE).chmod(0o755)
    print("Existing signer verified. Staged for clean-install and upgrade testing; not published.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("commit")
    for platform in ("android", "linux"):
        parser.add_argument("--" + platform, required=True, type=Path, metavar="ACTIONS_ZIP")
        parser.add_argument("--" + platform + "-sha256", required=True, metavar="HEX")
    parser.add_argument("--sign-into", type=Path, help="Explicit owner-only APK signing after verification")
    args = parser.parse_args()
    os.umask(0o077)
    require(re.fullmatch("[0-9a-f]{40}", args.commit) and
            run("git", "rev-parse", "HEAD").decode().strip() == args.commit and
            not run("git", "status", "--porcelain", "--untracked-files=normal").strip(), "Use a clean exact checkout")
    sdk = os.environ.get("ANDROID_HOME")
    require(sdk and Path(sdk).is_absolute(), "Set ANDROID_HOME to the Android SDK")
    tools = Path(sdk) / "build-tools/34.0.0"
    with tempfile.TemporaryDirectory(prefix="metuxa-verify-") as work:
        android, linux = Path(work) / "android", Path(work) / "appimage"
        unpack(args.android, args.android_sha256, android, args.commit, "android")
        unpack(args.linux, args.linux_sha256, linux, args.commit, "appimage")
        check_linux(linux, args.commit)
        check_unsigned(tools, android / RAW)
        print("Both candidate archives verified for", args.commit)
        if args.sign_into is not None:
            sign_local(tools, android, linux, args.sign_into, args.commit)


if __name__ == "__main__":
    main()
