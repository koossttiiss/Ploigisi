#!/bin/bash
# The short test: driving, missed turns and voice text. emulator-full.sh checks everything.
mkdir -p shots
shot() { adb exec-out screencap -p > shots/$1.png; }
tap() { # tap the element whose text or description is $1
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml shots/u.xml >/dev/null 2>&1
  B=$(python3 - "$1" <<'P'
import re,sys
s=open('shots/u.xml',encoding='utf8').read()
for m in re.finditer(r'<node [^>]*>',s):
    n=m.group(0)
    if f'text="{sys.argv[1]}"' in n or f'content-desc="{sys.argv[1]}"' in n:
        a=list(map(int,re.findall(r'\d+',re.search(r'bounds="([^"]+)"',n).group(1)))); print((a[0]+a[2])//2,(a[1]+a[3])//2); break
P
)
  echo "TAP $1 -> $B"; [ -n "$B" ] && adb shell input tap $B
}
fix() { adb emu geo fix $1 $2 10 9 ${3:-0} >/dev/null; }
adb install -g test.apk || exit 1
adb shell settings put secure location_mode 3; adb shell settings put global hide_error_dialogs 1
# what version 1 leaves behind must be cleaned up
adb shell run-as gr.ploigisi mkdir -p no_backup; adb shell run-as gr.ploigisi touch no_backup/valhalla.tar no_backup/search.db no_backup/data.txt
adb shell cmd connectivity airplane-mode enable; adb shell svc wifi disable; adb shell svc data disable; sleep 3
adb shell ping -c1 -W2 8.8.8.8 | tail -2
adb shell pm disable-user com.google.android.apps.nexuslauncher >/dev/null 2>&1; adb shell am force-stop com.google.android.apps.nexuslauncher; adb logcat -c; (adb logcat -v time > shots/log.txt) &
( for i in $(seq 1 9999); do [ -f stopfix ] && break; fix 22.9510 40.6338; sleep 2; done ) & 
adb shell am start -W -n gr.ploigisi/.MainActivity; sleep 6; shot 01-install
for i in $(seq 1 60); do adb shell run-as gr.ploigisi ls no_backup 2>/dev/null | grep -q current.txt && break; sleep 3; done; echo "installed after $i"; adb shell run-as gr.ploigisi ls no_backup | sed "s/^/maps-ls /"
sleep 15; tap "Close app"; tap "Wait"; sleep 2; shot 02-map
go() { adb shell "am start -n gr.ploigisi/.MainActivity $1" >/dev/null; }
say() { go "--es say '$1'"; }
geo() { adb shell "am start -a android.intent.action.VIEW -d 'geo:$1?q=$1($2)' gr.ploigisi" >/dev/null; }
tap "Ρυθμίσεις"; sleep 2; shot 03-settings; tap "Μέρα"; sleep 2; tap "Πίσω"; sleep 2
geo 40.6326,22.9407 "Aristotelous"; sleep 10; shot 04-route; go "--ez stray true"; sleep 1; tap "Εικονική οδήγηση"; sleep 12; shot 05-drive
for i in $(seq 1 40); do grep -q "NEW ROUTE" shots/log.txt && break; sleep 1; done; sleep 2; shot 06-new-route; tap "Τέλος"; sleep 3
geo 40.0969,23.3119 "Sani"; sleep 12; go "--ez stray true"; sleep 1; tap "Εικονική οδήγηση"; for i in $(seq 1 50); do [ $(grep -c "NEW ROUTE" shots/log.txt) -ge 2 ] && break; sleep 1; done; sleep 2; shot 07-new-route-far; tap "Τέλος"; sleep 2
geo 40.6326,22.9407 "Aristotelous"; sleep 10; tap "Εικονική οδήγηση"; sleep 45; shot 08-drive-on; tap "Τέλος"; sleep 2
adb shell input tap 400 220; sleep 3; adb shell input text "tsimiski%s48"; sleep 4; shot 09-typed
grep -E "Ploigisi|AndroidRuntime|FATAL" shots/log.txt | cut -c1-260 | tail -200
touch stopfix; sleep 3; pkill -f "adb logcat"; rm -f shots/u.xml; exit 0
