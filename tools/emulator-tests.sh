#!/usr/bin/env bash
# Runs on a GitHub runner. Starts an Android emulator, runs the app's own tests on the test build,
# then opens the release build once, without a network, to check that it starts and says so.
# Usage: emulator-tests.sh <android image, e.g. android-36> <folder with the APKs> <output folder>
# Ends with status 75 when the emulated device itself does not keep running, so that no test could be
# started. Any other status than 0 means that a test failed.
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
adb="$ANDROID_HOME/platform-tools/adb"
# Keeps what the device says about its own crashes. Without the time limit, adb would wait forever for
# a device that is gone.
save_crashes() {
  timeout 15 "$adb" logcat -b crash,system,main -d 2> /dev/null \
    | grep -E "FATAL|WATCHDOG|Fatal signal|Abort message|>>> .* <<<|luma" | tail -40 >> "$out/device.txt" || true
}
trap save_crashes EXIT

pids() { "$adb" shell pidof surfaceflinger system_server 2> /dev/null | tr -d '\r'; }

boots() { # Waits up to 240 seconds for the device to say it has started.
  local waited
  for ((waited = 0; waited < 240; waited += 5)); do
    kill -0 "$emulator" 2> /dev/null || return 1
    [ "$("$adb" shell getprop sys.boot_completed 2> /dev/null | tr -d '\r')" = 1 ] && return 0
    sleep 5
  done
  return 1
}

# Android 17's emulator images crash when the system measures the brightness behind the gesture bar.
# With three buttons instead of that bar, it has nothing to measure.
use_three_buttons() {
  for _ in {1..30}; do
    "$adb" shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.threebutton \
      > /dev/null 2>&1 || true
    [ "$("$adb" shell settings get secure navigation_mode 2> /dev/null | tr -d '\r')" = 0 ] && return 0
    sleep 2
  done
  echo "The device kept its gesture bar"
}

# Starts the device with one way of drawing and waits until it has run for a while without its own
# system processes restarting.
start_device() {
  echo "Starting the device with -gpu $1"
  "$ANDROID_HOME/emulator/emulator" -avd test -no-window -no-audio -no-boot-anim -no-snapshot -wipe-data \
    -gpu "$1" -cores 4 -memory 6144 -no-metrics > "$out/emulator.log" 2>&1 &
  emulator=$!
  local before
  boots || return 1
  case $image in *android-37*) use_three_buttons ;; esac
  sleep 10
  before=$(pids)
  sleep 20
  for _ in 1 2 3; do
    "$adb" shell am start -a android.settings.SETTINGS > /dev/null 2>&1 || true
    sleep 6
    "$adb" shell input keyevent KEYCODE_HOME > /dev/null 2>&1 || true
    sleep 4
  done
  echo "System processes before and after: $before / $(pids)"
  [ -n "$before" ] && [ "$(pids)" = "$before" ] && "$adb" shell pm path android > /dev/null
}

started=
for gpu in swiftshader_indirect auto; do
  if start_device "$gpu"; then started=$gpu; break; fi
  save_crashes
  "$adb" emu kill > /dev/null 2>&1 || true
  kill "$emulator" 2> /dev/null || true
  wait "$emulator" 2> /dev/null || true
done
if [ -z "$started" ]; then
  echo "The device did not run steadily with any way of drawing:"
  tail -20 "$out/emulator.log"
  exit 75
fi
"$adb" shell settings put global hide_error_dialogs 1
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
