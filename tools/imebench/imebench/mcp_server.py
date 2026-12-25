"""Model Context Protocol server for imebench (stdio, newline-delimited JSON-RPC 2.0, no dependencies).

Register it in any MCP client, e.g. Claude Code `.mcp.json`:
  {"mcpServers": {"imebench": {"command": "python3", "args": ["-m", "imebench", "mcp"],
                               "cwd": "tools/imebench", "env": {"IMEBENCH_ADB": "adb"}}}}
Benchmarks take minutes, so `start_run` returns at once; poll `run_status`.
"""
from __future__ import annotations

import io
import json
import sys
import threading
import traceback
from contextlib import redirect_stdout
from pathlib import Path

from . import __version__, keyboards, report
from .cli import DEFAULT_OUT, HERE, install, keyboards_info
from .device import BENCH_PKG, Device
from .runner import DEFAULT_SUITES, SUITES, Run

PROTOCOL = "2025-06-18"
_runs: dict[str, dict] = {}


def _schema(props: dict, required: list[str] | None = None) -> dict:
    return {"type": "object", "properties": props, "required": required or [], "additionalProperties": False}


KB = {"type": "string", "description": f"Preset {sorted(keyboards.PRESETS)} or a full IME id 'pkg/.Service'"}
TOOLS = [
    {"name": "device_info", "description": "Phone model/Android version plus a state snapshot (battery, temperatures, load, free RAM, screen). Call first to confirm ADB works.",
     "inputSchema": _schema({})},
    {"name": "list_keyboards", "description": "Installed keyboards (IMEs) with versions, which are enabled, and the current default.",
     "inputSchema": _schema({})},
    {"name": "install_bench", "description": "Build (if needed) and install the imebench test app on the phone. Required before runs.",
     "inputSchema": _schema({})},
    {"name": "language_probe", "description": "Calibrate a keyboard and report which language it types right now (en / vi / ko). Run before a suite; switch the keyboard's language on the phone if it is not the one you want.",
     "inputSchema": _schema({"keyboard": KB}, ["keyboard"])},
    {"name": "start_run", "description": "Start a benchmark in the background. Suites: " + ", ".join(f"{k} ({', '.join(p[0] for p in v) or 'cold show x3'})" for k, v in SUITES.items()) +
     ". Tracks latency samples, accuracy, autocorrect, InputConnection calls, CPU, RAM, frames/jank, show latency and device state per phase. The phone's default keyboard is restored afterwards.",
     "inputSchema": _schema({"keyboards": {"type": "array", "items": KB, "minItems": 1},
                             "suites": {"type": "array", "items": {"type": "string", "enum": sorted(SUITES)}, "description": f"default {DEFAULT_SUITES}"},
                             "label": {"type": "string"}, "out": {"type": "string", "description": f"results root (default {DEFAULT_OUT})"},
                             "force_language": {"type": "boolean", "description": "run language suites even when the keyboard types another language"}},
                            ["keyboards"])},
    {"name": "run_status", "description": "Status, log tail and run directory of a run started with start_run (omit run_id to list all).",
     "inputSchema": _schema({"run_id": {"type": "string"}})},
    {"name": "run_summary", "description": "Key metrics per keyboard for a finished run directory (JSON).",
     "inputSchema": _schema({"run_dir": {"type": "string"}}, ["run_dir"])},
    {"name": "build_report", "description": "Generate the self-contained HTML report for every run under a results root.",
     "inputSchema": _schema({"root": {"type": "string"}, "out": {"type": "string"}})},
    {"name": "set_keyboard", "description": "Make an IME the phone's default keyboard (e.g. to restore the user's keyboard).",
     "inputSchema": _schema({"keyboard": KB}, ["keyboard"])},
    {"name": "uninstall_bench", "description": "Remove the imebench test app from the phone.", "inputSchema": _schema({})},
]


def _call(d: Device, name: str, a: dict):
    if name == "device_info":
        return {"info": d.info(), "state": d.snapshot(), "benchInstalled": BENCH_PKG in d.sh("pm list packages")}
    if name == "list_keyboards":
        return keyboards_info(d)
    if name == "install_bench":
        return {"result": install(d)}
    if name == "uninstall_bench":
        return {"result": d.run("uninstall", BENCH_PKG).strip()}
    if name == "set_keyboard":
        _, ime, _ = keyboards.resolve(a["keyboard"]); d.set_ime(ime)
        return {"current": d.current_ime()}
    if name == "language_probe":
        orig = d.current_ime()
        _, ime, _ = keyboards.resolve(a["keyboard"])
        try:
            d.release_uiautomation()
            d.set_ime(ime); d.wake(); d.instrument(phase="calib", tag="probe_calib")
            return d.instrument(phase="langprobe", tag="probe_lang")
        finally:
            d.set_ime(orig)
    if name == "start_run":
        r = Run(d, a.get("out") or DEFAULT_OUT, a.get("label", ""), echo=False)
        info = {"run_id": r.id, "dir": str(r.dir), "status": "running"}
        _runs[r.id] = info

        def work():
            try:
                man = r.run(a["keyboards"], a.get("suites") or DEFAULT_SUITES, bool(a.get("force_language")))
                info["status"] = man["status"]
            except Exception as e:  # pragma: no cover
                info["status"] = "error"; info["error"] = str(e)
        threading.Thread(target=work, daemon=True).start()
        return info
    if name == "run_status":
        rid = a.get("run_id")
        if not rid:
            return list(_runs.values())
        info = _runs.get(rid)
        if not info:
            return {"error": f"unknown run {rid}"}
        man = json.loads((Path(info["dir"]) / "manifest.json").read_text())
        return {**info, "status": man.get("status", info["status"]), "log": man.get("log", [])[-15:], "error": man.get("error")}
    if name == "run_summary":
        rd = Path(a["run_dir"])
        man = json.loads((rd / "manifest.json").read_text())
        out = {}
        for kb, meta in man.get("keyboards", {}).items():
            m = report.kb_metrics(rd, kb, meta)
            out[kb] = {k: v for k, v in m.items() if not k.endswith(("Items", "Bad")) and k not in ("icCalls", "frames")}
        return {"status": man.get("status"), "device": man.get("device"), "keyboards": out}
    if name == "build_report":
        root = a.get("root") or str(HERE.parent.parent / "benchmarks")
        out = a.get("out") or str(Path(root) / "index.html")
        report.build_all(root, out)
        return {"report": out}
    raise ValueError(f"unknown tool {name}")


def serve(d: Device | None = None) -> None:
    d = d or Device()
    out = sys.stdout

    def send(msg):
        out.write(json.dumps(msg, ensure_ascii=False) + "\n"); out.flush()

    for line in sys.stdin:
        line = line.strip()
        if not line:
            continue
        try:
            msg = json.loads(line)
        except json.JSONDecodeError:
            send({"jsonrpc": "2.0", "id": None, "error": {"code": -32700, "message": "parse error"}}); continue
        mid, method = msg.get("id"), msg.get("method")
        if mid is None:  # notification
            continue
        try:
            if method == "initialize":
                res = {"protocolVersion": (msg.get("params") or {}).get("protocolVersion", PROTOCOL),
                       "capabilities": {"tools": {"listChanged": False}},
                       "serverInfo": {"name": "imebench", "version": __version__},
                       "instructions": "Benchmark Android keyboards on a phone connected over ADB. Typical flow: device_info → install_bench → "
                                       "list_keyboards → language_probe(each keyboard) → start_run → poll run_status → run_summary / build_report → "
                                       "uninstall_bench. start_run switches the system keyboard and restores the user's default afterwards."}
            elif method == "ping":
                res = {}
            elif method == "tools/list":
                res = {"tools": TOOLS}
            elif method == "tools/call":
                p = msg.get("params") or {}
                buf = io.StringIO()
                try:
                    with redirect_stdout(buf):
                        data = _call(d, p.get("name"), p.get("arguments") or {})
                    res = {"content": [{"type": "text", "text": json.dumps(data, ensure_ascii=False, indent=1, default=str)}], "isError": False}
                except Exception as e:
                    res = {"content": [{"type": "text", "text": f"{e}\n{traceback.format_exc()[-800:]}"}], "isError": True}
            else:
                send({"jsonrpc": "2.0", "id": mid, "error": {"code": -32601, "message": f"method not found: {method}"}}); continue
            send({"jsonrpc": "2.0", "id": mid, "result": res})
        except Exception as e:  # pragma: no cover
            send({"jsonrpc": "2.0", "id": mid, "error": {"code": -32603, "message": str(e)}})
