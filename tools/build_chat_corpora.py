#!/usr/bin/env python3
"""
Download and clean open-source conversational corpora for Jboard FST v2 assets.

Output directory (default: $JBOARD_CORPUS_DIR, else ./corpora):
  - en_chat_ngrams.txt      (OPUS OpenSubtitles en + SymSpell 243k bigrams)
  - en_misspellings.txt     (Wikipedia common misspellings + curated mobile typos)
  - vi_chat_ngrams.txt      (OPUS OpenSubtitles vi + Underthesea Viet74K)
  - vi_compounds.txt        (Underthesea / Viet74K cleaned compounds)
  - ko_chat_ngrams.txt      (OPUS OpenSubtitles ko + Korpora ChatbotData + NSMC ratings)
  - ko_spacing_counts.txt   (soyspacing-style in-word and boundary cohesion counts)
  - ko_hanja.txt            (Unicode Unihan kHangul + libhangul Sino-Korean word mappings)

100% build-time offline data preparation; no network calls happen inside the Android app.
"""

from __future__ import annotations

import argparse
import csv
import io
import os
import re
import sys
import unicodedata
import urllib.request
import zipfile
import zlib
from collections import Counter, defaultdict
from pathlib import Path
from typing import Iterable, Iterator

# Same resolution as rust/fst-builder: $JBOARD_CORPUS_DIR, else ./corpora.
DEFAULT_OUT_DIR = Path(os.environ.get("JBOARD_CORPUS_DIR", "corpora"))

# Open-source corpus URLs
OPUS_EN_URL = "https://object.pouta.csc.fi/OPUS-OpenSubtitles/v2018/mono/en.txt.gz"
OPUS_VI_URL = "https://object.pouta.csc.fi/OPUS-OpenSubtitles/v2018/mono/vi.txt.gz"
OPUS_KO_URL = "https://object.pouta.csc.fi/OPUS-OpenSubtitles/v2018/mono/ko.txt.gz"
SYMSPELL_BIGRAMS_URL = (
    "https://raw.githubusercontent.com/wolfgarbe/SymSpell/master/SymSpell/"
    "frequency_bigramdictionary_en_243_342.txt"
)
CHATBOT_DATA_URL = (
    "https://raw.githubusercontent.com/songys/Chatbot_data/master/ChatbotData.csv"
)
NSMC_RATINGS_URL = "https://raw.githubusercontent.com/e9t/nsmc/master/ratings.txt"
VIET74K_URL = (
    "https://raw.githubusercontent.com/duyet/vietnamese-wordlist/master/Viet74K.txt"
)
UNDERTHESEA_WORDS_URL = (
    "https://raw.githubusercontent.com/undertheseanlp/dictionary/master/dictionary/words.txt"
)
WIKI_MISSPELLINGS_URL = (
    "https://en.wikipedia.org/wiki/Wikipedia:Lists_of_common_misspellings/"
    "For_machines?action=raw"
)
BIRKBECK_MISSPELLINGS_URL = "https://www.dcs.bbk.ac.uk/~ROGER/missp.dat"
UNIHAN_ZIP_URL = "https://www.unicode.org/Public/UCD/latest/ucd/Unihan.zip"
LIBHANGUL_HANJA_URL = (
    "https://raw.githubusercontent.com/libhangul/libhangul/main/data/hanja/hanja.txt"
)

USER_AGENT = "JboardCorporaBuilder/2.0 (+https://github.com/jboard-ime)"

EN_TOKEN_RE = re.compile(r"[a-z]+(?:'[a-z]+)?")
EN_PLAIN_RE = re.compile(r"^[a-z]{2,24}$")
VI_LETTERS = set(
    "abcdeghiklmnopqrstuvxy"
    "àáảãạăằắẳẵặâầấẩẫậđ"
    "èéẻẽẹêềếểễệ"
    "ìíỉĩị"
    "òóỏõọôồốổỗộơờớởỡợ"
    "ùúủũụưừứửữự"
    "ỳýỷỹỵ"
)
VI_TOKEN_RE = re.compile(r"[^\s\d.,!?;:\"'()\[\]{}<>/\\|@#$%^&*+=~`_–—…]+")
KO_WORD_RE = re.compile(r"[가-힣]{1,16}")
HANJA_RE = re.compile(r"^[\u4E00-\u9FFF\u3400-\u4DBF\uF900-\uFAFF]+$")
HANGUL_RE = re.compile(r"^[가-힣]+$")

# Curated high-frequency 1- and 2-edit mobile typing misspellings
CURATED_EN_MISSPELLINGS: list[tuple[str, str, int]] = [
    ("tommorow", "tomorrow", 950_000),
    ("tomorow", "tomorrow", 940_000),
    ("tommorrow", "tomorrow", 930_000),
    ("definately", "definitely", 950_000),
    ("definatly", "definitely", 940_000),
    ("definetly", "definitely", 935_000),
    ("seperate", "separate", 950_000),
    ("seperately", "separately", 900_000),
    ("calender", "calendar", 950_000),
    ("accomodate", "accommodate", 950_000),
    ("acommodate", "accommodate", 920_000),
    ("occured", "occurred", 950_000),
    ("occuring", "occurring", 920_000),
    ("recieve", "receive", 950_000),
    ("recieved", "received", 930_000),
    ("beleive", "believe", 940_000),
    ("acheive", "achieve", 920_000),
    ("wierd", "weird", 930_000),
    ("untill", "until", 940_000),
    ("becuase", "because", 940_000),
    ("becasue", "because", 930_000),
    ("beacuse", "because", 925_000),
    ("thier", "their", 940_000),
    ("freind", "friend", 935_000),
    ("freinds", "friends", 920_000),
    ("goverment", "government", 930_000),
    ("enviroment", "environment", 925_000),
    ("independant", "independent", 920_000),
    ("neccessary", "necessary", 940_000),
    ("necesary", "necessary", 930_000),
    ("nessessary", "necessary", 910_000),
    ("embarass", "embarrass", 920_000),
    ("embarassing", "embarrassing", 915_000),
    ("recomend", "recommend", 935_000),
    ("reccomend", "recommend", 930_000),
    ("bussiness", "business", 930_000),
    ("buisness", "business", 935_000),
    ("adress", "address", 930_000),
    ("addres", "address", 910_000),
    ("begining", "beginning", 925_000),
    ("comming", "coming", 930_000),
    ("runing", "running", 915_000),
    ("writting", "writing", 925_000),
    ("wich", "which", 940_000),
    ("whcih", "which", 920_000),
    ("realy", "really", 935_000),
    ("truely", "truly", 920_000),
    ("finaly", "finally", 925_000),
    ("usualy", "usually", 920_000),
    ("basicly", "basically", 925_000),
    ("actualy", "actually", 930_000),
    ("probly", "probably", 925_000),
    ("probaly", "probably", 920_000),
    ("probabaly", "probably", 915_000),
    ("restaraunt", "restaurant", 935_000),
    ("resturant", "restaurant", 930_000),
    ("resteraunt", "restaurant", 920_000),
    ("febuary", "february", 925_000),
    ("wensday", "wednesday", 930_000),
    ("wednsday", "wednesday", 925_000),
    ("thrusday", "thursday", 920_000),
    ("intresting", "interesting", 930_000),
    ("diffrent", "different", 935_000),
    ("diferent", "different", 925_000),
    ("existance", "existence", 915_000),
    ("maintainance", "maintenance", 920_000),
    ("millenium", "millennium", 910_000),
    ("mispell", "misspell", 915_000),
    ("noticable", "noticeable", 915_000),
    ("ocasion", "occasion", 920_000),
    ("occassion", "occasion", 915_000),
    ("persistant", "persistent", 910_000),
    ("posession", "possession", 915_000),
    ("privelege", "privilege", 920_000),
    ("priviledge", "privilege", 920_000),
    ("publicly", "publicly", 1),  # filtered out because typo == correction
    ("publically", "publicly", 910_000),
    ("questionaire", "questionnaire", 910_000),
    ("refered", "referred", 915_000),
    ("relevent", "relevant", 920_000),
    ("religous", "religious", 915_000),
    ("remeber", "remember", 935_000),
    ("rythm", "rhythm", 915_000),
    ("shedule", "schedule", 930_000),
    ("scedule", "schedule", 925_000),
    ("secratary", "secretary", 910_000),
    ("sence", "sense", 915_000),
    ("similiar", "similar", 920_000),
    ("speach", "speech", 915_000),
    ("sucess", "success", 925_000),
    ("sucessful", "successful", 920_000),
    ("supercede", "supersede", 910_000),
    ("suprise", "surprise", 930_000),
    ("surprize", "surprise", 920_000),
    ("temperture", "temperature", 915_000),
    ("tendancy", "tendency", 910_000),
    ("therefor", "therefore", 915_000),
    ("threshhold", "threshold", 910_000),
    ("tounge", "tongue", 915_000),
    ("unfortunatly", "unfortunately", 925_000),
    ("vaccuum", "vacuum", 915_000),
    ("vacume", "vacuum", 910_000),
    ("vehical", "vehicle", 915_000),
    ("visable", "visible", 915_000),
    ("wether", "whether", 920_000),
    ("wher", "where", 925_000),
    ("yuor", "your", 940_000),
    ("yuo", "you", 940_000),
    ("teh", "the", 950_000),
    ("adn", "and", 945_000),
    ("taht", "that", 945_000),
    ("waht", "what", 940_000),
    ("woudl", "would", 940_000),
    ("coudl", "could", 940_000),
    ("shoudl", "should", 940_000),
    ("abotu", "about", 935_000),
    ("jsut", "just", 940_000),
    ("dont", "don't", 930_000),
    ("cant", "can't", 930_000),
    ("wont", "won't", 925_000),
    ("didnt", "didn't", 930_000),
    ("doesnt", "doesn't", 930_000),
    ("isnt", "isn't", 925_000),
    ("wasnt", "wasn't", 925_000),
    ("werent", "weren't", 920_000),
    ("havent", "haven't", 925_000),
    ("hasnt", "hasn't", 920_000),
    ("hadnt", "hadn't", 920_000),
    ("wouldnt", "wouldn't", 925_000),
    ("couldnt", "couldn't", 925_000),
    ("shouldnt", "shouldn't", 925_000),
    ("im", "I'm", 910_000),
]

# Offensive / taboo Sino-Korean Hanja compounds that must never be suggested
TABOO_HANJA_WORDS: frozenset[str] = frozenset(
    {
        "屍姦",
        "強姦",
        "强姦",
        "輪姦",
        "姦通",
        "姦淫",
        "倒錯",
        "屍諫",
        "亂交",
        "性交",
        "賣春",
        "賣淫",
        "淫亂",
        "淫行",
        "淫慾",
        "淫欲",
        "獸姦",
        "近親姦",
        "和姦",
        "私通",
        "凌辱",
        "縊死",
    }
)
TABOO_HANJA_CHARS: frozenset[str] = frozenset({"姦"})

# High-frequency native Korean words whose obscure Hanja homophones (e.g. 사랑 -> 舍廊)
# are noise in everyday mobile typing
PURE_KOREAN_SKIP_HANJA: frozenset[str] = frozenset(
    {
        "사랑",
        "우리",
        "정말",
        "혼자",
        "다시",
        "나무",
        "노래",
        "생각",
        "아기",
        "어제",
        "조금",
        "소리",
    }
)


def is_taboo_or_obscure_hanja(hangul: str, hanja: str) -> bool:
    if hangul in PURE_KOREAN_SKIP_HANJA:
        return True
    if hanja in TABOO_HANJA_WORDS:
        return True
    if any(ch in TABOO_HANJA_CHARS for ch in hanja):
        return True
    return False


# Curated high-frequency Sino-Korean Hangul -> Hanja mappings
CURATED_KO_HANJA: list[tuple[str, str, int]] = [
    ("한국", "韓國", 990_000),
    ("시간", "時間", 985_000),
    ("대한민국", "大韓民國", 980_000),
    ("한자", "漢字", 975_000),
    ("한국어", "韓國語", 970_000),
    ("경제", "經濟", 960_000),
    ("사회", "社會", 955_000),
    ("문화", "文化", 950_000),
    ("정치", "政治", 945_000),
    ("교육", "敎育", 940_000),
    ("과학", "科學", 935_000),
    ("기술", "技術", 930_000),
    ("역사", "歷史", 925_000),
    ("세계", "世界", 920_000),
    ("국가", "國家", 915_000),
    ("정부", "政府", 910_000),
    ("국민", "國民", 905_000),
    ("회사", "會社", 900_000),
    ("학교", "學校", 895_000),
    ("대학", "大學", 890_000),
    ("학생", "學生", 885_000),
    ("선생", "先生", 880_000),
    ("가족", "家族", 875_000),
    ("부모", "父母", 870_000),
    ("친구", "親舊", 865_000),
    ("생활", "生活", 860_000),
    ("건강", "健康", 855_000),
    ("행복", "幸福", 850_000),
    ("평화", "平和", 845_000),
    ("자유", "自由", 840_000),
    ("민주", "民主", 835_000),
    ("정의", "正義", 830_000),
    ("진실", "眞實", 825_000),
    ("문제", "問題", 820_000),
    ("해결", "解決", 815_000),
    ("방법", "方法", 810_000),
    ("결과", "結果", 805_000),
    ("원인", "原因", 800_000),
    ("이유", "理由", 795_000),
    ("목적", "目的", 790_000),
    ("목표", "目標", 785_000),
    ("계획", "計劃", 780_000),
    ("준비", "準備", 775_000),
    ("시작", "始作", 770_000),
    ("완료", "完了", 765_000),
    ("성공", "成功", 760_000),
    ("실패", "失敗", 755_000),
    ("노력", "努力", 750_000),
    ("경험", "經驗", 745_000),
    ("지식", "知識", 740_000),
    ("정보", "情報", 735_000),
    ("자료", "資料", 730_000),
    ("내용", "內容", 725_000),
    ("확인", "確認", 720_000),
    ("연락", "連絡", 715_000),
    ("전화", "電話", 710_000),
    ("약속", "約束", 705_000),
    ("일정", "日程", 700_000),
    ("회의", "會議", 695_000),
    ("업무", "業務", 690_000),
]


def log(msg: str) -> None:
    print(f"[build_chat_corpora] {msg}", flush=True)


def download_file(url: str, dest: Path, force: bool = False, timeout: int = 120) -> Path:
    dest.parent.mkdir(parents=True, exist_ok=True)
    if dest.exists() and dest.stat().st_size > 0 and not force:
        log(f"Using cached {dest.name} ({dest.stat().st_size:,} bytes)")
        return dest
    log(f"Downloading {url} -> {dest.name}")
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    tmp = dest.with_suffix(dest.suffix + ".part")
    with urllib.request.urlopen(req, timeout=timeout) as resp, open(tmp, "wb") as out:
        while True:
            chunk = resp.read(65536)
            if not chunk:
                break
            out.write(chunk)
    tmp.replace(dest)
    log(f"Downloaded {dest.name} ({dest.stat().st_size:,} bytes)")
    return dest


def stream_gzip_lines(
    url: str,
    cache_path: Path,
    max_lines: int,
    force: bool = False,
    timeout: int = 120,
) -> Iterator[str]:
    """
    Streams up to `max_lines` UTF-8 lines from a remote .gz file (such as OPUS OpenSubtitles)
    and caches the plain text slice locally so re-runs are instantaneous and never download
    multi-gigabyte archives in full.
    """
    cache_path.parent.mkdir(parents=True, exist_ok=True)
    if cache_path.exists() and cache_path.stat().st_size > 0 and not force:
        log(f"Using cached OPUS slice {cache_path.name}")
        with open(cache_path, "r", encoding="utf-8", errors="ignore") as f:
            for i, line in enumerate(f):
                if i >= max_lines:
                    break
                yield line
        return

    log(f"Streaming up to {max_lines:,} lines from {url}")
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    decompressor = zlib.decompressobj(16 + zlib.MAX_WBITS)
    tmp = cache_path.with_suffix(".part")
    count = 0
    buf = b""
    with urllib.request.urlopen(req, timeout=timeout) as resp, open(
        tmp, "w", encoding="utf-8"
    ) as out:
        while count < max_lines:
            compressed = resp.read(65536)
            if not compressed:
                break
            buf += decompressor.decompress(compressed)
            while b"\n" in buf and count < max_lines:
                raw_line, buf = buf.split(b"\n", 1)
                line = raw_line.decode("utf-8", errors="ignore").strip()
                if line:
                    out.write(line + "\n")
                    count += 1
                    yield line
    tmp.replace(cache_path)
    log(f"Cached {count:,} lines to {cache_path.name}")


def is_valid_vi_syllable(tok: str) -> bool:
    if not tok or len(tok) > 10:
        return False
    return all(ch in VI_LETTERS for ch in tok)


def damerau_levenshtein(a: str, b: str) -> int:
    la, lb = len(a), len(b)
    if abs(la - lb) > 3:
        return abs(la - lb)
    d = [[0] * (lb + 1) for _ in range(la + 1)]
    for i in range(la + 1):
        d[i][0] = i
    for j in range(lb + 1):
        d[0][j] = j
    for i in range(1, la + 1):
        for j in range(1, lb + 1):
            cost = 0 if a[i - 1] == b[j - 1] else 1
            d[i][j] = min(
                d[i - 1][j] + 1,
                d[i][j - 1] + 1,
                d[i - 1][j - 1] + cost,
            )
            if (
                i > 1
                and j > 1
                and a[i - 1] == b[j - 2]
                and a[i - 2] == b[j - 1]
            ):
                d[i][j] = min(d[i][j], d[i - 2][j - 2] + 1)
    return d[la][lb]


def build_en_chat_ngrams(
    raw_dir: Path,
    out_dir: Path,
    en_lines: int,
    max_bigrams: int,
    max_trigrams: int,
    force: bool,
) -> None:
    bigrams: Counter[tuple[str, str]] = Counter()
    trigrams: Counter[tuple[str, str, str]] = Counter()

    # 1. Stream OPUS OpenSubtitles en
    opus_slice = raw_dir / f"opus_en_{en_lines}.txt"
    for line in stream_gzip_lines(OPUS_EN_URL, opus_slice, en_lines, force=force):
        tokens = EN_TOKEN_RE.findall(line.lower())
        tokens = [t for t in tokens if 1 <= len(t) <= 20 and not t.startswith("'") and not t.endswith("'")]
        n = len(tokens)
        for i in range(n - 1):
            bigrams[(tokens[i], tokens[i + 1])] += 2
        for i in range(n - 2):
            trigrams[(tokens[i], tokens[i + 1], tokens[i + 2])] += 2

    # 2. Merge SymSpell frequency_bigramdictionary_en_243_342.txt
    symspell_path = download_file(
        SYMSPELL_BIGRAMS_URL,
        raw_dir / "frequency_bigramdictionary_en_243_342.txt",
        force=force,
    )
    with open(symspell_path, "r", encoding="utf-8", errors="ignore") as f:
        for line in f:
            parts = line.strip().split()
            if len(parts) < 3:
                continue
            w1, w2 = parts[0].lower(), parts[1].lower()
            if not (EN_PLAIN_RE.match(w1) or w1 in ("i", "a")):
                continue
            if not (EN_PLAIN_RE.match(w2) or w2 in ("i", "a")):
                continue
            try:
                cnt = int(parts[2])
            except ValueError:
                continue
            # Scale SymSpell web-corpus counts (6.4M..177B) down to OPUS subtitle scale (1..~35k)
            # so conversational OPUS bigrams & contractions stay prominent and weights never clamp.
            scaled = max(1, cnt // 5_000_000)
            bigrams[(w1, w2)] += scaled

    out_path = out_dir / "en_chat_ngrams.txt"
    written = 0
    with open(out_path, "w", encoding="utf-8") as out:
        for (w1, w2), cnt in bigrams.most_common(max_bigrams):
            if cnt < 2:
                break
            out.write(f"{w1}\t{w2}\t{cnt}\n")
            written += 1
        for (w1, w2, w3), cnt in trigrams.most_common(max_trigrams):
            if cnt < 3:
                break
            out.write(f"{w1} {w2}\t{w3}\t{cnt}\n")
            written += 1
    log(f"Wrote {out_path.name}: {written:,} EN chat n-grams")


def build_en_misspellings(raw_dir: Path, out_dir: Path, force: bool) -> None:
    wiki_path = download_file(
        WIKI_MISSPELLINGS_URL,
        raw_dir / "wikipedia_misspellings_for_machines.txt",
        force=force,
    )

    # Load known valid English words from repo asset (if available) to avoid mapping real words
    valid_en: set[str] = set()
    en_words_asset = Path("app/src/main/assets/dictionaries/en_words.txt")
    if en_words_asset.exists():
        with open(en_words_asset, "r", encoding="utf-8", errors="ignore") as f:
            for line in f:
                parts = line.strip().split("\t")
                if parts and EN_PLAIN_RE.match(parts[0].lower()):
                    valid_en.add(parts[0].lower())

    pairs: dict[str, tuple[str, int]] = {}

    # 1. Wikipedia common misspellings
    with open(wiki_path, "r", encoding="utf-8", errors="ignore") as f:
        for line in f:
            line = line.strip()
            if "->" not in line or line.startswith("<") or line.startswith("{"):
                continue
            left, right = line.split("->", 1)
            typo = left.strip().lower()
            if not re.match(r"^[a-z]{3,24}$", typo):
                continue
            # Take first valid single-word correction
            candidates = [c.strip().lower() for c in right.split(",")]
            correction = ""
            for cand in candidates:
                if re.match(r"^[a-z']{3,24}$", cand) and cand != typo:
                    correction = cand
                    break
            if not correction:
                continue
            dist = damerau_levenshtein(typo, correction)
            if 1 <= dist <= 2:
                weight = 650_000 if dist == 2 else 550_000
                pairs[typo] = (correction, weight)

    # 2. Birkbeck spelling error corpus (supplement real human 2-edit misspellings)
    try:
        birkbeck_path = download_file(
            BIRKBECK_MISSPELLINGS_URL,
            raw_dir / "birkbeck_missp.dat",
            force=force,
        )
        added_birkbeck_2edit = 0
        current_correct = ""
        with open(birkbeck_path, "r", encoding="latin-1", errors="ignore") as f:
            for line in f:
                tok = line.strip().lower()
                if not tok:
                    continue
                if tok.startswith("$"):
                    cand = tok[1:].strip()
                    if (
                        re.match(r"^[a-z]{4,20}$", cand)
                        and (not valid_en or cand in valid_en)
                    ):
                        current_correct = cand
                    else:
                        current_correct = ""
                    continue
                if not current_correct or added_birkbeck_2edit >= 1_800:
                    continue
                if not re.match(r"^[a-z]{4,20}$", tok):
                    continue
                if tok == current_correct or tok in pairs or tok in valid_en:
                    continue
                if damerau_levenshtein(tok, current_correct) == 2:
                    pairs[tok] = (current_correct, 450_000)
                    added_birkbeck_2edit += 1
    except Exception as exc:
        log(f"Optional Birkbeck corpus skipped ({exc})")

    # 3. Merge curated high-frequency mobile typos
    for typo, correction, weight in CURATED_EN_MISSPELLINGS:
        t = typo.lower().strip()
        c = correction.strip()
        if t == c.lower() or not t:
            continue
        pairs[t] = (c, weight)

    out_path = out_dir / "en_misspellings.txt"
    with open(out_path, "w", encoding="utf-8") as out:
        for typo in sorted(pairs.keys()):
            corr, weight = pairs[typo]
            out.write(f"{typo}\t{corr}\t{weight}\n")
    two_edit = sum(
        1 for t, (c, _) in pairs.items() if damerau_levenshtein(t, c.lower()) == 2
    )
    log(
        f"Wrote {out_path.name}: {len(pairs):,} pairs ({two_edit:,} exact 2-edit pairs)"
    )


def build_vi_chat_ngrams(
    raw_dir: Path,
    out_dir: Path,
    vi_lines: int,
    max_bigrams: int,
    max_trigrams: int,
    force: bool,
) -> None:
    bigrams: Counter[tuple[str, str]] = Counter()
    trigrams: Counter[tuple[str, str, str]] = Counter()

    # 1. Stream OPUS OpenSubtitles vi
    opus_slice = raw_dir / f"opus_vi_{vi_lines}.txt"
    for line in stream_gzip_lines(OPUS_VI_URL, opus_slice, vi_lines, force=force):
        norm = unicodedata.normalize("NFC", line).lower()
        raw_tokens = VI_TOKEN_RE.findall(norm)
        tokens = [t for t in raw_tokens if is_valid_vi_syllable(t)]
        n = len(tokens)
        for i in range(n - 1):
            bigrams[(tokens[i], tokens[i + 1])] += 2
        for i in range(n - 2):
            trigrams[(tokens[i], tokens[i + 1], tokens[i + 2])] += 2

    # 2. Download Viet74K & Underthesea dictionary words
    viet74k_path = download_file(
        VIET74K_URL, raw_dir / "Viet74K.txt", force=force
    )
    underthesea_path = download_file(
        UNDERTHESEA_WORDS_URL, raw_dir / "underthesea_words.txt", force=force
    )

    compounds: set[str] = set()
    for dict_path in (viet74k_path, underthesea_path):
        with open(dict_path, "r", encoding="utf-8", errors="ignore") as f:
            for line in f:
                norm = unicodedata.normalize("NFC", line).strip().lower()
                if not norm or "-" in norm:
                    continue
                # Underthesea words.txt may contain JSON lines or plain lines
                if norm.startswith("{"):
                    m = re.search(r'"text"\s*:\s*"([^"]+)"', norm)
                    if not m:
                        continue
                    norm = m.group(1).strip().lower()
                parts = norm.split()
                if all(is_valid_vi_syllable(p) for p in parts):
                    if 1 <= len(parts) <= 3:
                        compounds.add(" ".join(parts))
                    if len(parts) == 2:
                        bigrams[(parts[0], parts[1])] += 5
                    elif len(parts) == 3:
                        trigrams[(parts[0], parts[1], parts[2])] += 5
                        bigrams[(parts[0], parts[1])] += 2

    # Refresh vi_compounds.txt only if missing or forced
    vi_compounds_out = out_dir / "vi_compounds.txt"
    if force or not vi_compounds_out.exists():
        with open(vi_compounds_out, "w", encoding="utf-8") as out:
            for item in sorted(compounds):
                out.write(item + "\n")
        log(f"Wrote {vi_compounds_out.name}: {len(compounds):,} entries")

    out_path = out_dir / "vi_chat_ngrams.txt"
    written = 0
    with open(out_path, "w", encoding="utf-8") as out:
        for (w1, w2), cnt in bigrams.most_common(max_bigrams):
            if cnt < 2:
                break
            out.write(f"{w1}\t{w2}\t{cnt}\n")
            written += 1
        for (w1, w2, w3), cnt in trigrams.most_common(max_trigrams):
            if cnt < 3:
                break
            out.write(f"{w1} {w2}\t{w3}\t{cnt}\n")
            written += 1
    log(f"Wrote {out_path.name}: {written:,} VI chat n-grams")


def update_ko_spacing_counts(
    words: list[str],
    in_word: Counter[str],
    boundary: Counter[str],
    weight: int = 1,
) -> None:
    """
    Accumulates soyspacing-style character cohesion counts:
      - in_word: contiguous 2- and 3-syllable Hangul substrings within a single eojeol
      - boundary: adjacent Hangul substrings across a word space ('<left> <right>')
    """
    for w in words:
        lw = len(w)
        if lw >= 2:
            for i in range(lw - 1):
                in_word[w[i : i + 2]] += weight
        if lw >= 3:
            for i in range(lw - 2):
                in_word[w[i : i + 3]] += weight
    for i in range(len(words) - 1):
        w1, w2 = words[i], words[i + 1]
        # 1+1 boundary (most general)
        boundary[f"{w1[-1]} {w2[0]}"] += weight
        # 2+1 and 1+2 context boundaries
        if len(w1) >= 2:
            boundary[f"{w1[-2:]} {w2[0]}"] += weight
        if len(w2) >= 2:
            boundary[f"{w1[-1]} {w2[:2]}"] += weight


def build_ko_chat_and_spacing(
    raw_dir: Path,
    out_dir: Path,
    ko_lines: int,
    max_bigrams: int,
    max_trigrams: int,
    max_spacing: int,
    force: bool,
) -> None:
    bigrams: Counter[tuple[str, str]] = Counter()
    trigrams: Counter[tuple[str, str, str]] = Counter()
    in_word: Counter[str] = Counter()
    boundary: Counter[str] = Counter()

    def process_sentence(text: str, weight: int) -> None:
        words = KO_WORD_RE.findall(text)
        if not words:
            return
        n = len(words)
        for i in range(n - 1):
            bigrams[(words[i], words[i + 1])] += weight
        for i in range(n - 2):
            trigrams[(words[i], words[i + 1], words[i + 2])] += weight
        update_ko_spacing_counts(words, in_word, boundary, weight=weight)

    # 1. Korpora ChatbotData.csv (high conversational weight)
    chatbot_path = download_file(
        CHATBOT_DATA_URL, raw_dir / "ChatbotData.csv", force=force
    )
    with open(chatbot_path, "r", encoding="utf-8", errors="ignore") as f:
        reader = csv.reader(f)
        next(reader, None)  # skip header
        for row in reader:
            if len(row) >= 2:
                process_sentence(row[0], weight=6)
                process_sentence(row[1], weight=6)

    # 2. NSMC ratings.txt (200k Korean conversational movie reviews)
    nsmc_path = download_file(
        NSMC_RATINGS_URL, raw_dir / "ratings.txt", force=force
    )
    with open(nsmc_path, "r", encoding="utf-8", errors="ignore") as f:
        next(f, None)  # skip header
        for line in f:
            parts = line.rstrip("\n").split("\t")
            if len(parts) >= 2:
                process_sentence(parts[1], weight=2)

    # 3. OPUS OpenSubtitles ko
    opus_slice = raw_dir / f"opus_ko_{ko_lines}.txt"
    for line in stream_gzip_lines(OPUS_KO_URL, opus_slice, ko_lines, force=force):
        process_sentence(line, weight=1)

    # Write ko_chat_ngrams.txt
    ngrams_out = out_dir / "ko_chat_ngrams.txt"
    written = 0
    with open(ngrams_out, "w", encoding="utf-8") as out:
        for (w1, w2), cnt in bigrams.most_common(max_bigrams):
            if cnt < 2:
                break
            out.write(f"{w1}\t{w2}\t{cnt}\n")
            written += 1
        for (w1, w2, w3), cnt in trigrams.most_common(max_trigrams):
            if cnt < 3:
                break
            out.write(f"{w1} {w2}\t{w3}\t{cnt}\n")
            written += 1
    log(f"Wrote {ngrams_out.name}: {written:,} KO chat n-grams")

    # Write ko_spacing_counts.txt (balanced mix of in-word and boundary cohesion counts)
    spacing_out = out_dir / "ko_spacing_counts.txt"
    half = max_spacing // 2
    s_written = 0
    with open(spacing_out, "w", encoding="utf-8") as out:
        for key, cnt in in_word.most_common(half):
            if cnt < 5:
                break
            out.write(f"{key}\t{cnt}\n")
            s_written += 1
        for key, cnt in boundary.most_common(max_spacing - half):
            if cnt < 5:
                break
            out.write(f"{key}\t{cnt}\n")
            s_written += 1
    log(f"Wrote {spacing_out.name}: {s_written:,} soyspacing cohesion entries")


def build_ko_hanja(
    raw_dir: Path,
    out_dir: Path,
    max_entries: int,
    force: bool,
) -> None:
    # Load ko_50k.txt frequencies if present to prioritize everyday Sino-Korean words
    ko_freqs: dict[str, int] = {}
    ko_50k_path = out_dir / "ko_50k.txt"
    if ko_50k_path.exists():
        with open(ko_50k_path, "r", encoding="utf-8", errors="ignore") as f:
            for line in f:
                parts = line.strip().split()
                if len(parts) >= 2 and HANGUL_RE.match(parts[0]):
                    try:
                        ko_freqs[parts[0]] = int(parts[1])
                    except ValueError:
                        pass

    # 1. Load Unihan metadata (kFrequency, kGradeLevel, kKoreanEducationHanja, kHangul)
    unihan_zip = download_file(
        UNIHAN_ZIP_URL, raw_dir / "Unihan.zip", force=force
    )
    unihan_kfreq: dict[str, int] = {}
    unihan_grade: dict[str, int] = {}
    unihan_edu: set[str] = set()
    unihan_hangul: defaultdict[str, list[tuple[str, bool, bool]]] = defaultdict(list)

    with zipfile.ZipFile(unihan_zip, "r") as zf:
        names = zf.namelist()
        dict_like_name = next(
            (n for n in names if n.endswith("Unihan_DictionaryLikeData.txt")), None
        )
        if dict_like_name:
            with zf.open(dict_like_name) as df:
                for line in io.TextIOWrapper(df, encoding="utf-8", errors="ignore"):
                    if not line.startswith("U+"):
                        continue
                    if "\tkFrequency\t" not in line and "\tkGradeLevel\t" not in line:
                        continue
                    parts = line.strip().split("\t")
                    if len(parts) < 3:
                        continue
                    try:
                        ch = chr(int(parts[0][2:], 16))
                        val = int(parts[2].split()[0])
                    except ValueError:
                        continue
                    if not HANJA_RE.match(ch):
                        continue
                    if parts[1] == "kFrequency":
                        unihan_kfreq[ch] = val
                    elif parts[1] == "kGradeLevel":
                        unihan_grade[ch] = val

        other_mappings_name = next(
            (n for n in names if n.endswith("Unihan_OtherMappings.txt")), None
        )
        if other_mappings_name:
            with zf.open(other_mappings_name) as omf:
                for line in io.TextIOWrapper(omf, encoding="utf-8", errors="ignore"):
                    if not line.startswith("U+") or "\tkKoreanEducationHanja\t" not in line:
                        continue
                    parts = line.strip().split("\t")
                    if len(parts) < 3:
                        continue
                    try:
                        ch = chr(int(parts[0][2:], 16))
                    except ValueError:
                        continue
                    if HANJA_RE.match(ch):
                        unihan_edu.add(ch)

        readings_name = next(
            (n for n in names if n.endswith("Unihan_Readings.txt")), None
        )
        if readings_name:
            with zf.open(readings_name) as rf:
                for line in io.TextIOWrapper(rf, encoding="utf-8", errors="ignore"):
                    if not line.startswith("U+") or "\tkHangul\t" not in line:
                        continue
                    parts = line.strip().split("\t")
                    if len(parts) < 3:
                        continue
                    try:
                        hanja_ch = chr(int(parts[0][2:], 16))
                    except ValueError:
                        continue
                    if not HANJA_RE.match(hanja_ch):
                        continue
                    # Format: "한:0E" or "가:0N 거:1N"
                    for reading_tok in parts[2].split():
                        tok_parts = reading_tok.split(":", 1)
                        syl = tok_parts[0]
                        flags = tok_parts[1] if len(tok_parts) > 1 else ""
                        if len(syl) == 1 and HANGUL_RE.match(syl):
                            is_edu = ("E" in flags) or (hanja_ch in unihan_edu)
                            is_ksx0 = "0" in flags
                            unihan_hangul[syl].append((hanja_ch, is_edu, is_ksx0))

    # 2. Parse libhangul hanja.txt preserving exact file appearance order
    #    (libhangul is frequency-ordered per Hangul key — never sort ties by Unicode codepoint!)
    hanja_path = download_file(
        LIBHANGUL_HANJA_URL, raw_dir / "hanja.txt", force=force
    )
    multi_groups: defaultdict[str, list[str]] = defaultdict(list)
    multi_seen: defaultdict[str, set[str]] = defaultdict(set)
    single_glossed: defaultdict[str, list[str]] = defaultdict(list)
    single_unglossed: defaultdict[str, list[str]] = defaultdict(list)
    single_seen: defaultdict[str, set[str]] = defaultdict(set)

    with open(hanja_path, "r", encoding="utf-8", errors="ignore") as f:
        for line in f:
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            parts = line.split(":")
            if len(parts) < 2:
                continue
            hangul = parts[0].strip()
            hanja = parts[1].strip()
            gloss = parts[2].strip() if len(parts) > 2 else ""
            if not (1 <= len(hangul) <= 6 and len(hangul) == len(hanja)):
                continue
            if not HANGUL_RE.match(hangul) or not HANJA_RE.match(hanja):
                continue
            if is_taboo_or_obscure_hanja(hangul, hanja):
                continue
            if len(hangul) == 1:
                if hanja not in single_seen[hangul]:
                    single_seen[hangul].add(hanja)
                    if gloss:
                        single_glossed[hangul].append(hanja)
                    else:
                        single_unglossed[hangul].append(hanja)
            else:
                if hanja not in multi_seen[hangul]:
                    multi_seen[hangul].add(hanja)
                    multi_groups[hangul].append(hanja)

    # 3. Build multi-syllable mappings (curated first, then libhangul appearance order, max 4 per key)
    multi_mappings: dict[tuple[str, str], tuple[int, int]] = {}
    multi_per_hangul: defaultdict[str, int] = defaultdict(int)
    seq_order = 0

    for hangul, hanja, weight in CURATED_KO_HANJA:
        if len(hangul) >= 2 and not is_taboo_or_obscure_hanja(hangul, hanja):
            multi_mappings[(hangul, hanja)] = (weight, seq_order)
            multi_per_hangul[hangul] += 1
            seq_order += 1

    for hangul, hanja_list in multi_groups.items():
        base_freq = ko_freqs.get(hangul, 0)
        base = min(850_000, base_freq * 10 + 50_000) if base_freq > 0 else 15_000
        for hanja in hanja_list:
            if (hangul, hanja) in multi_mappings:
                continue
            rank = multi_per_hangul[hangul]
            if rank >= 4:
                break
            score = max(1_000, base - rank * 2_500)
            multi_mappings[(hangul, hanja)] = (score, seq_order)
            multi_per_hangul[hangul] += 1
            seq_order += 1

    # 4. Build single-syllable mappings with dedicated budget:
    #    libhangul single-char entries (appearance order, glossed first) + Unihan kFrequency/kHangul
    single_mappings: dict[tuple[str, str], tuple[int, int]] = {}
    single_per_hangul: defaultdict[str, int] = defaultdict(int)

    all_single_keys = list(dict.fromkeys(list(single_glossed.keys()) + list(single_unglossed.keys())))
    for syl in all_single_keys:
        ordered = single_glossed[syl] + single_unglossed[syl]
        base_freq = ko_freqs.get(syl, 0)
        base = min(350_000, base_freq * 10 + 60_000) if base_freq > 0 else 30_000
        for hanja_ch in ordered:
            if (syl, hanja_ch) in single_mappings:
                continue
            rank = single_per_hangul[syl]
            if rank >= 4:
                break
            score = max(1_000, base - rank * 2_500)
            single_mappings[(syl, hanja_ch)] = (score, seq_order)
            single_per_hangul[syl] += 1
            seq_order += 1

    for syl, cands in unihan_hangul.items():
        if single_per_hangul[syl] >= 4:
            continue
        # Rank Unihan single-char candidates by Korean education status, KS X 1001, kFrequency, kGradeLevel
        scored_cands: list[tuple[int, int, str]] = []
        seen_c: set[str] = set()
        for idx, (hanja_ch, is_edu, is_ksx0) in enumerate(cands):
            if hanja_ch in seen_c or is_taboo_or_obscure_hanja(syl, hanja_ch):
                continue
            seen_c.add(hanja_ch)
            kfreq = unihan_kfreq.get(hanja_ch, 0)
            kfreq_bonus = (6 - kfreq) * 40 if 1 <= kfreq <= 5 else 0
            grade = unihan_grade.get(hanja_ch, 0)
            grade_bonus = (7 - grade) * 15 if 1 <= grade <= 6 else 0
            prio = (300 if is_edu else 0) + (120 if is_ksx0 else 0) + kfreq_bonus + grade_bonus
            scored_cands.append((prio, idx, hanja_ch))
        scored_cands.sort(key=lambda x: (-x[0], x[1]))

        base_freq = ko_freqs.get(syl, 0)
        unihan_base = min(250_000, base_freq * 5 + 35_000) if base_freq > 0 else 18_000
        for prio, _, hanja_ch in scored_cands:
            if (syl, hanja_ch) in single_mappings:
                continue
            rank = single_per_hangul[syl]
            if rank >= 4:
                break
            score = max(1_000, unihan_base + prio * 10 - rank * 2_500)
            single_mappings[(syl, hanja_ch)] = (score, seq_order)
            single_per_hangul[syl] += 1
            seq_order += 1

    # 5. Reserve dedicated single-syllable budget (>= 2,000 entries) so single syllables
    #    (한, 국, 대, 인, 일, 월, 화, 수, 목, 금, 토, 년, 시, 분, 중, 상, 하) are NEVER evicted!
    single_budget = min(max_entries, max(2_000, (max_entries * 30) // 100))
    ranked_single = sorted(
        single_mappings.items(), key=lambda kv: (-kv[1][0], kv[1][1])
    )
    selected: dict[tuple[str, str], int] = {}
    for (hangul, hanja), (weight, _) in ranked_single[:single_budget]:
        selected[(hangul, hanja)] = weight

    multi_budget = max(0, max_entries - len(selected))
    ranked_multi = sorted(
        multi_mappings.items(), key=lambda kv: (-kv[1][0], kv[1][1])
    )
    for (hangul, hanja), (weight, _) in ranked_multi[:multi_budget]:
        selected[(hangul, hanja)] = weight

    for hangul, hanja, weight in CURATED_KO_HANJA:
        if not is_taboo_or_obscure_hanja(hangul, hanja):
            selected[(hangul, hanja)] = max(selected.get((hangul, hanja), 0), weight)

    out_path = out_dir / "ko_hanja.txt"
    with open(out_path, "w", encoding="utf-8") as out:
        for (hangul, hanja) in sorted(selected.keys(), key=lambda k: (k[0], -selected[k], k[1])):
            out.write(f"{hangul}\t{hanja}\t{selected[(hangul, hanja)]}\n")
    single_written = sum(1 for (h, _) in selected if len(h) == 1)
    multi_written = len(selected) - single_written
    log(
        f"Wrote {out_path.name}: {len(selected):,} Hangul->Hanja mappings "
        f"({single_written:,} single-char, {multi_written:,} multi-char)"
    )


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Download and clean open-source conversational corpora for Jboard FST v2"
    )
    parser.add_argument(
        "--out-dir",
        type=Path,
        default=DEFAULT_OUT_DIR,
        help=f"Output corpora directory (default: {DEFAULT_OUT_DIR})",
    )
    parser.add_argument("--en-lines", type=int, default=800_000)
    parser.add_argument("--vi-lines", type=int, default=1_000_000)
    parser.add_argument("--ko-lines", type=int, default=800_000)
    parser.add_argument("--max-en-bigrams", type=int, default=120_000)
    parser.add_argument("--max-en-trigrams", type=int, default=25_000)
    parser.add_argument("--max-vi-bigrams", type=int, default=115_000)
    parser.add_argument("--max-vi-trigrams", type=int, default=25_000)
    parser.add_argument("--max-ko-bigrams", type=int, default=95_000)
    parser.add_argument("--max-ko-trigrams", type=int, default=15_000)
    parser.add_argument("--max-ko-spacing", type=int, default=45_000)
    parser.add_argument("--max-ko-hanja", type=int, default=8_000)
    parser.add_argument(
        "--only-ko-hanja",
        action="store_true",
        help="Regenerate only ko_hanja.txt from cached raw sources",
    )
    parser.add_argument("--force", action="store_true", help="Re-download cached files")
    args = parser.parse_args()

    out_dir: Path = args.out_dir
    raw_dir = out_dir / "raw"
    out_dir.mkdir(parents=True, exist_ok=True)
    raw_dir.mkdir(parents=True, exist_ok=True)

    if args.only_ko_hanja:
        build_ko_hanja(
            raw_dir,
            out_dir,
            max_entries=args.max_ko_hanja,
            force=args.force,
        )
        return 0

    build_en_chat_ngrams(
        raw_dir,
        out_dir,
        en_lines=args.en_lines,
        max_bigrams=args.max_en_bigrams,
        max_trigrams=args.max_en_trigrams,
        force=args.force,
    )
    build_en_misspellings(raw_dir, out_dir, force=args.force)
    build_vi_chat_ngrams(
        raw_dir,
        out_dir,
        vi_lines=args.vi_lines,
        max_bigrams=args.max_vi_bigrams,
        max_trigrams=args.max_vi_trigrams,
        force=args.force,
    )
    build_ko_chat_and_spacing(
        raw_dir,
        out_dir,
        ko_lines=args.ko_lines,
        max_bigrams=args.max_ko_bigrams,
        max_trigrams=args.max_ko_trigrams,
        max_spacing=args.max_ko_spacing,
        force=args.force,
    )
    build_ko_hanja(
        raw_dir,
        out_dir,
        max_entries=args.max_ko_hanja,
        force=args.force,
    )

    log("All conversational corpora built successfully.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
