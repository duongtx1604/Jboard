#!/usr/bin/env python3
"""
Adds Unicode CLDR keywords (the official emoji search words, every Unicode 16 emoji)
and tools/emoji_synonyms.txt to app/src/main/assets/emoji/emoji.tsv.

    python3 tools/emoji_keywords.py path/to/cldr/common/annotations/en.xml [annotationsDerived/en.xml]

Source: https://github.com/unicode-org/cldr (release-46 = Unicode 16). Safe to rerun.
"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TSV = ROOT / "app/src/main/assets/emoji/emoji.tsv"


def strip_vs(s):
    return s.replace("️", "")


def words(text):
    out = []
    for w in re.split(r"[\s|,:“”\"()]+", text.lower()):
        w = w.strip(".'’-")
        if len(w) >= 2 and w not in out:
            out.append(w)
    return out


def main(paths):
    kw, syn = {}, {}
    for p in paths:
        for a in ET.parse(p).getroot().iter("annotation"):
            if a.get("type") == "tts":
                continue
            kw.setdefault(strip_vs(a.get("cp")), []).extend(words(a.text or ""))
    for line in open(ROOT / "tools/emoji_synonyms.txt", encoding="utf-8"):
        if line.startswith("#") or "\t" not in line:
            continue
        e, w = line.rstrip("\n").split("\t", 1)
        syn.setdefault(strip_vs(e), []).extend(words(w))
    out, added = [], 0
    for line in TSV.read_text(encoding="utf-8").splitlines():
        c = line.split("\t")
        while len(c) < 5:
            c.append("")
        name_words = set(words(c[2]))
        # Synonyms first (search ranks earlier keywords higher), then the existing
        # keywords, then CLDR's.
        old = [t for t in c[4].split(" ") if t]
        tags = []
        mine = syn.get(strip_vs(c[1]), [])
        for w in mine + old + kw.get(strip_vs(c[1]), []):
            if w not in tags and (w in mine or w not in name_words):
                tags.append(w)
        added += len(tags) - len(old)
        c[4] = " ".join(tags)
        out.append("\t".join(c))
    TSV.write_text("\n".join(out) + "\n", encoding="utf-8")
    print(f"{len(out)} emoji, {added} keywords added")


if __name__ == "__main__":
    main(sys.argv[1:])
