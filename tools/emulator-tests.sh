#!/usr/bin/env bash
# Runs on a GitHub runner. Starts an Android emulator, runs the app's own tests on the test build,
# then opens the release build once to check that it starts and shows Instagram's sign-in page.
# Usage: emulator-tests.sh <android image, e.g. android-36> <folder with the APKs> <output folder>
set -euo pipefail

image="system-images;$1;google_apis;x86_64"
apks=$2
out=$3
sdk="$ANDROID_HOME/cmdline-tools/latest/bin"
mkdir -p "$out"

# "yes" ends with an error when its reader is done, which pipefail would take for a failure.
{ yes 2> /dev/null || true; } | "$sdk/sdkmanager" --install "emulator" "platform-tools" "$image" > /dev/null
echo no | "$sdk/avdmanager" create avd --name test --package "$image" --device pixel_6 > /dev/null
"$ANDROID_HOME/emulator/emulator" -avd test -no-window -no-audio -no-boot-anim -no-snapshot \
  -gpu swiftshader_indirect -memory 4096 > "$out/emulator.log" 2>&1 &

adb="$ANDROID_HOME/platform-tools/adb"
timeout 300 "$adb" wait-for-device shell 'until [ "$(getprop sys.boot_completed)" = 1 ]; do sleep 2; done'
for setting in window_animation_scale transition_animation_scale; do
  "$adb" shell settings put global "$setting" 0
done
"$adb" shell settings put secure show_ime_with_hard_keyboard 1
"$adb" shell input keyevent 82
"$adb" shell dumpsys package com.google.android.webview | grep -m1 versionName | tee "$out/webview.txt" || true

test_app=org.skin4242.following.debug
"$adb" install -r "$apks/app-debug.apk" > /dev/null
"$adb" install -r "$apks/app-debug-androidTest.apk" > /dev/null
"$adb" logcat -c
timeout 900 "$adb" shell am instrument -w "$test_app.test/androidx.test.runner.AndroidJUnitRunner" | tee "$out/tests.txt" || true
"$adb" logcat -d > "$out/tests-log.txt"
grep -m1 "script placement" "$out/tests-log.txt" >> "$out/webview.txt" || true
"$adb" pull "/sdcard/Android/data/$test_app/files/screens" "$out/screens" || true

# The release build, signed here with a throwaway key so that it can be installed at all.
tools="$ANDROID_HOME/build-tools/36.0.0"
keytool -genkeypair -keystore /tmp/throwaway.jks -storepass throwaway -alias test -keyalg RSA -keysize 2048 \
  -dname CN=throwaway -validity 1 2> /dev/null
"$tools/zipalign" -f -p 4 "$apks/app-release-unsigned.apk" /tmp/release.apk
"$tools/apksigner" sign --ks /tmp/throwaway.jks --ks-pass pass:throwaway /tmp/release.apk
app=org.skin4242.following
"$adb" install -r /tmp/release.apk > /dev/null
"$adb" logcat -c
"$adb" shell am start -W -n "$app/.MainActivity" | tee "$out/release.txt"
sleep 20
"$adb" exec-out screencap -p > "$out/release-sign-in.png"
"$adb" logcat -d > "$out/release-log.txt"
"$adb" shell pidof "$app" > /dev/null && echo "release build is running" | tee -a "$out/release.txt"
"$adb" emu kill > /dev/null || true

grep -q "^OK (" "$out/tests.txt"
grep -q "release build is running" "$out/release.txt"
! grep -q "FATAL EXCEPTION" "$out/release-log.txt"
