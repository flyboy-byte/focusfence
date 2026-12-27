#!/bin/sh
# Plan 33 and the screen-off rule (dns/A11yGrace) on a real Android: CI's emulator. Switches to a second user and back,
# then leaves the screen off and on, and reads what the app logged. Needs the debug APK and one emulator.
set -eu
PKG=com.flyboybyte.focusfence
APK=${1:-app/build/outputs/apk/debug/app-debug.apk}
A11Y=$PKG/app.focusfence.accessibility.UrlFilterService

log() { adb exec-out run-as $PKG cat files/logs/activity.jsonl; }
count() { log | grep -c "$1" || true; }
current() { adb shell am get-current-user | tr -d '\r'; }
fail() { echo "FAIL: $1"; log | tail -30; adb shell dumpsys accessibility | head -40 || true; adb logcat -d | grep -E "AndroidRuntime|FocusFence" | tail -40; exit 1; }
switch_to() {
    adb shell am switch-user "$1"
    for _ in $(seq 60); do [ "$(current)" = "$1" ] && sleep 8 && return 0; sleep 1; done
    fail "could not switch to user $1"
}
# Wait up to 60 s for the log to hold [$2] lines matching [$1].
expect() {
    for _ in $(seq 60); do [ "$(count "$1")" -ge "$2" ] && break; sleep 1; done
    [ "$(count "$1")" -eq "$2" ] || fail "expected $2 of $1, got $(count "$1")"
    echo "ok: $2 x $1"
}

adb install -r -g "$APK" >/dev/null
adb shell am start -W -n $PKG/app.focusfence.MainActivity >/dev/null
# Android 13+ keeps accessibility off for an app installed from a file until this is allowed.
adb shell appops set $PKG ACCESS_RESTRICTED_SETTINGS allow || true
sleep 3
adb shell settings put secure enabled_accessibility_services $A11Y
adb shell settings put secure accessibility_enabled 1
expect '"comp":"a11y","state":"connected"' 1
adb shell input keyevent KEYCODE_HOME
sleep 25  # past the start-up grace, so the integrity trail has its first values

adb shell setprop fw.max_users 4 || true
OTHER=$(adb shell pm create-user e2e | tr -d '\r' | sed -n 's/.*id //p')
[ -n "$OTHER" ] || fail "no second user"

# 1. Away and back.
switch_to "$OTHER"
expect '"state":"switched_away"' 1
sleep 70  # longer than the screen-check grace: another user must not read as "service off"
switch_to 0
expect '"state":"switched_back"' 1
log | grep '"state":"switched_back"' | grep -q '"detail":"min=1"' || fail "time away is not 1 minute"

# 2. The process dies while away: the return is still noticed.
switch_to "$OTHER"
expect '"state":"switched_away"' 2
adb shell am kill --user 0 $PKG || true
sleep 5
switch_to 0
adb shell am start -W -n $PKG/app.focusfence.MainActivity >/dev/null
expect '"state":"switched_back"' 2
expect '"state":"switched_away"' 2

# 3. Screen off and on: no "screen-check service off" for partners.
adb shell input keyevent KEYCODE_HOME
sleep 75
adb shell input keyevent KEYCODE_SLEEP
sleep 90
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard || true
sleep 90
expect '"key":"a11y_bound","value":"false"' 0

[ "$(adb logcat -d -b crash | grep -c $PKG || true)" -eq 0 ] || fail "the app crashed"
adb shell pm remove-user "$OTHER" >/dev/null
echo "e2e_phone: ok"
