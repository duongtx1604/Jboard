package com.jboard.keyboard.settings

import android.content.Context
import android.net.Uri
import android.os.Process
import android.util.Log
import com.jboard.keyboard.clipboard.ClipboardDatabase
import com.jboard.keyboard.dictionary.TextReplacementManager
import com.jboard.keyboard.dictionary.UserDictionaryDb
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.theme.AppearanceConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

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
    const val MAX_IMPORT_BYTES = 24 * 1024 * 1024
    const val KEYBOARD_PREFS_NAME = "jboard_prefs"
    const val KEY_FULL_BACKUP_RESTORED_AT = "full_backup_restored_at"
    const val PERSONAL_BIGRAMS_DIR = "jboard_core"
    const val PERSONAL_BIGRAMS_FILE = "personal_bigrams.json"
    /** DictionaryEngine's learned fixes ("nosjjssjtsj" → "nothing"), kept in their own prefs file. */
    const val LEARNING_PREFS_NAME = "ios_keyboard_learning"
    const val MAX_LEARNED_FIXES = 2000
    private const val MAX_FIX_LENGTH = 64
    /** Per-key pictures: each file and the whole set are capped so a backup stays under MAX_IMPORT_BYTES. */
    const val MAX_KEY_IMAGE_BYTES = 2L * 1024 * 1024
    const val MAX_KEY_IMAGES_TOTAL_BYTES = 12L * 1024 * 1024
    private const val MAX_KEY_IMAGES = 64
    private const val MAX_KEY_IMAGE_DIMENSION = 4096

    /** Secret keys that must never be exported into portable backup files. */
    val EXCLUDED_PREF_KEYS: Set<String> = KeyboardPreferences.LEGACY_NETWORK_PREF_KEYS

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
            // Same allowlist as restore: user settings only, never secrets or internal state.
            if (key in EXCLUDED_PREF_KEYS || !BackupPrefPolicy.isRestorable(key)) continue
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
                    if (!value.isFinite()) continue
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
            ClipboardDatabase(appContext).use { clipDb ->
                for (clip in clipDb.getPinnedClipsReadOnly()) {
                    pinnedClipsArray.put(
                        JSONObject().apply {
                            put("text", clip.fullText())
                            put("timestamp", clip.timestamp)
                            put("mimeType", clip.mimeType)
                        }
                    )
                }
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

        // 6. Learned fixes (picked a suggestion / retyped a word: X becomes Y next time)
        val fixesRaw = appContext.getSharedPreferences(LEARNING_PREFS_NAME, Context.MODE_PRIVATE).getString("fixes", null)
        if (!fixesRaw.isNullOrBlank()) {
            try { root.put("learnedFixes", JSONObject(fixesRaw)) } catch (e: Exception) { Log.w(TAG, "Bad learned fixes, skipped", e) }
        }

        // 7. Per-key pictures (paths on this phone mean nothing elsewhere: the bytes travel)
        val keyImages = JSONObject()
        var imageBytes = 0L
        val perKey = AppearanceConfig.parsePerKey(kbPrefs.getString("appearance_per_key", null))
        for ((id, style) in perKey) {
            val f = style.imagePath?.let { File(it) } ?: continue
            if (!f.isFile || f.length() <= 0 || f.length() > MAX_KEY_IMAGE_BYTES) continue
            if (imageBytes + f.length() > MAX_KEY_IMAGES_TOTAL_BYTES) break
            try {
                keyImages.put(id, android.util.Base64.encodeToString(f.readBytes(), android.util.Base64.NO_WRAP))
                imageBytes += f.length()
            } catch (e: Exception) { Log.w(TAG, "Key picture for '$id' skipped", e) }
        }
        if (keyImages.length() > 0) root.put("keyImages", keyImages)

        return root
    }

    /** Learned fixes from a backup: plain word → word pairs only, bounded. */
    private fun restoreLearnedFixes(context: Context, json: JSONObject?, replaceExisting: Boolean): Int {
        if (json == null) return 0
        val prefs = context.getSharedPreferences(LEARNING_PREFS_NAME, Context.MODE_PRIVATE)
        val merged = LinkedHashMap<String, String>()
        if (!replaceExisting) {
            try {
                val cur = JSONObject(prefs.getString("fixes", "{}") ?: "{}")
                for (k in cur.keys()) merged[k] = cur.getString(k)
            } catch (_: Exception) {}
        }
        var n = 0
        for (k in json.keys()) {
            val v = json.opt(k) as? String ?: continue
            if (k.isBlank() || v.isBlank() || k.length > MAX_FIX_LENGTH || v.length > MAX_FIX_LENGTH) continue
            if (k.any { it.isISOControl() } || v.any { it.isISOControl() }) continue
            merged[k] = v; n++
            if (merged.size >= MAX_LEARNED_FIXES) break
        }
        val out = JSONObject(); for ((k, v) in merged) out.put(k, v)
        prefs.edit().putString("fixes", out.toString()).commit()
        return n
    }

    /**
     * Per-key pictures from a backup: each must decode as a real image within the size limits;
     * written to app-private key_images/ and re-attached to the restored per-key styles.
     */
    private fun restoreKeyImages(context: Context, json: JSONObject?, kbPrefs: android.content.SharedPreferences): Int {
        if (json == null) return 0
        val dir = File(context.filesDir, "key_images").apply { mkdirs() }
        val restored = HashMap<String, String>()
        var total = 0L
        for ((n, id) in json.keys().asSequence().take(MAX_KEY_IMAGES).withIndex()) {
            val encoded = json.opt(id) as? String ?: continue
            val bytes = try { android.util.Base64.decode(encoded, android.util.Base64.NO_WRAP) } catch (_: Exception) { continue }
            if (bytes.isEmpty() || bytes.size > MAX_KEY_IMAGE_BYTES || total + bytes.size > MAX_KEY_IMAGES_TOTAL_BYTES) continue
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0 ||
                bounds.outWidth > MAX_KEY_IMAGE_DIMENSION || bounds.outHeight > MAX_KEY_IMAGE_DIMENSION) continue
            val safe = id.map { if (it.isLetterOrDigit()) it else '_' }.joinToString("").take(24).ifEmpty { "key" }
            dir.listFiles()?.filter { it.name.startsWith("${safe}_") }?.forEach { it.delete() }
            val f = File(dir, "${safe}_restored_${System.currentTimeMillis()}_$n.img")
            f.writeBytes(bytes)
            restored[id] = f.absolutePath
            total += bytes.size
        }
        if (restored.isEmpty()) return 0
        val styles = AppearanceConfig.parsePerKey(kbPrefs.getString("appearance_per_key", null)).toMutableMap()
        for ((id, path) in restored) {
            styles[id] = (styles[id] ?: com.jboard.keyboard.theme.KeyStyle()).copy(imagePath = path)
        }
        kbPrefs.edit().putString("appearance_per_key", AppearanceConfig(perKey = styles).perKeyJson()).commit()
        return restored.size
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

        return validateRoot(root)
    }

    private fun validateRoot(root: JSONObject): ValidationResult {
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
        val versionLong = (versionObj as Number).toLong()
        if (versionLong < 1L || versionLong > SCHEMA_VERSION.toLong()) {
            val reported = if (versionLong in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) versionLong.toInt() else 0
            return ValidationResult(false, reported, "Unsupported backup version: $versionLong (supported: 1..$SCHEMA_VERSION)")
        }
        val version = versionLong.toInt()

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
                val rawVal = entry.opt("value")
                if (!isValidPrefValue(type, rawVal)) {
                    return ValidationResult(false, version, "Preference '$key' value does not match declared type '$type'")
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
    private fun isValidPrefValue(type: String, rawVal: Any?): Boolean = when (type) {
        "boolean" -> rawVal is Boolean
        "int" -> (rawVal is Int || rawVal is Long) &&
            (rawVal as Number).toLong() in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()
        "long" -> rawVal is Int || rawVal is Long
        "float" -> rawVal is Number &&
            rawVal.toDouble().isFinite() &&
            rawVal.toDouble().toFloat().isFinite()
        "string" -> rawVal is String
        "string_set" -> {
            val arr = rawVal as? JSONArray ?: return false
            (0 until arr.length()).all { i -> arr.opt(i) is String }
        }
        else -> false
    }

    private fun matchesExistingPrefType(existing: Any, declaredType: String): Boolean = when (declaredType) {
        "boolean" -> existing is Boolean
        "int" -> existing is Int
        "long" -> existing is Long
        "float" -> existing is Float
        "string" -> existing is String
        "string_set" -> existing is Set<*>
        else -> false
    }

    private fun sanitizeAppearancePerKey(rawValue: String): String {
        val styles = AppearanceConfig.parsePerKey(rawValue).mapValues { (_, s) ->
            if (s.imagePath != null) s.copy(imagePath = null) else s
        }
        return AppearanceConfig(perKey = styles).perKeyJson()
    }

    private fun readStreamCapped(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) {
                throw BackupValidationException("Backup file exceeds maximum size of $maxBytes bytes")
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    fun importFromJson(
        context: Context,
        jsonString: String,
        replaceExisting: Boolean = true
    ): RestoreResult {
        if (jsonString.isBlank()) {
            throw BackupValidationException("Backup JSON is empty")
        }
        val root = try {
            JSONObject(jsonString)
        } catch (e: Exception) {
            throw BackupValidationException("Malformed JSON: ${e.message}")
        }
        val validation = validateRoot(root)
        if (!validation.valid) {
            throw BackupValidationException(validation.error ?: "Invalid backup schema")
        }

        val appContext = context.applicationContext ?: context

        // 1. Restore SharedPreferences (jboard_prefs)
        var settingsRestored = 0
        val kbPrefs = appContext.getSharedPreferences(KEYBOARD_PREFS_NAME, Context.MODE_PRIVATE)
        val prefsJson = root.optJSONObject("preferences")
        // Snapshot so a failure in any later stage rolls the settings back (no half-restored prefs).
        val prefsSnapshot: Map<String, *> = HashMap(kbPrefs.all)
        if (prefsJson != null) {
            val existingPrefs = kbPrefs.all
            val editor = kbPrefs.edit()
            if (replaceExisting) {
                // Only user-facing settings are replaced; internal state is left alone.
                for (existingKey in existingPrefs.keys) {
                    if (BackupPrefPolicy.isRestorable(existingKey)) {
                        editor.remove(existingKey)
                    }
                }
            }
            for (key in prefsJson.keys()) {
                if (!BackupPrefPolicy.isRestorable(key)) {
                    Log.w(TAG, "Skipping preference '$key': not an allowed backup key")
                    continue
                }
                val entry = prefsJson.optJSONObject(key) ?: continue
                val declaredType = entry.optString("type")
                val existing = existingPrefs[key]
                if (existing != null && !matchesExistingPrefType(existing, declaredType)) {
                    Log.w(TAG, "Skipping preference '$key': backup type '$declaredType' mismatches existing ${existing.javaClass.simpleName}")
                    continue
                }
                val rawVal = entry.opt("value")
                when (declaredType) {
                    "boolean" -> {
                        editor.putBoolean(key, rawVal as Boolean)
                        settingsRestored++
                    }
                    "int" -> {
                        editor.putInt(key, (rawVal as Number).toInt())
                        settingsRestored++
                    }
                    "long" -> {
                        editor.putLong(key, (rawVal as Number).toLong())
                        settingsRestored++
                    }
                    "float" -> {
                        val f = (rawVal as Number).toDouble().toFloat()
                        if (f.isFinite()) {
                            editor.putFloat(key, f)
                            settingsRestored++
                        }
                    }
                    "string" -> {
                        val str = rawVal as String
                        val sanitized = if (key == "appearance_per_key") sanitizeAppearancePerKey(str) else str
                        editor.putString(key, sanitized)
                        settingsRestored++
                    }
                    "string_set" -> {
                        val arr = rawVal as JSONArray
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

        try {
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
        var userWordsRestored = 0
        var userBigramsRestored = 0
        val pdJson = root.optJSONObject("personalDictionary")
        if (pdJson != null) {
            if (replaceExisting) {
                for (existingWord in trManager.getPersonalWords()) {
                    trManager.removePersonalWord(existingWord)
                }
                userDb.clearWordsAndBigrams()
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
                val wordsToRestore = ArrayList<Triple<String, String, Int>>(learnedWordsArr.length())
                for (i in 0 until learnedWordsArr.length()) {
                    val item = learnedWordsArr.optJSONObject(i) ?: continue
                    val word = item.optString("word", "").trim()
                    val lang = item.optString("lang", LanguageLayout.QWERTY.name).ifBlank { LanguageLayout.QWERTY.name }
                    val freq = item.optInt("freq", 100)
                    if (word.isNotEmpty()) {
                        wordsToRestore.add(Triple(word, lang, freq))
                    }
                }
                userWordsRestored = userDb.restoreWords(wordsToRestore)
            }

            val learnedBigramsArr = pdJson.optJSONArray("learnedBigrams")
            if (learnedBigramsArr != null) {
                val bigramsToRestore = ArrayList<Triple<String, String, Int>>(learnedBigramsArr.length())
                for (i in 0 until learnedBigramsArr.length()) {
                    val item = learnedBigramsArr.optJSONObject(i) ?: continue
                    val prev = item.optString("prev", "").trim()
                    val next = item.optString("next", "").trim()
                    val freq = item.optInt("freq", 1).coerceAtLeast(1)
                    if (prev.isNotEmpty() && next.isNotEmpty()) {
                        bigramsToRestore.add(Triple(prev, next, freq))
                    }
                }
                userBigramsRestored = userDb.restoreBigrams(bigramsToRestore)
            }
        }

        // 3. Restore Pinned Clipboard entries
        var pinnedClipsRestored = 0
        val pinnedClipsArr = root.optJSONArray("pinnedClipboard")
        if (pinnedClipsArr != null) {
            ClipboardDatabase(appContext).use { clipDb ->
                if (replaceExisting) {
                    for (existing in clipDb.getPinnedClipsReadOnly()) {
                        clipDb.deleteClip(existing.id)
                    }
                }
                for (i in 0 until pinnedClipsArr.length()) {
                    val item = pinnedClipsArr.optJSONObject(i) ?: continue
                    val text = item.optString("text", "")
                    val timestamp = item.optLong("timestamp", System.currentTimeMillis())
                    val mimeType = item.optString("mimeType", "text/plain").ifBlank { "text/plain" }
                    if (text.isNotBlank()) {
                        val id = clipDb.restorePinnedClip(text, timestamp, mimeType)
                        if (id > 0) {
                            pinnedClipsRestored++
                        }
                    }
                }
            }
        }

        // 4. Restore Ignored Autocorrect words
        var ignoredWordsRestored = 0
        val ignoredArr = root.optJSONArray("ignoredAutocorrectWords")
        if (ignoredArr != null) {
            if (replaceExisting) {
                userDb.clearIgnoredWords()
            }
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
            val tmpFile = File(
                bigramsFile.parentFile,
                "$PERSONAL_BIGRAMS_FILE.tmp.${Process.myPid()}.${System.nanoTime()}"
            )
            try {
                val serialized = bigramsJson.toString(2)
                tmpFile.writeText(serialized, Charsets.UTF_8)
                if (!tmpFile.renameTo(bigramsFile)) {
                    // Fallback if renameTo fails across filesystems
                    bigramsFile.writeText(serialized, Charsets.UTF_8)
                    tmpFile.delete()
                }
            } catch (e: Exception) {
                tmpFile.delete()
                throw e
            }
            personalBigramsRestored = true
        } else if (replaceExisting && bigramsFile.exists()) {
            bigramsFile.delete()
        }

        // 6./7. Learned fixes and per-key pictures (older backups simply don't have them)
        restoreLearnedFixes(appContext, root.optJSONObject("learnedFixes"), replaceExisting)
        restoreKeyImages(appContext, root.optJSONObject("keyImages"), kbPrefs)

        kbPrefs.edit().putLong(KEY_FULL_BACKUP_RESTORED_AT, System.currentTimeMillis()).commit()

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
        } catch (e: Exception) {
            rollbackPrefs(kbPrefs, prefsSnapshot)
            throw e
        }
    }

    /** Puts `jboard_prefs` back exactly as [snapshot] (used when a later restore stage fails). */
    private fun rollbackPrefs(prefs: android.content.SharedPreferences, snapshot: Map<String, *>) {
        val editor = prefs.edit().clear()
        for ((k, v) in snapshot) {
            when (v) {
                is Boolean -> editor.putBoolean(k, v)
                is Int -> editor.putInt(k, v)
                is Long -> editor.putLong(k, v)
                is Float -> editor.putFloat(k, v)
                is String -> editor.putString(k, v)
                is Set<*> -> editor.putStringSet(k, v.filterIsInstance<String>().toSet())
            }
        }
        editor.commit()
        Log.w(TAG, "Restore failed; settings rolled back to their previous values")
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
        val raw = context.contentResolver.openInputStream(uri)?.use {
            readStreamCapped(it, MAX_IMPORT_BYTES).toString(Charsets.UTF_8)
        } ?: throw BackupValidationException("Unable to read backup file from URI")
        return importFromJson(context, raw, replaceExisting)
    }
}
