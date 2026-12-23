package com.jboard.keyboard.theme

import android.content.Context
import android.graphics.Typeface

/**
 * The shape of a keyboard: key sizes, gaps, corners, icons, label sizes, symbol pages and the
 * tool row above the keys. A theme is one model plus its light and dark colours, so new themes
 * can reuse a model. No model (null) is Jboard's own keyboard.
 *
 * All sizes are dp, measured on a 384 dp wide phone at 100% keyboard height.
 */
data class KeyboardModel(
    val id: String,
    val sideMarginDp: Float,
    val keyGapDp: Float,
    val topPadDp: Float,
    val numberRowDp: Float,
    val rowDp: Float,
    val bottomRowDp: Float,
    val rowGapDp: Float,
    val bottomPadDp: Float,
    val stripDp: Float,
    val radiusDp: Float,
    /** 123 / ABC and Return are full pills. */
    val pillEnds: Boolean,
    /** Width of ⇧ and ⌫, of the 123 key and of Return, in key steps (key + gap). */
    val shiftUnits: Float,
    val switchUnits: Float,
    val returnUnits: Float,
    /** Soft shadow under the keys (otherwise flat). */
    val softShadow: Boolean,
    val letterDp: Float,
    val letterLiftDp: Float,
    val capitalDp: Float,
    val capitalLiftDp: Float,
    val digitDp: Float,
    /** Size of symbols, and how far symbols, digits and 123 sit above the centre. */
    val symbolDp: Float,
    val symbolLiftDp: Float,
    val switchDp: Float,
    val switchLiftDp: Float,
    val spaceDp: Float,
    val commaDp: Float,
    val stripTextDp: Float,
    /** Bundled fonts (regular, medium), or null for the system font. */
    val fonts: Pair<String, String>?,
    /** Icon drawables are named `ic_<prefix>_<what>`. */
    val iconPrefix: String,
    val numericLabel: String,
    /** The page keys on the two symbol pages. */
    val page1Label: String,
    val page2Label: String,
    /** Symbol rows of both pages with the number row on; ¤ is the local currency, ¢ on its own row stays a cent sign. */
    val page1: List<String>,
    val page2: List<String>,
    /** What the comma and period keys type on the second page, or null for the same. */
    val page2Ends: Pair<String, String>?,
    /** Comma first, then globe (else globe, comma); comma and period take the function-key colour. */
    val commaFirst: Boolean,
    /** Holding the comma key opens the emoji panel, and it shows a small face. */
    val commaEmoji: Boolean,
    /** A 1234 key replaces the globe on symbol pages (opens the numpad). */
    val numpadKey: Boolean,
    /** The label fades while a key is held, instead of the key changing colour. */
    val dimPressedLabel: Boolean,
    val popup: Popup,
    /** Tool row, left to right: action to centre position (fraction of the width). */
    val tools: List<Pair<String, Float>>,
    /** Disc diameter behind tools; [discOnlyLast] puts it on the last one only, else on all but the last. */
    val discDp: Float,
    val discOnlyLast: Boolean,
    /** Where the three words go (fractions of the width), and lines between them. */
    val wordsFrom: Float,
    val wordsTo: Float,
    val wordDividers: Boolean
) {
    data class Popup(val round: Boolean, val widthDp: Float, val heightDp: Float, val radiusDp: Float, val gapDp: Float, val textDp: Float, val dropDp: Float = 0f)

    /** Height of [rowCount] rows with their gaps and padding. */
    fun keysHeightDp(rowCount: Int): Float {
        val numbers = if (rowCount >= 5) numberRowDp + rowGapDp else 0f
        val middle = (if (rowCount >= 5) rowCount - 2 else rowCount - 1).coerceAtLeast(0)
        return topPadDp + numbers + middle * (rowDp + rowGapDp) + bottomRowDp + bottomPadDp
    }

    fun rowHeightDp(index: Int, rowCount: Int): Float = when {
        index == rowCount - 1 -> bottomRowDp
        index == 0 && rowCount >= 5 -> numberRowDp
        else -> rowDp
    }

    /**
     * Symbol rows for the keyboard's height: a page with a digit row and three more rows loses one
     * when the number row is off, and the second page takes over its signs.
     */
    fun symbolRows(first: Boolean, numberRow: Boolean): List<String> {
        val full = if (first) page1 else page2
        if (numberRow || full.size <= 3) return full
        return if (first) listOf(page1[0], page1[2], page1[3]) else listOf(page1[1], page2[1], page2[3])
    }

    fun icon(what: String): String = "ic_${iconPrefix}_$what"

    companion object {
        const val TOOL_TRANSLATE = "translate"

        /** Square keys with a soft shadow and thin icons. */
        val CLASSIC = KeyboardModel(
            id = "classic",
            sideMarginDp = 7.82f, keyGapDp = 4.98f, topPadDp = 8.18f,
            numberRowDp = 34.1f, rowDp = 41.5f, bottomRowDp = 41.5f, rowGapDp = 11.73f, bottomPadDp = 11.4f,
            stripDp = 43.73f, radiusDp = 5.2f, pillEnds = false,
            shiftUnits = 1.343f, switchUnits = 1.371f, returnUnits = 1.495f,
            softShadow = true,
            letterDp = 24f, letterLiftDp = -0.25f, capitalDp = 20.8f, capitalLiftDp = -0.9f, digitDp = 21.5f, symbolDp = 21f, symbolLiftDp = -0.9f, switchDp = 18.9f, switchLiftDp = -0.3f, spaceDp = 12.5f, commaDp = 28.5f, stripTextDp = 17f,
            fonts = null, iconPrefix = "sk",
            numericLabel = "!#1", page1Label = "1/2", page2Label = "2/2",
            page1 = listOf("1234567890", "+×÷=/_<>[]", "!@#¤%^&*()", "-'\":;,?"),
            page2 = listOf("1234567890", "`~\\|{}€£¥¤", "°•○●□■♤♡◇♧", "☆▪¤《》¡¿"),
            page2Ends = null,
            commaFirst = false, commaEmoji = false, numpadKey = false, dimPressedLabel = false,
            popup = Popup(round = false, widthDp = 58f, heightDp = 74.3f, radiusDp = 9f, gapDp = 7.5f, textDp = 34.5f, dropDp = 1.6f),
            tools = listOf("emoji" to 0.110f, "clipboard" to 0.3296f, "one_handed" to 0.550f, "settings" to 0.7692f, "tools" to 0.9395f),
            discDp = 32f, discOnlyLast = false,
            wordsFrom = 0.119f, wordsTo = 0.879f, wordDividers = false
        )

        /** Flat keys, pill-shaped ends and bold icons. */
        val ROUNDED = KeyboardModel(
            id = "rounded",
            sideMarginDp = 4.8f, keyGapDp = 5.2f, topPadDp = 8.3f,
            numberRowDp = 36f, rowDp = 40f, bottomRowDp = 42f, rowGapDp = 10.5f, bottomPadDp = 9.04f,
            stripDp = 44f, radiusDp = 6.2f, pillEnds = true,
            shiftUnits = 1.5f, switchUnits = 1.5f, returnUnits = 1.5f,
            softShadow = false,
            letterDp = 23f, letterLiftDp = 1.2f, capitalDp = 23f, capitalLiftDp = -0.2f, digitDp = 23.2f, symbolDp = 23.4f, symbolLiftDp = -0.4f, switchDp = 15f, switchLiftDp = 1f, spaceDp = 13.5f, commaDp = 19.5f, stripTextDp = 17.5f,
            fonts = "themes/fonts/model_g_regular.ttf" to "themes/fonts/model_g_medium.ttf", iconPrefix = "gk",
            numericLabel = "?123", page1Label = "=\\<", page2Label = "?123",
            page1 = listOf("1234567890", "@#¤_&-+()/", "*\"':;!?"),
            page2 = listOf("~`|•√π÷×§∆", "£€¤¢^°={}\\", "%©®™✓[]"),
            page2Ends = "<" to ">",
            commaFirst = true, commaEmoji = true, numpadKey = true, dimPressedLabel = true,
            popup = Popup(round = true, widthDp = 54f, heightDp = 54f, radiusDp = 27f, gapDp = 6f, textDp = 27f),
            tools = listOf("tools" to 0.0595f, "clipboard" to 0.2796f, TOOL_TRANSLATE to 0.499f, "settings" to 0.7185f, "dictation" to 0.9398f),
            discDp = 34f, discOnlyLast = true,
            wordsFrom = 0.0815f, wordsTo = 0.912f, wordDividers = true
        )

        fun byId(id: String?): KeyboardModel? = when (id) {
            CLASSIC.id -> CLASSIC
            ROUNDED.id -> ROUNDED
            else -> null
        }
    }
}

/** The fonts that come with a model; loaded once. */
object ModelFonts {
    private val cache = HashMap<String, Typeface>()

    fun regular(context: Context, m: KeyboardModel): Typeface = m.fonts?.let { load(context, it.first) } ?: Typeface.create("sans-serif", Typeface.NORMAL)
    fun medium(context: Context, m: KeyboardModel): Typeface = m.fonts?.let { load(context, it.second) } ?: Typeface.create("sans-serif", Typeface.NORMAL)

    private fun load(context: Context, asset: String): Typeface? = synchronized(cache) {
        cache[asset] ?: try {
            Typeface.createFromAsset(context.assets, asset).also { cache[asset] = it }
        } catch (_: RuntimeException) { null }
    }
}
