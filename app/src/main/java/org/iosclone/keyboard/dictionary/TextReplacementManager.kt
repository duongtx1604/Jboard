package org.iosclone.keyboard.dictionary

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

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
        val instant: Boolean = false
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

    // Like iOS, only "omw" ships by default. Abbreviations such as "tbh" or "idk" are
    // how people text now, so they are not expanded unless the user adds them.
    private val defaultShortcuts = mapOf(
        "omw" to ShortcutEntry("omw", "On my way!", instant = false)
    )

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
                        if (phrase.isNotBlank()) {
                            userShortcuts[normalizedKey] = ShortcutEntry(normalizedKey, phrase, instant)
                        }
                    }
                    is String -> {
                        val phrase = normalizePhrase(value)
                        if (phrase.isNotBlank()) {
                            userShortcuts[normalizedKey] = ShortcutEntry(normalizedKey, phrase, instant = false)
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Ignore malformed prefs JSON
        }
    }

    private fun saveShortcuts() {
        try {
            val json = JSONObject()
            for ((k, entry) in userShortcuts) {
                val obj = JSONObject().apply {
                    put("phrase", entry.phrase)
                    put("instant", entry.instant)
                }
                json.put(k, obj)
            }
            prefs.edit().putString(KEY_SHORTCUTS_JSON, json.toString()).apply()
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
        } catch (_: Exception) {
            // Ignore serialization errors
        }
    }

    /**
     * Checks if a word is an active shortcut on a word boundary. Returns replacement text or null.
     */
    fun getReplacement(shortcut: String): String? {
        return findReplacement(rawInput = shortcut, composedInput = shortcut, triggerIsBoundary = true)
    }

    /**
     * Dual raw + composed lookup supporting Vietnamese Telex (e.g. raw `wfh` vs composed `ừh`),
     * per-entry `instant` flag, and `globalInstantExpand`.
     *
     * When [triggerIsBoundary] is true (Space / punctuation), any matching shortcut expands.
     * When [triggerIsBoundary] is false (mid-typing), expansion occurs only if
     * `globalInstantExpand` or the entry's `instant` flag is enabled.
     */
    fun findReplacement(
        rawInput: String,
        composedInput: String = rawInput,
        triggerIsBoundary: Boolean = true
    ): String? {
        return findReplacementEntry(rawInput, composedInput, triggerIsBoundary)?.phrase
    }

    fun findReplacementEntry(
        rawInput: String,
        composedInput: String = rawInput,
        triggerIsBoundary: Boolean = true
    ): ShortcutEntry? {
        val composedKey = composedInput.trim().lowercase()
        val rawKey = rawInput.trim().lowercase()

        val entry = (if (composedKey.isNotEmpty()) userShortcuts[composedKey] else null)
            ?: (if (rawKey.isNotEmpty() && rawKey != composedKey) userShortcuts[rawKey] else null)
            ?: return null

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

    fun addOrUpdateShortcut(shortcut: String, phrase: String, instant: Boolean = false) {
        val s = shortcut.trim().lowercase()
        val p = normalizePhrase(phrase)
        if (s.isNotEmpty() && p.isNotBlank()) {
            userShortcuts[s] = ShortcutEntry(s, p, instant)
            if (s in defaultShortcuts) {
                val removed = (prefs.getStringSet(KEY_REMOVED_DEFAULTS, emptySet()) ?: emptySet()) - s
                prefs.edit().putStringSet(KEY_REMOVED_DEFAULTS, removed).apply()
            }
            saveShortcuts()
        }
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
                    val s = item.optString("shortcut", "").trim().lowercase()
                    val p = normalizePhrase(item.optString("phrase", ""))
                    val instant = item.optBoolean("instant", false)
                    if (s.isNotEmpty() && p.isNotBlank()) {
                        userShortcuts[s] = ShortcutEntry(s, p, instant)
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
        private const val PREFS_NAME = "ios_text_replacements"
        private const val KEYBOARD_PREFS_NAME = "ios_keyboard_prefs"
        private const val KEY_SHORTCUTS_JSON = "shortcuts_json"
        private const val KEY_REMOVED_DEFAULTS = "removed_defaults"
        private const val KEY_PERSONAL_WORDS_JSON = "personal_words_json"
        private const val KEY_GLOBAL_INSTANT_EXPAND = "global_instant_expand"
        private val EXPORT_LANGUAGES = listOf("QWERTY", "VIETNAMESE", "KOREAN", "SPANISH", "AZERTY", "QWERTZ")
    }
}
