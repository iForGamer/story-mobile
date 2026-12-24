#!/usr/bin/env bash
# Installs the app and its tests on the connected emulator, and runs them.
set -eu
APP=io.github.iforgamer.novelvoice
mkdir -p phone
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell pm grant $APP android.permission.POST_NOTIFICATIONS
adb shell locksettings set-disabled true || true
timeout 900 adb shell am instrument -w $APP.test/$APP.TestRunner | tee phone/result.txt || true
echo "--- With the phone asleep"
timeout 400 adb shell am instrument -w -e sleep 1 $APP.test/$APP.TestRunner | tee phone/sleep.txt || true
adb shell input keyevent KEYCODE_WAKEUP
adb pull /sdcard/Android/data/$APP/files/. phone/ || true
adb logcat -d > phone/log.txt
if ! grep -q "ALL PASSED" phone/result.txt || ! grep -q "ALL PASSED" phone/sleep.txt; then
  echo "--- What the phone wrote"
  grep -E "NovelVoiceTest|MakerService|PlayerService|AndroidRuntime|TextToSpeech" phone/log.txt | tail -150
  exit 1
fi

echo "--- Ending the app in the middle of its work"
state() { adb shell "cat /data/data/$APP/files/books/*/book.json" | tr ',{' '\n\n' | grep -E '"(state|percent)"' | tr -d '\n'; }
adb root; sleep 5; adb wait-for-device
adb shell dumpsys deviceidle whitelist +$APP
for i in 1 2 3; do
  adb logcat -c || true
  timeout 60 adb shell am instrument -w -e prepare 1 $APP.test/$APP.TestRunner | tee phone/prepare.txt || true
  grep -q "crashed" phone/prepare.txt || break
  echo "The preparation crashed:"
  adb logcat -d | grep -E "AndroidRuntime|FATAL|ActivityManager.*(novelvoice|rash|Kill)" | head -40
  sleep 5
done
timeout 60 adb shell am start -n $APP/.ui.MainActivity
sleep 12
adb shell input keyevent KEYCODE_HOME; adb shell input keyevent KEYCODE_SLEEP
OLD=$(adb shell pidof $APP); echo "Process $OLD: $(state)"
adb shell kill -9 $OLD
NEW=""
for i in $(seq 30); do
  sleep 3; NEW=$(adb shell pidof $APP || true)
  [ -n "$NEW" ] && [ "$NEW" != "$OLD" ] && break
done
echo "Process $NEW after $((i * 3)) seconds: $(state)"
[ -n "$NEW" ] && [ "$NEW" != "$OLD" ] || { echo "The app did NOT start again"; exit 1; }
for i in $(seq 60); do state | grep -q DONE && break; sleep 5; done
echo "In the end: $(state)"
state | grep -q DONE || { adb logcat -d | grep -E "NovelVoice|ActivityManager.*novelvoice" | tail -60; exit 1; }
echo "The app started again by itself and finished the episode"
