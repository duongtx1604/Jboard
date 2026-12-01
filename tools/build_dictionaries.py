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

  4. Tatoeba sentences (CC BY 2.0 FR, https://tatoeba.org): ~2M everyday English
     sentences, counted into word pairs / triples for next-word prediction, so the
     keyboard predicts how people talk rather than how books are written.

Usage: python3 tools/build_dictionaries.py <symspell dir> <main_en_US.combined> <eng_sentences.tsv> [held-out.txt]
  held-out.txt: sentences to leave out of the counts (the prediction test set).
"""
import math, os, re, sys
from collections import defaultdict

src, aosp_path, tatoeba_path = sys.argv[1], sys.argv[2], sys.argv[3]
heldout_path = sys.argv[4] if len(sys.argv) > 4 else None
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

aosp, aosp_bi, cur, aosp_abbr, offensive = {}, defaultdict(list), None, set(), set()
aosp_caps, aosp_lower = {}, set()   # how AOSP writes each word (for proper-noun capitals)
with open(aosp_path, encoding="utf-8") as f:
    for line in f:
        if line.startswith(" word="):
            m = re.match(r" word=([^,]+),f=(\d+)", line)
            w, fr = m.group(1), int(m.group(2))
            flags = line
            cur = None
            if "possibly_offensive" in flags: offensive.add(w.lower())
            if "possibly_offensive" in flags or "not_a_word" in flags: continue
            lw = w.lower()
            if fr <= 0 or not word_re.match(lw): continue
            if re.fullmatch(r"[A-Z][a-z]+", w): aosp_caps[lw] = max(aosp_caps.get(lw, (0, w)), (fr, w))
            elif w == lw: aosp_lower.add(lw)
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

# Proper nouns: words AOSP only ever writes with a capital (names, places, days …) and
# that have no lowercase meaning; plus brand spellings. Autocorrect capitalises them.
BRANDS = {"iphone": "iPhone", "ipad": "iPad", "imac": "iMac", "macbook": "MacBook", "airpods": "AirPods", "ios": "iOS",
          "youtube": "YouTube", "whatsapp": "WhatsApp", "tiktok": "TikTok", "instagram": "Instagram", "facebook": "Facebook",
          "google": "Google", "gmail": "Gmail", "netflix": "Netflix", "spotify": "Spotify", "snapchat": "Snapchat",
          "linkedin": "LinkedIn", "paypal": "PayPal", "chatgpt": "ChatGPT", "openai": "OpenAI", "github": "GitHub",
          "playstation": "PlayStation", "xbox": "Xbox", "nintendo": "Nintendo", "samsung": "Samsung", "android": "Android",
          "facetime": "FaceTime", "imessage": "iMessage", "wifi": "Wi-Fi", "bluetooth": "Bluetooth", "uber": "Uber",
          "amazon": "Amazon", "reddit": "Reddit", "discord": "Discord", "twitch": "Twitch", "minecraft": "Minecraft",
          "fortnite": "Fortnite", "roblox": "Roblox", "pokemon": "Pokémon", "xiaomi": "Xiaomi", "oneplus": "OnePlus"}
proper = {lw: w for lw, (fr, w) in aosp_caps.items() if lw not in aosp_lower and lw not in aosp_abbr and fr >= 40 and lw not in offensive}
proper.update(BRANDS)
with open(os.path.join(out, "en_proper.txt"), "w", encoding="utf-8") as f:
    for lw in sorted(proper): f.write(f"{lw}\t{proper[lw]}\n")
print("en_proper.txt", len(proper))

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

# --- Next words -------------------------------------------------------------
# Book counts (SymSpell / Google Books bigrams, plus AOSP's ranked lists) …
vocab = set(words)
book = defaultdict(dict)
with open(os.path.join(src, "frequency_bigramdictionary_en_243_342.txt"), encoding="utf-8-sig") as f:
    for line in f:
        p = line.split()
        if len(p) >= 3 and p[2].isdigit():
            x, y = p[0].lower(), p[1].lower()
            if x in vocab and y in vocab: book[x][y] = max(book[x].get(y, 0), int(p[2]))
for x, lst in aosp_bi.items():
    if x not in vocab: continue
    base = words.get(x, 1000)
    for y, rank in lst:
        if y in vocab and y not in book[x]:
            book[x][y] = max(1, int(base / (rank + 3) / 50))

# … and conversational counts from Tatoeba. "<s>" marks the start of a sentence.
tok_re = re.compile(r"[a-z]+(?:'[a-z]+)?")
def norm(t): return " ".join(tok_re.findall(t.lower().replace("’", "'")))
held = set()
if heldout_path:
    with open(heldout_path, encoding="utf-8") as f: held = {norm(l) for l in f if l.strip()}
NAMES = {"tom", "tom's", "mary", "mary's", "john", "sami", "sami's", "layla", "layla's", "ziri", "rima", "yanni", "skura", "mennad", "baya", "taninna", "alice", "toms"}
bi = defaultdict(lambda: defaultdict(int)); tri = defaultdict(lambda: defaultdict(int)); quad = defaultdict(lambda: defaultdict(int))
# Size / weight knobs (defaults tuned with PredictionReport on the Tatoeba hold-out).
TRI_MIN = int(os.environ.get("NG_TRI_MIN", 8)); TRI_TOP = int(os.environ.get("NG_TRI_TOP", 8))
TRI_MINCOUNT = int(os.environ.get("NG_TRI_MINCOUNT", 2)); TAT_W = float(os.environ.get("NG_TAT_W", 0.75))
QUAD_MIN = int(os.environ.get("NG_QUAD_MIN", 15))  # 0 = no three-word contexts
n_sent = 0
with open(tatoeba_path, encoding="utf-8") as f:
    for line in f:
        parts = line.rstrip("\n").split("\t")
        if len(parts) < 3 or not parts[0].isdigit(): continue
        if int(parts[0]) % 50 == 0: continue            # 2% held out for testing
        toks = tok_re.findall(parts[2].lower().replace("\u2019", "'"))
        if not toks or " ".join(toks) in held: continue
        n_sent += 1
        # Tatoeba's stock characters (Tom, Mary, Sami, Layla, …) are far more common
        # there than in anyone's messages: drop their sentences 9 times out of 10.
        if NAMES.intersection(toks) and int(parts[0]) % 10: continue
        seq = ["<s>"] + toks
        for i in range(1, len(seq)):
            bi[seq[i - 1]][seq[i]] += 1
            if i >= 2: tri[seq[i - 2] + " " + seq[i - 1]][seq[i]] += 1
            if QUAD_MIN and i >= 3: quad[seq[i - 3] + " " + seq[i - 2] + " " + seq[i - 1]][seq[i]] += 1
print("tatoeba sentences counted:", n_sent)

# Apostrophe-less contractions ("dont", "im") are typos to fix, never predictions.
no_apostrophe = {"dont", "cant", "wont", "im", "ive", "youre", "theyre", "isnt", "arent", "didnt", "doesnt", "wasnt",
                 "werent", "couldnt", "shouldnt", "wouldnt", "havent", "hasnt", "hadnt", "thats", "whats", "theres",
                 "heres", "youve", "youll", "theyve", "theyll", "weve", "itll", "yall", "aint", "shouldve", "couldve", "wouldve"}
clean = set(glide) - no_apostrophe
def ok(y): return y in clean and y not in offensive
def probs(counter):
    tot = sum(counter.values())
    return {y: c / tot for y, c in counter.items()} if tot else {}

top_prev = {w for w, _ in en[:80000]} | {"<s>"}
rows = []
for x in sorted(set(bi) | set(book)):
    if x not in top_prev: continue
    pt = probs(bi.get(x, {})); pb = probs(book.get(x, {}))
    nt = sum(bi.get(x, {}).values())
    wt = 0.0 if not pt else (TAT_W if nt >= 20 else TAT_W * 0.67 if nt >= 5 else TAT_W * 0.4) if pb else 1.0
    mix = defaultdict(float)
    for y, p_ in pt.items(): mix[y] += wt * p_
    for y, p_ in pb.items(): mix[y] += (1 - wt) * p_
    top = [(y, p_) for y, p_ in sorted(mix.items(), key=lambda r: -r[1]) if ok(y)][:10]
    top = [(y, p_) for y, p_ in top if p_ >= 0.002]
    if top: rows.append((x, top))
tri_rows = 0
for ctx in sorted(tri):
    c = tri[ctx]; tot = sum(c.values())
    if tot < TRI_MIN: continue
    top = [(y, n / tot) for y, n in sorted(c.items(), key=lambda r: -r[1]) if ok(y) and n >= TRI_MINCOUNT][:TRI_TOP]
    top = [(y, p_) for y, p_ in top if p_ >= 0.02]
    if top: rows.append((ctx, top)); tri_rows += 1
for ctx in sorted(quad) if QUAD_MIN else []:
    c = quad[ctx]; tot = sum(c.values())
    if tot < QUAD_MIN: continue
    top = [(y, n / tot) for y, n in sorted(c.items(), key=lambda r: -r[1]) if ok(y) and n >= TRI_MINCOUNT][:TRI_TOP]
    top = [(y, p_) for y, p_ in top if p_ >= 0.03]
    if top: rows.append((ctx, top)); tri_rows += 1
with open(os.path.join(out, "en_ngrams.txt"), "w", encoding="utf-8") as f:
    for ctx, top in rows:
        f.write(ctx + "\t" + " ".join(f"{y}:{max(1, round(p_ * 10000))}" for y, p_ in top) + "\n")
print("en_ngrams.txt", len(rows) - tri_rows, "word contexts +", tri_rows, "two- and three-word contexts")

def write_simple(name, path, limit):
    rows = sorted(read_counts(path).items(), key=lambda r: -r[1])[:limit]
    with open(os.path.join(out, name), "w", encoding="utf-8") as f:
        for w, c in rows: f.write(f"{w}\t{c}\n")
    print(name, len(rows))

# More languages: FrequencyWords by Hermit Dave (word counts from OpenSubtitles 2018;
# code MIT, data CC BY-SA 4.0), 50k words each. Set FREQ_DIR to the folder holding
# <code>_50k.txt files (https://github.com/hermitdave/FrequencyWords, content/2018).
FREQ_DIR = os.environ.get("FREQ_DIR")
if FREQ_DIR:
    for src_code, out_code in [("it", "it"), ("pt_br", "pt"), ("nl", "nl"), ("pl", "pl"), ("sv", "sv"), ("no", "no"),
                               ("da", "da"), ("tr", "tr"), ("id", "id"), ("uk", "uk"), ("ru", "ru")]:
        path = os.path.join(FREQ_DIR, f"{src_code}_50k.txt")
        if os.path.exists(path): write_simple(f"{out_code}_words.txt", path, 50000)

write_simple("fr_words.txt", os.path.join(src, "fr-100k.txt"), 100000)
write_simple("es_words.txt", os.path.join(src, "es-100l.txt"), 100000)
