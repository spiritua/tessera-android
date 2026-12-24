#!/bin/bash
adb install -r guetteur-demo/build/outputs/apk/release/*.apk
adb shell pm grant com.spiritua.guetteur.demo android.permission.CAMERA
adb logcat -c
adb shell am start -W -n com.spiritua.guetteur.demo/com.spiritua.guetteur.MainActivity
sleep 25
adb logcat -d -s GUETTEUR:I AndroidRuntime:E
adb logcat -d -s GUETTEUR:I | grep -q "CAMERA 8 s"
