#!/usr/bin/env python3
"""Summarise results/<run>/ into a Markdown comparison table. Usage: analyze.py results/r1 [results/r2 ...]"""
import json, re, sys, statistics
from pathlib import Path

KEYS = ["jboard", "gboard", "samsung"]
NAMES = {"jboard": "Jboard 2.3.1", "gboard": "Gboard", "samsung": "Samsung Keyboard"}


def load(d, name):
    p = Path(d) / f"{name}.json"
    try:
        return json.loads(p.read_text())
    except Exception:
        return None


def ticks(s):
    try:
        a, b = s.split()
        return int(a) + int(b)
    except Exception:
        return None


def gfx(d, k):
    p = Path(d) / f"{k}_gfx.txt"
    out = {}
    if not p.exists():
        return out
    t = p.read_text()
    m = re.search(r"Total frames rendered: (\d+)", t); out["frames"] = int(m.group(1)) if m else None
    m = re.search(r"Janky frames: (\d+) \(([\d.]+)%\)", t); out["jank%"] = float(m.group(2)) if m else None
    for q in ("50th", "90th", "95th", "99th"):
        m = re.search(q + r" percentile: (\d+)ms", t); out[q] = int(m.group(1)) if m else None
    return out


def row(d, k):
    r = {}
    cal = load(d, f"{k}_calib") or {}
    a11 = load(d, f"{k}_a11y") or {}
    ver = load(d, f"{k}_verify") or {}
    r["calib"] = f"{cal.get('letters')} letters, verify {'OK' if ver.get('ok') else 'FAIL ' + str(ver.get('bad'))}"
    r["a11y"] = f"{a11.get('letterKeys')}/26 letter keys, {a11.get('nodes')} nodes"
    for tag in ("clean", "noisy", "burst"):
        x = load(d, f"{k}_{tag}") or {}
        r[f"{tag}_word"] = x.get("wordAccuracy")
        r[f"{tag}_char"] = x.get("charAccuracy")
        r[f"{tag}_missed"] = x.get("missedTaps")
        r[f"{tag}_lat"] = x.get("letterUpToCommitMs", {})
        r[f"{tag}_space"] = x.get("spaceUpToCommitMs", {})
        r[f"{tag}_down"] = x.get("letterDownToCommitMs", {})
    for tag in ("autocorrect", "preserve"):
        x = load(d, f"{k}_{tag}") or {}
        r[tag] = (x.get("correct"), x.get("n"))
        r[tag + "_items"] = x.get("items", [])
    w = load(d, f"{k}_show_warm") or {}
    r["show_warm"] = w.get("settledMs", {}); r["show_warm_first"] = w.get("firstInsetMs", {})
    cold = [load(d, f"{k}_show_cold{i}") for i in (1, 2, 3)]
    r["show_cold"] = [c["settledMs"].get("p50") for c in cold if c and c.get("settledMs", {}).get("n")]
    b = load(d, f"{k}_res_before") or {}; a = load(d, f"{k}_res_after") or {}
    tb, ta = ticks(b.get("ticks", "")), ticks(a.get("ticks", ""))
    r["cpu_s"] = (ta - tb) / 100.0 if tb is not None and ta is not None and a.get("pid") == b.get("pid") else None
    r["pss_before"] = b.get("pss_kb"); r["pss_after"] = a.get("pss_kb")
    r["gfx"] = gfx(d, k)
    ap = Path(d) / f"{k}_apk.txt"
    r["apk_mb"] = sum(int(l.split()[0]) for l in ap.read_text().split("\n") if l.strip() and l.split()[0].isdigit()) / 1e6 if ap.exists() else None
    v = Path(d) / f"{k}_version.txt"
    r["version"] = v.read_text().strip().replace("versionName=", "") if v.exists() else ""
    return r


def f(v, fmt="{:.1f}"):
    return "—" if v is None else fmt.format(v)


def main():
    dirs = sys.argv[1:]
    rows = {d: {k: row(d, k) for k in KEYS if (Path(d) / f"{k}_calib.json").exists()} for d in dirs}
    for d, R in rows.items():
        ks = list(R)
        print(f"\n### {d}\n")
        print("| Metric | " + " | ".join(NAMES[k] + f" ({R[k]['version']})" for k in ks) + " |")
        print("|---|" + "---|" * len(ks))
        def line(label, fn):
            print(f"| {label} | " + " | ".join(fn(R[k]) for k in ks) + " |")
        line("Calibration (probe taps)", lambda r: r["calib"])
        line("Screen-reader (TalkBack) key nodes", lambda r: r["a11y"])
        line("Touch→commit, letter p50 / p90 / p99 (ms)", lambda r: f"{f(r['noisy_lat'].get('p50'))} / {f(r['noisy_lat'].get('p90'))} / {f(r['noisy_lat'].get('p99'))}")
        line("Down→commit, letter p50 (ms)", lambda r: f(r['noisy_down'].get('p50')))
        line("Space (autocorrect) →commit p50 / p90 (ms)", lambda r: f"{f(r['noisy_space'].get('p50'))} / {f(r['noisy_space'].get('p90'))}")
        line("Clean typing: word / char accuracy", lambda r: f"{f(r['clean_word'] and r['clean_word']*100,'{:.1f}%')} / {f(r['clean_char'] and r['clean_char']*100,'{:.1f}%')}")
        line("Noisy typing σ=0.25: word / char accuracy", lambda r: f"{f(r['noisy_word'] and r['noisy_word']*100,'{:.1f}%')} / {f(r['noisy_char'] and r['noisy_char']*100,'{:.1f}%')}")
        line("Burst ~240 WPM: word / char accuracy, missed", lambda r: f"{f(r['burst_word'] and r['burst_word']*100,'{:.1f}%')} / {f(r['burst_char'] and r['burst_char']*100,'{:.1f}%')}, {r['burst_missed']}")
        line("Burst letter p90 (ms)", lambda r: f(r['burst_lat'].get('p90')))
        line("Autocorrect typos fixed", lambda r: f"{r['autocorrect'][0]}/{r['autocorrect'][1]}")
        line("Valid rare words kept", lambda r: f"{r['preserve'][0]}/{r['preserve'][1]}")
        line("Show keyboard warm, settled p50 / p90 (ms)", lambda r: f"{f(r['show_warm'].get('p50'),'{:.0f}')} / {f(r['show_warm'].get('p90'),'{:.0f}')}")
        line("Show keyboard warm, first inset p50 (ms)", lambda r: f(r['show_warm_first'].get('p50'), '{:.0f}'))
        line("Show keyboard cold (process killed), settled (ms)", lambda r: ", ".join(f"{x:.0f}" for x in r['show_cold']) or "—")
        line("CPU time for ~650 taps (s)", lambda r: f(r['cpu_s'], '{:.2f}'))
        line("RAM PSS before → after typing (MB)", lambda r: f"{f(r['pss_before'] and r['pss_before']/1024)} → {f(r['pss_after'] and r['pss_after']/1024)}")
        line("Frames rendered / janky %", lambda r: f"{r['gfx'].get('frames')} / {f(r['gfx'].get('jank%'))}%")
        line("Frame time p50 / p90 / p99 (ms)", lambda r: f"{r['gfx'].get('50th')} / {r['gfx'].get('90th')} / {r['gfx'].get('99th')}")
        line("APK size (MB)", lambda r: f(r['apk_mb']))
        print()
        for k in ks:
            bad = [f"{i['typed']}→{i['got']}" for i in R[k]["autocorrect_items"] if not i["ok"]]
            badp = [f"{i['typed']}→{i['got']}" for i in R[k]["preserve_items"] if not i["ok"]]
            print(f"- **{NAMES[k]}** autocorrect misses ({len(bad)}): {', '.join(bad)}")
            print(f"  - rare words changed ({len(badp)}): {', '.join(badp) or 'none'}")


if __name__ == "__main__":
    main()
