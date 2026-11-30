<p align="center">
  <img src="docs/logo.png" width="112" alt="iOS Keyboard logo">
</p>

<h1 align="center">iOS Keyboard for Android</h1>

<p align="center">
  <a href="https://github.com/qxmcu/ios-keyboard-android/actions/workflows/build-apk.yml"><img src="https://github.com/qxmcu/ios-keyboard-android/actions/workflows/build-apk.yml/badge.svg" alt="Build"></a>
  <a href="https://github.com/qxmcu/ios-keyboard-android/releases"><img src="https://img.shields.io/github/v/release/qxmcu/ios-keyboard-android" alt="Release"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache%202.0-blue.svg" alt="License"></a>
</p>

An Android keyboard that looks and behaves like the iOS 26 keyboard: Liquid Glass, the new key shapes, the accent bar, the space-bar trackpad, iOS dictation commands and the rest. Works on phones, foldables and tablets (Android 8+). No root, no account, no tracking.

| Light | Dark | Accents | Emoji |
| --- | --- | --- | --- |
| ![](docs/screenshots/01_keyboard_light.png) | ![](docs/screenshots/04_keyboard_dark.png) | ![](docs/screenshots/03_accents.png) | ![](docs/screenshots/07_emoji.png) |

| Keyboard menu | Clipboard | Themes | Your own keys |
| --- | --- | --- | --- |
| ![](docs/screenshots/09_globe_menu.png) | ![](docs/screenshots/08_clipboard.png) | ![](docs/screenshots/10_theme_ocean.png) | ![](docs/screenshots/12_custom_keys.png) |

Split keyboard on a foldable:

![](docs/screenshots/16_foldable_split.png)

## Install

1. Download the APK from [Releases](https://github.com/qxmcu/ios-keyboard-android/releases) and install it.
2. Open **iOS Keyboard**, tap **Enable Keyboard**, then **Switch Active Keyboard**.

If Android says the package conflicts with an existing one, uninstall the old version first (older builds were signed with a different key).

## Using it

| To… | Do this |
| --- | --- |
| Type an accent | Hold the letter, slide left/right along the accent bar, let go |
| Move the cursor | Hold the space bar until the keys go blank, then drag (up/down moves lines) |
| Switch keyboards | Tap the globe (shows up once you add a second keyboard in Settings › Keyboards) |
| Open the keyboard menu | Hold the globe or emoji key: settings, keyboards, emoji, clipboard, one-handed modes |
| Re-centre a one-handed keyboard | Tap the empty side with the arrow |
| Split the keyboard | On a foldable or tablet, tap **⋯** under the keys, then **Split** |
| Undo an autocorrection | Press delete right after it |
| Caps lock | Double-tap shift |
| Paste from history | Tap the clipboard icon in the prediction bar |
| Search emoji | Tap **Search Emoji** and type |
| Writing Tools | Tap the Siri button (needs your own free Gemini API key) |

### Dictation

Tap the mic; it turns into a dark circle while listening. Stop by tapping it again, saying “stop dictation”, or staying quiet for 30 seconds.

| Say | Get |
| --- | --- |
| period, comma, exclamation point, question mark | `.` `,` `!` `?` |
| colon, semicolon, dollar sign, hashtag | `:` `;` `$` `#` |
| open parenthesis / close parenthesis | `(` `)` |
| quote … end quote | `"…"` |
| new line / new paragraph | line break / blank line |
| cap | Capitalizes the next word |
| caps on … caps off | Capitalizes Each Word |
| all caps / all caps on … all caps off | NEXT WORD / EVERYTHING IN BETWEEN |
| no caps on … no caps off | all lowercase |
| no space / no space on … no space off | joinsthewords |
| delete word, select all, clear all | edits the field |

Turn the mic off entirely with Settings › Dictation › Enable Dictation.

## Customizing

Everything below is optional — out of the box the keyboard looks like stock iOS.

- **Liquid Glass** — transparency, tint colour and strength, and background blur (Android 12+). Switch it off for a solid keyboard.
- **Themes** — Ocean, Sunset, Forest, Lavender, Rose, Mint, Graphite, Midnight, or pick your own key and background tints.
- **Customize Individual Keys** — tap any key on the live preview and give it a tint, a label colour or a picture (PNG works best). Each one can get the glass sheen.
- **Size & Position** — height, width, left/centre/right position, bottom offset, one-handed side, split on wide screens.
- **Typing** — auto-correction, auto-capitalization, predictions, glide typing, double-space period, number row, text replacements.

## Privacy

Typing, learned words and clipboard history stay on the phone. There is no analytics. The only things that ever touch the network are opt-in: Writing Tools (Google Gemini with your key), Inline Translation (MyMemory) and the update check — each can be turned off in Settings.

## Battery

The keyboard draws straight to a canvas and never animates while idle. Key images and shaders are cached, the mic stops as soon as the keyboard hides, and update checks run only on Wi-Fi and when the battery isn't low. Window blur costs a little GPU; turn it off under Liquid Glass if you want to squeeze out more.

## Building

JDK 17+ and the Android SDK (platform 35):

```bash
./gradlew assembleDebug          # app/build/outputs/apk/debug/
./gradlew testDebugUnitTest      # unit + UI tests, also re-renders docs/screenshots
```

The screenshots above are rendered by the tests from the real keyboard views (Robolectric with native graphics), so they always match the code.

## Credits

- Made by [qxmcu](https://github.com/qxmcu), with a lot of help from Claude.
- [Coopsec161](https://github.com/Coopsec161) — the flush bottom-edge fix, German keyboard, auto-capitalization and the iOS-style settings dialogs come from [their fork](https://github.com/Coopsec161/ios-keyboard-android). Thanks!

Apache 2.0 — see [LICENSE](LICENSE). Not affiliated with Apple.
