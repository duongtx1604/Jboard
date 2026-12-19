package com.jboard.keyboard.core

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
    const val ASSET_VI_FOLDED_FST: String = "fst/vi_folded.fst"
    const val ASSET_KO_JAMO_FST: String = "fst/ko_jamo.fst"
    const val ASSET_VI_NGRAMS_FST: String = "fst/vi_ngrams.fst"
    const val ASSET_KO_NGRAMS_FST: String = "fst/ko_ngrams.fst"
    const val ASSET_EN_NGRAMS_FST: String = "fst/en_ngrams.fst"
    const val ASSET_EN_MISSPELLINGS_FST: String = "fst/en_misspellings.fst"
    const val ASSET_KO_SPACING_FST: String = "fst/ko_spacing.fst"
    const val ASSET_KO_HANJA_FST: String = "fst/ko_hanja.fst"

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
    external fun nativeInitExtraFsts(
        handle: Long,
        viFoldedFd: Int, viFoldedOff: Long, viFoldedLen: Long,
        koJamoFd: Int, koJamoOff: Long, koJamoLen: Long,
        viNgramFd: Int, viNgramOff: Long, viNgramLen: Long,
        koNgramFd: Int, koNgramOff: Long, koNgramLen: Long
    )

    @JvmStatic
    external fun nativeInitExtraFstsV2(
        handle: Long,
        enNgramFd: Int, enNgramOff: Long, enNgramLen: Long,
        enMisspellingsFd: Int, enMisspellingsOff: Long, enMisspellingsLen: Long,
        koSpacingFd: Int, koSpacingOff: Long, koSpacingLen: Long,
        koHanjaFd: Int, koHanjaOff: Long, koHanjaLen: Long
    )

    @JvmStatic
    external fun nativeDestroy(handle: Long)

    @JvmStatic
    external fun nativeReloadPersonalNgrams(handle: Long): Boolean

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
    external fun nativeViInputMethod(
        handle: Long,
        isVni: Boolean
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
    external fun nativeKoConfig(
        handle: Long,
        doubleTapTense: Boolean,
        hanjaEnabled: Boolean
    )

    @JvmStatic
    external fun nativeSuggestHanja(
        handle: Long,
        hangul: String,
        limit: Int
    ): Array<String>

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
    external fun nativeSuggestInContext(
        handle: Long,
        langCode: Int,
        prev2: String,
        prev1: String,
        prefix: String,
        limit: Int
    ): Array<String>

    @JvmStatic
    external fun nativePredictNext(
        handle: Long,
        langCode: Int,
        prev2: String,
        prev1: String,
        limit: Int
    ): Array<String>

    @JvmStatic
    external fun nativeRecordCommittedWord(
        handle: Long,
        langCode: Int,
        prevWord: String,
        word: String
    )

    @JvmStatic
    external fun nativeRecordCommittedContext(
        handle: Long,
        langCode: Int,
        prev2: String,
        prev1: String,
        word: String
    )

    @JvmStatic
    external fun nativeBlockSuggestion(
        handle: Long,
        langCode: Int,
        word: String
    )

    @JvmStatic
    external fun nativeListBlockedSuggestions(
        handle: Long,
        langCode: Int
    ): Array<String>

    @JvmStatic
    external fun nativeUnblockSuggestion(
        handle: Long,
        langCode: Int,
        word: String
    ): Boolean

    @JvmStatic
    external fun nativeSetBilingualEnVi(
        handle: Long,
        enabled: Boolean
    )

    @JvmStatic
    external fun nativeSyncShortcuts(handle: Long, json: String)

    @JvmStatic
    external fun nativeIsKnownWord(
        handle: Long,
        langCode: Int,
        word: String
    ): Boolean

    @JvmStatic
    external fun nativeMatchShortcut(
        handle: Long,
        raw: String,
        composed: String,
        triggerIsBoundary: Boolean,
        activeLang: String
    ): String?

    @JvmStatic
    external fun nativeMatchShortcutBilateral(
        handle: Long,
        langCode: Int,
        raw: String,
        composed: String,
        beforeCursor: String,
        afterCursor: String,
        triggerIsBoundary: Boolean
    ): String?

    @JvmStatic
    external fun nativeAutocorrectWord(
        handle: Long,
        langCode: Int,
        prev2: String,
        prev1: String,
        typedWord: String,
        rawWord: String,
        touchX: FloatArray?,
        touchY: FloatArray?
    ): String?

    @JvmStatic
    external fun nativeDecodeGlide(
        handle: Long,
        langCode: Int,
        xs: FloatArray,
        ys: FloatArray,
        maxItems: Int
    ): Array<String>

    @JvmStatic
    external fun nativeDecodeGlideInContext(
        handle: Long,
        langCode: Int,
        prev1: String,
        xs: FloatArray,
        ys: FloatArray,
        maxItems: Int
    ): Array<String>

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

    fun initExtraFsts(
        handle: Long,
        viFoldedFd: Int = -1, viFoldedOff: Long = 0L, viFoldedLen: Long = 0L,
        koJamoFd: Int = -1, koJamoOff: Long = 0L, koJamoLen: Long = 0L,
        viNgramFd: Int = -1, viNgramOff: Long = 0L, viNgramLen: Long = 0L,
        koNgramFd: Int = -1, koNgramOff: Long = 0L, koNgramLen: Long = 0L
    ) {
        if (handle == 0L) return
        if (isNativeLoaded) {
            nativeInitExtraFsts(
                handle,
                viFoldedFd, viFoldedOff, viFoldedLen,
                koJamoFd, koJamoOff, koJamoLen,
                viNgramFd, viNgramOff, viNgramLen,
                koNgramFd, koNgramOff, koNgramLen
            )
        }
    }

    fun initExtraFstsV2(
        handle: Long,
        enNgramFd: Int = -1, enNgramOff: Long = 0L, enNgramLen: Long = 0L,
        enMisspellingsFd: Int = -1, enMisspellingsOff: Long = 0L, enMisspellingsLen: Long = 0L,
        koSpacingFd: Int = -1, koSpacingOff: Long = 0L, koSpacingLen: Long = 0L,
        koHanjaFd: Int = -1, koHanjaOff: Long = 0L, koHanjaLen: Long = 0L
    ) {
        if (handle == 0L) return
        if (isNativeLoaded) {
            nativeInitExtraFstsV2(
                handle,
                enNgramFd, enNgramOff, enNgramLen,
                enMisspellingsFd, enMisspellingsOff, enMisspellingsLen,
                koSpacingFd, koSpacingOff, koSpacingLen,
                koHanjaFd, koHanjaOff, koHanjaLen
            )
        }
    }

    /**
     * Opens uncompressed `fst/{en,vi,ko,vi_folded,ko_jamo,vi_ngrams,ko_ngrams,en_ngrams,en_misspellings,ko_spacing,ko_hanja}.fst`
     * assets via `AssetFileDescriptor` and passes their `(fd, offset, length)` slices to Rust `mmap`,
     * closing descriptors afterward.
     */
    fun initFromAssets(context: Context): Long {
        val stateDir = File(context.filesDir, "jboard_core").apply { mkdirs() }.absolutePath
        var enAfd: AssetFileDescriptor? = null
        var viAfd: AssetFileDescriptor? = null
        var koAfd: AssetFileDescriptor? = null
        var viFoldedAfd: AssetFileDescriptor? = null
        var koJamoAfd: AssetFileDescriptor? = null
        var viNgramAfd: AssetFileDescriptor? = null
        var koNgramAfd: AssetFileDescriptor? = null
        var enNgramAfd: AssetFileDescriptor? = null
        var enMisspellingsAfd: AssetFileDescriptor? = null
        var koSpacingAfd: AssetFileDescriptor? = null
        var koHanjaAfd: AssetFileDescriptor? = null
        try {
            enAfd = runCatching { context.assets.openFd(ASSET_EN_FST) }.getOrNull()
            viAfd = runCatching { context.assets.openFd(ASSET_VI_FST) }.getOrNull()
            koAfd = runCatching { context.assets.openFd(ASSET_KO_FST) }.getOrNull()
            viFoldedAfd = runCatching { context.assets.openFd(ASSET_VI_FOLDED_FST) }.getOrNull()
            koJamoAfd = runCatching { context.assets.openFd(ASSET_KO_JAMO_FST) }.getOrNull()
            viNgramAfd = runCatching { context.assets.openFd(ASSET_VI_NGRAMS_FST) }.getOrNull()
            koNgramAfd = runCatching { context.assets.openFd(ASSET_KO_NGRAMS_FST) }.getOrNull()
            enNgramAfd = runCatching { context.assets.openFd(ASSET_EN_NGRAMS_FST) }.getOrNull()
            enMisspellingsAfd = runCatching { context.assets.openFd(ASSET_EN_MISSPELLINGS_FST) }.getOrNull()
            koSpacingAfd = runCatching { context.assets.openFd(ASSET_KO_SPACING_FST) }.getOrNull()
            koHanjaAfd = runCatching { context.assets.openFd(ASSET_KO_HANJA_FST) }.getOrNull()

            val enFd = enAfd?.parcelFileDescriptor?.fd ?: -1
            val enOff = enAfd?.startOffset ?: 0L
            val enLen = enAfd?.length ?: 0L

            val viFd = viAfd?.parcelFileDescriptor?.fd ?: -1
            val viOff = viAfd?.startOffset ?: 0L
            val viLen = viAfd?.length ?: 0L

            val koFd = koAfd?.parcelFileDescriptor?.fd ?: -1
            val koOff = koAfd?.startOffset ?: 0L
            val koLen = koAfd?.length ?: 0L

            val handle = init(enFd, enOff, enLen, viFd, viOff, viLen, koFd, koOff, koLen, stateDir)
            if (handle != 0L) {
                initExtraFsts(
                    handle = handle,
                    viFoldedFd = viFoldedAfd?.parcelFileDescriptor?.fd ?: -1,
                    viFoldedOff = viFoldedAfd?.startOffset ?: 0L,
                    viFoldedLen = viFoldedAfd?.length ?: 0L,
                    koJamoFd = koJamoAfd?.parcelFileDescriptor?.fd ?: -1,
                    koJamoOff = koJamoAfd?.startOffset ?: 0L,
                    koJamoLen = koJamoAfd?.length ?: 0L,
                    viNgramFd = viNgramAfd?.parcelFileDescriptor?.fd ?: -1,
                    viNgramOff = viNgramAfd?.startOffset ?: 0L,
                    viNgramLen = viNgramAfd?.length ?: 0L,
                    koNgramFd = koNgramAfd?.parcelFileDescriptor?.fd ?: -1,
                    koNgramOff = koNgramAfd?.startOffset ?: 0L,
                    koNgramLen = koNgramAfd?.length ?: 0L
                )
                initExtraFstsV2(
                    handle = handle,
                    enNgramFd = enNgramAfd?.parcelFileDescriptor?.fd ?: -1,
                    enNgramOff = enNgramAfd?.startOffset ?: 0L,
                    enNgramLen = enNgramAfd?.length ?: 0L,
                    enMisspellingsFd = enMisspellingsAfd?.parcelFileDescriptor?.fd ?: -1,
                    enMisspellingsOff = enMisspellingsAfd?.startOffset ?: 0L,
                    enMisspellingsLen = enMisspellingsAfd?.length ?: 0L,
                    koSpacingFd = koSpacingAfd?.parcelFileDescriptor?.fd ?: -1,
                    koSpacingOff = koSpacingAfd?.startOffset ?: 0L,
                    koSpacingLen = koSpacingAfd?.length ?: 0L,
                    koHanjaFd = koHanjaAfd?.parcelFileDescriptor?.fd ?: -1,
                    koHanjaOff = koHanjaAfd?.startOffset ?: 0L,
                    koHanjaLen = koHanjaAfd?.length ?: 0L
                )
            }
            return handle
        } finally {
            runCatching { enAfd?.close() }
            runCatching { viAfd?.close() }
            runCatching { koAfd?.close() }
            runCatching { viFoldedAfd?.close() }
            runCatching { koJamoAfd?.close() }
            runCatching { viNgramAfd?.close() }
            runCatching { koNgramAfd?.close() }
            runCatching { enNgramAfd?.close() }
            runCatching { enMisspellingsAfd?.close() }
            runCatching { koSpacingAfd?.close() }
            runCatching { koHanjaAfd?.close() }
        }
    }

    private val sharedHandleLock = Any()
    @Volatile
    private var activeImeHandle: Long = 0L
    @Volatile
    private var processSharedHandle: Long = 0L

    /** Registers the active IME service's handle so DictionaryEngine / SpellChecker share its mmaps. */
    fun registerActiveHandle(handle: Long) {
        if (handle != 0L) {
            activeImeHandle = handle
        }
    }

    /** Unregisters the IME service's handle when the service is destroyed. */
    fun unregisterActiveHandle(handle: Long) {
        if (activeImeHandle == handle) {
            activeImeHandle = 0L
        }
    }

    /**
     * Returns the active IME handle if present, otherwise lazily initializes a process-wide
     * handle from assets so standalone services (like `JboardSpellCheckerService`) reuse a
     * single mmap'd Rust core without inflating JVM dictionaries.
     */
    fun sharedHandle(context: Context): Long {
        val active = activeImeHandle
        if (active != 0L) return active
        val existing = processSharedHandle
        if (existing != 0L) return existing
        return synchronized(sharedHandleLock) {
            val active2 = activeImeHandle
            if (active2 != 0L) return@synchronized active2
            if (processSharedHandle != 0L) return@synchronized processSharedHandle
            val appCtx = context.applicationContext ?: context
            val h = if (isNativeLoaded) {
                initFromAssets(appCtx)
            } else {
                val stateDir = File(appCtx.filesDir, "jboard_core").apply { mkdirs() }.absolutePath
                init(stateDir = stateDir)
            }
            processSharedHandle = h
            h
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

    fun reloadPersonalNgrams(handle: Long): Boolean {
        if (handle == 0L) return false
        if (isNativeLoaded) {
            return nativeReloadPersonalNgrams(handle)
        }
        return fallbackStates.containsKey(handle)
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

    fun viInputMethod(handle: Long, isVni: Boolean) {
        if (handle == 0L) return
        if (isNativeLoaded) {
            nativeViInputMethod(handle, isVni)
        } else {
            fallbackStates[handle]?.viInputMethod(isVni)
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

    fun setKoConfig(
        handle: Long,
        doubleTapTense: Boolean,
        hanjaEnabled: Boolean
    ) {
        if (handle == 0L) return
        if (isNativeLoaded) {
            nativeKoConfig(handle, doubleTapTense, hanjaEnabled)
        } else {
            fallbackStates[handle]?.setKoConfig(doubleTapTense, hanjaEnabled)
        }
    }

    fun suggestHanja(
        handle: Long,
        hangul: String,
        limit: Int = 3
    ): List<String> {
        if (handle == 0L || hangul.isBlank() || limit <= 0) return emptyList()
        if (isNativeLoaded) {
            return nativeSuggestHanja(handle, hangul, limit).toList()
        }
        return fallbackStates[handle]?.suggestHanja(hangul, limit) ?: emptyList()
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

    fun suggestInContext(
        handle: Long,
        langCode: Int,
        prev2: String,
        prev1: String,
        prefix: String,
        limit: Int
    ): List<String> {
        if (handle == 0L || prefix.isEmpty() || limit <= 0) return emptyList()
        if (isNativeLoaded) {
            return nativeSuggestInContext(handle, langCode, prev2, prev1, prefix, limit).toList()
        }
        return fallbackStates[handle]?.suggestInContext(langCode, prev2, prev1, prefix, limit) ?: emptyList()
    }

    fun predictNext(
        handle: Long,
        langCode: Int,
        prev2: String,
        prev1: String,
        limit: Int
    ): List<String> {
        if (handle == 0L || limit <= 0) return emptyList()
        if (isNativeLoaded) {
            return nativePredictNext(handle, langCode, prev2, prev1, limit).toList()
        }
        return fallbackStates[handle]?.predictNext(langCode, prev2, prev1, limit) ?: emptyList()
    }

    fun recordCommittedWord(
        handle: Long,
        langCode: Int,
        prevWord: String,
        word: String
    ) {
        if (handle == 0L || word.isBlank()) return
        if (isNativeLoaded) {
            nativeRecordCommittedWord(handle, langCode, prevWord, word)
        } else {
            fallbackStates[handle]?.recordCommittedContext(langCode, "", prevWord, word)
        }
    }

    fun recordCommittedContext(
        handle: Long,
        langCode: Int,
        prev2: String,
        prev1: String,
        word: String
    ) {
        if (handle == 0L || word.isBlank()) return
        if (isNativeLoaded) {
            nativeRecordCommittedContext(handle, langCode, prev2, prev1, word)
        } else {
            fallbackStates[handle]?.recordCommittedContext(langCode, prev2, prev1, word)
        }
    }

    fun blockSuggestion(
        handle: Long,
        langCode: Int,
        word: String
    ) {
        if (handle == 0L || word.isBlank()) return
        if (isNativeLoaded) {
            nativeBlockSuggestion(handle, langCode, word)
        } else {
            fallbackStates[handle]?.blockSuggestion(langCode, word)
        }
    }

    fun listBlockedSuggestions(
        handle: Long,
        langCode: Int
    ): List<String> {
        if (handle == 0L) return emptyList()
        if (isNativeLoaded) {
            return nativeListBlockedSuggestions(handle, langCode).toList()
        }
        return fallbackStates[handle]?.listBlockedSuggestions(langCode) ?: emptyList()
    }

    fun unblockSuggestion(
        handle: Long,
        langCode: Int,
        word: String
    ): Boolean {
        if (handle == 0L || word.isBlank()) return false
        if (isNativeLoaded) {
            return nativeUnblockSuggestion(handle, langCode, word)
        }
        return fallbackStates[handle]?.unblockSuggestion(langCode, word) ?: false
    }

    fun setBilingualEnVi(handle: Long, enabled: Boolean) {
        if (handle == 0L) return
        if (isNativeLoaded) {
            nativeSetBilingualEnVi(handle, enabled)
        } else {
            fallbackStates[handle]?.setBilingualEnVi(enabled)
        }
    }

    fun syncShortcuts(handle: Long, json: String) {
        if (handle == 0L) return
        if (isNativeLoaded) {
            nativeSyncShortcuts(handle, json)
        } else {
            fallbackStates[handle]?.syncShortcuts(json)
        }
    }

    fun isKnownWord(handle: Long, langCode: Int, word: String): Boolean {
        if (handle == 0L || word.isBlank()) return false
        if (isNativeLoaded) {
            return nativeIsKnownWord(handle, langCode, word)
        }
        return fallbackStates[handle]?.isKnownWord(langCode, word) ?: false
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

    fun matchShortcutBilateral(
        handle: Long,
        langCode: Int,
        raw: String,
        composed: String,
        beforeCursor: String,
        afterCursor: String,
        triggerIsBoundary: Boolean
    ): String? {
        if (handle == 0L) return null
        if (isNativeLoaded) {
            return nativeMatchShortcutBilateral(
                handle,
                langCode,
                raw,
                composed,
                beforeCursor,
                afterCursor,
                triggerIsBoundary
            )
        }
        return fallbackStates[handle]?.matchShortcutBilateral(
            langCode,
            raw,
            composed,
            beforeCursor,
            afterCursor,
            triggerIsBoundary
        )
    }

    fun autocorrectWord(
        handle: Long,
        langCode: Int,
        prev2: String,
        prev1: String,
        typedWord: String,
        rawWord: String = typedWord,
        touchX: FloatArray? = null,
        touchY: FloatArray? = null
    ): String? {
        if (handle == 0L || typedWord.isBlank()) return null
        if (isNativeLoaded) {
            return nativeAutocorrectWord(handle, langCode, prev2, prev1, typedWord, rawWord, touchX, touchY)
        }
        return fallbackStates[handle]?.autocorrectWord(langCode, prev2, prev1, typedWord, rawWord)
    }

    fun decodeGlide(
        handle: Long,
        langCode: Int,
        xs: FloatArray,
        ys: FloatArray,
        maxItems: Int = 3
    ): List<String> {
        if (handle == 0L || xs.size < 2 || ys.size < 2 || maxItems <= 0) return emptyList()
        val n = minOf(xs.size, ys.size)
        val safeXs = if (xs.size == n) xs else xs.copyOf(n)
        val safeYs = if (ys.size == n) ys else ys.copyOf(n)
        if (isNativeLoaded) {
            return nativeDecodeGlide(handle, langCode, safeXs, safeYs, maxItems).toList()
        }
        return fallbackStates[handle]?.decodeGlide(langCode, safeXs, safeYs, maxItems) ?: emptyList()
    }

    fun decodeGlideInContext(
        handle: Long,
        langCode: Int,
        prev1: String,
        xs: FloatArray,
        ys: FloatArray,
        maxItems: Int = 3
    ): List<String> {
        if (handle == 0L || xs.size < 2 || ys.size < 2 || maxItems <= 0) return emptyList()
        val n = minOf(xs.size, ys.size)
        val safeXs = if (xs.size == n) xs else xs.copyOf(n)
        val safeYs = if (ys.size == n) ys else ys.copyOf(n)
        if (isNativeLoaded) {
            return nativeDecodeGlideInContext(handle, langCode, prev1, safeXs, safeYs, maxItems).toList()
        }
        return fallbackStates[handle]?.decodeGlideInContext(langCode, prev1, safeXs, safeYs, maxItems) ?: emptyList()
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
        private var viIsVni: Boolean = false
        private var bilingualEnVi: Boolean = false
        private val viRaw = StringBuilder()
        private val viComposed = StringBuilder()

        private val koWord = StringBuilder()
        private var koComposing: String = ""
        private var koDoubleTapTense: Boolean = false
        private var koHanjaEnabled: Boolean = true

        private var globalInstantExpand: Boolean = false
        private val shortcuts = HashMap<String, FallbackShortcut>()
        private val personalWords = ArrayList<FallbackPersonalWord>()
        private val personalBigrams = HashMap<Int, HashMap<String, HashMap<String, Int>>>()
        private val blockedWords = HashMap<Int, HashSet<String>>()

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
        fun viInputMethod(isVni: Boolean) {
            viIsVni = isVni
        }

        @Synchronized
        fun setBilingualEnVi(enabled: Boolean) {
            bilingualEnVi = enabled
        }

        @Synchronized
        fun viPush(ch: Char): ViResult {
            viRaw.append(ch)
            if (viIsVni) {
                val applied = applyFallbackVniMark(ch)
                if (!applied) {
                    viComposed.append(ch)
                }
            } else if (viWToU && viRaw.length == 1 && (ch == 'w' || ch == 'W')) {
                viComposed.append(if (ch == 'W') 'Ư' else 'ư')
            } else if (viWToU && viRaw.toString().equals("ww", ignoreCase = true)) {
                viComposed.clear()
                viComposed.append(if (viRaw[0].isUpperCase()) 'W' else 'w')
            } else {
                viComposed.append(ch)
            }
            return ViResult(viComposed.toString(), viRaw.toString())
        }

        private fun applyFallbackVniMark(ch: Char): Boolean {
            if (viComposed.isEmpty() || ch !in '1'..'9') return false
            val lastIdx = viComposed.length - 1
            val last = viComposed[lastIdx]
            val mapped: Char? = when (ch) {
                '1' -> when (last) {
                    'a' -> 'á'; 'A' -> 'Á'; 'e' -> 'é'; 'E' -> 'É'; 'i' -> 'í'; 'I' -> 'Í'
                    'o' -> 'ó'; 'O' -> 'Ó'; 'u' -> 'ú'; 'U' -> 'Ú'; 'y' -> 'ý'; 'Y' -> 'Ý'
                    'â' -> 'ấ'; 'ê' -> 'ế'; 'ô' -> 'ố'; 'ơ' -> 'ớ'; 'ư' -> 'ứ'; 'ă' -> 'ắ'
                    else -> null
                }
                '2' -> when (last) {
                    'a' -> 'à'; 'A' -> 'À'; 'e' -> 'è'; 'E' -> 'È'; 'i' -> 'ì'; 'I' -> 'Ì'
                    'o' -> 'ò'; 'O' -> 'Ò'; 'u' -> 'ù'; 'U' -> 'Ù'; 'y' -> 'ỳ'; 'Y' -> 'Ỳ'
                    'â' -> 'ầ'; 'ê' -> 'ề'; 'ô' -> 'ồ'; 'ơ' -> 'ờ'; 'ư' -> 'ừ'; 'ă' -> 'ằ'
                    else -> null
                }
                '6' -> when (last) {
                    'a' -> 'â'; 'A' -> 'Â'; 'e' -> 'ê'; 'E' -> 'Ê'; 'o' -> 'ô'; 'O' -> 'Ô'
                    else -> null
                }
                '7' -> when (last) {
                    'o' -> 'ơ'; 'O' -> 'Ơ'; 'u' -> 'ư'; 'U' -> 'Ư'
                    else -> null
                }
                '8' -> when (last) {
                    'a' -> 'ă'; 'A' -> 'Ă'
                    else -> null
                }
                '9' -> when (last) {
                    'd' -> 'đ'; 'D' -> 'Đ'
                    else -> null
                }
                else -> null
            }
            if (mapped != null) {
                viComposed.setCharAt(lastIdx, mapped)
                return true
            }
            return false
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
        fun setKoConfig(doubleTapTense: Boolean, hanjaEnabled: Boolean) {
            koDoubleTapTense = doubleTapTense
            koHanjaEnabled = hanjaEnabled
        }

        @Synchronized
        fun suggestHanja(hangul: String, limit: Int): List<String> {
            if (!koHanjaEnabled || limit <= 0) return emptyList()
            val key = hangul.trim()
            if (key.isEmpty()) return emptyList()
            val list = FALLBACK_KO_HANJA[key] ?: return emptyList()
            return list.filterNot { isBlocked(LANG_KO, it) }.take(limit)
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
        fun isKnownWord(langCode: Int, word: String): Boolean {
            val trimmed = word.trim()
            if (trimmed.isEmpty()) return false
            val langTag = when (langCode) {
                LANG_VI -> "vi"
                LANG_KO -> "ko"
                else -> "en"
            }
            val lower = trimmed.lowercase(if (langCode == LANG_VI) Locale("vi", "VN") else Locale.ROOT)
            val builtIn = when (langCode) {
                LANG_VI -> FALLBACK_VI_KNOWN_WORDS
                LANG_KO -> FALLBACK_KO_KNOWN_WORDS
                else -> FALLBACK_EN_KNOWN_WORDS
            }
            if (lower in builtIn) return true
            if (personalWords.any { pw ->
                    (pw.lang.isEmpty() || pw.lang.equals(langTag, ignoreCase = true)) &&
                        pw.word.trim().equals(trimmed, ignoreCase = true)
                }
            ) {
                return true
            }
            if (langCode == LANG_VI && bilingualEnVi) {
                val enLower = trimmed.lowercase(Locale.ROOT)
                if (enLower in FALLBACK_EN_KNOWN_WORDS) return true
                if (personalWords.any { pw ->
                        (pw.lang.isEmpty() || pw.lang.equals("en", ignoreCase = true)) &&
                            pw.word.trim().equals(trimmed, ignoreCase = true)
                    }
                ) {
                    return true
                }
            }
            return false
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
        fun matchShortcutBilateral(
            langCode: Int,
            raw: String,
            composed: String,
            beforeCursor: String,
            afterCursor: String,
            triggerIsBoundary: Boolean
        ): String? {
            val textBeforeToken = when {
                composed.isNotEmpty() && beforeCursor.endsWith(composed) ->
                    beforeCursor.substring(0, beforeCursor.length - composed.length)
                raw.isNotEmpty() && beforeCursor.endsWith(raw) ->
                    beforeCursor.substring(0, beforeCursor.length - raw.length)
                else -> beforeCursor
            }
            if (!isValidShortcutLeftBoundary(textBeforeToken) || !isValidShortcutRightBoundary(afterCursor)) {
                return null
            }
            val activeLang = when (langCode) {
                LANG_VI -> "vi"
                LANG_KO -> "ko"
                else -> "en"
            }
            return matchShortcut(raw, composed, triggerIsBoundary, activeLang)
        }

        private fun isValidShortcutLeftBoundary(textBeforeToken: String): Boolean {
            if (textBeforeToken.isEmpty()) return true
            val prev = textBeforeToken.last()
            if (prev.isWhitespace() || prev == '\u00A0' || prev == '\u200B') return true
            if (prev in LEFT_OPENING_DELIMITERS) return true
            if (prev == '"' || prev == '\'') {
                if (textBeforeToken.length == 1) return true
                val beforeQuote = textBeforeToken[textBeforeToken.length - 2]
                return beforeQuote.isWhitespace() ||
                    beforeQuote == '\u00A0' ||
                    beforeQuote == '\u200B' ||
                    beforeQuote in LEFT_OPENING_DELIMITERS
            }
            return false
        }

        private fun isValidShortcutRightBoundary(textAfterToken: String): Boolean {
            if (textAfterToken.isEmpty()) return true
            val next = textAfterToken.first()
            if (next.isWhitespace() || next == '\u00A0' || next == '\u200B') return true
            if (next.isLetterOrDigit()) return false
            if (next in RIGHT_JOINERS || next in '\u0300'..'\u036F') return false
            return true
        }

        @Synchronized
        fun blockSuggestion(langCode: Int, word: String) {
            val norm = word.trim().lowercase(Locale.ROOT)
            if (norm.isEmpty()) return
            blockedWords.getOrPut(langCode) { HashSet() }.add(norm)
            personalBigrams[langCode]?.values?.forEach { it.remove(norm) }
        }

        @Synchronized
        fun listBlockedSuggestions(langCode: Int): List<String> =
            blockedWords[langCode]?.sorted() ?: emptyList()

        @Synchronized
        fun unblockSuggestion(langCode: Int, word: String): Boolean {
            val norm = word.trim().lowercase(Locale.ROOT)
            if (norm.isEmpty()) return false
            return blockedWords[langCode]?.remove(norm) == true
        }

        private fun isBlocked(langCode: Int, word: String): Boolean =
            blockedWords[langCode]?.contains(word.trim().lowercase(Locale.ROOT)) == true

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
                .filter {
                    val langMatches = it.lang.isEmpty() ||
                        it.lang == langTag ||
                        (bilingualEnVi && langCode == LANG_VI && it.lang == "en")
                    !isBlocked(langCode, it.word) && langMatches && it.word.lowercase(Locale.ROOT).startsWith(lower)
                }
                .sortedByDescending { it.freq }
                .map { it.word }
                .distinct()
                .take(limit)
                .toList()
        }

        @Synchronized
        fun suggestInContext(
            langCode: Int,
            prev2: String,
            prev1: String,
            prefix: String,
            limit: Int
        ): List<String> {
            if (prefix.isEmpty() || limit <= 0) return emptyList()
            val lower = prefix.lowercase(Locale.ROOT)
            val merged = ArrayList<String>(limit)
            if (prev1.isNotBlank()) {
                for (w in predictNext(langCode, prev2, prev1, 16)) {
                    if (merged.size >= limit) break
                    if (w.lowercase(Locale.ROOT).startsWith(lower) && merged.none { it.equals(w, ignoreCase = true) }) {
                        merged.add(w)
                    }
                }
            }
            if (merged.size < limit) {
                for (w in suggest(langCode, prefix, limit)) {
                    if (merged.size >= limit) break
                    if (merged.none { it.equals(w, ignoreCase = true) }) {
                        merged.add(w)
                    }
                }
            }
            return merged
        }

        @Synchronized
        fun recordCommittedContext(langCode: Int, prev2: String, prev1: String, word: String) {
            val prevNorm = prev1.trim().lowercase(Locale.ROOT)
            val prev2Norm = prev2.trim().lowercase(Locale.ROOT)
            val wordNorm = word.trim().lowercase(Locale.ROOT)
            if (wordNorm.isEmpty() || isBlocked(langCode, wordNorm)) return
            val byPrev = personalBigrams.getOrPut(langCode) { HashMap() }
            val byNext = byPrev.getOrPut(prevNorm) { HashMap() }
            byNext[wordNorm] = (byNext[wordNorm] ?: 0) + 1
            if (prev2Norm.isNotEmpty() && prevNorm.isNotEmpty()) {
                val triKey = "$prev2Norm $prevNorm"
                val byTriNext = byPrev.getOrPut(triKey) { HashMap() }
                byTriNext[wordNorm] = (byTriNext[wordNorm] ?: 0) + 2
            }
        }

        @Synchronized
        fun predictNext(langCode: Int, prev2: String, prev1: String, limit: Int): List<String> {
            if (limit <= 0) return emptyList()
            val prevNorm = prev1.trim().lowercase(Locale.ROOT)
            val prev2Norm = prev2.trim().lowercase(Locale.ROOT)
            val merged = ArrayList<String>(limit)
            val byPrev = personalBigrams[langCode]
            if (prev2Norm.isNotEmpty() && prevNorm.isNotEmpty()) {
                byPrev?.get("$prev2Norm $prevNorm")?.entries
                    ?.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                    ?.forEach { (w, _) ->
                        if (merged.size < limit && merged.none { it.equals(w, ignoreCase = true) }) merged.add(w)
                    }
            }
            if (merged.size < limit) {
                byPrev?.get(prevNorm)?.entries
                    ?.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                    ?.forEach { (w, _) ->
                        if (merged.size < limit && merged.none { it.equals(w, ignoreCase = true) }) merged.add(w)
                    }
            }
            if (merged.size < limit && prevNorm.isEmpty()) {
                val defaults = when (langCode) {
                    LANG_VI -> listOf("tôi", "mình", "không")
                    LANG_KO -> listOf("안녕", "오늘", "지금")
                    else -> listOf("I", "The", "We")
                }
                for (d in defaults) {
                    if (merged.size >= limit) break
                    if (!isBlocked(langCode, d) && merged.none { it.equals(d, ignoreCase = true) }) merged.add(d)
                }
            }
            return merged
        }

        @Synchronized
        fun autocorrectWord(
            langCode: Int,
            @Suppress("UNUSED_PARAMETER") prev2: String,
            @Suppress("UNUSED_PARAMETER") prev1: String,
            typedWord: String,
            rawWord: String
        ): String? {
            val trimmed = typedWord.trim()
            if (trimmed.length < 2 || trimmed.length > 32) return null
            if (trimmed.any { it.isDigit() || it in "@/.:#_-" }) return null
            val letters = trimmed.filter { it.isLetter() }
            if (letters.length < 2) return null
            if (langCode != LANG_KO) {
                if (letters.all { it.isUpperCase() }) return null
                if (trimmed.drop(1).any { it.isUpperCase() }) return null
            }
            if (personalWords.any { it.word.equals(trimmed, ignoreCase = true) }) return null

            val locale = if (langCode == LANG_VI) Locale("vi", "VN") else Locale.ROOT
            val lower = trimmed.lowercase(locale)
            val rawLower = rawWord.trim().lowercase(Locale.ROOT)
            val table = when (langCode) {
                LANG_VI -> FALLBACK_VI_AUTOCORRECT
                LANG_KO -> FALLBACK_KO_AUTOCORRECT
                else -> FALLBACK_EN_AUTOCORRECT
            }
            val candidate = table[lower]
                ?: table[rawLower]
                ?: (if (bilingualEnVi && langCode == LANG_VI) FALLBACK_EN_AUTOCORRECT[lower] ?: FALLBACK_EN_AUTOCORRECT[rawLower] else null)
                ?: return null
            if (isBlocked(langCode, candidate)) return null
            val styled = if (langCode != LANG_KO && trimmed.first().isUpperCase()) {
                candidate.replaceFirstChar { it.titlecase(locale) }
            } else {
                candidate
            }
            return if (styled == trimmed) null else styled
        }

        @Synchronized
        fun decodeGlide(langCode: Int, xs: FloatArray, ys: FloatArray, maxItems: Int): List<String> {
            val grid = grids[langCode] ?: return emptyList()
            if (grid.chars.isEmpty() || xs.size < 2 || ys.size < 2 || maxItems <= 0) return emptyList()
            val path = StringBuilder()
            for (i in xs.indices) {
                val ch = resolveTouch(langCode, xs[i], ys[i])
                if (ch != '\u0000' && (path.isEmpty() || path[path.length - 1] != ch)) {
                    path.append(ch)
                }
            }
            if (path.length < 2) return emptyList()
            val pathStr = path.toString().lowercase(Locale.ROOT)
            val firstChar = pathStr.first()
            val lastChar = pathStr.last()
            val langTag = when (langCode) {
                LANG_VI -> "vi"
                LANG_KO -> "ko"
                else -> "en"
            }
            val candidates = ArrayList<String>(maxItems)
            for (pw in personalWords.sortedByDescending { it.freq }) {
                if (candidates.size >= maxItems) break
                val langOk = pw.lang.isEmpty() || pw.lang == langTag || (bilingualEnVi && langCode == LANG_VI && pw.lang == "en")
                if (!langOk || isBlocked(langCode, pw.word)) continue
                val norm = pw.word.lowercase(Locale.ROOT)
                if (norm.length >= 2 && norm.first() == firstChar && norm.last() == lastChar && isSubsequence(norm, pathStr)) {
                    if (candidates.none { it.equals(pw.word, ignoreCase = true) }) {
                        candidates.add(pw.word)
                    }
                }
            }
            if (candidates.size < maxItems) {
                val builtIn = when (langCode) {
                    LANG_VI -> FALLBACK_VI_GLIDE
                    LANG_KO -> FALLBACK_KO_GLIDE
                    else -> FALLBACK_EN_GLIDE
                }
                for ((keySeq, word) in builtIn) {
                    if (candidates.size >= maxItems) break
                    if (isBlocked(langCode, word)) continue
                    if (keySeq.first() == firstChar && keySeq.last() == lastChar && isSubsequence(keySeq, pathStr)) {
                        if (candidates.none { it.equals(word, ignoreCase = true) }) {
                            candidates.add(word)
                        }
                    }
                }
            }
            return candidates
        }

        @Synchronized
        fun decodeGlideInContext(
            langCode: Int,
            prev1: String,
            xs: FloatArray,
            ys: FloatArray,
            maxItems: Int
        ): List<String> {
            val base = decodeGlide(langCode, xs, ys, maxItems * 2)
            if (base.isEmpty() || prev1.isBlank()) return base.take(maxItems)
            val prevNorm = prev1.trim().lowercase(Locale.ROOT)
            val bigramCounts = personalBigrams[langCode]?.get(prevNorm)
            if (bigramCounts.isNullOrEmpty()) return base.take(maxItems)
            return base.sortedByDescending { w -> bigramCounts[w.lowercase(Locale.ROOT)] ?: 0 }
                .take(maxItems)
        }

        private fun isSubsequence(needle: String, haystack: String): Boolean {
            var ni = 0
            var hi = 0
            var prevNeedle = '\u0000'
            while (ni < needle.length && hi < haystack.length) {
                val nc = needle[ni]
                if (nc == prevNeedle) {
                    ni++
                    continue
                }
                if (nc == haystack[hi]) {
                    prevNeedle = nc
                    ni++
                }
                hi++
            }
            while (ni < needle.length && needle[ni] == prevNeedle) ni++
            return ni == needle.length
        }
    }

    private val LEFT_OPENING_DELIMITERS = setOf(
        '(', '[', '{', '“', '‘', '«', '「', '『', '（', '【', '《'
    )

    private val RIGHT_JOINERS = setOf('_', '-', '/', '.', '@', '\'')

    private val FALLBACK_EN_KNOWN_WORDS = setOf(
        "a", "am", "an", "and", "are", "as", "at", "be", "because", "by", "do", "don't",
        "feel", "for", "go", "good", "he", "hello", "hi", "i", "if", "ill", "in", "iphone",
        "is", "it", "its", "lol", "london", "mail", "me", "morning", "my", "no", "not",
        "of", "ok", "okay", "on", "or", "receive", "see", "so", "thanks", "that", "the",
        "their", "this", "time", "to", "up", "us", "was", "we", "well", "were", "with",
        "world", "you"
    )

    private val FALLBACK_VI_KNOWN_WORDS = setOf(
        "xin", "chào", "không", "việt", "nam", "người", "được", "của", "tôi", "mình", "bạn", "rồi"
    )

    private val FALLBACK_KO_KNOWN_WORDS = setOf(
        "안녕", "사랑", "한글", "감사합니다", "학교", "한국", "오늘", "지금", "사랑해", "시간", "사람"
    )

    private val FALLBACK_EN_GLIDE = listOf(
        "hello" to "hello",
        "world" to "world",
        "the" to "the",
        "thanks" to "thanks"
    )

    private val FALLBACK_VI_GLIDE = listOf(
        "xin" to "xin",
        "chao" to "chào",
        "khong" to "không",
        "viet" to "việt",
        "nguoi" to "người"
    )

    private val FALLBACK_KO_GLIDE = listOf(
        "ㅇㅏㄴㄴㅕㅇ" to "안녕",
        "ㅅㅏㄹㅏㅇ" to "사랑",
        "ㅎㅏㄴㄱㅡㄹ" to "한글"
    )

    private val FALLBACK_EN_AUTOCORRECT = mapOf(
        "teh" to "the",
        "helo" to "hello",
        "recieve" to "receive",
        "adn" to "and",
        "wrold" to "world",
        "thier" to "their",
        "becuase" to "because"
    )

    private val FALLBACK_VI_AUTOCORRECT = mapOf(
        "khômg" to "không",
        "khomg" to "không",
        "đươcj" to "được",
        "duocj" to "được",
        "việy" to "việt",
        "nguoiw" to "người",
        "ngươif" to "người",
        "củs" to "của",
        "tôu" to "tôi"
    )

    private val FALLBACK_KO_AUTOCORRECT = mapOf(
        "안넝" to "안녕",
        "감사하니다" to "감사합니다",
        "하교" to "학교",
        "사라해" to "사랑해"
    )

    private val FALLBACK_KO_HANJA = mapOf(
        "한국" to listOf("韓國"),
        "학교" to listOf("學校"),
        "사랑" to listOf("愛"),
        "대한민국" to listOf("大韓民國"),
        "경제" to listOf("經濟"),
        "시간" to listOf("時間"),
        "사람" to listOf("人"),
        "감사" to listOf("感謝"),
        "서울" to listOf("首爾"),
        "문제" to listOf("問題")
    )
}
