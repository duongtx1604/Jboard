package org.iosclone.keyboard.core

import android.content.Context
import android.content.res.AssetFileDescriptor
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * JNI bridge and lifecycle wrapper for the zero-GC Rust native core (`libjboard_core.so`).
 *
 * On Android (`arm64-v8a`), loads `libjboard_core.so` and memory-maps `assets/fst/{en,vi,ko}.fst`
 * directly via `AssetFileDescriptor` without inflating dictionaries into JVM heap.
 * On host JVM unit tests where the Android `.so` is unavailable, gracefully falls back to an
 * in-memory JVM implementation so contract and IME pipeline tests run reliably without crashing.
 */
object JboardCore {
    const val LANG_EN: Int = 0
    const val LANG_VI: Int = 1
    const val LANG_KO: Int = 2

    const val ASSET_EN_FST: String = "fst/en.fst"
    const val ASSET_VI_FST: String = "fst/vi.fst"
    const val ASSET_KO_FST: String = "fst/ko.fst"

    data class ViResult(val composed: String, val raw: String)
    data class KoPushResult(val committedDelta: String, val composing: String, val fullWord: String)
    data class KoBackspaceResult(val composing: String, val fullWord: String, val handled: Boolean)
    data class KoFlushResult(val flushedTail: String, val fullWord: String)

    @Volatile
    var isNativeLoaded: Boolean = false
        private set

    @Volatile
    var nativeLoadError: Throwable? = null
        private set

    init {
        try {
            System.loadLibrary("jboard_core")
            isNativeLoaded = true
        } catch (t: UnsatisfiedLinkError) {
            isNativeLoaded = false
            nativeLoadError = t
        } catch (t: SecurityException) {
            isNativeLoaded = false
            nativeLoadError = t
        }
    }

    // =========================================================================
    // Native JNI declarations (1:1 with rust/jboard-core/src/jni_bridge.rs)
    // =========================================================================

    @JvmStatic
    external fun nativeInit(
        enFd: Int, enOff: Long, enLen: Long,
        viFd: Int, viOff: Long, viLen: Long,
        koFd: Int, koOff: Long, koLen: Long,
        stateDir: String
    ): Long

    @JvmStatic
    external fun nativeDestroy(handle: Long)

    @JvmStatic
    external fun nativeUpdateKeyGrid(
        handle: Long,
        langCode: Int,
        chars: CharArray,
        cx: FloatArray,
        cy: FloatArray,
        kw: Float,
        kh: Float
    )

    @JvmStatic
    external fun nativeResolveTouch(
        handle: Long,
        langCode: Int,
        prefix: String,
        x: Float,
        y: Float,
        dynamicEnabled: Boolean
    ): Char

    @JvmStatic
    external fun nativeRecordAcceptedTouches(
        handle: Long,
        langCode: Int,
        chars: CharArray,
        tx: FloatArray,
        ty: FloatArray
    )

    @JvmStatic
    external fun nativeResetTouchOffsets(handle: Long)

    @JvmStatic
    external fun nativeViConfig(
        handle: Long,
        modernIosTone: Boolean,
        wToU: Boolean,
        enPassthrough: Boolean
    )

    @JvmStatic
    external fun nativeViPush(handle: Long, ch: Char): Array<String>

    @JvmStatic
    external fun nativeViBackspace(handle: Long): Array<String>

    @JvmStatic
    external fun nativeViRebuild(handle: Long, existingWord: String): Array<String>

    @JvmStatic
    external fun nativeViCommitWord(handle: Long): String

    @JvmStatic
    external fun nativeViReset(handle: Long)

    @JvmStatic
    external fun nativeKoPush(handle: Long, ch: Char): Array<String>

    @JvmStatic
    external fun nativeKoBackspace(handle: Long): Array<String>

    @JvmStatic
    external fun nativeKoFlush(handle: Long): Array<String>

    @JvmStatic
    external fun nativeKoReset(handle: Long)

    @JvmStatic
    external fun nativeSuggest(
        handle: Long,
        langCode: Int,
        prefix: String,
        limit: Int
    ): Array<String>

    @JvmStatic
    external fun nativeSyncShortcuts(handle: Long, json: String)

    @JvmStatic
    external fun nativeMatchShortcut(
        handle: Long,
        raw: String,
        composed: String,
        triggerIsBoundary: Boolean,
        activeLang: String
    ): String?

    // =========================================================================
    // High-level safe API (native when loaded, graceful JVM fallback otherwise)
    // =========================================================================

    fun init(
        enFd: Int = -1, enOff: Long = 0L, enLen: Long = 0L,
        viFd: Int = -1, viOff: Long = 0L, viLen: Long = 0L,
        koFd: Int = -1, koOff: Long = 0L, koLen: Long = 0L,
        stateDir: String = ""
    ): Long {
        if (isNativeLoaded) {
            return nativeInit(enFd, enOff, enLen, viFd, viOff, viLen, koFd, koOff, koLen, stateDir)
        }
        val id = fallbackNextHandle.getAndIncrement()
        fallbackStates[id] = FallbackState(stateDir)
        return id
    }

    /**
     * Opens uncompressed `fst/{en,vi,ko}.fst` assets via `AssetFileDescriptor` and passes
     * their `(fd, offset, length)` slices to Rust `mmap`, closing descriptors afterward.
     */
    fun initFromAssets(context: Context): Long {
        val stateDir = File(context.filesDir, "jboard_core").apply { mkdirs() }.absolutePath
        var enAfd: AssetFileDescriptor? = null
        var viAfd: AssetFileDescriptor? = null
        var koAfd: AssetFileDescriptor? = null
        try {
            enAfd = runCatching { context.assets.openFd(ASSET_EN_FST) }.getOrNull()
            viAfd = runCatching { context.assets.openFd(ASSET_VI_FST) }.getOrNull()
            koAfd = runCatching { context.assets.openFd(ASSET_KO_FST) }.getOrNull()

            val enFd = enAfd?.parcelFileDescriptor?.fd ?: -1
            val enOff = enAfd?.startOffset ?: 0L
            val enLen = enAfd?.length ?: 0L

            val viFd = viAfd?.parcelFileDescriptor?.fd ?: -1
            val viOff = viAfd?.startOffset ?: 0L
            val viLen = viAfd?.length ?: 0L

            val koFd = koAfd?.parcelFileDescriptor?.fd ?: -1
            val koOff = koAfd?.startOffset ?: 0L
            val koLen = koAfd?.length ?: 0L

            return init(enFd, enOff, enLen, viFd, viOff, viLen, koFd, koOff, koLen, stateDir)
        } finally {
            runCatching { enAfd?.close() }
            runCatching { viAfd?.close() }
            runCatching { koAfd?.close() }
        }
    }

    fun destroy(handle: Long) {
        if (handle == 0L) return
        if (isNativeLoaded) {
            nativeDestroy(handle)
        } else {
            fallbackStates.remove(handle)
        }
    }

    fun updateKeyGrid(
        handle: Long,
        langCode: Int,
        chars: CharArray,
        cx: FloatArray,
        cy: FloatArray,
        kw: Float,
        kh: Float
    ) {
        if (handle == 0L) return
        if (isNativeLoaded) {
            nativeUpdateKeyGrid(handle, langCode, chars, cx, cy, kw, kh)
        } else {
            fallbackStates[handle]?.updateKeyGrid(langCode, chars, cx, cy)
        }
    }

    fun resolveTouch(
        handle: Long,
        langCode: Int,
        prefix: String,
        x: Float,
        y: Float,
        dynamicEnabled: Boolean
    ): Char {
        if (handle == 0L) return '\u0000'
        if (isNativeLoaded) {
            return nativeResolveTouch(handle, langCode, prefix, x, y, dynamicEnabled)
        }
        return fallbackStates[handle]?.resolveTouch(langCode, x, y) ?: '\u0000'
    }

    fun recordAcceptedTouches(
        handle: Long,
        langCode: Int,
        chars: CharArray,
        tx: FloatArray,
        ty: FloatArray
    ) {
        if (handle == 0L) return
        if (isNativeLoaded) {
            nativeRecordAcceptedTouches(handle, langCode, chars, tx, ty)
        } else {
            fallbackStates[handle]?.recordAcceptedTouches(langCode, chars, tx, ty)
        }
    }

    fun resetTouchOffsets(handle: Long) {
        if (handle == 0L) return
        if (isNativeLoaded) {
            nativeResetTouchOffsets(handle)
        } else {
            fallbackStates[handle]?.resetTouchOffsets()
        }
    }

    fun viConfig(
        handle: Long,
        modernIosTone: Boolean,
        wToU: Boolean,
        enPassthrough: Boolean
    ) {
        if (handle == 0L) return
        if (isNativeLoaded) {
            nativeViConfig(handle, modernIosTone, wToU, enPassthrough)
        } else {
            fallbackStates[handle]?.viConfig(modernIosTone, wToU, enPassthrough)
        }
    }

    fun viPush(handle: Long, ch: Char): ViResult {
        if (handle == 0L) return ViResult("", "")
        if (isNativeLoaded) {
            val res = nativeViPush(handle, ch)
            return ViResult(res.getOrElse(0) { "" }, res.getOrElse(1) { "" })
        }
        return fallbackStates[handle]?.viPush(ch) ?: ViResult("", "")
    }

    fun viBackspace(handle: Long): ViResult {
        if (handle == 0L) return ViResult("", "")
        if (isNativeLoaded) {
            val res = nativeViBackspace(handle)
            return ViResult(res.getOrElse(0) { "" }, res.getOrElse(1) { "" })
        }
        return fallbackStates[handle]?.viBackspace() ?: ViResult("", "")
    }

    fun viRebuild(handle: Long, existingWord: String): ViResult {
        if (handle == 0L) return ViResult("", "")
        if (isNativeLoaded) {
            val res = nativeViRebuild(handle, existingWord)
            return ViResult(res.getOrElse(0) { "" }, res.getOrElse(1) { "" })
        }
        return fallbackStates[handle]?.viRebuild(existingWord) ?: ViResult("", "")
    }

    fun viCommitWord(handle: Long): String {
        if (handle == 0L) return ""
        if (isNativeLoaded) {
            return nativeViCommitWord(handle)
        }
        return fallbackStates[handle]?.viCommitWord() ?: ""
    }

    fun viReset(handle: Long) {
        if (handle == 0L) return
        if (isNativeLoaded) {
            nativeViReset(handle)
        } else {
            fallbackStates[handle]?.viReset()
        }
    }

    fun koPush(handle: Long, ch: Char): KoPushResult {
        if (handle == 0L) return KoPushResult("", "", "")
        if (isNativeLoaded) {
            val res = nativeKoPush(handle, ch)
            return KoPushResult(
                committedDelta = res.getOrElse(0) { "" },
                composing = res.getOrElse(1) { "" },
                fullWord = res.getOrElse(2) { "" }
            )
        }
        return fallbackStates[handle]?.koPush(ch) ?: KoPushResult("", "", "")
    }

    fun koBackspace(handle: Long): KoBackspaceResult {
        if (handle == 0L) return KoBackspaceResult("", "", false)
        if (isNativeLoaded) {
            val res = nativeKoBackspace(handle)
            return KoBackspaceResult(
                composing = res.getOrElse(0) { "" },
                fullWord = res.getOrElse(1) { "" },
                handled = res.getOrElse(2) { "0" } == "1"
            )
        }
        return fallbackStates[handle]?.koBackspace() ?: KoBackspaceResult("", "", false)
    }

    fun koFlush(handle: Long): KoFlushResult {
        if (handle == 0L) return KoFlushResult("", "")
        if (isNativeLoaded) {
            val res = nativeKoFlush(handle)
            return KoFlushResult(
                flushedTail = res.getOrElse(0) { "" },
                fullWord = res.getOrElse(1) { "" }
            )
        }
        return fallbackStates[handle]?.koFlush() ?: KoFlushResult("", "")
    }

    fun koReset(handle: Long) {
        if (handle == 0L) return
        if (isNativeLoaded) {
            nativeKoReset(handle)
        } else {
            fallbackStates[handle]?.koReset()
        }
    }

    fun suggest(handle: Long, langCode: Int, prefix: String, limit: Int): List<String> {
        if (handle == 0L || prefix.isEmpty() || limit <= 0) return emptyList()
        if (isNativeLoaded) {
            return nativeSuggest(handle, langCode, prefix, limit).toList()
        }
        return fallbackStates[handle]?.suggest(langCode, prefix, limit) ?: emptyList()
    }

    fun syncShortcuts(handle: Long, json: String) {
        if (handle == 0L) return
        if (isNativeLoaded) {
            nativeSyncShortcuts(handle, json)
        } else {
            fallbackStates[handle]?.syncShortcuts(json)
        }
    }

    fun matchShortcut(
        handle: Long,
        raw: String,
        composed: String,
        triggerIsBoundary: Boolean,
        activeLang: String = "all"
    ): String? {
        if (handle == 0L) return null
        if (isNativeLoaded) {
            return nativeMatchShortcut(handle, raw, composed, triggerIsBoundary, activeLang)
        }
        return fallbackStates[handle]?.matchShortcut(raw, composed, triggerIsBoundary, activeLang)
    }

    // =========================================================================
    // Graceful JVM fallback for host unit tests (when arm64 .so is not loaded)
    // =========================================================================

    private val fallbackNextHandle = AtomicLong(1L)
    private val fallbackStates = ConcurrentHashMap<Long, FallbackState>()

    private data class FallbackShortcut(
        val key: String,
        val phrase: String,
        val instant: Boolean,
        val lang: String = "all"
    )

    private fun normalizeShortcutLang(lang: String?): String {
        val trimmed = lang?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (trimmed.isEmpty() || trimmed == "all") return "all"
        return when (trimmed) {
            "vi", "vi_vn", "vi-vn" -> "vi"
            "en", "en_us", "en-us" -> "en"
            "ko", "ko_kr", "ko-kr" -> "ko"
            else -> trimmed
        }
    }
    private data class FallbackPersonalWord(val word: String, val lang: String, val freq: Long)
    private data class FallbackGrid(val chars: CharArray, val cx: FloatArray, val cy: FloatArray)

    private class FallbackState(@Suppress("unused") val stateDir: String) {
        private val grids = HashMap<Int, FallbackGrid>()
        private val touchCounts = HashMap<Int, Int>()

        private var viModernIosTone: Boolean = true
        private var viWToU: Boolean = true
        private var viEnPassthrough: Boolean = true
        private val viRaw = StringBuilder()
        private val viComposed = StringBuilder()

        private val koWord = StringBuilder()
        private var koComposing: String = ""

        private var globalInstantExpand: Boolean = false
        private val shortcuts = HashMap<String, FallbackShortcut>()
        private val personalWords = ArrayList<FallbackPersonalWord>()

        @Synchronized
        fun updateKeyGrid(langCode: Int, chars: CharArray, cx: FloatArray, cy: FloatArray) {
            val n = minOf(chars.size, cx.size, cy.size)
            if (n <= 0) return
            grids[langCode] = FallbackGrid(
                chars.copyOf(n),
                cx.copyOf(n),
                cy.copyOf(n)
            )
        }

        @Synchronized
        fun resolveTouch(langCode: Int, x: Float, y: Float): Char {
            val grid = grids[langCode] ?: return '\u0000'
            var bestIdx = -1
            var bestDistSq = Float.POSITIVE_INFINITY
            for (i in grid.chars.indices) {
                val dx = x - grid.cx[i]
                val dy = y - grid.cy[i]
                val d2 = dx * dx + dy * dy
                if (d2 < bestDistSq) {
                    bestDistSq = d2
                    bestIdx = i
                }
            }
            return if (bestIdx >= 0) grid.chars[bestIdx] else '\u0000'
        }

        @Synchronized
        fun recordAcceptedTouches(langCode: Int, chars: CharArray, tx: FloatArray, ty: FloatArray) {
            val n = minOf(chars.size, tx.size, ty.size)
            if (n > 0) {
                touchCounts[langCode] = (touchCounts[langCode] ?: 0) + n
            }
        }

        @Synchronized
        fun resetTouchOffsets() {
            touchCounts.clear()
        }

        @Synchronized
        fun viConfig(modernIosTone: Boolean, wToU: Boolean, enPassthrough: Boolean) {
            viModernIosTone = modernIosTone
            viWToU = wToU
            viEnPassthrough = enPassthrough
        }

        @Synchronized
        fun viPush(ch: Char): ViResult {
            viRaw.append(ch)
            if (viWToU && viRaw.length == 1 && (ch == 'w' || ch == 'W')) {
                viComposed.append(if (ch == 'W') 'Ư' else 'ư')
            } else if (viWToU && viRaw.toString().equals("ww", ignoreCase = true)) {
                viComposed.clear()
                viComposed.append(if (viRaw[0].isUpperCase()) 'W' else 'w')
            } else {
                viComposed.append(ch)
            }
            return ViResult(viComposed.toString(), viRaw.toString())
        }

        @Synchronized
        fun viBackspace(): ViResult {
            if (viComposed.isNotEmpty()) {
                viComposed.deleteCharAt(viComposed.length - 1)
            }
            if (viRaw.isNotEmpty()) {
                viRaw.deleteCharAt(viRaw.length - 1)
            }
            return ViResult(viComposed.toString(), viRaw.toString())
        }

        @Synchronized
        fun viRebuild(existingWord: String): ViResult {
            viRaw.clear()
            viComposed.clear()
            viRaw.append(existingWord)
            viComposed.append(existingWord)
            return ViResult(viComposed.toString(), viRaw.toString())
        }

        @Synchronized
        fun viCommitWord(): String {
            val committed = viComposed.toString()
            viReset()
            return committed
        }

        @Synchronized
        fun viReset() {
            viRaw.clear()
            viComposed.clear()
        }

        @Synchronized
        fun koPush(ch: Char): KoPushResult {
            val delta = koComposing
            if (delta.isNotEmpty()) {
                koWord.append(delta)
            }
            koComposing = ch.toString()
            return KoPushResult(delta, koComposing, koWord.toString() + koComposing)
        }

        @Synchronized
        fun koBackspace(): KoBackspaceResult {
            if (koComposing.isNotEmpty()) {
                koComposing = ""
                return KoBackspaceResult("", koWord.toString(), true)
            }
            if (koWord.isNotEmpty()) {
                koWord.deleteCharAt(koWord.length - 1)
                return KoBackspaceResult("", koWord.toString(), true)
            }
            return KoBackspaceResult("", "", false)
        }

        @Synchronized
        fun koFlush(): KoFlushResult {
            val tail = koComposing
            if (tail.isNotEmpty()) {
                koWord.append(tail)
                koComposing = ""
            }
            val full = koWord.toString()
            koWord.clear()
            return KoFlushResult(tail, full)
        }

        @Synchronized
        fun koReset() {
            koWord.clear()
            koComposing = ""
        }

        @Synchronized
        fun syncShortcuts(json: String) {
            runCatching {
                val root = JSONObject(json)
                globalInstantExpand = root.optBoolean("globalInstantExpand", false)
                shortcuts.clear()
                val arr = root.optJSONArray("shortcuts")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val key = obj.optString("key").trim().lowercase(Locale.ROOT)
                        val phrase = obj.optString("phrase")
                        val instant = obj.optBoolean("instant", false)
                        val lang = normalizeShortcutLang(obj.optString("lang", "all"))
                        if (key.isNotEmpty() && phrase.isNotEmpty()) {
                            shortcuts[key] = FallbackShortcut(key, phrase, instant, lang)
                        }
                    }
                }
                personalWords.clear()
                val pwArr = root.optJSONArray("personalWords")
                if (pwArr != null) {
                    for (i in 0 until pwArr.length()) {
                        val obj = pwArr.optJSONObject(i) ?: continue
                        val word = obj.optString("word").trim()
                        val lang = obj.optString("lang", "").trim().lowercase(Locale.ROOT)
                        val freq = obj.optLong("freq", 255L)
                        if (word.isNotEmpty()) {
                            personalWords.add(FallbackPersonalWord(word, lang, freq))
                        }
                    }
                }
            }
        }

        @Synchronized
        fun matchShortcut(
            raw: String,
            composed: String,
            triggerIsBoundary: Boolean,
            activeLang: String = "all"
        ): String? {
            val rawKey = raw.trim().lowercase(Locale.ROOT)
            val compKey = composed.trim().lowercase(Locale.ROOT)
            val entry = (if (rawKey.isNotEmpty()) shortcuts[rawKey] else null)
                ?: (if (compKey.isNotEmpty()) shortcuts[compKey] else null)
                ?: return null
            val normActive = normalizeShortcutLang(activeLang)
            if (entry.lang != "all" && normActive != "all" && entry.lang != normActive) {
                return null
            }
            return if (triggerIsBoundary || globalInstantExpand || entry.instant) {
                entry.phrase
            } else {
                null
            }
        }

        @Synchronized
        fun suggest(langCode: Int, prefix: String, limit: Int): List<String> {
            val langTag = when (langCode) {
                LANG_VI -> "vi"
                LANG_KO -> "ko"
                else -> "en"
            }
            val lower = prefix.lowercase(Locale.ROOT)
            return personalWords
                .asSequence()
                .filter { (it.lang.isEmpty() || it.lang == langTag) && it.word.lowercase(Locale.ROOT).startsWith(lower) }
                .sortedByDescending { it.freq }
                .map { it.word }
                .distinct()
                .take(limit)
                .toList()
        }
    }
}
