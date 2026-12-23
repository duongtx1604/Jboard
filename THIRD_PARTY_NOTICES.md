# Third-party notices

Jboard is a 100% offline Android IME based on
[qxmcu/ios-keyboard-android](https://github.com/qxmcu/ios-keyboard-android)
(Apache License 2.0). Obsolete online/bundled dictation and translation dependencies from
upstream (Vosk, JNA, Google ML Kit Translation, and Gemini Writing Tools) are not
included in Jboard; optional voice dictation uses Android's system `SpeechRecognizer`.

## Rust native core (`rust/jboard-core`)
- **bamboo-core** — https://github.com/bamboo-vi/bamboo-core — MIT License (Vietnamese Telex engine).
- **fst** — https://github.com/BurntSushi/fst — Unlicense / MIT dual license (memory-mapped finite-state transducers).
- **jni** — https://github.com/jni-rs/jni-rs — MIT / Apache-2.0 dual license.
- **memmap2** — https://github.com/RazrFalcon/memmap2-rs — MIT / Apache-2.0 dual license.
- **serde** & **serde_json** — https://github.com/serde-rs/serde — MIT / Apache-2.0 dual license.

## SymSpell
Spelling-correction algorithm (Symmetric Delete) ported to Kotlin in
`app/src/main/java/com/jboard/keyboard/dictionary/SymSpellLexicon.kt`, and the
frequency word lists it ships with.
https://github.com/wolfgarbe/SymSpell — MIT License, Copyright (c) 2018 Wolf Garbe

```
Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Word lists
- `assets/dictionaries/en_words.txt`, `en_glide.txt`, `en_ngrams.txt` combine:
  - the AOSP LatinIME English word list and next-word data (Apache License 2.0,
    © The Android Open Source Project), via OpenBoard / HeliBoard's aosp-dictionaries;
  - `tools/slang_en.txt` (modern / Gen Z words, written for this project);
  - SymSpell's
  `frequency_dictionary_en_82_765.txt` and `frequency_bigramdictionary_en_243_342.txt`,
  built from Google Books Ngram data (CC BY 3.0, https://creativecommons.org/licenses/by/3.0/)
  intersected with SCOWL (Spell Checker Oriented Word Lists, http://wordlist.aspell.net/);
  - word-pair and word-triple counts from the Tatoeba sentence collection
    (https://tatoeba.org, CC BY 2.0 FR, https://creativecommons.org/licenses/by/2.0/fr/).
    Only counts are shipped, not the sentences.
- `fr_words.txt`, `es_words.txt`: from SymSpell's `SymSpell.FrequencyDictionary`
  (fr-100k, es-100l), trimmed to 60,000 words.
- `de_words.txt`: German frequency list contributed in Coopsec161's fork.
- `it_words.txt`, `pt_words.txt`, `nl_words.txt`, `pl_words.txt`, `sv_words.txt`, `no_words.txt`,
  `da_words.txt`, `tr_words.txt`, `id_words.txt`, `uk_words.txt`, `ru_words.txt`: 50,000-word lists from
  [FrequencyWords](https://github.com/hermitdave/FrequencyWords) by Hermit Dave (word counts from
  OpenSubtitles 2018). Code MIT; the word lists are licensed
  [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/), and these trimmed copies are shared
  under the same licence.

Rebuild with `python3 tools/build_dictionaries.py <SymSpell files dir> <main_en_US.combined> <eng_sentences.tsv> app/src/test/resources/messages_en.txt`
(Tatoeba's `eng_sentences.tsv` from https://downloads.tatoeba.org/exports/per_language/eng/; the last file is the prediction test set, kept out of the counts).

## Japanese and Chinese conversion
- `ja_kana.txt` (reading → words): from [JMdict](https://www.edrdg.org/jmdict/j_jmdict.html) by the Electronic
  Dictionary Research and Development Group, used under the
  [EDRDG licence](https://www.edrdg.org/edrdg/licence.html) (CC BY-SA 4.0), ranked by JMdict's frequency tags.
- `zh_pinyin.txt` (pinyin → words): from [CC-CEDICT](https://cc-cedict.org/) (CC BY-SA 4.0), ranked with
  FrequencyWords zh_cn counts (CC BY-SA 4.0). Rebuild both with `python3 tools/build_cjk.py`.

## Other
- `AppleColorEmoji.ttf` artwork and iOS design references belong to Apple Inc.; this
  project is not affiliated with Apple. For repository issues or rights-holder notices,
  please open an issue at https://github.com/duongtx1604/Jboard/issues.


## Unicode emoji data

`app/src/main/assets/emoji/emoji.tsv` is generated from Unicode's `emoji-test.txt` (version 16.0), © Unicode, Inc., used under the [Unicode License v3](https://www.unicode.org/license.txt).

## Theme fonts and icons

- `app/src/main/assets/themes/fonts/model_g_regular.ttf` and `model_g_medium.ttf`: a Latin, Greek and Cyrillic
  subset of the Google Sans fonts, © 2025 The Google Sans Project Authors
  (https://github.com/googlefonts/googlesans), under the SIL Open Font License 1.1 (`themes/fonts/OFL.txt`).
  The subsets carry their own internal name; no affiliation with Google is implied.
- `ic_gk_globe.xml`, `ic_gk_settings.xml` and `ic_gk_translate.xml` are Material Icons (Apache License 2.0).
  The other `ic_sk_*` / `ic_gk_*` icons were drawn for Jboard.
