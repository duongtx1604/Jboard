"""Command line: python -m imebench <command> … (run from tools/imebench)."""
from __future__ import annotations

import argparse
import json
import subprocess
import sys
from pathlib import Path

from . import keyboards, report
from .device import BENCH_PKG, Device
from .runner import DEFAULT_SUITES, SUITES, Run

HERE = Path(__file__).resolve().parent.parent
APK = HERE / "android" / "imebench.apk"
DEFAULT_OUT = str(HERE.parent.parent / "benchmarks" / "runs")


def build_apk() -> str:
    p = subprocess.run(["bash", str(HERE / "android" / "build.sh")], capture_output=True, text=True)
    if p.returncode != 0 or not APK.exists():
        raise RuntimeError("imebench APK build failed:\n" + (p.stdout + p.stderr)[-1500:])
    return str(APK)


def install(d: Device) -> str:
    if not APK.exists():
        build_apk()
    return d.install(str(APK)).strip().splitlines()[-1]


def keyboards_info(d: Device) -> dict:
    enabled = d.enabled_imes()
    out = {"current": d.current_ime(), "enabled": enabled, "presets": keyboards.PRESETS, "installed": {}}
    for ime in d.all_imes():
        pkg = ime.split("/")[0]
        out["installed"][ime] = {**d.package_version(pkg), "enabled": ime in enabled}
    return out


def main(argv=None):
    ap = argparse.ArgumentParser(prog="imebench", description="Benchmark Android keyboards on a real phone over ADB.")
    ap.add_argument("--adb", help="adb command or wrapper (env IMEBENCH_ADB)")
    ap.add_argument("--serial", help="device serial (env IMEBENCH_SERIAL)")
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("build", help="build the imebench APK (raw SDK tools)")
    sub.add_parser("install", help="install (and build if needed) the imebench APK")
    sub.add_parser("uninstall", help="remove the imebench APK from the phone")
    sub.add_parser("device", help="device info + current state snapshot")
    sub.add_parser("keyboards", help="installed / enabled keyboards and versions")
    p = sub.add_parser("langprobe", help="which language a keyboard types right now (calibrates first)")
    p.add_argument("keyboard")
    p = sub.add_parser("run", help="run a benchmark")
    p.add_argument("keyboards", nargs="+", help=f"preset names {sorted(keyboards.PRESETS)} or IME ids")
    p.add_argument("--suites", default=",".join(DEFAULT_SUITES), help=f"comma list of {sorted(SUITES)}")
    p.add_argument("--label", default="")
    p.add_argument("--out", default=DEFAULT_OUT)
    p.add_argument("--force-language", action="store_true", help="run suites even if the typing language differs")
    p = sub.add_parser("report", help="build the HTML report")
    p.add_argument("--root", default=str(HERE.parent.parent / "benchmarks"))
    p.add_argument("--out", default=None)
    p = sub.add_parser("trace", help="Perfetto trace of one typing phase + main-thread analysis")
    p.add_argument("keyboard"); p.add_argument("--out", default="imebench.pftrace"); p.add_argument("--seconds", type=int, default=40)
    sub.add_parser("mcp", help="run the MCP server on stdio")
    a = ap.parse_args(argv)
    d = Device(**{k: v for k, v in (("adb", a.adb), ("serial", a.serial)) if v})
    pr = lambda o: print(json.dumps(o, indent=1, ensure_ascii=False))
    if a.cmd == "build":
        print(build_apk())
    elif a.cmd == "install":
        print(install(d))
    elif a.cmd == "uninstall":
        print(d.run("uninstall", BENCH_PKG).strip())
    elif a.cmd == "device":
        pr({"info": d.info(), "state": d.snapshot()})
    elif a.cmd == "keyboards":
        pr(keyboards_info(d))
    elif a.cmd == "langprobe":
        orig = d.current_ime()
        _, ime, _ = keyboards.resolve(a.keyboard)
        try:
            d.release_uiautomation()
            d.set_ime(ime); d.wake(); d.instrument(phase="calib", tag="probe_calib")
            pr(d.instrument(phase="langprobe", tag="probe_lang"))
        finally:
            d.set_ime(orig)
    elif a.cmd == "run":
        r = Run(d, a.out, a.label)
        man = r.run(a.keyboards, [s.strip() for s in a.suites.split(",") if s.strip()], a.force_language)
        print(f"run dir: {r.dir}  status: {man['status']}")
    elif a.cmd == "report":
        out = a.out or str(Path(a.root) / "index.html")
        print("\n".join(report.build_all(a.root, out)))
    elif a.cmd == "trace":
        from . import perfetto_trace
        _, _, pkg = keyboards.resolve(a.keyboard)
        orig = d.current_ime()
        try:
            path = perfetto_trace.capture(d, a.keyboard, a.out, seconds=a.seconds)
        finally:
            d.set_ime(orig)
        try:
            pr(perfetto_trace.analyze(path, pkg))
        except ImportError:
            print(f"trace saved to {path} (pip install perfetto to analyse)")
    elif a.cmd == "mcp":
        from .mcp_server import serve
        serve(d)
    else:
        ap.error("unknown command")


if __name__ == "__main__":
    sys.exit(main())
