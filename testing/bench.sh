#!/bin/bash
# CPU cost of firewall mode on a device, measured from outside (no test runner in the process).
# usage: [MIB=64|1] testing/bench.sh SERIAL HOST_IP [RUNS=3]   (MIB=1 uses the 1 MiB creative.bin, for slow Wi-Fi:
#   a 64 MiB download over a few Mbit/s outlasts the broadcast timeout and Android kills the probe)
# Needs: python3 testing/hostservers.py on HOST_IP; both probe APKs installed (:testing:probe:installADebug/installBDebug);
# Installs a release build signed with the debug key, steps through onboarding if shown, and turns on the firewall.
set -e
export ANDROID_SERIAL=$1; HOST=$2; RUNS=${3:-3}
MIB=${MIB:-64}
URL="http://$HOST:8099/$([ "$MIB" = 1 ] && echo creative.bin || echo 64m.bin)"
SDK=/opt/homebrew/share/android-commandlinetools
APKSIGNER=$(ls -d $SDK/build-tools/*/ | sort -V | tail -1)apksigner

./gradlew -q :app:assembleRelease
APK=app/build/outputs/apk/release/app-release-unsigned.apk
$APKSIGNER sign --ks ~/.android/debug.keystore --ks-pass pass:android --out /tmp/adzero-release.apk $APK
adb install -r /tmp/adzero-release.apk >/dev/null

probe() { adb shell am broadcast -f 32 -n app.adzero.probe.b/app.adzero.probe.Probe "$@" | grep -o 'data=.*' ; }
cpu() { adb shell cat /proc/$(adb shell pidof app.adzero)/stat | awk '{print ($14+$15)*10}'; }
pss() { adb shell dumpsys meminfo app.adzero | awk '/TOTAL PSS:/ {print $3; exit} /^ *TOTAL / {print $2; exit}'; }
# Taps the centre of the first node whose text is exactly $1; tries 3 times (a dialog or animation may cover it),
# then fails if it is not on screen.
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

for p in a b; do adb shell cmd deviceidle whitelist +app.adzero.probe.$p >/dev/null; done
adb shell appops set app.adzero ACTIVATE_VPN allow
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard; adb shell input swipe 540 1900 540 500 300; sleep 1
adb shell am start -S -n app.adzero/.MainActivity >/dev/null; sleep 3
tap "Continue" && tap "Continue" && tap "Get started" || true   # onboarding, on a fresh install
adb shell pm grant app.adzero android.permission.POST_NOTIFICATIONS || true
tap "App firewall · Experimental"
tap "Turn on" || true            # absent when the firewall is already on
tap "Continue" || true           # the restart dialog, only shown while protection runs
adb shell input keyevent KEYCODE_BACK; sleep 1
tap "Turn on" || true            # protection on the home screen
sleep 3
# ip link is not allowed for the shell on Samsung phones, so read the tunnel from ConnectivityService.
adb shell dumpsys connectivity | grep "InterfaceName: tun0" | grep -q "MTU: 65535" || { echo "firewall tunnel not up"; exit 1; }

probe --es op download --es url $URL >/dev/null   # warm up JIT and server cache
c0=$(cpu); t=""
for i in $(seq $RUNS); do t="$t $(probe --es op download --es url $URL | grep -o 'ms=[0-9]*' | tail -1)"; done
c1=$(cpu)
echo "mtu=65535 download:$t  cpu_ms=$((c1-c0)) per_MiB=$(( (c1-c0) / (MIB*RUNS) ))  pss_kb=$(pss)"
# Idle: 20 s with nothing transferring.
c0=$(cpu); sleep 20; c1=$(cpu)
echo "idle_20s cpu_ms=$((c1-c0)) pct=$(python3 -c "print(round(($c1-$c0)/200,2))")"
# The targets are for the service, so also measure with AdZero in the background (no UI drawing).
adb shell input keyevent KEYCODE_HOME; sleep 15
for i in 1 2 3; do c0=$(cpu); sleep 20; c1=$(cpu); echo "background idle_20s cpu_ms=$((c1-c0)) pct=$(python3 -c "print(round(($c1-$c0)/200,2))")"; done
echo "background pss_kb=$(pss)"
