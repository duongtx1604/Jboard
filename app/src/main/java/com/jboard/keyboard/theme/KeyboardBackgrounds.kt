package com.jboard.keyboard.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File

/**
 * Your own pictures behind the keys (Settings › Background Picture), one for portrait and
 * an optional one for landscape (none = the portrait one). Stored scaled down in the app.
 */
object KeyboardBackgrounds {
    private const val MAX_SIDE = 1600

    private fun dir(context: Context) = File(context.filesDir, "backgrounds")
    fun file(context: Context, landscape: Boolean) = File(dir(context), if (landscape) "landscape.jpg" else "portrait.jpg")
    fun has(context: Context, landscape: Boolean) = !hidden(context) && file(context, landscape).isFile

    private fun prefs(context: Context) = context.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)
    /** A store theme is in use: the pictures are kept, but not shown (picking one shows them again). */
    private fun hidden(context: Context) = prefs(context).getBoolean("background_hidden", false)

    @Volatile private var cache: Triple<String, Long, Bitmap>? = null

    /** The picture to draw for this orientation (landscape falls back to portrait), or null. */
    fun bitmap(context: Context, landscape: Boolean): Bitmap? {
        if (hidden(context)) return null
        val f = file(context, landscape).takeIf { it.isFile } ?: file(context, false).takeIf { it.isFile } ?: return null
        cache?.let { (path, stamp, bmp) -> if (path == f.path && stamp == f.lastModified()) return bmp }
        val bmp = try { BitmapFactory.decodeFile(f.path) } catch (_: Throwable) { null } ?: return null
        cache = Triple(f.path, f.lastModified(), bmp)
        return bmp
    }

    /** Saves the picture at [uri] (scaled to at most 1600 px). False when it isn't a picture. */
    fun save(context: Context, uri: Uri, landscape: Boolean): Boolean = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) false else {
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
            val bmp = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            }
            if (bmp == null) false else {
                val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(bmp.width, bmp.height))
                val out = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true) else bmp
                dir(context).mkdirs()
                file(context, landscape).outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                cache = null
                if (hidden(context)) prefs(context).edit().putBoolean("background_hidden", false).apply()
                true
            }
        }
    } catch (_: Throwable) { false }

    fun remove(context: Context, landscape: Boolean) { file(context, landscape).delete(); cache = null }
}
