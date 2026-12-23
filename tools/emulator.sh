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
adb shell settings put secure location_mode 3; adb shell settings put global hide_error_dialogs 1
# what version 1 leaves behind must be cleaned up
adb shell run-as gr.ploigisi mkdir -p no_backup; adb shell run-as gr.ploigisi touch no_backup/valhalla.tar no_backup/search.db no_backup/data.txt
adb shell cmd connectivity airplane-mode enable; adb shell svc wifi disable; adb shell svc data disable; sleep 3
adb shell ping -c1 -W2 8.8.8.8 | tail -2
adb logcat -c; (adb logcat -v time > shots/log.txt) &
( for i in $(seq 1 9999); do [ -f stopfix ] && break; fix 22.9510 40.6338; sleep 2; done ) & 
adb shell am start -W -n gr.ploigisi/.MainActivity; sleep 6; shot 01-install
for i in $(seq 1 60); do adb shell run-as gr.ploigisi ls no_backup 2>/dev/null | grep -q current.txt && break; sleep 3; done; echo "installed after $i"; adb shell run-as gr.ploigisi ls no_backup | sed "s/^/maps-ls /"
sleep 25; shot 02-map
adb shell input tap 400 220; sleep 4; shot 03-search
adb shell input text "leykos%spyrgos"; sleep 4; shot 04-results
tap "Λευκός Πύργος"; sleep 9; shot 04b-chosen; tap "Αποθήκευση"; tap "Καθαρισμός"; sleep 3; tap "Βενζινάδικα"; sleep 3; shot 04c-fuel; tap "Πίσω"; sleep 1
adb shell "am start -a android.intent.action.VIEW -d 'geo:40.62640,22.94840?q=40.62640,22.94840(White%20Tower)' gr.ploigisi"; sleep 14; shot 05-route
tap "Εικονική οδήγηση"; sleep 12; shot 07-drive
say() { adb shell "am start -n gr.ploigisi/.MainActivity --es say '$1'" >/dev/null; }
say "βρες μου βενζινάδικο"; sleep 5; shot 20-voice-stop; say "ναι"; sleep 60; shot 21-to-stop
tap "Ημέρα ή νύχτα"; sleep 90; shot 22-arrived; tap "Συνέχεια"; sleep 8; shot 23-onward
tap "Τέλος"; sleep 5; shot 10-end
say "πήγαινέ με στη Σάνη"; sleep 9; shot 24-voice-ask; say "ναι"; sleep 6; shot 25-voice-go; tap "Τέλος"; sleep 3
say "πάμε στον Λευκό Πύργο"; sleep 8; say "όχι"; sleep 3; shot 26-voice-no; tap "Πίσω"; sleep 2; tap "Καθαρισμός"; tap "Πίσω"; sleep 1
# real GPS: start guidance, then leave the route
adb shell "am start -a android.intent.action.VIEW -d 'geo:40.0969,23.3119?q=40.0969,23.3119(Sani)' gr.ploigisi"; sleep 15; shot 11-sani
tap "Έναρξη"; sleep 6; shot 12-gps; touch stopfix; sleep 3
for i in $(seq 0 14); do fix $(python3 -c "print(22.9560+$i*0.00015)") $(python3 -c "print(40.6275-$i*0.0001)") 25; sleep 1; done
sleep 5; shot 13-reroute; adb shell input keyevent HOME; sleep 4; adb shell dumpsys activity services gr.ploigisi | grep -E "isForeground|foregroundServiceType" | head; adb shell am start -n gr.ploigisi/.MainActivity; sleep 4; shot 14-back
tap "Τέλος"; sleep 3
adb shell "am start -a android.intent.action.VIEW -d 'geo:0,0?q=Tsimiski+45' gr.ploigisi"; sleep 5; shot 15-address
adb shell "am start -a android.intent.action.VIEW -d 'geo:37.9755,23.7348?q=37.9755,23.7348(Syntagma)' gr.ploigisi"; sleep 18; shot 16-athens
sleep 1; adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 1; adb shell am force-stop gr.ploigisi; sleep 1
# the network comes back, and a newer map is waiting
adb shell cmd connectivity airplane-mode disable; adb shell svc wifi enable; adb shell svc data enable; sleep 12
adb shell am start -n gr.ploigisi/.MainActivity; sleep 8
adb shell am start -n gr.ploigisi/.MainActivity --ez oldmaps true; sleep 8; shot 30-new-map; tap "Ενημέρωση"; sleep 6; shot 31-loading
for i in $(seq 1 150); do grep -q "MAPS now" shots/log.txt && break; sleep 3; done; echo "updated after $i"; shot 32-updated
adb shell cmd connectivity airplane-mode enable; adb shell svc wifi disable; adb shell svc data disable; sleep 6; adb shell run-as gr.ploigisi ls -la no_backup no_backup/maps-*
say "πήγαινέ με στη Λάρισα"; sleep 10; shot 33-after-update; adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 1
adb shell am force-stop gr.ploigisi; adb shell am start -n gr.ploigisi/.MainActivity; sleep 12; shot 34-restart; adb shell input tap 400 220; sleep 4; adb shell input keyevent BACK; sleep 2; shot 35-maps-row
grep -E "Ploigisi|AndroidRuntime|FATAL|Mbgl" shots/log.txt | cut -c1-260 | tail -150
rm -f shots/u.xml; exit 0
