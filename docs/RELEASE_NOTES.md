## What's new in 1.3.0

### Fixes
- **Keyboard no longer floats above the bottom of the screen** (#1). On Android 13+ with gesture navigation (Pixel, GrapheneOS, …) the system's navigation-bar area under the keyboard was see-through, which looked like an empty gap. The keyboard now measures the real space under it and fills/pads it correctly on every navigation mode.
- Fixed a crash in the emoji picker on Android 14 and older.
- Fixed Writing Tools crashing on its connectivity check (missing network-state permission).
- The update checker now uses the installed version instead of a hard-coded one (it kept saying an update was available).

### Updates
- **Automatic Updates toggle** (Settings → Software Update). Checks GitHub Releases twice a day — only on Wi-Fi by default and never on low battery — then downloads and installs the new version. On Android 12+ later updates can install silently.
- **No more "package conflicts with an existing package".** Releases are now signed with one fixed key (older releases were signed with a random key on every build). If a differently-signed copy is found, the app detects it, saves the update to Downloads and walks you through removing the old copy and reinstalling. Using a computer? `./install.sh` does the uninstall + reinstall for you automatically.

### Performance and battery
- One short, light haptic pulse per key instead of two stacked vibrations (the old one ran the motor for 26–32 ms on every key press).
- Background blur turns off automatically in Battery Saver, and there's a new **Background Blur** toggle.
- The microphone and continuous dictation now stop as soon as the keyboard is hidden.
- Fewer memory allocations while drawing keys (smoother glide typing, less garbage collection).

> **Upgrading from 1.2.8 or older:** because of the signing-key change, uninstall the old version once, then install this APK. You won't need to do this again for future updates.
