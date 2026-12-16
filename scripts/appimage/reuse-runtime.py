#!/usr/bin/env python3
"""Reuse ONLY the locked ELF runtime from the signed official v0.4.2 package.

Never execute, mount or extract programs from a download. Check immutable
release digests, the owner's signed manifest, the ELF boundary and the exact
independent runtime pin before reading even the old package inventory.
"""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile

ORIGIN = 'https://github.com/romantrnt/metuxa/releases/download/v0.4.2/'
IMAGE = 'metuxa-0.4.2-x86_64.AppImage'
APK = 'metuxa-0.4.2-arm64-v8a.apk'
PINS = {
    IMAGE: (45238776, '2e05597a566123b0b9a1d31ea839f0b7dbaa377b34fb02c7881643b1c7070ff1'),
    APK: (1262843, '5589cafd279cbc92ed5c34d69feca1f51c9a6163a36c137b5e3987eb13d75565'),
    'update-manifest.txt': (960, '30c016f78f9ab2c630fca4da5eeddfd7fd0a6b039b34d171334e67fa3184620a'),
}
BASE = Path(__file__).resolve().parent
EXPECTED = json.loads((BASE / 'sources.lock.json').read_text())['appimage_runtime']['rebuilt_binary_sha256']


def pin(path):
    size, digest = PINS[path.name]
    if path.stat().st_size != size or hashlib.sha256(path.read_bytes()).hexdigest() != digest:
        raise ValueError(f'Unexpected v0.4.2 release file: {path.name}')


def runtime(image):
    # ELF64 little-endian x86-64 Type 2, followed directly by SquashFS.
    if not (image.startswith(b'\x7fELF\x02\x01') and image[8:11] == b'AI\x02'
            and image[18:20] == b'\x3e\x00'):
        raise ValueError('Incompatible runtime header')
    pos = 0
    while True:
        pos = image.find(b'hsqs', pos + 1, 4 * 1024 * 1024)
        if pos < 0:
            raise ValueError('No payload boundary matches the pinned runtime')
        candidate = image[:pos]
        if hashlib.sha256(candidate).hexdigest() == EXPECTED:
            return candidate


def verify_and_copy(folder, work):
    for name in PINS:
        pin(folder / name)
    subprocess.run(['bash', BASE.parent / 'verify-update-manifest.sh',
                    folder / 'update-manifest.txt', folder / APK, folder / IMAGE], check=True)
    prefix = runtime((folder / IMAGE).read_bytes())
    inventory = subprocess.check_output(['unsquashfs', '-processors', '1', '-offset', str(len(prefix)),
                                         '-cat', folder / IMAGE, 'usr/share/metuxa/runtime-packages.txt'])
    if not inventory or len(inventory) > 131072 or b'\x00' in inventory:
        raise ValueError('Invalid runtime package inventory')
    output = work / 'runtime-build/out/runtime-x86_64'
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_bytes(prefix)
    output.chmod(0o755)
    (work / 'runtime-packages.txt').write_bytes(inventory)
    note = ('Reused only the original type 2 ELF runtime from the signed Metuxa v0.4.2 release.\n'
            'It is not newly compiled by this candidate build. No prior application or server is reused.\n'
            f'Origin: {ORIGIN}{IMAGE}\nAppImage SHA256: {PINS[IMAGE][1]}\n'
            f'ELF prefix: {len(prefix)} bytes\nELF SHA256: {EXPECTED}\n'
            'The archived Alpine package inventory refers to this runtime, not a new Alpine transaction.\n')
    (work / 'runtime-provenance.txt').write_text(note)
    print(note)


if __name__ == '__main__':
    work = Path(os.environ['WORK']).resolve(strict=True)
    with tempfile.TemporaryDirectory(prefix='metuxa-runtime-') as temp:
        folder = Path(temp)
        for name, (size, _) in PINS.items():
            subprocess.run(['curl', '-fsSL', '--proto', '=https', '--proto-redir', '=https',
                            '--max-filesize', str(size), '--retry', '2', '--max-time', '90',
                            '-o', folder / name, ORIGIN + name], check=True)
            pin(folder / name)
        verify_and_copy(folder, work)
