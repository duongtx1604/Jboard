package com.jboard.keyboard.dictionary

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Manages iOS-style text replacement shortcuts (e.g. "omw" -> "On my way!") and
 * personal dictionary words, with support for:
 *  - Per-entry instant expansion (`instant = true`) and `globalInstantExpand`
 *  - Multi-line replacement phrases
 *  - Dual `(rawInput, composedInput)` lookup so Telex shortcuts like `wfh` expand
 *    even when the composed buffer shows `ừh`
 *  - Combined JSON export/import of shortcuts and personal words (SAF-friendly, offline)
 */
class TextReplacementManager(context: Context) {

    data class ShortcutEntry(
        val shortcut: String,
        val phrase: String,
        val instant: Boolean = false,
        val lang: String = LANG_ALL
    )

    data class ImportResult(
        val shortcutsImported: Int,
        val personalWordsImported: Int
    )

    private val appContext = context.applicationContext ?: context
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val keyboardPrefs: SharedPreferences =
        appContext.getSharedPreferences(KEYBOARD_PREFS_NAME, Context.MODE_PRIVATE)

    private val defaultShortcuts: Map<String, ShortcutEntry> by lazy {
        val map = linkedMapOf(
            "omw" to ShortcutEntry("omw", "On my way!", instant = false, lang = "en")
        )
        loadBundledPresetInto(map, VI_PRESET_ASSET)
        map
    }

    private fun loadBundledPresetInto(target: MutableMap<String, ShortcutEntry>, assetPath: String) {
        try {
            val raw = appContext.assets.open(assetPath).bufferedReader().use { it.readText() }
            val root = JSONObject(raw)
            val arr = root.optJSONArray("shortcuts") ?: return
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val key = (item.optString("shortcut", "").ifBlank { item.optString("key", "") }).trim().lowercase()
                val phrase = normalizePhrase(item.optString("phrase", ""))
                val instant = item.optBoolean("instant", false)
                val lang = normalizeLang(item.optString("lang", LANG_ALL))
                if (key.isNotEmpty() && phrase.isNotBlank()) {
                    target[key] = ShortcutEntry(key, phrase, instant, lang)
                }
            }
        } catch (_: Exception) {
            // Optional bundled preset may be absent in isolated unit test environments
        }
    }

    private val userShortcuts = linkedMapOf<String, ShortcutEntry>()
    private val personalWords = linkedSetOf<String>()

    /** Expand all shortcuts immediately without waiting for Space/punctuation. */
    var globalInstantExpand: Boolean
        get() = keyboardPrefs.getBoolean(KEY_GLOBAL_INSTANT_EXPAND, false)
        set(value) {
            keyboardPrefs.edit().putBoolean(KEY_GLOBAL_INSTANT_EXPAND, value).apply()
        }

    /** Picks up edits made in Settings while the keyboard process is running. */
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            KEY_SHORTCUTS_JSON, KEY_REMOVED_DEFAULTS -> loadShortcuts()
            KEY_PERSONAL_WORDS_JSON -> loadPersonalWords()
            null -> {
                loadShortcuts()
                loadPersonalWords()
            }
        }
    }

    init {
        loadShortcuts()
        loadPersonalWords()
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    private fun loadShortcuts() {
        userShortcuts.clear()
        val removed = prefs.getStringSet(KEY_REMOVED_DEFAULTS, emptySet()) ?: emptySet()
        for ((key, entry) in defaultShortcuts) {
            if (key !in removed) userShortcuts[key] = entry
        }

        val jsonStr = prefs.getString(KEY_SHORTCUTS_JSON, null) ?: return
        try {
            val json = JSONObject(jsonStr)
            for (key in json.keys()) {
                val normalizedKey = key.trim().lowercase()
                if (normalizedKey.isEmpty()) continue
                val value = json.opt(key)
                when (value) {
                    is JSONObject -> {
                        val phrase = normalizePhrase(value.optString("phrase", ""))
                        val instant = value.optBoolean("instant", false)
                        val lang = normalizeLang(value.optString("lang", LANG_ALL))
                        if (phrase.isNotBlank()) {
                            userShortcuts[normalizedKey] = ShortcutEntry(normalizedKey, phrase, instant, lang)
                        }
                    }
                    is String -> {
                        val phrase = normalizePhrase(value)
                        if (phrase.isNotBlank()) {
                            userShortcuts[normalizedKey] = ShortcutEntry(normalizedKey, phrase, instant = false, lang = LANG_ALL)
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Ignore malformed prefs JSON
        }
    }

    fun reload() {
        loadShortcuts()
        loadPersonalWords()
    }

    private fun notifyImeShortcutsChanged() {
        keyboardPrefs.edit().putLong(KEY_SHORTCUTS_UPDATED_AT, System.currentTimeMillis()).apply()
    }

    private fun saveShortcuts() {
        try {
            val json = JSONObject()
            for ((k, entry) in userShortcuts) {
                val obj = JSONObject().apply {
                    put("phrase", entry.phrase)
                    put("instant", entry.instant)
                    put("lang", entry.lang)
                }
                json.put(k, obj)
            }
            prefs.edit().putString(KEY_SHORTCUTS_JSON, json.toString()).apply()
            notifyImeShortcutsChanged()
        } catch (_: Exception) {
            // Ignore serialization errors
        }
    }

    private fun loadPersonalWords() {
        personalWords.clear()
        val jsonStr = prefs.getString(KEY_PERSONAL_WORDS_JSON, null) ?: return
        try {
            val arr = JSONArray(jsonStr)
            for (i in 0 until arr.length()) {
                val word = arr.optString(i, "").trim()
                if (word.isNotEmpty()) personalWords.add(word)
            }
        } catch (_: Exception) {
            // Ignore malformed prefs JSON
        }
    }

    private fun savePersonalWords() {
        try {
            val arr = JSONArray()
            for (w in personalWords) arr.put(w)
            prefs.edit().putString(KEY_PERSONAL_WORDS_JSON, arr.toString()).apply()
            notifyImeShortcutsChanged()
        } catch (_: Exception) {
            // Ignore serialization errors
        }
    }

    /**
     * Checks if a word is an active shortcut on a word boundary. Returns replacement text or null.
     */
    fun getReplacement(shortcut: String, activeLang: String = LANG_ALL): String? {
        return findReplacement(rawInput = shortcut, composedInput = shortcut, triggerIsBoundary = true, activeLang = activeLang)
    }

    /**
     * Dual raw + composed lookup supporting Vietnamese Telex (e.g. raw `wfh` vs composed `ừh`),
     * language scoping (`lang = "vi" | "en" | "ko" | "all"`), per-entry `instant` flag, and `globalInstantExpand`.
     */
    fun findReplacement(
        rawInput: String,
        composedInput: String = rawInput,
        triggerIsBoundary: Boolean = true,
        activeLang: String = LANG_ALL
    ): String? {
        return findReplacementEntry(rawInput, composedInput, triggerIsBoundary, activeLang)?.phrase
    }

    fun findReplacementEntry(
        rawInput: String,
        composedInput: String = rawInput,
        triggerIsBoundary: Boolean = true,
        activeLang: String = LANG_ALL
    ): ShortcutEntry? {
        val composedKey = composedInput.trim().lowercase()
        val rawKey = rawInput.trim().lowercase()

        val entry = (if (composedKey.isNotEmpty()) userShortcuts[composedKey] else null)
            ?: (if (rawKey.isNotEmpty() && rawKey != composedKey) userShortcuts[rawKey] else null)
            ?: (if (composedKey.contains("dd")) userShortcuts[composedKey.replace("dd", "đ")] else null)
            ?: (if (rawKey.contains("dd")) userShortcuts[rawKey.replace("dd", "đ")] else null)
            ?: return null

        val normActive = normalizeLang(activeLang)
        if (entry.lang != LANG_ALL && normActive != LANG_ALL && entry.lang != normActive) {
            return null
        }

        return if (triggerIsBoundary || globalInstantExpand || entry.instant) entry else null
    }

    fun getAllShortcuts(): Map<String, String> {
        return userShortcuts.mapValues { it.value.phrase }
    }

    fun getAllEntries(): List<ShortcutEntry> {
        return userShortcuts.values.toList()
    }

    fun getEntry(shortcut: String): ShortcutEntry? {
        val key = shortcut.trim().lowercase()
        return userShortcuts[key]
    }

    fun addOrUpdateShortcut(shortcut: String, phrase: String, instant: Boolean = false, lang: String = LANG_ALL) {
        val s = shortcut.trim().lowercase()
        val p = normalizePhrase(phrase)
        val normLang = normalizeLang(lang)
        if (s.isNotEmpty() && p.isNotBlank()) {
            userShortcuts[s] = ShortcutEntry(s, p, instant, normLang)
            if (s in defaultShortcuts) {
                val removed = (prefs.getStringSet(KEY_REMOVED_DEFAULTS, emptySet()) ?: emptySet()) - s
                prefs.edit().putStringSet(KEY_REMOVED_DEFAULTS, removed).apply()
            }
            saveShortcuts()
        }
    }

    /** Re-imports the bundled 100 Vietnamese abbreviations preset (scoped to lang="vi"). */
    fun importVietnamesePreset(): Int {
        val preset = linkedMapOf<String, ShortcutEntry>()
        loadBundledPresetInto(preset, VI_PRESET_ASSET)
        if (preset.isEmpty()) return 0
        val removed = (prefs.getStringSet(KEY_REMOVED_DEFAULTS, emptySet()) ?: emptySet()).toMutableSet()
        for ((k, entry) in preset) {
            userShortcuts[k] = entry
            removed.remove(k)
        }
        prefs.edit().putStringSet(KEY_REMOVED_DEFAULTS, removed).apply()
        saveShortcuts()
        return preset.size
    }

    /**
     * Reverse-suffix multi-word shortcut matcher (Espanso-style): finds the longest multi-word
     * shortcut (key containing `' '`) at the end of [textBeforeCursor] on a valid bilateral
     * word boundary. Uses `regionMatches(ignoreCase = true)` to avoid `.lowercase()` length-shift
     * off-by-one bugs. Returns `(matchedKeyLength, phrase)` or null.
     */
    fun findMultiWordReplacement(
        textBeforeCursor: String,
        textAfterCursor: String,
        triggerIsBoundary: Boolean,
        activeLang: String = LANG_ALL
    ): Pair<Int, String>? {
        if (textBeforeCursor.isEmpty() || !isStandaloneRightBoundary(textAfterCursor)) return null
        val beforeLen = textBeforeCursor.length
        val normActive = normalizeLang(activeLang)
        var bestLen = 0
        var bestPhrase: String? = null
        for ((key, entry) in userShortcuts) {
            if (!key.contains(' ')) continue
            if (entry.lang != LANG_ALL && normActive != LANG_ALL && entry.lang != normActive) continue
            if (!(triggerIsBoundary || globalInstantExpand || entry.instant)) continue
            val keyLen = key.length
            if (keyLen <= bestLen || keyLen > beforeLen) continue
            val startIdx = beforeLen - keyLen
            if (textBeforeCursor.regionMatches(startIdx, key, 0, keyLen, ignoreCase = true)) {
                val prefix = textBeforeCursor.substring(0, startIdx)
                if (isValidTokenLeftBoundary(prefix)) {
                    bestLen = keyLen
                    bestPhrase = entry.phrase
                }
            }
        }
        return bestPhrase?.let { bestLen to it }
    }

    /** Longest registered multi-word shortcut key length (0 if no multi-word shortcuts exist). */
    fun maxMultiWordKeyLength(): Int {
        var maxLen = 0
        for (key in userShortcuts.keys) {
            if (key.contains(' ') && key.length > maxLen) {
                maxLen = key.length
            }
        }
        return maxLen
    }

    fun deleteShortcut(shortcut: String) {
        val s = shortcut.trim().lowercase()
        userShortcuts.remove(s)
        if (s in defaultShortcuts) {
            val removed = (prefs.getStringSet(KEY_REMOVED_DEFAULTS, emptySet()) ?: emptySet()) + s
            prefs.edit().putStringSet(KEY_REMOVED_DEFAULTS, removed).apply()
        }
        saveShortcuts()
    }

    fun addPersonalWord(word: String) {
        val cleaned = word.trim()
        if (cleaned.isNotEmpty()) {
            personalWords.add(cleaned)
            savePersonalWords()
        }
    }

    fun removePersonalWord(word: String) {
        val cleaned = word.trim()
        if (personalWords.remove(cleaned)) {
            savePersonalWords()
        }
    }

    fun getPersonalWords(): Set<String> = personalWords.toSet()

    /**
     * Exports all text replacement shortcuts (including per-entry `instant` flags and multi-line
     * phrases), `globalInstantExpand`, and personal words (merged with optional [userDb] and
     * [extraPersonalWords]) to a portable JSON document.
     */
    fun exportToJson(
        userDb: UserDictionaryDb? = null,
        extraPersonalWords: Collection<String> = emptyList()
    ): String {
        val root = JSONObject()
        root.put("version", EXPORT_VERSION)
        root.put("globalInstantExpand", globalInstantExpand)

        val shortcutsArray = JSONArray()
        for (entry in userShortcuts.values) {
            shortcutsArray.put(
                JSONObject().apply {
                    put("shortcut", entry.shortcut)
                    put("phrase", entry.phrase)
                    put("instant", entry.instant)
                    put("lang", entry.lang)
                }
            )
        }
        root.put("shortcuts", shortcutsArray)

        val mergedWords = linkedSetOf<String>()
        mergedWords.addAll(personalWords)
        for (word in extraPersonalWords) {
            val trimmed = word.trim()
            if (trimmed.isNotEmpty()) mergedWords.add(trimmed)
        }
        if (userDb != null) {
            for (lang in EXPORT_LANGUAGES) {
                for ((word, _) in userDb.getAllWordsForLanguage(lang)) {
                    val trimmed = word.trim()
                    if (trimmed.isNotEmpty()) mergedWords.add(trimmed)
                }
            }
        }

        val wordsArray = JSONArray()
        for (word in mergedWords) {
            wordsArray.put(word)
        }
        root.put("personalWords", wordsArray)

        return root.toString(2)
    }

    /**
     * Imports shortcuts and personal words from a JSON document created by [exportToJson].
     * When [replaceExisting] is true, existing shortcuts and personal words are cleared first.
     */
    fun importFromJson(
        jsonString: String,
        userDb: UserDictionaryDb? = null,
        replaceExisting: Boolean = false
    ): ImportResult {
        val root = JSONObject(jsonString)

        if (replaceExisting) {
            userShortcuts.clear()
            personalWords.clear()
        }

        if (root.has("globalInstantExpand")) {
            globalInstantExpand = root.optBoolean("globalInstantExpand", globalInstantExpand)
        }

        var shortcutsImported = 0
        when (val rawShortcuts = root.opt("shortcuts")) {
            is JSONArray -> {
                for (i in 0 until rawShortcuts.length()) {
                    val item = rawShortcuts.optJSONObject(i) ?: continue
                    val s = (item.optString("shortcut", "").ifBlank { item.optString("key", "") }).trim().lowercase()
                    val p = normalizePhrase(item.optString("phrase", ""))
                    val instant = item.optBoolean("instant", false)
                    val lang = normalizeLang(item.optString("lang", LANG_ALL))
                    if (s.isNotEmpty() && p.isNotBlank()) {
                        userShortcuts[s] = ShortcutEntry(s, p, instant, lang)
                        shortcutsImported++
                    }
                }
            }
            is JSONObject -> {
                for (key in rawShortcuts.keys()) {
                    val s = key.trim().lowercase()
                    if (s.isEmpty()) continue
                    when (val v = rawShortcuts.opt(key)) {
                        is JSONObject -> {
                            val p = normalizePhrase(v.optString("phrase", ""))
                            val instant = v.optBoolean("instant", false)
                            if (p.isNotBlank()) {
                                userShortcuts[s] = ShortcutEntry(s, p, instant)
                                shortcutsImported++
                            }
                        }
                        is String -> {
                            val p = normalizePhrase(v)
                            if (p.isNotBlank()) {
                                userShortcuts[s] = ShortcutEntry(s, p, instant = false)
                                shortcutsImported++
                            }
                        }
                    }
                }
            }
        }

        var personalWordsImported = 0
        val rawWords = root.optJSONArray("personalWords") ?: root.optJSONArray("personal_words")
        if (rawWords != null) {
            for (i in 0 until rawWords.length()) {
                val item = rawWords.opt(i)
                val word: String
                val lang: String
                when (item) {
                    is String -> {
                        word = item.trim()
                        lang = "QWERTY"
                    }
                    is JSONObject -> {
                        word = item.optString("word", "").trim()
                        lang = item.optString("lang", "QWERTY").ifBlank { "QWERTY" }
                    }
                    else -> continue
                }
                if (word.isNotEmpty()) {
                    personalWords.add(word)
                    userDb?.insertOrIncrementWord(word, lang)
                    personalWordsImported++
                }
            }
        }

        val shortcutsJson = JSONObject().apply {
            for ((k, entry) in userShortcuts) {
                put(k, JSONObject().apply {
                    put("phrase", entry.phrase)
                    put("instant", entry.instant)
                    put("lang", entry.lang)
                })
            }
        }
        val wordsJson = JSONArray().apply {
            for (w in personalWords) put(w)
        }
        prefs.edit().apply {
            if (replaceExisting) {
                putStringSet(KEY_REMOVED_DEFAULTS, defaultShortcuts.keys.toSet())
            }
            putString(KEY_SHORTCUTS_JSON, shortcutsJson.toString())
            putString(KEY_PERSONAL_WORDS_JSON, wordsJson.toString())
            apply()
        }
        notifyImeShortcutsChanged()
        return ImportResult(
            shortcutsImported = shortcutsImported,
            personalWordsImported = personalWordsImported
        )
    }

    private fun normalizePhrase(phrase: String): String {
        return phrase.replace("\r\n", "\n").replace("\r", "\n")
    }

    companion object {
        const val EXPORT_VERSION = 1
        const val LANG_ALL = "all"
        const val VI_PRESET_ASSET = "presets/vi_shortcuts_100.json"
        const val KEY_SHORTCUTS_UPDATED_AT = "shortcuts_updated_at"

        fun normalizeLang(lang: String?): String {
            return when (lang?.trim()?.lowercase()) {
                "vi", "vi_vn", "vi-vn" -> "vi"
                "en", "en_us", "en-us" -> "en"
                "ko", "ko_kr", "ko-kr" -> "ko"
                else -> LANG_ALL
            }
        }

        /**
         * Adapts the casing of an expanded Text Replacement [phrase] to match how the user typed
         * the shortcut ([raw] / [composed]):
         * - Phrases that do not start with a lowercase letter (e.g. "On my way!"), mixed-case
         *   phrases (e.g. "iPhone"), or email/URL literals (e.g. "jack@example.com") are preserved.
         * - If `composed.ifEmpty { raw }.trim()` has length >= 2 and all its letters are uppercase
         *   (with at least 2 letters, e.g. "KH", "ĐC"), returns `phrase.uppercase(locale)`.
         * - Else if the first character of `sample` is uppercase (e.g. "K", "V", "Kh", "Đc"),
         *   capitalizes the first character of `phrase` using [locale].
         */
        fun applyShortcutCase(
            phrase: String,
            raw: String,
            composed: String,
            locale: Locale = Locale.getDefault()
        ): String {
            if (phrase.isEmpty()) return phrase
            if (!phrase[0].isLowerCase()) return phrase
            if (phrase.any { it.isUpperCase() }) return phrase
            if (!phrase.any { it.isWhitespace() } && (phrase.contains('@') || phrase.contains("://"))) {
                return phrase
            }

            val sample = composed.ifEmpty { raw }.trim()
            if (sample.isEmpty()) return phrase

            val letters = sample.filter { it.isLetter() }
            if (sample.length >= 2 && letters.length >= 2 && letters.all { it.isUpperCase() }) {
                return phrase.uppercase(locale)
            }
            if (sample[0].isUpperCase()) {
                return phrase.replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
                }
            }
            return phrase
        }

        private fun isOpeningQuoteContext(ch: Char): Boolean =
            ch.isWhitespace() || ch == '\u00A0' || ch == '\u200B' || ch in "([{“‘«「『（【《"

        /**
         * First-principles left-boundary guard for Text Replacement and Autocorrect.
         *
         * A token may expand/autocorrect ONLY when it starts on a true standalone word boundary:
         * start-of-input, whitespace, unambiguous opening bracket/quote, or ASCII quote `"` / `'`
         * itself preceded by start-of-input / whitespace / opening bracket.
         *
         * Blocks tokens glued to digits (`200k`, `1.5m`, `2h`, `1000mah`), letters, dots
         * (`file.h`, `example.vn`), hyphens/underscores (`foo-k`, `foo_k`), paths/URLs (`/k`),
         * tags/mentions/currency (`#k`, `@k`, `$k`), or internal apostrophes (`a'k`).
         */
        fun isValidTokenLeftBoundary(textBeforeToken: String): Boolean {
            if (textBeforeToken.isEmpty()) return true
            val prev = textBeforeToken.last()
            if (prev.isWhitespace() || prev == '\u00A0' || prev == '\u200B') return true
            if (prev in "([{“‘«「『（【《") return true
            if (prev == '"' || prev == '\'') {
                return textBeforeToken.length == 1 ||
                    isOpeningQuoteContext(textBeforeToken[textBeforeToken.length - 2])
            }
            return false
        }

        /**
         * Inspects [textBeforeCursor] (which typically ends with [token]) and returns whether
         * [token] begins on a valid standalone left boundary.
         */
        fun hasStandaloneLeftBoundary(textBeforeCursor: String, token: String): Boolean {
            if (token.isEmpty()) return false
            val prefix = if (textBeforeCursor.endsWith(token)) {
                textBeforeCursor.substring(0, textBeforeCursor.length - token.length)
            } else {
                textBeforeCursor
            }
            return isValidTokenLeftBoundary(prefix)
        }

        /**
         * Right-boundary guard: returns `true` when [textAfterCursor] is empty, whitespace,
         * or a standalone closing delimiter / sentence punctuation. Blocks mid-word editing
         * (`k|ết`, `teh|ing`), identifiers (`foo|_bar`, `foo|-bar`), paths/domains/emails
         * (`k|/path`, `k|.com`, `k|@host`), contractions (`k|'s`), surrogate-pair letters,
         * and Unicode combining marks (`\u0301`).
         */
        fun isStandaloneRightBoundary(textAfterCursor: String): Boolean {
            if (textAfterCursor.isEmpty()) return true
            val cp = Character.codePointAt(textAfterCursor, 0)
            if (Character.isWhitespace(cp) || cp == 0x00A0 || cp == 0x200B) return true
            if (Character.isLetterOrDigit(cp)) return false
            val type = Character.getType(cp)
            if (type == Character.NON_SPACING_MARK.toInt() ||
                type == Character.COMBINING_SPACING_MARK.toInt() ||
                type == Character.ENCLOSING_MARK.toInt()
            ) {
                return false
            }
            if (cp == '_'.code || cp == '-'.code || cp == '/'.code || cp == '.'.code || cp == '@'.code || cp == '\''.code) {
                return false
            }
            return true
        }

        fun isValidTokenRightBoundary(textAfterCursor: String): Boolean =
            isStandaloneRightBoundary(textAfterCursor)

        /**
         * Bilateral (left + right) standalone boundary check for a typed [token].
         */
        fun hasBilateralWordBoundary(
            textBeforeCursor: String,
            textAfterCursor: String,
            token: String
        ): Boolean =
            hasStandaloneLeftBoundary(textBeforeCursor, token) &&
                isStandaloneRightBoundary(textAfterCursor)

        /**
         * Espanso-style cursor marker (`$|$`) splitter.
         * Splits at the first `$|$` and strips any subsequent `$|$` markers from `after`.
         * Returns `(cleanPhrase, charsAfterCursor)` where `charsAfterCursor` is non-null when
         * the phrase contained `$|$` so the IME can position the cursor cleanly at the marker.
         */
        fun splitCursorMarker(phrase: String): Pair<String, Int?> {
            val marker = "\$|\$"
            val idx = phrase.indexOf(marker)
            if (idx < 0) return phrase to null
            val before = phrase.substring(0, idx)
            val after = phrase.substring(idx + marker.length).replace(marker, "")
            return (before + after) to after.length
        }

        private const val PREFS_NAME = "jboard_text_replacements"
        private const val KEYBOARD_PREFS_NAME = "jboard_prefs"
        private const val KEY_SHORTCUTS_JSON = "shortcuts_json"
        private const val KEY_REMOVED_DEFAULTS = "removed_defaults"
        private const val KEY_PERSONAL_WORDS_JSON = "personal_words_json"
        private const val KEY_GLOBAL_INSTANT_EXPAND = "global_instant_expand"
        private val EXPORT_LANGUAGES = listOf("QWERTY", "VIETNAMESE", "KOREAN", "SPANISH", "AZERTY", "QWERTZ")
    }
}
