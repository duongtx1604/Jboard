"""Self-contained HTML report (inline CSS + SVG, no network) for every run under a results root.

Layout read:  <root>/site.json                (optional: title, description and links of the copy on the website)
              <root>/<session>/session.json   (optional: title, summary HTML, comparisons, extras)
              <root>/<session>/session.<lang>.json  (optional: the same texts in another language)
              <root>/<session>/<run>/manifest.json
              <root>/<session>/<run>/<keyboard>/<phase>.json
A run directory directly under <root> (no session) is shown as its own session.
"""
from __future__ import annotations

import datetime as dt
import html
import json
import re
from pathlib import Path

from .metrics import summary

COLORS = ["#2563eb", "#16a34a", "#dc2626", "#9333ea", "#ea580c", "#0891b2", "#4b5563"]
TYPING = ("clean", "noisy", "autocorrect", "preserve", "burst", "vi_clean", "vi_noisy")
# Language a phase's accuracy is defined for; a keyboard typing another language gets "n/a" instead.
PHASE_LANG = {"clean": "en", "noisy": "en", "burst": "en", "autocorrect": "en", "preserve": "en", "vi_clean": "vi", "vi_noisy": "vi"}


def _load(p: Path):
    try:
        return json.loads(p.read_text(encoding="utf-8"))
    except Exception:
        return None


def esc(x) -> str:
    return html.escape(str(x))


def fmt(v, f="{:.1f}", suffix=""):
    if v is None:
        return "—"
    try:
        return f.format(v) + suffix
    except Exception:
        return esc(v)


# --------------------------------------------------------------------------- extraction
def kb_metrics(run_dir: Path, kb: str, meta: dict) -> dict:
    d = run_dir / kb
    ph = {p.stem: _load(p) for p in d.glob("*.json")} if d.exists() else {}
    res = lambda n: (ph.get(n) or {}).get("result") or {}
    m: dict = {"key": kb, "version": meta.get("versionName", ""), "language": meta.get("language"),
               "a11yLetters": (meta.get("a11y") or {}).get("letterKeys"), "a11yNodes": (meta.get("a11y") or {}).get("nodes"),
               "apkMB": (meta.get("apkBytes") or 0) / 1e6 or None, "skipped": meta.get("skipped", []),
               "netPerms": ([p for p in meta["permissions"] if p.endswith(("INTERNET", "ACCESS_NETWORK_STATE"))] if meta.get("permissions") else None)}
    lang = meta.get("language")
    wrong_lang = lambda n: lang and PHASE_LANG.get(n) and lang != PHASE_LANG[n]
    lat_src = next((n for n in ("noisy", "clean", "vi_clean", "vi_noisy") if res(n).get("letterUpToCommitMs", {}).get("n")), None)
    if lat_src:
        L = res(lat_src)["letterUpToCommitMs"]; S = res(lat_src).get("spaceUpToCommitMs", {})
        m.update(latSrc=lat_src, lat50=L.get("p50"), lat90=L.get("p90"), lat99=L.get("p99"), space50=S.get("p50"), space90=S.get("p90"),
                 down50=res(lat_src).get("letterDownToCommitMs", {}).get("p50"))
    for n in ("clean", "noisy", "burst", "vi_clean", "vi_noisy"):
        r = res(n)
        if r and wrong_lang(n):
            m["skipped"] = m["skipped"] + [{"phase": n, "reason": f"accuracy not comparable: keyboard typed {lang}, test is {PHASE_LANG[n]}"}]
            continue
        if r:
            m[n + "Word"] = r.get("wordAccuracy"); m[n + "Char"] = r.get("charAccuracy"); m[n + "Missed"] = r.get("missedTaps")
            m[n + "Items"] = [i for i in r.get("items", []) if i.get("wordErr")]
    for n in ("autocorrect", "preserve"):
        r = res(n)
        if r and wrong_lang(n):
            continue
        if r:
            m[n] = (r.get("correct"), r.get("n")); m[n + "Bad"] = [i for i in r.get("items", []) if not i.get("ok")]
    reads = [res(n).get("icReadsPerTap") for n in TYPING if res(n).get("icReadsPerTap") is not None]
    m["icReadsPerTap"] = sum(reads) / len(reads) if reads else None
    calls: dict = {}
    for n in TYPING:
        for k, v in (res(n).get("icCalls") or {}).items():
            calls[k] = calls.get(k, 0) + v
    m["icCalls"] = calls
    w = res("show_warm")
    m["showWarm50"] = (w.get("settledMs") or {}).get("p50"); m["showWarm90"] = (w.get("settledMs") or {}).get("p90")
    m["showCold"] = [((res(f"show_cold{i}").get("settledMs") or {}).get("p50")) for i in (1, 2, 3) if res(f"show_cold{i}")]
    cpu, taps, pss, jank, p90, fr = 0.0, 0, [], [], [], []
    snaps = []
    for n in TYPING:
        p = ph.get(n)
        if not p:
            continue
        if p.get("cpuSeconds") is not None:
            cpu += p["cpuSeconds"]; taps += (p["result"].get("taps") or 0)
        for k in ("procBefore", "procAfter"):
            if (p.get(k) or {}).get("pssKB"):
                pss.append(p[k]["pssKB"] / 1024)
        if (p.get("gfx") or {}).get("jankyPct") is not None:
            jank.append(p["gfx"]["jankyPct"]); p90.append(p["gfx"].get("p90Ms"))
        if (p.get("frames") or {}).get("frames"):
            fr.append(p["frames"])
        snaps += [p.get("deviceBefore") or {}, p.get("deviceAfter") or {}]
    m["cpuMsPerTap"] = 1000 * cpu / taps if taps else None
    m["pssMin"], m["pssMax"] = (min(pss), max(pss)) if pss else (None, None)
    m["jankPct"] = sum(jank) / len(jank) if jank else None
    m["frameP90"] = max(x for x in p90 if x is not None) if any(x is not None for x in p90) else None
    m["frames"] = fr[0] if fr else None
    m["snap"] = {k: summary([s.get(k) for s in snaps if s.get(k) is not None]) for k in ("batteryTempC", "thermalMaxC", "load1", "memAvailableMB")}
    # Legacy runs (converted) may carry these at run level
    for k, v in (meta.get("legacy") or {}).items():
        m.setdefault(k, v)
        if m.get(k) is None:
            m[k] = v
    return m


# --------------------------------------------------------------------------- rendering helpers
def _empty(cell: str) -> bool:
    """A table cell with no measured value (only dashes / separators)."""
    return re.sub(r"[—/→\s%,]|ms|MB", "", cell) == ""


def bars(title: str, rows: list[tuple[str, float | None]], unit: str = "", lower_better: bool = True, maxv: float | None = None) -> str:
    vals = [v for _, v in rows if v is not None]
    if not vals:
        return ""
    top = maxv or max(vals) * 1.15 or 1
    best = min(vals) if lower_better else max(vals)
    h = 26 * len(rows) + 34
    out = [f'<svg class="chart" viewBox="0 0 520 {h}" role="img" aria-label="{esc(title)}"><text x="0" y="16" class="ct">{esc(title)}'
           f'<tspan class="cs"> ({"lower" if lower_better else "higher"} is better)</tspan></text>']
    for i, (name, v) in enumerate(rows):
        y = 28 + i * 26
        out.append(f'<text x="0" y="{y + 14}" class="cl">{esc(name)}</text>')
        if v is None:
            out.append(f'<text x="160" y="{y + 14}" class="cv">n/a</text>'); continue
        w = max(2, 300 * v / top)
        col = "#16a34a" if v == best and len(vals) > 1 else "#94a3b8"
        out.append(f'<rect x="160" y="{y + 2}" width="{w:.1f}" height="16" rx="3" fill="{col}"/>')
        out.append(f'<text x="{165 + w:.1f}" y="{y + 14}" class="cv">{v:.1f}{esc(unit)}</text>')
    out.append("</svg>")
    return "".join(out)


ROWS = [
    ("Typing language detected", lambda m: esc(m.get("language") or "—")),
    ("Touch→commit letter p50 / p90 / p99 (ms)", lambda m: f"{fmt(m.get('lat50'))} / {fmt(m.get('lat90'))} / {fmt(m.get('lat99'))}"),
    ("Space (autocorrect) →commit p50 / p90 (ms)", lambda m: f"{fmt(m.get('space50'))} / {fmt(m.get('space90'))}"),
    ("Clean typing word / char accuracy", lambda m: f"{fmt(m.get('cleanWord') and m['cleanWord'] * 100, suffix='%')} / {fmt(m.get('cleanChar') and m['cleanChar'] * 100, suffix='%')}"),
    ("Noisy typing (σ=0.25 key) word / char", lambda m: f"{fmt(m.get('noisyWord') and m['noisyWord'] * 100, suffix='%')} / {fmt(m.get('noisyChar') and m['noisyChar'] * 100, suffix='%')}"),
    ("Taps lost (noisy)", lambda m: fmt(m.get("noisyMissed"), "{}")),
    ("Burst ~240 WPM word accuracy", lambda m: fmt(m.get('burstWord') and m['burstWord'] * 100, suffix='%')),
    ("Typos autocorrected", lambda m: "{}/{}".format(*m["autocorrect"]) if m.get("autocorrect") else "—"),
    ("Rare valid words kept", lambda m: "{}/{}".format(*m["preserve"]) if m.get("preserve") else "—"),
    ("Vietnamese Telex clean / noisy word", lambda m: f"{fmt(m.get('vi_cleanWord') and m['vi_cleanWord'] * 100, suffix='%')} / {fmt(m.get('vi_noisyWord') and m['vi_noisyWord'] * 100, suffix='%')}"),
    ("Blocking InputConnection reads per tap", lambda m: fmt(m.get("icReadsPerTap"), "{:.2f}")),
    ("Janky frames / worst frame p90", lambda m: f"{fmt(m.get('jankPct'), suffix='%')} / {fmt(m.get('frameP90'), '{}', ' ms')}"),
    ("CPU per tap (ms)", lambda m: fmt(m.get("cpuMsPerTap"), "{:.1f}")),
    ("RAM PSS min → max (MB)", lambda m: f"{fmt(m.get('pssMin'))} → {fmt(m.get('pssMax'))}"),
    ("Show keyboard warm p50 / p90 (ms)", lambda m: f"{fmt(m.get('showWarm50'), '{:.0f}')} / {fmt(m.get('showWarm90'), '{:.0f}')}"),
    ("Show keyboard cold (ms)", lambda m: ", ".join(fmt(x, "{:.0f}") for x in m.get("showCold") or []) or "—"),
    ("Screen-reader letter keys (TalkBack)", lambda m: f"{m.get('a11yLetters')}/26" if m.get("a11yLetters") is not None else "—"),
    ("APK size (MB)", lambda m: fmt(m.get("apkMB"))),
    ("Network permissions", lambda m: "—" if m.get("netPerms") is None else (", ".join(p.split(".")[-1] for p in m["netPerms"]) or "none")),
    ("Device during run: battery °C / max thermal °C / load1",
     lambda m: f"{fmt(m['snap']['batteryTempC'].get('max'))} / {fmt(m['snap']['thermalMaxC'].get('max'))} / {fmt(m['snap']['load1'].get('mean'), '{:.2f}')}"),
]


def run_section(run_dir: Path, man: dict) -> str:
    kbs = list((man.get("keyboards") or {}).keys())
    ms = [kb_metrics(run_dir, k, man["keyboards"][k]) for k in kbs]
    dev = man.get("device") or {}
    badge = '<span class="bad">invalid</span>' if man.get("valid") is False else ""
    h = [f'<section class="run" id="{esc(man["id"])}"><h3>{esc(man.get("title", man["id"]))} {badge}</h3>',
         f'<p class="meta">Run <code>{esc(man["id"])}</code> · {esc(man.get("started", ""))} · {esc(dev.get("model", ""))} Android {esc(dev.get("android", ""))} · suites: {esc(", ".join(man.get("suites", [])))}</p>']
    if man.get("notes"):
        h.append(f'<div class="notes">{man["notes"]}</div>')
    if not ms:
        return "".join(h) + "</section>"
    h.append('<table><thead><tr><th>Metric</th>' + "".join(f"<th>{esc(m['key'])}<br><small>{esc(m['version'])}</small></th>" for m in ms) + "</tr></thead><tbody>")
    for label, fn in ROWS:
        cells = [fn(m) for m in ms]
        if all(_empty(c) for c in cells):
            continue
        h.append(f"<tr><td>{esc(label)}</td>" + "".join(f"<td>{c}</td>" for c in cells) + "</tr>")
    h.append("</tbody></table>")
    charts = [bars("Touch→commit letter p90 (ms)", [(m["key"], m.get("lat90")) for m in ms], " ms"),
              bars("Space→commit p50 (ms)", [(m["key"], m.get("space50")) for m in ms], " ms"),
              bars("Noisy typing word accuracy (%)", [(m["key"], m.get("noisyWord") and m["noisyWord"] * 100) for m in ms], "%", False, 100),
              bars("Vietnamese noisy word accuracy (%)", [(m["key"], m.get("vi_noisyWord") and m["vi_noisyWord"] * 100) for m in ms], "%", False, 100),
              bars("Janky frames (%)", [(m["key"], m.get("jankPct")) for m in ms], "%"),
              bars("Blocking IC reads / tap", [(m["key"], m.get("icReadsPerTap")) for m in ms]),
              bars("CPU per tap (ms)", [(m["key"], m.get("cpuMsPerTap")) for m in ms], " ms"),
              bars("RAM PSS max (MB)", [(m["key"], m.get("pssMax")) for m in ms], " MB")]
    h.append('<div class="charts">' + "".join(c for c in charts if c) + "</div>")
    # Detail lists
    det = []
    for m in ms:
        parts = []
        if m.get("autocorrectBad"):
            parts.append("<b>Autocorrect misses:</b> " + ", ".join(f"<code>{esc(i['typed'])}→{esc(i['got'] or '∅')}</code>" for i in m["autocorrectBad"]))
        if m.get("preserveBad"):
            parts.append("<b>Real words changed:</b> " + ", ".join(f"<code>{esc(i['typed'])}→{esc(i['got'])}</code>" for i in m["preserveBad"]))
        for n in ("clean", "noisy", "vi_clean"):
            if m.get(n + "Items"):
                parts.append(f"<b>{n} sentence errors:</b><ul>" + "".join(f"<li>{esc(i['ref'])} → <i>{esc(i['got'])}</i></li>" for i in m[n + "Items"][:6]) + "</ul>")
        if m.get("icCalls"):
            parts.append("<b>InputConnection calls:</b> " + ", ".join(f"{esc(k)} {v}" for k, v in sorted(m["icCalls"].items(), key=lambda x: -x[1])))
        if m.get("frames") and m["frames"].get("stages"):
            st = m["frames"]["stages"]
            parts.append("<b>Slow-frame stage p50 (ms):</b> " + ", ".join(f"{k} {fmt(v.get('slowP50'), '{:.1f}')}" for k, v in st.items()))
        if m.get("skipped"):
            parts.append("<b>Skipped:</b> " + "; ".join(f"{esc(s['phase'])} ({esc(s['reason'])})" for s in m["skipped"]))
        if parts:
            det.append(f"<details><summary>{esc(m['key'])} details</summary>" + "<br>".join(parts) + "</details>")
    h.append("".join(det))
    return "".join(h) + "</section>"


def comparison_section(sdir: Path, comps: list[dict], runs: dict) -> str:
    out = []
    for c in comps:
        cols = []
        for side in c["columns"]:
            run = runs.get(side["run"])
            if run:
                cols.append((side.get("label", side["kb"]), kb_metrics(sdir / side["run"], side["kb"], run["keyboards"][side["kb"]])))
        if not cols:
            continue
        rows = "".join(f"<tr><td>{esc(lbl)}</td>" + "".join(f"<td>{fn(m)}</td>" for _, m in cols) + "</tr>" for lbl, fn in ROWS
                       if not all(_empty(fn(m)) for _, m in cols))
        out.append(f'<h3>{esc(c["title"])}</h3>' + (f'<p>{c["note"]}</p>' if c.get("note") else "") +
                   "<table><thead><tr><th>Metric</th>" + "".join(f"<th>{esc(l)}</th>" for l, _ in cols) + f"</tr></thead><tbody>{rows}</tbody></table>")
    return "".join(out)


def extras_section(sdir: Path, extras: list[dict]) -> str:
    out = []
    for e in extras:
        data = _load(sdir / e["file"])
        if data is None:
            continue
        if e.get("kind") == "perfetto":
            rows = "".join(f"<tr><td>{esc(k)}</td><td>{v['touchEvents']}</td><td>{v['p50']:.1f}</td><td>{v['p90']:.1f}</td><td>{v['p99']:.1f}</td><td>{v['over16msPct']:.0f}%</td>"
                           f"<td>{', '.join(f'{s} {t:.1f}' for s, t in sorted(v['mainThreadStateMsPerEvent'].items(), key=lambda x: -x[1]))}</td>"
                           f"<td>{', '.join(f'{esc(p.split(chr(47))[-1])} {d_['ms']:.1f} ms' for p, d_ in v['syncBinderPerEvent'].items())}</td></tr>" for k, v in data.items())
            out.append(f'<h3>{esc(e["title"])}</h3><p>{e.get("note", "")}</p><table><thead><tr><th>Build</th><th>Touch events</th><th>p50 ms</th><th>p90 ms</th><th>p99 ms</th><th>&gt;16 ms</th><th>Main-thread state per event (ms)</th><th>Sync binder per event</th></tr></thead><tbody>{rows}</tbody></table>')
        else:
            out.append(f'<h3>{esc(e["title"])}</h3><p>{e.get("note", "")}</p><pre>{esc(json.dumps(data, indent=1)[:4000])}</pre>')
    return "".join(out)


CSS = """
body{font:15px/1.5 system-ui,-apple-system,Segoe UI,Roboto,sans-serif;margin:0;color:#111827;background:#f8fafc}
main{max-width:1180px;margin:auto;padding:24px}h1{font-size:28px;margin:.2em 0}h2{margin-top:2em;border-bottom:2px solid #e5e7eb;padding-bottom:4px}
h3{margin-top:1.6em}table{border-collapse:collapse;width:100%;background:#fff;margin:.6em 0;font-size:14px}
th,td{border:1px solid #e5e7eb;padding:6px 9px;text-align:left;vertical-align:top}th{background:#f1f5f9}
tbody tr:nth-child(even){background:#fafafa}code{background:#eef2ff;padding:1px 4px;border-radius:4px;font-size:12.5px}
.meta{color:#6b7280;font-size:13px}.notes,.summary{background:#fff;border-left:4px solid #2563eb;padding:10px 14px;margin:10px 0}
.charts{display:grid;grid-template-columns:repeat(auto-fill,minmax(520px,1fr));gap:8px}.chart{background:#fff;border:1px solid #e5e7eb;border-radius:6px;padding:6px;width:100%}
.ct{font-weight:600;font-size:13px}.cs{font-weight:400;fill:#6b7280}.cl{font-size:12px}.cv{font-size:11.5px;fill:#374151}
details{background:#fff;border:1px solid #e5e7eb;border-radius:6px;padding:8px 12px;margin:6px 0}summary{cursor:pointer;font-weight:600}
.bad{background:#fee2e2;color:#991b1b;padding:1px 8px;border-radius:9px;font-size:12px}nav a{margin-right:12px}a{color:#1d4ed8}
@media (max-width:760px){main{padding:16px}table{display:block;overflow-x:auto}.charts{grid-template-columns:minmax(0,1fr)}}
@media (prefers-color-scheme: dark){body{background:#0b1220;color:#e5e7eb}a{color:#93c5fd}.meta,.cs{color:#9ca3af;fill:#9ca3af}table,.chart,details,.notes,.summary{background:#111827}
th{background:#1f2937}th,td,.chart,details{border-color:#374151}tbody tr:nth-child(even){background:#0f172a}code{background:#1e293b}.cl,.cv,.ct{fill:#e5e7eb}}
"""


LABELS = {
    "en": {"h1": "Keyboard benchmark report", "method": "Method", "runs": "All runs", "caveats": "Caveats", "made": "Generated by imebench", "sessions": "session(s)"},
    "vi": {"h1": "Báo cáo đo bàn phím", "method": "Cách đo", "runs": "Tất cả các lần đo", "caveats": "Lưu ý", "made": "Tạo bằng imebench", "sessions": "đợt đo"},
}


def _session(sdir: Path, lang: str) -> dict:
    """session.json, with the texts of session.<lang>.json over it when that file exists."""
    sess = _load(sdir / "session.json") or {}
    text = _load(sdir / f"session.{lang}.json") or {}
    for name in ("comparisons", "extras"):
        for item, translated in zip(sess.get(name, []), text.pop(name, [])):
            item.update(translated)
    return {**sess, **text}


def _site_head(site: dict, lang: str) -> tuple[str, str, str, str]:
    """(title, head tags, top links, intro HTML) for the copy of the report on the website, from <root>/site.json."""
    page = site["pages"][lang]
    url = site["base"] + page["path"]
    crumbs = [{"name": site["name"], "item": site["base"] + page["home"]}, {"name": page["title"], "item": url}]
    ld = [{"@context": "https://schema.org", "@type": "Article", "headline": page["title"], "description": page["description"],
           "inLanguage": lang, "url": url, "mainEntityOfPage": url, "image": site["image"],
           "datePublished": site["published"], "dateModified": site["modified"], "author": site["author"]},
          {"@context": "https://schema.org", "@type": "BreadcrumbList",
           "itemListElement": [{"@type": "ListItem", "position": i + 1, **c} for i, c in enumerate(crumbs)]}]
    alternates = [(code, site["base"] + p["path"]) for code, p in site["pages"].items()]
    alternates.append(("x-default", site["base"] + site["pages"]["en"]["path"]))
    head = [f'<meta name="description" content="{esc(page["description"])}">', f'<link rel="canonical" href="{esc(url)}">']
    head += [f'<link rel="alternate" hreflang="{code}" href="{esc(href)}">' for code, href in alternates]
    head += [f'<meta property="og:{k}" content="{esc(v)}">' for k, v in (
        ("type", "article"), ("site_name", site["name"]), ("title", page["title"]), ("description", page["description"]),
        ("url", url), ("image", site["image"]), ("locale", page["locale"]))]
    head += ['<meta name="twitter:card" content="summary_large_image">', f'<link rel="icon" href="{esc(site["icon"])}">',
             '<script type="application/ld+json">' + json.dumps(ld, ensure_ascii=False).replace("<", "\\u003c") + "</script>"]
    links = "".join(f'<a href="{esc(href)}">{esc(text)}</a>' for text, href in page["links"])
    return page["title"], "\n".join(head), f"<nav>{links}</nav>", page["intro_html"]


def build(root: str, out_file: str | None = None, lang: str = "en") -> str:
    rootp = Path(root)
    label = LABELS[lang]
    sessions = []
    for sj in sorted(rootp.glob("*/session.json")):
        sessions.append((sj.parent, _session(sj.parent, lang)))
    for mj in sorted(rootp.glob("*/manifest.json")):  # bare runs
        sessions.append((rootp, {"title": "Ungrouped runs", "runs": [mj.parent.name]}))
    body = []
    nav = []
    for sdir, sess in sessions:
        run_ids = sess.get("runs") or sorted(p.parent.name for p in sdir.glob("*/manifest.json"))
        runs = {r: _load(sdir / r / "manifest.json") for r in run_ids}
        runs = {k: v for k, v in runs.items() if v}
        sid = esc(sdir.name)
        nav.append(f'<a href="#{sid}">{esc(sess.get("title", sdir.name))}</a>')
        body.append(f'<h2 id="{sid}">{esc(sess.get("title", sdir.name))}</h2>')
        if sess.get("summary_html"):
            body.append(f'<div class="summary">{sess["summary_html"]}</div>')
        if sess.get("method_html"):
            body.append(f"<h3>{label['method']}</h3><div>{sess['method_html']}</div>")
        if sess.get("comparisons"):
            body.append(comparison_section(sdir, sess["comparisons"], runs))
        if sess.get("extras"):
            body.append(extras_section(sdir, sess["extras"]))
        body.append(f"<h3>{label['runs']}</h3>")
        for rid, man in runs.items():
            body.append(run_section(sdir / rid, man))
        if sess.get("caveats_html"):
            body.append(f"<h3>{label['caveats']}</h3><div>{sess['caveats_html']}</div>")
    title, head, top, intro = label["h1"], "", "", ""
    site = _load(rootp / "site.json")
    if site:
        title, head, top, intro = _site_head(site, lang)
    page = (f"<!doctype html><html lang='{lang}'><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>"
            f"<title>{esc(title)}</title>\n{head}<style>{CSS}</style></head><body><main>{top}"
            f"<h1>{esc(title)}</h1>{intro}<p class='meta'>{label['made']} {dt.datetime.now().isoformat(timespec='minutes')} · "
            f"{len(sessions)} {label['sessions']}</p><nav>{''.join(nav)}</nav>{''.join(body)}</main></body></html>")
    if out_file:
        Path(out_file).write_text(page, encoding="utf-8", newline="\n")
    return page


def build_all(root: str, out_file: str) -> list[str]:
    """English page at out_file, plus <name>.vi.html when the root describes a website copy (site.json)."""
    build(root, out_file)
    if not (Path(root) / "site.json").exists():
        return [out_file]
    vi = str(Path(out_file).with_suffix(".vi.html"))
    build(root, vi, "vi")
    return [out_file, vi]
