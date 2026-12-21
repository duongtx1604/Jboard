# Testing Jboard

Jboard (v2.3.x, 100% offline) is verified across **four layers**: the native Rust core,
JVM/Robolectric suites, desktop reports & native screenshots, and real-device benchmarking /
visual checks over ADB.

---

## 1. Rust Native Core (`rust/jboard-core`)

Checks the zero-GC Telex DFA (`bamboo-core`), Hangul 2-beolsik FSM, FST lookups, spatial
autocorrect, and prediction/intelligence models on the host:

```bash
cd rust/jboard-core
cargo test
cargo test --test vi_ko_accuracy_benchmark
```

Integration & stress suites under `rust/jboard-core/tests/`:
- `vi_ko_accuracy_benchmark.rs` — Vietnamese Telex & Korean 2-beolsik accuracy
- `vi_telex_exhaustive_audit.rs` — exhaustive Telex tone placement & edge cases
- `spatial_autocorrect_stress_test.rs` — spatial distance & noisy touch recovery
- `real_world_corpus_audit.rs` — real-world typing corpus regression
- `intelligence_stress_test.rs` — prediction/ranking stress checks
- `lang_quality_v2_benchmark.rs` — multi-language quality benchmark

---

## 2. Android JVM / Robolectric Suites & Regression Guard

Run all 102 unit/integration/behavioral test files (`RealTapTypingTest`, `JboardImeIntegrationTest`,
Compose Settings, and Native Graphics rendering — no phone required):

```bash
./gradlew testDebugUnitTest
```

Run a single class or method:

```bash
./gradlew testDebugUnitTest --tests '*LayoutEditorTest*'
./gradlew testDebugUnitTest --tests '*CustomFontsTest.importChecksTheFile'
```

Run the fast regression guard (Rust core + key Android suites + **offline privacy manifest guard**
rejecting `INTERNET`, `ACCESS_NETWORK_STATE`, `REQUEST_INSTALL_PACKAGES`,
`UPDATE_PACKAGES_WITHOUT_USER_ACTION`, and `REQUEST_DELETE_PACKAGES`):

```bash
./scripts/run-regression-guard.sh
```

| Area | Representative Test Suites |
| --- | --- |
| Rust core contract & FFI | `JboardCoreContractTest`, `JboardCoreV2ContractTest`, `SpatialKeyDistanceTest`, `TrieFuzzySearchTest` |
| Offline privacy & backups | `JboardPrivacyDefaultsTest`, `PrivacyTest`, `OfflineAuditRemediationTest`, `FullBackupAndViKoEmojiTest`, `FullBackupFixesAndImagesTest`, `UserDictionaryBackupHelperTest` |
| Real-tap typing & IME service | `JboardImeIntegrationTest`, `RealTapTypingTest`, `EndToEndTypingTest`, `RealUseTest`, `KeyboardInteractionTest`, `CachingInputConnectionTest`, `TerminalFieldDirectComposeTest`, `ExtractedServicePartsTest` |
| Vietnamese Telex & Korean 2-beolsik | `JboardViKoPredictionTest`, `ShortcutPriorityTelexTest`, `ShortcutBoundaryGuardTest`, `KoreanTenseHoldPriorityTest`, `KoreanBackspaceReopenTest`, `KoreanSettingsPreferencesTest`, `CheonjiinAndNumpadTest` |
| Autocorrect, prediction & grammar | `AutocorrectAccuracyTest`, `AutocorrectUndoManagerTest`, `PredictionAccuracyTest`, `PredictionEngineTest`, `GrammarCheckerTest`, `ContextFixesTest`, `ContractionFixerTest`, `ReturnPredictionTest`, `RealWorldTypingCorpusTest`, `TypoCorrectionCorpusTest` |
| Options, settings & UX waves | `JboardOptionsMatrixTest`, `EveryToggleTest`, `ServiceSettingsTest`, `SettingsEveryControlTest`, `SettingsInterlockAndStudiosTest`, `JboardWave2Test`, `JboardUxWave4Test`, `JboardV110AuditTest`, `V230RegressionTest`, `AuditFixesImeTest`, `AuditFixesSettingsTest` |
| Clipboard, audio, dictation & tools | `LargeClipboardTest`, `ClipboardAndQuickPasteUiTest`, `RingerModeSoundTest`, `LiveDictationTest`, `DictationCommandProcessorTest`, `WritingToolsEngineTest`, `WritingToolsTaskTest`, `ToolsAndTranslateTest`, `TranslateDefaultsTest` |
| Layouts, gestures, emoji & themes | `LanguagesTest`, `AlphabetCoverageTest`, `CjkInputTest`, `CjkTypingTest`, `LayoutGeometryTest`, `LandscapeAndErgonomicsTest`, `LayoutEditorTest`, `GestureEditTest`, `GesturePathMatcherTest`, `GlideTypingTest`, `CursorLoupeTest`, `EmojiSearchTest`, `EmojiCompletenessTest`, `EmojiKeyToggleTest`, `ThemeEngineTest`, `TopBarFourSlotsTest`, `BottomBarSlotsTest`, `QuickMenuAndLayoutTest` |
| Settings UI, fonts, share & robustness | `PagesTest`, `SettingsGlassTest`, `DialogFitTest`, `AppLanguageTest`, `CustomFontsTest`, `ZFontAutomatorTest`, `ShareSetupTest`, `TinyApkTest`, `MonkeyTest` |

CI (`.github/workflows/build-apk.yml`) runs these checks and blocks builds on failure or forbidden permissions.

---

## 3. Desktop Reports & Native Screenshots

Report tests print metrics without failing the build:

```bash
# Per-language accuracy, next-word suggestions, keystrokes saved
./gradlew testDebugUnitTest --tests '*MultiLanguageReport*' -Dml.report=true
# English autocorrect, predictions, grammar, glide
./gradlew testDebugUnitTest --tests '*AutocorrectReport*' -Dac.report=true
./gradlew testDebugUnitTest --tests '*PredictionReport*' -Dpred.report=true
```

Latest multi-language summary: [`docs/multilanguage-benchmark.txt`](docs/multilanguage-benchmark.txt).

Screenshot tests render real keyboard views and Compose Settings with Robolectric native graphics
(`@GraphicsMode(NATIVE)`). Pass `-Dshowcase.dir=<dir>` to write PNGs:

```bash
./gradlew testDebugUnitTest --tests '*ScreenshotTest*' -Dshowcase.dir=/tmp/jboard-shots
./gradlew testDebugUnitTest --tests '*SettingsScreenshotTest*' -Dshowcase.dir=/tmp/jboard-shots
```

---

## 4. On-Device Benchmarking & Interactive Visual Testing

### 4a. `tools/imebench` — On-device IME benchmark (CLI, Python API, MCP)

Use [`tools/imebench`](tools/imebench/README.md) to compare Jboard, Gboard, Samsung Keyboard, or any
installed IME on a real Android 11+ device. It runs `UiAutomation` touch injection and a same-process
`TextWatcher` on one `System.nanoTime` clock with accessibility **disabled** (`FLAG_DONT_USE_ACCESSIBILITY`)
so keyboards behave as they do for normal users.

Prerequisites: `JAVA_HOME` (JDK 11+), `ANDROID_HOME` (with `build-tools` + `platforms;android-35`),
Python 3.9+, and `adb` (or a wrapper via `IMEBENCH_ADB`).

```bash
cd tools/imebench
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
export IMEBENCH_ADB=adb              # or your device wrapper; IMEBENCH_SERIAL if multiple phones
python3 -m imebench build && python3 -m imebench install
python3 -m imebench device
python3 -m imebench keyboards
python3 -m imebench langprobe jboard # verify typing language before every language suite!
python3 -m imebench run jboard gboard samsung --suites vi,show,cold --label study-vi
python3 -m imebench run jboard samsung --suites en --label study-en
python3 -m imebench report           # regenerates benchmarks/index.html
python3 -m imebench uninstall
```

See [`.agents/skills/imebench/SKILL.md`](.agents/skills/imebench/SKILL.md) and [`benchmarks/`](benchmarks/README.md).
- `wake()` skips redundant `KEYCODE_WAKEUP` + 1 s sleeps when the screen is already awake.
- `release_uiautomation()` automatically stops lingering warm ADB agent servers before instrumentation.
- Always run `langprobe` first: English suites require `en`, Vietnamese suites require `vi`.
- Optional UI-thread stall analysis: `python3 -m imebench trace jboard` (`pip install perfetto`).

### 4b. Warm-session ADB / MCP tools (e.g. `box-adb`) — Visual & E2E checks

Warm-session tools that keep an on-device daemon over ADB (such as `box-adb` + MCP) are ideal for
**interactive visual and E2E checks** that JVM tests cannot emulate: real Liquid Glass blur,
Compose Settings UI, `WindowInsets` animations, and typing inside third-party apps (e.g., Termux).

Important limitations for IME testing:
- **Do not use direct UTF-8 text injection** to test Jboard typing — it bypasses the IME entirely.
- **Do not rely on UI Tree / `uiautomator dump`** to tap keys on `JboardKeyboardView`: Jboard draws
  keys directly onto Canvas (currently `0/26` TalkBack nodes), and standard `uiautomator dump`
  excludes `TYPE_INPUT_METHOD` windows anyway. UI Tree works well for **Jboard Settings (Compose)**.
- **Never benchmark latency through USB round-trips**: use `tools/imebench` for sub-ms on-device timing.

### 4c. `UiAutomation` Coexistence & AMOLED Safety Rules

- **Single `UiAutomation` slot:** Android grants only **one** `UiAutomation` session at a time.
  If a warm ADB agent (such as `box-adb`'s `com.bizbox.boxagent.Server`) is running, raw
  `uiautomator dump` is killed with exit code `137`. Stop the agent before raw `uiautomator` or
  `imebench` runs (`imebench` calls `Device.release_uiautomation()` automatically).
- **AMOLED safety:** Never leave Developer Options › *Stay awake* enabled permanently on USB-powered
  AMOLED devices. Enable keep-awake only for the duration of an interactive test run and revert
  `stay_on_while_plugged_in` back to `0` immediately afterward.
- **Clean restoration:** Always restore each keyboard's original typing language, restore the user's
  default IME, and uninstall `com.jboard.imebench` when finished.

### 4d. Offline APK Permission Verification

Verify the built APK declares no network or install permissions:

```bash
"$ANDROID_HOME/build-tools/35.0.0/aapt2" dump permissions app/build/outputs/apk/debug/app-debug.apk
# Or on-device after install:
adb shell dumpsys package com.jboard.keyboard | grep -i permission
```

### 4e. Manual Real-Phone Checklist (v2.3.x Offline)

1. Install over the previous build (`adb install -r`): settings, themes, Clipboard history, and learned words stay intact.
2. Verify offline permissions: only `VIBRATE` and `RECORD_AUDIO` (no `INTERNET` / `ACCESS_NETWORK_STATE`).
3. Test English, Vietnamese Telex (`w -> ư`, `ww -> w`, tone placement toggle), and Korean 2-beolsik (hold `ㅂㅈㄷㄱㅅㅐㅔ` for tense consonants first, jamo-level Backspace).
4. Test Backspace reopening the previous word for Telex / Hangul editing, including inside Termux / direct-compose fields.
5. Check Text Replacement shortcuts containing `w` (e.g. `wfh`) in Vietnamese Telex mode and 1-tap Backspace Undo.
6. Check Clipboard unlimited length (large clip saved to file and pasted in pieces) and Android 13+ `EXTRA_IS_SENSITIVE` skipping.
7. Check key click sound & haptics follow Android Ringer Mode (Normal / Vibrate / Silent).
8. Check real Liquid Glass blur, key popups, spacebar trackpad cursor loupe, and `WindowInsets` animation smoothness.
9. Check Settings › Key Font (`.ttf` import/delete), Layout Editor (drag swap), and JSON Backup/Export/Restore (SAF).
