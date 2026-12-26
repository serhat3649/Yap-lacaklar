set -x
P=com.kutlu.yapilacaklar
for i in 1 2 3 4 5 6; do adb install -r app/build/outputs/apk/release/app-release.apk && break; sleep 10; done
mkdir -p shots
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb shell settings put global hide_error_dialogs 1; adb root; sleep 5; adb wait-for-device
adb shell settings put global auto_time 0; adb shell date 122708302026.00; adb shell am broadcast -a android.intent.action.TIME_SET >/dev/null
adb shell date
adb logcat -c
open(){ adb shell am start -W -n $P/.MainActivity --ei open_tab 5; sleep 4; }
shot(){ adb exec-out screencap -p > shots/$1.png; adb shell uiautomator dump /sdcard/u.xml >/dev/null; adb pull /sdcard/u.xml shots/$1.xml >/dev/null; }
tap(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null; adb pull /sdcard/u.xml u.xml >/dev/null
 xy=$(python3 - "$1" <<'P'
import re,sys
s=open('u.xml',encoding='utf8').read()
m=re.search(r'text="[^"]*'+re.escape(sys.argv[1])+r'[^"]*"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s)
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else print('')
P
); echo "TAP $1 -> $xy"; [ -n "$xy" ] && adb shell input tap $xy; sleep 2; }
sleep 10
open; tap "Beslenme"; tap "‹"; tap "+ 1 L"; tap "Listeden yemek"; tap "Menemen"; tap "Kaydet"; tap "Bitti"; sleep 1; shot 1
tap "Sil"; adb shell input swipe 500 1600 500 1000; sleep 1; tap "Düzelt"; shot 2; tap "Sil"; sleep 1; shot 3
tap "Antrenman"; tap "›"; shot 4
adb logcat -d | grep -E "FATAL EXCEPTION" -A15 > shots/crash.txt || true
