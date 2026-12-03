package org.iosclone.keyboard.emoji

import android.content.Context
import android.graphics.Typeface
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView

/**
 * Custom TextView that applies the bundled Apple Color Emoji font
 * to ensure authentic iOS glyph rendering across all Android OEMs.
 */
class EmojiTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AppCompatTextView(context, attrs, defStyleAttr) {

    companion object {
        private var bundledEmojiTypeface: Typeface? = null
        private var typefaceLoaded = false

        /** True when [s] is an emoji (drawn with the iOS emoji font rather than the text font). */
        fun isEmoji(s: String): Boolean {
            if (s.isEmpty()) return false
            val cp = s.codePointAt(0)
            return cp >= 0x1F000 || cp in 0x2600..0x27BF && s.length > 1 || cp in 0x2190..0x2BFF && s.contains('\uFE0F') ||
                s.contains('\u200D') || s.contains('\u20E3')
        }

        /** Forget the loaded font (downloaded, deleted or switched off in Settings). */
        fun reset() { typefaceLoaded = false; bundledEmojiTypeface = null }

        /** The emoji font if something already loaded it (for drawing code without a Context). */
        fun loadedTypeface(): Typeface? = if (typefaceLoaded) bundledEmojiTypeface else null

        fun getBundledTypeface(context: Context): Typeface? {
            if (!typefaceLoaded) {
                // 1.6.0: the font is an optional download (Settings / first-run setup). Until it
                // is on the phone the phone's own emoji are used (and nothing is cached, so it
                // shows as soon as the download finishes).
                val file = org.iosclone.keyboard.settings.Packs.file(context, org.iosclone.keyboard.settings.Packs.EMOJI_FONT)
                if (file == null || !org.iosclone.keyboard.settings.KeyboardPreferences(context).iosEmojiFont) return null
                try {
                    val tf = Typeface.createFromFile(file)
                    // Some phones can't draw this font (blank cells = a "white page"): check that
                    // it really draws an emoji, else use the phone's own emoji font.
                    bundledEmojiTypeface = if (drawsEmoji(tf)) tf else Typeface.DEFAULT
                } catch (e: Exception) {
                    // Fall back to default system typeface if font is unavailable or unsupported on older API
                    bundledEmojiTypeface = Typeface.DEFAULT
                }
                typefaceLoaded = true
            }
            return bundledEmojiTypeface
        }

        /** True when [tf] puts coloured pixels on screen for 😀 (bitmap emoji fonts can fail silently). */
        fun drawsEmoji(tf: Typeface): Boolean = try {
            val size = 48
            val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { typeface = tf; textSize = 36f }
            android.graphics.Canvas(bmp).drawText("\uD83D\uDE00", 4f, 40f, p)
            val px = IntArray(size * size); bmp.getPixels(px, 0, size, 0, 0, size, size)
            bmp.recycle()
            // Coloured (not just black/grey outline) pixels: a real colour emoji was drawn.
            px.count { android.graphics.Color.alpha(it) > 128 && android.graphics.Color.red(it) > 150 && android.graphics.Color.blue(it) < 120 } > 30
        } catch (_: Throwable) { true }
    }

    init {
        applyBundledTypeface()
    }

    private fun applyBundledTypeface() {
        val tf = getBundledTypeface(context)
        if (tf != null && tf != Typeface.DEFAULT) {
            typeface = tf
        }
    }
}
