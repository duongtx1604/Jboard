---
name: imebench
description: >-
  Benchmark Android keyboards (Jboard, Gboard, Samsung Keyboard, any IME) on a real phone over ADB with
  tools/imebench: latency (touch→commit), typing accuracy (clean/noisy/burst, English + Vietnamese Telex),
  autocorrect, InputConnection IPC, jank/frames, CPU/RAM, show latency, accessibility, device conditions,
  optional Perfetto. Use for any keyboard performance / feature comparison or regression check, and to
  regenerate benchmarks/index.html.
---

# imebench — keyboard benchmark workflow

Full reference: `tools/imebench/README.md`. Results + report: `benchmarks/`.

## Rules
1. **Never leave the user's phone changed.** Runs restore the default keyboard automatically; if you
   switch a keyboard's *language* (🌐 key / settings) for a test, switch it back and say so. Uninstall
   the bench app at the end (`python3 -m imebench uninstall`).
2. **Language guard.** Run `langprobe` for every keyboard first. English suites need `en`, Vietnamese
   suites need `vi`. Never report accuracy measured in the wrong language (the runner skips it and the
   report shows n/a).
3. **Privacy.** Screenshots/logcat only of the bench app; never read notifications or messages.
4. **Heavy host work** (APK builds) follows the repo's resource rules (on T8: `t8-run`).
5. **Honesty.** Report device conditions (thermal/load) and repeat noisy metrics; injected touches are
   not human thumbs — compare keyboards relative to each other.

## Steps (CLI, from tools/imebench)
```bash
export JAVA_HOME=/path/to/jdk-17   # JDK 11+ required for build / install_bench
export ANDROID_HOME=/path/to/Sdk   # build-tools + platforms;android-35
export IMEBENCH_ADB=adb            # or the homelab wrapper; IMEBENCH_SERIAL for several phones
python3 -m imebench build && python3 -m imebench install
python3 -m imebench device
python3 -m imebench keyboards
python3 -m imebench langprobe jboard     # repeat per keyboard
python3 -m imebench run jboard gboard samsung --suites en,show,cold --label <study>
python3 -m imebench report               # benchmarks/index.html
python3 -m imebench uninstall
```
`Device.wake()` checks `is_awake()` first (skipping redundant 1 s sleeps when the screen is already on), and `Device.release_uiautomation()` automatically stops lingering warm ADB agent servers (such as `box-adb`'s `com.bizbox.boxagent.Server`) before instrumentation so Android's single `UiAutomation` slot does not conflict.
Vietnamese: put each keyboard in its Vietnamese mode, then `--suites vi`.
Deep dive into one keyboard's UI-thread stalls: `python3 -m imebench trace <keyboard>` (needs `pip install perfetto`).

## MCP alternative
`python3 -m imebench mcp` (config: `tools/imebench/mcp.example.json`; include `JAVA_HOME` in `env` for `install_bench`). Tools: device_info, list_keyboards,
install_bench, language_probe, start_run (background) → run_status → run_summary, build_report,
set_keyboard, uninstall_bench.

## Publishing results
Move a finished run from `benchmarks/runs/` into a dated session folder, add/extend its `session.json`
(summary, comparisons), regenerate the report, commit `benchmarks/` (never raw `*.pftrace`).
