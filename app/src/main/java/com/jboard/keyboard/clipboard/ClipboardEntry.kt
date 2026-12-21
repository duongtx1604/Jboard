package com.jboard.keyboard.clipboard

data class ClipboardEntry(
    val id: Long = 0,
    /** The clip's text; for a large clip ([textPath] set) only its first part, for the card preview. */
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isPinned: Boolean = false,
    val mimeType: String = "text/plain",
    val mediaPath: String? = null,
    val uriString: String? = null,
    /** File holding the whole text of a large clip (kept out of SQLite rows, which cap at ~2 MB). */
    val textPath: String? = null,
    /** Length of the whole text in chars. */
    val textLength: Int = text.length
) {
    val isImage: Boolean
        get() = mimeType.startsWith("image/") && !mediaPath.isNullOrBlank()

    val isLargeText: Boolean
        get() = textPath != null

    /** The whole text. Reads the file for a large clip: call it off the UI thread. */
    fun fullText(): String {
        val path = textPath ?: return text
        return try { java.io.File(path).readText(Charsets.UTF_8) } catch (_: Exception) { text }
    }
}
