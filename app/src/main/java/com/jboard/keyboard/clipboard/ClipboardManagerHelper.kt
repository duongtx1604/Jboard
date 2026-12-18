package com.jboard.keyboard.clipboard

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.util.Log

class ClipboardManagerHelper(private val context: Context) {

    private val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    private val db = ClipboardDatabase(context)

    var onNewClipAvailable: ((String) -> Unit)? = null
    var onNewMediaClipAvailable: ((ClipboardEntry) -> Unit)? = null

    /** When false, copies are not saved to the history (quick paste still works). */
    var historyEnabled: () -> Boolean = { true }

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        checkCurrentClip()
    }

    fun startListening() {
        clipboard?.addPrimaryClipChangedListener(clipListener)
        checkCurrentClip()
    }

    fun stopListening() {
        clipboard?.removePrimaryClipChangedListener(clipListener)
    }

    fun getRecentClips(): List<ClipboardEntry> {
        return db.getAllClips()
    }

    fun pinClip(id: Long, isPinned: Boolean) {
        db.setPinned(id, isPinned)
    }

    fun updateClipText(id: Long, newText: String): Boolean {
        return db.updateClipText(id, newText)
    }

    fun deleteClip(id: Long) {
        db.deleteClip(id)
    }

    fun clearHistory() {
        db.clearAll()
    }

    fun copyToClipboard(text: String) {
        val clip = android.content.ClipData.newPlainText("Copied Text", text)
        clipboard?.setPrimaryClip(clip)
    }

    fun isSensitiveClip(description: ClipDescription?): Boolean {
        val extras = description?.extras ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false)) return true
        }
        return extras.getBoolean(EXTRA_IS_SENSITIVE_COMPAT, false)
    }

    private fun saveMediaToLocalCache(uri: android.net.Uri, mimeType: String): String? {
        return try {
            val dir = java.io.File(context.filesDir, "clipboard_media").apply { mkdirs() }
            val ext = when {
                mimeType.contains("png") -> "png"
                mimeType.contains("webp") -> "webp"
                mimeType.contains("gif") -> "gif"
                else -> "jpg"
            }
            val outFile = java.io.File(dir, "clip_${System.currentTimeMillis()}.$ext")
            context.contentResolver.openInputStream(uri)?.use { input ->
                var total = 0L
                val buf = ByteArray(16 * 1024)
                outFile.outputStream().use { out ->
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_MEDIA_BYTES) {
                            outFile.delete()
                            return null
                        }
                        out.write(buf, 0, n)
                    }
                }
            } ?: return null
            if (outFile.length() > 0L) outFile.absolutePath else { outFile.delete(); null }
        } catch (e: Exception) {
            Log.w("ClipboardManagerHelper", "Could not cache clipboard media: ${e.message}")
            null
        }
    }

    internal fun checkCurrentClip() {
        try {
            val clipData = clipboard?.primaryClip ?: return
            if (clipData.itemCount > 0) {
                val description = clipboard.primaryClipDescription ?: clipData.description
                // Never save or offer password/sensitive clips (Android 13+ EXTRA_IS_SENSITIVE).
                if (isSensitiveClip(description)) return

                val item = clipData.getItemAt(0) ?: return
                val uri = item.uri
                val resolvedMime = when {
                    uri != null -> context.contentResolver.getType(uri)
                        ?: (0 until (description?.mimeTypeCount ?: 0))
                            .map { description!!.getMimeType(it) }
                            .firstOrNull { it.startsWith("image/") }
                        ?: "application/octet-stream"
                    description?.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML) == true -> ClipDescription.MIMETYPE_TEXT_HTML
                    else -> ClipDescription.MIMETYPE_TEXT_PLAIN
                }

                // 1. Copied image (or rich media URI)
                if (uri != null && resolvedMime.startsWith("image/")) {
                    if (!historyEnabled()) return
                    val cachedPath = saveMediaToLocalCache(uri, resolvedMime)
                    if (cachedPath != null) {
                        val label = description?.label?.toString()?.takeIf { it.isNotBlank() } ?: "Image"
                        val id = db.addMediaClip(label, resolvedMime, cachedPath, uri.toString())
                        val copiedAt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && description != null)
                            description.timestamp.takeIf { it > 0 } else null
                        val age = clipAgeMs(copiedAt)
                        if (age in 0..OFFER_FOR_MS) {
                            onNewMediaClipAvailable?.invoke(
                                ClipboardEntry(
                                    id = id,
                                    text = label,
                                    timestamp = System.currentTimeMillis(),
                                    isPinned = false,
                                    mimeType = resolvedMime,
                                    mediaPath = cachedPath,
                                    uriString = uri.toString()
                                )
                            )
                        }
                    }
                    return
                }

                // 2. Plain text, HTML, URI, or any item coercible to text
                val text = (item.text?.toString()
                    ?: item.htmlText
                    ?: uri?.toString()
                    ?: item.coerceToText(context)?.toString())?.trim() ?: return

                if (text.isNotEmpty() && text.length <= MAX_CLIP_CHARS) {
                    if (historyEnabled()) {
                        if (uri != null) db.addMediaClip(text, resolvedMime, null, uri.toString())
                        else db.addClip(text)
                    }
                    // Offered in the bar only if it was copied recently (ClipDescription.timestamp is epoch ms).
                    val copiedAt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && description != null)
                        description.timestamp.takeIf { it > 0 } else null
                    val age = clipAgeMs(copiedAt)
                    if (age in 0..OFFER_FOR_MS) onNewClipAvailable?.invoke(text)
                }
            }
        } catch (e: Exception) {
            Log.e("ClipboardManagerHelper", "Error checking primary clip", e)
        }
    }

    private fun clipAgeMs(copiedAt: Long?): Long {
        if (copiedAt == null || copiedAt <= 0L) return 0L
        return if (copiedAt > 1_000_000_000_000L) {
            System.currentTimeMillis() - copiedAt
        } else {
            android.os.SystemClock.elapsedRealtime() - copiedAt
        }
    }

    companion object {
        /** Compat key matching ClipDescription.EXTRA_IS_SENSITIVE on API 33+. */
        const val EXTRA_IS_SENSITIVE_COMPAT = "android.content.extra.IS_SENSITIVE"
        /** Longest copy kept in the history and offered for pasting. */
        const val MAX_CLIP_CHARS = 100_000
        /** Maximum size of a cached clipboard image (10 MB). */
        const val MAX_MEDIA_BYTES = 10L * 1024L * 1024L
        /** How long after copying the bar offers to paste it. */
        const val OFFER_FOR_MS = 120_000L
    }
}
