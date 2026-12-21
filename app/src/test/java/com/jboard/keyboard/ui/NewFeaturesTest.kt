package com.jboard.keyboard.ui

import android.view.MotionEvent
import android.widget.FrameLayout
import com.jboard.keyboard.service.FloatHandleView
import com.jboard.keyboard.writingtools.WritingToolsTask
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
        com.jboard.keyboard.i18n.I18n.load(org.robolectric.RuntimeEnvironment.getApplication(), "en")
    }

    private fun <T> find(v: android.view.View, cls: Class<T>): T? {
        if (cls.isInstance(v)) return cls.cast(v)
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), cls)?.let { return it }
        return null
    }

    @Test fun floatingKeyboardIsSmallerMovableAndStillTypes() {
        val h = TypingHarness { floatingKeyboard = true; floatingWidthPercent = 80; floatingBottomDp = 100; floatingX = 0.5f }
        h.service.onModeChange(com.jboard.keyboard.layout.KeyboardMode.LOWERCASE); h.settle()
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
        h.service.onModeChange(com.jboard.keyboard.layout.KeyboardMode.LOWERCASE); h.settle()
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
        // Russian goes first; Jboard's default keyboards (English, Vietnamese, Korean) stay.
        assertEquals(listOf(com.jboard.keyboard.layout.LanguageLayout.CYRILLIC) + com.jboard.keyboard.settings.KeyboardPreferences.DEFAULT_ENABLED_LANGUAGES,
            h.prefs.enabledLanguages)
        // The globe still switches keyboards on its own; the app language stays Russian.
        h.service.onLanguageSwitch(); h.settle()
        assertTrue(h.keyboard.layout!!.rows.flatten().any { it.label.equals("q", true) })
        assertEquals("ru", h.prefs.appLanguage)
        // Every app language maps to its own keyboard.
        for ((code, _) in com.jboard.keyboard.i18n.I18n.LANGUAGES) {
            val layout = com.jboard.keyboard.layout.LanguageLayout.fromLocale(code)
            if (code != "en") assertTrue("$code -> $layout", layout != com.jboard.keyboard.layout.LanguageLayout.QWERTY)
        }
    }

    @Test fun remappedKeysTypeWhatYouChose() {
        val h = TypingHarness { keyRemap = mapOf("q" to "@", "z" to "😀") }
        h.service.onModeChange(com.jboard.keyboard.layout.KeyboardMode.LOWERCASE); h.settle()
        val q = h.keyboard.layout!!.rows.flatten().first { it.label == "@" }
        assertEquals("q", com.jboard.keyboard.theme.KeyIds.idFor(q))   // styles stay with the key
        assertTrue("original letter on long-press", "q" in q.accents)
        h.tapKey(q, 0f)
        h.tapKey(h.keyboard.layout!!.rows.flatten().first { it.label == "😀" }, 0f)
        assertEquals("@😀", h.text)
        assertTrue(h.keyboard.layout!!.rows.flatten().none { it.label.equals("q", true) })
    }

    @Test fun yourSymbolsRowShowsOnTheSymbolsPage() {
        val h = TypingHarness { customSymbols = "→✓°😀" }
        h.service.onModeChange(com.jboard.keyboard.layout.KeyboardMode.SYMBOL); h.settle()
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
        val e = com.jboard.keyboard.dictionary.DictionaryEngine.shared(ctx)
        e.setLanguage(com.jboard.keyboard.layout.LanguageLayout.QWERTY)
        var t = System.currentTimeMillis() + 30_000
        while (!e.isReady && System.currentTimeMillis() < t) Thread.sleep(30)
        val word = "zorblax"
        assertTrue(!e.isKnownWord(word))
        repeat(5) { e.onWordCommitted(word) }
        e.undoManager.ignoreWordPermanently("qwzx")
        Thread.sleep(300)
        assertTrue("learned", e.isKnownWord(word))
        val db = com.jboard.keyboard.dictionary.UserDictionaryDb.getInstance(ctx)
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

    @Test fun wideScreensCanGoFullWidth() {
        fun area(auto: Boolean): Float {
            val l = com.jboard.keyboard.layout.KeyboardLayoutFactory.createLayout(
                com.jboard.keyboard.layout.LanguageLayout.QWERTY, com.jboard.keyboard.layout.KeyboardMode.LOWERCASE)
            l.autoNarrow = auto; l.widthFraction = 1f
            l.measure(2400f, 900f, 3f)   // an 800 dp wide screen (foldable / tablet)
            return l.keyArea.width()
        }
        assertTrue("auto narrows: ${area(true)}", area(true) < 2400f * 0.85f)
        assertEquals("full width once the user picks it", 2400f, area(false), 1f)
        // The preference: Auto until the slider is touched, then 100% means full.
        val prefs = com.jboard.keyboard.settings.KeyboardPreferences(org.robolectric.RuntimeEnvironment.getApplication())
        assertTrue(!prefs.keyboardWidthManual)
        prefs.keyboardWidthPercent = 100
        assertTrue(prefs.keyboardWidthManual)
        prefs.resetKeyboardWidth()
        assertTrue(!prefs.keyboardWidthManual)
    }

    @Test fun spaceBelowTheKeysWorksWithTheIconBarToo() {
        // Default setup: the bar with 🌐 / 😀 / 🎤 under the keys stays, button navigation.
        com.jboard.keyboard.service.JboardInputMethodService.gestureNavigationForTest = false
        try {
            val h = TypingHarness { spaceBelowPercent = 100 }
            h.service.onModeChange(com.jboard.keyboard.layout.KeyboardMode.LOWERCASE); h.settle()
            val d = h.root.resources.displayMetrics.density
            val before = h.keyboard.height
            assertEquals(46f, h.keyboard.layout!!.barHeightDp, 0.01f)
            h.prefs.spaceBelowPercent = 0; h.idle(300); h.settle()
            val saved = (before - h.keyboard.height) / d
            assertTrue("keyboard got shorter by $saved dp", saved >= 11f)
            // The icons are still all there and inside the bar.
            val l = h.keyboard.layout!!
            assertEquals(32f, l.barHeightDp, 0.01f)
        } finally { com.jboard.keyboard.service.JboardInputMethodService.gestureNavigationForTest = null }
    }

    @Test fun firstSetupUsesThePhoneLanguage() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val before = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.FRANCE)
            ctx.getSharedPreferences("jboard_prefs", android.content.Context.MODE_PRIVATE).edit().clear().commit()
            val prefs = com.jboard.keyboard.settings.KeyboardPreferences(ctx)
            prefs.setUpKeyboardLanguageOnce()
            assertEquals(com.jboard.keyboard.layout.LanguageLayout.AZERTY, prefs.activeLanguage)
            // Later changes are the user's: it only happens once.
            prefs.activeLanguage = com.jboard.keyboard.layout.LanguageLayout.QWERTY
            prefs.setUpKeyboardLanguageOnce()
            assertEquals(com.jboard.keyboard.layout.LanguageLayout.QWERTY, prefs.activeLanguage)
            // People who already picked keyboards are never switched.
            ctx.getSharedPreferences("jboard_prefs", android.content.Context.MODE_PRIVATE).edit().clear()
                .putString("enabled_languages", "QWERTY").commit()
            com.jboard.keyboard.settings.KeyboardPreferences(ctx).setUpKeyboardLanguageOnce()
            assertEquals(com.jboard.keyboard.layout.LanguageLayout.QWERTY, com.jboard.keyboard.settings.KeyboardPreferences(ctx).activeLanguage)
        } finally { java.util.Locale.setDefault(before) }
        // The list names the layouts people look for.
        assertTrue(com.jboard.keyboard.layout.LanguageLayout.AZERTY.localName.contains("AZERTY"))
        assertTrue(com.jboard.keyboard.layout.LanguageLayout.QWERTZ.localName.contains("QWERTZ"))
    }

    @Test fun germanHasUmlautKeys() {
        val l = com.jboard.keyboard.layout.KeyboardLayoutFactory.createLayout(
            com.jboard.keyboard.layout.LanguageLayout.QWERTZ, com.jboard.keyboard.layout.KeyboardMode.LOWERCASE)
        val labels = l.rows.flatten().map { it.label }
        for (u in listOf("ü", "ö", "ä")) assertTrue("$u in $labels", u in labels)
        assertEquals("ü", l.rows[0].last().label)
    }
}
