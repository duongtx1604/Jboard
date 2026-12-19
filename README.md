# Jboard — Jboard-Style Android Keyboard with Rust Core (EN / VI / KO)

[![Release](https://img.shields.io/github/v/release/duongtx1604/Jboard?sort=semver)](https://github.com/duongtx1604/Jboard/releases)
[![License: Apache-2.0](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](LICENSE)

**Jboard** (`com.jboard.keyboard`) is a custom, **100% offline** Android Input Method Editor (IME) combining an iOS Classic **Direct Canvas UI** (`<8.3ms` @ 120Hz) with a low-allocation **Rust native core** (`libjboard_core.so`, `arm64-v8a`) tailored for **English, Vietnamese (Telex), and Korean (2-beolsik)**.

> Forked from [`qxmcu/ios-keyboard-android`](https://github.com/qxmcu/ios-keyboard-android) (Apache-2.0) and powered by [`bamboo-vi/bamboo-core`](https://github.com/bamboo-vi/bamboo-core) (MIT) for Vietnamese Telex and [`BurntSushi/fst`](https://github.com/BurntSushi/fst) for memory-mapped dictionaries.

---

## Download & Install

1. Download the latest **`Jboard-*-arm64.apk`** from [**GitHub Releases**](https://github.com/duongtx1604/Jboard/releases).
2. Install the APK on Android 8.0+ (`minSdk 26`, `arm64-v8a`).
3. Open **Jboard Settings** $\rightarrow$ enable **Jboard** in Android Keyboard settings $\rightarrow$ select **Jboard** as your active keyboard.
4. *(Optional)* Grant Microphone permission (`RECORD_AUDIO`) if you want Voice-to-Text.

---

## Key Features

### 1. Authentic Jboard Look, Feel & Audio
- **iOS 17–18 Classic by default** (automatic Light/Dark following system theme) + optional **Frosted Glass** in Settings.
- **Direct Canvas rendering** (`JboardKeyboardView`): tactile keycaps, bottom shadow, instant key magnifier popup, 3-column Jboard prediction bar, and Spacebar cursor trackpad.
- **Keystroke audio & micro-click haptics**: 3 distinct `SoundPool` PCM acoustic profiles (standard key, delete, space/return) and crisp `VibrationEffect` pulses.
- **Bundled Color Emoji font**: included directly inside the APK for 100% offline emoji rendering with zero downloads required.
- **Gesture Navigation safe bottom bar**: reserves bottom gesture/corner button insets so Globe and Mic never overlap Android's hide-keyboard or IME switcher buttons.

### 2. Three Languages Built Right In (EN / VI / KO)
Switch seamlessly via the **Globe** key (`English` $\leftrightarrow$ `Tiếng Việt` $\leftrightarrow$ `한국어`):
- **Vietnamese Telex (`bamboo-core` v0.6.1 in Rust):**
  - Full Telex including **`w` $\rightarrow$ `ư`**, **`W` $\rightarrow$ `Ư`**, **`ww` $\rightarrow$ `w`**, `aw` $\rightarrow$ `ă`, `ow` $\rightarrow$ `ơ`, `dd` $\rightarrow$ `đ`.
  - Accurate `gi`/`qu` (`giá`/`gì`, `quà`/`quý`) and `uô`/`ươ` (`được`, `hươu`, `lưu`, `người`, `tiếng`) handling.
  - Default **modern iOS tone placement** (`hoà`, `thuỷ`) with a Settings toggle for classic placement (`hòa`, `thủy`).
  - Smart English passthrough (`yes`, `word`, `browser`, `server`, `focus`, `wifi` stay intact), free tone placement, and inline word repair on Backspace (`rebuild_from_text`).
  - Vietnamese prediction strip (`vi.fst` + Personal Dictionary) without forcing auto-correct on Space.
- **Korean 2-beolsik (두벌식 in Rust):**
  - Zero-alloc FSM supporting full **Dokkaebibul** (`시라`, `달가`, `안자`), 7 compound vowels, 11 double batchim, jamo-level Backspace (`닭` $\rightarrow$ `달` $\rightarrow$ `다` $\rightarrow$ `ㄷ`), 1-shot Shift tense consonants, and multi-syllable word buffering for Text Replacement.
- **English (US):**
  - Offline Noisy Channel autocorrect, weighted Damerau-Levenshtein, `en.fst` suggestions, and 1-tap Backspace undo.

### 3. Precision Typing Algorithms (Rust Native Core)
- **Asymmetric 2D Gaussian Spatial Model** + **Adaptive Touch Offset (EMA)**: learns your personal thumb offset locally (clamped to $\pm 15\%$, resettable in Settings).
- **Dynamic Hit-Target Resizing**: Bayesian posterior border nudging based on next-character FST probability.
- **Memory-Mapped FST Lexicons (`mmap`):** `en.fst`, `vi.fst`, and `ko.fst` loaded zero-copy (`<2 MB` RAM, zero GC pressure).
- **Gesture/Glide Typing:** disabled by default for crisp tap accuracy (can be enabled anytime in Settings).

### 4. Text Replacement, Personal Dictionary & Gboard-Grade Tools
- **Text Replacement across EN / VI / KO:**
  - Dual `(raw, composed)` lookup so shortcuts containing `w` (e.g. `wfh` $\rightarrow$ `Work from home`) expand reliably even in Vietnamese Telex mode.
  - Default Jboard behavior: auto-expand on **Space or punctuation** with **1-tap Backspace Undo**, plus optional **Instant Expand** mode (global or per shortcut) and multi-line phrases.
  - **JSON Import/Export** via Android Storage Access Framework (SAF) for both Text Replacement and Personal Dictionary.
- **Enhanced Clipboard:** history, pinned items, 2-minute Quick Paste / OTP chip on the suggestion bar, and **Android 13+ `EXTRA_IS_SENSITIVE` protection** so passwords from password managers are never saved.
- **Voice-to-Text (`en-US` / `vi-VN` / `ko-KR`):** automatically follows your active keyboard language via Android's system `SpeechRecognizer`. Jboard itself has no `INTERNET` permission, but the **system** recognizer service decides whether audio is processed on-device or in the cloud (enable your phone's offline speech pack to keep dictation fully local).
- **Writing Tools (on-device, rule-based):** Proofread / Rewrite / Friendly / Professional / Concise / Summary / List / Table run entirely on the phone with deterministic rules and extractive summaries — no neural model, no API keys, no network.

---

## 100% Offline Privacy Guarantee

Jboard strips all network and package-installer permissions (including transitive permissions from libraries via `tools:node="remove"`):
- **Declared permissions:** `android.permission.VIBRATE` and `android.permission.RECORD_AUDIO` only.
- **Zero network access:** `INTERNET` and `ACCESS_NETWORK_STATE` are completely absent from the built APK (verifiable via `aapt2 dump permissions`).
- No telemetry, no cloud sync, no online AI/Translate features, no in-app updater: the app contains no networking code at all (guarded by `OfflineAuditRemediationTest` and the CI `aapt2` permission check).
- Backups are plain JSON you export yourself via SAF; restore only applies known user settings (allowlist), and API keys left by older builds are wiped on upgrade.

---

## Building from Source

### Prerequisites
- JDK 17, Android SDK 35 (`platforms;android-35`, `build-tools;35.0.0`), Android NDK 27+
- Rust (`rustup target add aarch64-linux-android`) + `cargo-ndk`

### Commands
```bash
# 1. Run Rust unit tests (Telex, Hangul, Spatial, FST, Text Replacement)
cd rust/jboard-core && cargo test

# 2. Cross-compile ARM64 native library (release, ~830 KB)
# (libjboard_core.so is a build output, not committed; packaging fails fast if it is missing)
cargo ndk -t arm64-v8a -o ../../app/src/main/jniLibs build --release
cd ../..

# (optional) Rebuild FST dictionaries from corpora: corpus dir = --corpus-dir, $JBOARD_CORPUS_DIR or ./corpora
# cargo run --release --manifest-path rust/fst-builder/Cargo.toml -- --corpus-dir /path/to/corpora

# 3. Run Jboard Android unit/integration tests & build APK
./gradlew testDebugUnitTest \
  --tests "com.jboard.keyboard.JboardPrivacyDefaultsTest" \
  --tests "com.jboard.keyboard.core.JboardCoreContractTest" \
  --tests "com.jboard.keyboard.dictionary.JboardToolsTest" \
  --tests "com.jboard.keyboard.view.DynamicHitTargetViewTest" \
  --tests "com.jboard.keyboard.service.JboardImeIntegrationTest" \
  assembleDebug

# 4. Verify zero network permissions
aapt2 dump permissions app/build/outputs/apk/debug/app-debug.apk
```

---

## Architecture & Documentation

- Technical Design Blueprint: [`docs/JBOARD_DESIGN.md`](docs/JBOARD_DESIGN.md)
- Engineering Rules & Invariants: [`.agents/rules/jboard-android-rules.md`](.agents/rules/jboard-android-rules.md)

## License & Attribution

Licensed under the **Apache License 2.0** (see [`LICENSE`](LICENSE) and [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)).  
Based on [`qxmcu/ios-keyboard-android`](https://github.com/qxmcu/ios-keyboard-android) with Vietnamese Telex powered by [`bamboo-vi/bamboo-core`](https://github.com/bamboo-vi/bamboo-core) (MIT).
