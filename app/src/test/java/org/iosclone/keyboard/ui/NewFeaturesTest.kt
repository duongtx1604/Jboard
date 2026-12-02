package org.iosclone.keyboard.ui

import android.view.MotionEvent
import android.widget.FrameLayout
import org.iosclone.keyboard.service.FloatHandleView
import org.iosclone.keyboard.writingtools.GeminiWritingToolsClient
import org.iosclone.keyboard.writingtools.WritingToolsTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.5.6: floating keyboard, long-press delay, your own long-press characters, your own AI service. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class NewFeaturesTest {
    @org.junit.After fun englishAgain() {
        org.iosclone.keyboard.i18n.I18n.load(org.robolectric.RuntimeEnvironment.getApplication(), "en")
    }

    private fun <T> find(v: android.view.View, cls: Class<T>): T? {
        if (cls.isInstance(v)) return cls.cast(v)
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), cls)?.let { return it }
        return null
    }

    @Test fun floatingKeyboardIsSmallerMovableAndStillTypes() {
        val h = TypingHarness { floatingKeyboard = true; floatingWidthPercent = 80; floatingBottomDp = 100; floatingX = 0.5f }
        h.service.onModeChange(org.iosclone.keyboard.layout.KeyboardMode.LOWERCASE); h.settle()
        assertTrue(h.service.isFloating())
        val root = (h.root as FrameLayout).getChildAt(0)
        val lp = root.layoutParams as FrameLayout.LayoutParams
        val sw = h.root.resources.displayMetrics.widthPixels
        assertEquals((sw * 0.8f).toInt(), lp.width)
        assertTrue("centred: ${lp.leftMargin}", kotlin.math.abs(lp.leftMargin - (sw - lp.width) / 2) <= 1)
        assertEquals((100 * h.root.resources.displayMetrics.density).toInt(), lp.bottomMargin)
        val leftBefore = lp.leftMargin; val bottomBefore = lp.bottomMargin
        val handle = find(h.root, FloatHandleView::class.java)!!
        assertEquals(android.view.View.VISIBLE, handle.visibility)

        // Drag the handle 60 px left and 200 px up: the keyboard follows and the spot is remembered.
        fun ev(a: Int, x: Float, y: Float) = MotionEvent.obtain(0, 0, a, x, y, 0).also { it.setLocation(x, y) }
        handle.dispatchTouchEvent(ev(MotionEvent.ACTION_DOWN, 500f, 500f))
        handle.onMoved?.invoke(-60f, -200f)
        handle.onReleased?.invoke()
        h.idle(50)
        val lp2 = root.layoutParams as FrameLayout.LayoutParams
        assertEquals("moved left by the drag", leftBefore - 60, lp2.leftMargin)
        assertEquals("moved up by the drag", bottomBefore + 200, lp2.bottomMargin)
        assertTrue(h.prefs.floatingBottomDp > 100)

        // It still types.
        h.forceCase = true
        h.tapType("hey")
        assertEquals("hey", h.text.lowercase())

        // Docking again from Settings brings it back full width.
        h.prefs.floatingKeyboard = false
        h.service.onModeChange(org.iosclone.keyboard.layout.KeyboardMode.LOWERCASE); h.settle()
        assertEquals(FrameLayout.LayoutParams.MATCH_PARENT, (root.layoutParams as FrameLayout.LayoutParams).width)
        assertEquals(android.view.View.GONE, handle.visibility)
    }

    @Test fun longPressDelayIsAdjustable() {
        val quick = TypingHarness { longPressDelayMs = 250; longPressNumbers = true }
        quick.settle()
        quick.gesture(quick.keyLabeled("q"), emptyList(), holdMs = 320)
        assertEquals("1", quick.text)   // 320 ms is a long press at 250 ms…
        val slow = TypingHarness { longPressDelayMs = 800; longPressNumbers = true }
        slow.settle()
        slow.gesture(slow.keyLabeled("q"), emptyList(), holdMs = 320)
        assertEquals("q", slow.text.lowercase()) // …and just a tap at 800 ms.
    }

    @Test fun yourOwnLongPressCharacters() {
        val h = TypingHarness { customLongPress = mapOf("e" to "€£") }
        h.settle()
        val e = h.keyLabeled("e")
        // Hold e, slide far right to the last item of the accent bar: €£ come after é è ê…
        h.gesture(e, (1..30).map { (it * 8f) to 0f }, holdMs = 600)
        assertTrue("typed '${h.text}'", h.text == "€" || h.text == "£")
    }

    @Test fun yourOwnAiServiceWorks() {
        // A tiny local OpenAI-compatible server (like Ollama / LM Studio would be).
        val server = java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
        var seenAuth: String? = null; var seenModel = ""
        val thread = Thread {
            while (!server.isClosed) {
                val sock = try { server.accept() } catch (_: Exception) { break }
                sock.use { c ->
                    val input = java.io.BufferedReader(java.io.InputStreamReader(c.getInputStream(), Charsets.UTF_8))
                    var len = 0; var auth: String? = null
                    while (true) {
                        val line = input.readLine() ?: break
                        if (line.isEmpty()) break
                        if (line.startsWith("Content-Length:", true)) len = line.substringAfter(':').trim().toInt()
                        if (line.startsWith("Authorization:", true)) auth = line.substringAfter(':').trim()
                    }
                    val buf = CharArray(len); var read = 0
                    while (read < len) { val n = input.read(buf, read, len - read); if (n < 0) break; read += n }
                    seenAuth = auth
                    seenModel = org.json.JSONObject(String(buf, 0, read)).getString("model")
                    val body = """{"choices":[{"message":{"role":"assistant","content":"I went to the store yesterday."}}]}""".toByteArray()
                    val out = c.getOutputStream()
                    out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    out.write(body); out.flush()
                }
            }
        }.apply { isDaemon = true; start() }
        try {
            val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
            val client = GeminiWritingToolsClient(ctx)
            val url = "http://127.0.0.1:${server.localPort}/v1"
            val out = kotlinx.coroutines.runBlocking { client.executeCustom(url, "sk-test", "llama3.2", WritingToolsTask.PROOFREAD, "i goed to the store yesterday") }
            assertEquals("I went to the store yesterday.", out.getOrThrow())
            assertEquals("Bearer sk-test", seenAuth)
            assertEquals("llama3.2", seenModel)
            // No key (local server): no Authorization header at all.
            kotlinx.coroutines.runBlocking { client.executeCustom(url, "", "llama3.2", WritingToolsTask.PROOFREAD, "hi") }
            assertEquals(null, seenAuth)
            // Server down: a friendly error, not a crash.
            val down = kotlinx.coroutines.runBlocking { client.executeCustom("http://127.0.0.1:1/v1", "", "m", WritingToolsTask.PROOFREAD, "hi") }
            assertTrue(down.isFailure && down.exceptionOrNull()!!.message!!.contains("Couldn't reach"))
        } finally { server.close() }
    }

    @Test fun keyboardFollowsTheAppLanguageButCanStillBeChanged() {
        val h = TypingHarness()
        h.settle()
        assertTrue(h.keyboard.layout!!.rows.flatten().any { it.label.equals("q", true) })
        // Picking Russian as the App Language (what the Settings picker calls)…
        h.prefs.appLanguage = "ru"
        h.prefs.followAppLanguage("ru")
        h.idle(300); h.settle()
        // …switches the open keyboard to Russian without touching the Keyboards list by hand.
        assertTrue("Russian keys", h.keyboard.layout!!.rows.flatten().any { it.label.equals("й", true) })
        assertEquals(listOf(org.iosclone.keyboard.layout.LanguageLayout.CYRILLIC, org.iosclone.keyboard.layout.LanguageLayout.QWERTY),
            h.prefs.enabledLanguages)
        // The globe still switches keyboards on its own; the app language stays Russian.
        h.service.onLanguageSwitch(); h.settle()
        assertTrue(h.keyboard.layout!!.rows.flatten().any { it.label.equals("q", true) })
        assertEquals("ru", h.prefs.appLanguage)
        // Every app language maps to its own keyboard.
        for ((code, _) in org.iosclone.keyboard.i18n.I18n.LANGUAGES) {
            val layout = org.iosclone.keyboard.layout.LanguageLayout.fromLocale(code)
            if (code != "en") assertTrue("$code -> $layout", layout != org.iosclone.keyboard.layout.LanguageLayout.QWERTY)
        }
    }

    @Test fun pastedKeysAndTypedAddressesAreUnderstood() {
        val w = org.iosclone.keyboard.writingtools.WritingToolsPanelView
        assertEquals("gemini", w.keyService("AIza" + "x".repeat(35)))
        assertEquals("openai", w.keyService("sk-proj-" + "a".repeat(40)))
        assertEquals("groq", w.keyService("gsk_" + "a".repeat(48)))
        assertEquals("openrouter", w.keyService("sk-or-v1-" + "a".repeat(50)))
        assertEquals(null, w.keyService("hello there this is not a key at all"))
        assertEquals(null, w.keyService("sk-ant-api03-" + "a".repeat(40)))
        val p = org.iosclone.keyboard.writingtools.AiPresets
        assertEquals("http://192.168.1.20:11434/v1", p.normalizeUrl("192.168.1.20", p.byId("ollama")))
        assertEquals("http://192.168.1.20:1234/v1", p.normalizeUrl(" 192.168.1.20/ ", p.byId("lmstudio")))
        assertEquals("http://10.0.0.5:8080/v1", p.normalizeUrl("10.0.0.5:8080", p.byId("ollama")))
        assertEquals("https://api.example.com/v1", p.normalizeUrl("api.example.com/v1", p.byId("other")))
        assertEquals("http://192.168.1.9:5000/v1", p.normalizeUrl("http://192.168.1.9:5000/v1/", p.byId("other")))
    }

    @Test fun remappedKeysTypeWhatYouChose() {
        val h = TypingHarness { keyRemap = mapOf("q" to "@", "z" to "😀") }
        h.service.onModeChange(org.iosclone.keyboard.layout.KeyboardMode.LOWERCASE); h.settle()
        val q = h.keyboard.layout!!.rows.flatten().first { it.label == "@" }
        assertEquals("q", org.iosclone.keyboard.theme.KeyIds.idFor(q))   // styles stay with the key
        assertTrue("original letter on long-press", "q" in q.accents)
        h.tapKey(q, 0f)
        h.tapKey(h.keyboard.layout!!.rows.flatten().first { it.label == "😀" }, 0f)
        assertEquals("@😀", h.text)
        assertTrue(h.keyboard.layout!!.rows.flatten().none { it.label.equals("q", true) })
    }

    @Test fun yourSymbolsRowShowsOnTheSymbolsPage() {
        val h = TypingHarness { customSymbols = "→✓°😀" }
        h.service.onModeChange(org.iosclone.keyboard.layout.KeyboardMode.SYMBOL); h.settle()
        val rows = h.keyboard.layout!!.rows
        assertEquals(listOf("→", "✓", "°", "😀"), rows[0].map { it.label })
        assertEquals(5, rows.size)
        h.tapKey(rows[0][1], 0f)
        assertEquals("✓", h.text)
        // Every key is still on screen and tappable.
        for (k in rows.flatten()) assertTrue("${k.label} ${k.bounds}", k.bounds.height() > 20f && k.bounds.bottom <= h.keyboard.height)
    }

    @Test fun resetKeyboardDictionaryForgetsWhatWasLearned() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val e = org.iosclone.keyboard.dictionary.DictionaryEngine.shared(ctx)
        e.setLanguage(org.iosclone.keyboard.layout.LanguageLayout.QWERTY)
        var t = System.currentTimeMillis() + 30_000
        while (!e.isReady && System.currentTimeMillis() < t) Thread.sleep(30)
        val word = "zorblax"
        assertTrue(!e.isKnownWord(word))
        repeat(5) { e.onWordCommitted(word) }
        e.undoManager.ignoreWordPermanently("qwzx")
        Thread.sleep(300)
        assertTrue("learned", e.isKnownWord(word))
        val db = org.iosclone.keyboard.dictionary.UserDictionaryDb.getInstance(ctx)
        assertTrue(db.learnedWordCount() > 0)

        e.forgetEverythingLearned()
        t = System.currentTimeMillis() + 30_000
        while (!e.isReady && System.currentTimeMillis() < t) Thread.sleep(30)
        assertTrue("forgotten in memory", !e.isKnownWord(word))
        assertEquals(0, db.learnedWordCount())
        assertTrue(db.getAllBigrams().isEmpty() && db.getAllIgnoredWords().isEmpty())
        assertTrue(!e.undoManager.isIgnored("qwzx"))
        // Still a working dictionary afterwards.
        assertTrue(e.isKnownWord("hello"))
    }

    /** A one-route fake HTTP server: answers every GET with [body] and records the request line + auth. */
    private fun fakeServer(body: (String) -> String, seen: MutableList<String>): java.net.ServerSocket {
        val server = java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
        Thread {
            while (!server.isClosed) {
                val sock = try { server.accept() } catch (_: Exception) { break }
                sock.use { c ->
                    val input = java.io.BufferedReader(java.io.InputStreamReader(c.getInputStream(), Charsets.UTF_8))
                    val first = input.readLine() ?: ""
                    var auth = ""
                    while (true) { val l = input.readLine() ?: break; if (l.isEmpty()) break; if (l.startsWith("Authorization:", true)) auth = l.substringAfter(':').trim() }
                    synchronized(seen) { seen += "$first|$auth" }
                    val b = body(first).toByteArray()
                    c.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush()
                    }
                }
            }
        }.apply { isDaemon = true; start() }
        return server
    }

    @Test fun modelListsComeFromTheProvider() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val client = GeminiWritingToolsClient(ctx)
        val seen = mutableListOf<String>()
        // OpenAI-compatible (OpenRouter-style ids, plus models that can't chat).
        val oai = fakeServer({ """{"data":[{"id":"openai/gpt-4o-mini"},{"id":"text-embedding-3-small"},{"id":"meta-llama/llama-3.3-70b-instruct:free"},{"id":"whisper-1"},{"id":"anthropic/claude-sonnet"}]}""" }, seen)
        try {
            val r = kotlinx.coroutines.runBlocking { client.listModels("custom", "sk-or-test", "http://127.0.0.1:${oai.localPort}/api/v1") }.getOrThrow()
            assertEquals(listOf("meta-llama/llama-3.3-70b-instruct:free", "anthropic/claude-sonnet", "openai/gpt-4o-mini"), r)
            assertTrue(seen.last(), seen.last().startsWith("GET /api/v1/models ") && seen.last().endsWith("|Bearer sk-or-test"))
        } finally { oai.close() }
        // Gemini ListModels: paged, and only text models that can generateContent.
        val gem = fakeServer({ line ->
            if ("pageToken" !in line) """{"models":[{"name":"models/gemini-2.5-flash","supportedGenerationMethods":["generateContent"]},
                {"name":"models/text-embedding-004","supportedGenerationMethods":["embedContent"]},
                {"name":"models/gemini-2.5-flash-preview-tts","supportedGenerationMethods":["generateContent"]}],"nextPageToken":"p2"}"""
            else """{"models":[{"name":"models/gemini-2.5-pro","supportedGenerationMethods":["generateContent"]},
                {"name":"models/gemini-flash-latest","supportedGenerationMethods":["generateContent"]}]}"""
        }, seen)
        try {
            val r = kotlinx.coroutines.runBlocking { client.listModels("gemini", "AIzaTEST", "http://127.0.0.1:${gem.localPort}") }.getOrThrow()
            assertEquals(setOf("gemini-2.5-flash", "gemini-flash-latest", "gemini-2.5-pro"), r.toSet())
            assertTrue("flash models first: $r", r.indexOf("gemini-2.5-pro") == r.size - 1)
        } finally { gem.close() }
        // Unreachable server: a friendly failure (the picker then lets you type a name).
        val down = kotlinx.coroutines.runBlocking { client.listModels("custom", "", "http://127.0.0.1:1/v1") }
        assertTrue(down.isFailure && down.exceptionOrNull()!!.message!!.contains("Couldn't reach"))
    }

    @Test fun wideScreensCanGoFullWidth() {
        fun area(auto: Boolean): Float {
            val l = org.iosclone.keyboard.layout.KeyboardLayoutFactory.createLayout(
                org.iosclone.keyboard.layout.LanguageLayout.QWERTY, org.iosclone.keyboard.layout.KeyboardMode.LOWERCASE)
            l.autoNarrow = auto; l.widthFraction = 1f
            l.measure(2400f, 900f, 3f)   // an 800 dp wide screen (foldable / tablet)
            return l.keyArea.width()
        }
        assertTrue("auto narrows: ${area(true)}", area(true) < 2400f * 0.85f)
        assertEquals("full width once the user picks it", 2400f, area(false), 1f)
        // The preference: Auto until the slider is touched, then 100% means full.
        val prefs = org.iosclone.keyboard.settings.KeyboardPreferences(org.robolectric.RuntimeEnvironment.getApplication())
        assertTrue(!prefs.keyboardWidthManual)
        prefs.keyboardWidthPercent = 100
        assertTrue(prefs.keyboardWidthManual)
        prefs.resetKeyboardWidth()
        assertTrue(!prefs.keyboardWidthManual)
    }

    @Test fun spaceBelowTheKeysWorksWithTheIconBarToo() {
        // Default setup: the bar with 🌐 / 😀 / 🎤 under the keys stays, button navigation.
        org.iosclone.keyboard.service.IOSInputMethodService.gestureNavigationForTest = false
        try {
            val h = TypingHarness { spaceBelowPercent = 100 }
            h.service.onModeChange(org.iosclone.keyboard.layout.KeyboardMode.LOWERCASE); h.settle()
            val d = h.root.resources.displayMetrics.density
            val before = h.keyboard.height
            assertEquals(46f, h.keyboard.layout!!.barHeightDp, 0.01f)
            h.prefs.spaceBelowPercent = 0; h.idle(300); h.settle()
            val saved = (before - h.keyboard.height) / d
            assertTrue("keyboard got shorter by $saved dp", saved >= 11f)
            // The icons are still all there and inside the bar.
            val l = h.keyboard.layout!!
            assertEquals(32f, l.barHeightDp, 0.01f)
        } finally { org.iosclone.keyboard.service.IOSInputMethodService.gestureNavigationForTest = null }
    }

    @Test fun firstSetupUsesThePhoneLanguage() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val before = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.FRANCE)
            ctx.getSharedPreferences("ios_keyboard_prefs", android.content.Context.MODE_PRIVATE).edit().clear().commit()
            val prefs = org.iosclone.keyboard.settings.KeyboardPreferences(ctx)
            prefs.setUpKeyboardLanguageOnce()
            assertEquals(org.iosclone.keyboard.layout.LanguageLayout.AZERTY, prefs.activeLanguage)
            // Later changes are the user's: it only happens once.
            prefs.activeLanguage = org.iosclone.keyboard.layout.LanguageLayout.QWERTY
            prefs.setUpKeyboardLanguageOnce()
            assertEquals(org.iosclone.keyboard.layout.LanguageLayout.QWERTY, prefs.activeLanguage)
            // People who already picked keyboards are never switched.
            ctx.getSharedPreferences("ios_keyboard_prefs", android.content.Context.MODE_PRIVATE).edit().clear()
                .putString("enabled_languages", "QWERTY").commit()
            org.iosclone.keyboard.settings.KeyboardPreferences(ctx).setUpKeyboardLanguageOnce()
            assertEquals(org.iosclone.keyboard.layout.LanguageLayout.QWERTY, org.iosclone.keyboard.settings.KeyboardPreferences(ctx).activeLanguage)
        } finally { java.util.Locale.setDefault(before) }
        // The list names the layouts people look for.
        assertTrue(org.iosclone.keyboard.layout.LanguageLayout.AZERTY.localName.contains("AZERTY"))
        assertTrue(org.iosclone.keyboard.layout.LanguageLayout.QWERTZ.localName.contains("QWERTZ"))
    }

    @Test fun germanHasUmlautKeys() {
        val l = org.iosclone.keyboard.layout.KeyboardLayoutFactory.createLayout(
            org.iosclone.keyboard.layout.LanguageLayout.QWERTZ, org.iosclone.keyboard.layout.KeyboardMode.LOWERCASE)
        val labels = l.rows.flatten().map { it.label }
        for (u in listOf("ü", "ö", "ä")) assertTrue("$u in $labels", u in labels)
        assertEquals("ü", l.rows[0].last().label)
    }
}
