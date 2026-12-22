#!/bin/bash
# DNS latency through AdZero in DNS-only mode (firewall off), as an app sees it, measured by probe B.
# usage: testing/dns-latency.sh SERIAL APK [N=60]   (p99 needs N >= 100 to mean much)
# Installs APK fresh (signed release), turns protection on with the firewall off, then times N lookups of
# unique names (answered upstream) and N of blocked names (answered by AdZero). Unique names each time, so
# Android's own DNS cache never answers. Times include the broadcast to the probe, the same for every build.
set -e
export ANDROID_SERIAL=$1
APK=$2
N=${3:-60}

tap() {
  adb shell uiautomator dump /sdcard/u.xml >/dev/null
  xy=$(adb shell cat /sdcard/u.xml | python3 -c "
import sys,re
m=re.search(r'(?:text|content-desc)=\"'+re.escape(sys.argv[1])+r'\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"',sys.stdin.read())
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else exit(1)" "$1") || return 1
  adb shell input tap $xy; sleep 2
}
probe() { adb shell am broadcast -f 32 -n app.adzero.probe.b/app.adzero.probe.Probe "$@" | grep -o 'ms=[0-9]*' | cut -d= -f2; }

adb uninstall app.adzero >/dev/null 2>&1 || true
adb install "$APK" >/dev/null
adb shell appops set app.adzero ACTIVATE_VPN allow
adb shell pm grant app.adzero android.permission.POST_NOTIFICATIONS || true
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard
adb shell am start -n app.adzero/.MainActivity >/dev/null; sleep 3
tap "Continue" && tap "Continue" && tap "Get started" || true
tap "Turn on"
sleep 5
adb shell dumpsys connectivity | grep "InterfaceName: tun0" | grep -q "MTU: 1500" || { echo "DNS-only tunnel not up"; exit 1; }

for i in 1 2 3 4 5; do probe --es op resolve --es host warm$i.example.com >/dev/null; done
r=$RANDOM
up=(); blocked=()
for i in $(seq "$N"); do
  up+=("$(probe --es op resolve --es host u$r-$i.example.com)")
  blocked+=("$(probe --es op resolve --es host b$r-$i.doubleclick.net)")
done
stats() { printf '%s\n' "$@" | sort -n | awk '{a[NR]=$1} END {printf "median=%d p95=%d p99=%d n=%d\n", a[int((NR+1)/2)], a[int(NR*0.95+0.5)], a[int(NR*0.99+0.5)], NR}'; }
echo "upstream $(stats "${up[@]}")"
echo "blocked  $(stats "${blocked[@]}")"
adb uninstall app.adzero >/dev/null
