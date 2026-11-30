#!/usr/bin/env python3
"""
Builds the keyboard's word lists from SymSpell's frequency dictionaries
(https://github.com/wolfgarbe/SymSpell, MIT).

  English unigrams + bigrams: frequency_dictionary_en_82_765.txt and
  frequency_bigramdictionary_en_243_342.txt (Google Books Ngram, CC BY 3.0,
  intersected with SCOWL word lists).
  French / Spanish: SymSpell.FrequencyDictionary/fr-100k.txt and es-100l.txt.

Usage: python3 tools/build_dictionaries.py <dir with the SymSpell files>
Writes app/src/main/assets/dictionaries/{en_words,en_bigrams,fr_words,es_words}.txt
"""
import os, re, sys
from collections import defaultdict

src = sys.argv[1]
out = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "dictionaries")
word_re = re.compile(r"^[^\W\d_]+(?:['’-][^\W\d_]+)*$", re.UNICODE)

def read_counts(path, limit):
    rows = []
    with open(path, encoding="utf-8-sig") as f:
        for line in f:
            parts = line.split()
            if len(parts) < 2: continue
            w, c = parts[0].lower(), parts[1]
            if not word_re.match(w) or not c.isdigit(): continue
            rows.append((w, int(c)))
    rows.sort(key=lambda r: -r[1])
    seen, outrows = set(), []
    for w, c in rows:
        if w in seen: continue
        seen.add(w); outrows.append((w, c))
        if len(outrows) >= limit: break
    return outrows

def write_words(name, rows):
    with open(os.path.join(out, name), "w", encoding="utf-8") as f:
        for w, c in rows: f.write(f"{w}\t{c}\n")
    print(name, len(rows))

en = read_counts(os.path.join(src, "frequency_dictionary_en_82_765.txt"), 100000)
write_words("en_words.txt", en)
vocab = {w for w, _ in en}

nexts = defaultdict(list)
with open(os.path.join(src, "frequency_bigramdictionary_en_243_342.txt"), encoding="utf-8-sig") as f:
    for line in f:
        p = line.split()
        if len(p) < 3 or not p[2].isdigit(): continue
        a, b = p[0].lower(), p[1].lower()
        if a in vocab and b in vocab: nexts[a].append((b, int(p[2])))
with open(os.path.join(out, "en_bigrams.txt"), "w", encoding="utf-8") as f:
    n = 0
    for a in sorted(nexts):
        top = sorted(nexts[a], key=lambda r: -r[1])[:6]
        f.write(a + "\t" + " ".join(f"{b}:{c}" for b, c in top) + "\n"); n += 1
print("en_bigrams.txt", n)

write_words("fr_words.txt", read_counts(os.path.join(src, "fr-100k.txt"), 60000))
write_words("es_words.txt", read_counts(os.path.join(src, "es-100l.txt"), 60000))
