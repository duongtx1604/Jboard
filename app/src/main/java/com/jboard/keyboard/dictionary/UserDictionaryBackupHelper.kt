package com.jboard.keyboard.dictionary

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Manages backup and automatic restoration of learned user dictionaries, bigram habits,
 * and autocorrect rules. Stores backups only in app-private storage
 * (`filesDir/jboard_backup/autocorrect_backup.json`).
 */
object UserDictionaryBackupHelper {

    private const val TAG = "UserDictBackup"
    private const val BACKUP_DIR_NAME = "jboard_backup"
    private const val LEGACY_BACKUP_DIR_NAME = "iOSKeyboard"
    private const val BACKUP_FILE_NAME = "autocorrect_backup.json"
    const val MAX_BACKUP_BYTES = 16L * 1024L * 1024L

    fun getBackupFile(context: Context): File {
        val appContext = context.applicationContext ?: context
        return File(File(appContext.filesDir, BACKUP_DIR_NAME), BACKUP_FILE_NAME)
    }

    private fun getLegacyInternalBackupFile(context: Context): File {
        val appContext = context.applicationContext ?: context
        return File(File(appContext.filesDir, LEGACY_BACKUP_DIR_NAME), BACKUP_FILE_NAME)
    }

    /** Removes the internal backup file and any legacy `filesDir/iOSKeyboard/autocorrect_backup.json`. */
    fun deleteBackup(context: Context): Boolean {
        var deleted = false
        for (file in listOf(getBackupFile(context), getLegacyInternalBackupFile(context))) {
            try {
                if (file.exists() && file.delete()) {
                    deleted = true
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to delete backup file ${file.absolutePath}: ${e.message}")
            }
        }
        return deleted
    }

    private fun readBackupTextCapped(file: File): String? {
        if (!file.exists() || !file.isFile) return null
        val length = file.length()
        if (length <= 0L) return null
        if (length > MAX_BACKUP_BYTES) {
            Log.w(TAG, "Backup file exceeds $MAX_BACKUP_BYTES bytes ($length bytes); skipping")
            return null
        }
        return file.readText()
    }

    fun backup(context: Context, userDb: UserDictionaryDb): Int {
        try {
            val root = JSONObject()
            root.put("version", 1)
            root.put("timestamp", System.currentTimeMillis())

            // 1. Export Words
            val wordsArray = JSONArray()
            val languages = listOf("QWERTY", "VIETNAMESE", "KOREAN", "SPANISH", "AZERTY", "QWERTZ")
            var totalItems = 0

            for (lang in languages) {
                val words = userDb.getAllWordsForLanguage(lang)
                for ((word, freq) in words) {
                    val obj = JSONObject().apply {
                        put("word", word)
                        put("freq", freq)
                        put("lang", lang)
                    }
                    wordsArray.put(obj)
                    totalItems++
                }
            }
            root.put("user_words", wordsArray)

            // 2. Export Bigrams
            val bigramsArray = JSONArray()
            val allBigrams = userDb.getAllBigrams()
            for ((prev, nextList) in allBigrams) {
                for ((next, freq) in nextList) {
                    val obj = JSONObject().apply {
                        put("prev", prev)
                        put("next", next)
                        put("freq", freq)
                    }
                    bigramsArray.put(obj)
                    totalItems++
                }
            }
            root.put("user_bigrams", bigramsArray)

            // 3. Export Ignored Words
            val ignoredArray = JSONArray()
            val ignoredSet = userDb.getAllIgnoredWords()
            for (ignored in ignoredSet) {
                ignoredArray.put(ignored)
                totalItems++
            }
            root.put("ignored_words", ignoredArray)

            val jsonContent = root.toString(2)

            val internalFile = getBackupFile(context)
            internalFile.parentFile?.mkdirs()
            internalFile.writeText(jsonContent)
            Log.d(TAG, "Backed up $totalItems items to private storage: ${internalFile.absolutePath}")

            return totalItems
        } catch (e: Exception) {
            Log.e(TAG, "Backup failed", e)
            return 0
        }
    }

    fun restoreIfAvailable(context: Context, userDb: UserDictionaryDb): Int {
        try {
            val content = readBackupTextCapped(getBackupFile(context)) ?: return 0
            return restoreJson(content, userDb)
        } catch (e: Exception) {
            Log.e(TAG, "Restore failed", e)
            return 0
        }
    }

    /** Learned words / habits as JSON text (same format as the backup file). */
    fun exportJson(context: Context, userDb: UserDictionaryDb): String? {
        backup(context, userDb)
        return try {
            readBackupTextCapped(getBackupFile(context))
        } catch (e: Exception) {
            Log.e(TAG, "Export failed", e)
            null
        }
    }

    /** Restores learned data from backup JSON text; returns the number of items. */
    fun restoreJson(jsonContent: String, userDb: UserDictionaryDb): Int {
        try {
            if (jsonContent.isBlank() || jsonContent.length.toLong() > MAX_BACKUP_BYTES) return 0
            val root = JSONObject(jsonContent)

            var restoredCount = 0

            // Restore user words
            val wordsArray = root.optJSONArray("user_words")
            if (wordsArray != null) {
                val words = mutableListOf<Triple<String, String, Int>>()
                for (i in 0 until wordsArray.length()) {
                    val obj = wordsArray.optJSONObject(i) ?: continue
                    val word = obj.optString("word", "")
                    val lang = obj.optString("lang", "QWERTY")
                    val freq = obj.optInt("freq", 100)
                    if (word.isNotEmpty()) {
                        words.add(Triple(word, lang, freq))
                    }
                }
                restoredCount += userDb.restoreWords(words)
            }

            // Restore bigrams
            val bigramsArray = root.optJSONArray("user_bigrams")
            if (bigramsArray != null) {
                val bigrams = mutableListOf<Triple<String, String, Int>>()
                for (i in 0 until bigramsArray.length()) {
                    val obj = bigramsArray.optJSONObject(i) ?: continue
                    val prev = obj.optString("prev", "")
                    val next = obj.optString("next", "")
                    val freq = obj.optInt("freq", 1)
                    if (prev.isNotEmpty() && next.isNotEmpty()) {
                        bigrams.add(Triple(prev, next, freq))
                    }
                }
                restoredCount += userDb.restoreBigrams(bigrams)
            }

            // Restore ignored words
            val ignoredArray = root.optJSONArray("ignored_words")
            if (ignoredArray != null) {
                for (i in 0 until ignoredArray.length()) {
                    val word = ignoredArray.optString(i, "")
                    if (word.isNotEmpty()) {
                        userDb.addIgnoredWord(word)
                        restoredCount++
                    }
                }
            }

            Log.i(TAG, "Restored $restoredCount learned items")
            return restoredCount
        } catch (e: Exception) {
            Log.e(TAG, "Restore failed", e)
            return 0
        }
    }

    fun backupAsync(context: Context, userDb: UserDictionaryDb) {
        CoroutineScope(Dispatchers.IO).launch {
            backup(context, userDb)
        }
    }
}
