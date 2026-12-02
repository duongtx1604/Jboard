<p align="center">
  <img src="docs/logo.png" width="112" alt="iOS Keyboard logo">
</p>

<h1 align="center">iOS Keyboard for Android</h1>

<p align="center">
  <a href="https://github.com/qxmcu/ios-keyboard-android/actions/workflows/build-apk.yml"><img src="https://github.com/qxmcu/ios-keyboard-android/actions/workflows/build-apk.yml/badge.svg" alt="Build"></a>
  <a href="https://github.com/qxmcu/ios-keyboard-android/releases"><img src="https://img.shields.io/github/v/release/qxmcu/ios-keyboard-android" alt="Release"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache%202.0-blue.svg" alt="License"></a>
</p>

<p align="center">
  <img src="docs/banner.png" alt="iOS Keyboard for Android: the iOS keyboard, now on Android. Liquid Glass, the space-bar trackpad, real autocorrect and glide typing. Free and open source, no root, Android 8+.">
</p>

An Android keyboard that looks and behaves like the iOS 26 keyboard: Liquid Glass, the new key shapes, the accent bar, the space-bar trackpad, iOS dictation commands and the rest. Works on phones, foldables and tablets (Android 8+). No root, no account, no tracking.

It's a one-person fan project. A lot of it works well, some of it is still rough. The [honest list of what's still weak](#whats-still-rough) is further down, so you know what you're getting.

## What's new in 1.5.8

- **Updates install in place from now on** (one last reinstall from 1.5.7; the app backs up your settings first), with a **small update card** that downloads and installs by itself.
- **Clipboard fixed**: no more keyboard flashing away after holding a clip, huge copies paste whole, and the bar stops offering a paste you've already used.
- **Calmer typing feel**: a smoother letter preview, softer keys and vibration, and a new **Classic Android** animation (just the key lighting up).
- **Autocorrect fixes vowel slips** ("hoopens" → happens) and **learns the fixes you make** yourself.

## What's new in 1.5.7

- **Typing feels better**: fast taps type the key you hit, wider keys, the space bar wins over period/comma, editing a word shows its suggestions, typos aren't learned so easily, and vibration works on more phones.
- **Pick your sound** (iOS, Soft, Typewriter, Mechanical, Bubble), **vibration pattern** (iOS Tick, Crisp, Soft, Strong, Double Tap) and **typing animation** (iOS, Bounce, Glow).
- **Blue Accents**: classic iOS blue in the keyboard instead of graphite, if you prefer it.
- **Comma key** next to the space bar, and German gets its own ü, ö and ä keys.
- The keyboard starts in your phone's language (AZERTY on a French phone).
- Wider, easier-to-drag floating keyboard; real full width on foldables and tablets; Space Below the Keys works on every phone.

Full list in the [release notes](docs/RELEASE_NOTES.md).

## Features

### Typing, the iOS way
| Light | Dark | Accent bar | Numbers & symbols |
| --- | --- | --- | --- |
| ![](docs/screenshots/01_keyboard_light.png) | ![](docs/screenshots/04_keyboard_dark.png) | ![](docs/screenshots/03_accents.png) | ![](docs/screenshots/13_numbers.png) |

Hold a letter for its accents, double-tap shift for caps lock, and the predictions bar works like iOS: what you typed on the left, the best guess in the middle.

### Moving the cursor and editing
| Space-bar trackpad | Magnifier | Swipe ⌫ to delete words |
| --- | --- | --- |
| ![](docs/screenshots/05_trackpad.png) | ![](docs/screenshots/26_cursor_loupe.png) | ![](docs/screenshots/48_swipe_delete.png) |

Hold the space bar and drag to move the cursor, with a magnifier over the text. Hold delete and slide left to select whole words, let go to delete them.

### Autocorrect, predictions and multilingual typing
| Mix languages in one message |
| --- |
| ![](docs/screenshots/49_multilingual.png) |

Add a second keyboard and write in both without switching: once a sentence is in Spanish, "amgo" becomes *amigo*. Everything runs on your phone.

### Keyboards for 21 languages
| Keyboards | Turkish |
| --- | --- |
| ![](docs/screenshots/50_languages.png) | ![](docs/screenshots/30_turkish.png) |

English, French AZERTY, German, Spanish, Italian, Portuguese, Dutch, Polish, Swedish, Norwegian, Danish, Turkish, Indonesian, Russian, Ukrainian, Arabic, Hindi, Thai, Korean, Japanese and Chinese, each laid out like on iOS.

### The app speaks your language
| App Language | The keyboard follows it |
| --- | --- |
| ![](docs/screenshots/40_app_language.png) | ![](docs/screenshots/41_follows_language.png) |

### Dictation
| Mic on | Words appear as you speak | Pick the engine |
| --- | --- | --- |
| ![](docs/screenshots/06_dictation.png) | ![](docs/screenshots/29_live_dictation.png) | ![](docs/screenshots/51_dictation_engine.png) |

Offline with Vosk (private, no internet) or Google's speech service. iOS voice commands like "new line" and "caps on" work too.

### Emoji
| Emoji keyboard | Frequently Used | Emoji key next to 123 |
| --- | --- | --- |
| ![](docs/screenshots/07_emoji.png) | ![](docs/screenshots/32_emoji_frequently_used.png) | ![](docs/screenshots/31_emoji_in_row.png) |

Every Unicode 16 emoji in Apple's style, with search and skin tones.

### Clipboard
| History | Dark | Empty |
| --- | --- | --- |
| ![](docs/screenshots/08_clipboard.png) | ![](docs/screenshots/24_clipboard_dark.png) | ![](docs/screenshots/27_clipboard_empty_light.png) |

Something you just copied shows up in the prediction bar, ready to paste, for 2 minutes. Once you've pasted it, the bar stops offering it. Long copies (up to 100,000 characters) paste whole. Hold a clip to pin, copy or delete it.

### Translate while you type
| On-device translation |
| --- |
| ![](docs/screenshots/28_translate.png) |

34 languages with Google ML Kit, offline after a one-time download. Your text never leaves the phone.

### Writing Tools
| Set up | Tools | Result | Your own AI service |
| --- | --- | --- | --- |
| ![](docs/screenshots/20_writing_tools_setup.png) | ![](docs/screenshots/21_writing_tools.png) | ![](docs/screenshots/22_writing_tools_result.png) | ![](docs/screenshots/46_ai_service.png) |

Proofread, Rewrite, Friendly, Professional, Concise, Summary, Key Points, List and Table. It works with Gemini, OpenAI, Groq, OpenRouter, Mistral, or Ollama / LM Studio on your computer, and you pick the model from the ones your key can use.

### Layouts for every hand and screen
| One-handed | Floating | Smaller keyboard | No space below |
| --- | --- | --- | --- |
| ![](docs/screenshots/14_one_handed.png) | ![](docs/screenshots/42_floating.png) | ![](docs/screenshots/47_small_keyboard.png) | ![](docs/screenshots/45_space_below_none.png) |

| Split on foldables | Tablets |
| --- | --- |
| ![](docs/screenshots/16_foldable_split.png) | ![](docs/screenshots/17_tablet.png) |

### Make it yours
| Ocean theme | Sunset, dark | Tinted keys | Solid background |
| --- | --- | --- | --- |
| ![](docs/screenshots/10_theme_ocean.png) | ![](docs/screenshots/11_theme_sunset_dark.png) | ![](docs/screenshots/12_custom_keys.png) | ![](docs/screenshots/15_solid_background.png) |

| Remapped keys | Your own symbols row | Key editor |
| --- | --- | --- |
| ![](docs/screenshots/43_remapped_keys.png) | ![](docs/screenshots/44_your_symbols.png) | ![](docs/screenshots/52_key_editor.png) |

Tint any key, give it a picture, change what it types, add your own long-press characters, or put a row of your favourite symbols and emoji on the #+= page.

### Sound, vibration and typing animation
| Pick your sound, vibration and animation | Bounce animation | Blue accents |
| --- | --- | --- |
| ![](docs/screenshots/57_sound_haptics.png) | ![](docs/screenshots/55_bounce.png) | ![](docs/screenshots/54_blue_accents.png) |

Sounds: iOS, Soft, Typewriter, Mechanical, Bubble. Vibration: iOS Tick, Crisp, Soft, Strong, Double Tap. Typing animation: iOS (the letter preview), Bounce, Glow, or Classic Android (the key you touch just lights up). All in Settings › Key Sounds & Haptics.

### Comma key and German umlauts
| Comma and period next to space | German with ü, ö, ä |
| --- | --- |
| ![](docs/screenshots/53_comma_key.png) | ![](docs/screenshots/56_german.png) |

### Settings and the keyboard menu
| Settings | Keyboard menu |
| --- | --- |
| ![](docs/screenshots/18_settings.png) | ![](docs/screenshots/09_globe_menu.png) |

## Install

1. Download the APK from [Releases](https://github.com/qxmcu/ios-keyboard-android/releases) and install it (about 47 MB): `…-arm64.apk` for almost every phone, `…-armv7.apk` for older 32-bit phones (the in-app updater picks the right one by itself).
2. Open **iOS Keyboard** and follow the two Setup steps at the top: **Open Settings** to turn the keyboard on, then **Choose** to make it your keyboard. There's a box right under them to try it out.

### Updating

Settings › Software Update checks GitHub. When there's a new version, a small card shows the version, the download size and what's new. Tap **Update** and it downloads and installs. The first time, Android asks you to allow "Install unknown apps" for iOS Keyboard; the card takes you there, and the update carries on by itself when you come back.

**Coming from 1.5.7 or older:** from 1.5.8 on, every release is signed with the same permanent key, so updates install in place. Older versions were signed differently, and Android won't install over a different key (no app can get around that), so you need to reinstall once. The updater handles it: it backs up everything (settings, themes, key images, shortcuts, pinned clips, learned words and fixes) to `Downloads/iOSKeyboard-backup.json`, saves the new APK next to it and asks Android to remove the old copy. Install the saved APK, then tap **Settings › Restore Backup…**. You can also back up and restore by hand from the same section.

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
| Teach it a typo | If autocorrect misses a word, fix it yourself (tap the right word in the bar, or delete and retype). Next time it fixes that typo for you |
| Delete whole words | Hold delete and slide left to select words, let go to delete (turn on in Settings › Typing & Autocorrect › Swipe Left on ⌫ to Delete Words) |
| Type a number without switching | Turn on **Settings › Languages & Layouts › Long-Press for Numbers**, then hold a key on the top row |
| Korean, Japanese, Chinese | Korean jamo join into syllables as you type; Japanese Romaji becomes kana, Chinese Pinyin becomes characters, and the bar offers the words (tap one) |
| Caps lock | Double-tap shift |
| Paste from history | Tap the clipboard icon in the prediction bar; hold a clip to pin, copy or delete it |
| Search emoji | Tap **Search Emoji** and type |
| Skin tones | Hold an emoji. Tap a tone to type it |
| Send an emoji as an iOS sticker | Hold an emoji › **Insert as iOS Sticker** (to send a skin tone as a sticker, hold that tone first, then tap the button) |
| Translate | Hold the globe or emoji key › **Translate**, type, tap the arrow to insert (on-device, turn on in Settings › Translate) |
| Writing Tools | Tap the Siri button: Proofread, Rewrite, Friendly / Professional / Concise, Summary, Key Points, List, Table, or describe your own change. Uses the AI service you pick (a free Gemini key, OpenAI, Groq, OpenRouter, Mistral, or Ollama / LM Studio on your computer), or basic on-device tools without one |
| Float the keyboard | Hold 🌐 or 😀 › **Floating Keyboard**, then drag the handle. Same menu › **Dock Keyboard** to put it back |
| Change the app's language | Settings › **App Language** (the very first row) |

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

- **Liquid Glass** — transparency, tint colour and strength, and blur behind the keyboard (Android 12+, when your phone allows it). Switch it off for a solid keyboard.
- **Themes** — Ocean, Sunset, Forest, Lavender, Rose, Mint, Graphite, Midnight, or pick your own key and background tints.
- **Customize Individual Keys** — tap any key on the live preview and give it a tint, a label colour or a picture (PNG works best). Each one can get the glass sheen.
- **Size & Position** — height, width, left/centre/right position, bottom offset, Space Below the Keys, floating keyboard and its width, one-handed side, split on wide screens.
- **Remap Keys** — make any letter key type a different letter, symbol or emoji (its own letter moves to long-press), add your own long-press characters to a key, and add a row of your own symbols to the #+= page.
- **Keys Below the Keyboard** — switch off to put 🌐 and 🎤 in the bottom row next to 123, like iOS without the bar underneath.
- **Typing** — auto-correction, auto-capitalization, predictions, glide typing (trail on or off), long-press delay, double-space period, number row, text replacements, and Reset Keyboard Dictionary to forget everything it learned.

## Predictions and autocorrect

Everything here runs on your phone. Nothing you type is sent anywhere.

**Autocorrect** looks at the word you typed, where your finger actually landed on each key, and the words before it, then picks the most likely word you meant. It only ever corrects to real words, leaves slang and abbreviations alone (ok, tbh, ngl, rizz, lowkey…), splits words you ran together ("ofthe" → "of the"), and fixes a few common slips from context ("your welcome" → "you're welcome", "could of" → "could have"). Names and brands get their capitals (iPhone, TikTok, New York) and "i" becomes "I". Press delete right after a correction to undo it, and it won't change that word again. It also catches wrong vowels ("hoopens" → "happens") and learns from you: when it misses a typo and you fix it yourself, it remembers and fixes that typo next time. Reset Keyboard Dictionary forgets those too.

**Predictions** come from about 2 million everyday sentences plus what you type yourself, so they slowly get more like you. Offensive words are filtered out of suggestions.

**Glide typing** matches the shape of your swipe against about 90,000 words, and words you use often become swipeable too.

**Languages**: English has the most work in it (165,000 words). French and Spanish have 100,000 each, and German, Russian, Italian, Portuguese, Dutch, Polish, Swedish, Norwegian, Danish, Turkish, Indonesian and Ukrainian have their own word lists. If you add more than one keyboard, you can mix languages in one message without switching, and once a sentence is clearly in one of your other languages, typos in it are fixed in that language.

The same dictionary can underline typos in other apps if you pick *iOS Keyboard* as Android's spell checker. Where the word lists come from is in [Credits](#credits) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

**Honest note:** the autocorrect and predictive text engine is still young and not as accurate as the real iOS keyboard. I've tried my best with it, and it will keep getting better in future updates. If it gets something wrong in a way that annoys you, please [open an issue](https://github.com/qxmcu/ios-keyboard-android/issues/new/choose) with what you typed and what you got. Those reports are what make it better.

## What's still rough

Things I know about and haven't fixed yet. If you hit something that isn't here, please report it.

- **Autocorrect and predictions** are decent for everyday English but not iOS level. Long or unusual words, names and mixed-language messages are where it slips most. It learns your words after you've typed them a few times. A badly mashed word (like "nosjjssjtsj" for "nothing") can't be guessed the first time; it's fixed from the second time on, once you've corrected it.
- **Other languages get less.** Only English has next-word predictions before you start typing. Arabic, Hindi, Thai, Korean, Japanese and Chinese have no autocorrect at all yet, just the layout.
- **Japanese is basic.** Romaji turns into hiragana and the bar offers kanji, but it's a dictionary lookup, not a real Japanese input engine. It doesn't understand grammar, doesn't learn, and converts word by word. Some less common Romaji spellings don't convert. Long sentences need you to pick words piece by piece.
- **Chinese is basic too.** Pinyin without tones, matched against a word list. Common words work, sentence-level guessing like on iOS doesn't, and rarer words may be missing.
- **Blur depends on your phone.** Android only lets apps blur what's behind them on Android 12+, and only when the phone allows it. Power Saving, "Reduce transparency/blur" in Accessibility, or the phone maker can switch it off. When that happens the glass stays frosted instead. Settings › Appearance tells you which it is.
- **Spell check in other apps** has to be switched on by you (Android Settings › Spell checker › iOS Keyboard), and covers English, Spanish, French, German, Italian, Portuguese and Dutch.
- **Writing Tools** without an AI service only does simple on-device fixes. The good stuff needs a key (Gemini's is free) or your own server.
- **App translations** are mine, not a native speaker's, so some may read a bit stiff. Corrections are very welcome.
- **No custom layouts yet.** You can remap single keys, add long-press characters and a row of symbols, but not design a whole keyboard or symbol page from scratch.
- **The floating keyboard has no blur.** Android blurs a full-width window, not a small floating one, so it's frosted glass instead.
- **Multilingual typing** needs a few words before it knows the sentence's language, and Arabic, Hindi, Thai, Korean, Japanese and Chinese can't be mixed into a Latin sentence (they have their own keyboards).
- **Dictation accuracy** depends on the offline voice model. The small models get names and fast speech wrong more often. The high-accuracy English model is better but bigger.
- **Moving from 1.5.7 or older to 1.5.8** needs one last reinstall because of the new permanent signing key. The updater backs everything up first (see [Updating](#updating)). After that, updates install in place.
- **The APK is big (about 47 MB).** Almost half of it is the iOS emoji font, and the rest is mostly offline translation, offline dictation and the dictionaries. A future version will download those only when you turn them on.
- A few people have reported **lag or heat** on some phones. I couldn't reproduce it yet. If it happens to you, tell me the phone, the app, and whether turning off Blur helps.


## Privacy

Typing, learned words and clipboard history stay on the phone. There is no analytics. The only things that ever touch the network are opt-in: Writing Tools (Google Gemini with your key), the Google speech engine, the one-time downloads of offline voice models and Translate language packs, and the update check. Translation itself runs on the phone. Each can be turned off in Settings, and offline dictation keeps your voice on the phone.

## Battery

The keyboard does nothing while you're not touching it: no animations, no background work. The emoji, clipboard and Writing Tools pages only load the first time you open them, only the language you're typing in is kept in memory, the mic stops as soon as the keyboard closes, and update checks only run on Wi-Fi when the battery isn't low. Blur does cost a little extra; turn it off under Liquid Glass if you want the most battery.

## Reporting bugs and helping out

Found a bug or have an idea? [Open an issue](https://github.com/qxmcu/ios-keyboard-android/issues/new/choose). There are short templates for bugs, autocorrect mistakes and feature ideas. Want to send code? Read [CONTRIBUTING.md](CONTRIBUTING.md) first, it's short.

## Building

JDK 17+ and the Android SDK (platform 35):

```bash
./gradlew assembleDebug          # app/build/outputs/apk/debug/
./gradlew testDebugUnitTest      # unit + UI tests, also re-renders docs/screenshots
```

The screenshots in this README are drawn by the tests from the real keyboard, so they always match what the app actually looks like.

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
- **Testers**: big thanks to the people who tested 1.5.5 before release. A lot of the fixes in this version come straight from their reports.

## Disclaimer

This is an independent, unofficial fan project. It is **not affiliated with, endorsed or sponsored by Apple Inc.** Apple, iOS, iPhone, Siri, Apple Intelligence and Liquid Glass are trademarks of Apple Inc., used here only to describe the look the keyboard is styled after. All code, icons and the round Writing Tools glyph are original work, not Apple assets. Full text, including how rights holders can reach us: [DISCLAIMER.md](DISCLAIMER.md).

Apache 2.0 — see [LICENSE](LICENSE).
