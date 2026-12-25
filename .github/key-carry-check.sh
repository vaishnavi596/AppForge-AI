set -x
P=ai.appforge.mobile
A=app/build/outputs/apk/debug/app-debug.apk
T=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
R="$P.test/androidx.test.runner.AndroidJUnitRunner"
adb install -r $A && adb install -r $T || exit 1
adb shell am instrument -w -r -e class ai.appforge.mobile.core.KeyCarryRoundTripTest#export $R | tee e.txt
grep -q "OK (1 test)" e.txt || exit 1
adb shell ls -la /sdcard/Download/
adb uninstall $P
adb shell ls -la /sdcard/Download/ | grep 4gkeys || { echo "FILE GONE AFTER UNINSTALL"; exit 1; }
adb shell cat /sdcard/Download/4G-AI-chabiyan-TEST.4gkeys | grep -a -c "DUMMY" && { echo "PLAIN KEY IN FILE"; exit 1; }
adb install $A || exit 1
adb shell pm grant $P android.permission.POST_NOTIFICATIONS || true
adb shell svc wifi disable; adb shell svc data disable   # keep the APK's own code (2.72.3): no download of the older published one
# fresh app first: does Home offer the restore button?
adb shell am start -W -n $P/.MainActivity; sleep 25
adb shell dumpsys activity activities | grep -E "topResumedActivity|mResumedActivity" | head -2
adb shell uiautomator dump /sdcard/u1.xml; adb shell cat /sdcard/u1.xml | grep -o 'text="[^"]\+"' | head -25
adb shell run-as $P cat files/doctor.log | tail -3
adb shell am force-stop $P
adb shell am instrument -w -r -e class ai.appforge.mobile.core.KeyCarryRoundTripTest#import $R | tee i.txt
grep -q "OK (1 test)" i.txt || exit 1
adb logcat -d -s System.out:I | grep KEYCARRY | tail -3
# the app itself now sees the keys
adb shell am start -W -n $P/.MainActivity; sleep 25
adb shell uiautomator dump /sdcard/u2.xml; adb shell cat /sdcard/u2.xml | grep -o 'text="[^"]\+"' | head -25
adb shell cat /sdcard/u2.xml | grep -q "BOT KING: जुड़ा" || { echo "APP DOES NOT SEE THE KEYS"; exit 1; }
adb logcat -d | grep -q "AndroidRuntime: Process: $P" && { echo "APP CRASHED"; exit 1; }
echo "KEY CARRY CHECK OK"
