#!/usr/bin/env python3
"""Unit tests for kapydo-long-goal helper scripts (preflight_worktree.sh, goal_gate.py, run_supervised_lanes.py)."""
from __future__ import annotations

import ast
import concurrent.futures
import importlib.util
import json
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPTS_DIR = Path(__file__).resolve().parent
PREFLIGHT = SCRIPTS_DIR / "preflight_worktree.sh"
GATE = SCRIPTS_DIR / "goal_gate.py"
RUNNER = SCRIPTS_DIR / "run_supervised_lanes.py"

_spec = importlib.util.spec_from_file_location("goal_gate_mod", GATE)
assert _spec is not None and _spec.loader is not None
goal_gate = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(goal_gate)


def run_cmd(cmd: list[str], cwd: Path, env: dict[str, str] | None = None) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        cmd,
        cwd=str(cwd),
        env=env,
        text=True,
        capture_output=True,
        stdin=subprocess.DEVNULL,
        timeout=30,
        check=False,
    )


def init_temp_git_repo(root: Path) -> str:
    run_cmd(["git", "init", "-q"], root)
    run_cmd(["git", "config", "user.email", "test@kapydo.local"], root)
    run_cmd(["git", "config", "user.name", "Kapydo Test"], root)
    (root / "README.md").write_text("# temp repo\n", encoding="utf-8")
    run_cmd(["git", "add", "README.md"], root)
    run_cmd(["git", "commit", "-q", "-m", "init"], root)
    return run_cmd(["git", "rev-parse", "HEAD"], root).stdout.strip()


class TestKapydoLongGoalHelpers(unittest.TestCase):
    def test_runner_and_scripts_syntax(self) -> None:
        # Bash syntax check on preflight_worktree.sh
        res_sh = run_cmd(["bash", "-n", str(PREFLIGHT)], SCRIPTS_DIR)
        self.assertEqual(res_sh.returncode, 0, res_sh.stderr)

        # Standard Python syntax check on goal_gate.py
        res_py = run_cmd(["python3", "-m", "py_compile", str(GATE)], SCRIPTS_DIR)
        self.assertEqual(res_py.returncode, 0, res_py.stderr)

        # Top-level await compile check on run_supervised_lanes.py (Antigravity run_workflow format)
        src = RUNNER.read_text(encoding="utf-8")
        compile(src, str(RUNNER), "exec", flags=ast.PyCF_ALLOW_TOP_LEVEL_AWAIT)
        self.assertIn("await run_lanes()", src)
        self.assertIn("parallel(", src)
        self.assertIn("asyncio.to_thread", src)
        self.assertIn("/mnt/hdd/jboard-workspace/lanes", src)

    def test_preflight_creates_and_repairs_symlinks(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            base = Path(tmp)
            primary = base / "primary"
            fallback = base / "fallback"
            wt = base / "wt"
            primary.mkdir()
            fallback.mkdir()
            wt.mkdir()
            (primary / "local.properties").write_text("sdk.dir=/mnt/hdd/jboard-workspace/android-sdk\n", encoding="utf-8")
            (fallback / "keystore.properties").write_text("storeFile=/home/jack/.secrets/jboard-release.jks\n", encoding="utf-8")
            # Create a dangling symlink in wt to verify repair
            (wt / "local.properties").symlink_to(base / "nonexistent")

            res = run_cmd(
                [
                    "bash",
                    str(PREFLIGHT),
                    "--target",
                    str(wt),
                    "--primary",
                    str(primary),
                    "--fallback-primary",
                    str(fallback),
                ],
                wt,
            )
            self.assertEqual(res.returncode, 0, res.stdout + res.stderr)
            self.assertIn("PREFLIGHT_OK", res.stdout)
            self.assertIn("local_properties=yes", res.stdout)
            self.assertTrue((wt / "local.properties").is_symlink())
            self.assertEqual((wt / "local.properties").resolve(), (primary / "local.properties").resolve())
            self.assertTrue((wt / "keystore.properties").is_symlink())
            self.assertEqual((wt / "keystore.properties").resolve(), (fallback / "keystore.properties").resolve())

            # Missing flag value must fail cleanly with exit 2 instead of crashing shift
            bad_arg = run_cmd(["bash", str(PREFLIGHT), "--target"], wt)
            self.assertEqual(bad_arg.returncode, 2)

    def test_ledger_lock_and_tamper_detection(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            init_temp_git_repo(repo)
            ledger = repo / ".artifacts" / "g" / "ledger.json"
            ledger.parent.mkdir(parents=True)
            ledger.write_text(
                json.dumps(
                    {
                        "version": "1.0",
                        "tasks": [
                            {"id": "GOAL-01", "wave": 1, "lane": "go", "title": "First", "spec": "Do first"},
                            {"id": "GOAL-02", "wave": 1, "lane": "web", "title": "Second", "spec": "Do second"},
                        ],
                    }
                ),
                encoding="utf-8",
            )
            lock_res = run_cmd(["python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo), "--lock-ledger"], repo)
            self.assertEqual(lock_res.returncode, 0, lock_res.stdout + lock_res.stderr)
            self.assertIn("LEDGER_LOCKED count=2", lock_res.stdout)

            # Tamper: drop GOAL-02 while keeping locked_ids
            data = json.loads(ledger.read_text(encoding="utf-8"))
            data["tasks"] = [data["tasks"][0]]
            ledger.write_text(json.dumps(data), encoding="utf-8")

            bad = run_cmd(["python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo), "--status"], repo)
            self.assertNotEqual(bad.returncode, 0)
            self.assertIn("LEDGER_INTEGRITY_ERROR", bad.stderr)

    def test_anti_stub_missing_test_zero_tests_and_stdin_closed(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            base_sha = init_temp_git_repo(repo)
            ledger = repo / ".artifacts" / "g" / "ledger.json"
            ledger.parent.mkdir(parents=True)
            ledger.write_text(
                json.dumps(
                    {
                        "version": "1.0",
                        "tasks": [
                            {
                                "id": "GOAL-01",
                                "wave": 1,
                                "lane": "ops",
                                "title": "Add helper with tests",
                                "spec": "Add helper.py + test_helper.py",
                                "requires_test": True,
                                "verify_cmds": ["python3 -m unittest -v test_helper.py"],
                                "live_probe_cmd": "test -f helper.py",
                            },
                            {
                                "id": "GOAL-02",
                                "wave": 1,
                                "lane": "ops",
                                "title": "Owner secret rotation",
                                "spec": "Owner handles manually",
                                "owner_only": True,
                                "requires_test": False,
                            },
                        ],
                    }
                ),
                encoding="utf-8",
            )
            self.assertEqual(
                run_cmd(["python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo), "--lock-ledger"], repo).returncode,
                0,
            )

            # 1. Stub/TODO without tests must fail gate
            (repo / "helper.py").write_text("def add(a, b):\n    # TODO implement\n    return a + b\n", encoding="utf-8")
            r1 = run_cmd(
                ["python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo), "--task", "GOAL-01", "--base", base_sha],
                repo,
            )
            self.assertNotEqual(r1.returncode, 0)
            payload1 = json.loads(r1.stdout)
            self.assertFalse(payload1["anti_stub_ok"])
            self.assertFalse(payload1["test_file_in_diff"])

            # 2. Clean code + skipped test must fail anti-stub
            (repo / "helper.py").write_text("def add(a, b):\n    return a + b\n", encoding="utf-8")
            (repo / "test_helper.py").write_text(
                "import unittest\nfrom helper import add\n\nclass T(unittest.TestCase):\n"
                "    @unittest.skip('later')\n    def test_add(self):\n        self.assertEqual(add(1, 2), 3)\n",
                encoding="utf-8",
            )
            r2 = run_cmd(
                ["python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo), "--task", "GOAL-01", "--base", base_sha],
                repo,
            )
            self.assertNotEqual(r2.returncode, 0)
            self.assertFalse(json.loads(r2.stdout)["anti_stub_ok"])

            # 3. Genuine test passes gate, mark-reviewed, live-probe, owner status, and audit-all
            (repo / "test_helper.py").write_text(
                "import unittest\nfrom helper import add\n\nclass T(unittest.TestCase):\n"
                "    def test_add(self):\n        self.assertEqual(add(1, 2), 3)\n",
                encoding="utf-8",
            )
            r3 = run_cmd(
                ["python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo), "--task", "GOAL-01", "--base", base_sha],
                repo,
            )
            self.assertEqual(r3.returncode, 0, r3.stdout + r3.stderr)
            p3 = json.loads(r3.stdout)
            self.assertEqual(p3["tests_passed"], 1)

            run_cmd(["git", "add", "helper.py", "test_helper.py"], repo)
            run_cmd(["git", "commit", "-q", "-m", "fix: GOAL-01"], repo)
            head_sha = run_cmd(["git", "rev-parse", "HEAD"], repo).stdout.strip()

            self.assertEqual(
                run_cmd(
                    [
                        "python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo),
                        "--mark-reviewed", "GOAL-01", "--commit", head_sha, "--verdict", "APPROVED",
                    ],
                    repo,
                ).returncode,
                0,
            )
            self.assertEqual(
                run_cmd(
                    ["python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo), "--live-probe", "GOAL-01"],
                    repo,
                ).returncode,
                0,
            )
            self.assertEqual(
                run_cmd(
                    [
                        "python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo),
                        "--set-owner-status", "GOAL-02", "--owner-status", "OWNER_ACTION",
                    ],
                    repo,
                ).returncode,
                0,
            )
            audit = run_cmd(
                ["python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo), "--audit-all"],
                repo,
            )
            self.assertEqual(audit.returncode, 0, audit.stdout + audit.stderr)
            self.assertIn("AUDIT_ALL_PASS: 2/2", audit.stdout)

    def test_interactive_read_never_hangs_and_concurrent_ledger_updates_stay_safe(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            base_sha = init_temp_git_repo(repo)
            ledger = repo / ".artifacts" / "g" / "ledger.json"
            ledger.parent.mkdir(parents=True)

            # Interactive `read` must return immediately because stdin is DEVNULL
            ledger.write_text(
                json.dumps(
                    {
                        "version": "1.0",
                        "tasks": [
                            {
                                "id": "GOAL-STDIN",
                                "wave": 1,
                                "lane": "ops",
                                "title": "Stdin test",
                                "spec": "Must fail fast instead of hanging on read",
                                "requires_test": False,
                                "verify_cmds": ["read -p 'Proceed? ' ans && test \"$ans\" = y"],
                            },
                            *[
                                {
                                    "id": f"GOAL-C{i}",
                                    "wave": 1,
                                    "lane": f"lane{i}",
                                    "title": f"Concurrent {i}",
                                    "spec": f"Spec {i}",
                                    "owner_only": True,
                                    "requires_test": False,
                                }
                                for i in range(6)
                            ],
                        ],
                    }
                ),
                encoding="utf-8",
            )
            self.assertEqual(
                run_cmd(["python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo), "--lock-ledger"], repo).returncode,
                0,
            )
            (repo / "a.txt").write_text("ok\n", encoding="utf-8")
            r_stdin = run_cmd(
                ["python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo), "--task", "GOAL-STDIN", "--base", base_sha],
                repo,
            )
            self.assertNotEqual(r_stdin.returncode, 0)

            # Concurrent owner-status updates across 6 processes must preserve all 6 via flock
            def mark_one(i: int) -> int:
                return run_cmd(
                    [
                        "python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo),
                        "--set-owner-status", f"GOAL-C{i}", "--owner-status", "OWNER_ACTION",
                    ],
                    repo,
                ).returncode

            with concurrent.futures.ThreadPoolExecutor(max_workers=6) as ex:
                codes = list(ex.map(mark_one, range(6)))
            self.assertEqual(codes, [0] * 6)
            final = json.loads(ledger.read_text(encoding="utf-8"))
            statuses = {t["id"]: t["status"] for t in final["tasks"]}
            for i in range(6):
                self.assertEqual(statuses[f"GOAL-C{i}"], "OWNER_ACTION")

    def test_audit_all_rejects_unmerged_commit_and_tampered_evidence(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            base_sha = init_temp_git_repo(repo)
            default_branch = run_cmd(["git", "rev-parse", "--abbrev-ref", "HEAD"], repo).stdout.strip()
            ledger = repo / ".artifacts" / "g" / "ledger.json"
            ledger.parent.mkdir(parents=True)
            ledger.write_text(
                json.dumps(
                    {
                        "version": "1.0",
                        "tasks": [
                            {
                                "id": "GOAL-MERGE",
                                "wave": 1,
                                "lane": "ops",
                                "title": "Must be ancestor of HEAD",
                                "spec": "Add mod.py + test_mod.py",
                                "requires_test": True,
                                "verify_cmds": ["python3 -m unittest -v test_mod.py"],
                            }
                        ],
                    }
                ),
                encoding="utf-8",
            )
            self.assertEqual(
                run_cmd(["python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo), "--lock-ledger"], repo).returncode,
                0,
            )

            # Commit on a separate branch NOT merged into main
            run_cmd(["git", "checkout", "-q", "-b", "lane/orphan"], repo)
            (repo / "mod.py").write_text("def ok():\n    return True\n", encoding="utf-8")
            (repo / "test_mod.py").write_text(
                "import unittest\nfrom mod import ok\nclass T(unittest.TestCase):\n    def test_ok(self):\n        self.assertTrue(ok())\n",
                encoding="utf-8",
            )
            gate_res = run_cmd(
                ["python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo), "--task", "GOAL-MERGE", "--base", base_sha],
                repo,
            )
            self.assertEqual(gate_res.returncode, 0, gate_res.stdout + gate_res.stderr)
            run_cmd(["git", "add", "mod.py", "test_mod.py"], repo)
            run_cmd(["git", "commit", "-q", "-m", "orphan commit"], repo)
            orphan_sha = run_cmd(["git", "rev-parse", "HEAD"], repo).stdout.strip()

            # Switch back to default branch WITHOUT merging
            run_cmd(["git", "checkout", "-q", default_branch], repo)
            self.assertEqual(
                run_cmd(
                    [
                        "python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo),
                        "--mark-reviewed", "GOAL-MERGE", "--commit", orphan_sha, "--verdict", "APPROVED",
                    ],
                    repo,
                ).returncode,
                0,
            )

            # Audit MUST FAIL because orphan_sha is not an ancestor of HEAD
            audit_fail = run_cmd(
                ["python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo), "--audit-all"],
                repo,
            )
            self.assertNotEqual(audit_fail.returncode, 0)
            self.assertIn("NOT an ancestor of HEAD", audit_fail.stdout)

            # After merging lane/orphan, audit MUST PASS
            run_cmd(["git", "merge", "-q", "--no-ff", "lane/orphan", "-m", "merge lane"], repo)
            audit_ok = run_cmd(
                ["python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo), "--audit-all"],
                repo,
            )
            self.assertEqual(audit_ok.returncode, 0, audit_ok.stdout + audit_ok.stderr)

            # Tampering evidence task_id must fail audit
            ev_path = repo / ".artifacts" / "g" / "evidence" / "GOAL-MERGE.json"
            ev = json.loads(ev_path.read_text(encoding="utf-8"))
            ev["task_id"] = "WRONG-ID"
            ev_path.write_text(json.dumps(ev), encoding="utf-8")
            audit_tamper = run_cmd(
                ["python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo), "--audit-all"],
                repo,
            )
            self.assertNotEqual(audit_tamper.returncode, 0)
            self.assertIn("mismatch", audit_tamper.stdout)

    def test_parsers_anti_stub_and_hardening_guards(self) -> None:
        # Gradle JUnit/Robolectric + Cargo + Python unittest skipped subtraction
        gradle_out = (
            "VietnameseTelexTest > testWToU PASSED\n"
            "VietnameseTelexTest > testGiQuTone PASSED\n"
            "HangulComposerTest > testDokkaebibul PASSED\n"
        )
        self.assertEqual(goal_gate.parse_test_counts(gradle_out), 3)
        self.assertEqual(goal_gate.parse_test_counts("12 tests completed, 0 failed"), 12)
        self.assertEqual(goal_gate.parse_test_counts("test result: ok. 42 passed; 0 failed;"), 42)
        self.assertEqual(goal_gate.parse_test_counts("Ran 3 tests in 0.01s\n\nOK (skipped=3)"), 0)
        self.assertEqual(goal_gate.parse_test_counts("Ran 5 tests in 0.02s\n\nOK (skipped=2)"), 3)

        # Android / Kotlin / Rust test files recognized
        self.assertTrue(goal_gate.is_test_file("app/src/test/java/org/iosclone/keyboard/TelexTest.kt"))
        self.assertTrue(goal_gate.is_test_file("rust/jboard-core/tests/telex_test.rs"))

        # Rust #[test] in unchanged context line must NOT count; added +#[test] MUST count
        ctx_only = "+++ b/rust/jboard-core/src/lib.rs\n #[test]\n+fn helper() {}\n"
        self.assertFalse(goal_gate.has_test_in_diff(ctx_only, ["rust/jboard-core/src/lib.rs"]))
        added_rust_test = "+++ b/rust/jboard-core/src/lib.rs\n+#[test]\n+fn test_telex_w() {}\n"
        self.assertTrue(goal_gate.has_test_in_diff(added_rust_test, ["rust/jboard-core/src/lib.rs"]))

        # Anti-stub catches Kotlin @Ignore, TODO(), Rust #[ignore]/todo!(), and forbidden AndroidManifest INTERNET permission
        bad_diffs = [
            "+++ b/app/src/test/java/FooTest.kt\n+@Ignore\n",
            "+++ b/app/src/main/java/Foo.kt\n+fun bar() = TODO(\"later\")\n",
            "+++ b/rust/jboard-core/src/lib.rs\n+#[ignore]\n",
            "+++ b/rust/jboard-core/src/lib.rs\n+unimplemented!()\n",
            "+++ b/app/src/main/AndroidManifest.xml\n+<uses-permission android:name=\"android.permission.INTERNET\" />\n",
            "+++ b/app/src/main/AndroidManifest.xml\n+<uses-permission android:name=\"android.permission.ACCESS_NETWORK_STATE\" />\n",
        ]
        for d in bad_diffs:
            ok, violations = goal_gate.scan_diff_anti_stub(d)
            self.assertFalse(ok, f"Expected violation for diff: {d}")
            self.assertTrue(violations)

        # Allowed VIBRATE / RECORD_AUDIO permissions and legitimate UI copy do not false-positive
        ok_perm, _ = goal_gate.scan_diff_anti_stub(
            "+++ b/app/src/main/AndroidManifest.xml\n+<uses-permission android:name=\"android.permission.RECORD_AUDIO\" />\n"
        )
        self.assertTrue(ok_perm)
        ok_copy, _ = goal_gate.scan_diff_anti_stub(
            "+++ b/app/src/main/java/Ui.kt\n+val msg = \"This optional feature is not implemented yet in legacy mode\"\n"
        )
        self.assertTrue(ok_copy)

    def test_requires_test_empty_verify_cmds_and_hangul_paths(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            base_sha = init_temp_git_repo(repo)
            ledger = repo / ".artifacts" / "g" / "ledger.json"
            ledger.parent.mkdir(parents=True)
            ledger.write_text(
                json.dumps(
                    {
                        "version": "1.0",
                        "tasks": [
                            {
                                "id": "GOAL-EMPTY-CMD",
                                "wave": 1,
                                "lane": "ops",
                                "title": "Empty verify_cmds must fail when requires_test=true",
                                "spec": "Test empty verify_cmds rejection",
                                "requires_test": True,
                                "verify_cmds": [],
                            }
                        ],
                    }
                ),
                encoding="utf-8",
            )
            self.assertEqual(
                run_cmd(["python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo), "--lock-ledger"], repo).returncode,
                0,
            )
            (repo / "한국어_test.py").write_text("def test_hangul():\n    assert True\n", encoding="utf-8")
            diff_text, changed = goal_gate.collect_diff(repo, base_sha)
            self.assertIn("한국어_test.py", changed)
            self.assertIn("한국어_test.py", diff_text)

            r = run_cmd(
                ["python3", str(GATE), "--ledger", str(ledger), "--cwd", str(repo), "--task", "GOAL-EMPTY-CMD", "--base", base_sha],
                repo,
            )
            self.assertNotEqual(r.returncode, 0)
            payload = json.loads(r.stdout)
            self.assertTrue(any("MISSING_VERIFY_CMDS" in f for f in payload["gate_failures"]))


if __name__ == "__main__":
    unittest.main()
