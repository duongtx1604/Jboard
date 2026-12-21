# imebench — on-device benchmark for Android keyboards

`imebench` measures any Android keyboard (IME) on a real phone over ADB and records **every
parameter of every phase**, so runs on different days, builds and keyboards can be compared
honestly. It drives Jboard, Gboard, Samsung Keyboard, SwiftKey, HeliBoard… — anything installed.

Three ways to use it: a **CLI**, an **MCP server** (any MCP-capable AI agent), and a **Python
API**. The HTML report is generated from the stored data, never written by hand.

---

## What is measured (per keyboard, per phase)

| Area | Metric | How |
|---|---|---|
| Latency | touch-up → text committed for letters and space (p50/p90/p99 + **all raw samples**), touch-down → commit | `UiAutomation` touch injection + a `TextWatcher` in the same process, one `System.nanoTime` clock |
| Accuracy | word / char accuracy (edit distance), clean and Gaussian-noisy touches (σ × key size, fixed seed), ~240 WPM burst, taps lost | 10 English sentences, 10 Vietnamese Telex sentences |
| Autocorrect | 58 common typos fixed; 20 rare-but-real words left alone | per-word results kept |
| IPC chattiness | every `InputConnection` call (reads are blocking round-trips for the keyboard's UI thread) | `CountingEditText` wraps the field's connection |
| Rendering | janky %, frame percentiles, slow-UI / deadline-missed counts; per-stage breakdown of slow frames (input, animation, layout, draw, sync, GPU, *busy before frame start*) | `dumpsys gfxinfo` + `framestats` |
| Resources | CPU seconds (process ticks), PSS/RSS before/after, threads | `/proc/<pid>/stat`, `dumpsys meminfo` |
| Show latency | keyboard visible after `showSoftInput`: warm ×15, cold ×3 (`am force-stop` first) | IME window insets |
| Accessibility | letter keys / nodes a screen reader (TalkBack) can see | accessibility tree of the IME window |
| Package | version, APK bytes, requested permissions (network!) | `dumpsys package` |
| **Conditions** | battery level & temperature, hottest thermal zone, CPU temperature, load average, free RAM, screen state — **before and after every phase** | `/proc`, `dumpsys battery`, `/sys/class/thermal` |
| Language guard | what the keyboard really types (`w`, `ten␣` → en / vi / ko) before language suites | `langprobe` phase |

Optional: a **Perfetto** trace of one typing phase with a main-thread analysis (time per touch
event, running vs sleeping, synchronous binder calls by destination). This is how the 2026-12 study
found that Jboard's key-click sound blocked its UI thread.

## Requirements

- Android phone with USB debugging (Android 11+; tested on Android 13, no root).
- Host: Python 3.9+, `adb`, Android SDK build-tools + `platforms;android-35` (to build the test APK), JDK 11+.
- Optional: `pip install perfetto` for trace analysis.

## Quick start (CLI)

```bash
cd tools/imebench
export JAVA_HOME=/path/to/jdk-17            # JDK 11+ (required for build / install_bench; set in MCP env too)
export ANDROID_HOME=~/Android/Sdk           # build-tools + platform 35
export IMEBENCH_ADB=adb                     # or a wrapper script; IMEBENCH_SERIAL=<serial> with several phones
python3 -m imebench build                   # android/imebench.apk (no Gradle)
python3 -m imebench install
python3 -m imebench device                  # model + live conditions
python3 -m imebench keyboards               # installed / enabled IMEs, versions, current default
python3 -m imebench langprobe gboard        # which language it types right now
python3 -m imebench run jboard gboard samsung --suites en,show,cold --label my-study
python3 -m imebench report                  # → benchmarks/index.html
python3 -m imebench trace jboard            # optional Perfetto + analysis
python3 -m imebench uninstall
```

Coexistence & speed notes:
- `Device.wake()` checks screen wakefulness first and skips the redundant `KEYCODE_WAKEUP` + 1 s sleep whenever the display is already awake.
- `Device.release_uiautomation()` automatically stops lingering warm ADB agent servers (e.g. `box-adb`'s `com.bizbox.boxagent.Server` / `com.pixel5remote.Server`) before running instrumentation, avoiding collisions over Android's single `UiAutomation` slot.

Suites: `en` (clean, noisy, autocorrect, preserve, burst) · `vi` (vi_clean, vi_noisy) · `show`
(warm ×15) · `cold` (cold ×3). Language suites are **skipped with a reason** when the keyboard types
another language (switch its language on the phone, or pass `--force-language`); the report also
refuses to compare accuracy across languages. The user's default keyboard is restored at the end of
every run, even after an error. A full `en,show,cold` run takes ~12 min per keyboard.

Keyboards: presets `jboard gboard samsung swiftkey heliboard futo openboard`, or any IME id
`package/.ServiceClass` (see `python3 -m imebench keyboards`).

## MCP server (for AI agents)

```json
{ "mcpServers": { "imebench": {
    "command": "python3", "args": ["-m", "imebench", "mcp"],
    "cwd": "<repo>/tools/imebench",
    "env": { "IMEBENCH_ADB": "adb", "ANDROID_HOME": "<sdk>" } } } }
```

Same as `mcp.example.json`. Dependency-free stdio JSON-RPC server. Tools:

| Tool | Purpose |
|---|---|
| `device_info` | model / Android / live conditions; confirms ADB works |
| `list_keyboards` | installed + enabled IMEs, versions, current default, presets |
| `install_bench` / `uninstall_bench` | put / remove the test app |
| `language_probe` | which language a keyboard types right now |
| `start_run` | start a benchmark in the background → `run_id` |
| `run_status` | progress, log tail, errors |
| `run_summary` | key metrics per keyboard as JSON |
| `build_report` | regenerate the HTML report |
| `set_keyboard` | make an IME the default (restore the user's keyboard) |

Typical agent flow: `device_info → install_bench → list_keyboards → language_probe (each) →
start_run → run_status (poll every ~60 s) → run_summary → build_report → uninstall_bench`.

## Python API

```python
from imebench.device import Device
from imebench.runner import Run
from imebench import report
d = Device(adb="adb")
man = Run(d, "benchmarks/runs", "nightly").run(["jboard", "gboard"], ["en", "show"])
report.build("benchmarks", "benchmarks/index.html")
```

## Data layout

```
benchmarks/<session>/session.json            # optional: title, findings/method/caveats HTML, comparisons, extras
benchmarks/<session>/<run>/manifest.json     # device, keyboards (version, APK, permissions, a11y, language), suites, log, status
benchmarks/<session>/<run>/<keyboard>/<phase>.json
    params, result (raw instrumentation output: latency samples, per-item results, InputConnection calls),
    deviceBefore/After, procBefore/After, cpuSeconds, pssDeltaKB, gfx, frames, wallSeconds
```

New CLI runs go to `benchmarks/runs/<timestamp>-<label>/` ("Ungrouped runs" in the report) until
you move them into a session folder with a `session.json`.

## Good practice

- Same phone, same keyboard languages, same settings (sound / vibration) for every keyboard.
- Keep the phone cool and on power; check `deviceBefore/After` — the report shows battery /
  thermal / load ranges per keyboard.
- Repeat runs; compare p90/p99, not only p50.
- Injected touches are not a human thumb: treat accuracy as relative between keyboards.

## Folder layout

`android/` test app (Activity + Instrumentation, raw-SDK `build.sh`) · `imebench/` Python package
(`device`, `runner`, `metrics`, `report`, `perfetto_trace`, `cli`, `mcp_server`).
