package com.jboard.keyboard.dictionary

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log

/**
 * SQLite Persistent Storage for user vocabulary, bigrams, and autocorrect habits.
 * Stored locally in app database directory so app updates never erase learned habits.
 * Automatically backs up and restores from app-private storage.
 */
class UserDictionaryDb(private val appContext: Context) :
    SQLiteOpenHelper(appContext.applicationContext, DATABASE_NAME, null, DATABASE_VERSION) {

    /**
     * Bumped on every write. Lets callers (e.g. the IME's Rust-core shortcut/personal-word sync)
     * skip re-reading the whole dictionary when nothing changed since their last read.
     */
    val generation = java.util.concurrent.atomic.AtomicLong(0L)


    companion object {
        private const val TAG = "UserDictionaryDb"
        private const val DATABASE_NAME = "ios_user_dict.db"
        private const val DATABASE_VERSION = 2

        private const val TABLE_WORDS = "user_words"
        private const val COLUMN_WORD = "word"
        private const val COLUMN_FREQUENCY = "frequency"
        private const val COLUMN_LANGUAGE = "language"
        private const val COLUMN_LAST_USED = "last_used"

        private const val TABLE_BIGRAMS = "user_bigrams"
        private const val COLUMN_PREV_WORD = "prev_word"
        private const val COLUMN_NEXT_WORD = "next_word"
        private const val COLUMN_BIGRAM_FREQ = "frequency"

        private const val TABLE_IGNORED = "user_ignored_words"
        private const val COLUMN_IGNORED_WORD = "word"
        private const val COLUMN_TIMESTAMP = "timestamp"

        @Volatile
        private var instance: UserDictionaryDb? = null

        fun getInstance(context: Context): UserDictionaryDb {
            val app = context.applicationContext
            // Keyed to the app context: one database per process (and a fresh one per test app).
            return instance?.takeIf { it.appContext === app } ?: synchronized(this) {
                instance?.takeIf { it.appContext === app } ?: UserDictionaryDb(app).also {
                    instance = it
                    try {
                        UserDictionaryBackupHelper.restoreIfAvailable(context.applicationContext, it)
                    } catch (_: Exception) {}
                }
            }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        createTables(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        createTables(db)
    }

    private fun createTables(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS $TABLE_WORDS (
                $COLUMN_WORD TEXT PRIMARY KEY,
                $COLUMN_FREQUENCY INTEGER,
                $COLUMN_LANGUAGE TEXT,
                $COLUMN_LAST_USED INTEGER
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS $TABLE_BIGRAMS (
                $COLUMN_PREV_WORD TEXT,
                $COLUMN_NEXT_WORD TEXT,
                $COLUMN_BIGRAM_FREQ INTEGER,
                PRIMARY KEY ($COLUMN_PREV_WORD, $COLUMN_NEXT_WORD)
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS $TABLE_IGNORED (
                $COLUMN_IGNORED_WORD TEXT PRIMARY KEY,
                $COLUMN_TIMESTAMP INTEGER
            )
        """.trimIndent())
    }

    // --- User Words ---

    @Synchronized
    fun insertOrIncrementWord(word: String, language: String) {
        generation.incrementAndGet()
        val lower = word.trim().lowercase()
        if (lower.isEmpty()) return

        try {
            val db = writableDatabase
            db.beginTransaction()
            try {
                val currentFreq = db.query(
                    TABLE_WORDS,
                    arrayOf(COLUMN_FREQUENCY),
                    "$COLUMN_WORD = ? AND $COLUMN_LANGUAGE = ?",
                    arrayOf(lower, language),
                    null, null, null
                ).use { cursor ->
                    if (cursor.moveToFirst()) cursor.getInt(0) else null
                }

                val now = System.currentTimeMillis()
                if (currentFreq != null) {
                    val values = ContentValues().apply {
                        put(COLUMN_FREQUENCY, currentFreq + 1)
                        put(COLUMN_LAST_USED, now)
                    }
                    db.update(
                        TABLE_WORDS,
                        values,
                        "$COLUMN_WORD = ? AND $COLUMN_LANGUAGE = ?",
                        arrayOf(lower, language)
                    )
                } else {
                    val values = ContentValues().apply {
                        put(COLUMN_WORD, lower)
                        put(COLUMN_FREQUENCY, 100)
                        put(COLUMN_LANGUAGE, language)
                        put(COLUMN_LAST_USED, now)
                    }
                    db.insertWithOnConflict(TABLE_WORDS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (e: Exception) {
            Log.e(TAG, "insertOrIncrementWord error: ${e.message}")
        }
    }

    @Synchronized
    fun getAllWordsForLanguage(language: String): List<Pair<String, Int>> {
        val result = mutableListOf<Pair<String, Int>>()
        try {
            val db = readableDatabase
            val cursor = db.query(
                TABLE_WORDS,
                arrayOf(COLUMN_WORD, COLUMN_FREQUENCY),
                "$COLUMN_LANGUAGE = ?",
                arrayOf(language),
                null, null, "$COLUMN_FREQUENCY DESC"
            )
            cursor.use {
                while (it.moveToNext()) {
                    val word = it.getString(0)
                    val freq = it.getInt(1)
                    result.add(Pair(word, freq))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "getAllWordsForLanguage error: ${e.message}")
        }
        return result
    }

    // --- Bigram Habit Learning ---

    @Synchronized
    fun learnBigram(prevWord: String, nextWord: String) {
        generation.incrementAndGet()
        val p = prevWord.trim().lowercase()
        val n = nextWord.trim().lowercase()
        if (p.isEmpty() || n.isEmpty()) return

        try {
            val db = writableDatabase
            db.beginTransaction()
            try {
                val freq = db.query(
                    TABLE_BIGRAMS,
                    arrayOf(COLUMN_BIGRAM_FREQ),
                    "$COLUMN_PREV_WORD = ? AND $COLUMN_NEXT_WORD = ?",
                    arrayOf(p, n),
                    null, null, null
                ).use { cursor ->
                    if (cursor.moveToFirst()) cursor.getInt(0) else null
                }

                if (freq != null) {
                    val values = ContentValues().apply {
                        put(COLUMN_BIGRAM_FREQ, freq + 1)
                    }
                    db.update(
                        TABLE_BIGRAMS,
                        values,
                        "$COLUMN_PREV_WORD = ? AND $COLUMN_NEXT_WORD = ?",
                        arrayOf(p, n)
                    )
                } else {
                    val values = ContentValues().apply {
                        put(COLUMN_PREV_WORD, p)
                        put(COLUMN_NEXT_WORD, n)
                        put(COLUMN_BIGRAM_FREQ, 1)
                    }
                    db.insertWithOnConflict(TABLE_BIGRAMS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (e: Exception) {
            Log.e(TAG, "learnBigram error: ${e.message}")
        }
    }

    @Synchronized
    fun getAllBigrams(): Map<String, List<Pair<String, Int>>> {
        val result = mutableMapOf<String, MutableList<Pair<String, Int>>>()
        try {
            val db = readableDatabase
            val cursor = db.query(
                TABLE_BIGRAMS,
                arrayOf(COLUMN_PREV_WORD, COLUMN_NEXT_WORD, COLUMN_BIGRAM_FREQ),
                null, null, null, null, "$COLUMN_BIGRAM_FREQ DESC"
            )
            cursor.use {
                while (it.moveToNext()) {
                    val prev = it.getString(0)
                    val next = it.getString(1)
                    val freq = it.getInt(2)
                    result.getOrPut(prev) { mutableListOf() }.add(Pair(next, freq))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "getAllBigrams error: ${e.message}")
        }
        return result
    }

    // --- Ignored Words (Never Autocorrect) ---

    @Synchronized
    fun addIgnoredWord(word: String) {
        generation.incrementAndGet()
        val lower = word.trim().lowercase()
        if (lower.isEmpty()) return

        try {
            val db = writableDatabase
            val values = ContentValues().apply {
                put(COLUMN_IGNORED_WORD, lower)
                put(COLUMN_TIMESTAMP, System.currentTimeMillis())
            }
            db.insertWithOnConflict(TABLE_IGNORED, null, values, SQLiteDatabase.CONFLICT_REPLACE)
        } catch (e: Exception) {
            Log.e(TAG, "addIgnoredWord error: ${e.message}")
        }
    }

    @Synchronized
    fun removeIgnoredWord(word: String) {
        generation.incrementAndGet()
        val lower = word.trim().lowercase()
        if (lower.isEmpty()) return

        try {
            val db = writableDatabase
            db.delete(TABLE_IGNORED, "$COLUMN_IGNORED_WORD = ?", arrayOf(lower))
        } catch (e: Exception) {
            Log.e(TAG, "removeIgnoredWord error: ${e.message}")
        }
    }

    @Synchronized
    fun getAllIgnoredWords(): Set<String> {
        val set = mutableSetOf<String>()
        try {
            val db = readableDatabase
            val cursor = db.query(
                TABLE_IGNORED,
                arrayOf(COLUMN_IGNORED_WORD),
                null, null, null, null, null
            )
            cursor.use {
                while (it.moveToNext()) {
                    set.add(it.getString(0))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "getAllIgnoredWords error: ${e.message}")
        }
        return set
    }

    /** Batch-restores (word, language, frequency) rows in a single transaction, preserving exact frequency. */
    @Synchronized
    fun restoreWords(words: List<Triple<String, String, Int>>): Int {
        generation.incrementAndGet()
        if (words.isEmpty()) return 0
        var count = 0
        try {
            val db = writableDatabase
            val now = System.currentTimeMillis()
            val values = ContentValues(4)
            db.beginTransaction()
            try {
                for ((rawWord, rawLang, freq) in words) {
                    val lower = rawWord.trim().lowercase()
                    val lang = rawLang.trim()
                    if (lower.isEmpty() || lang.isEmpty()) continue
                    values.clear()
                    values.put(COLUMN_WORD, lower)
                    values.put(COLUMN_LANGUAGE, lang)
                    values.put(COLUMN_FREQUENCY, freq)
                    values.put(COLUMN_LAST_USED, now)
                    db.insertWithOnConflict(TABLE_WORDS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
                    count++
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (e: Exception) {
            Log.e(TAG, "restoreWords error: ${e.message}")
            return 0
        }
        return count
    }

    /** Batch-restores (prevWord, nextWord, frequency) bigram rows in a single transaction. */
    @Synchronized
    fun restoreBigrams(bigrams: List<Triple<String, String, Int>>): Int {
        generation.incrementAndGet()
        if (bigrams.isEmpty()) return 0
        var count = 0
        try {
            val db = writableDatabase
            val values = ContentValues(3)
            db.beginTransaction()
            try {
                for ((rawPrev, rawNext, freq) in bigrams) {
                    val p = rawPrev.trim().lowercase()
                    val n = rawNext.trim().lowercase()
                    if (p.isEmpty() || n.isEmpty()) continue
                    values.clear()
                    values.put(COLUMN_PREV_WORD, p)
                    values.put(COLUMN_NEXT_WORD, n)
                    values.put(COLUMN_BIGRAM_FREQ, freq)
                    db.insertWithOnConflict(TABLE_BIGRAMS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
                    count++
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (e: Exception) {
            Log.e(TAG, "restoreBigrams error: ${e.message}")
            return 0
        }
        return count
    }

    /** Deletes a learned word for [language] and any bigrams referencing it. */
    @Synchronized
    fun deleteWord(word: String, language: String) {
        generation.incrementAndGet()
        val norm = word.trim().lowercase()
        if (norm.isEmpty()) return
        try {
            val db = writableDatabase
            db.beginTransaction()
            try {
                db.delete(TABLE_WORDS, "$COLUMN_WORD = ? AND $COLUMN_LANGUAGE = ?", arrayOf(norm, language))
                db.delete(TABLE_BIGRAMS, "$COLUMN_PREV_WORD = ? OR $COLUMN_NEXT_WORD = ?", arrayOf(norm, norm))
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (e: Exception) {
            Log.e(TAG, "deleteWord error: ${e.message}")
        }
    }

    /** Deletes all learned words and bigrams while keeping ignored autocorrect words intact. */
    @Synchronized
    fun clearWordsAndBigrams() {
        generation.incrementAndGet()
        try {
            val db = writableDatabase
            db.beginTransaction()
            try {
                db.delete(TABLE_WORDS, null, null)
                db.delete(TABLE_BIGRAMS, null, null)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (e: Exception) {
            Log.e(TAG, "clearWordsAndBigrams error: ${e.message}")
        }
    }

    /** Deletes all ignored autocorrect words while keeping learned words and bigrams intact. */
    @Synchronized
    fun clearIgnoredWords() {
        generation.incrementAndGet()
        try {
            writableDatabase.delete(TABLE_IGNORED, null, null)
        } catch (e: Exception) {
            Log.e(TAG, "clearIgnoredWords error: ${e.message}")
        }
    }

    /** Forgets everything learned: words, phrases and corrections the user undid. */
    @Synchronized
    fun clearAll() {
        generation.incrementAndGet()
        try {
            val db = writableDatabase
            db.beginTransaction()
            try {
                db.delete(TABLE_WORDS, null, null)
                db.delete(TABLE_BIGRAMS, null, null)
                db.delete(TABLE_IGNORED, null, null)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (e: Exception) {
            Log.e(TAG, "clearAll error: ${e.message}")
        }
    }

    /** How many words the user has taught the keyboard (all languages). */
    @Synchronized
    fun learnedWordCount(): Int = try {
        android.database.DatabaseUtils.queryNumEntries(readableDatabase, TABLE_WORDS).toInt()
    } catch (_: Exception) { 0 }
}
