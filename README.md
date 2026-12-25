<div align="center">

# Jboard

**The fast, private keyboard for English, Vietnamese and Korean.**
iOS-inspired look · Rust typing engine · 100% offline · no ads, no tracking

[![Latest release](https://img.shields.io/github/v/release/duongtx1604/Jboard?sort=semver&label=download)](https://github.com/duongtx1604/Jboard/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/duongtx1604/Jboard/total)](https://github.com/duongtx1604/Jboard/releases)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3ddc84)
![Offline](https://img.shields.io/badge/network-none-success)
[![License: Apache-2.0](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](LICENSE)

[**⬇ Download the APK**](https://github.com/duongtx1604/Jboard/releases/latest) · [Website](https://jboard.kapydo.me/) · [Benchmark report](benchmarks/README.md) · [Tiếng Việt](README.vi.md)

<img src="docs/images/jboard-hero.png" alt="Jboard typing English, Vietnamese Telex and Korean" width="100%">

</div>

---

## Why Jboard

- **Three languages, one keyboard.** English, **Vietnamese Telex** (and VNI) and **Korean 2-beolsik** (and Cheonjiin). Switch with the 🌐 key or a swipe on the space bar. Type English words in Vietnamese mode and they stay English (`yes`, `wifi`, `server`).
- **Measured, not claimed.** On a Galaxy S20+, against Gboard and Samsung Keyboard on the same phone ([full report](benchmarks/README.md)):

  | Vietnamese Telex | Jboard | Gboard | Samsung |
  |---|---|---|---|
  | Words right, clean typing | **100%** | 98.0% | 95.9% |
  | Words right, sloppy typing | **91.8%** | 83.7% | 79.6% |

  | English (Jboard 2.3.2 vs Samsung) | Jboard | Samsung |
  |---|---|---|
  | Typos fixed (58 common ones) | **55** | 49 |
  | Rare real words left alone (of 20) | **20** | 19 |
  | Words right, sloppy typing | **93.5%** | 92.5% |
  | Touch → letter on screen, p90 | **7.2 ms** | 14.5 ms |
  | RAM while typing | **~57 MB** | ~247 MB |
  | App size | **36 MB** | 87 MB |

- **Private by design.** No `INTERNET` permission at all, so your words never leave the phone. Passwords and private fields are never learned; password-manager clips are never saved.
- **Light and fast.** A Rust core (`libjboard_core.so`) with memory-mapped dictionaries uses ~57 MB of RAM while typing (Gboard ~150 MB, Samsung ~250 MB) and less CPU per key press than either (about ⅔ of Gboard's, ⅓ of Samsung's).

## Features

**Typing**
- Autocorrect that learns your fixes, with **1-tap Backspace undo**.
- Predictions, next-word suggestions and a personal dictionary.
- Vietnamese: full Telex (`w→ư`, `dd→đ`, `uo/ươ`, `gi/qu`), modern or classic tone placement, inline word repair with Backspace.
- Korean: dokkaebibul, compound vowels and batchim, jamo-level Backspace, **Hanja** suggestions, auto-spacing.
- Adaptive touch model that learns your thumb, optional glide typing, space-bar trackpad, swipe-to-delete words.

**Text tools**
- **Text Replacement** in every language (`wfh` → *Work from home*), instant or on space, multi-line, import/export.
- Clipboard history with pinned items and quick-paste.
- On-device **Writing Tools** (proofread, rewrite, summarize). They are rule-based and never use the cloud.
- Voice typing that follows the keyboard language (uses Android's speech service).

**Look & layout**
- iOS-style keys with sound and haptics.
- Light/dark, Frosted Glass, Material You, 44 colour sets (20 with a line drawing), background pictures, custom key fonts and per-key styles.
- A **4-corner Top Bar** you configure (mic, clipboard, tools, undo, incognito…).
- One-handed and floating modes, split keyboard, number row, layout editor (Colemak, Dvorak…).
- Share your whole setup as one link; full backup and restore to a file you keep.

## Install

1. Download **`Jboard-v*-arm64-release.apk`** from [Releases](https://github.com/duongtx1604/Jboard/releases/latest) (Android 8.0+, 64-bit ARM).
2. Open it to install, then open **Jboard** → turn it on → choose it as your keyboard.
3. Optional: allow the microphone for voice typing.

Updates install over the previous version and keep your settings and learned words.

## Privacy

| | |
|---|---|
| Permissions | `VIBRATE`, `RECORD_AUDIO` (voice typing only). **No network.** |
| What is learned | Words you type, on the phone only. Never in password or "no learning" fields; Incognito mode stops all learning. |
| Clipboard | Kept on the phone, auto-expires, skips items marked sensitive (Android 13+). |
| Backups | A JSON file *you* export; restore only accepts known settings. |

The app contains no networking code, and CI rejects any build that requests a network permission.

## For developers

- **Build:** JDK 17, Android SDK 35 + NDK 27, Rust with `aarch64-linux-android` and `cargo-ndk`.
  ```bash
  (cd rust/jboard-core && cargo test && cargo ndk -t arm64-v8a -o ../../app/src/main/jniLibs build --release)
  ./gradlew testDebugUnitTest assembleDebug
  ```
- **Benchmark any keyboard:** [`tools/imebench`](tools/imebench/README.md) measures latency, accuracy, autocorrect, frames, CPU/RAM and more on a real phone over ADB. Use it as a CLI, a Python API, or an **MCP server** for AI agents. Results are in [`benchmarks/`](benchmarks/README.md).
- **Docs:** [design](docs/JBOARD_DESIGN.md) · [engineering rules](.agents/rules/jboard-android-rules.md) · [agent guide](AGENTS.md) · [testing](TESTING.md) · [contributing](CONTRIBUTING.md) · [changelog](docs/RELEASE_NOTES.md)

## Made by

I'm [Duong Truong](https://github.com/duongtx1604). I type in Vietnamese, English and Korean, and Jboard is my keyboard for all three. My other projects:

- [Modern Ditto](https://ditto.kapydo.me/) ([source](https://github.com/duongtx1604/modern-ditto)): a clipboard manager for Windows. Its 10 line drawings are themes in Jboard too.
- [Kapydo](https://kapydo.me/): Korean listening and dictation practice.

## License


Apache License 2.0. See [LICENSE](LICENSE) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
Jboard is a fork of [`qxmcu/ios-keyboard-android`](https://github.com/qxmcu/ios-keyboard-android). Vietnamese Telex by [`bamboo-core`](https://github.com/bamboo-vi/bamboo-core) (MIT); dictionaries with [`fst`](https://github.com/BurntSushi/fst).
