package com.jboard.keyboard.settings

import android.content.Context
import android.net.Uri
import android.util.Log
import com.jboard.keyboard.clipboard.ClipboardDatabase
import com.jboard.keyboard.dictionary.TextReplacementManager
import com.jboard.keyboard.dictionary.UserDictionaryDb
import com.jboard.keyboard.layout.LanguageLayout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Unified, versioned, 100% offline backup and restore manager for all user settings and data:
 *  - All SharedPreferences from [KeyboardPreferences] (`jboard_prefs`), excluding secret API keys
 *  - Text Replacement shortcuts (including per-entry `instant` and `lang` flags + `globalInstantExpand`)
 *  - Personal Dictionary words ([TextReplacementManager] + learned words/bigrams from [UserDictionaryDb])
 *  - Pinned Clipboard entries ([ClipboardDatabase])
 *  - Ignored Autocorrect words ([UserDictionaryDb])
 *  - Adaptive personal language model (`jboard_core/personal_bigrams.json`, including blocked suggestions)
 */
object FullBackupManager {

    private const val TAG = "FullBackupManager"

    const val SCHEMA_ID = "jboard_full_backup"
    const val SCHEMA_VERSION = 1
    const val KEYBOARD_PREFS_NAME = "jboard_prefs"
    const val PERSONAL_BIGRAMS_DIR = "jboard_core"
    const val PERSONAL_BIGRAMS_FILE = "personal_bigrams.json"

    /** Secret keys that must never be exported into portable backup files. */
    val EXCLUDED_PREF_KEYS: Set<String> = setOf("gemini_api_key", "custom_ai_key")

    private val VALID_PREF_TYPES = setOf("boolean", "int", "long", "float", "string", "string_set")

    data class ValidationResult(
        val valid: Boolean,
        val schemaVersion: Int,
        val error: String? = null
    )

    data class RestoreResult(
        val settingsRestored: Int,
        val shortcutsRestored: Int,
        val personalWordsRestored: Int,
        val pinnedClipsRestored: Int,
        val ignoredWordsRestored: Int,
        val userWordsRestored: Int,
        val userBigramsRestored: Int,
        val personalBigramsRestored: Boolean
    )

    class BackupValidationException(message: String) : IllegalArgumentException(message)

    fun getPersonalBigramsFile(context: Context): File {
        val appContext = context.applicationContext ?: context
        return File(File(appContext.filesDir, PERSONAL_BIGRAMS_DIR), PERSONAL_BIGRAMS_FILE)
    }

    /**
     * Exports all Jboard user settings and personal data into a single versioned [JSONObject].
     */
    fun exportToJsonObject(context: Context): JSONObject {
        val appContext = context.applicationContext ?: context
        val root = JSONObject()
        root.put("schema", SCHEMA_ID)
        root.put("version", SCHEMA_VERSION)
        root.put("exportedAt", System.currentTimeMillis())

        // 1. All SharedPreferences from KeyboardPreferences (jboard_prefs), excluding secrets
        val prefsJson = JSONObject()
        val kbPrefs = appContext.getSharedPreferences(KEYBOARD_PREFS_NAME, Context.MODE_PRIVATE)
        for ((key, value) in kbPrefs.all) {
            if (key in EXCLUDED_PREF_KEYS) continue
            val entry = JSONObject()
            when (value) {
                is Boolean -> {
                    entry.put("type", "boolean")
                    entry.put("value", value)
                }
                is Int -> {
                    entry.put("type", "int")
                    entry.put("value", value)
                }
                is Long -> {
                    entry.put("type", "long")
                    entry.put("value", value)
                }
                is Float -> {
                    entry.put("type", "float")
                    entry.put("value", value.toDouble())
                }
                is String -> {
                    entry.put("type", "string")
                    entry.put("value", value)
                }
                is Set<*> -> {
                    entry.put("type", "string_set")
                    val arr = JSONArray()
                    value.map { it.toString() }.sorted().forEach { arr.put(it) }
                    entry.put("value", arr)
                }
                else -> continue
            }
            prefsJson.put(key, entry)
        }
        root.put("preferences", prefsJson)

        // 2. Text Replacement shortcuts & Personal Dictionary words
        val trManager = TextReplacementManager(appContext)
        val shortcutsArray = JSONArray()
        for (entry in trManager.getAllEntries()) {
            shortcutsArray.put(
                JSONObject().apply {
                    put("shortcut", entry.shortcut)
                    put("phrase", entry.phrase)
                    put("instant", entry.instant)
                    put("lang", entry.lang)
                }
            )
        }
        root.put(
            "textReplacements",
            JSONObject().apply {
                put("globalInstantExpand", trManager.globalInstantExpand)
                put("shortcuts", shortcutsArray)
            }
        )

        val userDb = UserDictionaryDb.getInstance(appContext)
        val personalWordsArray = JSONArray()
        for (word in trManager.getPersonalWords()) {
            personalWordsArray.put(word)
        }

        val learnedWordsArray = JSONArray()
        val languages = LanguageLayout.entries.map { it.name }.toSet()
        for (lang in languages) {
            for ((word, freq) in userDb.getAllWordsForLanguage(lang)) {
                learnedWordsArray.put(
                    JSONObject().apply {
                        put("word", word)
                        put("freq", freq)
                        put("lang", lang)
                    }
                )
            }
        }

        val learnedBigramsArray = JSONArray()
        for ((prev, nextList) in userDb.getAllBigrams()) {
            for ((next, freq) in nextList) {
                learnedBigramsArray.put(
                    JSONObject().apply {
                        put("prev", prev)
                        put("next", next)
                        put("freq", freq)
                    }
                )
            }
        }

        root.put(
            "personalDictionary",
            JSONObject().apply {
                put("words", personalWordsArray)
                put("learnedWords", learnedWordsArray)
                put("learnedBigrams", learnedBigramsArray)
            }
        )

        // 3. Pinned Clipboard entries
        val pinnedClipsArray = JSONArray()
        try {
            val clipDb = ClipboardDatabase(appContext)
            for (clip in clipDb.getAllClips().filter { it.isPinned }) {
                pinnedClipsArray.put(
                    JSONObject().apply {
                        put("text", clip.text)
                        put("timestamp", clip.timestamp)
                        put("mimeType", clip.mimeType)
                    }
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to export pinned clipboard entries", e)
        }
        root.put("pinnedClipboard", pinnedClipsArray)

        // 4. Ignored Autocorrect words (UserDictionaryDb)
        val ignoredArray = JSONArray()
        for (word in userDb.getAllIgnoredWords().sorted()) {
            ignoredArray.put(word)
        }
        root.put("ignoredAutocorrectWords", ignoredArray)

        // 5. personal_bigrams.json (including blocked suggestions, bigrams, trigrams, unigrams, starters)
        val bigramsFile = getPersonalBigramsFile(appContext)
        if (bigramsFile.exists() && bigramsFile.isFile && bigramsFile.length() > 0) {
            try {
                val raw = bigramsFile.readText(Charsets.UTF_8)
                if (raw.isNotBlank()) {
                    root.put("personalBigrams", JSONObject(raw))
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to read personal_bigrams.json during export", e)
            }
        }

        return root
    }

    /**
     * Exports all Jboard user settings and personal data as a pretty-printed JSON string.
     */
    fun exportToJson(context: Context): String {
        return exportToJsonObject(context).toString(2)
    }

    /**
     * Validates a candidate backup JSON string against the versioned backup schema without
     * mutating any on-device state.
     */
    fun validate(jsonString: String): ValidationResult {
        if (jsonString.isBlank()) {
            return ValidationResult(false, 0, "Backup JSON is empty")
        }

        val root = try {
            JSONObject(jsonString)
        } catch (e: Exception) {
            return ValidationResult(false, 0, "Malformed JSON: ${e.message}")
        }

        val schema = root.optString("schema", "")
        if (schema != SCHEMA_ID) {
            return ValidationResult(false, 0, "Invalid backup schema: expected '$SCHEMA_ID', got '$schema'")
        }

        if (!root.has("version") || root.isNull("version")) {
            return ValidationResult(false, 0, "Missing required 'version' field")
        }
        val versionObj = root.opt("version")
        if (versionObj !is Int && versionObj !is Long) {
            return ValidationResult(false, 0, "Invalid 'version' field type")
        }
        val version = (versionObj as Number).toInt()
        if (version < 1 || version > SCHEMA_VERSION) {
            return ValidationResult(false, version, "Unsupported backup version: $version (supported: 1..$SCHEMA_VERSION)")
        }

        // Validate preferences section
        if (root.has("preferences") && !root.isNull("preferences")) {
            val prefs = root.optJSONObject("preferences")
                ?: return ValidationResult(false, version, "'preferences' must be a JSON object")
            for (key in prefs.keys()) {
                val entry = prefs.optJSONObject(key)
                    ?: return ValidationResult(false, version, "Preference '$key' must be a typed JSON object")
                val type = entry.optString("type", "")
                if (type !in VALID_PREF_TYPES) {
                    return ValidationResult(false, version, "Preference '$key' has unsupported type '$type'")
                }
                if (!entry.has("value") || entry.isNull("value")) {
                    return ValidationResult(false, version, "Preference '$key' is missing 'value'")
                }
                if (type == "string_set" && entry.optJSONArray("value") == null) {
                    return ValidationResult(false, version, "Preference '$key' string_set value must be a JSON array")
                }
            }
        }

        // Validate textReplacements section
        if (root.has("textReplacements") && !root.isNull("textReplacements")) {
            val tr = root.optJSONObject("textReplacements")
                ?: return ValidationResult(false, version, "'textReplacements' must be a JSON object")
            if (tr.has("shortcuts") && !tr.isNull("shortcuts") && tr.optJSONArray("shortcuts") == null) {
                return ValidationResult(false, version, "'textReplacements.shortcuts' must be a JSON array")
            }
        }

        // Validate personalDictionary section
        if (root.has("personalDictionary") && !root.isNull("personalDictionary")) {
            val pd = root.optJSONObject("personalDictionary")
                ?: return ValidationResult(false, version, "'personalDictionary' must be a JSON object")
            if (pd.has("words") && !pd.isNull("words") && pd.optJSONArray("words") == null) {
                return ValidationResult(false, version, "'personalDictionary.words' must be a JSON array")
            }
            if (pd.has("learnedWords") && !pd.isNull("learnedWords") && pd.optJSONArray("learnedWords") == null) {
                return ValidationResult(false, version, "'personalDictionary.learnedWords' must be a JSON array")
            }
            if (pd.has("learnedBigrams") && !pd.isNull("learnedBigrams") && pd.optJSONArray("learnedBigrams") == null) {
                return ValidationResult(false, version, "'personalDictionary.learnedBigrams' must be a JSON array")
            }
        }

        // Validate pinnedClipboard section
        if (root.has("pinnedClipboard") && !root.isNull("pinnedClipboard")) {
            if (root.optJSONArray("pinnedClipboard") == null) {
                return ValidationResult(false, version, "'pinnedClipboard' must be a JSON array")
            }
        }

        // Validate ignoredAutocorrectWords section
        if (root.has("ignoredAutocorrectWords") && !root.isNull("ignoredAutocorrectWords")) {
            if (root.optJSONArray("ignoredAutocorrectWords") == null) {
                return ValidationResult(false, version, "'ignoredAutocorrectWords' must be a JSON array")
            }
        }

        // Validate personalBigrams section
        if (root.has("personalBigrams") && !root.isNull("personalBigrams")) {
            if (root.optJSONObject("personalBigrams") == null) {
                return ValidationResult(false, version, "'personalBigrams' must be a JSON object")
            }
        }

        return ValidationResult(true, version, null)
    }

    /**
     * Validates and restores a full backup from [jsonString].
     *
     * @param replaceExisting When `true` (default), clears existing non-secret preferences,
     *   shortcuts, personal dictionary entries, pinned clips, ignored words, and
     *   `personal_bigrams.json` before applying the backup for an exact round-trip restore.
     * @throws BackupValidationException if schema validation fails.
     */
    fun importFromJson(
        context: Context,
        jsonString: String,
        replaceExisting: Boolean = true
    ): RestoreResult {
        val validation = validate(jsonString)
        if (!validation.valid) {
            throw BackupValidationException(validation.error ?: "Invalid backup schema")
        }

        val appContext = context.applicationContext ?: context
        val root = JSONObject(jsonString)

        // 1. Restore SharedPreferences (jboard_prefs)
        var settingsRestored = 0
        val kbPrefs = appContext.getSharedPreferences(KEYBOARD_PREFS_NAME, Context.MODE_PRIVATE)
        val prefsJson = root.optJSONObject("preferences")
        if (prefsJson != null) {
            val editor = kbPrefs.edit()
            if (replaceExisting) {
                for (existingKey in kbPrefs.all.keys) {
                    if (existingKey !in EXCLUDED_PREF_KEYS) {
                        editor.remove(existingKey)
                    }
                }
            }
            for (key in prefsJson.keys()) {
                if (key in EXCLUDED_PREF_KEYS) continue
                val entry = prefsJson.optJSONObject(key) ?: continue
                when (entry.optString("type")) {
                    "boolean" -> {
                        editor.putBoolean(key, entry.getBoolean("value"))
                        settingsRestored++
                    }
                    "int" -> {
                        editor.putInt(key, entry.getInt("value"))
                        settingsRestored++
                    }
                    "long" -> {
                        editor.putLong(key, entry.getLong("value"))
                        settingsRestored++
                    }
                    "float" -> {
                        editor.putFloat(key, entry.getDouble("value").toFloat())
                        settingsRestored++
                    }
                    "string" -> {
                        editor.putString(key, entry.getString("value"))
                        settingsRestored++
                    }
                    "string_set" -> {
                        val arr = entry.getJSONArray("value")
                        val set = linkedSetOf<String>()
                        for (i in 0 until arr.length()) {
                            set.add(arr.getString(i))
                        }
                        editor.putStringSet(key, set)
                        settingsRestored++
                    }
                }
            }
            editor.commit()
        }

        // 2. Restore Text Replacement shortcuts & Personal Dictionary words
        val trManager = TextReplacementManager(appContext)
        var shortcutsRestored = 0
        var personalWordsRestored = 0

        val trJson = root.optJSONObject("textReplacements")
        if (trJson != null) {
            if (replaceExisting) {
                for (existing in trManager.getAllEntries()) {
                    trManager.deleteShortcut(existing.shortcut)
                }
            }
            if (trJson.has("globalInstantExpand")) {
                trManager.globalInstantExpand = trJson.optBoolean("globalInstantExpand", false)
            }
            val shortcutsArr = trJson.optJSONArray("shortcuts")
            if (shortcutsArr != null) {
                for (i in 0 until shortcutsArr.length()) {
                    val item = shortcutsArr.optJSONObject(i) ?: continue
                    val shortcut = item.optString("shortcut", "").trim()
                    val phrase = item.optString("phrase", "")
                    val instant = item.optBoolean("instant", false)
                    val lang = item.optString("lang", TextReplacementManager.LANG_ALL)
                    if (shortcut.isNotEmpty() && phrase.isNotBlank()) {
                        trManager.addOrUpdateShortcut(shortcut, phrase, instant, lang)
                        shortcutsRestored++
                    }
                }
            }
        }

        val userDb = UserDictionaryDb.getInstance(appContext)
        if (replaceExisting) {
            userDb.clearAll()
        }

        var userWordsRestored = 0
        var userBigramsRestored = 0
        val pdJson = root.optJSONObject("personalDictionary")
        if (pdJson != null) {
            if (replaceExisting) {
                for (existingWord in trManager.getPersonalWords()) {
                    trManager.removePersonalWord(existingWord)
                }
            }
            val wordsArr = pdJson.optJSONArray("words")
            if (wordsArr != null) {
                for (i in 0 until wordsArr.length()) {
                    val word = wordsArr.optString(i, "").trim()
                    if (word.isNotEmpty()) {
                        trManager.addPersonalWord(word)
                        personalWordsRestored++
                    }
                }
            }

            val learnedWordsArr = pdJson.optJSONArray("learnedWords")
            if (learnedWordsArr != null) {
                for (i in 0 until learnedWordsArr.length()) {
                    val item = learnedWordsArr.optJSONObject(i) ?: continue
                    val word = item.optString("word", "").trim()
                    val lang = item.optString("lang", LanguageLayout.QWERTY.name).ifBlank { LanguageLayout.QWERTY.name }
                    if (word.isNotEmpty()) {
                        userDb.insertOrIncrementWord(word, lang)
                        userWordsRestored++
                    }
                }
            }

            val learnedBigramsArr = pdJson.optJSONArray("learnedBigrams")
            if (learnedBigramsArr != null) {
                for (i in 0 until learnedBigramsArr.length()) {
                    val item = learnedBigramsArr.optJSONObject(i) ?: continue
                    val prev = item.optString("prev", "").trim()
                    val next = item.optString("next", "").trim()
                    val freq = item.optInt("freq", 1).coerceIn(1, 50)
                    if (prev.isNotEmpty() && next.isNotEmpty()) {
                        repeat(freq) {
                            userDb.learnBigram(prev, next)
                        }
                        userBigramsRestored++
                    }
                }
            }
        }

        // 3. Restore Pinned Clipboard entries
        var pinnedClipsRestored = 0
        val pinnedClipsArr = root.optJSONArray("pinnedClipboard")
        if (pinnedClipsArr != null) {
            val clipDb = ClipboardDatabase(appContext)
            if (replaceExisting) {
                for (existing in clipDb.getAllClips().filter { it.isPinned }) {
                    clipDb.deleteClip(existing.id)
                }
            }
            for (i in 0 until pinnedClipsArr.length()) {
                val item = pinnedClipsArr.optJSONObject(i) ?: continue
                val text = item.optString("text", "")
                if (text.isNotBlank()) {
                    val id = clipDb.addClip(text)
                    if (id > 0) {
                        clipDb.setPinned(id, true)
                        pinnedClipsRestored++
                    }
                }
            }
        }

        // 4. Restore Ignored Autocorrect words
        var ignoredWordsRestored = 0
        val ignoredArr = root.optJSONArray("ignoredAutocorrectWords")
        if (ignoredArr != null) {
            for (i in 0 until ignoredArr.length()) {
                val word = ignoredArr.optString(i, "").trim()
                if (word.isNotEmpty()) {
                    userDb.addIgnoredWord(word)
                    ignoredWordsRestored++
                }
            }
        }

        // 5. Restore personal_bigrams.json atomically (including blocked suggestions)
        var personalBigramsRestored = false
        val bigramsFile = getPersonalBigramsFile(appContext)
        val bigramsJson = root.optJSONObject("personalBigrams")
        if (bigramsJson != null) {
            val parentDir = bigramsFile.parentFile
            if (parentDir != null && !parentDir.exists()) {
                parentDir.mkdirs()
            }
            val tmpFile = File(bigramsFile.parentFile, "$PERSONAL_BIGRAMS_FILE.tmp")
            tmpFile.writeText(bigramsJson.toString(2), Charsets.UTF_8)
            if (!tmpFile.renameTo(bigramsFile)) {
                // Fallback if renameTo fails across filesystems
                bigramsFile.writeText(bigramsJson.toString(2), Charsets.UTF_8)
                tmpFile.delete()
            }
            personalBigramsRestored = true
        } else if (replaceExisting && bigramsFile.exists()) {
            bigramsFile.delete()
        }

        return RestoreResult(
            settingsRestored = settingsRestored,
            shortcutsRestored = shortcutsRestored,
            personalWordsRestored = personalWordsRestored,
            pinnedClipsRestored = pinnedClipsRestored,
            ignoredWordsRestored = ignoredWordsRestored,
            userWordsRestored = userWordsRestored,
            userBigramsRestored = userBigramsRestored,
            personalBigramsRestored = personalBigramsRestored
        )
    }

    /**
     * Writes the full backup JSON to a SAF [Uri].
     */
    fun exportToUri(context: Context, uri: Uri): Boolean {
        return try {
            val payload = exportToJson(context).toByteArray(Charsets.UTF_8)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(payload)
                out.flush()
            } != null
        } catch (e: Exception) {
            Log.e(TAG, "Failed to export backup to URI", e)
            false
        }
    }

    /**
     * Reads, validates, and restores a full backup from a SAF [Uri].
     */
    fun importFromUri(context: Context, uri: Uri, replaceExisting: Boolean = true): RestoreResult {
        val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw BackupValidationException("Unable to read backup file from URI")
        return importFromJson(context, raw, replaceExisting)
    }
}
