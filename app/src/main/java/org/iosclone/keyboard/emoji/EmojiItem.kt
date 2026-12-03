package org.iosclone.keyboard.emoji

data class EmojiItem(
    val unicode: String,
    val name: String,
    val category: EmojiCategory,
    val tags: List<String> = emptyList(),
    /** Unicode's skin-tone versions (5, or 25 for mixed-tone pairs), empty when it has none. */
    val toneVariants: List<String> = emptyList()
) {
    val supportsSkinTone: Boolean get() = toneVariants.isNotEmpty()

    fun matchesQuery(query: String): Boolean {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return true
        val n = name.lowercase()
        if (n.contains(q)) return true
        // Keywords match from the start of a word ("hi" finds 👋, not "white" or "ship");
        // every word of a multi-word query has to match ("heart eyes" → 😍).
        return q.split(' ').filter { it.isNotEmpty() }.all { w ->
            tags.any { it.startsWith(w, ignoreCase = true) } || n.split(' ', '-', ':').any { it.startsWith(w) }
        }
    }
}
