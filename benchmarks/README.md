# Benchmarks

On-device keyboard measurements made with [`tools/imebench`](../tools/imebench/README.md).

- **[`index.html`](index.html)** — the full report (self-contained, opens offline). Regenerate with
  `cd tools/imebench && python3 -m imebench report`.
- `<date>-<device>/` — one study (session): `session.json` (findings, method, caveats, comparisons) and one
  folder per run with `manifest.json` + per-keyboard phase files (raw results, device conditions, CPU/RAM,
  frames). Perfetto traces are summarised in `perfetto/summary.json`; raw `.pftrace` files are not committed.
- `runs/` — new runs from the CLI land here until they are moved into a session.

| Study | Keyboards | Highlights |
|---|---|---|
| [2026-12-20 · Galaxy S20+](2026-12-20-galaxy-s20plus/) | Jboard 2.3.1 → 2.3.2, Gboard 18.8.4, Samsung Keyboard 5.6.10 | Vietnamese accuracy (Jboard best); 4 Jboard issues found and fixed in 2.3.2 (UI-thread key-click sound, InputConnection chattiness, corner-button slip, typo-corpus false corrections); janky frames 17.4% → 4.1% |
