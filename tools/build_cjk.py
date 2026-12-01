#!/usr/bin/env python3
"""
Builds the Japanese and Chinese conversion dictionaries.

  ja_kana.txt   hiragana reading <TAB> words, most common first   (JMdict, EDRDG, CC BY-SA 4.0;
                ranked by JMdict's own frequency tags: nf01..nf48, news1/ichi1/spec1/gai1)
  zh_pinyin.txt toneless pinyin  <TAB> words, most common first   (CC-CEDICT, CC BY-SA 4.0;
                ranked by FrequencyWords zh_cn counts, CC BY-SA 4.0)

Usage: python3 tools/build_cjk.py <JMdict_e.gz> <cedict_ts.u8.gz> <zh_cn_50k.txt>
"""
import gzip, os, re, sys, unicodedata
from collections import defaultdict

jm_path, ce_path, zh_freq_path = sys.argv[1:4]
here = os.path.dirname(os.path.abspath(__file__))
out = os.path.join(here, "..", "app", "src", "main", "assets", "dictionaries")

def kata_to_hira(s):
    return "".join(chr(ord(c) - 0x60) if "ァ" <= c <= "ヶ" else c for c in s)

def pri_score(tags):
    """Lower = more common. nfXX buckets of 500 words; the other tags mean 'top ~20k'."""
    best = 99
    for t in tags:
        m = re.match(r"nf(\d\d)", t)
        if m: best = min(best, int(m.group(1)))
    if best == 99 and any(t in ("news1", "ichi1", "spec1", "gai1") for t in tags): best = 49
    if best == 99 and any(t in ("news2", "ichi2", "spec2", "gai2") for t in tags): best = 70
    return best

# --- Japanese -----------------------------------------------------------------
ja = defaultdict(dict)   # reading -> {word: score}
with gzip.open(jm_path, "rt", encoding="utf-8") as f:
    entry = []
    for line in f:
        if line.startswith("<entry>"): entry = []
        entry.append(line)
        if not line.startswith("</entry>"): continue
        text = "".join(entry)
        kebs = re.findall(r"<k_ele>(.*?)</k_ele>", text, re.S)
        rebs = re.findall(r"<r_ele>(.*?)</r_ele>", text, re.S)
        if not kebs: continue
        kforms = [(re.search(r"<keb>(.*?)</keb>", k).group(1), re.findall(r"<ke_pri>(.*?)</ke_pri>", k)) for k in kebs]
        for r in rebs:
            reb = re.search(r"<reb>(.*?)</reb>", r).group(1)
            rpri = re.findall(r"<re_pri>(.*?)</re_pri>", r)
            restr = re.findall(r"<re_restr>(.*?)</re_restr>", r)
            if "<re_nokanji/>" in r: continue
            key = kata_to_hira(reb)
            if not re.fullmatch(r"[ぁ-ゖー]+", key): continue
            for keb, kpri in kforms:
                if restr and keb not in restr: continue
                sc = pri_score(kpri + rpri) if kpri else pri_score(rpri) + 10
                if sc >= 99: continue
                ja[key][keb] = min(ja[key].get(keb, 99), sc)
with open(os.path.join(out, "ja_kana.txt"), "w", encoding="utf-8") as f:
    n = 0
    for key in sorted(ja):
        words = [w for w, s in sorted(ja[key].items(), key=lambda kv: kv[1])][:8]
        f.write(key + "\t" + " ".join(words) + "\n"); n += 1
print("ja_kana.txt", n, "readings")

# --- Chinese ------------------------------------------------------------------
freq = {}
with open(zh_freq_path, encoding="utf-8") as f:
    for line in f:
        p = line.split()
        if len(p) == 2 and p[1].isdigit(): freq[p[0]] = int(p[1])
zh = defaultdict(dict)
with gzip.open(ce_path, "rt", encoding="utf-8") as f:
    for line in f:
        if line.startswith("#"): continue
        m = re.match(r"(\S+) (\S+) \[([^\]]+)\]", line)
        if not m: continue
        simp, py = m.group(2), m.group(3)
        if not re.fullmatch(r"[一-鿿]+", simp): continue
        key = re.sub(r"[^a-z]", "", py.lower().replace("u:", "v"))
        if not key: continue
        c = freq.get(simp, 0)
        if c == 0 and len(simp) > 1: continue   # multi-character words: only ones people actually use
        zh[key][simp] = max(zh[key].get(simp, 0), c)
with open(os.path.join(out, "zh_pinyin.txt"), "w", encoding="utf-8") as f:
    n = 0
    for key in sorted(zh):
        words = [w for w, c in sorted(zh[key].items(), key=lambda kv: -kv[1])][:10]
        f.write(key + "\t" + " ".join(words) + "\n"); n += 1
print("zh_pinyin.txt", n, "keys")
