#!/usr/bin/env bash
# Fail closed on the actual release Android toolchain, not just Java's target
# class version. This guard never installs packages or reads signing material.
set -euo pipefail
root=$(cd -- "$(dirname "$0")/.." && pwd)
: "${ANDROID_HOME:?Android SDK required}" "${JAVA_HOME:?Temurin JDK required}"
jdk="$JAVA_HOME/bin"
tools="$ANDROID_HOME/build-tools/34.0.0"
platform="$ANDROID_HOME/platforms/android-34"
[[ -x "$jdk/java" && -x "$jdk/javac" && -x "$tools/aapt" && -x "$tools/apksigner" && -s "$platform/android.jar" ]]
java_details=$("$jdk/java" -version 2>&1)
[[ "$java_details" == *'Temurin-17.0.21+9'* && "$java_details" == *'build 17.0.21+9)'* ]]
[[ $("$jdk/javac" -version) == 'javac 17.0.21' ]]
grep -Eq '^Pkg\.Revision[[:blank:]]*=[[:blank:]]*34\.0\.0[[:blank:]]*$' "$tools/source.properties"
grep -Eq '^AndroidVersion\.ApiLevel[[:blank:]]*=[[:blank:]]*34[[:blank:]]*$' "$platform/source.properties"
build="$root/client/quest"
grep -Fxq "    id 'com.android.application' version '8.5.0' apply false" "$build/build.gradle"
grep -Fxq '    compileSdk 34' "$build/app/build.gradle"
grep -Fxq '    buildToolsVersion "34.0.0"' "$build/app/build.gradle"
gradle_version=$(gradle --version)
grep -Fxq 'Gradle 8.7' <<< "$gradle_version"
grep -Eq '^JVM:[[:blank:]]+17\.0\.21([[:blank:]]|$)' <<< "$gradle_version"
printf '%s\n' 'Android release: Temurin 17.0.21+9, Gradle 8.7, AGP 8.5.0, API 34, Build Tools 34.0.0'
