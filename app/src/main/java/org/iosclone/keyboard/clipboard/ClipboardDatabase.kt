package org.iosclone.keyboard.clipboard

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class ClipboardDatabase(context: Context) : SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {
    private val settings = context.applicationContext.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE)

    /** Settings › Clipboard › Delete Old Items: removes unpinned clips older than that (0 = keep). */
    fun removeExpired(now: Long = System.currentTimeMillis()) {
        val minutes = settings.getInt("clipboard_expiry_minutes", 60)
        if (minutes <= 0) return
        try {
            writableDatabase.delete(TABLE_NAME, "$COLUMN_PINNED = 0 AND $COLUMN_TIMESTAMP < ?", arrayOf((now - minutes * 60_000L).toString()))
        } catch (_: Exception) {}
    }

    companion object {
        private const val DATABASE_NAME = "ios_clipboard.db"
        private const val DATABASE_VERSION = 2
        private const val TABLE_NAME = "clips"
        private const val COLUMN_ID = "id"
        private const val COLUMN_TEXT = "text"
        private const val COLUMN_TIMESTAMP = "timestamp"
        private const val COLUMN_PINNED = "is_pinned"
        private const val COLUMN_MIME_TYPE = "mime_type"
        private const val COLUMN_MEDIA_PATH = "media_path"
        private const val COLUMN_URI = "uri_string"
    }

    override fun onCreate(db: SQLiteDatabase) {
        val sql = """
            CREATE TABLE $TABLE_NAME (
                $COLUMN_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COLUMN_TEXT TEXT NOT NULL,
                $COLUMN_TIMESTAMP INTEGER,
                $COLUMN_PINNED INTEGER DEFAULT 0,
                $COLUMN_MIME_TYPE TEXT DEFAULT 'text/plain',
                $COLUMN_MEDIA_PATH TEXT,
                $COLUMN_URI TEXT
            )
        """.trimIndent()
        db.execSQL(sql)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            try { db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COLUMN_MIME_TYPE TEXT DEFAULT 'text/plain'") } catch (_: Exception) {}
            try { db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COLUMN_MEDIA_PATH TEXT") } catch (_: Exception) {}
            try { db.execSQL("ALTER TABLE $TABLE_NAME ADD COLUMN $COLUMN_URI TEXT") } catch (_: Exception) {}
        }
    }

    fun addMediaClip(label: String, mimeType: String, mediaPath: String?, uriString: String?): Long {
        if (label.isBlank() && mediaPath.isNullOrBlank() && uriString.isNullOrBlank()) return -1
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COLUMN_TEXT, label.ifBlank { mimeType })
            put(COLUMN_TIMESTAMP, System.currentTimeMillis())
            put(COLUMN_PINNED, 0)
            put(COLUMN_MIME_TYPE, mimeType)
            put(COLUMN_MEDIA_PATH, mediaPath)
            put(COLUMN_URI, uriString)
        }
        val id = db.insert(TABLE_NAME, null, values)
        pruneOldClips(db)
        return id
    }

    fun addClip(text: String): Long {
        if (text.isBlank()) return -1
        val db = writableDatabase

        // If identical text exists, update timestamp and move to top
        val cursor = db.query(TABLE_NAME, arrayOf(COLUMN_ID, COLUMN_PINNED), "$COLUMN_TEXT = ?", arrayOf(text), null, null, null)
        val id = if (cursor.moveToFirst()) {
            val existingId = cursor.getLong(0)
            cursor.close()
            val values = ContentValues().apply {
                put(COLUMN_TIMESTAMP, System.currentTimeMillis())
            }
            db.update(TABLE_NAME, values, "$COLUMN_ID = ?", arrayOf(existingId.toString()))
            existingId
        } else {
            cursor.close()
            val values = ContentValues().apply {
                put(COLUMN_TEXT, text)
                put(COLUMN_TIMESTAMP, System.currentTimeMillis())
                put(COLUMN_PINNED, 0)
            }
            db.insert(TABLE_NAME, null, values)
        }

        // Keep maximum 50 non-pinned items
        pruneOldClips(db)
        return id
    }

    private fun pruneOldClips(db: SQLiteDatabase) {
        db.execSQL("""
            DELETE FROM $TABLE_NAME 
            WHERE $COLUMN_PINNED = 0 
            AND $COLUMN_ID NOT IN (
                SELECT $COLUMN_ID FROM $TABLE_NAME 
                WHERE $COLUMN_PINNED = 0 
                ORDER BY $COLUMN_TIMESTAMP DESC 
                LIMIT 50
            )
        """.trimIndent())
    }

    fun getAllClips(): List<ClipboardEntry> {
        val result = mutableListOf<ClipboardEntry>()
        removeExpired()
        val db = readableDatabase
        // Pinned first, then newest to oldest
        val cursor = db.query(
            TABLE_NAME,
            null,
            null,
            null,
            null,
            null,
            "$COLUMN_PINNED DESC, $COLUMN_TIMESTAMP DESC"
        )
        cursor.use {
            val idCol = it.getColumnIndexOrThrow(COLUMN_ID)
            val textCol = it.getColumnIndexOrThrow(COLUMN_TEXT)
            val timeCol = it.getColumnIndexOrThrow(COLUMN_TIMESTAMP)
            val pinnedCol = it.getColumnIndexOrThrow(COLUMN_PINNED)
            val mimeCol = it.getColumnIndex(COLUMN_MIME_TYPE)
            val mediaCol = it.getColumnIndex(COLUMN_MEDIA_PATH)
            val uriCol = it.getColumnIndex(COLUMN_URI)

            while (it.moveToNext()) {
                result.add(
                    ClipboardEntry(
                        id = it.getLong(idCol),
                        text = it.getString(textCol),
                        timestamp = it.getLong(timeCol),
                        isPinned = it.getInt(pinnedCol) == 1,
                        mimeType = if (mimeCol >= 0) it.getString(mimeCol) ?: "text/plain" else "text/plain",
                        mediaPath = if (mediaCol >= 0) it.getString(mediaCol) else null,
                        uriString = if (uriCol >= 0) it.getString(uriCol) else null
                    )
                )
            }
        }
        return result
    }

    fun setPinned(id: Long, isPinned: Boolean) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COLUMN_PINNED, if (isPinned) 1 else 0)
        }
        db.update(TABLE_NAME, values, "$COLUMN_ID = ?", arrayOf(id.toString()))
    }

    fun updateClipText(id: Long, newText: String): Boolean {
        val trimmed = newText.trim()
        if (trimmed.isEmpty()) return false
        val db = writableDatabase
        val values = ContentValues().apply {
            put(COLUMN_TEXT, trimmed)
            put(COLUMN_TIMESTAMP, System.currentTimeMillis())
        }
        return db.update(TABLE_NAME, values, "$COLUMN_ID = ?", arrayOf(id.toString())) > 0
    }

    fun deleteClip(id: Long) {
        val db = writableDatabase
        db.delete(TABLE_NAME, "$COLUMN_ID = ?", arrayOf(id.toString()))
    }

    fun clearAll() {
        val db = writableDatabase
        db.delete(TABLE_NAME, "$COLUMN_PINNED = 0", null)
    }
}
