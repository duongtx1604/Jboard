package org.iosclone.keyboard.settings

import android.content.Context
import org.iosclone.keyboard.dictionary.DictionaryEngine
import org.iosclone.keyboard.layout.LanguageLayout

/**
 * Settings › Downloaded Languages: what the phone holds of the optional downloads, and
 * deleting it per language. Only files downloaded to this phone count (English is in the
 * app and can't be deleted). A deleted language that is still one of the keyboards
 * downloads again, behind the "Downloading…" card, the next time it is used.
 */
object DownloadedPacks {
    data class Item(val language: LanguageLayout?, val paths: List<String>, val bytes: Long) {
        val isEmojiFont get() = language == null
    }

    /** Downloaded languages (in the keyboards' order), then the emoji font if it's here. */
    fun list(context: Context): List<Item> {
        val langs = LanguageLayout.entries.mapNotNull { l ->
            val paths = DictionaryEngine.packsFor(l)
            val bytes = paths.sumOf { Packs.localBytes(context, it) }
            if (bytes > 0) Item(l, paths, bytes) else null
        }
        val font = Packs.localBytes(context, Packs.EMOJI_FONT).takeIf { it > 0 }?.let { Item(null, listOf(Packs.EMOJI_FONT), it) }
        return langs + listOfNotNull(font)
    }

    fun totalBytes(items: List<Item>) = items.sumOf { it.bytes }

    /** "4.2 MB" / "820 KB". */
    fun size(bytes: Long): String = when {
        bytes >= 1_000_000 -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1_000_000.0)
        else -> "${(bytes / 1000).coerceAtLeast(1)} KB"
    }

    /** Deletes the item's files and drops anything the app still holds from them. */
    fun delete(context: Context, item: Item) {
        item.paths.forEach { Packs.delete(context, it) }
        if (item.isEmojiFont) {
            // Otherwise it would come back by itself (updates restore it on Wi-Fi).
            KeyboardPreferences(context).iosEmojiFont = false
            org.iosclone.keyboard.emoji.EmojiTextView.reset()
        }
    }
}
