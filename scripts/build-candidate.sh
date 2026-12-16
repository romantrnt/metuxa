#!/usr/bin/env bash
# Build a single candidate platform. Never signs, installs or publishes anything.
set -euo pipefail
[[ $# == 3 ]] || { echo "usage: $0 android|appimage COMMIT_SHA EMPTY_OUTPUT_DIR" >&2; exit 2; }
root=$(cd -- "$(dirname "$0")/.." && pwd)
cd "$root"
sha=$2
[[ "$sha" =~ ^[a-f0-9]{40}$ && "$sha" == "$(git rev-parse HEAD)" ]]
git diff --quiet "$sha" --
out=$(realpath -m "$3")
[[ ! -e "$out" && "$out" != "$root/"* ]]
mkdir -m 700 "$out"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/src" "$work/stage"
# Container inputs are the committed files, not .git, ignored files or private caches.
git archive --format=tar "$sha" | tar -C "$work/src" -xf -
cd "$work/src"
version=0.5.0
code=8
grep -Fq "version : '$version'," meson.build
grep -Fq "current_code = $code, protocol = 5;" client/gtk/update_manager.cpp
grep -Fq "versionName '$version'" client/quest/app/build.gradle
grep -Fxq "        versionCode $code" client/quest/app/build.gradle
printf 'source=%s\nversion=%s\nversion_code=%s\nkind=unsigned-candidate\nplatform=%s\n' \
  "$sha" "$version" "$code" "$1" > "$out/BUILD.txt"
case "$1" in
  android)
    : "${ANDROID_HOME:?Android SDK required}"
    tools="$ANDROID_HOME/build-tools/34.0.0"
    [[ -x "$tools/aapt" && -x "$tools/apksigner" ]]
    gradle --version | grep -Fx 'Gradle 8.7'
    (cd client/quest; gradle --no-daemon :app:testCore :app:lintRelease :app:assembleRelease)
    apk=client/quest/app/build/outputs/apk/release/app-arm64-v8a-release-unsigned.apk
    [[ -s "$apk" ]]
    badge=$("$tools/aapt" dump badging "$apk")
    [[ "$badge" == *"package: name='io.github.romantrnt.metuxa' versionCode='$code' versionName='$version'"* ]]
    [[ "$badge" != *'application-debuggable'* ]]
    if "$tools/apksigner" verify "$apk" >/dev/null 2>&1; then
      echo 'Unexpected signed APK in unsigned build' >&2; exit 1
    fi
    unzip -tq "$apk"
    cp "$apk" "$out/metuxa-$version-arm64-v8a-unsigned.apk"
    ;;
  appimage)
    export WORK="$work/stage"
    python3 scripts/appimage/reuse-runtime.py
    cp "$WORK/runtime-provenance.txt" "$out/RUNTIME.txt"
    python3 scripts/appimage/fetch-sources.py
    python3 scripts/appimage/fetch-runtime-sources.py
    builder=localhost/metuxa-appimage-toolchain:"$sha"
    podman build -t "$builder" scripts/appimage
    mount=(-v "$PWD:/source:ro" -v "$WORK:/work:rw")
    podman run --rm "${mount[@]}" "$builder" bash -euc '
      bash /source/scripts/appimage/build-dependencies.sh
      bash /source/scripts/appimage/build-fontconfig.sh
      bash /source/scripts/appimage/build-application.sh
      python3 /source/scripts/appimage/collect-appdir.py
      python3 /source/scripts/appimage/collect-sources.py
      dpkg-query -W > /work/ubuntu-packages.tsv'
    python3 scripts/appimage/finalize-appdir.py
    # Invoke the shipped entry point; the runner's FFmpeg ABI is not the
    # pinned builder's. A host library or a build-tree RPATH must not mask
    # a missing, misnamed or improperly linked bundle dependency.
    (cd "$WORK/AppDir"; sha256sum --quiet -c usr/share/metuxa/FILES.sha256)
    test -s "$WORK/AppDir/usr/lib/libavcodec.so.61"
    env -u LD_LIBRARY_PATH "$WORK/AppDir/AppRun" --server --version | grep -F "metuxa $version "
    image=metuxa-$version-x86_64.AppImage
    for replica in first second; do
      podman run --rm --network=none "${mount[@]}" "$builder" \
        bash /source/scripts/appimage/pack.sh "/work/$replica.AppImage"
    done
    cmp "$WORK/first.AppImage" "$WORK/second.AppImage"
    "$WORK/first.AppImage" --appimage-extract-and-run --server --version | grep -F "metuxa $version "
    podman unshare bash scripts/test-packaged-streaming.sh "$WORK/first.AppImage" --podman-userns
    cp "$WORK/first.AppImage" "$out/$image"
    bash scripts/appimage/package-dependency-sources.sh "$out/metuxa-$version-dependency-sources.tar.gz"
    git -C "$root" archive --format=tar --prefix="metuxa-$version/" "$sha" | gzip -n > "$out/metuxa-$version-source.tar.gz"
    cp LICENSE THIRD-PARTY-NOTICES.md "$out/"
    ;;
  *) echo 'Unknown candidate platform' >&2; exit 2 ;;
esac
cd "$out"
# The command redirection must not introduce the checksum file into its own list.
sha256sum -- * > SHA256SUMS
sha256sum --check --strict SHA256SUMS
cat SHA256SUMS
