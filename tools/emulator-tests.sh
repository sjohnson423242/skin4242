#!/usr/bin/env bash
# Runs on a GitHub runner. Starts an Android emulator, runs the app's own tests on the test build,
# then opens the release build once, without a network, to check that it starts and says so.
# Usage: emulator-tests.sh <android image, e.g. android-36> <folder with the APKs> <output folder>
set -euo pipefail

image="system-images;$1;google_apis;x86_64"
apks=$2
out=$3
sdk="$ANDROID_HOME/cmdline-tools/latest/bin"
# Without this, avdmanager and the emulator can disagree about where devices are kept.
export ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p "$out" "$ANDROID_AVD_HOME"

# "yes" ends with an error when its reader is done, which pipefail would take for a failure.
{ yes 2> /dev/null || true; } | "$sdk/sdkmanager" --install "emulator" "platform-tools" "$image" > /dev/null
echo no | "$sdk/avdmanager" create avd --name test --package "$image" --device pixel_6 > /dev/null
# The default leaves too little room on newer images to install anything.
sed -i '/^disk.dataPartition.size/d' "$ANDROID_AVD_HOME/test.avd/config.ini"
echo "disk.dataPartition.size=8G" >> "$ANDROID_AVD_HOME/test.avd/config.ini"
"$ANDROID_HOME/emulator/emulator" -avd test -no-window -no-audio -no-boot-anim -no-snapshot \
  -gpu swiftshader_indirect -cores 4 -memory 6144 -no-metrics > "$out/emulator.log" 2>&1 &
emulator=$!

adb="$ANDROID_HOME/platform-tools/adb"
for ((waited = 0; ; waited += 5)); do
  [ "$("$adb" shell getprop sys.boot_completed 2> /dev/null | tr -d '\r')" = 1 ] && break
  if ! kill -0 "$emulator" 2> /dev/null || [ "$waited" -ge 420 ]; then
    echo "The emulator did not start:"
    tail -20 "$out/emulator.log"
    exit 1
  fi
  sleep 5
done
# Whatever happens next, keep what the device says about its own crashes.
trap '"$adb" logcat -b crash,system,main -d 2> /dev/null \
  | grep -E "FATAL|WATCHDOG|lowmemorykiller|system_server.*(died|crash)|Fatal signal|>>> .* <<<" | tail -40 > "$out/device.txt" || true' EXIT
# A new device is busy for a while after it says it has started.
"$adb" shell settings put global hide_error_dialogs 1
sleep 45
until "$adb" shell pm path android > /dev/null 2>&1; do sleep 5; done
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
"$adb" shell cmd connectivity airplane-mode enable
sleep 3
"$adb" logcat -c
"$adb" shell am start -W -n "$app/.MainActivity" | tee "$out/release.txt"
sleep 8
"$adb" exec-out screencap -p > "$out/release-offline.png"
"$adb" logcat -d > "$out/release-log.txt"
"$adb" shell pidof "$app" > /dev/null && echo "release build is running" | tee -a "$out/release.txt"
"$adb" emu kill > /dev/null || true

grep -q "^OK (" "$out/tests.txt"
grep -q "release build is running" "$out/release.txt"
! grep -q "FATAL EXCEPTION" "$out/release-log.txt"
