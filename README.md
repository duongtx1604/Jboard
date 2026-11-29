# iOS Keyboard for Android (my fork)

[![Build](https://github.com/Coopsec161/ios-keyboard-android/actions/workflows/build-apk.yml/badge.svg)](https://github.com/Coopsec161/ios-keyboard-android/actions/workflows/build-apk.yml)
[![License: Apache 2.0](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)

Fork of [qxmcu's ios-keyboard-android](https://github.com/qxmcu/ios-keyboard-android). If you're looking for the original project, go there — qxmcu wrote the whole keyboard: the Canvas renderer, haptics, sounds, glide typing, autocorrect, all of it. I didn't.

I just use the thing every day, and one bug drove me crazy enough to do something about it. This fork is where my changes live.

## What I changed

**The keyboard floated above the navigation bar.** On my Pixel 7 (GrapheneOS) there was a visible gap between the keyboard and the bottom of the screen in every app. Annoying, and it made a beautiful keyboard look broken.

I found the cause with a lot of help from AI (more on that below): the geometry code in `updateBottomGap()` counted navigation bar insets twice when it measured the keyboard's position relative to the window. Two changes fix it:

1. Measure insets against the actual on-screen view instead of the window, so they can't be double-counted.
2. Make the IME window full screen height, which is how established keyboards like HeliBoard solve the same problem. The keyboard then docks flush at the bottom edge.

I tested it on my Pixel 7 with gesture navigation and with 3-button navigation, in every app I regularly use, and it's now flush everywhere. Upstream gets the same fix in [PR #3](https://github.com/qxmcu/ios-keyboard-android/pull/3).

That's it so far. One bug, properly fixed, rather than a pile of half-tested tweaks.

## Screenshots

From my Pixel 7, light and dark. *(Placeholder slots — real shots coming.)*

| Light | Dark |
|---|---|
| ![Light](docs/screenshots/light.png) | ![Dark](docs/screenshots/dark.png) |

| Flush bottom edge (the fix) | Glide typing |
|---|---|
| ![Bottom edge](docs/screenshots/bottom-flush.png) | ![Glide](docs/screenshots/glide.png) |

## Install

Grab the APK from [Releases](https://github.com/Coopsec161/ios-keyboard-android/releases), or a build artifact from the [Actions tab](https://github.com/Coopsec161/ios-keyboard-android/actions) (CI builds one on every push). Install it, then enable the keyboard under **Settings → System → Languages & input → On-screen keyboard** and set it as your input method.

Build it yourself:

```bash
git clone https://github.com/Coopsec161/ios-keyboard-android.git
cd ios-keyboard-android
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Needs JDK 17 and Android SDK platform 35. Deeper docs (architecture, themes, gesture model) are in [docs/](docs/).

## Privacy

It's fully offline: no network access, no keystroke logging, no telemetry, no analytics SDKs. Learned words and clipboard history stay in the app's private storage on the device.

## Who did what

Being transparent about this, because honestly almost all of the work on this fork was done with AI:

- **qxmcu** — the entire keyboard, from scratch. Go star the original.
- **Mistral AI's Vibe agent** — everything on this fork: diagnosed the inset double-counting bug, wrote and iterated the fix, tested the workflow, and wrote this README (at my direction).
- **Me** — I found the bug annoying, I verified the fix on my device, and I decide what goes in.
- **HeliBoard** — the full-height window approach the fix borrows came from keyboards like it.

## License

Apache 2.0, same as upstream. See [LICENSE](LICENSE).
