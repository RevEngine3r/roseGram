#!/usr/bin/env bash
# Production release build for arm64-v8a (armv8) only.
# Usage: bin/scripts/release-arm64.sh [extra gradle args]
set -euo pipefail
cd "$(dirname "$0")/../.."

if [ ! -f bin/scripts/release.env ]; then
    echo "bin/scripts/release.env is missing (gitignored; holds KEYSTORE_FILE/ALIAS_NAME/KEYSTORE_PASS/ALIAS_PASS)" >&2
    exit 1
fi
# shellcheck disable=SC1091
source bin/scripts/release.env

export JAVA_HOME="${JAVA_HOME:-D:/Programfiles/Programs/Android/jdks/openjdk-20}"
export ANDROID_HOME="${ANDROID_HOME:-D:/Programfiles/Programs/Android/Sdk}"
export NATIVE_TARGET="arm64-v8a"

# Stamp the build with a real timestamp, restore the placeholder afterwards.
sed -i "s/^APP_BUILD_TIMESTAMP=.*/APP_BUILD_TIMESTAMP=$(date +%s%3N)/" gradle.properties
trap 'sed -i "s/^APP_BUILD_TIMESTAMP=.*/APP_BUILD_TIMESTAMP=2000000000000/" gradle.properties' EXIT

./gradlew TMessagesProj:assembleRelease --build-cache --no-configuration-cache "$@"

# Gradle-only churn in the objectbox model — keep the tree clean.
git checkout -- TMessagesProj/objectbox-models/default.json 2>/dev/null || true

APK=$(find TMessagesProj/build/outputs/apk/release -name '*arm64-v8a*.apk' | head -1)
echo "Built: $APK"
"$ANDROID_HOME/build-tools/36.0.0/apksigner.bat" verify --print-certs "$APK"
