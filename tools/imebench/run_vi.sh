#!/usr/bin/env bash
# Vietnamese Telex comparison (each keyboard must already be in its Vietnamese mode).
set -uo pipefail
cd "$(dirname "$0")"
A=~/bin/s20-adb; OUT=results/${1:-vi1}; mkdir -p "$OUT"; R=results/r2
F=/sdcard/Android/data/com.jboard.imebench/files
declare -A IME=( [jboard]=com.jboard.keyboard/.service.JboardInputMethodService
                 [gboard]=com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME
                 [samsung]=com.samsung.android.honeyboard/.service.HoneyBoardService )
for k in jboard gboard samsung; do
  $A shell "ime set ${IME[$k]}" >/dev/null; sleep 2
  $A push $R/${k}_calib.json $F/keymap.json >/dev/null
  for sg in 0 0.2; do
    $A shell "input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard" >/dev/null 2>&1; sleep 1
    $A shell "am instrument -w -e phase type -e set vi -e sigma $sg -e tag ${k}_vi_$sg com.jboard.imebench/.Bench" | grep -o 'result=.*'
    $A shell "cat $F/${k}_vi_$sg.json" > "$OUT/${k}_vi_$sg.json"
  done
done
echo DONE
