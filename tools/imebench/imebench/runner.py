"""Benchmark orchestration: one run = several keyboards × suites, every parameter tracked."""
from __future__ import annotations

import datetime as dt
import json
import os
import time
import traceback
from pathlib import Path

from . import keyboards
from .device import FILES, Device
from .metrics import framestats_breakdown

# suite -> list of (phase name, instrumentation args, language it needs or None)
SUITES = {
    "en": [("clean", {"phase": "type", "set": "sentences", "sigma": "0"}, "en"),
           ("noisy", {"phase": "type", "set": "sentences", "sigma": "0.25"}, "en"),
           ("autocorrect", {"phase": "type", "set": "autocorrect"}, "en"),
           ("preserve", {"phase": "type", "set": "preserve"}, "en"),
           ("burst", {"phase": "type", "set": "burst", "sigma": "0", "hold": "25", "gap": "25"}, "en")],
    "vi": [("vi_clean", {"phase": "type", "set": "vi", "sigma": "0"}, "vi"),
           ("vi_noisy", {"phase": "type", "set": "vi", "sigma": "0.2"}, "vi")],
    "show": [("show_warm", {"phase": "show", "n": "15"}, None)],
    "cold": [],  # handled specially (force-stop before each)
}
DEFAULT_SUITES = ["en", "show", "cold"]


class Run:
    def __init__(self, device: Device, out_root: str, label: str = "", run_id: str | None = None, echo: bool = True):
        self.d = device
        self.echo = echo  # False under the MCP server: stdout carries the protocol
        stamp = dt.datetime.now().strftime("%Y%m%d-%H%M%S")
        self.id = run_id or f"{stamp}{('-' + label) if label else ''}"
        self.dir = Path(out_root) / self.id
        self.dir.mkdir(parents=True, exist_ok=True)
        self.manifest = {"id": self.id, "title": label or self.id, "tool": "imebench",
                         "started": dt.datetime.now().isoformat(timespec="seconds"), "status": "running",
                         "device": {}, "keyboards": {}, "log": [], "valid": True}
        self.save()

    # ------------------------------------------------------------------ bookkeeping
    def save(self):
        (self.dir / "manifest.json").write_text(json.dumps(self.manifest, indent=1, ensure_ascii=False))

    def log(self, msg: str):
        line = f"{dt.datetime.now().strftime('%H:%M:%S')} {msg}"
        self.manifest["log"].append(line)
        if self.echo:
            print(line, flush=True)
        self.save()

    def write(self, kb: str, name: str, obj: dict):
        p = self.dir / kb
        p.mkdir(exist_ok=True)
        (p / f"{name}.json").write_text(json.dumps(obj, indent=1, ensure_ascii=False))

    # ------------------------------------------------------------------ phases
    def phase(self, kb: str, pkg: str, name: str, args: dict, track_frames: bool = True) -> dict:
        d = self.d
        d.wake()
        rec: dict = {"phase": name, "params": args, "deviceBefore": d.snapshot(), "procBefore": d.process_stats(pkg)}
        if track_frames:
            d.gfx_reset(pkg)
        t0 = time.time()
        rec["result"] = d.instrument(**args, tag=f"{kb}_{name}")
        rec["wallSeconds"] = time.time() - t0
        rec["procAfter"] = d.process_stats(pkg)
        if track_frames:
            rec["gfx"] = d.gfx(pkg)
            rec["frames"] = framestats_breakdown(d.framestats(pkg))
        rec["deviceAfter"] = d.snapshot()
        b, a = rec["procBefore"], rec["procAfter"]
        if b.get("pid") and b.get("pid") == a.get("pid") and "cpuTicks" in b and "cpuTicks" in a:
            rec["cpuSeconds"] = (a["cpuTicks"] - b["cpuTicks"]) / 100.0
        if "pssKB" in b and "pssKB" in a:
            rec["pssDeltaKB"] = a["pssKB"] - b["pssKB"]
        self.write(kb, name, rec)
        return rec

    def calibrate(self, kb: str) -> dict:
        for attempt in (1, 2):
            cal = self.d.instrument(phase="calib", tag=f"{kb}_calib")
            ver = self.d.instrument(phase="verify", tag=f"{kb}_verify")
            self.write(kb, "calib", {"result": cal, "verify": ver, "attempt": attempt})
            if ver.get("ok"):
                self.d.sh(f"cp {FILES}/keymap.json {FILES}/{kb}_keymap.json")
                return cal
            self.log(f"{kb}: verify failed (attempt {attempt}): {ver.get('bad')}")
        raise RuntimeError(f"{kb}: calibration could not be verified – is the keyboard in a Latin (QWERTY) layout?")

    # ------------------------------------------------------------------ main
    def run(self, keyboard_names: list[str], suites: list[str] | None = None, force_language: bool = False) -> dict:
        suites = suites or DEFAULT_SUITES
        d = self.d
        self.manifest["device"] = d.info()
        self.manifest["suites"] = suites
        original_ime = d.current_ime()
        self.manifest["originalIme"] = original_ime
        self.save()
        d.release_uiautomation()
        try:
            for name in keyboard_names:
                kb, ime, pkg = keyboards.resolve(name)
                k: dict = {"ime": ime, "package": pkg, **d.package_version(pkg), "apkBytes": d.apk_bytes(pkg),
                           "permissions": d.permissions(pkg), "phases": [], "skipped": []}
                self.manifest["keyboards"][kb] = k
                self.log(f"== {kb} ({ime}) {k.get('versionName', '')}")
                d.set_ime(ime); d.wake()
                k["a11y"] = d.instrument(phase="a11y", tag=f"{kb}_a11y")
                self.calibrate(kb)
                lp = d.instrument(phase="langprobe", tag=f"{kb}_lang")
                k["language"] = lp.get("language"); k["langProbe"] = lp
                self.log(f"{kb}: typing language = {k['language']} (w→{lp.get('w')!r}, ten→{lp.get('ten')!r})")
                self.save()
                for s in suites:
                    if s == "cold":
                        for i in (1, 2, 3):
                            d.sh(f"am force-stop {pkg}"); time.sleep(2)
                            self.phase(kb, pkg, f"show_cold{i}", {"phase": "show", "n": "1"}, track_frames=False)
                            k["phases"].append(f"show_cold{i}")
                        continue
                    for pname, args, lang in SUITES[s]:
                        if lang and k["language"] != lang and not force_language:
                            k["skipped"].append({"phase": pname, "reason": f"keyboard types {k['language']}, suite needs {lang}"})
                            self.log(f"{kb}: skip {pname} (language {k['language']} != {lang})")
                            continue
                        self.log(f"{kb}: {pname}")
                        self.phase(kb, pkg, pname, args)
                        k["phases"].append(pname)
                        self.save()
            self.manifest["status"] = "done"
        except Exception as e:
            self.manifest["status"] = "error"
            self.manifest["error"] = f"{e}\n{traceback.format_exc()[-1500:]}"
            self.log(f"ERROR {e}")
        finally:
            try:
                if original_ime:
                    d.set_ime(original_ime)
                    self.log(f"restored default keyboard {original_ime}")
            except Exception as e:
                self.log(f"could not restore keyboard: {e}")
            self.manifest["finished"] = dt.datetime.now().isoformat(timespec="seconds")
            self.save()
        return self.manifest
