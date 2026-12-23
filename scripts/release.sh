#!/bin/sh
# Builds the release APK from a clean checkout, checks it and writes its SHA-256 (docs/m8/release.md).
# Signed when ADZERO_KEYSTORE and the other ADZERO_* variables are set (docs/m5/release-guide.md step 2);
# unsigned otherwise. Never prints or stores a password. Publishes nothing.
set -eu
cd "$(dirname "$0")/.."

if [ -n "$(git status --porcelain --untracked-files=no)" ]; then
    echo "The checkout has uncommitted changes. Release only from a clean, tagged commit." >&2
    exit 1
fi
version=$(sed -n 's/^ *versionName = "\(.*\)"/\1/p' app/build.gradle.kts)
commit=$(git rev-parse HEAD)
sdk=${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' local.properties 2>/dev/null)}
apksigner=$(ls -d "$sdk"/build-tools/*/ 2>/dev/null | sort -V | tail -1)apksigner

# No configuration cache: it would store the signing values. No build cache: build everything from source.
./gradlew --no-configuration-cache --no-build-cache clean :app:assembleRelease

out=release/$version
mkdir -p "$out"
if [ -n "${ADZERO_KEYSTORE:-}" ]; then
    name=AdZero-$version.apk
    cp app/build/outputs/apk/release/app-release.apk "$out/$name"
    "$apksigner" verify --verbose --print-certs "$out/$name" | grep -E "Verified using v2|Signer #1 certificate SHA-256"
else
    name=AdZero-$version-unsigned.apk
    cp app/build/outputs/apk/release/app-release-unsigned.apk "$out/$name"
    echo "Unsigned: set the ADZERO_* variables to sign (docs/m5/release-guide.md)."
fi
(cd "$out" && shasum -a 256 "$name" > "$name.sha256" && cat "$name.sha256")
echo "Version $version from commit $commit: $out/$name"
