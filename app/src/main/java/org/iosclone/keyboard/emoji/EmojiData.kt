package org.iosclone.keyboard.emoji

import android.content.Context

/**
 * Every emoji in Unicode 16.0, in Apple's category order, with Unicode's own skin-tone
 * variants. Built by tools/build_emoji.py into assets/emoji/emoji.tsv (the bundled
 * Apple font has them all); search uses Unicode's CLDR keywords plus tools/emoji_synonyms.txt (tools/emoji_keywords.py).
 */
object EmojiData {
    @Volatile private var loaded: List<EmojiItem>? = null

    /** Loads the list once (about 1,900 emoji; a few milliseconds). */
    fun init(context: Context) {
        if (loaded != null) return
        synchronized(this) {
            if (loaded != null) return
            loaded = try {
                context.applicationContext.assets.open("emoji/emoji.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.mapNotNull { line ->
                        val c = line.split('\t')
                        if (c.size < 3) return@mapNotNull null
                        val cat = try { EmojiCategory.valueOf(c[0]) } catch (_: Exception) { return@mapNotNull null }
                        val tones = c.getOrNull(3).orEmpty().split(',').filter { it.isNotEmpty() }
                        val tags = c.getOrNull(4).orEmpty().split(' ').filter { it.isNotEmpty() }
                        EmojiItem(c[1], c[2], cat, tags, toneVariants = tones)
                    }.toList()
                }
            } catch (_: Exception) { emptyList() }
            byEmoji = loaded!!.associateBy { it.unicode }
        }
    }

    private var byEmoji: Map<String, EmojiItem> = emptyMap()

    val allEmojis: List<EmojiItem> get() = loaded ?: emptyList()

    /** The emoji (or one of its skin-tone variants) as a list entry. */
    fun find(unicode: String): EmojiItem? = byEmoji[unicode]

    fun getEmojisForCategory(category: EmojiCategory): List<EmojiItem> =
        if (category == EmojiCategory.SMILEYS) allEmojis.filter { it.category == EmojiCategory.SMILEYS }
        else allEmojis.filter { it.category == category }

    fun search(query: String): List<EmojiItem> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return allEmojis
        // Best first, like iOS: the exact name ("fire" → 🔥), then a name or keyword that is
        // the word itself, then a keyword or name word starting with it, then anything containing it.
        fun nameStarts(n: String) = n.startsWith("$q ") || n.startsWith("$q:") || n.startsWith("$q-")
        fun rank(e: EmojiItem): Int {
            val n = e.name.lowercase()
            return when {
                n == q -> 0
                nameStarts(n) || e.tags.any { it.equals(q, true) } -> 1
                n.split(' ', ':', '-', ',').any { it == q } -> 2
                e.tags.any { it.startsWith(q, true) } -> 3
                else -> 4
            }
        }
        // Ties: the emoji's own main word (first keyword, hand-picked) first ("love" → 🥰 😍 ❤️),
        // then a name starting with it ("cat" → 🐱), then where the keyword sits in its list.
        // The sort is stable, so remaining ties keep Apple's order.
        fun tie(e: EmojiItem): Int {
            val pos = e.tags.indexOfFirst { it.equals(q, true) }
            return when {
                pos == 0 -> 0
                nameStarts(e.name.lowercase()) -> 1
                pos > 0 -> pos + 1
                else -> 99
            }
        }
        return allEmojis.filter { it.matchesQuery(q) }.sortedWith(compareBy({ rank(it) }, { tie(it) }))
    }
}
