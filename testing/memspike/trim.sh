#!/bin/bash
# usage: trim.sh SERIAL LABEL LEVEL  - sends onTrimMemory(LEVEL) to the running app, samples before and 20 s after.
export ANDROID_SERIAL=$1; OUT=/tmp/sm/data/$1-$2; L=$3
adb shell dumpsys meminfo app.adzero > $OUT/pretrim-$L.txt
adb shell am send-trim-memory --user 0 app.adzero $L; sleep 20
adb shell dumpsys meminfo app.adzero > $OUT/trim-$L.txt
adb shell "grep -E 'MemAvailable' /proc/meminfo" >> $OUT/trim-$L.txt
