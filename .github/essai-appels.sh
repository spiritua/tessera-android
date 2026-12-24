#!/bin/bash
P=com.spiritua.tessera
adb install -r app/build/outputs/apk/release/*.apk
for p in RECORD_AUDIO CAMERA POST_NOTIFICATIONS; do adb shell pm grant $P android.permission.$p; done
adb logcat -c
adb shell am start -W -n $P/com.spiritua.tessera.essai.EssaiGroupe
for i in $(seq 130); do sleep 4; adb logcat -d -s APPELS:I | grep -q "FIN tout" && break; adb shell pidof $P > /dev/null || { sleep 3; adb shell pidof $P > /dev/null || { echo "=== APPLI FERMEE ==="; break; }; }; done
echo "=== JOURNAL ==="
adb logcat -d -s APPELS:I AndroidRuntime:E DEBUG:F libc:F | cut -c1-900 | tail -400
echo "=== SYSTEME ==="
adb logcat -d | grep -E "Process com.spiritua.tessera|Killing.*spiritua|has died|ANR in|am_crash|am_kill|lowmemorykiller|ForegroundService" | cut -c1-260 | tail -25
adb logcat -d -s APPELS:I | grep -q "FIN tout=true"
