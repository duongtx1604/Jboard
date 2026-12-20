package com.jboard.keyboard.service

import android.view.KeyEvent
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper

/**
 * Serves repeated `getTextBeforeCursor` / `getTextAfterCursor` reads from a local copy.
 *
 * Every IME → app read is a blocking IPC round-trip that waits for the app's UI thread. Handling
 * one key used to cost ~9 of them (S20 benchmark: Jboard 8.7 reads/tap vs Gboard 0.04), which
 * kept the keyboard's main thread asleep ~20 ms per key and caused 17 % janky frames.
 *
 * The cache is filled by the first read and kept in step with this IME's own edits at the cursor
 * (`setComposingText` / `commitText` with newCursorPosition 1, `finishComposingText`). Anything
 * else that can move the cursor or change text it can't model – deletes, selection changes, key
 * events, editor actions, a non-empty selection – drops it, and the service drops it on every
 * `onUpdateSelection` (the app's own changes) and on new input. A copy also expires
 * [TTL_MS] after it was read, so it only serves the burst of reads made while handling one key:
 * the next key always reads the field again, even if the app changed it and its selection update
 * hasn't arrived yet.
 */
class CachingInputConnection(target: InputConnection) : InputConnectionWrapper(target, false) {
    private val lock = Any()
    /** Text before the cursor (including any composing text at its end), or null when unknown. */
    private var before: String? = null
    /** True when [before] reaches the start of the field (a longer request can be answered too). */
    private var beforeComplete = false
    private var after: String? = null
    private var afterComplete = false
    /** Length of the composing text at the end of [before] (0 = none) – only meaningful if [composingKnown]. */
    private var composingLen = 0
    /**
     * False when we can't be sure where composing text is (fresh connection, an edit we don't model,
     * composing text not ending at the cursor, a selection): then nothing is cached at all.
     */
    private var composingKnown = false

    /** When [before] / [after] were read from the app (uptime ms). */
    private var beforeAt = 0L
    private var afterAt = 0L

    private fun fresh(at: Long) = android.os.SystemClock.uptimeMillis() - at <= TTL_MS

    /**
     * Set at the start of every input event ([beginEvent]): the first read of the event goes to the
     * app and is compared with the cached copy. Same text → nothing changed behind our back and the
     * composing span is still known; different → the app edited the field, so the composing span is
     * forgotten until our next write.
     */
    private var needsValidation = true
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val endOfMessage = Runnable { beginEvent() }
    @Volatile private var boundaryPosted = false

    /** A new input event starts (key, delete, cursor move, suggestion…): revalidate on first read. */
    fun beginEvent() = synchronized(lock) { needsValidation = true; after = null; afterComplete = false; boundaryPosted = false }

    /** Whatever happens next on the main thread is a new event (covers entry points without [beginEvent]). */
    private fun postBoundary() {
        if (boundaryPosted || android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) return
        boundaryPosted = true
        mainHandler.postAtFrontOfQueue(endOfMessage)
    }

    /** Reads actually sent to the app (tests / diagnostics). */
    @Volatile var remoteReads = 0
        private set

    /** Forget the cached text; [composingKnown] is left alone (the composing span didn't change). */
    private fun dropText() { before = null; after = null; beforeComplete = false; afterComplete = false }

    /** Forget everything, including where composing text is (until the next selection update). */
    fun invalidate() = synchronized(lock) { dropText(); composingLen = 0; composingKnown = false }

    /**
     * The app reported a new selection (its own edits, or ours arriving): drop cached text and
     * learn the composing span from the editor (it must end at a collapsed cursor to be usable).
     */
    fun onSelectionUpdate(newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) = synchronized(lock) {
        dropText()
        when {
            newSelStart != newSelEnd -> { composingLen = 0; composingKnown = false }
            candidatesStart < 0 || candidatesEnd < 0 -> { composingLen = 0; composingKnown = true }
            candidatesEnd == newSelStart && candidatesStart <= candidatesEnd -> { composingLen = candidatesEnd - candidatesStart; composingKnown = true }
            else -> { composingLen = 0; composingKnown = false }
        }
    }

    override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? {
        if (flags != 0 || n <= 0) return super.getTextBeforeCursor(n, flags)
        postBoundary()
        var validating = false
        var want = n
        synchronized(lock) {
            if (!composingKnown) { remoteReads++; return super.getTextBeforeCursor(n, 0) }
            if (needsValidation) {
                validating = true
                want = kotlin.math.min(MAX_VALIDATE, maxOf(n, PREFETCH, before?.length ?: 0))
            } else {
                before?.let { b -> if (fresh(beforeAt) && (b.length >= n || beforeComplete)) return b.takeLast(n) }
            }
        }
        if (!validating) want = kotlin.math.max(n, PREFETCH) // one IPC answers the next, longer requests too
        remoteReads++
        val fresh = super.getTextBeforeCursor(want, 0) ?: return null
        val s = fresh.toString()
        if (validating) synchronized(lock) {
            val cur = before
            val same = cur != null && (cur == s || (cur.length > s.length && cur.endsWith(s) && s.length == want) ||
                (s.length > cur.length && s.endsWith(cur) && !beforeComplete))
            needsValidation = false
            if (!same && cur != null) { dropText(); composingLen = 0; composingKnown = false; return s.takeLast(n) }
            before = s; beforeComplete = s.length < want; beforeAt = android.os.SystemClock.uptimeMillis()
            return s.takeLast(n)
        }
        synchronized(lock) {
            val cur = before
            // Keep the longer copy we know of; a short answer means we reached the start of the field.
            if (composingKnown && (cur == null || !fresh(beforeAt) || s.length >= cur.length)) {
                before = s; beforeComplete = s.length < want; beforeAt = android.os.SystemClock.uptimeMillis()
            }
        }
        return s.takeLast(n)
    }

    override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? {
        if (flags != 0 || n <= 0) return super.getTextAfterCursor(n, flags)
        postBoundary()
        synchronized(lock) {
            if (!composingKnown) { remoteReads++; return super.getTextAfterCursor(n, 0) }
            after?.let { a -> if (fresh(afterAt) && (a.length >= n || afterComplete)) return a.take(n) }
        }
        val want = kotlin.math.max(n, PREFETCH)
        remoteReads++
        val fresh = super.getTextAfterCursor(want, 0) ?: return null
        val s = fresh.toString()
        synchronized(lock) {
            val cur = after
            if (composingKnown && (cur == null || !fresh(afterAt) || s.length >= cur.length)) {
                after = s; afterComplete = s.length < want; afterAt = android.os.SystemClock.uptimeMillis()
            }
        }
        return s.take(n)
    }

    override fun getSelectedText(flags: Int): CharSequence? {
        val t = super.getSelectedText(flags)
        // A real selection means "before/after the cursor" is ambiguous: don't trust the cache.
        if (!t.isNullOrEmpty()) invalidate()
        return t
    }

    /** Applies an edit at the cursor to the cached text before it (cursor ends after the new text). */
    private fun applyAtCursor(text: CharSequence?, newCursorPosition: Int, keepComposing: Boolean) = synchronized(lock) {
        postBoundary()
        val t = text?.toString().orEmpty()
        if (newCursorPosition != 1) { invalidate(); return@synchronized }
        // Writing before this event's validation read: we can't vouch for the cached text.
        if (needsValidation) { dropText(); needsValidation = false }
        val b = before
        if (composingKnown && b != null && fresh(beforeAt) && composingLen <= b.length) before = b.dropLast(composingLen) + t
        else dropText()
        // After our own write the composing span is exactly what we just set (or none).
        composingLen = if (keepComposing) t.length else 0
        composingKnown = true
    }

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
        applyAtCursor(text, newCursorPosition, keepComposing = true)
        return super.setComposingText(text, newCursorPosition)
    }

    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
        applyAtCursor(text, newCursorPosition, keepComposing = false)
        return super.commitText(text, newCursorPosition)
    }

    override fun finishComposingText(): Boolean {
        synchronized(lock) { if (composingKnown) composingLen = 0 }
        return super.finishComposingText()
    }

    // ---- Edits the cache doesn't model: forget everything.
    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean { invalidate(); return super.deleteSurroundingText(beforeLength, afterLength) }
    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean { invalidate(); return super.deleteSurroundingTextInCodePoints(beforeLength, afterLength) }
    override fun setSelection(start: Int, end: Int): Boolean { invalidate(); return super.setSelection(start, end) }
    override fun setComposingRegion(start: Int, end: Int): Boolean { invalidate(); return super.setComposingRegion(start, end) }
    override fun sendKeyEvent(event: KeyEvent?): Boolean { invalidate(); return super.sendKeyEvent(event) }
    override fun performEditorAction(editorAction: Int): Boolean { invalidate(); return super.performEditorAction(editorAction) }
    override fun performContextMenuAction(id: Int): Boolean { invalidate(); return super.performContextMenuAction(id) }
    override fun commitCompletion(text: android.view.inputmethod.CompletionInfo?): Boolean { invalidate(); return super.commitCompletion(text) }
    override fun commitCorrection(correctionInfo: android.view.inputmethod.CorrectionInfo?): Boolean { invalidate(); return super.commitCorrection(correctionInfo) }
    override fun commitContent(inputContentInfo: android.view.inputmethod.InputContentInfo, flags: Int, opts: android.os.Bundle?): Boolean { invalidate(); return super.commitContent(inputContentInfo, flags, opts) }
    override fun replaceText(start: Int, end: Int, text: CharSequence, newCursorPosition: Int, textAttribute: android.view.inputmethod.TextAttribute?): Boolean { invalidate(); return super.replaceText(start, end, text, newCursorPosition, textAttribute) }

    companion object {
        /** A cached copy only serves reads made within this long of reading it (one key's handling). */
        const val TTL_MS = 30L
        /** Longest text read back to validate the cache at the start of an event. */
        const val MAX_VALIDATE = 4096
        /** Minimum characters fetched per real read (later, longer requests are served from it). */
        const val PREFETCH = 128
    }
}
