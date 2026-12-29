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
for t in tour voice search; do
  adb logcat -c
  adb shell am instrument -w -e class com.tiagoventura.superbeatmaker.TourTest#$t $R | tee shots/$t.txt
  grep -q "^OK" shots/$t.txt || FAIL=1
  adb logcat -d -s TOUR RESULT AndroidRuntime SBM > shots/$t-log.txt
  adb pull /sdcard/shots shots/$t; adb shell rm -rf /sdcard/shots
done
grep -hE "RESULT|SBM .*(Exception|sem |wave|take)" shots/*-log.txt | cut -c1-1500

# Atualização: instala uma versão fictícia antiga e deixa a app atualizar-se a partir do GitHub.
P=com.tiagoventura.superbeatmaker; mkdir -p shots/update
adb uninstall $P.test; adb uninstall $P; adb install antiga.apk; adb logcat -c
adb shell cmd locale set-app-locales $P --locales pt-PT; adb shell appops set $P REQUEST_INSTALL_PACKAGES allow
foto() { adb exec-out screencap -p > shots/update/$1.png; }
toca() {
  for i in $(seq 12); do
    adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb exec-out cat /sdcard/u.xml > u.xml
    XY=$(python3 - "$1" <<'P'
import re,sys
s=open('u.xml',encoding='utf8').read()
for n in re.findall(r'<node [^>]*>',s):
    t=' '.join(re.findall(r'(?:text|content-desc)="([^"]*)"',n)).strip()
    if t and re.fullmatch(sys.argv[1],t,re.I):
        a=list(map(int,re.findall(r'\d+',re.search(r'bounds="([^"]*)"',n)[1]))); print((a[0]+a[2])//2,(a[1]+a[3])//2); break
P
)
    [ -n "$XY" ] && adb shell input tap $XY && return 0; sleep 2
  done; echo "RESULT não encontrei $1"; return 1
}
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1; sleep 8
toca "Começar"; sleep 8
for i in 1 2 3 4 5; do foto pisca$i; sleep 0.3; done
toca "Acerca.*"; sleep 2; foto acerca; toca "Instalar .*"; sleep 2; foto a-transferir
toca "Update|Atualizar"; foto instalador; sleep 25
V=$(adb shell dumpsys package $P | grep -m1 versionName | tr -d '\r '); echo "RESULT atualizada para $V"
adb logcat -d -s SBM | tail -20
[ "$V" = "versionName=0.0.1" ] && FAIL=1
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1; sleep 8; foto depois
exit $FAIL
