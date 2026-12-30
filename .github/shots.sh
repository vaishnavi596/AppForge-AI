P=ai.appforge.mobile
A=app/build/outputs/apk/debug/app-debug.apk
adb install -r $A || exit 1
adb shell pm grant $P android.permission.POST_NOTIFICATIONS || true
adb shell svc wifi disable; adb shell svc data disable
adb shell wm size 1080x2280; adb shell wm density 420
shot() {
  adb shell am force-stop $P; sleep 2
  adb shell am start -W -n $P/.MainActivity --es demo "$1" --es look "$2" >/dev/null; sleep 22
  adb shell screencap -p /sdcard/s.png
  echo "SHOT-BEGIN $3"; adb shell base64 -w 0 /sdcard/s.png; echo; echo "SHOT-END $3"
}
adb shell am start -W -n $P/.MainActivity >/dev/null; sleep 25   # first start: keys file card etc.
shot none dark rest-dark
shot strip_run dark run-dark
shot strip_stop dark stop-dark
shot strip_run light run-light
shot strip_done light done-light
adb logcat -d | grep -q "AndroidRuntime: Process: $P" && { echo "APP CRASHED"; adb logcat -d | grep -A20 "AndroidRuntime" | head -40; }
echo SHOTS-DONE
