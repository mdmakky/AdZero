#!/bin/bash
# One line per meminfo file: total PSS and the App Summary categories, native alloc/free, MemAvailable (MB).
for f in "$@"; do
awk -v f="$(basename $(dirname $f))/$(basename $f .txt)" '
/^ *Native Heap/ && NF>=9 {na=$(NF-1); nf=$NF}
/Java Heap:/ {j=$3} /Native Heap:/ {n=$3} /Code:/ {c=$2} /Stack:/ {s=$2} /Graphics:/ {g=$2}
/Private Other:/ {po=$3} /System:/ {sy=$2} /TOTAL PSS:/ {t=$3}
/Activities:/ {for(i=1;i<=NF;i++) if($i=="Activities:") a=$(i+1)}
/MemAvailable/ {m=$2}
END {printf "%-34s total %5.1f | java %4.1f native %5.1f (alloc %5.1f free %6.1f) code %4.1f stack %3.1f gfx %3.1f other %4.1f system %4.1f | act %s | MemAvail %d MB\n", f, t/1024, j/1024, n/1024, na/1024, nf/1024, c/1024, s/1024, g/1024, po/1024, sy/1024, a, m/1024}' $f
done
