# Disclaimer

**iOS Keyboard for Android is an independent, unofficial, non-commercial open-source project.
It is not made, endorsed, sponsored, approved or supported by Apple Inc., and has no
affiliation with Apple Inc. or any of its subsidiaries.**

## Trademarks
Apple, iPhone, iPad, iOS, Siri, Apple Intelligence, Liquid Glass, SF Pro and other Apple
product and service names are trademarks of Apple Inc., registered in the U.S. and other
countries. Android is a trademark of Google LLC. Gemini is a trademark of Google LLC.
All other trademarks belong to their respective owners.

These names appear in this project only to describe what the keyboard is compatible with
or resembles (nominative / descriptive use). No claim of ownership, partnership or
official status is made or implied.

## Design similarity
The keyboard is an original implementation written from scratch in Kotlin. It is styled
*after* the publicly visible look of the iOS keyboard — layout, key shapes, colours and
behaviour — so people who like that design can use it on Android. No Apple source code,
binaries, assets or design files were copied, decompiled or reverse-engineered.

- **Icons and symbols** (globe, mic, shift, return, the round "wave" Writing Tools button,
  the app icon, etc.) are original vector drawings made for this project. The Writing
  Tools button is a generic ring-and-wave glyph; it is **not** Apple's Siri logo and is
  not meant to be mistaken for it.
- **"Liquid Glass"** in this project describes a translucent visual style; it is not
  Apple's implementation or technology.
- **Writing Tools** here is a front-end for the user's own Google Gemini API key (or simple
  on-device text tools). It is not Apple Intelligence.
- **Fonts:** the keyboard uses the system font of your Android device.

## Emoji font
The emoji page can display a third-party "Apple Color Emoji"–style font bundled in
`app/src/main/assets/fonts/`. Apple's emoji artwork is copyrighted by Apple Inc. This
project does not grant any rights to it. If you are a rights holder and object to its
distribution, please open an issue (see below) and it will be removed promptly.

## Third-party code and data
Open-source components and data sets are used under their licences — see
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) (SymSpell, MIT; Google Books Ngram,
CC BY 3.0; SCOWL; and others). This project's own code is under the
[Apache License 2.0](LICENSE).

## No warranty
The software is provided "as is", without warranty of any kind, as described in the
Apache License 2.0. Use it at your own risk. The authors are not liable for any claim,
damage or loss arising from its use.

## Privacy
Typing data stays on the device. The optional online features (Writing Tools with your
own Gemini key, Inline Translation, update checks) only send data when you turn them on
and use them.

## Rights holders — contact
If you believe anything in this repository infringes your rights, please
[open an issue](https://github.com/qxmcu/ios-keyboard-android/issues) or contact the
maintainer through GitHub **before** filing a takedown. Good-faith requests will be
answered quickly, and the material in question will be changed or removed.
