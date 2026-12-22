#!/bin/bash
# Lockdown validation on a phone (docs/m2/validation.md). The phone's owner turns Android's VPN settings on and off
# by hand (Samsung asks for the PIN); this script does everything else and checks each phase.
# usage: testing/lockdown-s20.sh SERIAL HOST_IP PHASE
#   setup     block probe A on every network, turn the firewall on and protection on (AdZero UI, no PIN)
#   state     print Android's always-on/lockdown state and the tunnel
#   fw-on     lockdown on, firewall on:  A refused, B online, ads filtered
#   fw-off    turns the firewall off in AdZero, then checks: everyone online, ads filtered, still the full tunnel
#   killed    force-stops AdZero, then checks: nothing connects, not even DNS
#   restarted relaunches AdZero, then checks the fw-on expectations again
#   restore   turns the firewall off in AdZero and removes the rule (VPN settings stay with the owner)
# Needs: python3 testing/hostservers.py on HOST_IP; AdZero and both probes installed (testing/bench.sh does it).
set -u
export ANDROID_SERIAL=$1; HOST=$2; PHASE=$3
fails=0

probe() { adb shell am broadcast -f 32 -n app.adzero.probe.$1/app.adzero.probe.Probe "${@:2}" | grep -o 'data=".*"' | head -1; }
expect() { # name, pattern, result
  if [[ "$3" == *$2* ]]; then echo "PASS $1"; else echo "FAIL $1 (wanted '$2'): $3"; fails=$((fails+1)); fi
}
tap() {
  adb shell uiautomator dump /sdcard/u.xml >/dev/null
  xy=$(adb shell cat /sdcard/u.xml | python3 -c "
import sys,re
m=re.search(r'(?:text|content-desc)=\"'+re.escape(sys.argv[1])+r'\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"',sys.stdin.read())
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else exit(1)" "$1") || return 1
  adb shell input tap $xy; sleep 2
}
wake() { adb shell input keyevent KEYCODE_WAKEUP; adb shell input swipe 540 1900 540 500 300; sleep 1; }
# Brings AdZero to its home screen. Not "am start -S": that would kill the VPN service under lockdown.
app() {
  adb shell am start -n app.adzero/.MainActivity >/dev/null 2>&1; sleep 3
  for i in 1 2 3; do
    adb shell uiautomator dump /sdcard/u.xml >/dev/null
    adb shell cat /sdcard/u.xml | grep -q 'App firewall · Experimental' && return 0
    adb shell input keyevent KEYCODE_BACK; sleep 1.5
  done
  echo "FAIL AdZero home screen not reached"; exit 1
}
state() {
  echo "always-on=$(adb shell settings get secure always_on_vpn_app) $(lockdown)"
  adb shell dumpsys connectivity | grep "InterfaceName: tun0" | grep -o "MTU: [0-9]*\|Routes: \[ [^,]*" | tr '\n' ' '; echo
}
# Android 13 has no lockdown line in dumpsys vpn_management, so read the settings the VPN screen writes.
lockdown() { echo "lockdown=$( [ "$(adb shell settings get secure always_on_vpn_lockdown | tr -d '\r')" = 1 ] && echo true || echo false)"; }
tunnel() { adb shell dumpsys connectivity | grep "InterfaceName: tun0" | grep -o "MTU: [0-9]*" | head -1; }
online_checks() { # $1 = pattern for A, $2 = pattern for B
  expect "A tcp 1.1.1.1:443" "$1" "$(probe a --es op tcp --es host 1.1.1.1 --ei port 443)"
  expect "A http $HOST:8099" "$1" "$(probe a --es op tcp --es host $HOST --ei port 8099 --ez http true)"
  expect "B tcp 1.1.1.1:443" "$2" "$(probe b --es op tcp --es host 1.1.1.1 --ei port 443)"
  expect "B https example.com" "status=200" "$(probe b --es op https --es url https://example.com/)"
  expect "B udp $HOST:8098" "$2" "$(probe b --es op udp --es host $HOST --ei port 8098 --ei size 1400)"
  expect "B ads filtered" "addrs=0.0.0.0" "$(probe b --es op resolve --es host ad.doubleclick.net)"
  expect "B resolves example.com" " ok" "$(probe b --es op resolve --es host example.com)"
}
# Stops the run unless AdZero's firewall screen shows the "Firewall is off" banner.
assert_firewall_off() {
  wake; app; tap "App firewall · Experimental" || { echo "FAIL firewall screen not reached"; exit 1; }
  adb shell uiautomator dump /sdcard/u.xml >/dev/null
  if adb shell cat /sdcard/u.xml | grep -q 'text="Firewall is off'; then echo "PASS firewall off (banner shown)"
  else echo "FAIL firewall still on (no banner), stopping before the network checks"; exit 1; fi
  adb shell input keyevent KEYCODE_HOME
}
firewall_to() { # on|off, through the "Block apps per network" switch and its restart dialog
  wake; app; tap "App firewall · Experimental" || return 1
  adb shell uiautomator dump /sdcard/u.xml >/dev/null
  if adb shell cat /sdcard/u.xml | grep -q 'text="Firewall is off'; then now=off; else now=on; fi
  if [ $now != $1 ]; then
    tap "Firewall settings" && tap "Block apps per network" || { echo "could not reach the firewall switch"; return 1; }
    tap "Continue" || true; sleep 5
  fi
  adb shell input keyevent KEYCODE_HOME
}

for p in a b; do adb shell cmd deviceidle whitelist +app.adzero.probe.$p >/dev/null; done
case $PHASE in
  setup)
    wake; app
    tap "App firewall · Experimental"
    tap "Turn on" || true                          # absent when the firewall is already on
    tap "Continue" || true
    tap "AdZero probe" || true                     # the first probe row; its package is checked below
    adb shell uiautomator dump /sdcard/u.xml >/dev/null
    adb shell cat /sdcard/u.xml | grep -q 'text="app.adzero.probe.a"' || { echo "first probe row is not probe A"; exit 1; }
    adb shell cat /sdcard/u.xml | grep -q 'text="Blocked"' || { tap "Wi-Fi and other networks"; tap "Mobile data"; }
    adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 1
    tap "Turn on" || true                          # protection, on the home screen
    sleep 3; state
    expect "full tunnel" "MTU: 65535" "$(tunnel)"
    expect "A refused" "err=" "$(probe a --es op tcp --es host 1.1.1.1 --ei port 443)"
    expect "B online" " ok" "$(probe b --es op tcp --es host 1.1.1.1 --ei port 443)"
    adb shell input keyevent KEYCODE_HOME ;;
  state) state ;;
  fw-on|restarted)
    if [ $PHASE = restarted ]; then wake; app; adb shell input keyevent KEYCODE_HOME; sleep 5; fi
    state
    expect "lockdown on" "lockdown=true" "$(lockdown)"
    expect "full tunnel" "MTU: 65535" "$(tunnel)"
    online_checks "err=" " ok" ;;
  fw-off)
    firewall_to off || exit 1; assert_firewall_off; sleep 8; state   # the lockdown re-check runs every 5 s
    expect "lockdown on" "lockdown=true" "$(lockdown)"
    expect "full tunnel under lockdown" "MTU: 65535" "$(tunnel)"
    online_checks " ok" " ok" ;;
  killed)
    adb shell am force-stop app.adzero; sleep 3; state
    expect "lockdown on" "lockdown=true" "$(lockdown)"
    expect "A blocked by Android" "err=" "$(probe a --es op tcp --es host 1.1.1.1 --ei port 443)"
    expect "B blocked by Android" "EACCES" "$(probe b --es op tcp --es host 1.1.1.1 --ei port 443)"
    expect "B LAN blocked" "err=" "$(probe b --es op tcp --es host $HOST --ei port 8099 --ez http true)"
    expect "B UDP blocked" "err=" "$(probe b --es op udp --es host $HOST --ei port 8098 --ei size 1400)"
    expect "B DNS fails" "err=" "$(probe b --es op resolve --es host example.com)" ;;
  restore)
    # Probe A's rule goes back to "no rule" (not an explicit allow), then the firewall is turned off.
    wake; app; tap "App firewall · Experimental"; tap "AdZero probe"
    adb shell uiautomator dump /sdcard/u.xml >/dev/null
    adb shell cat /sdcard/u.xml | grep -q 'text="app.adzero.probe.a"' || { echo "FAIL first probe row is not probe A"; exit 1; }
    tap "Use the default for apps without a rule" || true
    adb shell uiautomator dump /sdcard/u.xml >/dev/null
    if adb shell cat /sdcard/u.xml | grep -q 'text="Follows the default for apps without a rule."'; then echo "PASS probe A rule removed"
    else echo "FAIL probe A still has a rule"; fails=$((fails+1)); fi
    adb shell input keyevent KEYCODE_HOME
    firewall_to off || exit 1; assert_firewall_off; state ;;
  *) echo "unknown phase $PHASE"; exit 2 ;;
esac
echo "phase=$PHASE failures=$fails"
exit $fails
