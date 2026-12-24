#!/bin/bash
P=com.spiritua.tessera
adb install -r app/build/outputs/apk/release/*.apk
for p in RECORD_AUDIO CAMERA POST_NOTIFICATIONS; do adb shell pm grant $P android.permission.$p; done
adb logcat -c
adb shell am start -W -n $P/com.spiritua.tessera.essai.EssaiAppels
for i in $(seq 60); do sleep 4; adb logcat -d -s APPELS:I | grep -q "FIN tout" && break; adb shell pidof $P > /dev/null || { sleep 2; echo "=== APPLI FERMEE ==="; break; }; done
echo "=== JOURNAL ==="
adb logcat -d -s APPELS:I AndroidRuntime:E DEBUG:F libc:F | cut -c1-220 | head -120
adb logcat -d -s APPELS:I | grep -q "FIN tout=true"
