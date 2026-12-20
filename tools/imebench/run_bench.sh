#!/usr/bin/env bash
# Runs the full IME benchmark on the S20 for each keyboard; results land in results/<run>/.
# Usage: ./run_bench.sh <run-name> [ime-key ...]   (ime keys: jboard gboard samsung)
set -uo pipefail
cd "$(dirname "$0")"
A=~/bin/s20-adb
RUN=${1:?run name}; shift
KEYS=${*:-"jboard gboard samsung"}
OUT=results/$RUN; mkdir -p "$OUT"
FILES=/sdcard/Android/data/com.jboard.imebench/files
declare -A IME=( [jboard]=com.jboard.keyboard/.service.JboardInputMethodService
                 [gboard]=com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME
                 [samsung]=com.samsung.android.honeyboard/.service.HoneyBoardService )
inst() { $A shell "input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard" >/dev/null 2>&1; sleep 1; $A shell "am instrument -w $* com.jboard.imebench/.Bench" | grep -o 'result=.*'; }
pull() { $A shell "cat $FILES/$1.json" > "$OUT/$1.json"; }
stat_of() { local pkg=$1 pid; pid=$($A shell pidof "$pkg" | awk '{print $1}');
  echo "{\"pid\":\"$pid\",\"ticks\":\"$($A shell "cat /proc/$pid/stat 2>/dev/null | cut -d' ' -f14-15")\",\"pss_kb\":$($A shell "dumpsys meminfo $pkg | grep 'TOTAL PSS' | awk '{print \$3}'" | tr -d '\r' | head -1 || echo 0)}"; }
for k in $KEYS; do
  id=${IME[$k]}; pkg=${id%%/*}
  echo "== $k ($id)"
  $A shell "ime enable $id >/dev/null; ime set $id" ; sleep 3
  $A shell input keyevent KEYCODE_WAKEUP
  inst -e phase a11y -e tag ${k}_a11y; pull ${k}_a11y
  for try in 1 2; do
    inst -e phase calib -e tag ${k}_calib; pull ${k}_calib
    inst -e phase verify -e tag ${k}_verify; pull ${k}_verify
    grep -q '"ok": true' "$OUT/${k}_verify.json" && break
    echo "   verify failed (try $try): $(cat "$OUT/${k}_verify.json" | tr -d '\n ')"
  done
  $A shell "dumpsys gfxinfo $pkg reset" >/dev/null
  stat_of $pkg > "$OUT/${k}_res_before.json"
  inst -e phase type -e set sentences -e sigma 0 -e tag ${k}_clean;   pull ${k}_clean
  inst -e phase type -e set sentences -e sigma 0.25 -e tag ${k}_noisy; pull ${k}_noisy
  inst -e phase type -e set autocorrect -e tag ${k}_autocorrect;      pull ${k}_autocorrect
  inst -e phase type -e set preserve -e tag ${k}_preserve;            pull ${k}_preserve
  stat_of $pkg > "$OUT/${k}_res_after.json"
  $A shell "dumpsys gfxinfo $pkg" | grep -E 'Total frames|Janky frames:|50th|90th|95th|99th|Slow UI|Frame deadline' > "$OUT/${k}_gfx.txt"
  inst -e phase type -e set burst -e sigma 0 -e hold 25 -e gap 25 -e tag ${k}_burst; pull ${k}_burst
  inst -e phase show -e n 15 -e tag ${k}_show_warm; pull ${k}_show_warm
  # Cold: kill the keyboard process, then the first show has to start it again.
  for i in 1 2 3; do $A shell "am force-stop $pkg"; sleep 2; inst -e phase show -e n 1 -e tag ${k}_show_cold$i; pull ${k}_show_cold$i; done
  $A shell "pm path $pkg" | sed 's/package://' | while read p; do $A shell "stat -c '%s %n' $p"; done > "$OUT/${k}_apk.txt"
  $A shell "dumpsys package $pkg | grep -m1 versionName" > "$OUT/${k}_version.txt"
done
echo DONE
