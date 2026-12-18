package com.jboard.keyboard.dictionary

import android.content.Context
import com.jboard.keyboard.layout.LanguageLayout
import java.io.File

/**
 * Your own word lists (Settings › Word Lists › Import), one per keyboard language. Their
 * words are never "corrected", show up as completions and can be swiped. Keyboards
 * without a built-in dictionary (Hindi, Thai) use the list as their whole dictionary.
 *
 * Accepts plain lists (one word per line), "word count" / "word<TAB>count" lines and
 * Android's dictionary text format (" word=hello,f=120"). Lines starting with # are skipped.
 */
object ImportedDictionaries {
    const val MAX_WORDS = 200_000
    const val MAX_INPUT_BYTES = 50L * 1024L * 1024L

    /** Languages a list can be added to (Chinese, Japanese and Korean build words differently). */
    fun canImport(language: LanguageLayout) = language !in setOf(LanguageLayout.CHINESE_PINYIN, LanguageLayout.JAPANESE, LanguageLayout.KOREAN)

    private fun dir(context: Context) = File(context.filesDir, "imported_dicts")
    fun file(context: Context, language: LanguageLayout) = File(dir(context), language.name + ".txt")
    fun has(context: Context, language: LanguageLayout) = file(context, language).let { it.isFile && it.length() > 0 }

    /** Languages that have a list, with how many words each holds. */
    fun list(context: Context): List<Pair<LanguageLayout, Int>> = LanguageLayout.entries.filter { has(context, it) }
        .map { it to try { file(context, it).useLines { l -> l.count() } } catch (_: Exception) { 0 } }

    fun delete(context: Context, language: LanguageLayout): Boolean = file(context, language).delete()

    /** The words of a line, with a 1..255 frequency, or null to skip it. */
    fun parseLine(raw: String): Pair<String, Int>? {
        val line = raw.trim().removePrefix("﻿")
        if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) return null
        // Android dictionary text: " word=hello,f=120,flags=,originalFreq=120"
        if (line.startsWith("word=")) {
            val parts = line.split(',').associate { p -> p.substringBefore('=').trim() to p.substringAfter('=', "").trim() }
            val w = parts["word"].orEmpty()
            if (parts.containsKey("not_a_word") && parts["not_a_word"] == "true") return null
            return clean(w)?.let { it to (parts["f"]?.toIntOrNull() ?: 128).coerceIn(1, 255) }
        }
        if (line.startsWith("dictionary=") || line.startsWith("shortcut=") || line.startsWith("bigram=")) return null
        val cut = line.indexOfFirst { it == '\t' || it == ' ' || it == ',' || it == ';' }
        val word = if (cut < 0) line else line.substring(0, cut)
        val rest = if (cut < 0) "" else line.substring(cut + 1).trim()
        val count = rest.takeWhile { it.isDigit() }.toLongOrNull()
        val freq = when {
            count == null -> 128
            count <= 255 -> count.toInt().coerceAtLeast(1)
            else -> (kotlin.math.ln(count.toDouble()) * 10).toInt().coerceIn(1, 255)
        }
        return clean(word)?.let { it to freq }
    }

    private fun clean(w: String): String? {
        val t = w.trim().lowercase()
        if (t.length < 1 || t.length > 48) return null
        if (!t.any { it.isLetter() }) return null
        if (!t.all { it.isLetter() || it == '\'' || it == '’' || it == '-' || Character.getType(it) == Character.NON_SPACING_MARK.toInt() || Character.getType(it) == Character.COMBINING_SPACING_MARK.toInt() }) return null
        return t
    }

    /** Reads [lines] and saves it as [language]'s list (replacing an older one). Returns the number of words. */
    fun import(context: Context, language: LanguageLayout, lines: Sequence<String>): Int {
        val best = LinkedHashMap<String, Int>()
        var totalBytes = 0L
        for (l in lines) {
            if (totalBytes + l.length.toLong() + 1L > MAX_INPUT_BYTES) {
                throw IllegalArgumentException("Dictionary exceeds maximum size of 50 MB")
            }
            totalBytes += utf8ByteLength(l) + 1L
            if (totalBytes > MAX_INPUT_BYTES) {
                throw IllegalArgumentException("Dictionary exceeds maximum size of 50 MB")
            }
            val (w, f) = parseLine(l) ?: continue
            if (best.size >= MAX_WORDS && w !in best) continue
            best[w] = maxOf(best[w] ?: 0, f)
        }
        if (best.isEmpty()) return 0
        dir(context).mkdirs()
        val tmp = File(dir(context), language.name + ".tmp")
        tmp.bufferedWriter().use { out ->
            for ((w, f) in best.entries.sortedByDescending { it.value }) { out.write(w); out.write("\t"); out.write(countFor(f).toString()); out.write("\n") }
        }
        val dest = file(context, language)
        dest.delete()
        if (!tmp.renameTo(dest)) { tmp.copyTo(dest, overwrite = true); tmp.delete() }
        return best.size
    }

    private fun utf8ByteLength(s: String): Long {
        var bytes = 0L
        var i = 0
        while (i < s.length) {
            val c = s[i].code
            bytes += when {
                c < 0x80 -> 1L
                c < 0x800 -> 2L
                c in 0xD800..0xDBFF && i + 1 < s.length -> { i++; 4L }
                else -> 3L
            }
            i++
        }
        return bytes
    }

    /** Frequency 1..255 → a corpus-like count (a list word ranks like a fairly common word). */
    fun countFor(freq: Int): Long = 20_000L + freq.coerceIn(1, 255) * 1_500L

    /** The list as "word<TAB>count" lines for the lexicon, or null. */
    fun stream(context: Context, language: LanguageLayout): java.io.InputStream? =
        file(context, language).takeIf { it.isFile && it.length() > 0 }?.inputStream()

    /** word → count, for merging into a built-in dictionary. */
    fun words(context: Context, language: LanguageLayout): Map<String, Long> {
        val f = file(context, language)
        if (!f.isFile) return emptyMap()
        val out = HashMap<String, Long>()
        try {
            f.useLines { lines -> for (l in lines) { val t = l.indexOf('\t'); if (t > 0) out[l.substring(0, t)] = l.substring(t + 1).toLongOrNull() ?: countFor(128) } }
        } catch (_: Exception) {}
        return out
    }
}
