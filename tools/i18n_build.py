#!/usr/bin/env python3
"""
Builds app/src/main/assets/i18n/<code>.json from tools/i18n/<code>.txt.

Each tools/i18n/<code>.txt has one translation per line, in the same order as
app/src/main/assets/i18n/keys.txt (made by tools/i18n_keys.py). Line breaks inside a
text are written as \\n, like in keys.txt. The build stops if a file has the wrong
number of lines, loses a {0} placeholder, or changes the number of line breaks.

    python3 tools/i18n_build.py
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
keys = (ROOT / "app/src/main/assets/i18n/keys.txt").read_text(encoding="utf-8").rstrip("\n").split("\n")
ok = True
for src in sorted((ROOT / "tools/i18n").glob("*.txt")):
    lines = src.read_text(encoding="utf-8").rstrip("\n").split("\n")
    if len(lines) != len(keys):
        print(f"{src.name}: {len(lines)} lines, expected {len(keys)}")
        ok = False
        continue
    out = {}
    for i, (k, v) in enumerate(zip(keys, lines), 1):
        if sorted(re.findall(r"\{\d\}", k)) != sorted(re.findall(r"\{\d\}", v)):
            print(f"{src.name}:{i}: placeholders differ: {k!r} -> {v!r}")
            ok = False
        if k.count("\\n") != v.count("\\n"):
            print(f"{src.name}:{i}: line breaks differ ({k.count(chr(92)+'n')} vs {v.count(chr(92)+'n')})")
            ok = False
        if not v.strip():
            print(f"{src.name}:{i}: empty")
            ok = False
        out[k.replace("\\n", "\n")] = v.replace("\\n", "\n")
    dest = ROOT / "app/src/main/assets/i18n" / (src.stem + ".json")
    dest.write_text(json.dumps(out, ensure_ascii=False, indent=0), encoding="utf-8")
    print(f"{src.stem}: {len(out)} strings")
sys.exit(0 if ok else 1)
