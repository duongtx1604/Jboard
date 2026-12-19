package com.jboard.keyboard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier

class JboardCoreContractTest {

    private fun resolveAppDir(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return when {
            File(cwd, "src/main/assets/fst").exists() -> cwd
            File(cwd, "app/src/main/assets/fst").exists() -> File(cwd, "app")
            else -> cwd
        }
    }

    @Test
    fun testNativeExternalSignaturesMatchJniBridge() {
        val expectedNativeMethods = setOf(
            "nativeInit",
            "nativeInitExtraFsts",
            "nativeInitExtraFstsV2",
            "nativeDestroy",
            "nativeReloadPersonalNgrams",
            "nativeUpdateKeyGrid",
            "nativeResolveTouch",
            "nativeRecordAcceptedTouches",
            "nativeResetTouchOffsets",
            "nativeViConfig",
            "nativeViInputMethod",
            "nativeViPush",
            "nativeViBackspace",
            "nativeViRebuild",
            "nativeViCommitWord",
            "nativeViReset",
            "nativeKoConfig",
            "nativeSuggestHanja",
            "nativeKoPush",
            "nativeKoBackspace",
            "nativeKoFlush",
            "nativeKoReset",
            "nativeSuggest",
            "nativeSuggestInContext",
            "nativePredictNext",
            "nativeRecordCommittedWord",
            "nativeRecordCommittedContext",
            "nativeBlockSuggestion",
            "nativeListBlockedSuggestions",
            "nativeUnblockSuggestion",
            "nativeSetBilingualEnVi",
            "nativeSyncShortcuts",
            "nativeIsKnownWord",
            "nativeMatchShortcut",
            "nativeMatchShortcutBilateral",
            "nativeAutocorrectWord",
            "nativeDecodeGlide",
            "nativeDecodeGlideInContext"
        )

        val actualNativeMethods = JboardCore::class.java.declaredMethods
            .filter { Modifier.isNative(it.modifiers) && Modifier.isStatic(it.modifiers) }
            .map { it.name }
            .toSet()

        assertEquals(38, expectedNativeMethods.size)
        assertEquals(expectedNativeMethods, actualNativeMethods)

        val reloadPersonalMethod = JboardCore::class.java.declaredMethods.first { it.name == "nativeReloadPersonalNgrams" }
        assertEquals(
            listOf(Long::class.javaPrimitiveType),
            reloadPersonalMethod.parameterTypes.toList()
        )
        assertEquals(Boolean::class.javaPrimitiveType, reloadPersonalMethod.returnType)

        val jniBridge = File(resolveAppDir().parentFile, "rust/jboard-core/src/jni_bridge.rs").readText()
        val exportedNativeMethods = Regex("""fn\s+Java_com_jboard_keyboard_core_JboardCore_(\w+)\s*\(""")
            .findAll(jniBridge)
            .map { it.groupValues[1] }
            .toSet()
        assertEquals(38, exportedNativeMethods.size)
        assertEquals(expectedNativeMethods, exportedNativeMethods)

        val matchMethod = JboardCore::class.java.declaredMethods.first { it.name == "nativeMatchShortcut" }
        assertEquals(
            listOf(
                Long::class.javaPrimitiveType,
                String::class.java,
                String::class.java,
                Boolean::class.javaPrimitiveType,
                String::class.java
            ),
            matchMethod.parameterTypes.toList()
        )

        val initExtraMethod = JboardCore::class.java.declaredMethods.first { it.name == "nativeInitExtraFsts" }
        assertEquals(
            listOf(
                Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Long::class.javaPrimitiveType, Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Long::class.javaPrimitiveType, Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Long::class.javaPrimitiveType, Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Long::class.javaPrimitiveType, Long::class.javaPrimitiveType
            ),
            initExtraMethod.parameterTypes.toList()
        )

        val predictNextMethod = JboardCore::class.java.declaredMethods.first { it.name == "nativePredictNext" }
        assertEquals(
            listOf(
                Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java,
                String::class.java,
                Int::class.javaPrimitiveType
            ),
            predictNextMethod.parameterTypes.toList()
        )

        val recordWordMethod = JboardCore::class.java.declaredMethods.first { it.name == "nativeRecordCommittedWord" }
        assertEquals(
            listOf(
                Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java,
                String::class.java
            ),
            recordWordMethod.parameterTypes.toList()
        )

        val autocorrectMethod = JboardCore::class.java.declaredMethods.first { it.name == "nativeAutocorrectWord" }
        assertEquals(
            listOf(
                Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                FloatArray::class.java,
                FloatArray::class.java
            ),
            autocorrectMethod.parameterTypes.toList()
        )
        assertEquals(String::class.java, autocorrectMethod.returnType)

        val viInputMethod = JboardCore::class.java.declaredMethods.first { it.name == "nativeViInputMethod" }
        assertEquals(
            listOf(Long::class.javaPrimitiveType, Boolean::class.javaPrimitiveType),
            viInputMethod.parameterTypes.toList()
        )
        assertEquals(Void.TYPE, viInputMethod.returnType)

        val setBilingualMethod = JboardCore::class.java.declaredMethods.first { it.name == "nativeSetBilingualEnVi" }
        assertEquals(
            listOf(Long::class.javaPrimitiveType, Boolean::class.javaPrimitiveType),
            setBilingualMethod.parameterTypes.toList()
        )
        assertEquals(Void.TYPE, setBilingualMethod.returnType)

        val listBlockedMethod = JboardCore::class.java.declaredMethods.first { it.name == "nativeListBlockedSuggestions" }
        assertEquals(
            listOf(Long::class.javaPrimitiveType, Int::class.javaPrimitiveType),
            listBlockedMethod.parameterTypes.toList()
        )
        assertEquals(Array<String>::class.java, listBlockedMethod.returnType)

        val unblockMethod = JboardCore::class.java.declaredMethods.first { it.name == "nativeUnblockSuggestion" }
        assertEquals(
            listOf(Long::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java),
            unblockMethod.parameterTypes.toList()
        )
        assertEquals(Boolean::class.javaPrimitiveType, unblockMethod.returnType)

        val decodeGlideMethod = JboardCore::class.java.declaredMethods.first { it.name == "nativeDecodeGlide" }
        assertEquals(
            listOf(
                Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                FloatArray::class.java,
                FloatArray::class.java,
                Int::class.javaPrimitiveType
            ),
            decodeGlideMethod.parameterTypes.toList()
        )
        assertEquals(Array<String>::class.java, decodeGlideMethod.returnType)

        val initExtraV2Method = JboardCore::class.java.declaredMethods.first { it.name == "nativeInitExtraFstsV2" }
        assertEquals(
            listOf(
                Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Long::class.javaPrimitiveType, Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Long::class.javaPrimitiveType, Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Long::class.javaPrimitiveType, Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Long::class.javaPrimitiveType, Long::class.javaPrimitiveType
            ),
            initExtraV2Method.parameterTypes.toList()
        )
        assertEquals(Void.TYPE, initExtraV2Method.returnType)

        val koConfigMethod = JboardCore::class.java.declaredMethods.first { it.name == "nativeKoConfig" }
        assertEquals(
            listOf(
                Long::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType
            ),
            koConfigMethod.parameterTypes.toList()
        )
        assertEquals(Void.TYPE, koConfigMethod.returnType)

        val suggestHanjaMethod = JboardCore::class.java.declaredMethods.first { it.name == "nativeSuggestHanja" }
        assertEquals(
            listOf(
                Long::class.javaPrimitiveType,
                String::class.java,
                Int::class.javaPrimitiveType
            ),
            suggestHanjaMethod.parameterTypes.toList()
        )
        assertEquals(Array<String>::class.java, suggestHanjaMethod.returnType)

        val isKnownWordMethod = JboardCore::class.java.declaredMethods.first { it.name == "nativeIsKnownWord" }
        assertEquals(
            listOf(
                Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java
            ),
            isKnownWordMethod.parameterTypes.toList()
        )
        assertEquals(Boolean::class.javaPrimitiveType, isKnownWordMethod.returnType)

        val matchBilateralMethod = JboardCore::class.java.declaredMethods.first { it.name == "nativeMatchShortcutBilateral" }
        assertEquals(
            listOf(
                Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                Boolean::class.javaPrimitiveType
            ),
            matchBilateralMethod.parameterTypes.toList()
        )
        assertEquals(String::class.java, matchBilateralMethod.returnType)

        val decodeGlideInContextMethod = JboardCore::class.java.declaredMethods.first { it.name == "nativeDecodeGlideInContext" }
        assertEquals(
            listOf(
                Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java,
                FloatArray::class.java,
                FloatArray::class.java,
                Int::class.javaPrimitiveType
            ),
            decodeGlideInContextMethod.parameterTypes.toList()
        )
        assertEquals(Array<String>::class.java, decodeGlideInContextMethod.returnType)
    }

    @Test
    fun testFstAssetsExistAndRespectSizeBudget() {
        val fstDir = File(resolveAppDir(), "src/main/assets/fst")
        val requiredAssets = listOf(
            "en.fst",
            "en_misspellings.fst",
            "en_ngrams.fst",
            "vi.fst",
            "vi_folded.fst",
            "vi_ngrams.fst",
            "ko.fst",
            "ko_jamo.fst",
            "ko_ngrams.fst",
            "ko_spacing.fst",
            "ko_hanja.fst"
        )
        assertEquals(11, requiredAssets.size)

        var totalBytes = 0L
        for (name in requiredAssets) {
            val file = File(fstDir, name)
            assertTrue("$name must exist at ${file.absolutePath}", file.isFile && file.length() > 0L)
            totalBytes += file.length()
        }

        val maxBudgetBytes = 9_500L * 1024L
        assertTrue(
            "Total FST assets ($totalBytes bytes) must be < 9.5MB ($maxBudgetBytes bytes)",
            totalBytes < maxBudgetBytes
        )
    }

    @Test
    fun testArm64SharedLibraryExistsAndRespectsSizeBudget() {
        val soFile = File(resolveAppDir(), "src/main/jniLibs/arm64-v8a/libjboard_core.so")
        assertTrue("arm64-v8a libjboard_core.so must exist at ${soFile.absolutePath}", soFile.isFile)

        val sizeBytes = soFile.length()
        val maxSoBytes = (1.5 * 1024.0 * 1024.0).toLong()
        assertTrue("libjboard_core.so ($sizeBytes bytes) must be > 0 and < 1.5MB", sizeBytes in 1 until maxSoBytes)

        val header = soFile.inputStream().use { stream ->
            ByteArray(4).also { assertEquals(4, stream.read(it)) }
        }
        assertEquals(0x7F.toByte(), header[0])
        assertEquals('E'.code.toByte(), header[1])
        assertEquals('L'.code.toByte(), header[2])
        assertEquals('F'.code.toByte(), header[3])
    }

    @Test
    fun testGracefulLifecycleAndSpatialFallbackOnHostJvm() {
        val handle = JboardCore.init(stateDir = "")
        assertTrue("init() must return a positive handle even in JVM fallback", handle > 0L)
        try {
            JboardCore.updateKeyGrid(
                handle = handle,
                langCode = JboardCore.LANG_EN,
                chars = charArrayOf('a', 's', 'd'),
                cx = floatArrayOf(100f, 200f, 300f),
                cy = floatArrayOf(50f, 50f, 50f),
                kw = 90f,
                kh = 90f
            )
            assertEquals('a', JboardCore.resolveTouch(handle, JboardCore.LANG_EN, "", 105f, 48f, true))
            assertEquals('s', JboardCore.resolveTouch(handle, JboardCore.LANG_EN, "", 195f, 52f, true))
            assertEquals('d', JboardCore.resolveTouch(handle, JboardCore.LANG_EN, "", 310f, 50f, false))

            JboardCore.recordAcceptedTouches(
                handle,
                JboardCore.LANG_EN,
                charArrayOf('a'),
                floatArrayOf(102f),
                floatArrayOf(51f)
            )
            JboardCore.resetTouchOffsets(handle)
        } finally {
            JboardCore.destroy(handle)
        }

        // Destroyed or zero handle must safely no-op without throwing.
        assertEquals('\u0000', JboardCore.resolveTouch(0L, JboardCore.LANG_EN, "", 100f, 50f, true))
        assertEquals('\u0000', JboardCore.resolveTouch(handle, JboardCore.LANG_EN, "", 100f, 50f, true))
    }

    @Test
    fun testReloadPersonalNgramsFallback() {
        val handle = JboardCore.init()
        try {
            assertTrue("reloadPersonalNgrams must return true for live handle in JVM fallback", JboardCore.reloadPersonalNgrams(handle))
            assertFalse("reloadPersonalNgrams must return false for zero handle", JboardCore.reloadPersonalNgrams(0L))
        } finally {
            JboardCore.destroy(handle)
        }
        assertFalse("reloadPersonalNgrams must return false for destroyed handle", JboardCore.reloadPersonalNgrams(handle))
    }

    @Test
    fun testVietnameseAndKoreanFallbackContracts() {
        val handle = JboardCore.init()
        try {
            // Vietnamese w -> ư and ww -> w
            JboardCore.viConfig(handle, modernIosTone = true, wToU = true, enPassthrough = true)
            val r1 = JboardCore.viPush(handle, 'w')
            assertEquals("ư", r1.composed)
            assertEquals("w", r1.raw)

            val r2 = JboardCore.viPush(handle, 'w')
            assertEquals("w", r2.composed)
            assertEquals("ww", r2.raw)

            val committed = JboardCore.viCommitWord(handle)
            assertEquals("w", committed)

            val rebuilt = JboardCore.viRebuild(handle, "việt")
            assertEquals("việt", rebuilt.composed)
            val bs = JboardCore.viBackspace(handle)
            assertEquals("việ", bs.composed)
            JboardCore.viReset(handle)

            // Korean buffer lifecycle
            val k1 = JboardCore.koPush(handle, 'ㅎ')
            assertEquals("ㅎ", k1.composing)
            val k2 = JboardCore.koPush(handle, 'ㅏ')
            assertEquals("ㅎ", k2.committedDelta)
            assertEquals("ㅏ", k2.composing)
            assertEquals("ㅎㅏ", k2.fullWord)

            val kBs = JboardCore.koBackspace(handle)
            assertTrue(kBs.handled)
            assertEquals("ㅎ", kBs.fullWord)

            val flushed = JboardCore.koFlush(handle)
            assertEquals("ㅎ", flushed.fullWord)

            val emptyBs = JboardCore.koBackspace(handle)
            assertFalse(emptyBs.handled)
            JboardCore.koReset(handle)
        } finally {
            JboardCore.destroy(handle)
        }
    }

    @Test
    fun testShortcutsDualLookupAndPersonalWordSuggestions() {
        val handle = JboardCore.init()
        try {
            val payload = """
                {
                  "version": 1,
                  "globalInstantExpand": false,
                  "shortcuts": [
                    {"key": "wfh", "phrase": "working from home", "instant": false},
                    {"key": "omw", "phrase": "On my way!", "instant": true}
                  ],
                  "personalWords": [
                    {"word": "Jboard", "lang": "en", "freq": 500},
                    {"word": "Sài Gòn", "lang": "vi", "freq": 400}
                  ]
                }
            """.trimIndent()
            JboardCore.syncShortcuts(handle, payload)

            // Raw 'wfh' matches even when Telex displays 'ưfh' on boundary trigger.
            assertEquals(
                "working from home",
                JboardCore.matchShortcut(handle, raw = "wfh", composed = "ưfh", triggerIsBoundary = true)
            )
            // Non-instant shortcut must NOT expand mid-typing.
            assertNull(
                JboardCore.matchShortcut(handle, raw = "wfh", composed = "ưfh", triggerIsBoundary = false)
            )
            // Instant shortcut expands mid-typing.
            assertEquals(
                "On my way!",
                JboardCore.matchShortcut(handle, raw = "omw", composed = "omw", triggerIsBoundary = false)
            )

            val enSuggestions = JboardCore.suggest(handle, JboardCore.LANG_EN, "jb", 3)
            assertNotNull(enSuggestions)
            assertEquals(listOf("Jboard"), enSuggestions)

            val viSuggestions = JboardCore.suggest(handle, JboardCore.LANG_VI, "sà", 3)
            assertEquals(listOf("Sài Gòn"), viSuggestions)
        } finally {
            JboardCore.destroy(handle)
        }
    }

    @Test
    fun testLangScopedShortcutMatching() {
        val handle = JboardCore.init()
        try {
            val payload = """
                {
                  "version": 1,
                  "globalInstantExpand": false,
                  "shortcuts": [
                    {"key": "ko", "phrase": "không", "instant": false, "lang": "vi"},
                    {"key": "omw", "phrase": "On my way!", "instant": false, "lang": "en"},
                    {"key": "wfh", "phrase": "working from home", "instant": false},
                    {"key": ";mail", "phrase": "jack@example.com", "instant": true, "lang": "all"}
                  ],
                  "personalWords": []
                }
            """.trimIndent()
            JboardCore.syncShortcuts(handle, payload)

            // VI-only shortcut matches in VI and "all", not in EN or KO.
            assertEquals(
                "không",
                JboardCore.matchShortcut(handle, raw = "ko", composed = "ko", triggerIsBoundary = true, activeLang = "vi")
            )
            assertNull(
                JboardCore.matchShortcut(handle, raw = "ko", composed = "ko", triggerIsBoundary = true, activeLang = "en")
            )
            assertNull(
                JboardCore.matchShortcut(handle, raw = "ko", composed = "ko", triggerIsBoundary = true, activeLang = "ko")
            )
            assertEquals(
                "không",
                JboardCore.matchShortcut(handle, raw = "ko", composed = "ko", triggerIsBoundary = true)
            )

            // EN-only shortcut matches in EN, not in VI.
            assertEquals(
                "On my way!",
                JboardCore.matchShortcut(handle, raw = "omw", composed = "omw", triggerIsBoundary = true, activeLang = "en")
            )
            assertNull(
                JboardCore.matchShortcut(handle, raw = "omw", composed = "omw", triggerIsBoundary = true, activeLang = "vi")
            )

            // Global shortcuts match across all languages (including dual raw/composed lookup).
            for (lang in listOf("en", "vi", "ko", "all")) {
                assertEquals(
                    "working from home",
                    JboardCore.matchShortcut(handle, raw = "wfh", composed = "ưfh", triggerIsBoundary = true, activeLang = lang)
                )
                assertEquals(
                    "jack@example.com",
                    JboardCore.matchShortcut(handle, raw = ";mail", composed = ";mail", triggerIsBoundary = false, activeLang = lang)
                )
            }
        } finally {
            JboardCore.destroy(handle)
        }
    }

    @Test
    fun testPredictNextAndRecordCommittedWordFallback() {
        val handle = JboardCore.init()
        try {
            JboardCore.recordCommittedWord(handle, JboardCore.LANG_VI, "xin", "chào")
            JboardCore.recordCommittedWord(handle, JboardCore.LANG_VI, "xin", "lỗi")
            JboardCore.recordCommittedWord(handle, JboardCore.LANG_VI, "xin", "lỗi")
            JboardCore.recordCommittedWord(handle, JboardCore.LANG_KO, "정말", "좋아요")

            val viPreds = JboardCore.predictNext(handle, JboardCore.LANG_VI, "", "xin", 3)
            assertEquals(listOf("lỗi", "chào"), viPreds)

            val koPreds = JboardCore.predictNext(handle, JboardCore.LANG_KO, "", "정말", 3)
            assertEquals(listOf("좋아요"), koPreds)

            // Language isolation
            assertTrue(JboardCore.predictNext(handle, JboardCore.LANG_EN, "", "xin", 3).isEmpty())
            assertTrue(JboardCore.predictNext(0L, JboardCore.LANG_VI, "", "xin", 3).isEmpty())
        } finally {
            JboardCore.destroy(handle)
        }
    }

    @Test
    fun testAutocorrectWordFallbackAndGuardrails() {
        val handle = JboardCore.init()
        try {
            // EN / VI / KO spatial autocorrect fallback
            assertEquals("the", JboardCore.autocorrectWord(handle, JboardCore.LANG_EN, "", "", "teh"))
            assertEquals("The", JboardCore.autocorrectWord(handle, JboardCore.LANG_EN, "", "", "Teh"))
            assertEquals("không", JboardCore.autocorrectWord(handle, JboardCore.LANG_VI, "", "", "khômg", "khoomg"))
            assertEquals("Không", JboardCore.autocorrectWord(handle, JboardCore.LANG_VI, "", "", "Khômg", "Khoomg"))
            assertEquals("안녕", JboardCore.autocorrectWord(handle, JboardCore.LANG_KO, "", "", "안넝", "안넝"))

            // Guardrails: ALL CAPS, CamelCase, digits/URL/email, short words
            assertNull(JboardCore.autocorrectWord(handle, JboardCore.LANG_EN, "", "", "TEH"))
            assertNull(JboardCore.autocorrectWord(handle, JboardCore.LANG_EN, "", "", "tEh"))
            assertNull(JboardCore.autocorrectWord(handle, JboardCore.LANG_EN, "", "", "teh1"))
            assertNull(JboardCore.autocorrectWord(handle, JboardCore.LANG_EN, "", "", "a@b.com"))
            assertNull(JboardCore.autocorrectWord(handle, JboardCore.LANG_EN, "", "", "a"))

            // Blocked suggestion must not be returned
            JboardCore.blockSuggestion(handle, JboardCore.LANG_VI, "không")
            assertNull(JboardCore.autocorrectWord(handle, JboardCore.LANG_VI, "", "", "khômg", "khoomg"))

            // Personal dictionary word must not be autocorrected away
            JboardCore.syncShortcuts(
                handle,
                """{"version":1,"globalInstantExpand":false,"shortcuts":[],"personalWords":[{"word":"teh","lang":"en","freq":500}]}"""
            )
            assertNull(JboardCore.autocorrectWord(handle, JboardCore.LANG_EN, "", "", "teh"))

            // Zero handle safely returns null
            assertNull(JboardCore.autocorrectWord(0L, JboardCore.LANG_EN, "", "", "helo"))
        } finally {
            JboardCore.destroy(handle)
        }
        // Destroyed handle safely returns null
        assertNull(JboardCore.autocorrectWord(handle, JboardCore.LANG_EN, "", "", "helo"))
    }

    @Test
    fun testBrandSanitizationNoIosCloneInManifestAndJniBridge() {
        val manifest = File(resolveAppDir(), "src/main/AndroidManifest.xml").readText()
        assertFalse("AndroidManifest.xml must not reference org.iosclone", manifest.contains("iosclone", ignoreCase = true))
        assertFalse("AndroidManifest.xml must not reference ioskeyboard scheme", manifest.contains("ioskeyboard", ignoreCase = true))
        assertFalse("AndroidManifest.xml must not declare INTERNET", manifest.contains("android.permission.INTERNET\" />"))

        val jniBridge = File(resolveAppDir().parentFile, "rust/jboard-core/src/jni_bridge.rs").readText()
        assertFalse("jni_bridge.rs must not export org_iosclone symbols", jniBridge.contains("org_iosclone"))
        assertTrue("jni_bridge.rs must export com_jboard symbols", jniBridge.contains("Java_com_jboard_keyboard_core_JboardCore_nativeInit"))
    }

    @Test
    fun testV2FallbackContractsVniBilingualUnblockAndGlide() {
        val handle = JboardCore.init()
        try {
            // 1. VNI input method disables Telex w->ư and applies VNI digit marks
            JboardCore.viInputMethod(handle, isVni = true)
            assertEquals("w", JboardCore.viPush(handle, 'w').composed)
            JboardCore.viReset(handle)
            JboardCore.viPush(handle, 'd')
            assertEquals("đ", JboardCore.viPush(handle, '9').composed)
            JboardCore.viReset(handle)
            JboardCore.viInputMethod(handle, isVni = false)
            assertEquals("ư", JboardCore.viPush(handle, 'w').composed)
            JboardCore.viReset(handle)

            // 2. Bilingual EN+VI merges EN suggestions & autocorrect in VI mode
            JboardCore.syncShortcuts(
                handle,
                """{"version":1,"globalInstantExpand":false,"shortcuts":[],"personalWords":[{"word":"meeting","lang":"en","freq":300}]}"""
            )
            assertTrue(JboardCore.suggest(handle, JboardCore.LANG_VI, "meet", 3).isEmpty())
            assertNull(JboardCore.autocorrectWord(handle, JboardCore.LANG_VI, "", "", "teh"))
            JboardCore.setBilingualEnVi(handle, true)
            assertEquals(listOf("meeting"), JboardCore.suggest(handle, JboardCore.LANG_VI, "meet", 3))
            assertEquals("the", JboardCore.autocorrectWord(handle, JboardCore.LANG_VI, "", "", "teh"))
            JboardCore.setBilingualEnVi(handle, false)

            // 3. List & unblock suggestions
            JboardCore.blockSuggestion(handle, JboardCore.LANG_VI, "không")
            assertEquals(listOf("không"), JboardCore.listBlockedSuggestions(handle, JboardCore.LANG_VI))
            assertNull(JboardCore.autocorrectWord(handle, JboardCore.LANG_VI, "", "", "khômg", "khoomg"))
            assertTrue(JboardCore.unblockSuggestion(handle, JboardCore.LANG_VI, "không"))
            assertFalse(JboardCore.unblockSuggestion(handle, JboardCore.LANG_VI, "không"))
            assertTrue(JboardCore.listBlockedSuggestions(handle, JboardCore.LANG_VI).isEmpty())
            assertEquals("không", JboardCore.autocorrectWord(handle, JboardCore.LANG_VI, "", "", "khômg", "khoomg"))

            // 4. Glide decode fallback for VI and KO
            JboardCore.updateKeyGrid(
                handle,
                JboardCore.LANG_VI,
                chars = charArrayOf('x', 'i', 'n'),
                cx = floatArrayOf(100f, 200f, 300f),
                cy = floatArrayOf(50f, 50f, 50f),
                kw = 90f,
                kh = 90f
            )
            val viGlide = JboardCore.decodeGlide(
                handle,
                JboardCore.LANG_VI,
                floatArrayOf(102f, 198f, 302f),
                floatArrayOf(50f, 51f, 49f),
                3
            )
            assertEquals(listOf("xin"), viGlide)

            JboardCore.updateKeyGrid(
                handle,
                JboardCore.LANG_KO,
                chars = charArrayOf('ㅅ', 'ㅏ', 'ㄹ', 'ㅇ'),
                cx = floatArrayOf(100f, 200f, 300f, 400f),
                cy = floatArrayOf(50f, 50f, 50f, 50f),
                kw = 90f,
                kh = 90f
            )
            val koGlide = JboardCore.decodeGlide(
                handle,
                JboardCore.LANG_KO,
                floatArrayOf(100f, 200f, 300f, 200f, 400f),
                floatArrayOf(50f, 50f, 50f, 50f, 50f),
                3
            )
            assertEquals(listOf("사랑"), koGlide)
        } finally {
            JboardCore.destroy(handle)
        }
    }

    @Test
    fun testIsKnownWordFallbackContract() {
        val handle = JboardCore.init()
        try {
            // Built-in EN / VI / KO known words (case-insensitive & whitespace-trimmed)
            assertTrue(JboardCore.isKnownWord(handle, JboardCore.LANG_EN, "hello"))
            assertTrue(JboardCore.isKnownWord(handle, JboardCore.LANG_EN, "  World  "))
            assertFalse(JboardCore.isKnownWord(handle, JboardCore.LANG_EN, "wrold"))

            assertTrue(JboardCore.isKnownWord(handle, JboardCore.LANG_VI, "không"))
            assertTrue(JboardCore.isKnownWord(handle, JboardCore.LANG_VI, "Không"))
            assertFalse(JboardCore.isKnownWord(handle, JboardCore.LANG_VI, "khômg"))

            assertTrue(JboardCore.isKnownWord(handle, JboardCore.LANG_KO, "안녕"))
            assertTrue(JboardCore.isKnownWord(handle, JboardCore.LANG_KO, "한국"))
            assertFalse(JboardCore.isKnownWord(handle, JboardCore.LANG_KO, "안넝"))

            // Language isolation before bilingual mode
            assertFalse(JboardCore.isKnownWord(handle, JboardCore.LANG_VI, "hello"))
            assertFalse(JboardCore.isKnownWord(handle, JboardCore.LANG_EN, "không"))

            // Personal dictionary words (language-scoped and global)
            JboardCore.syncShortcuts(
                handle,
                """
                {
                  "version": 1,
                  "globalInstantExpand": false,
                  "shortcuts": [],
                  "personalWords": [
                    {"word": "Jboard", "lang": "en", "freq": 500},
                    {"word": "Sài Gòn", "lang": "vi", "freq": 400},
                    {"word": "Kapydo", "lang": "", "freq": 300}
                  ]
                }
                """.trimIndent()
            )
            assertTrue(JboardCore.isKnownWord(handle, JboardCore.LANG_EN, "jboard"))
            assertFalse(JboardCore.isKnownWord(handle, JboardCore.LANG_VI, "jboard"))
            assertTrue(JboardCore.isKnownWord(handle, JboardCore.LANG_VI, "Sài Gòn"))
            assertTrue(JboardCore.isKnownWord(handle, JboardCore.LANG_KO, "Kapydo"))

            // Bilingual EN+VI mode allows EN built-in and EN personal words in VI
            JboardCore.setBilingualEnVi(handle, true)
            assertTrue(JboardCore.isKnownWord(handle, JboardCore.LANG_VI, "hello"))
            assertTrue(JboardCore.isKnownWord(handle, JboardCore.LANG_VI, "Jboard"))
            JboardCore.setBilingualEnVi(handle, false)
            assertFalse(JboardCore.isKnownWord(handle, JboardCore.LANG_VI, "hello"))
            assertFalse(JboardCore.isKnownWord(handle, JboardCore.LANG_VI, "Jboard"))

            // Blank word and invalid handles safely return false
            assertFalse(JboardCore.isKnownWord(handle, JboardCore.LANG_EN, ""))
            assertFalse(JboardCore.isKnownWord(handle, JboardCore.LANG_EN, "   "))
            assertFalse(JboardCore.isKnownWord(0L, JboardCore.LANG_EN, "hello"))
        } finally {
            JboardCore.destroy(handle)
        }
        assertFalse(JboardCore.isKnownWord(handle, JboardCore.LANG_EN, "hello"))
    }
}
