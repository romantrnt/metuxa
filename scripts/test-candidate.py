#!/usr/bin/env python3
"""Release verifier regressions. No private identity or network access."""
import hashlib
import importlib.util
import io
import os
from pathlib import Path
import stat
import sys
import tarfile
import tempfile
import warnings
import zipfile

spec = importlib.util.spec_from_file_location("candidate", Path(__file__).with_name("prepare-release.py"))
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)
sha = "a" * 40
platform = "android"
checks = 0


def reject(fn, *args):
    global checks
    try:
        fn(*args)
    except (ValueError, zipfile.BadZipFile, FileNotFoundError, tarfile.ReadError):
        checks += 1
        return
    raise AssertionError("Malformed candidate was accepted")


def fixture(folder, change=None):
    path = folder / "candidate.zip"
    meta = m.metadata(sha, platform)
    members = [("BUILD.txt", meta), (m.RAW, b"test payload")]
    sums = "".join(f"{hashlib.sha256(payload).hexdigest()}  {name}\n" for name, payload in members)
    members.append(("SHA256SUMS", sums.encode("ascii")))
    if change:
        change(members)
    with warnings.catch_warnings(), zipfile.ZipFile(path, "w") as z:
        warnings.simplefilter("ignore", UserWarning)  # duplicate member case
        for name, payload in members:
            z.writestr(name, payload)
    return path, m.digest(path)


def regression_tests(temp):
    base = temp / "android"
    path, digest = fixture(temp)
    m.unpack(path, digest, base, sha, platform)
    if (base / m.RAW).read_bytes() != b"test payload":
        raise AssertionError("Lossy ZIP")
    reject(m.unpack, path, "0" * 64, temp / "bad-checksum", sha, platform)
    reject(m.unpack, path, digest, temp / "bad-source", "b" * 40, platform)
    reject(m.unpack, path, digest, temp / "bad-platform", sha, "appimage")
    payload = b"test payload"
    old_name = "metuxa-0.5.2-arm64-v8a-unsigned.apk"
    old_meta = m.metadata(sha, platform).replace(b"0.5.3", b"0.5.2").replace(b"version_code=11", b"version_code=10")
    def old_release(entries):
        entries[0] = ("BUILD.txt", old_meta)
        entries[1] = (old_name, payload)
        entries[2] = ("SHA256SUMS", "".join(
            f"{hashlib.sha256(data).hexdigest()}  {name}\n" for name, data in entries[:2]).encode("ascii"))
    old_zip, old_digest = fixture(temp, old_release)
    reject(m.unpack, old_zip, old_digest, temp / "stale-0.5.2", sha, platform)
    def old_metadata_same_name(entries):
        old_release(entries)
        entries[1] = (m.RAW, payload)
        entries[2] = ("SHA256SUMS", "".join(
            f"{hashlib.sha256(data).hexdigest()}  {name}\n" for name, data in entries[:2]).encode("ascii"))
    old_zip, old_digest = fixture(temp, old_metadata_same_name)
    reject(m.unpack, old_zip, old_digest, temp / "stale-meta-0.5.2", sha, platform)
    link = zipfile.ZipInfo(m.RAW)
    link.create_system = 3
    link.external_attr = (stat.S_IFLNK | 0o777) << 16
    for i, mutate in enumerate([
        lambda a: a.pop(0),
        lambda a: a.append(a[0]),
        lambda a: a.append(("../unsafe", b"x")),
        lambda a: a.append(("/outside", b"x")),
        lambda a: a.__setitem__(1, (link, b"test payload")),
        lambda a: a.__setitem__(1, (m.RAW, b"tampered")),
        lambda a: a.__setitem__(1, (m.RAW, b"")),
        lambda a: a.__setitem__(0, ("BUILD.txt", b"x" * (m.MIB + 1))),
        lambda a: a.__setitem__(2, ("SHA256SUMS", a[2][1] + a[2][1])),
    ]):
        path, digest = fixture(temp, mutate)
        reject(m.unpack, path, digest, temp / f"wrong-{i}", sha, platform)
    if (temp / "unsafe").exists():
        raise AssertionError("ZIP escaped staging path")
    for index, name in enumerate(["sources/../../outside", "/outside", "sources/secret", "other"]):
        archive = temp / f"bad-deps-{index}.tar.gz"
        with tarfile.open(archive, "w:gz") as tar:
            info = tarfile.TarInfo(name)
            info.size = 1
            if index == 2:
                info.type = tarfile.SYMTYPE
                info.linkname = "../outside"
            tar.addfile(info, io.BytesIO(b"x"))
        reject(m.check_sources, archive)
    os.environ["CI"] = "true"
    reject(m.sign_local, Path(), base, temp, temp / "never-sign", sha)
    print(f"Candidate gate: valid ZIP and {checks} rejections verified")


if __name__ == "__main__":
    if len(sys.argv) == 4 and sys.argv[1] == "--linux":
        m.require(m.run("git", "rev-parse", "HEAD").decode().strip() == sys.argv[3], "Wrong source commit")
        m.check_linux(Path(sys.argv[2]), sys.argv[3])
        print("Exact Linux application sources, dependency index, recipes, notices and loader verified")
    elif len(sys.argv) == 2:
        m.check_unsigned(Path(os.environ["ANDROID_HOME"]) / "build-tools/34.0.0", Path(sys.argv[1]).resolve())
        print("Android SDK confirms unsigned release identity")
    elif len(sys.argv) != 1:
        raise SystemExit("usage: test-candidate.py [unsigned-apk | --linux linux-dir SHA]")
    with tempfile.TemporaryDirectory() as folder:
        regression_tests(Path(folder))
