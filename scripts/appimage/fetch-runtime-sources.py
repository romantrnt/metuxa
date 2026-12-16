#!/usr/bin/env python3
"""Retain and verify all static runtime library sources and Alpine patches."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tarfile
work = Path(os.environ.get('WORK', '.release-work'))
root = work / 'sources/alpine'
root.mkdir(parents=True, exist_ok=True)
commit = 'c2eb7755270e927dc5ee94aa9228cb95061afe35'
archive = root / 'aports-c2eb7755.tar.gz'
if not archive.exists():
    subprocess.run(['curl','-fL','--retry','2',f'https://api.github.com/repos/alpinelinux/aports/tarball/{commit}','-o',str(archive)],check=True)
inputs = [
 ('main/musl', 'musl-1.2.5.tar.gz', 'https://musl.libc.org/releases/musl-1.2.5.tar.gz'),
 ('main/zlib', 'zlib-1.4.tar.gz', 'https://zlib.net/fossils/zlib-1.4.tar.gz'),
 ('main/zstd', 'zstd-1.5.6.tar.gz', 'https://github.com/facebook/zstd/archive/v1.5.6.tar.gz'),
 ('community/mimalloc2', 'mimalloc-2.1.7.tar.gz', 'https://github.com/microsoft/mimalloc/archive/v2.1.7/mimalloc-2.1.7.tar.gz')]
# Independent hashes from the signed v0.4.2 image's source inventory.
# An HTTP 200 can be an HTML interstitial; never use a failed response.
known = {
    'musl-1.2.5.tar.gz': 'a9a118bbe84d8764da0ea0d28b3ab3fae8477fc7e4085d90102b8596fc7c75e4',
    'zlib-1.4.tar.gz': '02dd159783677a749c04adbdd02b55b8a2bcc7e054f51b76b549199a916ad584',
    'zstd-1.5.6.tar.gz': '30f35f71c1203369dc979ecde0400ffea93c27391bfd2ac5a9715d2173d92ff7',
    'mimalloc-2.1.7.tar.gz': '0eed39319f139afde8515010ff59baf24de9e47ea316a315398e8027d198202d',
}
manifest = []
with tarfile.open(archive) as tf:
    prefix = tf.getnames()[0].split('/')[0]
    for package, name, url in inputs:
        recipe = tf.extractfile(f'{prefix}/{package}/APKBUILD').read().decode()
        expected = re.search(r'^([0-9a-f]{128})  '+re.escape(name)+r'$',recipe,re.M).group(1)
        path = root / name
        def valid():
            return (path.is_file() and hashlib.sha256(path.read_bytes()).hexdigest() == known[name]
                    and hashlib.sha512(path.read_bytes()).hexdigest() == expected)
        if not valid():
            options = [url, 'https://distfiles.alpinelinux.org/distfiles/v3.21/' + name]
            if package == 'main/zlib':
                options = [options[1], 'https://github.com/madler/zlib/releases/download/v1.4/' + name, url]
            for candidate in options:
                path.unlink(missing_ok=True)
                result = subprocess.run(['curl','-fsSL','--proto','=https','--proto-redir','=https',
                    '--max-filesize','4194304','--retry','1','--max-time','45',candidate,'-o',str(path)])
                if result.returncode == 0 and valid():
                    url = candidate
                    break
            else:
                raise RuntimeError(f'Official Alpine source checksum mismatch: {name}')
        manifest.append({'package':package,'archive':name,'url':url,'sha512':expected,'aports_commit':commit})
(root / 'source-packages.json').write_text(json.dumps(manifest,indent=2)+'\n')
print('Verified all four Alpine static-library source archives and retained complete package recipes/patches.')
