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
adb shell pm disable-user com.google.android.apps.nexuslauncher >/dev/null 2>&1; adb shell am force-stop com.google.android.apps.nexuslauncher; adb logcat -c; (adb logcat -v time > shots/log.txt) &
( for i in $(seq 1 9999); do [ -f stopfix ] && break; fix 22.9510 40.6338; sleep 2; done ) & 
adb shell am start -W -n gr.ploigisi/.MainActivity; sleep 6; shot 01-install
for i in $(seq 1 60); do adb shell run-as gr.ploigisi ls no_backup 2>/dev/null | grep -q current.txt && break; sleep 3; done; echo "installed after $i"; adb shell run-as gr.ploigisi ls no_backup | sed "s/^/maps-ls /"
sleep 25; tap "Close app"; tap "Wait"; sleep 2; shot 02-map
go() { adb shell "am start -n gr.ploigisi/.MainActivity $1" >/dev/null; }
say() { go "--es say '$1'"; }
geo() { adb shell "am start -a android.intent.action.VIEW -d 'geo:$1?q=$1($2)' gr.ploigisi" >/dev/null; }
hold() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml shots/u.xml >/dev/null 2>&1; Y=$(python3 -c "
import re;s=open('shots/u.xml',encoding='utf8').read();m=re.search(r'text=\"$1\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',s);print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2)"); echo "HOLD $1 $Y"; adb shell input swipe $Y $Y 900; }
adb shell input tap 400 220; sleep 4; shot 03-search
adb shell input text "leykos%spyrgos"; sleep 4; shot 04-results
tap "Λευκός Πύργος"; sleep 9; shot 05-chosen
tap "Αποθήκευση"; sleep 3; shot 06-name; tap "Σπίτι"; sleep 1; tap "Αποθήκευση"; sleep 3; shot 07-named; tap "Καθαρισμός"; sleep 2; tap "Πίσω"; sleep 1
say "πάμε σπίτι"; sleep 7; shot 08-ask-home; say "Akiro."; sleep 3
say "πάμε στη δουλειά"; sleep 4; shot 09-no-work
say "Πήγαινε με τι μισκή 48."; sleep 8; shot 10-ask-tsimiski; say "όχι"; sleep 3; shot 11-options; tap "Πίσω"; tap "Καθαρισμός"; tap "Πίσω"; sleep 1
say "Πλαταμόναση πιαιία"; sleep 5; shot 12-which; say "το πρώτο"; sleep 8; shot 13-picked; say "όχι"; sleep 2; tap "Πίσω"; tap "Καθαρισμός"; tap "Πίσω"; sleep 1
for t in "Τσιμισκή σαράντα πέντε" "Αθήνα, αγαλάτσι." "Κέντρο δράμα." "στο κέντρο της Αθήνας" "Εγνατία εκατόν είκοσι" "πηλέα!" "Μετιτεράνια κόσμο." "Σταδίου 1, 105 64"; do say "$t"; sleep 6; say "άκυρο"; sleep 2; done
tap "Καθαρισμός"; sleep 1; tap "Πίσω"; sleep 1; adb shell input tap 400 220; sleep 2; adb shell input text "tsimiski%s54623"; sleep 4; shot 14-postcode; tap "Καθαρισμός"; sleep 1; adb shell input text "tsimiski%s48"; sleep 4; shot 14b-typed; tap "Καθαρισμός"; sleep 2; adb shell input keyevent BACK; sleep 1
adb shell input tap 400 220; sleep 3; shot 15-recents; hold "Λευκός Πύργος"; sleep 2; shot 16-hold; tap "Διαγραφή"; sleep 2; shot 17-deleted; adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 1
tap "Ρυθμίσεις"; sleep 3; shot 18-settings; tap "Νύχτα"; sleep 4; shot 19-settings-night; tap "Αυτόματα"; sleep 2; tap "Μέρα"; sleep 3; tap "Πίσω"; sleep 2
adb shell input keyevent HOME; go ""; sleep 2; fix 22.9484 40.6264; sleep 5; tap "Η θέση μου"; sleep 3; for z in 1 2 3; do adb shell "input tap 540 1300; input tap 540 1300"; sleep 2; done
go "--ei shove 170"; sleep 6; shot 20-tilted; tap "Ρυθμίσεις"; sleep 2; tap "Νύχτα"; sleep 3; tap "Πίσω"; sleep 6; shot 21-tilted-night; tap "Ρυθμίσεις"; sleep 2; tap "Μέρα"; sleep 2; tap "Πίσω"; sleep 2
geo 40.6326,22.9407 "Aristotelous"; sleep 12; shot 22-route; say "πάμε"; sleep 4; tap "Τέλος"; sleep 3
geo 40.6326,22.9407 "Aristotelous"; sleep 10; tap "Εικονική οδήγηση"; sleep 14; shot 23-drive; go "--ei shove -60"; sleep 5; shot 24-drive-flatter; sleep 15; shot 25-drive; sleep 15; shot 26-drive
say "βρες μου ένα βεζινάδικο"; sleep 6; shot 27-voice-stop; say "όχι"; sleep 2; tap "Ρυθμίσεις"; sleep 3; tap "Πάντα"; sleep 2; shot 28-saver; tap "Πίσω"; sleep 4; shot 29-saver-drive; tap "Ρυθμίσεις"; sleep 2; tap "Αυτόματα"; sleep 2; adb shell input keyevent BACK; sleep 1; tap "Τέλος"; sleep 3
# real GPS: start guidance, then leave the route
( fix 22.9510 40.6338; sleep 1; fix 22.9510 40.6338 ); sleep 2; geo 40.0969,23.3119 "Sani"; sleep 15; shot 11-sani
tap "Έναρξη"; sleep 6; touch stopfix; sleep 3
for i in $(seq 0 14); do fix $(python3 -c "print(22.9560+$i*0.00015)") $(python3 -c "print(40.6275-$i*0.0001)") 25; sleep 1; done
sleep 5; shot 30-reroute; adb shell input keyevent HOME; sleep 4; adb shell dumpsys activity services gr.ploigisi | grep -E "isForeground|foregroundServiceType" | head; go ""; sleep 4
tap "Τέλος"; sleep 3; geo 37.9755,23.7348 "Syntagma"; sleep 18; shot 31-athens
sleep 1; adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 1; adb shell am force-stop gr.ploigisi; sleep 1
# the network comes back, and a newer map is waiting
adb shell cmd connectivity airplane-mode disable; adb shell svc wifi enable; adb shell svc data enable; sleep 12
adb shell am start -n gr.ploigisi/.MainActivity; sleep 8
adb shell am start -n gr.ploigisi/.MainActivity --ez oldmaps true; sleep 8; shot 30-new-map; tap "Ενημέρωση"; sleep 6; shot 31-loading
for i in $(seq 1 150); do grep -q "MAPS now" shots/log.txt && break; sleep 3; done; echo "updated after $i"; shot 32-updated
adb shell cmd connectivity airplane-mode enable; adb shell svc wifi disable; adb shell svc data disable; sleep 6; adb shell run-as gr.ploigisi ls -la no_backup no_backup/maps-*
# the speech engine: fetched once, then used with every network off
adb shell cmd connectivity airplane-mode disable; adb shell svc wifi enable; adb shell svc data enable; sleep 14
tap "Ρυθμίσεις"; sleep 2; tap "Αυτόματα"; sleep 1; tap "Πίσω"; sleep 1; go "--ez getspeech true"; sleep 8; tap "Απόκρυψη"; tap "Ρυθμίσεις"; sleep 3; shot 40-speech-loading
for i in $(seq 1 200); do grep -q "SPEECH now" shots/log.txt && break; sleep 3; done; echo "speech after $i"; sleep 3; shot 41-speech-ready; tap "Πίσω"
adb shell cmd connectivity airplane-mode enable; adb shell svc wifi disable; adb shell svc data disable; sleep 5
adb push tools/test/larisa.wav /data/local/tmp/ >/dev/null; adb shell run-as gr.ploigisi mkdir -p files; adb shell run-as gr.ploigisi cp /data/local/tmp/larisa.wav files/
go "--es wav larisa.wav"; sleep 45; shot 42-heard; adb shell dumpsys meminfo gr.ploigisi | grep -E "TOTAL|Native Heap" | head -4; adb shell input keyevent BACK; sleep 2
go "--es wav larisa.wav"; sleep 12; shot 43-heard-again; adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 1
adb shell am force-stop gr.ploigisi; adb shell am start -n gr.ploigisi/.MainActivity; sleep 12; shot 44-restart
grep -E "Ploigisi|AndroidRuntime|FATAL|Mbgl" shots/log.txt | cut -c1-260 | tail -400
rm -f shots/u.xml; exit 0
