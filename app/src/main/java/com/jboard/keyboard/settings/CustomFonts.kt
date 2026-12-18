package com.jboard.keyboard.settings

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import java.io.File

/**
 * Your own key fonts (1.6.0): .ttf / .otf files imported in Settings › Key Font, kept in
 * the app's private storage. A file is only kept when it really is a font Android can
 * draw and it has the letters the keys need. Choice values look like "custom:<file>".
 */
object CustomFonts {
    const val PREFIX = "custom:"
    const val MAX_BYTES = 10L * 1024 * 1024
    /** Fonts up to this size travel inside share links. */
    const val MAX_SHARE_BYTES = 300 * 1024

    enum class Problem { NOT_A_FONT, TOO_BIG, NO_LETTERS, UNREADABLE }

    data class Font(val id: String, val name: String, val file: File)

    sealed class Result {
        data class Ok(val font: Font) : Result()
        data class Failed(val problem: Problem) : Result()
    }

    fun dir(context: Context) = File(context.filesDir, "key_fonts")

    fun list(context: Context): List<Font> =
        dir(context).listFiles()?.filter { it.isFile && (it.name.endsWith(".ttf", true) || it.name.endsWith(".otf", true)) }
            ?.sortedBy { it.lastModified() }
            ?.map { Font(PREFIX + it.name, displayName(it), it) } ?: emptyList()

    fun fileFor(context: Context, choice: String): File? =
        if (!choice.startsWith(PREFIX)) null else File(dir(context), File(choice.removePrefix(PREFIX)).name).takeIf { it.isFile }

    /** Copies a picked file in after checking it; the original is never changed. */
    fun import(context: Context, uri: Uri): Result = try {
        // Size up front when the provider knows it; the read below is capped either way.
        val size = try { context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L } catch (_: Exception) { -1L }
        if (size > MAX_BYTES) Result.Failed(Problem.TOO_BIG)
        else {
            val bytes = try {
                context.contentResolver.openInputStream(uri)?.use { it.readBytesCapped(MAX_BYTES) }
            } catch (_: TooBigException) {
                return Result.Failed(Problem.TOO_BIG)
            }
            if (bytes == null) Result.Failed(Problem.UNREADABLE) else importBytes(context, bytes, nameFromUri(context, uri))
        }
    } catch (_: Exception) { Result.Failed(Problem.UNREADABLE) }

    fun importBytes(context: Context, bytes: ByteArray, suggestedName: String?): Result {
        if (bytes.size > MAX_BYTES) return Result.Failed(Problem.TOO_BIG)
        val ext = when (magic(bytes)) { "ttf" -> ".ttf"; "otf" -> ".otf"; else -> return Result.Failed(Problem.NOT_A_FONT) }
        if (!structureOk(bytes)) return Result.Failed(Problem.NOT_A_FONT)
        val base = (suggestedName ?: "Font").substringBeforeLast('.').map { if (it.isLetterOrDigit() || it == '-' || it == ' ') it else '_' }
            .joinToString("").trim().ifEmpty { "Font" }.take(40)
        val d = dir(context).apply { mkdirs() }
        // Same file again: reuse it instead of keeping copies.
        d.listFiles()?.firstOrNull { it.length() == bytes.size.toLong() && it.readBytes().contentEquals(bytes) }?.let { f ->
            return Result.Ok(Font(PREFIX + f.name, displayName(f), f))
        }
        var f = File(d, base + ext); var n = 2
        while (f.exists()) { f = File(d, "$base $n$ext"); n++ }
        val tmp = File(d, f.name + ".part")
        tmp.writeBytes(bytes)
        val problem = check(tmp)
        if (problem != null) { tmp.delete(); return Result.Failed(problem) }
        tmp.renameTo(f)
        return Result.Ok(Font(PREFIX + f.name, displayName(f), f))
    }

    fun delete(context: Context, font: Font) { font.file.delete() }

    /** null when Android can draw it and it has the letters keys show. */
    private fun check(f: File): Problem? {
        val tf = load(f) ?: return Problem.NOT_A_FONT
        val bytes = f.readBytes()
        val letters = "aemAZ"
        // The font's own character map decides (hasGlyph can answer yes for a fallback font).
        val mapped = mappedChars(bytes, letters)
        if (mapped != null) return if (mapped) null else Problem.NO_LETTERS
        val p = Paint().apply { typeface = tf }
        return if (letters.all { p.hasGlyph(it.toString()) }) null else Problem.NO_LETTERS
    }

    /** Whether the font's cmap (format 4 or 12) maps every char in [chars]; null if unreadable. */
    fun mappedChars(b: ByteArray, chars: String): Boolean? = try {
        fun u16(o: Int) = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)
        fun u32(o: Int) = (u16(o).toLong() shl 16) or u16(o + 2).toLong()
        var cmap = -1
        for (i in 0 until u16(4)) { val r = 12 + i * 16; if (String(b, r, 4, Charsets.ISO_8859_1) == "cmap") cmap = u32(r + 8).toInt() }
        if (cmap < 0) null else {
            var best = -1; var bestFormat = 0
            for (i in 0 until u16(cmap + 2)) {
                val r = cmap + 4 + i * 8
                val off = cmap + u32(r + 4).toInt()
                val fmt = u16(off)
                if ((fmt == 12 && bestFormat != 12) || (fmt == 4 && bestFormat == 0)) { best = off; bestFormat = fmt }
            }
            when (bestFormat) {
                4 -> {
                    val segX2 = u16(best + 6)
                    val ends = best + 14; val starts = ends + segX2 + 2; val deltas = starts + segX2; val ranges = deltas + segX2
                    chars.all { ch ->
                        val c = ch.code
                        (0 until segX2 / 2).any { i ->
                            val end = u16(ends + i * 2); val start = u16(starts + i * 2)
                            if (c < start || c > end) false else {
                                val ro = u16(ranges + i * 2)
                                val g = if (ro == 0) (c + u16(deltas + i * 2)) and 0xFFFF
                                    else u16(ranges + i * 2 + ro + (c - start) * 2).let { if (it == 0) 0 else (it + u16(deltas + i * 2)) and 0xFFFF }
                                g != 0
                            }
                        }
                    }
                }
                12 -> {
                    val groups = u32(best + 12).toInt()
                    chars.all { ch -> (0 until groups).any { i -> val g = best + 16 + i * 12; ch.code.toLong() in u32(g)..u32(g + 4) } }
                }
                else -> null
            }
        }
    } catch (_: Exception) { null }

    fun load(f: File): Typeface? = try {
        if (android.os.Build.VERSION.SDK_INT >= 26) Typeface.Builder(f).build()
        else Typeface.createFromFile(f).takeIf { it != Typeface.DEFAULT }
    } catch (_: Exception) { null }

    /** "ttf" / "otf" from the file's first bytes (TrueType, OpenType CFF), else null. */
    fun magic(b: ByteArray): String? {
        if (b.size < 12) return null
        val tag = String(b, 0, 4, Charsets.ISO_8859_1)
        return when {
            b[0] == 0.toByte() && b[1] == 1.toByte() && b[2] == 0.toByte() && b[3] == 0.toByte() -> "ttf"
            tag == "true" -> "ttf"
            tag == "OTTO" -> "otf"
            else -> null
        }
    }

    /** The table directory makes sense and the font has a character map and glyphs. */
    fun structureOk(b: ByteArray): Boolean = try {
        fun u16(o: Int) = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)
        fun u32(o: Int) = (u16(o).toLong() shl 16) or u16(o + 2).toLong()
        val n = u16(4)
        if (n == 0 || n > 200 || 12 + n * 16 > b.size) false
        else {
            val tags = HashSet<String>()
            var ok = true
            for (i in 0 until n) {
                val r = 12 + i * 16
                val off = u32(r + 8); val len = u32(r + 12)
                if (off + len > b.size || len == 0L) { ok = false; break }
                tags += String(b, r, 4, Charsets.ISO_8859_1)
            }
            ok && "cmap" in tags && ("glyf" in tags || "CFF " in tags || "CFF2" in tags)
        }
    } catch (_: Exception) { false }

    /** The font's own name (from its name table), else the file name. */
    fun displayName(f: File): String = try { fontName(f.readBytes()) } catch (_: Exception) { null }
        ?: f.name.substringBeforeLast('.')

    /** Reads name ID 4 (full name) or 1 (family) from the 'name' table. */
    fun fontName(b: ByteArray): String? {
        fun u16(o: Int) = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)
        fun u32(o: Int) = (u16(o).toLong() shl 16) or u16(o + 2).toLong()
        val tables = u16(4)
        var nameOff = -1
        for (i in 0 until tables) {
            val rec = 12 + i * 16
            if (rec + 16 > b.size) return null
            if (String(b, rec, 4, Charsets.ISO_8859_1) == "name") nameOff = u32(rec + 8).toInt()
        }
        if (nameOff < 0 || nameOff + 6 > b.size) return null
        val count = u16(nameOff + 2); val strings = nameOff + u16(nameOff + 4)
        var best: String? = null
        for (want in listOf(4, 1)) {
            for (i in 0 until count) {
                val r = nameOff + 6 + i * 12
                if (r + 12 > b.size) break
                val platform = u16(r); val id = u16(r + 6); val len = u16(r + 8); val off = strings + u16(r + 10)
                if (id != want || off + len > b.size || len == 0) continue
                val s = if (platform == 3 || platform == 0) String(b, off, len, Charsets.UTF_16BE) else String(b, off, len, Charsets.ISO_8859_1)
                if (s.isNotBlank()) { best = s.trim(); break }
            }
            if (best != null) break
        }
        return best?.take(40)
    }

    private fun nameFromUri(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment
    } catch (_: Exception) { uri.lastPathSegment }

    private class TooBigException : Exception()

    private fun java.io.InputStream.readBytesCapped(limit: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(64 * 1024); var total = 0L
        while (true) {
            val n = read(buf)
            if (n < 0) break
            total += n
            if (total > limit) throw TooBigException()
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
