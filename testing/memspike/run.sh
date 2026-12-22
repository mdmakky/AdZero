#!/bin/bash
# usage: run.sh SERIAL APK LABEL fw|nofw SAMPLES INTERVAL_S [dumpheap]
# Fresh install (uninstall first), onboarding, protection on (firewall optional), HOME, then samples.
export ANDROID_SERIAL=$1; APK=$2; L=$3; MODE=$4; N=$5; IV=$6; DH=$7
OUT=/tmp/sm/data/$ANDROID_SERIAL-$L; mkdir -p $OUT
tap() {
  for try in 1 2 3; do
    adb shell uiautomator dump /sdcard/u.xml >/dev/null
    xy=$(adb shell cat /sdcard/u.xml | python3 -c "
import sys,re
m=re.search(r'text=\"'+re.escape(sys.argv[1])+r'\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"',sys.stdin.read())
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else exit(1)" "$1") && { adb shell input tap $xy; sleep 2; return 0; }
    sleep 2
  done
  echo "not on screen: $1" >&2; return 1
}
adb uninstall --user 0 app.adzero >/dev/null 2>&1
adb install --user 0 $APK >/dev/null || exit 1
adb shell appops set --user 0 app.adzero ACTIVATE_VPN allow
adb shell pm grant --user 0 app.adzero android.permission.POST_NOTIFICATIONS || true
for k in 1 2 3 4; do
  adb shell input keyevent KEYCODE_WAKEUP; sleep 1; adb shell wm dismiss-keyguard; sleep 1
  adb shell dumpsys window | grep -q "isKeyguardShowing=true" || break
  adb shell input swipe 540 1900 540 500 300; sleep 2
done
adb shell dumpsys window | grep -q "isKeyguardShowing=true" && { echo "keyguard still showing" >&2; exit 1; }
adb shell am start --user 0 -S -n app.adzero/.MainActivity >/dev/null; sleep 4
tap "Continue" && tap "Continue" && tap "Get started" || true
if [ "$MODE" = fw ]; then
  tap "App firewall · Experimental" || exit 1
  tap "Turn on" || true
  tap "Continue" || true
  adb shell input keyevent KEYCODE_BACK; sleep 1
fi
tap "Turn on" || true
sleep 5
adb shell dumpsys connectivity | grep "InterfaceName: tun0" > $OUT/tun.txt
echo "tun: $(cat $OUT/tun.txt | grep -o 'MTU: [0-9]*')"
adb shell dumpsys meminfo app.adzero > $OUT/fg.txt
adb shell input keyevent KEYCODE_HOME; sleep 15
for i in $(seq $N); do
  adb shell dumpsys meminfo app.adzero > $OUT/bg$i.txt
  adb shell "grep -E 'MemAvailable|MemFree' /proc/meminfo" >> $OUT/bg$i.txt
  echo "sample $i $(date +%T) pss=$(awk '/TOTAL PSS:/ {print $3; exit}' $OUT/bg$i.txt) $(grep MemAvailable $OUT/bg$i.txt)"
  [ $i -lt $N ] && sleep $IV
done
if [ -n "$DH" ]; then
  adb shell am dumpheap --user 0 app.adzero /data/local/tmp/az.hprof && sleep 10
  adb pull /data/local/tmp/az.hprof $OUT/az.hprof >/dev/null && adb shell rm /data/local/tmp/az.hprof
  adb shell dumpsys meminfo app.adzero > $OUT/afterdump.txt
  ls -la $OUT/az.hprof
fi
if [ -n "$RESTART" ]; then
  # Service-only: reinstall the same APK; MY_PACKAGE_REPLACED -> RestoreReceiver restarts protection, no Activity.
  adb install -r --user 0 $APK >/dev/null; sleep 30
  adb shell dumpsys connectivity | grep "InterfaceName: tun0" > $OUT/tun2.txt
  echo "after reinstall tun: $(grep -o 'MTU: [0-9]*' $OUT/tun2.txt) activities: $(adb shell dumpsys meminfo app.adzero | grep -o 'Activities: *[0-9]*')"
  for i in $(seq $N); do
    adb shell dumpsys meminfo app.adzero > $OUT/svc$i.txt
    adb shell "grep -E 'MemAvailable|MemFree' /proc/meminfo" >> $OUT/svc$i.txt
    echo "svc sample $i $(date +%T) pss=$(awk '/TOTAL PSS:/ {print $3; exit}' $OUT/svc$i.txt) $(grep MemAvailable $OUT/svc$i.txt)"
    [ $i -lt $N ] && sleep $IV
  done
  if [ -n "$DH" ]; then
    adb shell am dumpheap --user 0 app.adzero /data/local/tmp/az.hprof && sleep 10
    adb pull /data/local/tmp/az.hprof $OUT/svc.hprof >/dev/null && adb shell rm /data/local/tmp/az.hprof
  fi
fi
