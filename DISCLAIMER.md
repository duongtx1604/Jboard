# Disclaimer

**Jboard is an independent, unofficial, non-commercial, 100% offline open-source Android
keyboard project (forked from `qxmcu/ios-keyboard-android`). It is not made, endorsed,
sponsored, approved or supported by Apple Inc., and has no affiliation with Apple Inc. or
any of its subsidiaries.**

## Trademarks
Apple, iPhone, iPad, iOS, Liquid Glass, SF Pro and other Apple product and service names
are trademarks of Apple Inc., registered in the U.S. and other countries. Android is a
trademark of Google LLC. All other trademarks belong to their respective owners.

These names appear in this project only to describe what the keyboard is compatible with
or resembles (nominative / descriptive use). No claim of ownership, partnership or
official status is made or implied.

## Design similarity
Jboard is an independent implementation written in Kotlin and Rust. It is styled *after*
the publicly visible look of the iOS keyboard — layout, key shapes, colours and behaviour
— so people who like that design can use it on Android. No Apple source code, binaries,
assets or design files were copied, decompiled or reverse-engineered.

- **Icons and symbols** (globe, mic, shift, return, the app icon, etc.) are original
  vector drawings made for this project.
- **"Liquid Glass" / "Frosted Glass"** in this project describes a translucent visual
  style; it is not Apple's implementation or technology.
- **Fonts:** the keyboard uses the system font of your Android device.

## Emoji font
The emoji page can display a third-party "Apple Color Emoji"–style font (`AppleColorEmoji.ttf`)
bundled in `app/src/main/assets/fonts/`. Apple's emoji artwork is copyrighted by Apple Inc.
This project does not grant any rights to it. If you are a rights holder and object to its
distribution, please open an issue (see below) and it will be removed promptly.

## Third-party code and data
Open-source components and data sets are used under their licences — see
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) (`bamboo-core`, MIT; `fst`,
Unlicense/MIT; SymSpell, MIT; Google Books Ngram, CC BY 3.0; SCOWL; and others). This
project's own code is under the [Apache License 2.0](LICENSE).

## No warranty
The software is provided "as is", without warranty of any kind, as described in the
Apache License 2.0. Use it at your own risk. The authors are not liable for any claim,
damage or loss arising from its use.

## Privacy (100% Offline)
Jboard is strictly offline and does not include online features, analytics, telemetry,
cloud sync, Gemini/AI Writing Tools, ML Kit/online translation, or in-app update
downloads. It declares only `android.permission.VIBRATE` and
`android.permission.RECORD_AUDIO` (explicitly removing `INTERNET` and
`ACCESS_NETWORK_STATE`). Typing data stays on your device. Optional voice dictation
delegates to Android's system `SpeechRecognizer`.

## Rights holders — contact
If you believe anything in this repository infringes your rights, please
[open an issue](https://github.com/duongtx1604/Jboard/issues) or contact the maintainer
through GitHub **before** filing a takedown. Good-faith requests will be answered quickly,
and the material in question will be changed or removed.
