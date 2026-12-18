package com.jboard.keyboard.ime

/**
 * Authentic Korean Cheonjiin (천지인) 1-handed IME composition engine.
 *
 * Supports:
 * - Vowel composition from the 3 primitive keys: ㅣ (In), ㆍ (Cheon / Araea), ㅡ (Ji)
 *   producing all 21 modern Hangul vowels:
 *   ㅏ ㅑ ㅓ ㅕ ㅗ ㅛ ㅜ ㅠ ㅐ ㅒ ㅔ ㅖ ㅘ ㅙ ㅝ ㅞ ㅚ ㅟ ㅢ ㅣ ㅡ.
 * - Multi-tap consonant cycling for all 7 groups:
 *   ㄱㅋㄲ, ㄴㄹ, ㄷㅌㄸ, ㅂㅍㅃ, ㅅㅎㅆ, ㅈㅊㅉ, ㅇㅁ.
 * - Full Hangul syllable assembly, Dokkaebibul (final consonant moving to next syllable on vowel),
 *   all 11 compound batchim (ㄳ ㄵ ㄶ ㄺ ㄻ ㄼ ㄽ ㄾ ㄿ ㅀ ㅄ), and jamo-level Backspace.
 */
class CheonjiinEngine(
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val cycleTimeoutMs: Long = 1000L
) {

    companion object {
        const val KEY_I = 'ㅣ'        // U+3163
        const val KEY_ARAEA = 'ㆍ'    // U+318D
        const val KEY_EU = 'ㅡ'       // U+3161
        const val DOUBLE_ARAEA = 'ᆢ' // U+318E

        private const val CHO_JAMO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
        private const val JUNG_JAMO = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
        private const val JONG_JAMO = " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"

        val CONSONANT_GROUPS: Map<Char, List<Char>> = mapOf(
            'ㄱ' to listOf('ㄱ', 'ㅋ', 'ㄲ'),
            'ㄴ' to listOf('ㄴ', 'ㄹ'),
            'ㄷ' to listOf('ㄷ', 'ㅌ', 'ㄸ'),
            'ㅂ' to listOf('ㅂ', 'ㅍ', 'ㅃ'),
            'ㅅ' to listOf('ㅅ', 'ㅎ', 'ㅆ'),
            'ㅈ' to listOf('ㅈ', 'ㅊ', 'ㅉ'),
            'ㅇ' to listOf('ㅇ', 'ㅁ')
        )

        private val CHAR_TO_GROUP_KEY: Map<Char, Char> = buildMap {
            for ((key, members) in CONSONANT_GROUPS) {
                for (m in members) put(m, key)
            }
        }

        private val JONG_PAIRS: Map<String, Char> = mapOf(
            "ㄱㅅ" to 'ㄳ',
            "ㄴㅈ" to 'ㄵ',
            "ㄴㅎ" to 'ㄶ',
            "ㄹㄱ" to 'ㄺ',
            "ㄹㅁ" to 'ㄻ',
            "ㄹㅂ" to 'ㄼ',
            "ㄹㅅ" to 'ㄽ',
            "ㄹㅌ" to 'ㄾ',
            "ㄹㅍ" to 'ㄿ',
            "ㄹㅎ" to 'ㅀ',
            "ㅂㅅ" to 'ㅄ'
        )

        private val SPLIT_JONG: Map<Char, String> = JONG_PAIRS.entries.associate { it.value to it.key }

        /** Vowel state transitions: (currentVowel, inputKey) -> nextVowel. */
        private val VOWEL_TRANSITIONS: Map<Pair<Char, Char>, Char> = mapOf(
            // From ㅣ
            (KEY_I to KEY_ARAEA) to 'ㅏ',
            // From ㅏ
            ('ㅏ' to KEY_ARAEA) to 'ㅑ',
            ('ㅏ' to KEY_I) to 'ㅐ',
            // From ㅑ
            ('ㅑ' to KEY_ARAEA) to 'ㅏ',
            ('ㅑ' to KEY_I) to 'ㅒ',
            // From ㆍ (single araea)
            (KEY_ARAEA to KEY_ARAEA) to DOUBLE_ARAEA,
            (KEY_ARAEA to KEY_I) to 'ㅓ',
            (KEY_ARAEA to KEY_EU) to 'ㅗ',
            // From ᆢ (double araea)
            (DOUBLE_ARAEA to KEY_ARAEA) to KEY_ARAEA,
            (DOUBLE_ARAEA to KEY_I) to 'ㅕ',
            (DOUBLE_ARAEA to KEY_EU) to 'ㅛ',
            // From ㅓ / ㅕ
            ('ㅓ' to KEY_I) to 'ㅔ',
            ('ㅕ' to KEY_I) to 'ㅖ',
            // From ㅗ / ㅚ / ㅘ
            ('ㅗ' to KEY_I) to 'ㅚ',
            ('ㅚ' to KEY_ARAEA) to 'ㅘ',
            ('ㅘ' to KEY_I) to 'ㅙ',
            // From ㅡ
            (KEY_EU to KEY_ARAEA) to 'ㅜ',
            (KEY_EU to KEY_I) to 'ㅢ',
            // From ㅜ
            ('ㅜ' to KEY_ARAEA) to 'ㅠ',
            ('ㅜ' to KEY_I) to 'ㅟ',
            // From ㅠ
            ('ㅠ' to KEY_ARAEA) to 'ㅜ',
            ('ㅠ' to KEY_I) to 'ㅝ',
            // From ㅝ
            ('ㅝ' to KEY_I) to 'ㅞ'
        )

        /** Previous vowel state on Backspace (null removes the vowel completely). */
        private val VOWEL_BACKSPACE: Map<Char, Char?> = mapOf(
            KEY_I to null,
            KEY_ARAEA to null,
            KEY_EU to null,
            DOUBLE_ARAEA to KEY_ARAEA,
            'ㅏ' to KEY_I,
            'ㅑ' to 'ㅏ',
            'ㅐ' to 'ㅏ',
            'ㅒ' to 'ㅑ',
            'ㅓ' to KEY_ARAEA,
            'ㅕ' to DOUBLE_ARAEA,
            'ㅔ' to 'ㅓ',
            'ㅖ' to 'ㅕ',
            'ㅗ' to KEY_ARAEA,
            'ㅛ' to DOUBLE_ARAEA,
            'ㅚ' to 'ㅗ',
            'ㅘ' to 'ㅚ',
            'ㅙ' to 'ㅘ',
            'ㅜ' to KEY_EU,
            'ㅠ' to 'ㅜ',
            'ㅟ' to 'ㅜ',
            'ㅢ' to KEY_EU,
            'ㅝ' to 'ㅠ',
            'ㅞ' to 'ㅝ'
        )
    }

    private data class SyllableState(val cho: Char, val jung: Char, val jong: Char)

    private var cho: Char? = null
    private var jung: Char? = null
    private var jong: Char? = null

    /**
     * When a final consonant (e.g. ㄴ or ㄹ) is followed by a consonant group whose first
     * member cannot form a compound batchim, but a later cycled member CAN (e.g. ㄴ+ㅎ=ㄶ,
     * ㄹ+ㅁ=ㄻ, ㄹ+ㅌ=ㄾ, ㄹ+ㅍ=ㄿ), we defer committing the previous syllable until either
     * the consonant cycles into the compound batchim or another key is pressed.
     */
    private var deferredPrev: SyllableState? = null

    /** The consonant group key that produced the current jong (or second half of compound jong). */
    private var lastJongGroupKey: Char? = null

    /** Whether the next tap of the same consonant group is allowed to cycle. */
    private var canCycleConsonant: Boolean = false

    /** Timestamp (from [nowMs]) of the most recent consonant tap. */
    private var lastConsonantTapMs: Long = 0L

    /** True when a consonant multi-tap cycle is active and can be broken without emitting space. */
    val isCyclingConsonant: Boolean
        get() = canCycleConsonant && (nowMs() - lastConsonantTapMs < cycleTimeoutMs)

    fun isVowelKey(c: Char): Boolean {
        val norm = normalizeKey(c)
        return norm == KEY_I || norm == KEY_ARAEA || norm == KEY_EU
    }

    fun isConsonantKey(c: Char): Boolean = c in CONSONANT_GROUPS

    fun handles(c: Char): Boolean = isVowelKey(c) || isConsonantKey(c)

    val isEmpty: Boolean
        get() = deferredPrev == null && cho == null && jung == null && jong == null

    /** The current composing text (1 syllable, lone jamo, or deferred syllable + pending consonant). */
    val composing: String
        get() {
            val prefix = deferredPrev?.let { renderSyllable(it.cho, it.jung, it.jong) } ?: ""
            return prefix + renderCurrent()
        }

    /**
     * Convenience wrapper that accepts a 3x4 Cheonjiin key label such as `"ㅣ"`, `"ㆍ"`, `"ㅡ"`,
     * `"ㄱㅋ"`, `"ㄴㄹ"`, `"ㄷㅌ"`, `"ㅂㅍ"`, `"ㅅㅎ"`, `"ㅈㅊ"`, or `"ㅇㅁ"`.
     */
    fun inputKeyLabel(label: String): String {
        if (label.isEmpty()) return ""
        if (Character.isHighSurrogate(label[0])) return flush() + label
        return input(label[0])
    }

    /**
     * Feeds a Cheonjiin key (`ㅣ`, `ㆍ`, `ㅡ`, or one of the 7 consonant group keys
     * `ㄱ`, `ㄴ`, `ㄷ`, `ㅂ`, `ㅅ`, `ㅈ`, `ㅇ`).
     *
     * Returns any text that is now finalized and should be committed before [composing].
     */
    fun input(c: Char): String {
        val key = normalizeKey(c)
        return when {
            isVowelKey(key) -> handleVowel(key)
            isConsonantKey(key) -> {
                val now = nowMs()
                if (canCycleConsonant && now - lastConsonantTapMs >= cycleTimeoutMs) {
                    breakConsonantCycle()
                }
                lastConsonantTapMs = now
                handleConsonant(key)
            }
            else -> {
                val flushed = flush()
                flushed + c
            }
        }
    }

    /**
     * Breaks the current multi-tap consonant cycling window so that tapping the same
     * consonant key again starts a new consonant instead of cycling.
     */
    fun breakConsonantCycle() {
        canCycleConsonant = false
        lastJongGroupKey = null
    }

    /** Removes one jamo/stroke from the composing state; returns false if already empty. */
    fun backspace(): Boolean {
        canCycleConsonant = false
        lastJongGroupKey = null

        val prev = deferredPrev
        if (prev != null) {
            if (cho != null) {
                cho = prev.cho
                jung = prev.jung
                jong = prev.jong
                deferredPrev = null
                return true
            }
            deferredPrev = null
        }

        val currentJong = jong
        if (currentJong != null) {
            val pair = SPLIT_JONG[currentJong]
            jong = pair?.get(0)
            return true
        }
        val currentJung = jung
        if (currentJung != null) {
            jung = VOWEL_BACKSPACE[currentJung]
            return true
        }
        if (cho != null) {
            cho = null
            return true
        }
        return false
    }

    /** Finalizes and returns all composing text, resetting the engine. */
    fun flush(): String = composing.also { reset() }

    /** Clears all internal state. */
    fun reset() {
        cho = null
        jung = null
        jong = null
        deferredPrev = null
        lastJongGroupKey = null
        canCycleConsonant = false
        lastConsonantTapMs = 0L
    }

    private fun handleVowel(vKey: Char): String {
        canCycleConsonant = false
        lastJongGroupKey = null

        // If we had a deferred previous syllable (e.g. "안" + "ㅅ"), commit it now because
        // the pending consonant is starting a new syllable with this vowel.
        var committed = ""
        deferredPrev?.let { prev ->
            committed = renderSyllable(prev.cho, prev.jung, prev.jong)
            deferredPrev = null
        }

        // Case 1: There is a final consonant (jong) -> Dokkaebibul splits it to next syllable.
        val currentJong = jong
        if (currentJong != null) {
            val pair = SPLIT_JONG[currentJong]
            val (keep, move) = if (pair != null) pair[0] to pair[1] else null to currentJong
            jong = keep
            val done = committed + renderCurrent()
            cho = move
            jung = vKey
            jong = null
            return done
        }

        // Case 2: A vowel is already in progress -> try Cheonjiin vowel transition.
        val currentJung = jung
        if (currentJung != null) {
            val next = VOWEL_TRANSITIONS[currentJung to vKey]
            if (next != null) {
                jung = next
                return committed
            }
            // Cannot combine -> commit current syllable/vowel and start new lone vowel.
            val done = committed + renderCurrent()
            cho = null
            jung = vKey
            jong = null
            return done
        }

        // Case 3: No vowel yet (either cho is present or empty).
        jung = vKey
        return committed
    }

    private fun handleConsonant(groupKey: Char): String {
        val group = CONSONANT_GROUPS[groupKey] ?: return flush() + groupKey
        val prev = deferredPrev
        val currentCho = cho
        val currentJung = jung
        val currentJong = jong

        // Case 1: Deferred previous syllable + pending cho in the same group -> cycle cho
        // and check if the cycled consonant forms a compound batchim with deferredPrev.jong!
        if (prev != null && currentCho != null && currentJung == null && currentJong == null) {
            if (canCycleConsonant && CHAR_TO_GROUP_KEY[currentCho] == groupKey) {
                val nextCons = nextInGroup(group, currentCho)
                val combined = JONG_PAIRS["${prev.jong}$nextCons"]
                if (combined != null) {
                    cho = prev.cho
                    jung = prev.jung
                    jong = combined
                    deferredPrev = null
                    lastJongGroupKey = groupKey
                    canCycleConsonant = true
                    return ""
                }
                // Still not compound: commit deferredPrev and cycle cho.
                val done = renderSyllable(prev.cho, prev.jung, prev.jong)
                deferredPrev = null
                cho = nextCons
                canCycleConsonant = true
                return done
            }
            // Different group or cycle broken: commit both deferredPrev and current cho.
            val done = renderSyllable(prev.cho, prev.jung, prev.jong) + renderCurrent()
            deferredPrev = null
            cho = group[0]
            jung = null
            jong = null
            lastJongGroupKey = null
            canCycleConsonant = true
            return done
        }

        // Case 2: Empty state -> start cho.
        if (currentCho == null && currentJung == null && currentJong == null) {
            cho = group[0]
            canCycleConsonant = true
            lastJongGroupKey = null
            return ""
        }

        // Case 3: Only cho is present -> cycle if same group & cycling allowed, else commit cho.
        if (currentCho != null && currentJung == null && currentJong == null) {
            if (canCycleConsonant && CHAR_TO_GROUP_KEY[currentCho] == groupKey) {
                cho = nextInGroup(group, currentCho)
                return ""
            }
            val done = renderCurrent()
            cho = group[0]
            canCycleConsonant = true
            return done
        }

        // Case 4: Lone vowel OR incomplete araea vowel (ㆍ / ᆢ) -> commit and start new cho.
        if (currentCho == null || currentJung == null || isPendingAraea(currentJung)) {
            val done = renderCurrent()
            cho = group[0]
            jung = null
            jong = null
            lastJongGroupKey = null
            canCycleConsonant = true
            return done
        }

        // Case 5: Complete syllable (cho + valid jung), no jong yet -> attach group[0] as jong.
        if (currentJong == null) {
            jong = group[0]
            lastJongGroupKey = groupKey
            canCycleConsonant = true
            return ""
        }

        // Case 6: Complete syllable with jong already present.

        // Subcase 6a: Same consonant group as the last jong consonant -> cycle it!
        if (canCycleConsonant && lastJongGroupKey == groupKey) {
            val split = SPLIT_JONG[currentJong]
            if (split != null) {
                // Compound jong: cycle the second consonant.
                val first = split[0]
                val second = split[1]
                val nextSecond = nextInGroup(group, second)
                val newCompound = JONG_PAIRS["$first$nextSecond"]
                if (newCompound != null) {
                    jong = newCompound
                    return ""
                }
                // Cannot form a compound jong with nextSecond -> keep first, commit syllable,
                // and move nextSecond to new cho.
                jong = first
                val done = renderCurrent()
                cho = nextSecond
                jung = null
                jong = null
                lastJongGroupKey = null
                canCycleConsonant = true
                return done
            } else {
                // Single jong: cycle it.
                val nextJong = nextInGroup(group, currentJong)
                if (isValidJong(nextJong)) {
                    jong = nextJong
                    return ""
                }
                // Consonants like ㄸ, ㅃ, ㅉ cannot be jongseong -> commit syllable without jong
                // and start next syllable with nextJong as cho.
                jong = null
                val done = renderCurrent()
                cho = nextJong
                jung = null
                lastJongGroupKey = null
                canCycleConsonant = true
                return done
            }
        }

        // Subcase 6b: Different consonant group (or cycle broken) -> try forming compound jong.
        val firstCandidate = group[0]
        val compound = JONG_PAIRS["$currentJong$firstCandidate"]
        if (compound != null) {
            jong = compound
            lastJongGroupKey = groupKey
            canCycleConsonant = true
            return ""
        }

        // Check if a later cycled consonant in this group can form a compound jong with currentJong
        // (e.g. ㄴ+ㅎ=ㄶ, ㄹ+ㅁ=ㄻ, ㄹ+ㅌ=ㄾ, ㄹ+ㅍ=ㄿ).
        val canCombineOnLaterTap = group.drop(1).any { JONG_PAIRS.containsKey("$currentJong$it") }
        if (canCombineOnLaterTap) {
            deferredPrev = SyllableState(currentCho, currentJung, currentJong)
            cho = firstCandidate
            jung = null
            jong = null
            lastJongGroupKey = null
            canCycleConsonant = true
            return ""
        }

        // Otherwise commit current syllable and start next syllable with group[0].
        val done = renderCurrent()
        cho = firstCandidate
        jung = null
        jong = null
        lastJongGroupKey = null
        canCycleConsonant = true
        return done
    }

    private fun normalizeKey(c: Char): Char = when (c) {
        '·' -> KEY_ARAEA
        else -> c
    }

    private fun isPendingAraea(v: Char): Boolean = v == KEY_ARAEA || v == DOUBLE_ARAEA

    private fun isValidJong(c: Char): Boolean = c != ' ' && c in JONG_JAMO

    private fun nextInGroup(group: List<Char>, current: Char): Char {
        val idx = group.indexOf(current)
        return if (idx < 0) group[0] else group[(idx + 1) % group.size]
    }

    private fun renderCurrent(): String {
        val c = cho
        val v = jung
        val t = jong
        return when {
            c != null && v != null && !isPendingAraea(v) -> renderSyllable(c, v, t)
            c != null && v == KEY_ARAEA -> "$c$KEY_ARAEA"
            c != null && v == DOUBLE_ARAEA -> "$c$KEY_ARAEA$KEY_ARAEA"
            c != null -> c.toString()
            v == DOUBLE_ARAEA -> "$KEY_ARAEA$KEY_ARAEA"
            v != null -> v.toString()
            else -> ""
        }
    }

    private fun renderSyllable(c: Char, v: Char, t: Char?): String {
        val ci = CHO_JAMO.indexOf(c)
        val vi = JUNG_JAMO.indexOf(v)
        val ti = if (t != null) JONG_JAMO.indexOf(t).coerceAtLeast(0) else 0
        if (ci < 0 || vi < 0) return "$c$v${t ?: ""}"
        return (0xAC00 + (ci * 21 + vi) * 28 + ti).toChar().toString()
    }
}
