#!/bin/sh
# The F-Droid build (plan 11, plan 23) must carry no self-updater: no install permission, no update screens or
# download code, and its own app ID. Run after `./gradlew assembleFdroidRelease`.
set -e
cd "$(dirname "$0")/.."
manifest=$(find app/build/intermediates/merged_manifests/fdroidRelease -name AndroidManifest.xml | head -1)
apk=$(ls app/build/outputs/apk/fdroid/release/*.apk | head -1)
[ -n "$manifest" ] && [ -n "$apk" ] || { echo "check-fdroid: build the fdroid release first"; exit 1; }
fail() { echo "check-fdroid: $1"; exit 1; }
grep -q 'package="com.flyboybyte.focusfence"' "$manifest" || fail "app ID is not com.flyboybyte.focusfence"
! grep -q 'REQUEST_INSTALL_PACKAGES' "$manifest" || fail "install permission in the F-Droid manifest"
! grep -q 'UpdateActivity\|InstallResultReceiver' "$manifest" || fail "update screens in the F-Droid manifest"
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
unzip -q -o "$apk" 'classes*.dex' -d "$tmp"
! grep -l -a 'app/focusfence/update/UpdateActivity\|app/focusfence/update/UpdateWorker\|PackageInstaller$Session' "$tmp"/classes*.dex >/dev/null \
  || fail "update code in the F-Droid APK"
! unzip -l "$apk" | grep -q 'META-INF/version-control-info.textproto' || fail "VCS info embedded (breaks reproducible builds)"
echo "check-fdroid: ok ($apk)"
