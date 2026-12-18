package com.jboard.keyboard.dictionary

/**
 * Tracks recent autocorrection events to support instant undo on Backspace.
 * Implements the iOS 2-strike rule:
 * - 1st Backspace undo restores the original typed text and records a one-shot suppression
 *   so re-typing Space does not immediately re-correct, without permanently ignoring the word.
 * - 2nd Backspace undo of the same original word permanently ignores it in local SQLite
 *   via [UserDictionaryDb] so updates never erase user preferences.
 */
class AutocorrectUndoManager(
    private val userDb: UserDictionaryDb? = null,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    companion object {
        const val UNDO_WINDOW_MS = 5000L
        const val PERMANENT_IGNORE_THRESHOLD = 2
    }

    data class ReplacementRecord(
        val originalTyped: String,
        val autocorrectedTo: String,
        val timestamp: Long,
        val separator: String = " "
    )

    private val stateLock = Any()
    private var lastReplacement: ReplacementRecord? = null
    private val ignoredWords = mutableSetOf<String>()
    private val undoCount = mutableMapOf<String, Int>()
    private val suppressedOnceWords = mutableSetOf<String>()

    init {
        loadPersistedIgnoredWords()
    }

    private fun loadPersistedIgnoredWords() {
        val db = userDb ?: return
        try {
            val allIgnored = db.getAllIgnoredWords()
            synchronized(ignoredWords) {
                ignoredWords.addAll(allIgnored)
            }
        } catch (_: Exception) {}
    }

    fun recordReplacement(original: String, replaced: String, separator: String = " ") {
        lastReplacement = ReplacementRecord(
            originalTyped = original,
            autocorrectedTo = replaced,
            timestamp = clock(),
            separator = separator
        )
    }

    /**
     * Checks if a backspace press should trigger an undo of the last autocorrection.
     */
    fun shouldUndoOnDelete(textBeforeCursor: String): ReplacementRecord? {
        val last = lastReplacement ?: return null
        val now = clock()
        if (now - last.timestamp > UNDO_WINDOW_MS) {
            lastReplacement = null
            return null
        }

        // Check if cursor is right after the replaced word + separator (e.g. "the ", "the.", "the,")
        // or right after the replaced word itself (e.g. "the").
        val expectedWithSeparator = last.autocorrectedTo + last.separator
        val expectedWithoutSeparator = last.autocorrectedTo
        if (textBeforeCursor.endsWith(expectedWithSeparator) ||
            textBeforeCursor.endsWith(expectedWithoutSeparator)
        ) {
            val lower = last.originalTyped.trim().lowercase()
            if (lower.isNotEmpty()) {
                val count = synchronized(stateLock) {
                    val next = (undoCount[lower] ?: 0) + 1
                    undoCount[lower] = next
                    if (next < PERMANENT_IGNORE_THRESHOLD) {
                        suppressedOnceWords.add(lower)
                    } else {
                        suppressedOnceWords.remove(lower)
                    }
                    next
                }
                if (count >= PERMANENT_IGNORE_THRESHOLD) {
                    // 2nd strike: permanently ignore and persist via UserDictionaryDb.
                    ignoreWordPermanently(last.originalTyped)
                }
            }
            val record = last
            lastReplacement = null
            return record
        }

        return null
    }

    fun isSuppressedOnce(word: String): Boolean {
        val lower = word.trim().lowercase()
        if (lower.isEmpty()) return false
        return synchronized(stateLock) { suppressedOnceWords.contains(lower) }
    }

    fun consumeSuppressedOnce(word: String): Boolean {
        val lower = word.trim().lowercase()
        if (lower.isEmpty()) return false
        return synchronized(stateLock) { suppressedOnceWords.remove(lower) }
    }

    fun clearSuppressedOnce() {
        synchronized(stateLock) { suppressedOnceWords.clear() }
    }

    fun undoCountForTest(word: String): Int {
        val lower = word.trim().lowercase()
        if (lower.isEmpty()) return 0
        return synchronized(stateLock) { undoCount[lower] ?: 0 }
    }

    fun ignoreWordPermanently(word: String) {
        val lower = word.trim().lowercase()
        if (lower.isEmpty()) return
        synchronized(ignoredWords) {
            ignoredWords.add(lower)
        }
        try {
            userDb?.addIgnoredWord(lower)
        } catch (_: Exception) {}
    }

    fun isIgnored(word: String): Boolean {
        val lower = word.trim().lowercase()
        return synchronized(ignoredWords) { ignoredWords.contains(lower) }
    }

    fun clearIgnored(word: String) {
        val lower = word.trim().lowercase()
        synchronized(ignoredWords) {
            ignoredWords.remove(lower)
        }
        synchronized(stateLock) {
            undoCount.remove(lower)
            suppressedOnceWords.remove(lower)
        }
        try {
            userDb?.removeIgnoredWord(lower)
        } catch (_: Exception) {}
    }

    fun reset() {
        lastReplacement = null
    }

    /** Clears in-memory ignored words and reloads them from [UserDictionaryDb]. */
    fun reload() {
        val allIgnored = try {
            userDb?.getAllIgnoredWords()
        } catch (_: Exception) {
            null
        }
        synchronized(ignoredWords) {
            ignoredWords.clear()
            if (allIgnored != null) {
                ignoredWords.addAll(allIgnored)
            }
        }
        synchronized(stateLock) {
            undoCount.clear()
            suppressedOnceWords.clear()
        }
        lastReplacement = null
    }

    /** Forget every "don't correct this" word (memory; the database is cleared by the caller). */
    fun clearAllIgnored() {
        synchronized(ignoredWords) { ignoredWords.clear() }
        synchronized(stateLock) {
            undoCount.clear()
            suppressedOnceWords.clear()
        }
        lastReplacement = null
    }
}
