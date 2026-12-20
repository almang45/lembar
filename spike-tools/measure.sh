#!/bin/bash
# Spike C measurement: fast scroll + double-tap zoom, sampling meminfo and gfxinfo.
# Usage: measure.sh <serial> <MODE> [flicks-per-direction] [rounds]
set -u
export PATH="$PATH:${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools"
S=$1; MODE=$2; FLICKS=${3:-15}; ROUNDS=${4:-3}
P=org.coepoe.app.lembar.debug
a() { adb -s "$S" "$@"; }
alive() { a shell pidof $P >/dev/null; }
mem() { # label: Java, Native, Graphics, TOTAL PSS (KB) from the App Summary
  a shell dumpsys meminfo $P | awk -v l="$1" '
    /Java Heap:/ {j=$3} /Native Heap:/ {n=$3} /Graphics:/ {g=$2} /TOTAL PSS:/ {t=$3}
    END { printf "%-14s java=%6d native=%6d graphics=%6d totalPss=%7d KB\n", l, j, n, g, t }'
}
flick() { a shell input swipe 540 $1 540 $2 60; }
a logcat -c; a logcat -b crash -c
a shell am force-stop $P
a shell am start -W -n $P/org.coepoe.app.lembar.MainActivity --es spike "$MODE" | grep -E 'TotalTime'
sleep 5; mem start
a shell dumpsys gfxinfo $P reset >/dev/null
for r in $(seq 1 "$ROUNDS"); do
  for _ in $(seq 1 "$FLICKS"); do flick 2100 300; done
  [ "$r" = 1 ] && a exec-out screencap -p > "${TMPDIR:-/tmp}/spike-$MODE-r1-bottom.png"
  alive && mem "r$r-bottom" || { echo "r$r: PROCESS DIED"; break; }
  for _ in $(seq 1 "$FLICKS"); do flick 300 2100; done
  alive && mem "r$r-top" || { echo "r$r: PROCESS DIED"; break; }
done
a shell dumpsys gfxinfo $P | grep -E 'Total frames rendered|Janky frames:|50th|90th|95th|99th' | sed 's/^/scroll  /'
if alive; then
  a shell dumpsys gfxinfo $P reset >/dev/null
  a shell 'input tap 540 1200 & sleep 0.12; input tap 540 1200; wait'; sleep 2
  for _ in 1 2 3 4 5 6; do a shell input swipe 700 1800 300 600 400; done
  for _ in 1 2 3 4 5 6; do flick 2100 300; done
  alive && mem zoomed-pan || echo "zoom: PROCESS DIED"
  a shell dumpsys gfxinfo $P | grep -E 'Total frames rendered|Janky frames:|90th|99th' | sed 's/^/zoom    /'
fi
a logcat -d | grep -iE 'OutOfMemory|too large|Fatal signal|lowmemorykiller|FATAL' | head -5
a logcat -d -b crash | grep -E 'FATAL|Exception|Error' | head -5
