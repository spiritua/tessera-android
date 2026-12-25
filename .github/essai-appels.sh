#!/bin/bash
P=com.spiritua.tessera
adb install -r app/build/outputs/apk/release/*.apk
for p in RECORD_AUDIO CAMERA POST_NOTIFICATIONS; do adb shell pm grant $P android.permission.$p; done
adb shell wm size 540x1200; adb shell wm density 210
python3 .github/essai-ecran.py ecran; exit $?
