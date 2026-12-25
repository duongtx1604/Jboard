# Benchmarks

On-device keyboard measurements made with [`tools/imebench`](../tools/imebench/README.md).

- **[`index.html`](index.html)** — the full report (self-contained, opens offline). Regenerate with
  `cd tools/imebench && python3 -m imebench report`.
- **[`index.vi.html`](index.vi.html)** — the same report in Vietnamese. `site.json` holds the title, description and links of
  both pages on the website (`/report/` and `/vi/report/`).
- `<date>-<device>/` — one study (session): `session.json` (findings, method, caveats, comparisons, in Vietnamese; `session.en.json` has the English texts) and one
  folder per run with `manifest.json` + per-keyboard phase files (raw results, device conditions, CPU/RAM,
  frames). Perfetto traces are summarised in `perfetto/summary.json`; raw `.pftrace` files are not committed.
- `runs/` — new runs from the CLI land here until they are moved into a session.

| Study | Keyboards | Highlights |
|---|---|---|
| [2026-12-21 · Galaxy S20+](2026-12-21-galaxy-s20plus/) | Jboard 2.3.6, Gboard 18.8.4, Samsung Keyboard 5.6.10 | Full 3-keyboard Telex + show/cold (`3kb-vi-full`, 18m55s) and EN suite (`3kb-en-full`, 20m43s). Jboard leads VI (100% clean / 91.8% noisy), EN (100% clean & burst / 93.5% noisy / 55/58 autocorrect / 20/20 preserve), latency (6.26 ms), warm show (63.7 ms), CPU (39.8 ms/tap), RAM & APK (0 network perms); Gboard leads jank (1.12%) and IPC reads (0.04/tap); Jboard still 0/26 TalkBack nodes |
| [2026-12-20 · Galaxy S20+](2026-12-20-galaxy-s20plus/) | Jboard 2.3.1 → 2.3.2, Gboard 18.8.4, Samsung Keyboard 5.6.10 | Vietnamese accuracy (Jboard best); 4 Jboard issues found and fixed in 2.3.2 (UI-thread key-click sound, InputConnection chattiness, corner-button slip, typo-corpus false corrections); janky frames 17.4% → 4.1% |
