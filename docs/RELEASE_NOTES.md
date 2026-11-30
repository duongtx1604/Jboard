## What's new in 1.4.0

A ground-up refresh of the keyboard to match the iOS 26 / 27 design, plus a lot of fixes for features that didn't work before.

### Look
- **Liquid Glass keyboard.** See-through, blurred panel (Android 12+ window blur) with a light rim, like iOS 26. Transparency, tint colour, tint strength and blur are adjustable, and it can be switched back to a solid background.
- All keys are white pebbles now, function keys included; lowercase labels until you press shift; filled shift arrow, caps-lock bar.
- Globe (or emoji) and mic moved to the bar under the keys. The globe appears once you add a second keyboard; the space bar then shows the language (EN, ES, …).
- New Siri button in the prediction bar for Writing Tools.
- Themes (Ocean, Sunset, Forest, Lavender, Rose, Mint, Graphite, Midnight or your own colours) and per-key styles: tint, label colour or your own PNG on any key, with optional glass sheen. All off by default — stock looks like iOS.
- New app icon.

### Works now
- Long-press accents use the iOS 26 accent bar (slide to choose, release to type).
- Holding globe/emoji opens the iOS keyboard menu: Keyboard Settings…, your keyboards, Emoji, Clipboard, Keyboard Feedback…, one-handed left / full / right.
- Clipboard history is reachable again (prediction bar button or the globe menu) and was redesigned as an iOS sheet with pin / copy / delete.
- Emoji search works: type on the keyboard, results show in a row.
- Space-bar trackpad hides the labels like iOS and moves up/down lines too.
- Dictation: the mic turns into a dark circle while listening; iOS dictation commands (punctuation, cap / caps on / all caps / no caps, no space, new line, new paragraph, stop dictation); stops after 30 seconds of silence; Enable Dictation toggle.
- Inline Translation actually shows up and uses a free service that needs no key.
- Text Replacement can be edited in Settings.
- Number/phone fields open on the 123 page; deleting never splits an emoji.

### Foldables and tablets
- Wide screens get a centred key area, and a ⋯ button with **Split** / **Full** (split keyboard pushes the halves to your thumbs).
- New Size & Position settings: height, width, horizontal position, bottom offset, one-handed side.

### Credits
- Includes the fixes from [Coopsec161's fork](https://github.com/Coopsec161/ios-keyboard-android): flush bottom edge, German keyboard, auto-capitalization and the iOS-style settings dialogs.

## What's new in 1.3.0

### Fixes
- **Keyboard no longer floats above the bottom of the screen** (#1). On Android 13+ with gesture navigation (Pixel, GrapheneOS, …) the system's navigation-bar area under the keyboard was see-through, which looked like an empty gap. The keyboard now measures the real space under it and fills/pads it correctly on every navigation mode.
- Fixed a crash in the emoji picker on Android 14 and older.
- Fixed Writing Tools crashing on its connectivity check (missing network-state permission).
- The update checker now uses the installed version instead of a hard-coded one (it kept saying an update was available).

### Updates
- **Automatic Updates toggle** (Settings → Software Update). Checks GitHub Releases twice a day — only on Wi-Fi by default and never on low battery — then downloads and installs the new version. On Android 12+ later updates can install silently.
- **Package conflicts handled.** If the installed copy is signed differently from the update ("package conflicts with an existing package"), the app detects it, saves the update to Downloads and walks you through removing the old copy and reinstalling. Using a computer? `./install.sh` does the uninstall + reinstall for you automatically.

### Performance and battery
- One short, light haptic pulse per key instead of two stacked vibrations (the old one ran the motor for 26–32 ms on every key press).
- Background blur turns off automatically in Battery Saver, and there's a new **Background Blur** toggle.
- The microphone and continuous dictation now stop as soon as the keyboard is hidden.
- Fewer memory allocations while drawing keys (smoother glide typing, less garbage collection).

> **Upgrading:** if Android says the package conflicts with an existing one, uninstall the old version first, then install this APK.
