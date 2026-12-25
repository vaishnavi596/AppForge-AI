set -x
P=ai.appforge.mobile
st() { adb shell run-as $P sh -c 'cd files/ota 2>/dev/null && for f in build.txt bad.txt trying.txt apk.txt; do echo "$f=$(cat $f 2>/dev/null)"; done; ls -la'; }
doc() { adb shell run-as $P cat files/doctor.log 2>/dev/null | tail -8; }
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell dumpsys package $P | grep -E "versionName|versionCode" | head -2
curl -s https://raw.githubusercontent.com/vaishnavi596/AppForge-AI/ota/manifest.json; echo
echo "=== A: normal start, wait 90 s ==="
adb logcat -c
adb shell am start -n $P/.MainActivity
for i in $(seq 1 18); do sleep 5; b=$(adb shell run-as $P cat files/ota/build.txt 2>/dev/null); echo "t=$((i*5)) build=$b"; done
st; doc
adb logcat -d | grep -E "FATAL|AndroidRuntime|NoSuchMethod|NoClassDef|ClassNotFound" | head -20
echo "--- activity starts (each line = the screen was created) ---"
adb logcat -d -b events | grep -E "wm_on_create_called|am_on_create_called|wm_relaunch|am_relaunch" | grep -i appforge | head -20
adb shell dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity" | head -2
echo "=== A2: second normal start (does the build stay?) ==="
adb shell am force-stop $P; sleep 2; adb shell am start -n $P/.MainActivity; sleep 20; st; doc
echo "=== B: quick close within 6 s after the restart ==="
adb shell am force-stop $P; adb shell pm clear $P; sleep 2
adb shell am start -n $P/.MainActivity
for i in $(seq 1 60); do b=$(adb shell run-as $P cat files/ota/build.txt 2>/dev/null); [ -n "$b" ] && break; sleep 1; done
echo "build appeared after ${i}s: $b"; sleep 2
adb shell am force-stop $P; sleep 2
adb shell am start -n $P/.MainActivity; sleep 25
st; doc
