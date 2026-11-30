# Third-party notices

## SymSpell
Spelling-correction algorithm (Symmetric Delete) ported to Kotlin in
`app/src/main/java/org/iosclone/keyboard/dictionary/SymSpellLexicon.kt`, and the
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
- `assets/dictionaries/en_words.txt`, `en_bigrams.txt`: from SymSpell's
  `frequency_dictionary_en_82_765.txt` and `frequency_bigramdictionary_en_243_342.txt`,
  built from Google Books Ngram data (CC BY 3.0, https://creativecommons.org/licenses/by/3.0/)
  intersected with SCOWL (Spell Checker Oriented Word Lists, http://wordlist.aspell.net/).
- `fr_words.txt`, `es_words.txt`: from SymSpell's `SymSpell.FrequencyDictionary`
  (fr-100k, es-100l), trimmed to 60,000 words.
- `de_words.txt`: German frequency list contributed in Coopsec161's fork.

Rebuild with `python3 tools/build_dictionaries.py <SymSpell files>`.

## Other
- Apple Color Emoji font and iOS design references belong to Apple Inc.; this
  project is not affiliated with Apple.
