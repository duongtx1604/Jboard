package org.iosclone.keyboard.clipboard

data class ClipboardEntry(
    val id: Long = 0,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isPinned: Boolean = false,
    val mimeType: String = "text/plain",
    val mediaPath: String? = null,
    val uriString: String? = null
) {
    val isImage: Boolean
        get() = mimeType.startsWith("image/") && !mediaPath.isNullOrBlank()
}
