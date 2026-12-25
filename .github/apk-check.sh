set -x
P=ai.appforge.mobile
adb install -r apk/app-debug.apk || exit 1
adb shell dumpsys package $P | grep -E "versionName|versionCode|primaryCpuAbi" | head -3
adb shell am start -n $P/.MainActivity
ok=0
for i in $(seq 1 24); do
  sleep 5
  L=$(adb shell run-as $P cat files/doctor.log 2>/dev/null)
  echo "$L" | grep -q "रद्द" && { echo "$L" | tail -5; echo "CODE CANCELLED"; exit 1; }
  if echo "$L" | grep -q "नया कोड #.*उतरा"; then ok=$((ok+1)); fi
  [ $ok -ge 6 ] && break
done
adb shell run-as $P cat files/doctor.log | tail -6
adb logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime: Process: $P" | head -5
adb logcat -d | grep -q "AndroidRuntime: Process: $P" && { echo "APP CRASHED"; exit 1; }
[ $ok -ge 1 ] || { echo "downloaded code never arrived"; exit 1; }
# the downloaded code stays after a normal second start
adb shell am force-stop $P; sleep 3; adb shell am start -n $P/.MainActivity; sleep 20
adb shell run-as $P cat files/doctor.log | tail -4
adb shell run-as $P cat files/doctor.log | grep -q "रद्द" && { echo "CODE CANCELLED AFTER RESTART"; exit 1; }
echo "APK CHECK OK"
