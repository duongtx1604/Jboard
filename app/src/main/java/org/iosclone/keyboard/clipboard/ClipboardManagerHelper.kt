package org.iosclone.keyboard.clipboard

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.util.Log

class ClipboardManagerHelper(private val context: Context) {

    private val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    private val db = ClipboardDatabase(context)

    var onNewClipAvailable: ((String) -> Unit)? = null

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

    private fun checkCurrentClip() {
        try {
            val clipData = clipboard?.primaryClip ?: return
            if (clipData.itemCount > 0) {
                val description = clipboard.primaryClipDescription
                // Don't capture password/sensitive fields
                if (description?.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) == true ||
                    description?.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML) == true
                ) {
                    val text = clipData.getItemAt(0)?.text?.toString()?.trim() ?: return
                    // Long copies too (keys, articles, code): up to 100k characters, well under
                    // the 2 MB a database row can return.
                    if (text.isNotEmpty() && text.length <= MAX_CLIP_CHARS) {
                        if (historyEnabled()) db.addClip(text)
                        // Offered in the bar only if it was copied just now (iOS), not an old
                        // clip still sitting in the clipboard when the keyboard starts.
                        val copiedAt = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O)
                            description.timestamp.takeIf { it > 0 } else null
                        val age = copiedAt?.let { android.os.SystemClock.elapsedRealtime() - it } ?: 0L
                        if (age in 0..OFFER_FOR_MS) onNewClipAvailable?.invoke(text)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("ClipboardManagerHelper", "Error checking primary clip", e)
        }
    }

    companion object {
        /** Longest copy kept in the history and offered for pasting. */
        const val MAX_CLIP_CHARS = 100_000
        /** How long after copying the bar offers to paste it. */
        const val OFFER_FOR_MS = 120_000L
    }
}
