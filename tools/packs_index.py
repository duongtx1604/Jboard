#!/usr/bin/env python3
"""
Writes packs/index.json: every optional download (word lists for languages other than
English, the CJK converters, the iOS emoji font) with its size and SHA-256, so the app
can verify what it downloads. These files are NOT in the APK.

    python3 tools/packs_index.py
"""
import hashlib, json
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PACKS = ROOT / "packs"
out = {}
for f in sorted(PACKS.rglob("*")):
    if f.is_file() and f.name != "index.json":
        out[f.relative_to(PACKS).as_posix()] = {"size": f.stat().st_size, "sha256": hashlib.sha256(f.read_bytes()).hexdigest()}
text = json.dumps(out, indent=1) + "\n"
(PACKS / "index.json").write_text(text)
# The app ships the index (tiny) so it can check every download.
(ROOT / "app/src/main/assets/packs_index.json").write_text(text)
print(f"{len(out)} packs, {sum(v['size'] for v in out.values()) / 1e6:.1f} MB")
