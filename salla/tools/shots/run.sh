#!/usr/bin/env bash
# Pictures of مساعد الطلبات's screens, taken in an Android emulator with made-up data (seed.py) — to see a design
# before it reaches any phone. Run by .github/workflows/salla-shots.yml; the pictures land in shots/.
set -u
PKG=com.aborazan.salla
APK=salla/build/outputs/apk/debug/salla-debug.apk
HERE=$(cd "$(dirname "$0")" && pwd)
OUT=shots
mkdir -p "$OUT"

shot() { sleep "${2:-1.2}"; adb exec-out screencap -p > "$OUT/$1.png"; echo "📸 $1"; }
start() { adb shell am start -W -n $PKG/.MainActivity > /dev/null; }
stop() { adb shell am force-stop $PKG; }
swipe() { adb shell input swipe "$1" "$2" "$3" "$4" "${5:-500}"; }
size() { adb shell wm size | tail -1 | grep -oE '[0-9]+x[0-9]+'; }
prefs() { # the app's settings files, written as the app itself (it is a debug build)
  for f in "$1"/*.xml; do
    n=$(basename "$f")
    adb shell "run-as $PKG sh -c 'mkdir -p shared_prefs && cat > shared_prefs/$n'" < "$f"
  done
  adb shell "run-as $PKG ls -la shared_prefs" < /dev/null
}

adb root > /dev/null 2>&1; sleep 2; adb wait-for-device
# the clock at about two in the afternoon, wherever this runs (Etc/GMT-3 is three hours ahead of UTC)
H=$(date -u +%-H); OFF=$((14 - H))
if [ "$OFF" -gt 0 ]; then TZN="Etc/GMT-$OFF"; elif [ "$OFF" -lt 0 ]; then TZN="Etc/GMT+$((-OFF))"; else TZN="Etc/GMT"; fi
adb shell setprop persist.sys.timezone "$TZN"
adb shell settings put global auto_time_zone 0
echo "clock: $TZN — $(adb shell date)"

adb install -r "$APK" || exit 1
W=$(size | cut -dx -f1); HT=$(size | cut -dx -f2); CX=$((W / 2))
echo "screen ${W}x${HT}, density $(adb shell wm density | tail -1)"

# ---- 1. a new phone: only the licence
python3 "$HERE/seed.py" /tmp/seed-a "$OFF" license
prefs /tmp/seed-a
start; shot 01-new-phone 2.5
swipe $CX $((HT * 3 / 4)) $CX $((HT / 4)); shot 02-new-phone-down

# ---- 2. a working day: orders, labels, a stop, the lists; the bubble on; WhatsApp "installed" (an empty package)
stop
python3 "$HERE/seed.py" /tmp/seed-b "$OFF" full
prefs /tmp/seed-b
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1); PF=$(ls -d "$ANDROID_HOME"/platforms/android-* | sort -V | tail -1)
mkdir -p /tmp/wa && cat > /tmp/wa/AndroidManifest.xml <<XML
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.whatsapp" android:versionCode="1" android:versionName="1">
  <uses-sdk android:minSdkVersion="29" android:targetSdkVersion="34" />
  <application android:label="WhatsApp (empty)" android:hasCode="false" />
</manifest>
XML
"$BT/aapt2" link -o /tmp/wa/u.apk --manifest /tmp/wa/AndroidManifest.xml -I "$PF/android.jar" \
  && "$BT/zipalign" -f 4 /tmp/wa/u.apk /tmp/wa/wa.apk \
  && "$BT/apksigner" sign --ks app/laqta.keystore --ks-pass pass:laqta123 --key-pass pass:laqta123 /tmp/wa/wa.apk \
  && adb install /tmp/wa/wa.apk || echo "⚠️ no empty WhatsApp: the first-run card stays"
adb shell settings put secure enabled_accessibility_services $PKG/$PKG.Bubble
adb shell settings put secure accessibility_enabled 1
sleep 3

# the opening, filmed (its frames are cut out later)
adb shell "screenrecord --time-limit 9 --bit-rate 6000000 /sdcard/intro.mp4" < /dev/null &
REC=$!
sleep 1.5; adb shell am start -n $PKG/.MainActivity > /dev/null
wait $REC; adb pull /sdcard/intro.mp4 "$OUT/intro.mp4" > /dev/null 2>&1 || echo "⚠️ no film"
shot 03-home 0.5
for i in 1 2 3 4; do swipe $CX $((HT * 7 / 10)) $CX $((HT * 3 / 10)) 600; shot 04-home-down-$i 1; done
adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 && adb pull /sdcard/ui.xml "$OUT/ui-bottom.xml" > /dev/null 2>&1

# ---- 2a. 🎙 «تحدث معي»: hearing, a question, and the order read back (the answers handed in by adb; no microphone, no internet)
adb shell pm grant $PKG android.permission.RECORD_AUDIO > /dev/null 2>&1
adb shell "run-as $PKG sh -c 'mkdir -p files/test-pages'"
talk() { adb shell am force-stop $PKG; adb shell "am start -W -n $PKG/.TalkActivity --es demo '$2'" > /dev/null; shot "$1" 2.5; }
talk 05-talk-hear 'x'
talk 06-talk-ask '{"name":"سيد الشلمي","city":"جدة"}'
talk 07-talk-card '{"name":"سيد الشلمي","phone":"0500000000","city":"جدة","district":"حي الحرازات","items":[{"q":"ميني مستكه","n":2}],"amount":"350","pay":"paid","ship":"pickup"}'
adb logcat -d -b crash > "$OUT/crash-talk.txt" 2>/dev/null
adb shell "run-as $PKG sh -c 'rm -rf files/test-pages'"

exit 0
# ---- 2b. 🎁 the coupons screen: before any read, then with sixty-three made-up coupons read whole, a delete picked
tap() { # tap «a text on the screen» [which one]
  adb shell uiautomator dump /sdcard/t.xml > /dev/null 2>&1; adb pull /sdcard/t.xml /tmp/t.xml > /dev/null 2>&1
  P=$(python3 "$HERE/tap.py" /tmp/t.xml "$1" "${2:-0}")
  if [ -n "$P" ]; then adb shell input tap $P; sleep 1; else echo "⚠️ not on screen: $1"; fi
}
adb shell am start -W -n $PKG/.CouponsActivity > /dev/null; shot 10-coupons-never 2
python3 "$HERE/seed.py" /tmp/seed-c "$OFF" coupons
stop
adb shell "run-as $PKG sh -c 'mkdir -p files && cat > files/coupons.json'" < /tmp/seed-c/coupons.json
adb shell am start -W -n $PKG/.CouponsActivity > /dev/null; shot 11-coupons-read 2
tap "كل الكوبونات إلا"; shot 12-coupons-all-but 0.5
tap "☑️ مفعل"; shot 13-coupons-keep-active 0.5
swipe $CX $((HT * 7 / 10)) $CX $((HT * 3 / 10)) 300; shot 14-coupons-list 0.8
for i in 1 2 3 4 5 6 7 8 9 10 11 12; do swipe $CX $((HT * 8 / 10)) $CX $((HT * 1 / 10)) 120; done; shot 15-coupons-bottom 0.8
tap "🗑 احذف"; shot 16-coupons-confirm 0.8
tap "class:android.widget.EditText"; adb shell input text 36; shot 17-coupons-count-typed 0.8
adb shell input keyevent 4; adb shell input keyevent 4; sleep 1
adb logcat -d -b crash > "$OUT/crash-coupons.txt" 2>/dev/null

# ---- 2c. 🎁 the whole way, on a stand-in for Salla's page (tools/shots/pages: made-up coupons, nothing asked from Salla):
#          read the page → pick the disabled ones → the count typed → deleted one by one → read again → the report
waitfor() { # waitfor «a text» [seconds]: until it is on the screen
  for i in $(seq 1 $(( ${2:-60} / 3 ))); do
    rm -f /tmp/t.xml; adb shell uiautomator dump /sdcard/t.xml > /dev/null 2>&1; adb pull /sdcard/t.xml /tmp/t.xml > /dev/null 2>&1
    grep -q "$1" /tmp/t.xml 2>/dev/null && return 0
    sleep 2
  done
  echo "⚠️ never came: $1"; return 1
}
stop
adb shell "run-as $PKG sh -c 'rm -f files/coupons*.json; mkdir -p files/test-pages'"
python3 "$HERE/pages.py" /tmp/pages > /dev/null
for f in /tmp/pages/*.html; do adb shell "run-as $PKG sh -c 'cat > files/test-pages/$(basename "$f")'" < "$f"; done
adb logcat -c
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS > /dev/null 2>&1   # (Android 13+: or its question sits over the page and takes the Back key)
adb shell am start -W -n $PKG/.CouponsActivity > /dev/null; sleep 2
tasks() { { echo "===== $1"; adb shell dumpsys activity activities | grep -E "^ *\* (Task|Hist)|TaskRecord\{|Hist +#|mResumedActivity|topResumedActivity" | grep -E "salla|Resumed" | cut -c1-200; } >> "$OUT/flow-tasks.txt" 2>&1; }
tap "اقرأ الكوبونات من سلة"; shot 18-flow-reading 7
waitfor "قريت كل الكوبونات" 240; shot 19-flow-read 1; tasks "after the read"
tap "كوبونات أحددها"; tap "☑️ معطل"
for i in 1 2 3 4 5 6 7 8 9 10 11 12; do swipe $CX $((HT * 8 / 10)) $CX $((HT * 1 / 10)) 120; done
tap "🗑 احذف"; tap "class:android.widget.EditText"; adb shell input text 9; shot 20-flow-count 0.8
tap "=احذف"; shot 21-flow-deleting 12; tasks "deleting"
waitfor "اللي انحذف" 420; shot 22-flow-report 1; tasks "the report"
adb shell "run-as $PKG sh -c 'cat files/coupons*.json'" > "$OUT/flow-coupons.json" 2>/dev/null
# Back pressed in the middle of a delete: it must not cut the job (here the bubble is off: the screen stays) — the report still comes, the scheduled ones gone
adb shell am start -W -f 0x18000000 -n $PKG/.CouponsActivity > /dev/null; shot 23-flow-after 2
tap "كوبونات أحددها"; tap "☑️ مجدول"
for i in 1 2 3 4 5 6 7 8 9 10 11 12; do swipe $CX $((HT * 8 / 10)) $CX $((HT * 1 / 10)) 120; done
tap "🗑 احذف"; tap "class:android.widget.EditText"; adb shell input text 9; sleep 1
tap "=احذف"; sleep 10; adb shell input keyevent 4; shot 24-flow-back-pressed 1.5; tasks "Back pressed while deleting"
waitfor "اللي انحذف" 300; shot 25-flow-back-end 1; tasks "after the job that had Back pressed"
adb shell "run-as $PKG sh -c 'cat files/coupons*.json'" > "$OUT/flow-coupons-2.json" 2>/dev/null

# ---- 2d. ➕ a new coupon. First the trial the chat can ask for (the form filled and read back, never saved), then one for everyone,
#          then one for a customer: the app's form, the summary, the stand-in for Salla's form filled and saved, the list read again, the report
adb shell "am start -W -n $PKG/.SallaWebActivity --es couponNew '{\"c\":\"TST123\",\"n\":\"x\",\"t\":\"percentage\",\"a\":\"10\",\"exp\":[2027,2,3,23,59],\"lim\":1,\"per\":1,\"min\":100,\"max\":50}' --ez dry true --es remoteId t1" > /dev/null
waitfor "النموذج انعبّى" 120; shot 26-new-trial 1
has() { adb shell "run-as $PKG sh -c 'cat files/coupons*.json'" 2>/dev/null | grep -q "$1"; }
up() { for i in 1 2 3 4 5 6; do swipe $CX $((HT * 45 / 100)) $CX $((HT * 12 / 100)) 150; done; }
field() { tap "class:android.widget.EditText" "$1"; adb shell input text "$2"; sleep 0.5; }
adb shell am start -W -f 0x18000000 -n $PKG/.CouponsActivity > /dev/null; sleep 2
tap "كوبون للكل"; sleep 1.5
tap "مبلغ ثابت"; field 0 EID25; field 1 25; field 2 10; shot 27-new-form 0.5
up; tap "راجع وأنشئ"; shot 28-new-summary 1
tap "=أنشئ"; shot 29-new-creating 9
waitfor "الحالة: " 240; shot 30-new-report 1; tasks "a new coupon"
adb shell am start -W -f 0x18000000 -n $PKG/.CouponsActivity > /dev/null; shot 31-coupons-new-card 2
adb shell am start -W -n $PKG/.CouponNewActivity --ez customer true --es name Sara --es phone 0500000000 --es amount 15 > /dev/null; shot 31-cust-form 2
for i in 1 2 3 4 5 6; do swipe $CX $((HT * 8 / 10)) $CX $((HT * 1 / 10)) 150; done; tap "راجع وأنشئ"; shot 32-cust-summary 1
tap "=أنشئ"
for i in $(seq 1 60); do has '"c":"SARA' && break; sleep 4; done
shot 33-cust-after 5; tasks "a customer's coupon"
adb shell input keyevent 4; shot 34-cust-report 2
adb shell "run-as $PKG sh -c 'cat files/coupons*.json'" > "$OUT/flow-coupons-3.json" 2>/dev/null
adb logcat -d -b crash >> "$OUT/crash-coupons.txt" 2>/dev/null
adb logcat -d | grep -E "AndroidRuntime: (FATAL|Process|java|\tat)|chromium|com.aborazan.salla" | tail -200 > "$OUT/log-flow.txt" 2>/dev/null
adb shell "run-as $PKG sh -c 'rm -rf files/test-pages files/coupons*.json'"
stop; start; sleep 2

# ---- 3. other screens: narrower, narrow, big letters, a tablet, Arabic phone
view() { stop; start; shot "$1" 2.5; swipe $CX $((HT * 7 / 10)) $CX $((HT * 3 / 10)) 600; shot "$1-down" 1; }
D=$(adb shell wm density | tail -1 | grep -oE '[0-9]+')
adb shell wm density $((W * 160 / 360)); view 05-360dp
adb shell wm density $((W * 160 / 320)); view 06-320dp
adb shell wm density reset
adb shell settings put system font_scale 1.3; view 07-big-letters; adb shell settings put system font_scale 1.0
adb shell wm size 1600x2560; adb shell wm density 320; W=1600; HT=2560; CX=800; view 08-tablet
adb shell wm size reset; adb shell wm density reset
W=$(size | cut -dx -f1); HT=$(size | cut -dx -f2); CX=$((W / 2))
adb logcat -d -b crash > "$OUT/crash.txt" 2>/dev/null
adb logcat -d | grep -E "AndroidRuntime|com.aborazan.salla|requestLayout" | tail -300 > "$OUT/log.txt" 2>/dev/null
# a phone set to Arabic (the system restarts: only where it comes back quickly)
if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -ge 30 ]; then
  adb shell "setprop persist.sys.locale ar-SA; setprop ctl.restart zygote"; sleep 25; timeout 90 adb wait-for-device
  for i in $(seq 1 40); do [ "$(timeout 5 adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ] && break; sleep 2; done
  sleep 8; adb shell wm dismiss-keyguard; adb shell input keyevent 82; view 09-arabic-phone
  adb logcat -d -b crash >> "$OUT/crash.txt" 2>/dev/null
fi
ls -la "$OUT"
