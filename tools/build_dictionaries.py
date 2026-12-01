#!/usr/bin/env python3
"""
Builds the keyboard word lists.

English = three sources merged:
  1. AOSP LatinIME English word list (Apache 2.0, via OpenBoard / HeliBoard's
     aosp-dictionaries): 160k words + next-word pairs, built for keyboards.
  2. SymSpell frequency + bigram dictionaries (MIT; Google Books Ngram CC BY 3.0
     ∩ SCOWL): real usage counts used for ranking.
  3. tools/slang_en.txt: modern / internet / Gen Z words (this project).
French / Spanish: SymSpell.FrequencyDictionary lists.

Usage: python3 tools/build_dictionaries.py <symspell dir> <main_en_US.combined>
"""
import math, os, re, sys
from collections import defaultdict

src, aosp_path = sys.argv[1], sys.argv[2]
here = os.path.dirname(os.path.abspath(__file__))
out = os.path.join(here, "..", "app", "src", "main", "assets", "dictionaries")
word_re = re.compile(r"^[^\W\d_]+(?:['’-][^\W\d_]+)*$", re.UNICODE)

def read_counts(path, limit=10**9):
    rows = {}
    with open(path, encoding="utf-8-sig") as f:
        for line in f:
            p = line.split()
            if len(p) >= 2 and p[1].isdigit():
                w = p[0].lower()
                if word_re.match(w) and w not in rows: rows[w] = int(p[1])
                if len(rows) >= limit: break
    return rows

# --- English ---------------------------------------------------------------
google = read_counts(os.path.join(src, "frequency_dictionary_en_82_765.txt"))

aosp, aosp_bi, cur, aosp_abbr = {}, defaultdict(list), None, set()
with open(aosp_path, encoding="utf-8") as f:
    for line in f:
        if line.startswith(" word="):
            m = re.match(r" word=([^,]+),f=(\d+)", line)
            w, fr = m.group(1), int(m.group(2))
            flags = line
            cur = None
            if "possibly_offensive" in flags or "not_a_word" in flags: continue
            lw = w.lower()
            if fr <= 0 or not word_re.match(lw): continue
            cur = lw
            aosp[lw] = max(aosp.get(lw, 0), fr)
            if "abbreviation" in flags: aosp_abbr.add(lw)
        elif line.startswith("  bigram=") and cur:
            m = re.match(r"  bigram=([^,]+),f=(\d+)", line)
            if m: aosp_bi[cur].append((m.group(1).lower(), int(m.group(2))))

# Fit AOSP's 0-255 scale to Google counts on the words both lists share.
pairs = [(aosp[w], math.log(google[w])) for w in aosp if w in google]
n = len(pairs); sx = sum(p[0] for p in pairs); sy = sum(p[1] for p in pairs)
sxx = sum(p[0] ** 2 for p in pairs); sxy = sum(p[0] * p[1] for p in pairs)
a = (n * sxy - sx * sy) / (n * sxx - sx * sx); b = (sy - a * sx) / n
print(f"fit: ln(count) = {a:.4f} * f + {b:.3f}  (n={n})")

# AOSP's "I'm" is oddly rare (116, below "I'll" at 164); put it level with "don't".
if "i'm" in aosp: aosp["i'm"] = max(aosp["i'm"], aosp.get("don't", 0))

words = dict(google)
for w, fr in aosp.items():
    # Google Books n-grams split words at apostrophes, so its counts for contractions
    # ("don't" ≈ rank 42k) are far too low; AOSP's are right.
    if w not in words or "'" in w: words[w] = max(words.get(w, 0), int(math.exp(a * fr + b)))

slang = {}
with open(os.path.join(here, "slang_en.txt"), encoding="utf-8") as f:
    for line in f:
        if line.startswith("#") or "\t" not in line: continue
        w, wt = line.rstrip("\n").split("\t")
        if len(w) < 2: continue
        # weight 10 ≈ "hello"-common (~7e7), 5 ≈ uncommon (~7e5)
        target = int(math.exp(9 + float(wt) * 0.9))
        words[w] = max(words.get(w, 0), target)
        slang[w] = target

en = sorted(words.items(), key=lambda r: -r[1])
with open(os.path.join(out, "en_words.txt"), "w", encoding="utf-8") as f:
    for w, c in en: f.write(f"{w}\t{c}\n")
print("en_words.txt", len(en))

# Glide typing list: only words a keyboard should produce from a swipe. Google Books
# counts carry OCR / abbreviation noise ("der", "caa", "freq"), so this uses AOSP's
# curated list (minus abbreviations) plus the slang list, ranked by the geometric mean
# of both frequency sources. Stored as round(100 * ln(count)) to stay small.
glide = {}
for w, fr in aosp.items():
    if w in aosp_abbr or not re.fullmatch(r"[a-z]+(?:'[a-z]+)?", w): continue
    est = a * fr + b
    if "'" in w: glide[w] = est
    else: glide[w] = (est + math.log(google[w])) / 2 if w in google else est - 0.5
for w, c in slang.items():
    if re.fullmatch(r"[a-z]+", w): glide[w] = max(glide.get(w, 0), math.log(c))
gl = sorted(glide.items(), key=lambda r: -r[1])[:90000]
with open(os.path.join(out, "en_glide.txt"), "w", encoding="utf-8") as f:
    for w, lc in gl: f.write(f"{w}\t{round(lc * 100)}\n")
print("en_glide.txt", len(gl))

# Next words: SymSpell counts first, then AOSP's ranked lists.
vocab = set(words)
nexts = defaultdict(dict)
with open(os.path.join(src, "frequency_bigramdictionary_en_243_342.txt"), encoding="utf-8-sig") as f:
    for line in f:
        p = line.split()
        if len(p) >= 3 and p[2].isdigit():
            x, y = p[0].lower(), p[1].lower()
            if x in vocab and y in vocab: nexts[x][y] = max(nexts[x].get(y, 0), int(p[2]))
for x, lst in aosp_bi.items():
    if x not in vocab: continue
    base = words.get(x, 1000)
    for y, rank in lst:
        if y in vocab and y not in nexts[x]:
            nexts[x][y] = max(1, int(base / (rank + 3) / 50))
top_prev = {w for w, _ in en[:80000]}
with open(os.path.join(out, "en_bigrams.txt"), "w", encoding="utf-8") as f:
    cnt = 0
    for x in sorted(nexts):
        if x not in top_prev: continue
        top = sorted(nexts[x].items(), key=lambda r: -r[1])[:5]
        f.write(x + "\t" + " ".join(f"{y}:{c}" for y, c in top) + "\n"); cnt += 1
print("en_bigrams.txt", cnt)

def write_simple(name, path, limit):
    rows = sorted(read_counts(path).items(), key=lambda r: -r[1])[:limit]
    with open(os.path.join(out, name), "w", encoding="utf-8") as f:
        for w, c in rows: f.write(f"{w}\t{c}\n")
    print(name, len(rows))

write_simple("fr_words.txt", os.path.join(src, "fr-100k.txt"), 100000)
write_simple("es_words.txt", os.path.join(src, "es-100l.txt"), 100000)
