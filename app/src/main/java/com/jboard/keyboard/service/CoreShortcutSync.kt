package com.jboard.keyboard.service

import android.util.Log
import com.jboard.keyboard.core.JboardCore
import com.jboard.keyboard.dictionary.TextReplacementManager
import com.jboard.keyboard.dictionary.UserDictionaryDb
import com.jboard.keyboard.layout.LanguageLayout

/**
 * Keeps the Rust core's text-replacement shortcuts and personal / learned words in step with
 * the app's stores (extracted from `JboardInputMethodService`).
 *
 * Called on every keyboard open, so it is cheap on the UI thread: the in-memory shortcut list is
 * snapshotted, nothing happens when the data is unchanged since the last push (fingerprint of the
 * shortcuts, personal words, [UserDictionaryDb.generation], handle and the instant-expand flag),
 * and the SQLite reads + JSON building + JNI call run through [runOffMain]. `force = true` always
 * pushes, inline (tests, explicit reloads).
 */
class CoreShortcutSync(private val runOffMain: (Runnable) -> Unit) {

    @Volatile private var lastSignature: Long = Long.MIN_VALUE

    fun sync(
        handle: Long,
        textReplacements: TextReplacementManager,
        globalInstantExpand: Boolean,
        userDictionary: UserDictionaryDb?,
        force: Boolean = false
    ) {
        try {
            textReplacements.reload()
            if (handle == 0L) return
            val entries = textReplacements.getAllEntries()
            val personal = textReplacements.getPersonalWords()
            val signature = signature(entries, personal, userDictionary?.generation?.get() ?: -1L, handle, globalInstantExpand)
            if (!force && signature == lastSignature) return
            lastSignature = signature
            val work = Runnable { push(handle, globalInstantExpand, entries, personal, userDictionary) }
            if (force) work.run() else runOffMain(work)
        } catch (e: Exception) {
            Log.w(TAG, "sync failed", e)
        }
    }

    private fun push(
        handle: Long,
        globalInstantExpand: Boolean,
        entries: List<TextReplacementManager.ShortcutEntry>,
        personalWords: Set<String>,
        db: UserDictionaryDb?
    ) {
        try {
            JboardCore.syncShortcuts(handle, buildJson(globalInstantExpand, entries, personalWords, db))
        } catch (e: Exception) {
            Log.w(TAG, "push failed", e)
        }
    }

    companion object {
        private const val TAG = "CoreShortcutSync"

        private val LANG_PAIRS = listOf(
            LanguageLayout.QWERTY.name to "en",
            LanguageLayout.VIETNAMESE.name to "vi",
            LanguageLayout.KOREAN.name to "ko"
        )

        internal fun signature(
            entries: List<TextReplacementManager.ShortcutEntry>,
            personal: Set<String>,
            dbGeneration: Long,
            handle: Long,
            globalInstantExpand: Boolean
        ): Long {
            var sig = entries.hashCode().toLong()
            sig = sig * 31 + personal.hashCode()
            sig = sig * 31 + dbGeneration
            sig = sig * 31 + handle
            sig = sig * 31 + (if (globalInstantExpand) 1 else 0)
            return sig
        }

        /** The `nativeSyncShortcuts` payload (schema version 1). */
        internal fun buildJson(
            globalInstantExpand: Boolean,
            entries: List<TextReplacementManager.ShortcutEntry>,
            personalWords: Set<String>,
            db: UserDictionaryDb?
        ): String {
            val root = org.json.JSONObject()
            root.put("version", 1)
            root.put("globalInstantExpand", globalInstantExpand)
            val shortcutsArr = org.json.JSONArray()
            for (entry in entries) {
                shortcutsArr.put(org.json.JSONObject().apply {
                    put("key", entry.shortcut)
                    put("phrase", entry.phrase)
                    put("instant", entry.instant)
                    put("lang", entry.lang)
                })
            }
            root.put("shortcuts", shortcutsArr)

            val personalArr = org.json.JSONArray()
            for (w in personalWords) {
                personalArr.put(org.json.JSONObject().apply {
                    put("word", w)
                    put("lang", "")
                    put("freq", 255)
                })
            }
            if (db != null) {
                for ((dbLang, coreLang) in LANG_PAIRS) {
                    for ((word, freq) in db.getAllWordsForLanguage(dbLang)) {
                        personalArr.put(org.json.JSONObject().apply {
                            put("word", word)
                            put("lang", coreLang)
                            put("freq", freq.coerceAtLeast(1))
                        })
                    }
                }
            }
            root.put("personalWords", personalArr)
            return root.toString()
        }
    }
}
