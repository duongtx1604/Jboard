package org.iosclone.keyboard.layout

/**
 * Layout Editor: ready-made letter arrangements for keyboards that use the 26 Latin
 * letters, and swapping two letters.
 */
object LayoutPresets {
    data class Preset(val name: String, val rows: List<String>?)

    private const val LATIN = "abcdefghijklmnopqrstuvwxyz"

    /** iOS (standard) first, then the popular alternatives, letters only. */
    fun forLanguage(language: LanguageLayout): List<Preset> {
        val base = KeyboardLayoutFactory.baseLetterRows(language)
        val presets = mutableListOf(Preset("Standard", null))
        if (base.joinToString("").toList().sorted().joinToString("") == LATIN && base.size == 3) {
            presets += Preset("QWERTY", listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"))
            presets += Preset("AZERTY", listOf("azertyuiop", "qsdfghjklm", "wxcvbn"))
            presets += Preset("QWERTZ", listOf("qwertzuiop", "asdfghjkl", "yxcvbnm"))
            presets += Preset("Colemak", listOf("qwfpgjluy", "arstdhneio", "zxcvbkm"))
            presets += Preset("Dvorak", listOf("pyfgcrl", "aoeuidhtns", "qjkxbmwvz"))
            presets += Preset("Workman", listOf("qdrwbjfup", "ashtgyneoi", "zxmcvkl"))
        }
        // Drop presets equal to the standard rows (QWERTY on an English keyboard).
        return presets.filter { it.rows == null || it.rows != base }
    }

    /** [rows] with letters [a] and [b] swapped (lower case). */
    fun swap(rows: List<String>, a: Char, b: Char): List<String> =
        rows.map { r -> r.map { c -> when (c) { a -> b; b -> a; else -> c } }.joinToString("") }
}
