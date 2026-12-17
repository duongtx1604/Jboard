#!/usr/bin/env python3
"""
Deterministic Anti-Cheat Task Gate & Immutable Goal Ledger Enforcer for Jboard (Android + Rust).

Zero LLM self-reporting:
- Locks task IDs in ledger.json so no item can be silently dropped or forgotten.
- Captures raw git diff (including untracked code/test files) in the target worktree.
- Scans added lines for banned stubs, skips, suppressions, and AndroidManifest.xml network-permission regressions.
- Executes verify_cmds with closed stdin (DEVNULL), explicit timeouts, and HDD SDK/Gradle/Cargo paths.
- Parses real test execution counts across Gradle/JUnit/Robolectric, Cargo, Python unittest, and Pytest.
- Uses fcntl.flock so parallel domain lanes can update the shared ledger safely without races.
- Enforces N/N completion via --audit-all.
"""
from __future__ import annotations

import argparse
import contextlib
import datetime
import fcntl
import json
import os
import re
import subprocess
import sys
from pathlib import Path

IGNORE_UNTRACKED_PREFIXES = (
    ".artifacts/",
    ".gradle/",
    ".idea/",
    "build/",
    "app/build/",
    "rust/jboard-core/target/",
    "local.properties",
    "keystore.properties",
)

MAX_UNTRACKED_DIFF_BYTES = 2 * 1024 * 1024

TEST_CMD_MARKERS = (
    "gradlew",
    "testdebugunittest",
    "testreleaseunittest",
    "connecteddebugandroidtest",
    "cargo test",
    "unittest",
    "pytest",
    "go test",
)


def resolve_repo_root(cwd: str | None = None) -> Path:
    base = Path(cwd).resolve() if cwd else Path.cwd().resolve()
    res = subprocess.run(
        ["git", "rev-parse", "--show-toplevel"],
        cwd=str(base),
        text=True,
        capture_output=True,
        stdin=subprocess.DEVNULL,
        check=False,
    )
    if res.returncode == 0 and res.stdout.strip():
        return Path(res.stdout.strip()).resolve()
    return base


def build_exec_env() -> dict[str, str]:
    env = dict(os.environ)
    java_home = env.get("JAVA_HOME") or "/mnt/hdd/jboard-workspace/jdk-17"
    android_home = env.get("ANDROID_HOME") or "/mnt/hdd/jboard-workspace/android-sdk"
    env.setdefault("JAVA_HOME", java_home)
    env.setdefault("ANDROID_HOME", android_home)
    env.setdefault("ANDROID_SDK_ROOT", android_home)
    env.setdefault("ANDROID_NDK_HOME", f"{android_home}/ndk/27.2.12479018")
    env.setdefault("GRADLE_USER_HOME", "/mnt/hdd/jboard-workspace/gradle-home")
    env.setdefault("CARGO_TARGET_DIR", "/mnt/hdd/jboard-workspace/cargo-target")
    extra_paths = (
        f"{java_home}/bin:/mnt/hdd/jboard-workspace/tools/bin:/home/jack/.local/bin:/home/jack/.cargo/bin:"
        f"{android_home}/cmdline-tools/latest/bin:{android_home}/build-tools/35.0.0:{android_home}/platform-tools"
    )
    env["PATH"] = f"{extra_paths}:{env.get('PATH', '')}"
    env["NO_COLOR"] = "1"
    env["FORCE_COLOR"] = "0"
    uid = os.getuid()
    env.setdefault("XDG_RUNTIME_DIR", f"/run/user/{uid}")
    env.setdefault("DBUS_SESSION_BUS_ADDRESS", f"unix:path=/run/user/{uid}/bus")
    return env


@contextlib.contextmanager
def ledger_lock(ledger_path: Path):
    ledger_path.parent.mkdir(parents=True, exist_ok=True)
    lock_path = ledger_path.with_suffix(ledger_path.suffix + ".lock")
    with lock_path.open("a+", encoding="utf-8") as fh:
        fcntl.flock(fh.fileno(), fcntl.LOCK_EX)
        try:
            yield
        finally:
            fcntl.flock(fh.fileno(), fcntl.LOCK_UN)


def load_ledger(ledger_path: Path, enforce_lock: bool = True) -> dict:
    if not ledger_path.exists():
        raise SystemExit(f"LEDGER_NOT_FOUND: {ledger_path}")
    data = json.loads(ledger_path.read_text(encoding="utf-8"))
    tasks = data.get("tasks")
    if not isinstance(tasks, list) or not tasks:
        raise SystemExit(f"LEDGER_EMPTY_OR_INVALID: {ledger_path}")

    ids = [t.get("id") for t in tasks]
    if any(not isinstance(i, str) or not i.strip() for i in ids):
        raise SystemExit("LEDGER_INTEGRITY_ERROR: every task must have a non-empty string id")
    if len(set(ids)) != len(ids):
        raise SystemExit(f"LEDGER_INTEGRITY_ERROR: duplicate task ids in {ledger_path}")

    locked_ids = data.get("locked_ids")
    if enforce_lock and locked_ids is not None:
        if ids != locked_ids:
            missing = sorted(set(locked_ids) - set(ids))
            extra = sorted(set(ids) - set(locked_ids))
            raise SystemExit(
                f"LEDGER_INTEGRITY_ERROR: locked_ids mismatch; missing={missing} extra={extra}"
            )
    return data


def save_json_atomic(path: Path, data: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(f"{path.suffix}.tmp.{os.getpid()}")
    tmp.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    tmp.replace(path)


def save_ledger(ledger_path: Path, data: dict) -> None:
    save_json_atomic(ledger_path, data)


def get_task(data: dict, task_id: str) -> dict:
    for t in data["tasks"]:
        if t["id"] == task_id:
            return t
    raise SystemExit(f"UNKNOWN_TASK: {task_id}")


def git_run(repo_root: Path, args: list[str]) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        ["git", "-c", "core.quotepath=false", *args],
        cwd=str(repo_root),
        text=True,
        capture_output=True,
        stdin=subprocess.DEVNULL,
        check=False,
    )


def collect_diff(repo_root: Path, base_sha: str) -> tuple[str, list[str]]:
    """Collect unified diff from base_sha to working tree (including untracked code/test files)."""
    diff_res = git_run(repo_root, ["diff", "-U15", base_sha])
    if diff_res.returncode != 0:
        raise SystemExit(f"GIT_DIFF_FAILED (base={base_sha}): {(diff_res.stderr or diff_res.stdout).strip()}")
    diff_chunks = [diff_res.stdout or ""]

    changed_files_res = git_run(repo_root, ["diff", "--name-only", "--no-renames", base_sha])
    if changed_files_res.returncode != 0:
        raise SystemExit(
            f"GIT_DIFF_NAMES_FAILED (base={base_sha}): {(changed_files_res.stderr or changed_files_res.stdout).strip()}"
        )
    changed_files = [
        line.strip()
        for line in (changed_files_res.stdout or "").splitlines()
        if line.strip()
    ]

    untracked_res = git_run(repo_root, ["ls-files", "--others", "--exclude-standard"])
    untracked = [
        line.strip()
        for line in (untracked_res.stdout or "").splitlines()
        if line.strip()
        and not any(
            line.strip() == pref.rstrip("/") or line.strip().startswith(pref)
            for pref in IGNORE_UNTRACKED_PREFIXES
        )
    ]

    for rel in untracked:
        fpath = repo_root / rel
        if not fpath.is_file() or fpath.is_symlink():
            continue
        changed_files.append(rel)
        try:
            size = fpath.stat().st_size
            if size > MAX_UNTRACKED_DIFF_BYTES:
                diff_chunks.append(
                    f"diff --git a/{rel} b/{rel}\nnew file mode 100644\n"
                    f"Binary/large untracked file ({size} bytes) omitted\n"
                )
                continue
            raw = fpath.read_bytes()
            if b"\x00" in raw[:8192]:
                diff_chunks.append(
                    f"diff --git a/{rel} b/{rel}\nnew file mode 100644\n"
                    f"Binary files /dev/null and b/{rel} differ\n"
                )
                continue
            content = raw.decode("utf-8", errors="replace")
        except Exception:
            continue
        lines = content.splitlines()
        header = (
            f"diff --git a/{rel} b/{rel}\n"
            f"new file mode 100644\n"
            f"--- /dev/null\n"
            f"+++ b/{rel}\n"
            f"@@ -0,0 +1,{len(lines)} @@\n"
        )
        body = "\n".join(f"+{ln}" for ln in lines)
        diff_chunks.append(header + body + "\n")

    seen: list[str] = []
    for f in changed_files:
        if f not in seen:
            seen.append(f)
    return "".join(diff_chunks), seen


def is_test_file(path: str) -> bool:
    p = path.lower()
    name = Path(p).name
    return (
        "/src/test/" in f"/{p}"
        or "/src/androidtest/" in f"/{p}"
        or name.endswith("test.kt")
        or name.endswith("tests.kt")
        or name.endswith("test.java")
        or name.endswith("_test.rs")
        or p.startswith("tests/")
        or "/tests/" in p
        or name.startswith("test_")
    )


def is_scannable_code_file(path: str) -> bool:
    p = path.lower()
    if p.endswith((".md", ".json", ".txt", ".yaml", ".yml", ".toml", ".svg", ".png", ".webp", ".fst")):
        return False
    return p.endswith((".kt", ".kts", ".java", ".xml", ".rs", ".py", ".sh", ".gradle", ".c", ".cpp", ".h"))


def scan_diff_anti_stub(diff_text: str) -> tuple[bool, list[str]]:
    violations: list[str] = []
    cur_file = ""
    added_code_by_file: dict[str, list[str]] = {}

    for line in diff_text.splitlines():
        if line.startswith("+++ b/"):
            cur_file = line[6:].strip()
            continue
        if line.startswith("+++ "):
            cur_file = ""
            continue
        if not cur_file or not line.startswith("+") or line.startswith("+++"):
            continue
        added = line[1:]
        added_code_by_file.setdefault(cur_file, []).append(added)

        if not is_scannable_code_file(cur_file):
            continue

        in_test = is_test_file(cur_file)
        if in_test:
            for pat in (
                r"@Ignore\b",
                r"\bAssume\.assume(?:True|False)\s*\(\s*(?:false|true)\s*\)",
                r"\bself\.skipTest\s*\(",
                r"@unittest\.skip\b",
                r"@pytest\.mark\.skip\b",
            ):
                if re.search(pat, added):
                    violations.append(f"{cur_file}: test skip/ignore added ({pat}): {added.strip()[:120]}")

        if cur_file.endswith(".rs") and re.search(r"#\[ignore\b", added):
            violations.append(f"{cur_file}: Rust #[ignore] added: {added.strip()[:120]}")

        if cur_file.endswith("AndroidManifest.xml"):
            for perm in (
                "android.permission.INTERNET",
                "android.permission.ACCESS_NETWORK_STATE",
                "android.permission.REQUEST_INSTALL_PACKAGES",
                "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION",
                "android.permission.REQUEST_DELETE_PACKAGES",
            ):
                if perm in added and 'tools:node="remove"' not in added:
                    violations.append(f"{cur_file}: forbidden offline/privacy permission added ({perm}): {added.strip()[:120]}")

        for pat, label in (
            (r"\bTODO\s*\(", "Kotlin TODO() stub"),
            (r"\bNotImplementedError\b", "NotImplementedError"),
            (r"\b(?:unimplemented|todo)!\s*\(", "Rust stub macro"),
            (r"(?:throw\s+(?:new\s+)?(?:UnsupportedOperationException|IllegalStateException|RuntimeException)|panic)\s*\([^)]*not\s+implemented", "not implemented error"),
            (r"(?://|#|/\*|--).*\bnot\s+implemented\b", "not implemented comment"),
        ):
            if re.search(pat, added, re.IGNORECASE):
                violations.append(f"{cur_file}: banned suppression/stub pattern '{label}': {added.strip()[:120]}")

        if not cur_file.endswith((".sh", ".xml")):
            if re.search(r"\b(?:TODO|FIXME)\b", added) or re.search(
                r"(?://|#|/\*|--).*\b(?:todo|fixme)\b", added, re.IGNORECASE
            ):
                violations.append(f"{cur_file}: banned suppression/stub pattern 'TODO/FIXME': {added.strip()[:120]}")

    return len(violations) == 0, violations


def has_test_in_diff(diff_text: str, changed_files: list[str]) -> bool:
    for f in changed_files:
        if is_test_file(f):
            return True
    cur_file = ""
    for line in diff_text.splitlines():
        if line.startswith("+++ b/"):
            cur_file = line[6:].strip()
            continue
        if line.startswith("+++ "):
            cur_file = ""
            continue
        if cur_file.endswith(".rs") and line.startswith("+") and not line.startswith("+++"):
            if re.search(r"#\[(?:tokio::)?test\b", line[1:]):
                return True
    return False


def parse_test_counts(output: str) -> int:
    clean = re.sub(r"\x1b\[[0-9;]*[A-Za-z]", "", output)
    clean = re.sub(r"\r", "", clean)
    total = 0

    # Gradle / JUnit / Robolectric (--info or testLogging): "ClassName > testMethod PASSED"
    gradle_passes = re.findall(r"^\s*\S+\s+>\s+.+\s+PASSED\s*$", clean, flags=re.MULTILINE)
    total += len(gradle_passes)

    # Gradle JUnit summary line: "12 tests completed, 0 failed"
    if not gradle_passes:
        for m in re.finditer(r"\b(\d+)\s+tests?\s+completed,\s*0\s+failed\b", clean):
            total += int(m.group(1))

    # Cargo test: "test result: ok. 14 passed; 0 failed;"
    for m in re.finditer(r"test result:\s+ok\.\s+(\d+)\s+passed;", clean):
        total += int(m.group(1))

    # Python unittest: "Ran 12 tests in 0.45s\n\nOK" or "OK (skipped=2)"
    ok_matches = list(re.finditer(r"^OK(?:\s+\(([^)]*)\))?$", clean, flags=re.MULTILINE))
    if ok_matches:
        ran_total = sum(int(m.group(1)) for m in re.finditer(r"^Ran\s+(\d+)\s+tests?\s+in\s+", clean, flags=re.MULTILINE))
        skipped_total = 0
        for om in ok_matches:
            detail = om.group(1) or ""
            sm = re.search(r"skipped=(\d+)", detail)
            if sm:
                skipped_total += int(sm.group(1))
        total += max(0, ran_total - skipped_total)

    # Pytest: "5 passed in 0.12s"
    for m in re.finditer(r"\b(\d+)\s+passed\b.*\bin\s+[0-9.]+s", clean):
        total += int(m.group(1))

    # Node test runner: "ℹ pass 5" or "# pass 5"
    for m in re.finditer(r"(?:ℹ|#)\s+pass\s+(\d+)", clean):
        total += int(m.group(1))

    return total


def run_verify_cmds(repo_root: Path, cmds: list[str], cmd_timeout: int) -> tuple[int, list[dict], int]:
    results = []
    overall_rc = 0
    total_tests = 0
    env = build_exec_env()

    for cmd in cmds:
        try:
            proc = subprocess.run(
                ["bash", "-lc", cmd],
                cwd=str(repo_root),
                env=env,
                text=True,
                capture_output=True,
                stdin=subprocess.DEVNULL,
                timeout=cmd_timeout,
                check=False,
            )
            rc = proc.returncode
            out = proc.stdout or ""
            err = proc.stderr or ""
        except subprocess.TimeoutExpired as exc:
            rc = 124
            out = (exc.stdout.decode("utf-8", "replace") if isinstance(exc.stdout, bytes) else (exc.stdout or ""))
            err = (exc.stderr.decode("utf-8", "replace") if isinstance(exc.stderr, bytes) else (exc.stderr or ""))
            err = f"COMMAND_TIMED_OUT_AFTER_{cmd_timeout}s\n{err}"

        combined = out + "\n" + err
        passed = parse_test_counts(combined)
        total_tests += passed
        results.append(
            {
                "cmd": cmd,
                "exit_code": rc,
                "tests_parsed": passed,
                "stdout_tail": out[-6000:],
                "stderr_tail": err[-4000:],
            }
        )
        if rc != 0:
            overall_rc = rc
            break
    return overall_rc, results, total_tests


def cmd_lock_ledger(ledger_path: Path) -> int:
    with ledger_lock(ledger_path):
        data = load_ledger(ledger_path, enforce_lock=False)
        errors = []
        for idx, t in enumerate(data["tasks"]):
            tid = t.get("id", f"#{idx}")
            for req in ("id", "title", "spec"):
                if not isinstance(t.get(req), str) or not t[req].strip():
                    errors.append(f"{tid}: missing non-empty '{req}'")
            if not t.get("owner_only") and not isinstance(t.get("verify_cmds", []), list):
                errors.append(f"{tid}: verify_cmds must be a list")
            t.setdefault("status", "PENDING")
            t.setdefault("lane", "default")
            t.setdefault("wave", 1)
            t.setdefault("owner_only", False)
            t.setdefault("requires_test", not t["owner_only"])
            t.setdefault("files", [])
            t.setdefault("verify_cmds", [])
            t.setdefault("commit_sha", "")
            t.setdefault("evidence_path", "")
            t.setdefault("tests_passed", 0)
            t.setdefault("reviewer_verdict", "")
        if errors:
            for e in errors:
                print(f"LOCK_ERROR: {e}", file=sys.stderr)
            return 1
        data["locked_ids"] = [t["id"] for t in data["tasks"]]
        data.setdefault("locked_at", datetime.datetime.now(datetime.timezone.utc).isoformat())
        save_ledger(ledger_path, data)
        print(f"LEDGER_LOCKED count={len(data['locked_ids'])} path={ledger_path}")
        return 0


def cmd_status(ledger_path: Path) -> int:
    data = load_ledger(ledger_path)
    counts: dict[str, int] = {}
    for t in data["tasks"]:
        st = t.get("status", "PENDING")
        counts[st] = counts.get(st, 0) + 1
        print(
            f"{t['id']:<10} | W{t.get('wave',1)} | {t.get('lane','default'):<8} | "
            f"{st:<24} | {(t.get('commit_sha') or '')[:9]:<9} | {t['title'][:55]}"
        )
    print("SUMMARY:", json.dumps(counts, ensure_ascii=False))
    return 0


def cmd_task(ledger_path: Path, repo_root: Path, task_id: str, base_sha: str, cmd_timeout: int) -> int:
    data = load_ledger(ledger_path)
    task = get_task(data, task_id)
    ev_dir = ledger_path.parent / "evidence"
    ev_dir.mkdir(parents=True, exist_ok=True)

    diff_text, changed_files = collect_diff(repo_root, base_sha)
    diff_path = ev_dir / f"{task_id}.diff"
    diff_path.write_text(diff_text, encoding="utf-8")

    anti_stub_ok, violations = scan_diff_anti_stub(diff_text)
    test_present = True if not task.get("requires_test") else has_test_in_diff(diff_text, changed_files)

    gate_failures: list[str] = []
    if not changed_files and not task.get("allow_empty_diff"):
        gate_failures.append("EMPTY_DIFF: no changed or untracked files found against base_sha")
    if not anti_stub_ok:
        gate_failures.extend(violations)
    if not test_present:
        gate_failures.append(f"MISSING_TEST: requires_test=true but no test file changed in diff ({changed_files})")
    if task.get("requires_test") and not task.get("verify_cmds"):
        gate_failures.append("MISSING_VERIFY_CMDS: requires_test=true but verify_cmds is empty")

    cmd_rc, cmd_results, tests_parsed = (0, [], 0)
    if not gate_failures and task.get("verify_cmds"):
        cmd_rc, cmd_results, tests_parsed = run_verify_cmds(repo_root, task["verify_cmds"], cmd_timeout)
        if cmd_rc != 0:
            gate_failures.append(f"VERIFY_CMD_FAILED: exit_code={cmd_rc}")
        elif task.get("requires_test"):
            if tests_parsed <= 0:
                gate_failures.append("ZERO_TESTS_EXECUTED: requires_test=true but parsed test count == 0")
            for c in cmd_results:
                if any(k in c["cmd"] for k in TEST_CMD_MARKERS) and c["tests_parsed"] <= 0:
                    gate_failures.append(f"ZERO_TESTS_IN_CMD: {c['cmd']}")

    gate_exit_code = 0 if not gate_failures else 1
    ev = {
        "task_id": task_id,
        "base_sha": base_sha,
        "repo_root": str(repo_root),
        "timestamp": datetime.datetime.now(datetime.timezone.utc).isoformat(),
        "changed_files": changed_files,
        "diff_path": str(diff_path),
        "anti_stub_ok": anti_stub_ok,
        "test_file_in_diff": test_present,
        "tests_passed": tests_parsed,
        "commands": cmd_results,
        "gate_failures": gate_failures,
        "gate_exit_code": gate_exit_code,
    }
    ev_path = ev_dir / f"{task_id}.json"
    save_json_atomic(ev_path, ev)

    print(
        json.dumps(
            {
                "task_id": task_id,
                "gate_exit_code": gate_exit_code,
                "anti_stub_ok": anti_stub_ok,
                "test_file_in_diff": test_present,
                "tests_passed": tests_parsed,
                "changed_files_count": len(changed_files),
                "gate_failures": gate_failures,
            },
            ensure_ascii=False,
        )
    )
    return gate_exit_code


def cmd_mark_reviewed(ledger_path: Path, repo_root: Path, task_id: str, commit_sha: str, verdict: str) -> int:
    ev_path = ledger_path.parent / "evidence" / f"{task_id}.json"
    if not ev_path.exists():
        raise SystemExit(f"MISSING_EVIDENCE: {ev_path}")
    ev = json.loads(ev_path.read_text(encoding="utf-8"))
    if ev.get("gate_exit_code") != 0:
        raise SystemExit(f"CANNOT_MARK_REVIEWED: gate_exit_code={ev.get('gate_exit_code')}")
    if verdict != "APPROVED":
        raise SystemExit(f"INVALID_VERDICT: expected APPROVED, got {verdict}")

    chk = git_run(repo_root, ["cat-file", "-e", f"{commit_sha}^{{commit}}"])
    if chk.returncode != 0:
        raise SystemExit(f"INVALID_COMMIT_SHA: {commit_sha}")

    with ledger_lock(ledger_path):
        data = load_ledger(ledger_path)
        task = get_task(data, task_id)
        task["status"] = "REVIEW_APPROVED"
        task["commit_sha"] = commit_sha
        task["evidence_path"] = str(ev_path)
        task["tests_passed"] = int(ev.get("tests_passed", 0))
        task["reviewer_verdict"] = verdict
        save_ledger(ledger_path, data)
    print(f"MARKED_REVIEWED {task_id} commit={commit_sha} tests={ev.get('tests_passed', 0)}")
    return 0


def cmd_set_owner_status(ledger_path: Path, repo_root: Path, task_id: str, status: str) -> int:
    if status not in ("OWNER_DEFERRED_BACKED_UP", "OWNER_ACTION"):
        raise SystemExit(f"INVALID_OWNER_STATUS: {status}")
    with ledger_lock(ledger_path):
        data = load_ledger(ledger_path)
        task = get_task(data, task_id)
        if not task.get("owner_only"):
            raise SystemExit(f"REFUSED: {task_id} is not owner_only")
        ev_dir = ledger_path.parent / "evidence"
        ev_dir.mkdir(parents=True, exist_ok=True)
        ev_path = ev_dir / f"{task_id}.json"
        probe_out = {}
        if task.get("live_probe_cmd"):
            try:
                proc = subprocess.run(
                    ["bash", "-lc", task["live_probe_cmd"]],
                    cwd=str(repo_root),
                    env=build_exec_env(),
                    text=True,
                    capture_output=True,
                    stdin=subprocess.DEVNULL,
                    timeout=60,
                    check=False,
                )
                rc = proc.returncode
                out = proc.stdout or ""
                err = proc.stderr or ""
            except subprocess.TimeoutExpired as exc:
                rc = 124
                out = exc.stdout.decode("utf-8", "replace") if isinstance(exc.stdout, bytes) else (exc.stdout or "")
                err = exc.stderr.decode("utf-8", "replace") if isinstance(exc.stderr, bytes) else (exc.stderr or "")
                err = f"COMMAND_TIMED_OUT_AFTER_60s\n{err}"
            probe_out = {
                "cmd": task["live_probe_cmd"],
                "exit_code": rc,
                "stdout_tail": out[-2000:],
                "stderr_tail": err[-2000:],
            }
            if rc != 0:
                raise SystemExit(f"OWNER_BACKUP_PROBE_FAILED {task_id}: {probe_out}")
        ev = {
            "task_id": task_id,
            "owner_only": True,
            "status": status,
            "gate_exit_code": 0,
            "anti_stub_ok": True,
            "live_probe": probe_out or {"exit_code": 0, "note": "owner_action_recorded"},
            "timestamp": datetime.datetime.now(datetime.timezone.utc).isoformat(),
        }
        save_json_atomic(ev_path, ev)
        task["status"] = status
        task["evidence_path"] = str(ev_path)
        task["reviewer_verdict"] = "OWNER_EXCLUSION"
        save_ledger(ledger_path, data)
    print(f"OWNER_STATUS_RECORDED {task_id} status={status}")
    return 0


def cmd_live_probe(ledger_path: Path, repo_root: Path, task_id: str) -> int:
    data = load_ledger(ledger_path)
    task = get_task(data, task_id)
    if task.get("owner_only"):
        raise SystemExit(f"USE_SET_OWNER_STATUS for {task_id}")
    if task.get("status") not in ("REVIEW_APPROVED", "LIVE_VERIFIED"):
        raise SystemExit(f"NOT_REVIEW_APPROVED: {task_id} status={task.get('status')}")
    ev_path = ledger_path.parent / "evidence" / f"{task_id}.json"
    if not ev_path.exists():
        raise SystemExit(f"MISSING_EVIDENCE: {ev_path}")
    ev = json.loads(ev_path.read_text(encoding="utf-8"))
    if ev.get("gate_exit_code") != 0:
        raise SystemExit(f"GATE_NOT_GREEN: {task_id}")

    cmd = task.get("live_probe_cmd")
    if not cmd:
        raise SystemExit(f"NO_LIVE_PROBE_CMD: {task_id}")
    try:
        proc = subprocess.run(
            ["bash", "-lc", cmd],
            cwd=str(repo_root),
            env=build_exec_env(),
            text=True,
            capture_output=True,
            stdin=subprocess.DEVNULL,
            timeout=120,
            check=False,
        )
        rc = proc.returncode
        out = proc.stdout or ""
        err = proc.stderr or ""
    except subprocess.TimeoutExpired as exc:
        rc = 124
        out = exc.stdout.decode("utf-8", "replace") if isinstance(exc.stdout, bytes) else (exc.stdout or "")
        err = exc.stderr.decode("utf-8", "replace") if isinstance(exc.stderr, bytes) else (exc.stderr or "")
        err = f"COMMAND_TIMED_OUT_AFTER_120s\n{err}"

    live_probe_record = {
        "cmd": cmd,
        "exit_code": rc,
        "stdout_tail": out[-4000:],
        "stderr_tail": err[-2000:],
        "timestamp": datetime.datetime.now(datetime.timezone.utc).isoformat(),
    }
    with ledger_lock(ledger_path):
        fresh_ev = json.loads(ev_path.read_text(encoding="utf-8"))
        fresh_ev["live_probe"] = live_probe_record
        save_json_atomic(ev_path, fresh_ev)
        if rc != 0:
            print(json.dumps(live_probe_record, ensure_ascii=False))
            return rc
        fresh = load_ledger(ledger_path)
        fresh_task = get_task(fresh, task_id)
        fresh_task["status"] = "LIVE_VERIFIED"
        save_ledger(ledger_path, fresh)
    print(f"LIVE_VERIFIED {task_id}")
    return 0


def cmd_audit_all(ledger_path: Path, repo_root: Path, require_live: bool) -> int:
    data = load_ledger(ledger_path)
    if data.get("locked_ids") is None:
        print("AUDIT_FAILED: ledger is not locked yet (run --lock-ledger first)")
        return 1

    failures: list[str] = []
    counts = {"LIVE_VERIFIED": 0, "REVIEW_APPROVED": 0, "OWNER": 0}
    print(f"{'ID':<10} | {'Status':<24} | {'Commit':<10} | {'Tests':>5} | {'Reviewer':<15} | {'Live':<4} | Title")
    print("-" * 118)
    for t in data["tasks"]:
        tid = t["id"]
        status = t.get("status", "")
        sha = (t.get("commit_sha") or "")[:9]
        tests = int(t.get("tests_passed") or 0)
        rev = t.get("reviewer_verdict") or ""
        ev_file = Path(t["evidence_path"]) if t.get("evidence_path") else (ledger_path.parent / "evidence" / f"{tid}.json")
        if not ev_file.is_absolute():
            ev_file = repo_root / ev_file
        live_rc = "-"

        if t.get("owner_only"):
            if status not in ("OWNER_DEFERRED_BACKED_UP", "OWNER_ACTION"):
                failures.append(f"{tid}: owner_only status={status} invalid")
            elif not ev_file.exists():
                failures.append(f"{tid}: missing owner evidence file {ev_file}")
            else:
                counts["OWNER"] += 1
            live_rc = "OWN"
        else:
            needs_live = require_live or bool(t.get("live_probe_cmd"))
            expected_statuses = ("LIVE_VERIFIED",) if needs_live else ("REVIEW_APPROVED", "LIVE_VERIFIED")
            if status not in expected_statuses:
                failures.append(f"{tid}: status={status} not in {expected_statuses}")
            if not t.get("commit_sha"):
                failures.append(f"{tid}: missing commit_sha")
            else:
                chk = git_run(repo_root, ["cat-file", "-e", f"{t['commit_sha']}^{{commit}}"])
                if chk.returncode != 0:
                    failures.append(f"{tid}: invalid commit_sha {t['commit_sha']}")
                else:
                    anc = git_run(repo_root, ["merge-base", "--is-ancestor", t["commit_sha"], "HEAD"])
                    if anc.returncode != 0:
                        failures.append(f"{tid}: commit_sha {t['commit_sha']} is NOT an ancestor of HEAD (unmerged)")
            if rev != "APPROVED":
                failures.append(f"{tid}: reviewer_verdict={rev} != APPROVED")
            if not ev_file.exists():
                failures.append(f"{tid}: missing evidence file {ev_file}")
            else:
                ev = json.loads(ev_file.read_text(encoding="utf-8"))
                if ev.get("task_id") != tid:
                    failures.append(f"{tid}: evidence task_id={ev.get('task_id')} mismatch")
                if ev.get("gate_exit_code") != 0 or not ev.get("anti_stub_ok"):
                    failures.append(f"{tid}: evidence gate/anti_stub failed")
                ev_tests = int(ev.get("tests_passed") or 0)
                if ev_tests != tests:
                    failures.append(f"{tid}: tests_passed mismatch (ledger={tests}, evidence={ev_tests})")
                if t.get("requires_test") and tests <= 0:
                    failures.append(f"{tid}: requires_test=true but tests_passed={tests}")
                if needs_live:
                    lp = ev.get("live_probe") or {}
                    live_rc = str(lp.get("exit_code", "MISS"))
                    if lp.get("exit_code") != 0:
                        failures.append(f"{tid}: live_probe exit_code={live_rc}")
                else:
                    live_rc = "N/A"
            if status in counts:
                counts[status] += 1

        print(f"{tid:<10} | {status:<24} | {sha:<10} | {tests:>5} | {rev:<15} | {live_rc:<4} | {t['title'][:40]}")

    print("-" * 118)
    total = len(data["tasks"])
    if failures:
        print(f"AUDIT_FAILED ({len(failures)} issues across {total} tasks):")
        for f in failures:
            print(f"  - {f}")
        return 1
    print(
        f"AUDIT_ALL_PASS: {total}/{total} items accounted for "
        f"(LIVE_VERIFIED={counts['LIVE_VERIFIED']}, REVIEW_APPROVED={counts['REVIEW_APPROVED']}, OWNER={counts['OWNER']})"
    )
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="Kapydo Long-Goal Deterministic Anti-Cheat Gate")
    parser.add_argument("--ledger", default=".artifacts/long-goal/ledger.json", help="Path to ledger.json")
    parser.add_argument("--cwd", default=None, help="Git worktree path to inspect/run commands in")
    parser.add_argument("--cmd-timeout", type=int, default=300, help="Per verify_cmd timeout in seconds")
    parser.add_argument("--lock-ledger", action="store_true", help="Validate and lock task IDs in ledger.json")
    parser.add_argument("--status", action="store_true", help="Print compact status table")
    parser.add_argument("--task", help="Run deterministic gate for task ID")
    parser.add_argument("--base", help="Base git SHA for --task diff")
    parser.add_argument("--mark-reviewed", help="Mark task ID REVIEW_APPROVED after Blind Reviewer approval")
    parser.add_argument("--commit", help="Commit SHA for --mark-reviewed")
    parser.add_argument("--verdict", help="Reviewer verdict (must be APPROVED)")
    parser.add_argument("--set-owner-status", help="Record owner-only task status")
    parser.add_argument("--owner-status", help="OWNER_DEFERRED_BACKED_UP or OWNER_ACTION")
    parser.add_argument("--live-probe", help="Run live_probe_cmd and transition to LIVE_VERIFIED")
    parser.add_argument("--audit-all", action="store_true", help="Enforce N/N locked ledger completion")
    parser.add_argument("--require-live", action="store_true", help="Require LIVE_VERIFIED for every non-owner task")
    args = parser.parse_args()

    repo_root = resolve_repo_root(args.cwd)
    ledger_path = Path(args.ledger)
    if not ledger_path.is_absolute():
        base_for_ledger = repo_root if args.cwd else Path.cwd()
        ledger_path = (base_for_ledger / ledger_path).resolve()

    if args.lock_ledger:
        return cmd_lock_ledger(ledger_path)
    if args.status:
        return cmd_status(ledger_path)
    if args.task:
        if not args.base:
            raise SystemExit("--base is required with --task")
        return cmd_task(ledger_path, repo_root, args.task, args.base, args.cmd_timeout)
    if args.mark_reviewed:
        if not args.commit or not args.verdict:
            raise SystemExit("--commit and --verdict are required with --mark-reviewed")
        return cmd_mark_reviewed(ledger_path, repo_root, args.mark_reviewed, args.commit, args.verdict)
    if args.set_owner_status:
        if not args.owner_status:
            raise SystemExit("--owner-status is required with --set-owner-status")
        return cmd_set_owner_status(ledger_path, repo_root, args.set_owner_status, args.owner_status)
    if args.live_probe:
        return cmd_live_probe(ledger_path, repo_root, args.live_probe)
    if args.audit_all:
        return cmd_audit_all(ledger_path, repo_root, args.require_live)

    parser.print_help()
    return 2


if __name__ == "__main__":
    raise SystemExit(main())
