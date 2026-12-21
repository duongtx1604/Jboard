"""ADB access and device-state snapshots (no third-party dependencies)."""
from __future__ import annotations

import json
import os
import re
import shlex
import subprocess
import time
from dataclasses import dataclass, field

BENCH_PKG = "com.jboard.imebench"
FILES = f"/sdcard/Android/data/{BENCH_PKG}/files"


@dataclass
class Device:
    """One phone. `adb` may be a wrapper script (e.g. one that pins the serial)."""
    adb: str = field(default_factory=lambda: os.environ.get("IMEBENCH_ADB", "adb"))
    serial: str | None = field(default_factory=lambda: os.environ.get("IMEBENCH_SERIAL") or None)

    def _cmd(self, *args: str) -> list[str]:
        base = shlex.split(self.adb)
        if self.serial:
            base += ["-s", self.serial]
        return base + list(args)

    def run(self, *args: str, timeout: float = 600, check: bool = False) -> str:
        p = subprocess.run(self._cmd(*args), capture_output=True, text=True, timeout=timeout)
        if check and p.returncode != 0:
            raise RuntimeError(f"adb {' '.join(args)} failed: {p.stderr.strip() or p.stdout.strip()}")
        return p.stdout

    def sh(self, cmd: str, timeout: float = 600) -> str:
        return self.run("shell", cmd, timeout=timeout).replace("\r", "")

    def push(self, local: str, remote: str) -> None:
        self.run("push", local, remote, check=True)

    def pull_text(self, remote: str) -> str:
        return self.sh(f"cat {shlex.quote(remote)}")

    def install(self, apk: str) -> str:
        return self.run("install", "-r", apk, timeout=300)

    # ---------------------------------------------------------------- IMEs
    def current_ime(self) -> str:
        return self.sh("settings get secure default_input_method").strip()

    def enabled_imes(self) -> list[str]:
        return [l.strip() for l in self.sh("ime list -s").splitlines() if l.strip()]

    def all_imes(self) -> list[str]:
        return [l.strip() for l in self.sh("ime list -a -s").splitlines() if l.strip()]

    def set_ime(self, ime: str) -> None:
        self.sh(f"ime enable {ime} >/dev/null; ime set {ime}")
        time.sleep(2)

    def package_version(self, pkg: str) -> dict:
        out = self.sh(f"dumpsys package {pkg} | grep -m3 -E 'versionName|versionCode|lastUpdateTime'")
        d = {}
        for k in ("versionName", "versionCode", "lastUpdateTime"):
            m = re.search(k + r"=(\S+(?: \S+)?)", out)
            if m:
                d[k] = m.group(1).split(" minSdk")[0]
        return d

    def apk_bytes(self, pkg: str) -> int:
        total = 0
        for line in self.sh(f"pm path {pkg}").splitlines():
            p = line.replace("package:", "").strip()
            if p:
                s = self.sh(f"stat -c %s {p}").strip()
                total += int(s) if s.isdigit() else 0
        return total

    def permissions(self, pkg: str) -> list[str]:
        out = self.sh(f"dumpsys package {pkg}")
        m = re.search(r"requested permissions:\n((?:\s+\S+\n)+)", out)
        return [l.strip().split(":")[0] for l in m.group(1).splitlines()] if m else []

    # ---------------------------------------------------------------- state
    def is_awake(self) -> bool:
        return "Awake" in self.sh("dumpsys power | grep -m1 mWakefulness=")

    def wake(self) -> None:
        if self.is_awake():
            return
        self.sh("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
        deadline = time.monotonic() + 1.2
        while time.monotonic() < deadline:
            if self.is_awake():
                return
            time.sleep(0.1)

    def release_uiautomation(self) -> None:
        """Best-effort release of lingering UiAutomation agent servers before instrumentation."""
        try:
            self.sh(
                "pids=$(ps -A -o PID,ARGS 2>/dev/null | awk '"
                'NR>1 && $1~/^[0-9]+$/ && $2~/(^|\\/)app_process(32|64)?$/ '
                '{for(i=3;i<=NF;i++) if($i=="com.bizbox.boxagent.Server" || $i=="com.pixel5remote.Server") {print $1; break}}'
                "'); "
                'for p in $pids; do kill "$p" 2>/dev/null || true; done; '
                '[ -n "$pids" ] && sleep 0.2 || true',
                timeout=15,
            )
        except Exception:
            pass

    def info(self) -> dict:
        g = lambda p: self.sh(f"getprop {p}").strip()
        size = self.sh("wm size").strip().splitlines()
        return {"model": g("ro.product.model"), "manufacturer": g("ro.product.manufacturer"),
                "android": g("ro.build.version.release"), "sdk": g("ro.build.version.sdk"),
                "build": g("ro.build.display.id"), "screen": size[-1].split(":")[-1].strip() if size else "",
                "density": self.sh("wm density").strip().splitlines()[-1].split(":")[-1].strip()}

    def snapshot(self) -> dict:
        """Everything that can skew a measurement: heat, battery, load, memory, screen."""
        raw = self.sh(
            "cat /proc/loadavg; echo @@; grep -E 'MemAvailable|MemTotal' /proc/meminfo; echo @@; "
            "dumpsys battery | grep -E ' level:| temperature:| status:| AC powered:| USB powered:'; echo @@; "
            "for z in /sys/class/thermal/thermal_zone*; do echo \"$(cat $z/type 2>/dev/null) $(cat $z/temp 2>/dev/null)\"; done; echo @@; "
            "dumpsys power | grep -m1 mWakefulness=")
        parts = raw.split("@@")
        snap: dict = {"t": time.time()}
        try:
            la = parts[0].split()
            snap["load1"], snap["load5"] = float(la[0]), float(la[1])
            mem = dict(re.findall(r"(\w+):\s+(\d+)", parts[1]))
            snap["memAvailableMB"] = int(mem.get("MemAvailable", 0)) // 1024
            bat = dict((k.strip(), v.strip()) for k, v in re.findall(r"\s*([\w ]+):\s*(\S+)", parts[2]))
            snap["batteryLevel"] = int(bat.get("level", -1))
            snap["batteryTempC"] = int(bat.get("temperature", 0)) / 10.0
            temps = []
            for line in parts[3].splitlines():
                bits = line.split()
                if len(bits) == 2 and bits[1].lstrip("-").isdigit():
                    v = int(bits[1]); v = v / 1000.0 if abs(v) > 1000 else float(v)
                    if 0 < v < 150:
                        temps.append((bits[0], v))
            if temps:
                hot = max(temps, key=lambda x: x[1])
                snap["thermalMaxC"], snap["thermalMaxZone"] = hot[1], hot[0]
                cpu = [v for n, v in temps if "cpu" in n.lower() or "ap" == n.lower()]
                if cpu:
                    snap["cpuTempMaxC"] = max(cpu)
            snap["wakefulness"] = parts[4].split("=")[-1].strip()
        except Exception as e:  # never fail a run because of a snapshot
            snap["error"] = str(e)
        return snap

    def process_stats(self, pkg: str) -> dict:
        pid = self.sh(f"pidof {pkg}").strip().split(" ")[0]
        d: dict = {"pid": pid}
        if not pid:
            return d
        st = self.sh(f"cat /proc/{pid}/stat").split()
        if len(st) > 15:
            d["cpuTicks"] = int(st[13]) + int(st[14])
            d["threads"] = int(st[19]) if len(st) > 19 else None
        m = re.search(r"TOTAL PSS:\s+(\d+).*?TOTAL RSS:\s+(\d+)", self.sh(f"dumpsys meminfo {pkg}"), re.S)
        if m:
            d["pssKB"], d["rssKB"] = int(m.group(1)), int(m.group(2))
        return d

    def gfx_reset(self, pkg: str) -> None:
        self.sh(f"dumpsys gfxinfo {pkg} reset")

    def gfx(self, pkg: str) -> dict:
        from .metrics import parse_gfxinfo
        return parse_gfxinfo(self.sh(f"dumpsys gfxinfo {pkg}"))

    def framestats(self, pkg: str) -> str:
        return self.sh(f"dumpsys gfxinfo {pkg} framestats")

    # ---------------------------------------------------------------- bench app
    def instrument(self, **args: str) -> dict:
        """Runs one imebench phase; returns its JSON result."""
        tag = args.get("tag", args.get("phase", "phase"))
        extra = " ".join(f"-e {k} {shlex.quote(str(v))}" for k, v in args.items())
        out = self.sh(f"am instrument -w {extra} {BENCH_PKG}/.Bench", timeout=3600)
        m = re.search(r"result=(\S+)", out)
        if not m or m.group(1) != "ok":
            raise RuntimeError(f"phase {args.get('phase')} failed: {out.strip()[-400:]}")
        txt = self.pull_text(f"{FILES}/{tag}.json")
        return json.loads(txt)
