---
trigger: always_on
description: Public-safe technical rules and invariants for Jboard (Android Kotlin Direct Canvas + Rust Native Core IME).
---

# Jboard Engineering Rules & Invariants

## 1. Architecture & Performance
- **Hybrid Stack:** Kotlin Direct Canvas UI (`IOSKeyboardView`, `<8.3ms` @ 120Hz) + Rust Native Core (`rust/jboard-core` -> `libjboard_core.so`, `arm64-v8a`, zero-GC, `mmap` FST `<2MB` RAM).
- **Zero-Alloc Hot Path:** Never allocate 2D arrays or invoke `Normalizer.normalize()` per candidate in Java/Kotlin typing hot paths; keep spatial scoring, Telex DFA, Hangul FSM, and FST lookups inside Rust.
- **APK Size Discipline:** Target `arm64-v8a` for personal builds, enable R8 shrinking, and compile Rust release with `opt-level = "z"`, `lto = true`, `codegen-units = 1`, `strip = true`, `panic = "unwind"` (required so every JNI export can `catch_unwind` a Rust panic and return a safe fallback instead of killing the IME).

## 2. 100% Offline Privacy Invariant (Hard Gate)
- `app/src/main/AndroidManifest.xml` MUST NOT declare `INTERNET`, `ACCESS_NETWORK_STATE`, `REQUEST_INSTALL_PACKAGES`, `UPDATE_PACKAGES_WITHOUT_USER_ACTION`, or `REQUEST_DELETE_PACKAGES`.
- Only `VIBRATE` and `RECORD_AUDIO` (for system `SpeechRecognizer` Voice-to-Text) are permitted.
- Clipboard capture MUST skip sensitive items marked with `ClipDescription.EXTRA_IS_SENSITIVE` on Android 13+ (API 33+).
- Never commit signing keystores (`*.jks`, `keystore.properties`) or private environment files.

## 3. Language & Typing Invariants (EN / VI / KO)
- **Vietnamese Telex (`bamboo-core` v0.6.1):** `w -> ư`, `W -> Ư`, `ww -> w`, free tone placement, `gi`/`qu` and `uô`/`ươ` accuracy, smart English passthrough, inline word repair on Backspace, default modern iOS tone placement (`hoà`, `thuỷ` -> `ToneStyle::Traditional` in `bamboo-core`) with Settings toggle to classic (`hòa`, `thủy` -> `ToneStyle::Modern`). Suggestion strip shows Vietnamese words + Personal Dictionary without forcing auto-correct on Space.
- **Korean 2-beolsik (`ko_hangul`):** Full Dokkaebibul, 7 compound vowels, 11 double batchim, jamo-level Backspace, 1-shot Shift tense consonants, and multi-syllable `koWordBuffer` for Text Replacement.
- **Text Replacement & Personal Dictionary:** Lookup both `(raw, composed)` buffers so shortcuts containing `w` (e.g. `wfh`) expand reliably in Vietnamese Telex mode. Default iOS Space/punctuation trigger + 1-tap Backspace Undo, plus optional Instant Expand mode and JSON Import/Export via SAF.

## 4. Verification & Long-Goal Discipline
- For multi-item tasks (`>= 4` items), use `.agents/skills/jboard-long-goal/SKILL.md` (immutable ledger, deterministic `goal_gate.py`, independent Blind Reviewer, `N/N` `--audit-all`).
- Always verify APK permissions with `aapt2 dump permissions` and run `cargo test` + `./gradlew testDebugUnitTest` before reporting completion.
