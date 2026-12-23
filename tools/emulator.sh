#!/bin/bash
# Runs the app with every network switched off and takes pictures of each step.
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
adb shell settings put secure location_mode 3
adb shell cmd connectivity airplane-mode enable; adb shell svc wifi disable; adb shell svc data disable; sleep 3
adb shell ping -c1 -W2 8.8.8.8 | tail -2
adb logcat -c; (adb logcat -v time > shots/log.txt) &
( for i in $(seq 1 9999); do [ -f stopfix ] && break; fix 22.9510 40.6338; sleep 2; done ) & 
adb shell am start -W -n gr.ploigisi/.MainActivity; sleep 6; shot 01-install
for i in $(seq 1 60); do adb shell run-as gr.ploigisi ls no_backup 2>/dev/null | grep -q data.txt && break; sleep 3; done; echo "installed after $i"
sleep 25; shot 02-map
adb shell input tap 400 220; sleep 4; shot 03-search
adb shell input text "leykos%spyrgos"; sleep 4; shot 04-results
tap "Λευκός Πύργος"; sleep 9; shot 04b-chosen; tap "Αποθήκευση"; tap "Καθαρισμός"; sleep 3; tap "Βενζινάδικα"; sleep 3; shot 04c-fuel; tap "Πίσω"; sleep 1
adb shell "am start -a android.intent.action.VIEW -d 'geo:40.62640,22.94840?q=40.62640,22.94840(White%20Tower)' gr.ploigisi"; sleep 14; shot 05-route
tap "Εικονική οδήγηση"; sleep 8; shot 06-drive; sleep 12; shot 07-drive; tap "Ημέρα ή νύχτα"; sleep 8; shot 08-drive; sleep 15; shot 09-drive
tap "Τέλος"; sleep 5; shot 10-end
# real GPS: start guidance, then leave the route
adb shell "am start -a android.intent.action.VIEW -d 'geo:40.0969,23.3119?q=40.0969,23.3119(Sani)' gr.ploigisi"; sleep 15; shot 11-sani
tap "Έναρξη"; sleep 6; shot 12-gps; touch stopfix; sleep 3
for i in $(seq 0 14); do fix $(python3 -c "print(22.9560+$i*0.00015)") $(python3 -c "print(40.6275-$i*0.0001)") 25; sleep 1; done
sleep 5; shot 13-reroute; adb shell input keyevent HOME; sleep 4; adb shell dumpsys activity services gr.ploigisi | grep -E "isForeground|foregroundServiceType" | head; adb shell am start -n gr.ploigisi/.MainActivity; sleep 4; shot 14-back
tap "Τέλος"; sleep 3
adb shell "am start -a android.intent.action.VIEW -d 'geo:0,0?q=Tsimiski+45' gr.ploigisi"; sleep 5; shot 15-address
adb shell "am start -a android.intent.action.VIEW -d 'geo:37.9755,23.7348?q=37.9755,23.7348(Syntagma)' gr.ploigisi"; sleep 18; shot 16-athens
grep -E "Ploigisi|AndroidRuntime|FATAL|Mbgl" shots/log.txt | cut -c1-260 | tail -150
rm -f shots/u.xml; exit 0
