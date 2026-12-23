#!/usr/bin/env bash
# Installs the app and its tests on the connected emulator, and runs them.
set -eu
APP=io.github.iforgamer.novelvoice
mkdir -p phone
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell pm grant $APP android.permission.POST_NOTIFICATIONS
adb shell am instrument -w $APP.test/$APP.TestRunner | tee phone/result.txt
adb pull /sdcard/Android/data/$APP/files/. phone/ || true
adb logcat -d > phone/log.txt
if ! grep -q "ALL PASSED" phone/result.txt; then
  echo "--- What the phone wrote"
  grep -E "NovelVoiceTest|MakerService|PlayerService|AndroidRuntime|TextToSpeech" phone/log.txt | tail -150
  exit 1
fi
