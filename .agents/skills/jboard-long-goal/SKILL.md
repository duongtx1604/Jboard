---
name: jboard-long-goal
description: >-
  Fast, anti-cheat supervised execution for long multi-item Jboard Android + Rust tasks (use alongside `/goal`,
  feature waves, audits, or refactors). Locks an immutable task ledger so zero items are skipped, runs Android/Rust
  worktree preflight on `/mnt/hdd` (zero SSD bloat or interactive hangs), executes independent domain lanes
  (`rust-core`, `ime-kotlin`, `ui-settings`, `tools-gboard`, `docs`) in parallel while serializing heavy Gradle/Cargo
  builds via `t8-run`, enforces Deterministic Gate (Kotlin/JUnit/Robolectric + Cargo + no-INTERNET manifest guard)
  plus independent Blind Reviewer, and requires N/N `--audit-all` pass before completion.
---

# Jboard Long-Goal — Supervised Parallel Execution & Immutable Ledger (Android + Rust)

Use this skill whenever a Jboard task spans **>= 4 distinct items**, a multi-wave feature build, or whenever the user combines `/goal` with `jboard-long-goal`.

## Hard Invariants

1. **Zero skipped items (Immutable Ledger):** Lock every discovered/requested item into `.artifacts/<goal-slug>/ledger.json` via `--lock-ledger` before coding. Once locked, no item may be deleted or downgraded. Owner-only items (`owner_only: true`) are recorded explicitly via `--set-owner-status` so `--audit-all` still accounts for `N/N`.
2. **Zero fake-green & zero self-certification:** Every code task must pass [goal_gate.py](./scripts/goal_gate.py) (raw `git diff`, anti-stub/skip scan for Kotlin/Java/Rust/XML, **no `INTERNET` permission regression guard**, test-in-diff check, real `tests_passed > 0`, `ZERO_TESTS_IN_CMD` protection) AND an independent **Blind Reviewer** with zero Implementer chat history.
3. **Zero SSD bloat & zero hangs on T8:** Run [preflight_worktree.sh](./scripts/preflight_worktree.sh) first on every worktree; keep `ANDROID_HOME`, `GRADLE_USER_HOME`, `CARGO_TARGET_DIR`, and parallel lane worktrees under `/mnt/hdd/jboard-workspace/`; run every shell command with closed stdin (`</dev/null`) and explicit timeout.
4. **Fast by architecture (Parallel LLM, Serial `t8-run`):** Split non-overlapping domains (`rust-core`, `ime-kotlin`, `ui-settings`, `tools-gboard`, `docs`) into parallel lanes using [run_supervised_lanes.py](./scripts/run_supervised_lanes.py). Always serialize heavy Gradle/Cargo builds/tests through `t8-run` (never bypass `BUSY`/`exit 75`).
5. **100% Offline Privacy Boundary:** Never add `android.permission.INTERNET`, `ACCESS_NETWORK_STATE`, or in-app APK install/delete permissions to `AndroidManifest.xml`. Only `VIBRATE` and `RECORD_AUDIO` are permitted. Never commit keystores (`*.jks`, `keystore.properties`) or secrets.

---

## Procedure

### Phase 0 — Worktree Preflight (Mandatory First Step)

Run preflight in your active worktree before launching any workflow or subagent:

```bash
bash .agents/skills/jboard-long-goal/scripts/preflight_worktree.sh
```

Confirm `PREFLIGHT_OK` (verifies `local.properties` / `keystore.properties` symlinks, HDD paths for `ANDROID_HOME`, `GRADLE_USER_HOME`, `CARGO_TARGET_DIR`, and required binaries `git`, `python3`, `cargo`, `rustc`).

### Phase 1 — Decompose & Lock the Immutable Ledger

Create `.artifacts/<goal-slug>/ledger.json` containing every item to execute. Follow **Small-Task Sizing Rules**:
- **Atomic sizing:** Target **`<= 3` files** and **`<= 10` minutes** per task. Split large multi-layer tasks into separate ledger IDs (e.g., `JB-01a` Rust core, `JB-01b` JNI bridge, `JB-01c` Kotlin IME integration).
- **Disjoint domain lanes:** Assign each task a `lane` whose files do not overlap with sibling lanes running in the same wave:
  - `rust-core` (`rust/jboard-core/**`)
  - `ime-kotlin` (`app/src/main/java/org/iosclone/keyboard/{core,ime,service,layout}/**`)
  - `ui-settings` (`app/src/main/java/org/iosclone/keyboard/{view,settings}/**`)
  - `tools-gboard` (`app/src/main/java/org/iosclone/keyboard/{clipboard,dictation,dictionary}/**`)
  - `docs` (`docs/**`, `README.md`)
- **Module grouping:** For multiple tasks touching the same large file (e.g., `IOSInputMethodService.kt`, `IOSKeyboardView.kt`), set the same `module_group` so one Implementer keeps file context across them (while Blind Reviewer still starts fresh per task).
- **Fast Gate commands (`verify_cmds`):** Point each task at ONLY its targeted test:
  - Rust core (`1–5s`): `t8-run focused 90 120 bash -lc 'cd rust/jboard-core && cargo test vi_telex'`
  - Kotlin unit test (`10–40s`): `t8-run focused 120 240 ./gradlew testDebugUnitTest --tests "org.iosclone.keyboard.ime.VietnameseTelexTest" --info`
  - Save full `cargo ndk build --release`, full `./gradlew testDebugUnitTest`, `assembleRelease`, and `aapt2 dump permissions` for the single Wave Gate.

Ledger schema example:

```json
{
  "version": "1.0",
  "goal": "Implement Jboard Rust core & Vietnamese Telex",
  "tasks": [
    {
      "id": "JB-01",
      "wave": 1,
      "lane": "rust-core",
      "module_group": "vi-telex",
      "title": "Implement Vietnamese Telex engine with bamboo-core",
      "owner_only": false,
      "requires_test": true,
      "files": ["rust/jboard-core/src/vi_telex.rs"],
      "spec": "Support w->ư, ww->w, gi/qu, uo/ươ, modern/classic tone style, EN passthrough, and rebuild_from_text with >= 30 unit tests.",
      "verify_cmds": [
        "t8-run focused 90 120 bash -lc 'cd rust/jboard-core && cargo test vi_telex'"
      ],
      "live_probe_cmd": ""
    }
  ]
}
```

Lock the ledger immediately before editing code:

```bash
python3 .agents/skills/jboard-long-goal/scripts/goal_gate.py --ledger .artifacts/<goal-slug>/ledger.json --lock-ledger
```

### Phase 2 — Run Supervised Parallel Lanes per Wave

Invoke [run_supervised_lanes.py](./scripts/run_supervised_lanes.py) through `run_workflow` (one Wave per call, letting reactive wakeup notify you):

- `ScriptPath`: `/home/jack/Documents/Jboard/.agents/skills/jboard-long-goal/scripts/run_supervised_lanes.py`
- `Args`:
  ```json
  {
    "ledger_path": ".artifacts/<goal-slug>/ledger.json",
    "wave": 1,
    "parallel_lanes": true,
    "impl_timeout": 600,
    "review_timeout": 420,
    "gate_timeout": 300,
    "max_rounds": 3,
    "auto_merge_lanes": true
  }
  ```

Each lane automatically:
1. Spawns an isolated temporary git worktree on HDD under `/mnt/hdd/jboard-workspace/lanes/<run_id>/<lane>` and runs `preflight_worktree.sh`.
2. Runs Implementer (persistent within `module_group`) -> `goal_gate.py --task <ID>` -> fresh Blind Reviewer -> commits cleanly on the lane branch.
3. Merges each succeeded lane branch cleanly into `REPO_ROOT`, runs `--mark-reviewed` only AFTER merge, and cleans up temporary lane worktrees.

### Phase 3 — Wave Gate & APK Verification

At the end of each Wave:
1. Run **1 Full Cross-Stack Gate** sequentially via `t8-run`:
   - `t8-run heavy 120 300 bash -lc 'cd rust/jboard-core && cargo test'`
   - `t8-run heavy 120 420 bash -lc 'cd rust/jboard-core && cargo ndk -t arm64-v8a -o ../../app/src/main/jniLibs build --release'`
   - `t8-run heavy 120 600 ./gradlew testDebugUnitTest assembleDebug`
2. Verify offline privacy invariant on the built APK:
   - `aapt2 dump permissions app/build/outputs/apk/debug/app-debug.apk` (must NOT contain `INTERNET` or `ACCESS_NETWORK_STATE`).

### Phase 4 — Live Probes, `N/N` Audit & Report

1. Run `--live-probe` on every task that defines `live_probe_cmd` (e.g., `adb` install/smoke checks or `aapt2` permission audit).
2. Run the final mandatory completeness check (must exit `0` with `N/N`):
   ```bash
   python3 .agents/skills/jboard-long-goal/scripts/goal_gate.py --ledger .artifacts/<goal-slug>/ledger.json --audit-all
   ```
3. Read the final `ledger.json` to ground every row, commit SHA, test count, and probe result verbatim before delivering the final report.

---

## Verification of Skill Helpers

```bash
bash -n .agents/skills/jboard-long-goal/scripts/preflight_worktree.sh && \
python3 .agents/skills/jboard-long-goal/scripts/test_goal_gate.py -v
```
