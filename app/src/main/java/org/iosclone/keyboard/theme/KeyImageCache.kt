package org.iosclone.keyboard.theme

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import org.iosclone.keyboard.layout.KeyDefinition
import org.iosclone.keyboard.layout.KeyType
import java.io.File

/** Stable ids for per-key styles: letters by their lowercase char, other keys by role. */
object KeyIds {
    fun idFor(key: KeyDefinition): String = when (key.keyType) {
        KeyType.CHARACTER -> key.remappedFrom ?: key.label.lowercase()
        KeyType.SPACE -> "space"
        KeyType.RETURN -> "return"
        KeyType.SHIFT -> "shift"
        KeyType.DELETE -> "delete"
        KeyType.SWITCH_NUMERIC -> "123"
        KeyType.SWITCH_ALPHA -> "abc"
        KeyType.SWITCH_SYMBOL -> "#+="
        KeyType.EMOJI -> "emoji"
        KeyType.DICTATION -> "mic"
        KeyType.GLOBE -> "globe"
        else -> key.keyType.name.lowercase()
    }

    /** Human label for the editor ("Space", "Q", ...). */
    fun displayName(id: String): String = when (id) {
        "space" -> "Space"
        "return" -> "Return"
        "shift" -> "Shift"
        "delete" -> "Delete"
        "emoji" -> "Emoji"
        "123" -> "123"
        else -> id.uppercase()
    }
}

/**
 * Decodes user key images once, downsampled to the key size, and keeps them in a
 * small LRU so drawing never touches the disk. ~2 MB cap keeps memory low.
 */
object KeyImageCache {
    private val cache = object : LruCache<String, Bitmap>(2 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun get(path: String, targetW: Int, targetH: Int): Bitmap? {
        if (targetW <= 0 || targetH <= 0) return null
        val cacheKey = "$path@${targetW}x$targetH"
        cache.get(cacheKey)?.let { return it }
        val file = File(path)
        if (!file.exists()) return null
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, opts)
            var sample = 1
            while (opts.outWidth / (sample * 2) >= targetW && opts.outHeight / (sample * 2) >= targetH) sample *= 2
            val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: return null
            cache.put(cacheKey, bmp)
            bmp
        } catch (_: Throwable) {
            null
        }
    }

    fun clear() = cache.evictAll()
}
