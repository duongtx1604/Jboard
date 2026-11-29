# iOS Keyboard for Android

[![Build](https://github.com/Coopsec161/ios-keyboard-android/actions/workflows/build-apk.yml/badge.svg)](https://github.com/Coopsec161/ios-keyboard-android/actions/workflows/build-apk.yml)
[![License: Apache 2.0](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](https://github.com/Coopsec161/ios-keyboard-android/blob/main/LICENSE)

An iOS-style keyboard for Android, forked from [qxmcu's ios-keyboard-android](https://github.com/qxmcu/ios-keyboard-android).

qxmcu built the original with Claude's help, and it's a really cool project. I liked it enough to make it my daily keyboard, and this fork is where my own improvements live.

## What's different in this fork

- **Fixed the keyboard floating above the navigation bar** (details below)
- **Auto-capitalization**
- **UI refinements**

### The bottom-gap fix

On my Pixel 7 (GrapheneOS), there was a visible gap between the keyboard and the bottom of the screen in every app. It looked off and wasted space, so I tracked it down.

The cause was in the geometry code in `updateBottomGap()`, which counted navigation bar insets twice. Two changes fix it:

1. Insets are now measured against the actual on-screen view instead of the window, so they can't be double-counted.
2. The IME window is now full screen height, the same approach used by established keyboards like HeliBoard, so the keyboard sits flush against the bottom edge.

I tested this on my Pixel 7 with both gesture and 3-button navigation, and the keyboard sits flush in both. The fix is also proposed upstream in [PR #3](https://github.com/qxmcu/ios-keyboard-android/pull/3).

This is just the start. I'll keep refining things here as I use the keyboard day to day.

## Screenshots

From my Pixel 7, in light and dark. More coming soon.

| Light | Dark |
| --- | --- |
| [![Light](https://github.com/Coopsec161/ios-keyboard-android/raw/main/docs/screenshots/light.png)](https://github.com/Coopsec161/ios-keyboard-android/blob/main/docs/screenshots/light.png) | [![Dark](https://github.com/Coopsec161/ios-keyboard-android/raw/main/docs/screenshots/dark.png)](https://github.com/Coopsec161/ios-keyboard-android/blob/main/docs/screenshots/dark.png) |

| Flush bottom edge (the fix) | Glide typing |
| --- | --- |
| [![Bottom edge](https://github.com/Coopsec161/ios-keyboard-android/raw/main/docs/screenshots/bottom-flush.png)](https://github.com/Coopsec161/ios-keyboard-android/blob/main/docs/screenshots/bottom-flush.png) | [![Glide](https://github.com/Coopsec161/ios-keyboard-android/raw/main/docs/screenshots/glide.png)](https://github.com/Coopsec161/ios-keyboard-android/blob/main/docs/screenshots/glide.png) |

## Install

1. Grab the APK from [Releases](https://github.com/Coopsec161/ios-keyboard-android/releases), or a fresh build from the [Actions tab](https://github.com/Coopsec161/ios-keyboard-android/actions). CI builds one on every push.
2. Install it.
3. Enable the keyboard under **Settings → System → Languages & input → On-screen keyboard**, then set it as your input method.

## Privacy

Your typing stays on your device. The keyboard is fully offline, with no network access, no keystroke logging, and no telemetry. Learned words and clipboard history live in the app's private storage and nowhere else.

## Credits

Both the original and this fork are openly AI-assisted projects, so here's who did what:

- **[qxmcu](https://github.com/qxmcu)** created the original keyboard, built with Claude's help. Go check it out!
- **Me ([@Coopsec161](https://github.com/Coopsec161))** fixed the keyboard floating above the navigation bar, added auto-capitalization, worked on the UI, tested everything on my own device, and maintain this fork.
- **[Vibe](https://vibe.mistral.ai)** (Mistral AI) was the AI assistant I worked with on this fork.
- **HeliBoard** is among the keyboards that use the full-height window approach this fix is based on.
- This README was first drafted with Vibe and later reworked with Claude's help.

## License

Apache 2.0, same as upstream. See [LICENSE](https://github.com/Coopsec161/ios-keyboard-android/blob/main/LICENSE).
