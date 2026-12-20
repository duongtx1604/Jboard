# Jboard — Agent Guide

**Jboard** is a custom, 100% offline Android IME (`com.jboard.keyboard`) combining an iOS-faithful Direct Canvas UI with a zero-GC Rust native core (`libjboard_core.so`) for **English, Vietnamese (Telex), and Korean (2-beolsik)**.

## Key References
- **Final Technical Design Blueprint:** [`docs/JBOARD_DESIGN.md`](docs/JBOARD_DESIGN.md)
- **Engineering Rules & Invariants:** [`.agents/rules/jboard-android-rules.md`](.agents/rules/jboard-android-rules.md)
- **Keyboard benchmarks (imebench, CLI + MCP):** [`.agents/skills/imebench/SKILL.md`](.agents/skills/imebench/SKILL.md) · results in [`benchmarks/`](benchmarks/README.md)
- **Long-Goal Supervised Workflow:** [`.agents/skills/jboard-long-goal/SKILL.md`](.agents/skills/jboard-long-goal/SKILL.md)
- **Local Homelab / T8 / S20 ADB Ops (if present locally, gitignored):** `.agents/rules/homelab-t8-s20.local.md` & `docs/local-homelab/`

## Non-Negotiable Boundaries
1. **100% Offline:** Never add `INTERNET` or `ACCESS_NETWORK_STATE` to `AndroidManifest.xml`. Only `VIBRATE` and `RECORD_AUDIO` are allowed.
2. **No Stubs / No Fake-Green:** Never add `@Ignore`, `TODO()`, `#[ignore]`, or `unimplemented!()` in code/tests.
3. **Device Testing via ADB:** Use `${ADB_BIN:-adb}` (or local wrapper if configured) to install APK, grant `RECORD_AUDIO`, enable/set `com.jboard.keyboard/com.jboard.keyboard.service.JboardInputMethodService`, and verify permissions.
