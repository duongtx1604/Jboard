# imebench — on-device keyboard benchmark (Jboard vs Gboard vs Samsung Keyboard)

A tiny test app + `am instrument` runner that drives any IME on a real phone over ADB:

- **Touch injection** through `UiAutomation` (accessibility off, like a normal user) with exact
  timestamps, so touch → text-commit latency is measured on one clock inside the test app.
- **Auto-calibration** by probe taps (works for keyboards that expose no accessibility tree), then a
  26-letter verify pass.
- **Typing sets**: English sentences (clean and Gaussian-noisy touches), 58 common typos,
  20 rare-but-valid words, a ~240 WPM burst, Vietnamese Telex sentences.
- **InputConnection call counting** (`CountingEditText`): blocking IME→app reads per tap.
- **Keyboard show latency** (warm, and cold after `am force-stop`).
- Host side (`run_bench.sh`): CPU ticks, PSS, `dumpsys gfxinfo` jank; `framestats.py` per-stage
  frame breakdown; `tp_*.py` Perfetto (`trace.cfg`) main-thread analysis.

```bash
./build.sh                                   # raw SDK tools, no Gradle
~/bin/s20-adb install -r imebench.apk
./run_bench.sh r1 jboard gboard samsung      # each keyboard must be in English
./run_vi.sh vi1                              # each keyboard in its Vietnamese mode
python3 analyze.py results/r1
```

Notes: the runner switches the system keyboard with `ime set`; restore the user's keyboard and
keyboard languages afterwards. Results, the signing keystore and the APK are not committed.
