"""Parsing and statistics helpers."""
from __future__ import annotations

import re
import statistics


def pct(values, q):
    v = sorted(values)
    if not v:
        return None
    return v[min(len(v) - 1, int(len(v) * q))]


def summary(values) -> dict:
    v = [x for x in values if x is not None]
    if not v:
        return {"n": 0}
    return {"n": len(v), "mean": statistics.fmean(v), "p50": statistics.median(v), "p90": pct(v, .9), "p99": pct(v, .99), "max": max(v)}


def parse_gfxinfo(text: str) -> dict:
    out: dict = {}
    m = re.search(r"Total frames rendered: (\d+)", text); out["frames"] = int(m.group(1)) if m else None
    m = re.search(r"Janky frames: (\d+) \(([\d.]+)%\)", text)
    if m:
        out["janky"], out["jankyPct"] = int(m.group(1)), float(m.group(2))
    for q in ("50th", "90th", "95th", "99th"):
        m = re.search(q + r" percentile: (\d+)ms", text); out[f"p{q[:2]}Ms"] = int(m.group(1)) if m else None
    for k, pat in (("slowUiThread", r"Number Slow UI thread: (\d+)"), ("slowBitmapUploads", r"Number Slow bitmap uploads: (\d+)"),
                   ("slowDraw", r"Number Slow issue draw commands: (\d+)"), ("frameDeadlineMissed", r"Number Frame deadline missed: (\d+)")):
        m = re.search(pat, text); out[k] = int(m.group(1)) if m else None
    return out


STAGES = [("input", "HandleInputStart", "AnimationStart"), ("animation", "AnimationStart", "PerformTraversalsStart"),
          ("layout", "PerformTraversalsStart", "DrawStart"), ("draw", "DrawStart", "SyncQueued"),
          ("sync", "SyncStart", "IssueDrawCommandsStart"), ("gpu", "IssueDrawCommandsStart", "FrameCompleted")]


def framestats_breakdown(text: str) -> dict:
    """Per-stage time of the last ~120 frames; 'beforeStart' = main thread busy before the frame began."""
    rows, header = [], None
    for line in text.splitlines():
        line = line.strip()
        if line.startswith("Flags,"):
            header = line.rstrip(",").split(","); continue
        if header and line[:1].isdigit() and "," in line:
            vals = line.rstrip(",").split(",")
            if len(vals) >= len(header):
                try:
                    rows.append(dict(zip(header, (int(v) for v in vals[:len(header)]))))
                except ValueError:
                    pass
    frames = [r for r in rows if r.get("Flags", 0) == 0 and r.get("FrameCompleted", 0) > r.get("IntendedVsync", 0) > 0]
    if not frames:
        return {"frames": 0}
    ms = lambda r, a, b: (r[b] - r[a]) / 1e6
    total = [ms(r, "IntendedVsync", "FrameCompleted") for r in frames]
    slow = [r for r, t in zip(frames, total) if t > 16.7]
    out = {"frames": len(frames), "slow": len(slow), "slowPct": 100 * len(slow) / len(frames), "totalP50": statistics.median(total), "stages": {}}
    for name, a, b in STAGES:
        allv = [ms(r, a, b) for r in frames if r.get(a, 0) > 0 and r.get(b, 0) >= r.get(a, 0)]
        sv = [ms(r, a, b) for r in slow if r.get(a, 0) > 0 and r.get(b, 0) >= r.get(a, 0)]
        out["stages"][name] = {"p50": statistics.median(allv) if allv else None, "slowP50": statistics.median(sv) if sv else None}
    lag = [ms(r, "IntendedVsync", "HandleInputStart") for r in slow if r.get("HandleInputStart", 0) > 0]
    out["stages"]["beforeStart"] = {"p50": None, "slowP50": statistics.median(lag) if lag else None}
    return out
