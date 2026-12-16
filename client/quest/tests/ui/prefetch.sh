#!/usr/bin/env bash
# Both Maven Central artifacts are pinned to their published SHA-512. A mirror
# is a byte source only. Never fall back to unverified or unpacked jars.
set -euo pipefail
dir=$(cd -- "$(dirname "$0")/../.." && pwd)/app/build/ui-qa/android-sdk-jars
mkdir -p "$dir"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
fetch() {
  local version=$1 digest=$2 base name input
  name="android-all-instrumented-$version.jar"
  input="org/robolectric/android-all-instrumented/$version/$name"
  for base in https://repo.maven.apache.org/maven2 https://repo1.maven.org/maven2 https://maven-central.storage-download.googleapis.com/maven2; do
    echo "Pinned Robolectric runtime $version via $base"
    if curl --fail --silent --show-error --proto '=https' --connect-timeout 12 --max-time 120 \
           -o "$work/$name" "$base/$input" && \
       printf '%s  %s\n' "$digest" "$work/$name" | sha512sum --strict --check --quiet; then
      mv "$work/$name" "$dir/$name"
      return
    fi
  done
  echo "No verified Robolectric runtime $version; refusing to run" >&2
  exit 1
}
fetch 14-robolectric-10818077-i7 7cdc0b1306e7865f1acd25a363073149654caee5b8e278c5ae37ff4724185724eff39f0b0111800b521e640bb28698d9d2e655134a801569a0f07470e7b5f455
fetch 15-robolectric-12650502-i7 87bdd0341838f5f630e1ff412ab29cb2f06e0f8cb7751f14679d11b4ee6084873001f8f6a8581ae6e139fa7c9a654b632412827430f984ebecc3c2588674f7e7
