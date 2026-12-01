#!/usr/bin/env python3
"""
Builds app/src/main/assets/emoji/emoji.tsv: every fully-qualified emoji from Unicode's
emoji-test.txt, in Apple's category order, with the exact skin-tone variants Unicode
defines (so tones are never guessed) and the search keywords from the old hand list.

    python3 tools/build_emoji.py path/to/emoji-test.txt

emoji-test.txt: https://unicode.org/Public/emoji/16.0/emoji-test.txt
Output columns: category, emoji, name, tone variants (5, comma-separated, or empty), keywords.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
GROUPS = {
    "Smileys & Emotion": "SMILEYS", "People & Body": "PEOPLE", "Animals & Nature": "ANIMALS",
    "Food & Drink": "FOOD", "Travel & Places": "TRAVEL", "Activities": "ACTIVITIES",
    "Objects": "OBJECTS", "Symbols": "SYMBOLS", "Flags": "FLAGS",
}


def main(src):
    group = None
    entries = []          # (category, emoji, name)
    by_name = {}
    for line in open(src, encoding="utf-8"):
        if line.startswith("# group:"):
            group = GROUPS.get(line.split(":", 1)[1].strip())
            continue
        if not line.strip() or line.startswith("#") or group is None:
            continue
        m = re.match(r"^[0-9A-F ]+;\s*fully-qualified\s*#\s*(\S+)\s+E[\d.]+\s+(.*)$", line.strip())
        if not m:
            continue
        emoji, name = m.group(1), m.group(2).strip()
        by_name[name] = emoji
        entries.append((group, emoji, name))

    # Old hand-written keywords (for search: "lol", "fire", "usa" …).
    tags = {}
    # (The hand list lived in EmojiData.kt up to 1.5.4; read it from git history.)
    import subprocess
    try:
        old_src = subprocess.run(["git", "show", "334ebd0:app/src/main/java/org/iosclone/keyboard/emoji/EmojiData.kt"],
                                 cwd=ROOT, capture_output=True, text=True, check=True).stdout
    except Exception:
        old_src = ""
    if old_src:
        for m in re.finditer(r'EmojiItem\("([^"]+)",\s*"[^"]*",\s*EmojiCategory\.\w+,\s*listOf\(([^)]*)\)', old_src):
            tags[m.group(1)] = [t.strip().strip('"') for t in m.group(2).split(",") if t.strip()]

    # Every skin-tone version (mixed pairs too: "kiss: woman, man, light skin tone, dark
    # skin tone") is listed under its base emoji, so all of Unicode is reachable.
    tone_re = re.compile(r"(,\s*|:\s*)?(light|medium-light|medium|medium-dark|dark) skin tone")
    variants = {}
    for cat, emoji, name in entries:
        if "skin tone" not in name:
            continue
        # "man: dark skin tone, blond hair" → "man: blond hair"; "kiss: woman, man, light
        # skin tone, dark skin tone" → "kiss: woman, man"; then "couple with heart: person,
        # person" → "couple with heart" when that's the base.
        head, _, tail = name.partition(":")
        parts = [p.strip() for p in tail.split(",") if p.strip() and "skin tone" not in p]
        base = head.strip() + (": " + ", ".join(parts) if parts else "")
        if base not in by_name:
            base = head.strip()
        if base in by_name:
            variants.setdefault(base, []).append(emoji)
        else:
            print("no base for", name, file=sys.stderr)

    out = []
    total = 0
    for cat, emoji, name in entries:
        if "skin tone" in name:
            continue
        v = variants.get(name, [])
        total += 1 + len(v)
        kw = " ".join(tags.get(emoji, []))
        pretty = name[0].upper() + name[1:]
        out.append("\t".join([cat, emoji, pretty, ",".join(v), kw]))
    print("reachable:", total, "of", len(entries), "fully-qualified emoji")
    if total != len(entries):
        sys.exit("some emoji are not reachable")

    dest = ROOT / "app/src/main/assets/emoji/emoji.tsv"
    dest.parent.mkdir(parents=True, exist_ok=True)
    dest.write_text("\n".join(out) + "\n", encoding="utf-8")
    cats = {}
    for l in out:
        cats[l.split("\t")[0]] = cats.get(l.split("\t")[0], 0) + 1
    print(f"{len(out)} emoji -> {dest.relative_to(ROOT)}", cats, "with tones:", sum(1 for l in out if l.split('\t')[3]))


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "emoji-test.txt")
