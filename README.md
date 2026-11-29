# iOS Keyboard for Android — my fork

[![Fork of qxmcu/ios-keyboard-android](https://img.shields.io/badge/Fork%20of-qxmcu%2Fios--keyboard--android-8A2BE2.svg)](https://github.com/qxmcu/ios-keyboard-android)
[![Build & Package APK](https://github.com/Coopsec161/ios-keyboard-android/actions/workflows/build-apk.yml/badge.svg)](https://github.com/Coopsec161/ios-keyboard-android/actions/workflows/build-apk.yml)
[![License: Apache 2.0](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)
[![Android: 8.0 – 15+](https://img.shields.io/badge/Platform-Android%208.0%20(API%2026)%20–%2015%2B-brightgreen.svg)](https://developer.android.com)
[![Privacy: 100% Offline](https://img.shields.io/badge/Privacy-100%25%20Offline%20%26%20Zero--Telemetry-success.svg)](#-privacy-guarantee)

This is my fork of [qxmcu's ios-keyboard-android](https://github.com/qxmcu/ios-keyboard-android), a pixel-perfect open-source clone of the modern iOS keyboard for Android. I use it daily as my only keyboard, and this fork is where I keep the fixes and tweaks I need — starting with one that bugged me enough to dig into Android's inset system myself.

Upstream did the heavy lifting: the whole keyboard, its Canvas rendering engine, haptics, sound, glide typing and autocorrect are qxmcu's work. What you'll find here on top of it is below.

---

## 🔧 What this fork adds

### Fixed: keyboard floating above the navigation bar
The one thing that kept me from using upstream full-time: on devices like my Pixel 7 (GrapheneOS), the keyboard sat with a visible gap above the bottom edge — it looked broken and wasted screen space in every app.

The root cause was the geometry code in `updateBottomGap()` double-counting navigation bar insets when measuring window-relative geometry. The fix:

1. **On-screen geometry measurement** — insets are measured against the actual view, so navigation insets are never counted twice.
2. **Full-height IME window** — the keyboard window is expanded to full screen height, the same battle-tested approach used by keyboards like HeliBoard, so the keyboard docks flush against the bottom edge.

Verified on my Pixel 7 / GrapheneOS with both gesture navigation and 3-button navigation, across every app I tested. The fix is proposed upstream in [PR #3](https://github.com/qxmcu/ios-keyboard-android/pull/3) — I keep this fork current with it either way.

### Day-to-day usage notes
- Tested where it matters to me: GrapheneOS, gesture nav, dark and light themes.
- CI here builds an APK from every push, so I can always grab a fresh build straight from the [Actions tab](https://github.com/Coopsec161/ios-keyboard-android/actions) — no Android Studio needed on the phone-testing days.

---

## 📸 Screenshots

Real shots from my Pixel 7, light and dark. *(Slots ready — screenshots land here soon.)*

| Light theme | Dark theme |
|---|---|
| ![Light theme](docs/screenshots/light.png) | ![Dark theme](docs/screenshots/dark.png) |

| Flush bottom edge (this fork) | Gesture typing trail |
|---|---|
| ![Bottom edge](docs/screenshots/bottom-flush.png) | ![Glide typing](docs/screenshots/glide.png) |

---

## ⚡ What the keyboard does (inherited from upstream)

| Feature | Details |
|---|---|
| **Liquid Glass blur** | iOS 27 Clear/Tinted Glass with hardware-accelerated `FLAG_BLUR_BEHIND` on Android 12+. |
| **Authentic iOS pebble geometry** | 8.5dp key radii, glass rim highlights, 42dp floating bottom bar. |
| **iOS 27 Light & Dark themes** | Frosted-canvas light and charcoal dark palettes with auto night sync. |
| **Apple emoji** | Bundled AppleColorEmoji font (Unicode 17.0), rootless on all devices. |
| **Apple Intelligence writing tools** | Offline proofread, rewrite, summarize, Genmoji. |
| **Voice dictation & Siri waveform** | Voice commands ("delete last word", "new paragraph") with animated Siri wave. |
| **Autocorrect** | N-gram model, adjacent-key penalty, contraction fixer, backspace undo. |
| **Keystroke audio & haptics** | Low-latency `SoundPool` clicks and per-keystroke `VibrationEffect` micro-impulses. |
| **Glide typing** | Bezier trail with path-based word scoring. |
| **Clipboard history** | SQLite drawer with pinning and suggestion chips. |
| **iOS Settings clone** | Full customization in a Jetpack Compose iOS Settings UI. |

---

## 🚀 Install & activate

1. Grab the latest APK from the [Releases](https://github.com/Coopsec161/ios-keyboard-android/releases) of this fork (or an artifact from [Actions](https://github.com/Coopsec161/ios-keyboard-android/actions)).
2. Install it on your device (allow unknown sources when prompted).
3. Open **iOS Keyboard**, then enable it under **Manage on-screen keyboards** and set it as your default input method.

Or, via system settings: **Settings → System → Languages & input → On-screen keyboard** (Samsung: **General management → Keyboard list and default**, Xiaomi: **Additional settings → Languages & input → Current keyboard**).

---

## 🛠️ Building from source

```bash
git clone https://github.com/Coopsec161/ios-keyboard-android.git
cd ios-keyboard-android
./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Prerequisites: JDK 17, Android SDK (platform android-35, build-tools 35.0.0). Release builds: `./gradlew assembleRelease`. See the [docs/](docs/) folder for architecture, theme, and gesture-typing deep dives.

---

## 🔒 Privacy guarantee

> Keyboards read everything you type. This one keeps it on your device.

- **100% offline by default** — keyboard, autocorrect, gestures and emoji all work with zero network access.
- **Zero keystroke logging** — nothing is stored remotely or transmitted.
- **No telemetry** — no trackers, no Firebase, no ad SDKs.
- **Sandboxed storage** — learned words and clipboard history stay in private app storage.

---

## 🙏 Credits

- **[qxmcu](https://github.com/qxmcu)** — everything upstream. This fork would not exist without his keyboard, and his same-day response to the first fix attempt earned a lot of respect.
- **HeliBoard** — the full-height IME window approach that the bottom-gap fix builds on.
- The insets fix and this README rework were done with help from [Vibe](https://vibe.mistral.ai), Mistral's coding agent.

## 📄 License

Apache License 2.0 — see [LICENSE](LICENSE), same as upstream.
