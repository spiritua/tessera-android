#!/bin/bash
P=com.spiritua.tessera
adb install -r app/build/outputs/apk/release/*.apk
for p in RECORD_AUDIO CAMERA POST_NOTIFICATIONS; do adb shell pm grant $P android.permission.$p; done
adb shell wm size 540x1200; adb shell wm density 210
python3 .github/essai-ecran.py ecran; E1=$?
python3 .github/essai-ecran.py anime; E2=$?
adb shell am force-stop $P
adb logcat -c
adb shell am start -W -n $P/com.spiritua.tessera.essai.EssaiGroupe
for i in $(seq 130); do sleep 4; adb logcat -d -s APPELS:I | grep -q "FIN tout" && break; adb shell pidof $P > /dev/null || { sleep 3; adb shell pidof $P > /dev/null || { echo "=== APPLI FERMEE ==="; break; }; }; done
echo "=== JOURNAL ==="
adb logcat -d -s APPELS:I AndroidRuntime:E DEBUG:F libc:F | grep -v STAT | cut -c1-600 | tail -200
echo "ecran=$E1 anime=$E2"
adb logcat -d -s APPELS:I | grep -q "FIN tout=true" && [ $E1 = 0 ] && [ $E2 = 0 ]
