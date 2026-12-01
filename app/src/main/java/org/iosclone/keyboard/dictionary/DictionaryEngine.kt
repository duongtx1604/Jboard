package org.iosclone.keyboard.dictionary

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.iosclone.keyboard.layout.LanguageLayout
import kotlin.math.ln

/**
 * Predictions and autocorrection.
 *
 *  - Spelling correction: SymSpell (Wolf Garbe, MIT) over real word frequencies
 *    (Google Books Ngram ∩ SCOWL for English; SymSpell's FR/ES lists; DE list from
 *    the Coopsec161 fork), with keyboard-distance and sentence-context ranking.
 *  - Next word: SymSpell's English bigram counts plus what the user types.
 *  - Autocorrect only fires for words that are not in the dictionary and only when
 *    one fix clearly wins, so real words are left alone (iOS behaviour). Backspace
 *    right after a correction undoes it.
 *
 * Only the active language is in memory (~10 MB for English). Everything loads
 * off the main thread; until it is ready the bar just shows nothing.
 */
class DictionaryEngine(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val userDb = UserDictionaryDb.getInstance(context)

    val languageModel = QuantizedLanguageModel(context)
    val textReplacementManager = TextReplacementManager(context)
    val undoManager = AutocorrectUndoManager(userDb)

    private class LangData(
        val lexicon: SymSpellLexicon, val nextWords: NextWordModel, val trie: Trie,
        private val glideList: Pair<Array<String>, LongArray>?, private val userWords: Map<String, Long>
    ) {
        /**
         * Glide decoder, built on first swipe: the curated glide list (en_glide.txt, 90k
         * real words) where there is one, else the 40k most common lexicon words; plus
         * the words the user has taught the keyboard.
         */
        @Volatile var glideBuilt = false
        val glide by lazy {
            val d = if (glideList != null) org.iosclone.keyboard.gesture.GlideTypingDecoder(glideList.first, glideList.second, curated = true)
            else {
                val n = minOf(40_000, lexicon.size)
                org.iosclone.keyboard.gesture.GlideTypingDecoder(lexicon.words.copyOf(n) as Array<String>, lexicon.counts.copyOf(n))
            }
            for ((w, c) in userWords) d.addWord(w, c)
            glideBuilt = true
            d
        }
    }

    private val lock = Any()
    @Volatile private var data: LangData? = null
    private var dataLanguage: LanguageLayout? = null
    private val loading = mutableSetOf<LanguageLayout>()
    /** Words learned this session (word → count) on top of the lexicon. */
    private val learned = HashMap<String, Long>()

    @Volatile
    var currentLanguage: LanguageLayout = LanguageLayout.QWERTY
        private set

    /** True once the active language's dictionary has loaded. */
    val isReady: Boolean get() = data != null && dataLanguage == currentLanguage

    fun setLanguage(language: LanguageLayout) {
        currentLanguage = language
        synchronized(lock) {
            if (dataLanguage == language || !loading.add(language)) return
            data = null
            dataLanguage = null
            learned.clear()
        }
        scope.launch { load(language) }
    }

    private fun fileFor(language: LanguageLayout) = when (language) {
        LanguageLayout.SPANISH -> "es_words.txt"
        LanguageLayout.AZERTY -> "fr_words.txt"
        LanguageLayout.QWERTZ -> "de_words.txt"
        else -> "en_words.txt"
    }

    private fun load(language: LanguageLayout) {
        try {
            val user = HashMap<String, Long>()
            try {
                for ((w, f) in userDb.getAllWordsForLanguage(language.name)) user[w.lowercase()] = USER_WORD_COUNT * f.coerceAtLeast(1)
            } catch (_: Exception) {}
            val lexicon = context.assets.open("dictionaries/${fileFor(language)}").use {
                SymSpellLexicon.load(it, maxWords = 200_000, indexedWords = 50_000, extra = user)
            }
            val nextWords = if (fileFor(language) == "en_words.txt") {
                try { context.assets.open("dictionaries/en_bigrams.txt").use { NextWordModel.load(it) } } catch (_: Exception) { NextWordModel.EMPTY }
            } else NextWordModel.EMPTY
            val glideList = if (fileFor(language) == "en_words.txt") {
                try { context.assets.open("dictionaries/en_glide.txt").use { loadGlideList(it, lexicon) } } catch (_: Exception) { null }
            } else null
            // Glide typing walks a trie of the 30k most common words.
            val trie = Trie()
            val top = minOf(30_000, lexicon.size)
            for (i in 0 until top) trie.insert(lexicon.words[i], frequencyScore(lexicon.counts[i]))
            synchronized(lock) {
                loading.remove(language)
                if (language == currentLanguage) {
                    data = LangData(lexicon, nextWords, trie, glideList, user)
                    dataLanguage = language
                }
            }
        } catch (e: Exception) {
            synchronized(lock) { loading.remove(language) }
            android.util.Log.e("DictionaryEngine", "Dictionary load failed", e)
        }
    }

    /** Maps raw corpus counts (1 … 2.6e10) onto 1..1000 for the trie / glide ranking. */
    private fun frequencyScore(count: Long): Int = (ln(count.toDouble() + 1) * 40).toInt().coerceIn(1, 1000)

    fun isKnownWord(word: String): Boolean {
        val w = word.lowercase()
        val d = data ?: return true // unknown until loaded: never flag anything
        return d.lexicon.contains(w) || synchronized(lock) { learned.containsKey(w) }
    }

    /** For benchmarks: words of the active lexicon, most frequent first. */
    fun lexiconWordsForTest(): Array<String> = data?.lexicon?.words ?: emptyArray()

    fun glideDecoder(): org.iosclone.keyboard.gesture.GlideTypingDecoder? = data?.takeIf { dataLanguage == currentLanguage }?.glide

    /** How often each word follows [previousWord] (bigram counts), for ranking swipes. */
    fun glideContext(previousWord: String?): ((String) -> Long)? {
        val prev = previousWord?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
        val d = data ?: return null
        return { w -> d.nextWords.count(prev, w) }
    }

    /** en_glide.txt: word<TAB>round(100·ln count). Reuses the lexicon's strings where it can. */
    private fun loadGlideList(input: java.io.InputStream, lexicon: SymSpellLexicon): Pair<Array<String>, LongArray> {
        val ws = ArrayList<String>(90_000); val cs = ArrayList<Long>(90_000)
        input.bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (line in lines) {
                val tab = line.indexOf('\t')
                if (tab <= 0) continue
                val w = line.substring(0, tab)
                val lc = line.substring(tab + 1).toIntOrNull() ?: continue
                val r = lexicon.rankOf(w)
                ws += if (r >= 0) lexicon.words[r] else w
                cs += kotlin.math.exp(lc / 100.0).toLong().coerceAtLeast(1)
            }
        }
        return ws.toTypedArray() to cs.toLongArray()
    }

    fun getTrie(language: LanguageLayout): Trie? = data?.takeIf { dataLanguage == language }?.trie

    // ------------------------------------------------------------------ suggestions

    fun getSuggestions(
        rawInput: String,
        previousWords: List<String> = emptyList(),
        autocorrectEnabled: Boolean = true,
        touchPoints: List<TouchPoint>? = null,
        keyMatrix: Map<Char, KeyCenter>? = null
    ): AutocorrectResult {
        val prevWord = previousWords.lastOrNull()?.trim()?.lowercase()
        if (rawInput.isBlank()) return nextWordResult(previousWords)

        // Text replacement shortcuts ("omw" → "On my way!")
        textReplacementManager.getReplacement(rawInput)?.let { rep ->
            return AutocorrectResult(rep, rawInput, "", false, rawInput, isAutocorrectCandidate = autocorrectEnabled, shortcutReplacement = rep)
        }

        val lower = rawInput.lowercase()
        val english = currentLanguage == LanguageLayout.QWERTY
        val ignored = undoManager.isIgnored(rawInput)

        // Deterministic English fixes: contractions ("dont" → "don't"), "i" → "I", common typos ("teh").
        if (english && autocorrectEnabled && !ignored) {
            val fix = when {
                lower == "i" -> "I"
                else -> CONTRACTIONS[lower] ?: TypoCorrectionCorpus.findCorrection(lower)?.takeIf { !it.equals(lower, true) }
            }
            if (fix != null && fix != rawInput) {
                val cased = if (fix == "I" || fix.startsWith("I'")) fix else applyCasing(fix, rawInput)
                val emoji = PredictiveEmojiEngine.getSuggestedEmojis(fix)?.firstOrNull()
                return AutocorrectResult(cased, rawInput, emoji ?: "", false, rawInput, isAutocorrectCandidate = true, suggestedEmoji = emoji)
            }
        }

        val d = data ?: return AutocorrectResult(rawInput, "", "", true, rawInput)
        val lex = d.lexicon
        val known = lex.contains(lower) || synchronized(lock) { learned.containsKey(lower) }

        // Candidates: completions of what is typed + SymSpell corrections.
        val completions = lex.completions(lower, limit = 4)
        val corrections = if (!known && lower.length >= 2 && lower.all { it.isLetter() || it == '\'' })
            lex.lookup(lower, maxDistance = if (lower.length <= 3) 1 else 2, limit = 10) + learnedLookup(lower)
        else emptyList()

        fun context(word: String): Double {
            if (prevWord == null) return 0.0
            val bigram = d.nextWords.count(prevWord, word)
            val user = languageModel.getContextScore(word, prevWord)
            return (if (bigram > 0) ln(bigram.toDouble()) * 0.25 else 0.0) + user * 0.02
        }

        val ranked = corrections.distinctBy { it.term }.map { s ->
            val spatial = SpatialKeyDistance.spatialDistance(lower, s.term, touchPoints, keyMatrix)
            // A missing / extra double letter ("helo", "untill") is the most common real typo.
            val doubleSlip = if (collapseDoubles(lower) == collapseDoubles(s.term)) 6.0 else 0.0
            val score = ln(s.count.toDouble() + 1) - spatial * 3.2 - s.distance * 1.5 + context(s.term) + doubleSlip
            s to score
        }.sortedByDescending { it.second }

        val best = ranked.firstOrNull()
        val runnerUp = ranked.getOrNull(1)
        val emojiFor: (String) -> String? = { PredictiveEmojiEngine.getSuggestedEmojis(it)?.firstOrNull() }

        // Autocorrect when the word is unknown and one fix clearly wins.
        val willCorrect = autocorrectEnabled && !known && !ignored && best != null &&
            rawInput.length >= 2 && !(rawInput.length > 1 && rawInput.all { it.isUpperCase() }) &&
            (best.first.distance == 1 || lower.length >= 5) &&
            (runnerUp == null || best.second - runnerUp.second > 0.6 || best.first.distance < runnerUp.first.distance)

        val completionWords = completions.map { applyCasing(it.term, rawInput) }
            .sortedByDescending { context(it.lowercase()) * 4 + ln(lex.count(it.lowercase()).toDouble() + 1) }

        return if (willCorrect) {
            val fix = applyCasing(best!!.first.term, rawInput)
            val alt = ranked.drop(1).map { applyCasing(it.first.term, rawInput) }.firstOrNull { !it.equals(fix, true) }
                ?: completionWords.firstOrNull { !it.equals(fix, true) }
            val emoji = emojiFor(best.first.term)
            AutocorrectResult(fix, rawInput, emoji ?: alt ?: "", false, rawInput, isAutocorrectCandidate = true, suggestedEmoji = emoji)
        } else {
            // Keep what was typed in the middle (quoted on the left on iOS) and offer completions / fixes.
            // Finishing the word being typed comes first (iOS), then spelling alternatives.
            val fixes = ranked.map { applyCasing(it.first.term, rawInput) }
            val others = (if (known) completionWords else completionWords.take(1) + fixes + completionWords.drop(1))
                .filter { !it.equals(rawInput, true) }.distinct()
            val emoji = emojiFor(lower)
            AutocorrectResult(
                centerCandidate = others.getOrNull(0) ?: "",
                leftCandidate = rawInput,
                rightCandidate = emoji ?: others.getOrNull(1) ?: "",
                isExactMatch = known,
                rawTypedWord = rawInput,
                isAutocorrectCandidate = false,
                suggestedEmoji = emoji,
                inlinePrediction = completionWords.firstOrNull()?.substring(rawInput.length.coerceAtMost(completionWords.first().length))
            )
        }
    }

    /** Next-word predictions after a space (or at the start of a sentence). */
    private fun nextWordResult(previousWords: List<String>): AutocorrectResult {
        val prev = previousWords.lastOrNull()?.lowercase()
        val preds = LinkedHashSet<String>()
        if (prev == null) {
            preds.addAll(if (currentLanguage == LanguageLayout.QWERTY) listOf("I", "The", "I'm") else emptyList())
        } else {
            // What this user tends to type next comes first, then the corpus.
            preds.addAll(languageModel.predictNextWords(previousWords, limit = 2).filter { userPrefers(prev, it) })
            data?.nextWords?.next(prev, 5)?.forEach { preds.add(if (it == "i") "I" else it) }
            if (preds.size < 3) languageModel.predictNextWords(previousWords, limit = 3).forEach { preds.add(it) }
        }
        val list = preds.filter { it.isNotBlank() }.take(3)
        val emoji = prev?.let { PredictiveEmojiEngine.getSuggestedEmojis(it)?.firstOrNull() }
        if (list.isEmpty() && emoji == null) return AutocorrectResult.Empty
        // iOS puts the most likely word in the middle.
        return AutocorrectResult(
            centerCandidate = list.getOrNull(0) ?: "",
            leftCandidate = list.getOrNull(1) ?: "",
            rightCandidate = emoji ?: list.getOrNull(2) ?: "",
            isExactMatch = true,
            rawTypedWord = "",
            suggestedEmoji = emoji
        )
    }

    private fun userPrefers(prev: String, word: String) = languageModel.getContextScore(word, prev) >= 40

    private fun learnedLookup(input: String): List<SymSpellLexicon.Suggestion> = synchronized(lock) {
        learned.entries.mapNotNull { (w, c) ->
            val dist = SymSpellLexicon.damerauOsa(input, w, 2)
            if (dist in 1..2) SymSpellLexicon.Suggestion(w, dist, c) else null
        }
    }

    private fun collapseDoubles(w: String): String {
        val sb = StringBuilder(w.length)
        for (c in w) if (sb.isEmpty() || sb.last() != c) sb.append(c)
        return sb.toString()
    }

    private fun applyCasing(word: String, typed: String): String = when {
        typed.length > 1 && typed.all { it.isUpperCase() } -> word.uppercase()
        typed.firstOrNull()?.isUpperCase() == true -> word.replaceFirstChar { if (it == 'ß') 'ẞ' else it.uppercaseChar() }
        else -> word
    }

    // ------------------------------------------------------------------ learning

    private var wordsSinceLastBackup = 0

    /** Learns words and word pairs the user types (kept on the device). */
    fun onWordCommitted(word: String, previousWord: String? = null) {
        val trimmed = word.trim()
        if (trimmed.length !in 2..32 || !trimmed.all { it.isLetter() || it == '\'' }) return
        val lower = trimmed.lowercase()
        synchronized(lock) {
            if (data?.lexicon?.contains(lower) != true && learned.size < 3000) {
                learned[lower] = (learned[lower] ?: 0L) + USER_WORD_COUNT
            }
            // New words become swipeable too (only once the decoder exists).
            if (data?.lexicon?.contains(lower) != true) data?.takeIf { it.glideBuilt }?.glide?.addWord(lower, USER_WORD_COUNT)
        }
        scope.launch(Dispatchers.IO) {
            userDb.insertOrIncrementWord(trimmed, currentLanguage.name)
            if (!previousWord.isNullOrBlank()) languageModel.learnBigram(previousWord, trimmed)
            if (++wordsSinceLastBackup >= 20) {
                wordsSinceLastBackup = 0
                UserDictionaryBackupHelper.backup(context, userDb)
            }
        }
    }

    /** Spelling suggestions for a word under the cursor (tap-to-fix callout). */
    fun getFuzzySuggestions(word: String, limit: Int = 3): List<String> {
        val lower = word.lowercase().trim()
        val d = data ?: return emptyList()
        if (lower.isEmpty()) return emptyList()
        return (d.lexicon.lookup(lower, 2, limit + 2) + learnedLookup(lower))
            .filter { it.distance > 0 }
            .sortedWith(compareBy<SymSpellLexicon.Suggestion> { it.distance }.thenByDescending { it.count })
            .map { applyCasing(it.term, word) }.distinct().take(limit)
    }

    companion object {
        /** Corpus-scale count given to a word each time the user types it. */
        private const val USER_WORD_COUNT = 200_000L

        private val CONTRACTIONS = mapOf(
            "dont" to "don't", "cant" to "can't", "wont" to "won't", "im" to "I'm", "ive" to "I've",
            "ill" to "I'll", "youre" to "you're", "theyre" to "they're", "isnt" to "isn't", "arent" to "aren't",
            "didnt" to "didn't", "doesnt" to "doesn't", "wasnt" to "wasn't", "werent" to "weren't",
            "couldnt" to "couldn't", "shouldnt" to "shouldn't", "wouldnt" to "wouldn't", "havent" to "haven't",
            "hasnt" to "hasn't", "hadnt" to "hadn't", "thats" to "that's", "whats" to "what's",
            "theres" to "there's", "heres" to "here's", "youve" to "you've", "youll" to "you'll",
            "theyve" to "they've", "weve" to "we've", "shes" to "she's", "hes" to "he's", "itll" to "it'll",
            "lets" to "let's", "ain't" to "ain't", "aint" to "ain't", "yall" to "y'all", "id" to "I'd"
        )
    }
}
