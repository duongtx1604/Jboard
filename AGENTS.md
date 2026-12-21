# Jboard — Agent Guide

**Jboard** is a custom, 100% offline Android IME (`com.jboard.keyboard`) combining an iOS-faithful Direct Canvas UI with a zero-GC Rust native core (`libjboard_core.so`) for **English, Vietnamese (Telex), and Korean (2-beolsik)**.

## Key References
- **Final Technical Design Blueprint:** [`docs/JBOARD_DESIGN.md`](docs/JBOARD_DESIGN.md)
- **Engineering Rules & Invariants:** [`.agents/rules/jboard-android-rules.md`](.agents/rules/jboard-android-rules.md)
- **Testing Guide (4 layers: Rust, Robolectric, reports/screenshots, on-device):** [`TESTING.md`](TESTING.md)
- **Keyboard benchmarks (imebench, CLI + MCP):** [`.agents/skills/imebench/SKILL.md`](.agents/skills/imebench/SKILL.md) · results in [`benchmarks/`](benchmarks/README.md)
- **Long-Goal Supervised Workflow:** [`.agents/skills/jboard-long-goal/SKILL.md`](.agents/skills/jboard-long-goal/SKILL.md)
- **Local Homelab / T8 / S20 ADB Ops (if present locally, gitignored):** `.agents/rules/homelab-t8-s20.local.md` & `docs/local-homelab/`

## Testing Workflow (4 Layers)
1. **Rust core:** `(cd rust/jboard-core && cargo test && cargo test --test vi_ko_accuracy_benchmark)`
2. **Android JVM / Robolectric + offline manifest guard:** `./scripts/run-regression-guard.sh` (or `./gradlew testDebugUnitTest`)
3. **On-device IME benchmark:** `tools/imebench` (CLI / MCP; stop warm ADB agents first — `imebench` calls `release_uiautomation()` automatically)
4. **Fast real-device visual/E2E checks:** warm-session ADB/MCP (e.g., `box-adb`) for real blur, Settings Compose UI, and app insets — never for typing latency or Canvas key trees

## Non-Negotiable Boundaries
1. **100% Offline:** Never add `INTERNET` or `ACCESS_NETWORK_STATE` to `AndroidManifest.xml`. Only `VIBRATE` and `RECORD_AUDIO` are allowed.
2. **No Stubs / No Fake-Green:** Never add `@Ignore`, `TODO()`, `#[ignore]`, or `unimplemented!()` in code/tests.
3. **Device Testing via ADB:** Use `${ADB_BIN:-adb}` (or local wrapper if configured) to install APK, grant `RECORD_AUDIO`, enable/set `com.jboard.keyboard/com.jboard.keyboard.service.JboardInputMethodService`, and verify permissions.
