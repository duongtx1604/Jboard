# Antigravity `run_workflow` script for `jboard-long-goal` (Android + Rust on T8 HDD).
# Features:
# 1. Mandatory worktree preflight (local.properties/keystore.properties + HDD SDK/Gradle/Cargo + PATH) before spawning any agent.
# 2. Parallel domain lanes via isolated temporary git worktrees on HDD (/mnt/hdd/jboard-workspace/lanes).
# 3. Non-blocking subprocess execution (`await ash(...)` via `asyncio.to_thread`) so parallel lanes never stall each other.
# 4. Module-grouped persistent Implementer inside each lane + fresh Blind Reviewer per task with zero Implementer chat history.
# 5. Merge-before-mark-reviewed invariant so unmerged commits can never falsely pass `goal_gate.py --audit-all`.

import asyncio
import datetime
import json
import os
import shlex
import subprocess
from collections import defaultdict
from pathlib import Path

REPO_ROOT = Path(WORKSPACES[0]).resolve()
SCRIPTS_DIR = REPO_ROOT / ".agents" / "skills" / "jboard-long-goal" / "scripts"
PREFLIGHT_SCRIPT = SCRIPTS_DIR / "preflight_worktree.sh"
GATE_SCRIPT = SCRIPTS_DIR / "goal_gate.py"

LEDGER_PATH = Path(args.get("ledger_path", ".artifacts/long-goal/ledger.json"))
if not LEDGER_PATH.is_absolute():
    LEDGER_PATH = (REPO_ROOT / LEDGER_PATH).resolve()
EVIDENCE_DIR = LEDGER_PATH.parent / "evidence"

IMPL_TIMEOUT = int(args.get("impl_timeout", 600))
REVIEW_TIMEOUT = int(args.get("review_timeout", 420))
GATE_TIMEOUT = int(args.get("gate_timeout", 300))
MAX_ROUNDS = int(args.get("max_rounds", 3))
PARALLEL_LANES = bool(args.get("parallel_lanes", True))
AUTO_MERGE_LANES = bool(args.get("auto_merge_lanes", True))
REVIEW_EXISTING = set(args.get("review_existing", []))

LANE_SYMLINKS = (
    "local.properties",
    "keystore.properties",
)

IMPL_SCHEMA = {
    "type": "object",
    "properties": {
        "task_id": {"type": "string"},
        "status": {"type": "string", "enum": ["READY_FOR_GATE", "BLOCKED"]},
        "files_modified": {"type": "array", "items": {"type": "string"}},
        "summary": {"type": "string"},
        "concerns": {"type": "array", "items": {"type": "string"}},
    },
    "required": ["task_id", "status", "files_modified", "summary", "concerns"],
}

REV_SCHEMA = {
    "type": "object",
    "properties": {
        "task_id": {"type": "string"},
        "verdict": {"type": "string", "enum": ["APPROVED", "REJECTED"]},
        "spec_compliant": {"type": "boolean"},
        "no_fake_green": {"type": "boolean"},
        "must_fix": {"type": "array", "items": {"type": "string"}},
        "notes": {"type": "string"},
    },
    "required": ["task_id", "verdict", "spec_compliant", "no_fake_green", "must_fix", "notes"],
}


def exec_env():
    env = dict(os.environ)
    java_home = env.get("JAVA_HOME") or "/mnt/hdd/jboard-workspace/jdk-17"
    android_home = env.get("ANDROID_HOME") or "/mnt/hdd/jboard-workspace/android-sdk"
    env.setdefault("JAVA_HOME", java_home)
    env.setdefault("ANDROID_HOME", android_home)
    env.setdefault("ANDROID_SDK_ROOT", android_home)
    env.setdefault("ANDROID_NDK_HOME", f"{android_home}/ndk/27.2.12479018")
    env.setdefault("GRADLE_USER_HOME", "/mnt/hdd/jboard-workspace/gradle-home")
    env.setdefault("CARGO_TARGET_DIR", "/mnt/hdd/jboard-workspace/cargo-target")
    extra = (
        f"{java_home}/bin:/mnt/hdd/jboard-workspace/tools/bin:/home/jack/.local/bin:/home/jack/.cargo/bin:"
        f"{android_home}/cmdline-tools/latest/bin:{android_home}/build-tools/35.0.0:{android_home}/platform-tools"
    )
    env["PATH"] = f"{extra}:{env.get('PATH', '')}"
    env["NO_COLOR"] = "1"
    env["FORCE_COLOR"] = "0"
    uid = os.getuid()
    env.setdefault("XDG_RUNTIME_DIR", f"/run/user/{uid}")
    env.setdefault("DBUS_SESSION_BUS_ADDRESS", f"unix:path=/run/user/{uid}/bus")
    return env


def sh(cmd, cwd=None, timeout=300):
    try:
        return subprocess.run(
            cmd,
            cwd=str(cwd or REPO_ROOT),
            env=exec_env(),
            text=True,
            capture_output=True,
            stdin=subprocess.DEVNULL,
            timeout=timeout,
            check=False,
        )
    except subprocess.TimeoutExpired as exc:
        out = exc.stdout.decode("utf-8", "replace") if isinstance(exc.stdout, bytes) else (exc.stdout or "")
        err = exc.stderr.decode("utf-8", "replace") if isinstance(exc.stderr, bytes) else (exc.stderr or "")
        return subprocess.CompletedProcess(
            args=cmd,
            returncode=124,
            stdout=out,
            stderr=f"COMMAND_TIMED_OUT_AFTER_{timeout}s\n{err}",
        )


async def ash(cmd, cwd=None, timeout=300):
    return await asyncio.to_thread(sh, cmd, cwd, timeout)


def load_ledger():
    return json.loads(LEDGER_PATH.read_text(encoding="utf-8"))


def find_task(ledger, tid):
    for t in ledger["tasks"]:
        if t["id"] == tid:
            return t
    raise RuntimeError(f"Unknown task_id: {tid}")


def is_ignored_stage_path(rel: str) -> bool:
    ignored = (".artifacts/", ".gradle/", "build/", "app/build/", "rust/jboard-core/target/")
    return rel in ("local.properties", "keystore.properties") or any(
        rel.startswith(p) for p in ignored
    )


async def stage_and_commit(worktree: Path, tid: str, title: str) -> str:
    ev_path = EVIDENCE_DIR / f"{tid}.json"
    ev = json.loads(ev_path.read_text(encoding="utf-8"))
    files = [f for f in ev.get("changed_files", []) if not is_ignored_stage_path(f)]
    if files:
        to_add = []
        to_rm = []
        for f in files:
            fp = worktree / f
            if fp.exists() or fp.is_symlink():
                to_add.append(f)
            else:
                tracked = await ash(["git", "-c", "core.quotepath=false", "ls-files", "--error-unmatch", "--", f], cwd=worktree)
                if tracked.returncode == 0:
                    to_rm.append(f)
        if to_add:
            add = await ash(["git", "-c", "core.quotepath=false", "add", "--", *to_add], cwd=worktree)
            if add.returncode != 0:
                raise RuntimeError(f"git add failed for {tid}: {add.stderr}")
        if to_rm:
            rm = await ash(["git", "-c", "core.quotepath=false", "rm", "-f", "--ignore-unmatch", "--", *to_rm], cwd=worktree)
            if rm.returncode != 0:
                raise RuntimeError(f"git rm failed for {tid}: {rm.stderr}")
    st = await ash(["git", "-c", "core.quotepath=false", "status", "--porcelain"], cwd=worktree)
    staged_lines = [ln for ln in st.stdout.splitlines() if ln and ln[0] != " " and ln[:2] != "??"]
    if not staged_lines:
        return (await ash(["git", "rev-parse", "HEAD"], cwd=worktree)).stdout.strip()
    msg = f"feat(goal): resolve {tid} - {title[:68]}"
    c = await ash(["git", "commit", "-m", msg], cwd=worktree)
    if c.returncode != 0:
        raise RuntimeError(f"git commit failed for {tid}: {c.stdout}\n{c.stderr}")
    return (await ash(["git", "rev-parse", "HEAD"], cwd=worktree)).stdout.strip()


async def mark_reviewed(target_repo: Path, tid: str, commit_sha: str) -> None:
    mark = await ash(
        [
            "python3",
            str(GATE_SCRIPT),
            "--ledger",
            str(LEDGER_PATH),
            "--cwd",
            str(target_repo),
            "--mark-reviewed",
            tid,
            "--commit",
            commit_sha,
            "--verdict",
            "APPROVED",
        ],
        cwd=target_repo,
    )
    if mark.returncode != 0:
        raise RuntimeError(f"{tid} mark-reviewed failed: {mark.stdout}\n{mark.stderr}")


async def cleanup_lane_worktree(wt_dir: Path, branch_name: str, delete_branch: bool = True) -> None:
    for sym in LANE_SYMLINKS:
        p = wt_dir / sym
        if p.is_symlink():
            p.unlink()
    if wt_dir.exists():
        await ash(["git", "worktree", "remove", "--force", str(wt_dir)], cwd=REPO_ROOT)
    if delete_branch:
        await ash(["git", "branch", "-D", branch_name], cwd=REPO_ROOT)


def make_impl_system(worktree: Path) -> str:
    return (
        f"You are a focused Jboard Android + Rust Implementer operating strictly inside worktree `{worktree}`.\n"
        "Non-negotiable rules:\n"
        f"1. ONLY read/edit/test files inside `{worktree}` (ALWAYS use absolute paths under `{worktree}` "
        f"and `cd {shlex.quote(str(worktree))}` before running shell commands — NEVER modify `{REPO_ROOT}` directly!).\n"
        "2. Respect Jboard invariants: 100% offline (NEVER add INTERNET or ACCESS_NETWORK_STATE permissions), "
        "zero GC allocations on Rust hot paths, iOS-accurate EN/VI Telex (w->ư)/KO 2-beolsik behavior, "
        "no secrets/keystores committed, no `git push`/`git commit`/`git stash`, no `@Ignore`/`TODO()`/`#[ignore]`/`unimplemented!()` stubs.\n"
        "3. Bound every shell command with `timeout <N>s ... </dev/null`. Queue heavy Gradle/Cargo commands via `t8-run focused`.\n"
        "4. Run ONLY the targeted fast verify command(s) for this task — do NOT run unrelated full suites.\n"
        "5. Implement EVERY requirement in the spec cleanly with real regression tests, then call `finish`."
    )


def make_rev_system(worktree: Path) -> str:
    return (
        f"You are an independent, skeptical Blind Code Reviewer inspecting worktree `{worktree}`.\n"
        "You have ZERO access to the Implementer's chat and MUST NOT trust self-reports.\n"
        "Rules:\n"
        "1. Read ONLY the task spec, the raw diff file, the deterministic gate evidence JSON, and referenced source files "
        f"under `{worktree}`.\n"
        "2. Verify every single spec requirement is genuinely implemented (no silent skips, stubs, weakened assertions, "
        "SQL/CPU hygiene violations, or regressions).\n"
        "3. Never edit repository files. Return `verdict: APPROVED` ONLY if 100% spec-compliant and genuinely tested; "
        "otherwise return `verdict: REJECTED` with concrete file:line `must_fix` items via `finish`."
    )


def impl_prompt(task: dict, worktree: Path) -> str:
    wt_q = shlex.quote(str(worktree))
    abs_files = []
    for f in task.get("files", []):
        fp = Path(f)
        abs_files.append(str(fp if fp.is_absolute() else (worktree / fp)))
    files = "\n".join(f"- `{p}`" for p in abs_files) or f"- (locate relevant files under `{worktree}`)"
    cmds = "\n".join(f"- `cd {wt_q} && {c}`" for c in task.get("verify_cmds", [])) or "- (none)"
    return (
        f"Task {task['id']}: {task['title']}\n"
        f"Target worktree (ALL edits & commands MUST run here): `{worktree}`\n"
        f"Target files (absolute paths):\n{files}\n\n"
        f"SPEC (satisfy 100%):\n{task['spec']}\n\n"
        f"Fast verify commands (must pass with real tests_passed > 0 when requires_test={task.get('requires_test')}):\n"
        f"{cmds}\n\n"
        "Do NOT commit or push. Verify tests inside the target worktree, then call `finish`."
    )


def review_prompt(task: dict, base_sha: str, round_num: int) -> str:
    tid = task["id"]
    diff_path = EVIDENCE_DIR / f"{tid}.diff"
    ev_path = EVIDENCE_DIR / f"{tid}.json"
    return (
        f"Blind Review Round {round_num} for {tid}: {task['title']}\n"
        f"Base SHA: {base_sha}\n"
        f"SPEC:\n{task['spec']}\n\n"
        f"Inspect:\n- Raw diff: `{diff_path}`\n- Deterministic Gate Evidence: `{ev_path}`\n\n"
        "Verify: (a) 100% spec compliance, (b) `anti_stub_ok == true` & `gate_exit_code == 0`, "
        "(c) real regression tests with `tests_passed > 0` when `requires_test` is true (no fake-green mocks), "
        "(d) correctness, security (no INTERNET/network permissions, Android 13+ EXTRA_IS_SENSITIVE clipboard protection), zero-alloc Rust hygiene, and EN/VI Telex/KO 2-beolsik invariants."
    )


async def run_single_lane(lane_name: str, lane_task_ids: list, worktree: Path, defer_mark_reviewed: bool = False):
    phase(f"Lane [{lane_name}] ({len(lane_task_ids)} tasks)")
    pre = await ash(
        ["bash", str(PREFLIGHT_SCRIPT), "--target", str(worktree), "--fallback-primary", str(REPO_ROOT)],
        cwd=worktree,
        timeout=60,
    )
    if pre.returncode != 0:
        raise RuntimeError(f"Preflight failed in lane {lane_name}: {pre.stdout}\n{pre.stderr}")
    log(f"[{lane_name}] {pre.stdout.strip()}")

    impl_system = make_impl_system(worktree)
    rev_system = make_rev_system(worktree)
    impl_by_group = {}
    lane_results = []
    pending_reviews = []

    ledger_snapshot = load_ledger()
    group_by_tid = {}
    for tid in lane_task_ids:
        t = find_task(ledger_snapshot, tid)
        group_by_tid[tid] = t.get("module_group") or tid

    try:
        for idx, tid in enumerate(lane_task_ids):
            ledger = load_ledger()
            task = find_task(ledger, tid)
            if task.get("owner_only"):
                log(f"[{lane_name}] SKIP {tid} (owner_only)")
                lane_results.append({"id": tid, "status": task.get("status"), "note": "owner_only"})
                continue
            if task.get("status") in ("REVIEW_APPROVED", "LIVE_VERIFIED"):
                log(f"[{lane_name}] SKIP {tid} (already {task.get('status')})")
                lane_results.append({"id": tid, "status": task.get("status"), "commit": task.get("commit_sha")})
                continue

            base_sha = (await ash(["git", "rev-parse", "HEAD"], cwd=worktree)).stdout.strip()
            group_key = group_by_tid[tid]
            log(f"[{lane_name}/{tid}] start base={base_sha[:9]} group={group_key}")

            impl = impl_by_group.get(group_key)
            if tid in REVIEW_EXISTING:
                log(f"[{lane_name}/{tid}] resuming existing edits straight to Gate + Blind Reviewer")
            else:
                if impl is None:
                    impl = agent(prompt=impl_system, role=f"Impl {lane_name}:{group_key}")
                    impl_by_group[group_key] = impl
                impl_res = await asyncio.wait_for(impl(impl_prompt(task, worktree), IMPL_SCHEMA), timeout=IMPL_TIMEOUT)
                if impl_res["status"] == "BLOCKED":
                    raise RuntimeError(f"{tid} implementer blocked: {impl_res['concerns']}")

            rev = None
            approved = False
            last_reason = ""
            outer_gate_timeout = max(1, len(task.get("verify_cmds") or [])) * GATE_TIMEOUT + 60
            try:
                for round_num in range(1, MAX_ROUNDS + 1):
                    gate_proc = await ash(
                        [
                            "python3",
                            str(GATE_SCRIPT),
                            "--ledger",
                            str(LEDGER_PATH),
                            "--cwd",
                            str(worktree),
                            "--cmd-timeout",
                            str(GATE_TIMEOUT),
                            "--task",
                            tid,
                            "--base",
                            base_sha,
                        ],
                        cwd=worktree,
                        timeout=outer_gate_timeout,
                    )
                    ev_path = EVIDENCE_DIR / f"{tid}.json"
                    ev_data = json.loads(ev_path.read_text(encoding="utf-8")) if ev_path.exists() else {}
                    if gate_proc.returncode != 0:
                        failures = ev_data.get("gate_failures") or [gate_proc.stderr.strip() or f"exit={gate_proc.returncode}"]
                        last_reason = f"GATE FAILED R{round_num}: {failures}"
                        log(f"[{lane_name}/{tid}] {last_reason}")
                        if round_num == MAX_ROUNDS:
                            raise RuntimeError(f"{tid} failed gate {MAX_ROUNDS} times: {last_reason}")
                        cmd_tails = [
                            {
                                "cmd": c.get("cmd"),
                                "rc": c.get("exit_code"),
                                "stdout": c.get("stdout_tail", "")[-1500:],
                                "stderr": c.get("stderr_tail", "")[-1500:],
                            }
                            for c in ev_data.get("commands", [])
                        ]
                        fix_msg = (
                            f"Task {tid} Deterministic Gate REJECTED R{round_num}.\n"
                            f"Target worktree: `{worktree}`\n"
                            f"Failures: {json.dumps(failures, ensure_ascii=False)}\n"
                            f"Outputs: {json.dumps(cmd_tails, ensure_ascii=False)}\n"
                            "Fix every failure genuinely (no stubs/skips) inside the target worktree and call `finish`."
                        )
                        if impl is None:
                            impl = agent(prompt=impl_system, role=f"Impl {lane_name}:{group_key}")
                            impl_by_group[group_key] = impl
                        impl_res = await asyncio.wait_for(impl(fix_msg, IMPL_SCHEMA), timeout=IMPL_TIMEOUT)
                        if impl_res["status"] == "BLOCKED":
                            raise RuntimeError(f"{tid} implementer blocked on gate fix: {impl_res['concerns']}")
                        continue

                    log(f"[{lane_name}/{tid}] Gate PASS R{round_num} (tests={ev_data.get('tests_passed')}); running Blind Reviewer")
                    if rev is None:
                        rev = agent(prompt=rev_system, role=f"Blind Reviewer {tid}")
                    rev_res = await asyncio.wait_for(rev(review_prompt(task, base_sha, round_num), REV_SCHEMA), timeout=REVIEW_TIMEOUT)
                    log(
                        f"[{lane_name}/{tid}] Reviewer R{round_num}: verdict={rev_res['verdict']} "
                        f"spec={rev_res['spec_compliant']} no_fake={rev_res['no_fake_green']} must_fix={len(rev_res['must_fix'])}"
                    )

                    if (
                        rev_res["verdict"] == "APPROVED"
                        and rev_res["spec_compliant"]
                        and rev_res["no_fake_green"]
                        and not rev_res["must_fix"]
                    ):
                        approved = True
                        break

                    last_reason = f"REVIEWER REJECTED R{round_num}: {rev_res['must_fix']}"
                    if round_num == MAX_ROUNDS:
                        raise RuntimeError(f"{tid} failed Blind Reviewer {MAX_ROUNDS} times: {last_reason}")
                    fix_msg = (
                        f"Task {tid} Blind Reviewer REJECTED R{round_num}.\n"
                        f"Target worktree: `{worktree}`\n"
                        f"MUST FIX:\n" + "\n".join(f"- {m}" for m in rev_res["must_fix"]) + "\n"
                        f"Notes: {rev_res['notes']}\n\nFix every item cleanly inside `{worktree}`, re-run targeted tests, and call `finish`."
                    )
                    if impl is None:
                        impl = agent(prompt=impl_system, role=f"Impl {lane_name}:{group_key}")
                        impl_by_group[group_key] = impl
                    impl_res = await asyncio.wait_for(impl(fix_msg, IMPL_SCHEMA), timeout=IMPL_TIMEOUT)
                    if impl_res["status"] == "BLOCKED":
                        raise RuntimeError(f"{tid} implementer blocked on review fix: {impl_res['concerns']}")
            finally:
                if rev is not None:
                    del rev

            if not approved:
                raise RuntimeError(f"{tid} unapproved: {last_reason}")

            commit_sha = await stage_and_commit(worktree, tid, task["title"])
            if defer_mark_reviewed:
                pending_reviews.append({"task_id": tid, "commit_sha": commit_sha})
                log(f"[{lane_name}/{tid}] COMMITTED_FOR_MERGE commit={commit_sha[:9]}")
                lane_results.append({"id": tid, "status": "COMMITTED_FOR_MERGE", "commit_sha": commit_sha})
            else:
                await mark_reviewed(worktree, tid, commit_sha)
                log(f"[{lane_name}/{tid}] REVIEW_APPROVED commit={commit_sha[:9]}")
                lane_results.append({"id": tid, "status": "REVIEW_APPROVED", "commit_sha": commit_sha})

            # Release group implementer as soon as no later task in this lane reuses the same module_group.
            remaining_groups = {group_by_tid[later] for later in lane_task_ids[idx + 1 :]}
            if group_key in impl_by_group and group_key not in remaining_groups:
                del impl_by_group[group_key]
    finally:
        for grp in list(impl_by_group.keys()):
            del impl_by_group[grp]

    return {
        "lane": lane_name,
        "worktree": str(worktree),
        "results": lane_results,
        "pending_reviews": pending_reviews,
    }


async def run_lane_isolated(lane_name: str, tids: list, wt_dir: Path, branch_name: str):
    try:
        out = await run_single_lane(lane_name, tids, wt_dir, defer_mark_reviewed=AUTO_MERGE_LANES)
        return {"ok": True, "lane": lane_name, "branch": branch_name, "worktree": str(wt_dir), "output": out}
    except Exception as exc:
        return {"ok": False, "lane": lane_name, "branch": branch_name, "worktree": str(wt_dir), "error": str(exc) or repr(exc)}


async def run_lanes():
    phase("Preflight & Ledger Selection")
    pre = await ash(["bash", str(PREFLIGHT_SCRIPT), "--target", str(REPO_ROOT)], cwd=REPO_ROOT, timeout=60)
    if pre.returncode != 0:
        raise RuntimeError(f"Primary worktree preflight failed: {pre.stdout}\n{pre.stderr}")
    log(pre.stdout.strip())

    ledger = load_ledger()
    wave_filter = args.get("wave")
    explicit_ids = args.get("task_ids")
    if explicit_ids:
        selected = [find_task(ledger, tid) for tid in explicit_ids]
    else:
        selected = [
            t for t in ledger["tasks"]
            if (wave_filter is None or t.get("wave") == wave_filter)
            and not t.get("owner_only")
            and t.get("status") not in ("REVIEW_APPROVED", "LIVE_VERIFIED")
        ]

    if not selected:
        log("No pending tasks matched selection.")
        print(json.dumps({"completed": [], "note": "nothing_pending"}))
        return

    lanes_map = defaultdict(list)
    for t in selected:
        lanes_map[t.get("lane") or "default"].append(t["id"])
    lane_items = list(lanes_map.items())

    if not PARALLEL_LANES or len(lane_items) == 1:
        lane_name, tids = (lane_items[0] if len(lane_items) == 1 else ("single", [t["id"] for t in selected]))
        out = await run_single_lane(lane_name, tids, REPO_ROOT, defer_mark_reviewed=False)
        print(json.dumps({"mode": "single", "lanes": [out]}, indent=2, ensure_ascii=False))
        return

    # Guard: REPO_ROOT must have clean tracked state before branching/merging parallel lanes.
    dirty_before = (await ash(["git", "status", "--porcelain", "--untracked-files=no"], cwd=REPO_ROOT)).stdout.strip()
    if dirty_before:
        raise RuntimeError(
            f"REPO_ROOT has uncommitted tracked edits before parallel lane launch; commit or clean first:\n{dirty_before}"
        )

    # Parallel lanes live OUTSIDE REPO_ROOT on HDD (/mnt/hdd/jboard-workspace/lanes) to avoid T8 SSD/tmpfs exhaustion.
    run_tag = datetime.datetime.now(datetime.timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    lanes_root = Path("/mnt/hdd/jboard-workspace/lanes") / run_tag
    lanes_root.mkdir(parents=True, exist_ok=True)
    base_head = (await ash(["git", "rev-parse", "HEAD"], cwd=REPO_ROOT)).stdout.strip()
    created_lanes = []
    used_safe_names = set()

    try:
        for lane_name, tids in lane_items:
            raw_safe = "".join(ch if ch.isalnum() or ch in "-_" else "-" for ch in lane_name).strip("-") or "lane"
            safe_lane = raw_safe
            suffix = 2
            while safe_lane in used_safe_names:
                safe_lane = f"{raw_safe}-{suffix}"
                suffix += 1
            used_safe_names.add(safe_lane)

            branch_name = f"lane/{run_tag}/{safe_lane}"
            wt_dir = lanes_root / safe_lane
            mk = await ash(["git", "worktree", "add", "-b", branch_name, str(wt_dir), base_head], cwd=REPO_ROOT)
            if mk.returncode != 0:
                raise RuntimeError(f"git worktree add failed for lane {lane_name}: {mk.stderr}")
            created_lanes.append((lane_name, tids, wt_dir, branch_name))
    except Exception:
        for _ln, _tids, wt_dir, branch_name in created_lanes:
            await cleanup_lane_worktree(wt_dir, branch_name, delete_branch=True)
        await ash(["git", "worktree", "prune"], cwd=REPO_ROOT)
        raise

    lane_outcomes = await parallel(
        created_lanes,
        lambda item: run_lane_isolated(item[0], item[1], item[2], item[3]),
    )

    # Verify no child agent leaked tracked edits directly into REPO_ROOT.
    dirty_after = (await ash(["git", "status", "--porcelain", "--untracked-files=no"], cwd=REPO_ROOT)).stdout.strip()
    if dirty_after:
        raise RuntimeError(
            f"ISOLATION_VIOLATION: parallel lane agent modified REPO_ROOT directly:\n{dirty_after}\n"
            f"Lane worktrees preserved under {lanes_root}."
        )

    merge_summary = []
    failed_lanes = []
    succeeded_outputs = []

    if AUTO_MERGE_LANES:
        phase("Merge Parallel Lanes, Mark Reviewed & Cleanup")
    for res in lane_outcomes:
        lane_name = res["lane"]
        branch_name = res["branch"]
        wt_dir = Path(res["worktree"])
        if not res["ok"]:
            failed_lanes.append({"lane": lane_name, "worktree": str(wt_dir), "error": res["error"]})
            log(f"[{lane_name}] FAILED (worktree preserved at {wt_dir}): {res['error']}")
            continue

        lane_out = res["output"]
        if AUTO_MERGE_LANES:
            m = await ash(
                ["git", "merge", "--no-ff", branch_name, "-m", f"merge(goal): integrate lane {lane_name}"],
                cwd=REPO_ROOT,
            )
            if m.returncode != 0:
                await ash(["git", "merge", "--abort"], cwd=REPO_ROOT)
                failed_lanes.append(
                    {
                        "lane": lane_name,
                        "worktree": str(wt_dir),
                        "error": f"Merge conflict integrating {branch_name}: {(m.stdout + m.stderr).strip()}",
                    }
                )
                continue
            for item in lane_out.get("pending_reviews", []):
                await mark_reviewed(REPO_ROOT, item["task_id"], item["commit_sha"])
                log(f"[{lane_name}/{item['task_id']}] REVIEW_APPROVED (merged) commit={item['commit_sha'][:9]}")
            for r in lane_out.get("results", []):
                if r.get("status") == "COMMITTED_FOR_MERGE":
                    r["status"] = "REVIEW_APPROVED"
            merge_summary.append({"lane": lane_name, "branch": branch_name, "merged": True})
            await cleanup_lane_worktree(wt_dir, branch_name, delete_branch=True)
        succeeded_outputs.append(lane_out)

    await ash(["git", "worktree", "prune"], cwd=REPO_ROOT)

    summary_payload = {
        "mode": "parallel",
        "lanes": succeeded_outputs,
        "merged": merge_summary,
        "failed": failed_lanes,
    }
    print(json.dumps(summary_payload, indent=2, ensure_ascii=False))
    if failed_lanes:
        raise RuntimeError(
            f"{len(failed_lanes)} lane(s) failed; succeeded lanes merged & marked reviewed. "
            f"Inspect failed worktrees under {lanes_root}: {json.dumps(failed_lanes, ensure_ascii=False)}"
        )


await run_lanes()
