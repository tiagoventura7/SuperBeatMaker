#!/bin/bash
# Instala a app no emulador, corre o percurso de teste e recolhe as capturas.
set -x
mkdir -p shots
adb shell settings put global hide_error_dialogs 1
sleep 20
adb install -r app/build/outputs/apk/debug/app-x86_64-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell cmd locale set-app-locales com.tiagoventura.superbeatmaker --locales pt-PT
R=com.tiagoventura.superbeatmaker.test/androidx.test.runner.AndroidJUnitRunner
FAIL=0
for t in tour search; do
  adb logcat -c
  adb shell am instrument -w -e class com.tiagoventura.superbeatmaker.TourTest#$t $R | tee shots/$t.txt
  grep -q "^OK" shots/$t.txt || FAIL=1
  adb logcat -d -s TOUR RESULT AndroidRuntime SBM > shots/$t-log.txt
  adb pull /sdcard/shots shots/$t; adb shell rm -rf /sdcard/shots
done
grep -hE "RESULT|SBM .*(Exception|sem |wave)" shots/*-log.txt | cut -c1-1500
exit $FAIL
