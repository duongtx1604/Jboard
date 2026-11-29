# iOS Keyboard for Android (my fork)

[![Build](https://github.com/Coopsec161/ios-keyboard-android/actions/workflows/build-apk.yml/badge.svg)](https://github.com/Coopsec161/ios-keyboard-android/actions/workflows/build-apk.yml)
[![License: Apache 2.0](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)

Fork of [qxmcu's ios-keyboard-android](https://github.com/qxmcu/ios-keyboard-android), an iOS-style keyboard for Android. The original is a fun project — qxmcu built it with the help of Claude, and honestly that's half the charm. I liked it enough to make it my daily keyboard, and this fork is where my own additions live.

## What I changed

**Fixed the keyboard floating above the navigation bar.** On my Pixel 7 (GrapheneOS) there was a visible gap between the keyboard and the bottom of the screen, in every app. Looked broken, wasted space.

Turns out the geometry code in `updateBottomGap()` counted navigation bar insets twice. Two changes fix it:

1. Measure insets against the actual on-screen view instead of the window, so they can't be double-counted.
2. Make the IME window full screen height — the same trick established keyboards like HeliBoard use — so the keyboard sits flush at the bottom edge.

Tested on my Pixel 7 with gesture and 3-button navigation, flush everywhere. The fix is also proposed upstream in [PR #3](https://github.com/qxmcu/ios-keyboard-android/pull/3).

That's the fork so far. More to come as things annoy me.

## Screenshots

From my Pixel 7, light and dark. *(Placeholder slots — real shots coming.)*

| Light | Dark |
|---|---|
| ![Light](docs/screenshots/light.png) | ![Dark](docs/screenshots/dark.png) |

| Flush bottom edge (the fix) | Glide typing |
|---|---|
| ![Bottom edge](docs/screenshots/bottom-flush.png) | ![Glide](docs/screenshots/glide.png) |

## Install

Grab the APK from [Releases](https://github.com/Coopsec161/ios-keyboard-android/releases), or a fresh build artifact from the [Actions tab](https://github.com/Coopsec161/ios-keyboard-android/actions) — CI builds one on every push. Install it, then enable the keyboard under **Settings → System → Languages & input → On-screen keyboard** and set it as your input method.

## Privacy

Fully offline: no network access, no keystroke logging, no telemetry. Learned words and clipboard history stay in the app's private storage on the device.

## Credits

Both sides of this fork are honest AI-assisted projects, so credit where it's due:

- **[qxmcu](https://github.com/qxmcu)** — the original keyboard, built with Claude's help. Check it out, it's a cool project.
- **[Vibe](https://vibe.mistral.ai)** (Mistral AI) — did the work on this fork: found the inset bug, wrote the fix, and wrote this README too. With me testing and pointing it at problems, which is how the original got built as well, so it's only fair.
- **HeliBoard** — the full-height window approach the fix borrows came from keyboards like it.

## License

Apache 2.0, same as upstream. See [LICENSE](LICENSE).
