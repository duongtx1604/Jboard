package com.jboard.keyboard.clipboard

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File

class ClipboardDatabase(context: Context) : SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {
    private val appContext = context.applicationContext ?: context
    private val settings = appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)

    /** Settings › Clipboard › Delete Old Items: removes unpinned clips older than that (0 = keep). */
    fun removeExpired(now: Long = System.currentTimeMillis()) {
        val minutes = settings.getInt("clipboard_expiry_minutes", 60)
        if (minutes <= 0) return
        try {
            val db = writableDatabase
            val where = "$COLUMN_PINNED = 0 AND $COLUMN_TIMESTAMP < ?"
            val args = arrayOf((now - minutes * 60_000L).toString())
            val mediaPaths = collectMediaPaths(db, where, args)
            db.delete(TABLE_NAME, where, args)
            deleteMediaFiles(db, mediaPaths)
        } catch (_: Exception) {}
    }

    companion object {
        private const val DATABASE_NAME = "jboard_clipboard.db"
        private const val DATABASE_VERSION = 2
        private const val MEDIA_DIR_NAME = "clipboard_media"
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
        val existingId = db.query(
            TABLE_NAME,
            arrayOf(COLUMN_ID, COLUMN_PINNED),
            "$COLUMN_TEXT = ?",
            arrayOf(text),
            null, null, null
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else null
        }
        val id = if (existingId != null) {
            val values = ContentValues().apply {
                put(COLUMN_TIMESTAMP, System.currentTimeMillis())
            }
            db.update(TABLE_NAME, values, "$COLUMN_ID = ?", arrayOf(existingId.toString()))
            existingId
        } else {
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

    /** Inserts or updates a pinned clip preserving [timestamp] and [mimeType]. */
    fun restorePinnedClip(text: String, timestamp: Long, mimeType: String = "text/plain"): Long {
        if (text.isBlank()) return -1
        val effectiveMime = mimeType.ifBlank { "text/plain" }
        val db = writableDatabase
        val existingId = db.query(
            TABLE_NAME,
            arrayOf(COLUMN_ID),
            "$COLUMN_TEXT = ?",
            arrayOf(text),
            null, null, null
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else null
        }
        val values = ContentValues().apply {
            put(COLUMN_TIMESTAMP, timestamp)
            put(COLUMN_PINNED, 1)
            put(COLUMN_MIME_TYPE, effectiveMime)
        }
        return if (existingId != null) {
            db.update(TABLE_NAME, values, "$COLUMN_ID = ?", arrayOf(existingId.toString()))
            existingId
        } else {
            values.put(COLUMN_TEXT, text)
            db.insert(TABLE_NAME, null, values)
        }
    }

    private fun pruneOldClips(db: SQLiteDatabase) {
        val where = """
            $COLUMN_PINNED = 0 
            AND $COLUMN_ID NOT IN (
                SELECT $COLUMN_ID FROM $TABLE_NAME 
                WHERE $COLUMN_PINNED = 0 
                ORDER BY $COLUMN_TIMESTAMP DESC 
                LIMIT 50
            )
        """.trimIndent()
        val mediaPaths = collectMediaPaths(db, where, null)
        db.delete(TABLE_NAME, where, null)
        deleteMediaFiles(db, mediaPaths)
    }

    fun getAllClips(): List<ClipboardEntry> {
        removeExpired()
        val db = readableDatabase
        // Pinned first, then newest to oldest
        return db.query(
            TABLE_NAME,
            null,
            null,
            null,
            null,
            null,
            "$COLUMN_PINNED DESC, $COLUMN_TIMESTAMP DESC"
        ).use { readEntries(it) }
    }

    /** Returns pinned clips without running [removeExpired]. */
    fun getPinnedClipsReadOnly(): List<ClipboardEntry> {
        val db = readableDatabase
        return db.query(
            TABLE_NAME,
            null,
            "$COLUMN_PINNED = 1",
            null,
            null,
            null,
            "$COLUMN_TIMESTAMP DESC"
        ).use { readEntries(it) }
    }

    private fun readEntries(cursor: Cursor): List<ClipboardEntry> {
        val result = mutableListOf<ClipboardEntry>()
        val idCol = cursor.getColumnIndexOrThrow(COLUMN_ID)
        val textCol = cursor.getColumnIndexOrThrow(COLUMN_TEXT)
        val timeCol = cursor.getColumnIndexOrThrow(COLUMN_TIMESTAMP)
        val pinnedCol = cursor.getColumnIndexOrThrow(COLUMN_PINNED)
        val mimeCol = cursor.getColumnIndex(COLUMN_MIME_TYPE)
        val mediaCol = cursor.getColumnIndex(COLUMN_MEDIA_PATH)
        val uriCol = cursor.getColumnIndex(COLUMN_URI)

        while (cursor.moveToNext()) {
            result.add(
                ClipboardEntry(
                    id = cursor.getLong(idCol),
                    text = cursor.getString(textCol),
                    timestamp = cursor.getLong(timeCol),
                    isPinned = cursor.getInt(pinnedCol) == 1,
                    mimeType = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "text/plain" else "text/plain",
                    mediaPath = if (mediaCol >= 0) cursor.getString(mediaCol) else null,
                    uriString = if (uriCol >= 0) cursor.getString(uriCol) else null
                )
            )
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
        val args = arrayOf(id.toString())
        val mediaPaths = collectMediaPaths(db, "$COLUMN_ID = ?", args)
        db.delete(TABLE_NAME, "$COLUMN_ID = ?", args)
        deleteMediaFiles(db, mediaPaths)
    }

    fun clearAll() {
        val db = writableDatabase
        val where = "$COLUMN_PINNED = 0"
        val mediaPaths = collectMediaPaths(db, where, null)
        db.delete(TABLE_NAME, where, null)
        deleteMediaFiles(db, mediaPaths)
    }

    private fun collectMediaPaths(
        db: SQLiteDatabase,
        selection: String?,
        selectionArgs: Array<String>?
    ): List<String> {
        val paths = mutableListOf<String>()
        val where = if (selection.isNullOrBlank()) {
            "$COLUMN_MEDIA_PATH IS NOT NULL AND $COLUMN_MEDIA_PATH != ''"
        } else {
            "($selection) AND $COLUMN_MEDIA_PATH IS NOT NULL AND $COLUMN_MEDIA_PATH != ''"
        }
        db.query(
            TABLE_NAME,
            arrayOf(COLUMN_MEDIA_PATH),
            where,
            selectionArgs,
            null,
            null,
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val path = cursor.getString(0)
                if (!path.isNullOrBlank()) {
                    paths.add(path)
                }
            }
        }
        return paths
    }

    private fun deleteMediaFiles(db: SQLiteDatabase, paths: Collection<String>) {
        if (paths.isEmpty()) return
        val allowedDir = try {
            File(appContext.filesDir, MEDIA_DIR_NAME).canonicalFile
        } catch (_: Exception) {
            return
        }
        val allowedPrefix = allowedDir.path.let { if (it.endsWith(File.separator)) it else it + File.separator }
        for (rawPath in paths.toSet()) {
            if (rawPath.isBlank()) continue
            try {
                val stillReferenced = db.query(
                    TABLE_NAME,
                    arrayOf(COLUMN_ID),
                    "$COLUMN_MEDIA_PATH = ?",
                    arrayOf(rawPath),
                    null,
                    null,
                    null,
                    "1"
                ).use { it.moveToFirst() }
                if (stillReferenced) continue
                val candidate = File(rawPath).canonicalFile
                if (candidate.path.startsWith(allowedPrefix) && candidate.isFile) {
                    candidate.delete()
                }
            } catch (_: Exception) {}
        }
    }
}
