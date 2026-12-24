#!/bin/bash
# Installe la démo, autorise la caméra, ouvre le message et vérifie qu'elle analyse sans planter.
mkdir -p /tmp/essai
adb install -r guetteur-demo/build/outputs/apk/debug/*.apk
adb shell pm grant com.spiritua.guetteur.demo android.permission.CAMERA
adb logcat -c
adb shell am start -W -n com.spiritua.guetteur.demo/com.spiritua.guetteur.MainActivity
sleep 6
adb exec-out screencap -p > /tmp/essai/1-ferme.png
toucher() { adb shell uiautomator dump /sdcard/u.xml >/dev/null; adb pull /sdcard/u.xml /tmp/u.xml >/dev/null
  python3 - "$1" <<'P' | xargs -r adb shell input tap
import re,sys
t=open('/tmp/u.xml',encoding='utf8').read()
m=re.search(r'text="[^"]*'+sys.argv[1]+r'[^"]*"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',t)
if m: a=list(map(int,m.groups())); print((a[0]+a[2])//2,(a[1]+a[3])//2)
P
}
toucher "Ouvrir le message"; sleep 12
adb exec-out screencap -p > /tmp/essai/2-ouvert.png
toucher "Montrer ce qu"; sleep 5
adb shell input swipe 500 1800 500 500 400; sleep 3
adb exec-out screencap -p > /tmp/essai/3-apercu.png
adb logcat -d > /tmp/essai/log.txt
adb shell pidof com.spiritua.guetteur.demo
OK=$?
grep -E "FATAL EXCEPTION|UnsatisfiedLink" -A12 /tmp/essai/log.txt | head -40
grep -iE "guetteur|mediapipe|tflite|CameraX" /tmp/essai/log.txt | tail -200 > /tmp/essai/log-court.txt; rm /tmp/essai/log.txt
exit $OK
