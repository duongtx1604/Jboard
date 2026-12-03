#!/usr/bin/env python3
"""
Next-word prediction data for every language with a word list (1.6.0), built the same
way as English's Tatoeba part: two- and three-word contexts from Tatoeba sentences
(CC BY 2.0 FR, https://tatoeba.org), 2% held out (id % 50 == 0) for the benchmark.
Also writes the Arabic word list (FrequencyWords, OpenSubtitles 2018, CC BY-SA 4.0).

    python3 tools/build_ngrams_multi.py /path/to/download/cache

Outputs packs/dictionaries/<code>_ngrams.txt (downloaded on demand by the app) and
app/src/test/resources/pred/<code>.txt (held-out sentences for MultiLanguageReport).
"""
import bz2, os, re, sys, urllib.request
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PACKS = ROOT / "packs" / "dictionaries"
HELD = ROOT / "app/src/test/resources/pred"
LANGS = {"es": "spa", "fr": "fra", "de": "deu", "ru": "rus", "it": "ita", "pt": "por", "nl": "nld", "pl": "pol",
         "sv": "swe", "no": "nob", "da": "dan", "tr": "tur", "id": "ind", "uk": "ukr", "ar": "ara"}
# Tatoeba's stock characters are far more common there than in real messages.
NAMES = {"tom", "mary", "john", "sami", "layla", "ziri", "rima", "yanni", "skura", "mennad", "baya", "taninna", "alice",
         "тому", "том", "мэри", "томом", "тома", "мері", "томові"}
TOK = re.compile(r"[^\W\d_](?:[^\W\d_]|['’\-](?=[^\W\d_]))*", re.UNICODE)
TRI_MIN, TRI_TOP, MINCOUNT = 6, 8, 2


def fetch(url, dest):
    if not dest.exists():
        print("downloading", url)
        req = urllib.request.Request(url, headers={"User-Agent": "ios-keyboard-android build"})
        with urllib.request.urlopen(req, timeout=120) as r, open(dest, "wb") as f:
            f.write(r.read())
    return dest


def words_of(code):
    f = PACKS / f"{code}_words.txt"
    out = {}
    for i, line in enumerate(f.read_text(encoding="utf-8").splitlines()):
        w = line.split("\t")[0].lower()
        if w and w not in out: out[w] = i
    return out


def build(code, cache):
    tat = fetch(f"https://downloads.tatoeba.org/exports/per_language/{LANGS[code]}/{LANGS[code]}_sentences.tsv.bz2",
                cache / f"{code}_sentences.tsv.bz2")
    vocab = words_of(code)
    top = {w for w, r in vocab.items() if r < 80000}
    bi = defaultdict(lambda: defaultdict(int)); tri = defaultdict(lambda: defaultdict(int))
    held, n = [], 0
    with bz2.open(tat, "rt", encoding="utf-8") as f:
        for line in f:
            parts = line.rstrip("\n").split("\t")
            if len(parts) < 3 or not parts[0].isdigit(): continue
            toks = TOK.findall(parts[2].lower().replace("’", "'"))
            if not toks: continue
            if int(parts[0]) % 50 == 0:
                if len(held) < 300 and 3 <= len(toks) <= 14 and all(t in vocab for t in toks) and not NAMES.intersection(toks):
                    held.append(" ".join(toks))
                continue
            if NAMES.intersection(toks) and int(parts[0]) % 10: continue
            n += 1
            seq = ["<s>"] + toks
            for i in range(1, len(seq)):
                bi[seq[i - 1]][seq[i]] += 1
                if i >= 2: tri[seq[i - 2] + " " + seq[i - 1]][seq[i]] += 1
    def ok(y): return y in vocab
    rows = []
    for x in sorted(bi):
        if x != "<s>" and x not in top: continue
        c = bi[x]; tot = sum(c.values())
        if tot < 2: continue
        best = [(y, k / tot) for y, k in sorted(c.items(), key=lambda r: -r[1]) if ok(y)][:10]
        best = [(y, p) for y, p in best if p >= 0.004]
        if best: rows.append((x, best))
    n_tri = 0
    for ctx in sorted(tri):
        c = tri[ctx]; tot = sum(c.values())
        if tot < TRI_MIN: continue
        best = [(y, k / tot) for y, k in sorted(c.items(), key=lambda r: -r[1]) if ok(y) and k >= MINCOUNT][:TRI_TOP]
        best = [(y, p) for y, p in best if p >= 0.03]
        if best: rows.append((ctx, best)); n_tri += 1
    with open(PACKS / f"{code}_ngrams.txt", "w", encoding="utf-8") as f:
        for ctx, best in rows:
            f.write(ctx + "\t" + " ".join(f"{y}:{max(1, round(p * 10000))}" for y, p in best) + "\n")
    HELD.mkdir(parents=True, exist_ok=True)
    (HELD / f"{code}.txt").write_text("\n".join(held) + "\n", encoding="utf-8")
    print(f"{code}: {n} sentences, {len(rows) - n_tri} word + {n_tri} two-word contexts, {len(held)} held out")


def arabic_words(cache):
    src = fetch("https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/ar/ar_50k.txt", cache / "ar_50k.txt")
    arabic = re.compile(r"^[ء-يٱ-ۓ]+$")
    rows = []
    for line in src.read_text(encoding="utf-8").splitlines():
        p = line.split(" ")
        if len(p) == 2 and arabic.match(p[0]) and p[1].isdigit(): rows.append((p[0], int(p[1])))
    with open(PACKS / "ar_words.txt", "w", encoding="utf-8") as f:
        for w, c in rows: f.write(f"{w}\t{c}\n")
    print("ar_words.txt", len(rows))


if __name__ == "__main__":
    cache = Path(sys.argv[1]); cache.mkdir(parents=True, exist_ok=True)
    arabic_words(cache)
    for code in (sys.argv[2:] or LANGS):
        build(code, cache)
