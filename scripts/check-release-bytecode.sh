#!/usr/bin/env bash
# Checks that Android accepts all the code of a release APK.
#
# R8 can generate invalid code for very large methods. The build still succeeds, and the app only crashes
# (VerifyError) when the affected screen opens. This makes Android verify every class of the APK, without
# installing it, and fails if any class is rejected.
#
# Do not replace this with "cmd package compile -m verify": it reuses the result of the installation and
# reports success for an APK with rejected classes.
#
# Usage: ANDROID_SERIAL=emulator-5554 scripts/check-release-bytecode.sh path/to/app-release.apk
set -euo pipefail

apk="${1:?usage: check-release-bytecode.sh <apk>}"
: "${ANDROID_SERIAL:?set ANDROID_SERIAL to the device to use}"
directory="/data/local/tmp/release-bytecode-$$"

adb shell mkdir -p "$directory"
trap 'adb shell rm -rf "$directory"' EXIT
adb push "$apk" "$directory/app.apk" > /dev/null
adb logcat -c
status=0
adb shell "cd $directory && dex2oat64 --dex-file=app.apk --oat-file=$directory/app.oat --compiler-filter=verify --abort-on-hard-verifier-error" || status=$?
if ((status != 0)); then
    sleep 1
    adb logcat -d | grep -E "[EF] dex2oat" | cut -c1-600 >&2 || true
    echo "Android rejects part of the code in $apk, or could not check it (code $status)." >&2
    exit 1
fi
echo "Android accepts all the code in $apk."
