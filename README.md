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

It's a one-person fan project. A lot of it works well, some of it is still rough. The [honest list of what's still weak](#whats-still-rough) is further down, so you know what you're getting.

## What's new in 1.5.5

The big one. In short:

- **A new look for the app**: graphite and Liquid Glass instead of iOS blue. Frosted cards, glass buttons, iOS-style sliders. The keyboard's action key, Translate and Writing Tools follow it.
- **Blur, fixed and explained.** 1.5.4 could switch blur off for good on a lot of phones, so Glass on and off looked the same. That's fixed, and the glass never turns into plain see-through any more when the phone isn't blurring. Settings now shows whether blur is actually working on your phone, and why not if it isn't.
- **Every emoji.** All 3,781 emoji in Unicode 16.0, every flag included, with all the skin tones (and mixed tones for couples) on long-press. Before, the keyboard only listed about 300, with a handful of flags.
- **Frequently Used emoji** now actually show up, and the emoji page opens on them like on iOS.
- **Autocorrect and predictions, a big step up** (still not iOS level, see below). Corrections before punctuation ("helo," → "Hello,"), from context ("your welcome" → "you're welcome", "could of" → "could have"), names and brands get their capitals (iPhone, TikTok, New York). Typos aren't learned as words any more.
- **Korean, Japanese and Chinese input.** Korean builds syllables as you type, Japanese Romaji turns into kana with kanji suggestions, Chinese Pinyin offers characters.
- **Language keyboards fixed.** Arabic, Thai, Hindi, Korean, Russian and Ukrainian were missing letters. A test now checks every keyboard has its full alphabet. Arabic's bottom letter row has bigger keys.
- **Translate while you type**, on the phone (Google ML Kit, offline after a one-time download per language).
- **Live dictation**: words show up while you speak, and you can keep typing. "Delete word" works mid-sentence now.
- **More ways to set it up**: globe and mic in the bottom row, swipe left on delete to remove whole words, swipe the space bar to move the cursor, long-press for numbers, emoji key next to 123.
- **Spell check in other apps** (red underlines), using the keyboard's dictionary.
- **Glide typing doesn't fire by accident** when you type fast with two thumbs.
- **Half the download size**: about 47 MB instead of 95 MB, with one APK per phone type.

The full list is in [the release notes](docs/RELEASE_NOTES.md).

| Light | Dark | Accents | Emoji |
| --- | --- | --- | --- |
| ![](docs/screenshots/01_keyboard_light.png) | ![](docs/screenshots/04_keyboard_dark.png) | ![](docs/screenshots/03_accents.png) | ![](docs/screenshots/07_emoji.png) |

| Writing Tools | Clipboard | Keyboard menu | Your own keys |
| --- | --- | --- | --- |
| ![](docs/screenshots/21_writing_tools.png) | ![](docs/screenshots/08_clipboard.png) | ![](docs/screenshots/09_globe_menu.png) | ![](docs/screenshots/12_custom_keys.png) |

| Translate | Live dictation | More languages | Emoji key in the keyboard |
| --- | --- | --- | --- |
| ![](docs/screenshots/28_translate.png) | ![](docs/screenshots/29_live_dictation.png) | ![](docs/screenshots/30_turkish.png) | ![](docs/screenshots/31_emoji_in_row.png) |

Split keyboard on a foldable:

![](docs/screenshots/16_foldable_split.png)

## Install

1. Download the APK from [Releases](https://github.com/qxmcu/ios-keyboard-android/releases) and install it: `…-arm64.apk` for almost every phone, `…-armv7.apk` for older 32-bit phones (the in-app updater picks the right one by itself).
2. Open **iOS Keyboard**, tap **Enable Keyboard**, then **Switch Active Keyboard**.

### Updating

Settings › Software Update checks GitHub and installs new versions. If a release is signed with a different key than the copy you have (Android refuses to install over that, no app can get around it), the updater backs up everything — settings, themes, key images, shortcuts, pinned clips, learned words — to `Downloads/iOSKeyboard-backup.json`, saves the new APK next to it and asks Android to remove the old copy. Install the saved APK, then tap **Settings › Restore Backup…**. You can also back up and restore by hand from the same section.

## Using it

| To… | Do this |
| --- | --- |
| Type an accent | Hold the letter, slide left/right along the accent bar, let go |
| Move the cursor | Hold the space bar until the keys go blank, then drag (up/down moves lines); a magnifier shows the text around the cursor |
| Switch keyboards | Tap the globe (shows up once you add a second keyboard in Settings › Keyboards) |
| Open the keyboard menu | Hold the globe or emoji key: settings, keyboards, emoji, clipboard, one-handed modes |
| Re-centre a one-handed keyboard | Tap the empty side with the arrow |
| Split the keyboard | On a foldable or tablet, tap **⋯** under the keys, then **Split** |
| Undo an autocorrection | Press delete right after it |
| Delete whole words | Hold delete and slide left to select words, let go to delete (turn on in Settings › Typing & Autocorrect › Swipe Left on ⌫ to Delete Words) |
| Type a number without switching | Turn on **Settings › Languages & Layouts › Long-Press for Numbers**, then hold a key on the top row |
| Korean, Japanese, Chinese | Korean jamo join into syllables as you type; Japanese Romaji becomes kana, Chinese Pinyin becomes characters, and the bar offers the words (tap one) |
| Caps lock | Double-tap shift |
| Paste from history | Tap the clipboard icon in the prediction bar; hold a clip to pin, copy or delete it |
| Search emoji | Tap **Search Emoji** and type |
| Skin tones | Hold an emoji. Tap a tone to type it |
| Send an emoji as an iOS sticker | Hold an emoji › **Insert as iOS Sticker** (to send a skin tone as a sticker, hold that tone first, then tap the button) |
| Translate | Hold the globe or emoji key › **Translate**, type, tap the arrow to insert (on-device, turn on in Settings › Translate) |
| Writing Tools | Tap the Siri button: Proofread, Rewrite, Friendly / Professional / Concise, Summary, Key Points, List, Table, or describe your own change. Uses your free Gemini key, or basic on-device tools without one |

### Dictation

Dictation runs on [Vosk](https://alphacephei.com/vosk), open-source speech recognition that works offline. Download the voice model once in **Settings › Dictation**: about 40 MB per language, plus an optional 128 MB high-accuracy English model. Phones with Google's speech service can use that instead (Engine: Automatic / Offline / Google).

Tap the mic; it turns into a dark circle while listening. Words appear in the text field as you speak, and you can keep typing or move the cursor while dictating. Stop by tapping it again, saying “stop dictation”, or staying quiet for 30 seconds.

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
- **Keys Below the Keyboard** — switch off to put 🌐 and 🎤 in the bottom row next to 123, like iOS without the bar underneath.
- **Typing** — auto-correction, auto-capitalization, predictions, glide typing, double-space period, number row, text replacements.

## Predictions and autocorrect

Autocorrect finds candidates with [SymSpell](https://github.com/wolfgarbe/SymSpell) (MIT) and picks between them with a typing-error model: how likely the word is after the words before it, and how likely your taps (where your finger actually landed) produced what you typed. It only ever corrects *to* real words, splits run-together words ("ofthe" → "of the"), never changes a real word, and backspace right after a fix undoes it. It also fixes slips from context (“your welcome” → “you're welcome”, “could of” → “could have”), capitalises names and brands (iPhone, TikTok, New York) and turns “i” into “I”. The same dictionary checks spelling in other apps if you pick *iOS Keyboard* as Android's spell checker. The English dictionary has 165k words: the AOSP keyboard word list (Apache 2.0) ranked with Google Books Ngram frequencies, plus modern and Gen Z words (ok, tbh, ngl, rizz, lowkey, delulu …) so they aren't "corrected". French and Spanish have 100k words each; German, Russian, Italian, Portuguese, Dutch, Polish, Swedish, Norwegian, Danish, Turkish, Indonesian and Ukrainian have their own lists, and with several keyboards added you can mix languages without switching (multilingual typing). Predictions look at up to the last three words and come from 2 million everyday sentences ([Tatoeba](https://tatoeba.org), CC BY 2.0 FR) mixed with book data, plus the phrases you type (learned on the phone); nothing offensive is ever suggested. Glide typing matches your swipe against 90k real words (the AOSP list plus slang, without the abbreviations and scan noise in book counts) by path location, shape and how closely it passes each letter, then uses the previous word to break ties; words you type become swipeable too. Everything runs on the phone in about a millisecond per key. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for licences.

**Honest note:** the autocorrect and predictive text engine is still young and not as accurate as the real iOS keyboard. I've tried my best with it, and it will keep getting better in future updates. If it gets something wrong in a way that annoys you, please [open an issue](https://github.com/qxmcu/ios-keyboard-android/issues/new/choose) with what you typed and what you got. Those reports are what make it better.

## What's still rough

Things I know about and haven't fixed yet. If you hit something that isn't here, please report it.

- **Autocorrect and predictions** are decent for everyday English but not iOS level. Long or unusual words, names and mixed-language messages are where it slips most. It learns your words after you've typed them a few times.
- **Other languages get less.** Only English has next-word predictions before you start typing. Arabic, Hindi, Thai, Korean, Japanese and Chinese have no autocorrect at all yet, just the layout.
- **Japanese is basic.** Romaji turns into hiragana and the bar offers kanji, but it's a dictionary lookup, not a real Japanese input engine. It doesn't understand grammar, doesn't learn, and converts word by word. Some less common Romaji spellings don't convert. Long sentences need you to pick words piece by piece.
- **Chinese is basic too.** Pinyin without tones, matched against a word list. Common words work, sentence-level guessing like on iOS doesn't, and rarer words may be missing.
- **Blur depends on your phone.** Android only lets apps blur what's behind them on Android 12+, and only when the phone allows it. Power Saving, "Reduce transparency/blur" in Accessibility, or the phone maker can switch it off. When that happens the glass stays frosted instead. Settings › Appearance tells you which it is.
- **Spell check in other apps** has to be switched on by you (Android Settings › Spell checker › iOS Keyboard), and covers English, Spanish, French, German, Italian, Portuguese and Dutch.
- **Writing Tools** without a Gemini key only does simple on-device fixes. The good stuff needs a (free) key.
- **Dictation accuracy** depends on the offline voice model. The small models get names and fast speech wrong more often. The high-accuracy English model is better but bigger.
- **Updating from older versions** can ask you to reinstall if the release was signed differently. The updater backs everything up first (see [Updating](#updating)).
- A few people have reported **lag or heat** on some phones. I couldn't reproduce it yet. If it happens to you, tell me the phone, the app, and whether turning off Blur helps.


## Privacy

Typing, learned words and clipboard history stay on the phone. There is no analytics. The only things that ever touch the network are opt-in: Writing Tools (Google Gemini with your key), the Google speech engine, the one-time downloads of offline voice models and Translate language packs, and the update check. Translation itself runs on the phone. Each can be turned off in Settings, and offline dictation keeps your voice on the phone.

## Battery

The keyboard draws straight to a canvas and never animates while idle. The emoji, clipboard and Writing Tools pages aren't built until you first open them (the emoji font is 22 MB, and it is memory-mapped rather than loaded into RAM). Only the active language's dictionary stays in memory, key images and shaders are cached, the mic stops as soon as the keyboard hides, and update checks run only on Wi-Fi when the battery isn't low. Release builds are shrunk with R8. Window blur costs a little GPU; turn it off under Liquid Glass if you want to squeeze out more.

## Reporting bugs and helping out

Found a bug or have an idea? [Open an issue](https://github.com/qxmcu/ios-keyboard-android/issues/new/choose). There are short templates for bugs, autocorrect mistakes and feature ideas. Want to send code? Read [CONTRIBUTING.md](CONTRIBUTING.md) first, it's short.

## Building

JDK 17+ and the Android SDK (platform 35):

```bash
./gradlew assembleDebug          # app/build/outputs/apk/debug/
./gradlew testDebugUnitTest      # unit + UI tests, also re-renders docs/screenshots
```

The screenshots above are rendered by the tests from the real keyboard views (Robolectric with native graphics), so they always match the code.

## Credits

- Designed and architected by [qxmcu](https://github.com/qxmcu); Claude used to accelerate boilerplate and Robolectric screenshot tests.
- [SymSpell](https://github.com/wolfgarbe/SymSpell) by Wolf Garbe powers autocorrect (MIT).
- [Vosk](https://alphacephei.com/vosk) by Alpha Cephei powers offline dictation (Apache 2.0).
- The AOSP English word list (Apache 2.0) via [HeliBoard's dictionaries](https://codeberg.org/Helium314/aosp-dictionaries).
- [Tatoeba](https://tatoeba.org) sentences (CC BY 2.0 FR) for next-word predictions.
- [FrequencyWords](https://github.com/hermitdave/FrequencyWords) by Hermit Dave (CC BY-SA 4.0) for the new languages' dictionaries.
- [Google ML Kit](https://developers.google.com/ml-kit/language/translation) on-device translation.
- The emoji list comes from Unicode's [emoji-test.txt](https://unicode.org/Public/emoji/16.0/emoji-test.txt) (Unicode License).
- [JMdict](https://www.edrdg.org/jmdict/j_jmdict.html) (CC BY-SA 4.0) and [CC-CEDICT](https://cc-cedict.org) (CC BY-SA 4.0) for Japanese and Chinese word suggestions.
- [Coopsec161](https://github.com/Coopsec161) — the flush bottom-edge fix, German keyboard, auto-capitalization and the iOS-style settings dialogs come from [their fork](https://github.com/Coopsec161/ios-keyboard-android). Thanks!
- **Testers**: big thanks to TESTERS_PLACEHOLDER for testing 1.5.5 before release. A lot of the fixes in this version come from their reports.

## Disclaimer

This is an independent, unofficial fan project. It is **not affiliated with, endorsed or sponsored by Apple Inc.** Apple, iOS, iPhone, Siri, Apple Intelligence and Liquid Glass are trademarks of Apple Inc., used here only to describe the look the keyboard is styled after. All code, icons and the round Writing Tools glyph are original work, not Apple assets. Full text, including how rights holders can reach us: [DISCLAIMER.md](DISCLAIMER.md).

Apache 2.0 — see [LICENSE](LICENSE).
