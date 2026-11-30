## What's new in 1.5.1

### Fixed
- **Keyboard Height and Bottom Offset now apply.** The keyboard only re-measured itself when its number of rows changed, so these sliders had no effect until the keyboard was rebuilt. Changes now apply the next time the keyboard opens, and immediately if it is already open.
- **The Settings previews follow your settings.** The keyboard previews now redraw as you move Height, Width, Horizontal Position, Bottom Offset or One-Handed. There's a new preview right above the Size & Position section.
- **Glide typing rebuilt.** The old matcher only looked at the 200 most common words for the first letter and ignored the swipe's shape, so most words could never be found. The new decoder works like other modern swipe keyboards (SHARK² shape + location matching, as in FlorisBoard). It compares your swipe with the path of every likely word in the 40k-word dictionary and weighs in how common each word is.
  - The first letter is capitalised at the start of a sentence, and a space is added before the word when needed.
  - The other two guesses show in the prediction bar: tap one to swap the word.
- **Clipboard:** the empty-state title is centred again.
- Added automated tests that run the real keyboard service and change every size, position, row, button and appearance setting, checking each one takes effect.

## What's new in 1.5.0

> **Why 1.5.0 right after 1.3.0?** Version 1.4.0 was the big iOS 26 redesign (Liquid Glass, new keys, accent bar, split keyboard, themes and more). It was built and tested on a development branch and never published as its own release. 1.5.0 includes everything from 1.4.0 (listed further down) plus the changes below, so you only need this one update.

### Predictions and autocorrect that actually work
- The bar above the keys now predicts your **next word** from real English word-pair statistics (e.g. "thank" → *you*, "how" → *to*). It also learns the pairs you type yourself. At the start of a sentence it suggests *I*, *The*, *I'm*.
- **New autocorrect engine** built on [SymSpell](https://github.com/wolfgarbe/SymSpell) by Wolf Garbe (MIT licence, used in many spell-checkers).
  - It uses real word frequencies (Google Books Ngram + SCOWL for English, 82k words).
  - Ranking takes keyboard key distances, the previous word and common slips (a missing or doubled letter) into account.
- Real words are never "corrected". A fix is only applied when one answer clearly wins, and backspace right after a correction still undoes it.
- Contractions: *dont* → don't, *im* → I'm, *i* → I.
- French and Spanish dictionaries grew from 74 and 2,256 words to 60,000 each, and accented words now work for prediction context.
- Lightweight: only the active language is in memory, suggestions take about a millisecond per keystroke, and loading happens in the background.

### Writing Tools, rebuilt
- Tapping the Siri button now opens Writing Tools as its own page in the keyboard instead of a pop-up sheet. Same glass look as the keys.
- Proofread and Rewrite tiles, Friendly / Professional / Concise, and Summary / Key Points / List / Table.
- "Describe your change" field: type an instruction on the keyboard and it's applied to your text, or used to write something new if the field is empty.
- Results show in a card with Try Again, Copy and Replace.
- Setup happens inside the keyboard: get a free Gemini key, copy it, tap Paste Key. Without a key, basic on-device tools still work.

### Clipboard, redesigned
- iOS-style inset list on the glass panel, with Pinned and Recent sections.
- Each clip gets an icon for its type (link, email, number, text) and shows how long ago you copied it.
- Round glass buttons to clear and close. Hold a clip to pin, copy or delete it.

### Updates that never lose your setup
- If an update is signed with a different key than the installed copy (Android won't install over that), the updater first backs up settings, themes, key images, shortcuts, pinned clips and learned words to Downloads.
- It then saves the APK and removes the old copy. After installing, tap **Settings › Restore Backup…**.
- **Back Up Everything** / **Restore Backup…** are also available by hand.

### Lighter and easier on the battery
- The emoji, clipboard and Writing Tools pages are created only when first opened. The keyboard used to load the 34 MB emoji font on every start.
- The emoji font is stored uncompressed, so Android memory-maps it instead of copying it into RAM.
- Only the active keyboard language's dictionary stays in memory, and it is never loaded twice.
- Settings are parsed once per keyboard session instead of on every redraw. The Whisper model lookup only happens when it's needed.
- Release APK is shrunk with R8 (unused code and resources removed).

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
