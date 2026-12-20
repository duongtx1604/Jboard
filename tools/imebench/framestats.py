#!/usr/bin/env python3
"""Per-stage breakdown of `dumpsys gfxinfo <pkg> framestats` output (stdin): where do slow frames spend time?"""
import sys, statistics

rows, header = [], None
for line in sys.stdin:
    line = line.strip()
    if line.startswith("Flags,"):
        header = line.rstrip(",").split(",")
        continue
    if header and line and line[0].isdigit() and "," in line:
        vals = line.rstrip(",").split(",")
        if len(vals) >= len(header):
            rows.append(dict(zip(header, (int(v) for v in vals[:len(header)]))))
    elif header and line.startswith("---PROFILEDATA---") and rows:
        header = None

if not rows:
    sys.exit("no framestats rows")

def ms(a, b):
    return (b - a) / 1e6

stages = [("input", "HandleInputStart", "AnimationStart"), ("animation", "AnimationStart", "PerformTraversalsStart"),
          ("measure/layout", "PerformTraversalsStart", "DrawStart"), ("draw (record)", "DrawStart", "SyncQueued"),
          ("sync/upload", "SyncStart", "IssueDrawCommandsStart"), ("GPU issue+swap", "IssueDrawCommandsStart", "FrameCompleted")]
frames = [r for r in rows if r.get("Flags", 0) == 0 and r.get("FrameCompleted", 0) > r.get("IntendedVsync", 0) > 0]
total = [ms(r["IntendedVsync"], r["FrameCompleted"]) for r in frames]
slow = [r for r, t in zip(frames, total) if t > 16.7]
print(f"frames {len(frames)}, >16.7ms {len(slow)} ({100*len(slow)/max(1,len(frames)):.1f}%), total p50 {statistics.median(total):.1f}ms")
for name, a, b in stages:
    allv = [ms(r[a], r[b]) for r in frames if r.get(a, 0) > 0 and r.get(b, 0) >= r.get(a, 0)]
    sv = [ms(r[a], r[b]) for r in slow if r.get(a, 0) > 0 and r.get(b, 0) >= r.get(a, 0)]
    if allv:
        print(f"  {name:15s} all p50 {statistics.median(allv):6.2f}ms   slow-frames p50 {statistics.median(sv) if sv else 0:6.2f}ms  max {max(sv) if sv else 0:6.2f}ms")
lag = [ms(r["IntendedVsync"], r["HandleInputStart"]) for r in slow if r.get("HandleInputStart", 0) > 0]
if lag:
    print(f"  {'vsync→start':15s} slow-frames p50 {statistics.median(lag):6.2f}ms (main thread busy before the frame)")
