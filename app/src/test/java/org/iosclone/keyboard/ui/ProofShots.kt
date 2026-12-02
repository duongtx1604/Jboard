package org.iosclone.keyboard.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.settings.KeyCustomizationActivity
import org.iosclone.keyboard.settings.SettingsActivity
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * README screenshots of the real keyboard service and settings screens, on the same
 * wallpaper as the other screenshots. Only runs with -Dshowcase.dir=/path.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class ProofShots {
    private val dir: File? get() = System.getProperty("showcase.dir")?.let { File(it).apply { mkdirs() } }
    private val ctx get() = org.robolectric.RuntimeEnvironment.getApplication()

    @After fun english() { org.iosclone.keyboard.i18n.I18n.load(ctx, "en") }

    private fun write(name: String, bmp: Bitmap) =
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

    /** The keyboard on the wallpaper; with [text], a message bubble above it (selection highlighted). */
    private fun shot(name: String, h: TypingHarness, text: String? = null, selStart: Int = -1, selEnd: Int = -1) {
        shadowOf(Looper.getMainLooper()).idle()
        val v: View = h.root
        val d = v.resources.displayMetrics.density
        val top = if (text != null) (78 * d).toInt() else 0
        val bmp = Bitmap.createBitmap(v.width, v.height + top, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        Backdrop.draw(c, bmp.width, bmp.height, false)
        if (text != null) {
            val box = RectF(14 * d, 14 * d, v.width - 14 * d, top - 12 * d)
            c.drawRoundRect(box, box.height() / 2, box.height() / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 17 * d }
            val y = box.centerY() - (tp.ascent() + tp.descent()) / 2
            var x = box.left + 18 * d
            if (selStart in 0 until selEnd) {
                val a = text.substring(0, selStart); val s = text.substring(selStart, selEnd)
                val sx = x + tp.measureText(a)
                c.drawRect(sx, box.top + 9 * d, sx + tp.measureText(s), box.bottom - 9 * d, Paint().apply { color = 0x553478F6 })
            }
            c.drawText(text, x, y, tp)
            if (selStart < 0) { x += tp.measureText(text); c.drawRect(x + 1 * d, box.top + 10 * d, x + 3 * d, box.bottom - 10 * d, Paint().apply { color = 0xFF3478F6.toInt() }) }
        }
        c.translate(0f, top.toFloat())
        v.draw(c)
        write(name, bmp)
    }

    private fun clearPrefs() = ctx.getSharedPreferences("ios_keyboard_prefs", android.content.Context.MODE_PRIVATE).edit().clear().commit()

    private fun harness(mode: KeyboardMode = KeyboardMode.LOWERCASE, configure: org.iosclone.keyboard.settings.KeyboardPreferences.() -> Unit): TypingHarness {
        clearPrefs()
        val h = TypingHarness(configure = configure)
        h.service.onModeChange(mode); h.settle()
        return h
    }

    @Test fun keyboards() {
        assumeTrue(dir != null)
        shot("43_remapped_keys", harness { keyRemap = mapOf("q" to "@", "w" to "#", "z" to "😀") })
        shot("44_your_symbols", harness(KeyboardMode.SYMBOL) { customSymbols = "→✓°©§∞≈😀👍🔥" })
        shot("42_floating", harness { floatingKeyboard = true; floatingWidthPercent = 75; floatingBottomDp = 40; floatingX = 0.3f })
        shot("45_space_below_none", harness { keysBelowKeyboard = false; spaceBelowPercent = 0 })
        shot("47_small_keyboard", harness { keyboardWidthPercent = 60; keyboardHeightFactor = 0.8f })
    }

    @Test fun newIn157() {
        assumeTrue(dir != null)
        shot("53_comma_key", harness { showCommaKey = true; showPeriodKey = true })
        // Blue accents with a "search" field so the action key shows it.
        clearPrefs()
        val h = TypingHarness(inputType = android.text.InputType.TYPE_CLASS_TEXT) { blueAccents = true; gestureTypingEnabled = true }
        h.info.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        h.service.onStartInputView(h.info, true); h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        shot("54_blue_accents", h)
        // Bounce: a key held down.
        val b = harness { keyPressAnimation = "bounce"; keyPopupsEnabled = false }
        val k = b.keyLabeled("g")
        b.keyboard.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, k.bounds.centerX(), k.bounds.centerY(), 0))
        b.idle(16)
        shot("55_bounce", b)
        shot("56_german", harness { enabledLanguages = listOf(LanguageLayout.QWERTZ); activeLanguage = LanguageLayout.QWERTZ })
    }

    @Test fun keyPressLook() {
        assumeTrue(dir != null)
        for (dark in listOf(false, true)) {
            val h = harness { themeMode = if (dark) org.iosclone.keyboard.theme.ThemeMode.DARK else org.iosclone.keyboard.theme.ThemeMode.LIGHT }
            for (label in listOf("g", "q")) {
                val k = h.keyLabeled(label)
                h.keyboard.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, k.bounds.centerX(), k.bounds.centerY(), 0))
                h.idle(120)
                shot("press_${label}_${if (dark) "dark" else "light"}", h)
                h.keyboard.dispatchTouchEvent(MotionEvent.obtain(0, 200, MotionEvent.ACTION_UP, k.bounds.centerX(), k.bounds.centerY(), 0))
                h.idle(300)
            }
        }
    }

    @Test fun languages() {
        assumeTrue(dir != null)
        // Picking an App Language switches the keyboard too.
        clearPrefs()
        shot("41_follows_language", harness { appLanguage = "ru"; followAppLanguage("ru") })
        for ((lang, file) in listOf(LanguageLayout.ARABIC to "lang_ar", LanguageLayout.HINDI to "lang_hi", LanguageLayout.KOREAN to "lang_ko",
                LanguageLayout.JAPANESE to "lang_ja", LanguageLayout.THAI to "lang_th", LanguageLayout.AZERTY to "lang_fr")) {
            shot(file, harness { enabledLanguages = listOf(lang); activeLanguage = lang })
        }
    }

    @Test fun multilingualSentence() {
        assumeTrue(dir != null)
        val h = harness { enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.SPANISH); activeLanguage = LanguageLayout.QWERTY; multilingualTyping = true }
        val e = org.iosclone.keyboard.dictionary.DictionaryEngine.shared(ctx)
        var t = System.currentTimeMillis() + 20_000
        while (LanguageLayout.SPANISH !in e.secondaryLanguagesForTest() && System.currentTimeMillis() < t) { Thread.sleep(50); h.idle() }
        h.forceCase = true
        h.tapType("hola como estas mi am")
        t = System.currentTimeMillis() + 30_000
        while (!e.sentenceDataReadyForTest(LanguageLayout.SPANISH) && System.currentTimeMillis() < t) { Thread.sleep(50); h.idle() }
        h.tapType("go")
        h.idle(300)
        shot("49_multilingual", h, text = h.text)
    }

    @Test fun swipeToDeleteWords() {
        assumeTrue(dir != null)
        val h = harness { swipeToDeleteWords = true }
        h.forceCase = true
        h.tapType("see you at the park tomorrow")
        h.idle(300)
        // Hold delete and slide left: whole words get selected (they go when you let go).
        val del = h.keyOf(KeyType.DELETE)
        val x0 = del.bounds.centerX(); val y0 = del.bounds.centerY()
        var time = 0L
        fun ev(a: Int, x: Float) { h.keyboard.dispatchTouchEvent(MotionEvent.obtain(0, time, a, x, y0, 0)); time += 16 }
        ev(MotionEvent.ACTION_DOWN, x0)
        h.idle(120)
        for (i in 1..12) { ev(MotionEvent.ACTION_MOVE, x0 - i * 14f); h.idle(16) }
        h.idle(100)
        shot("48_swipe_delete", h, text = h.text, selStart = h.field.selectionStart, selEnd = h.field.selectionEnd)
        ev(MotionEvent.ACTION_UP, x0 - 560f)
    }

    private fun page(name: String, cls: Class<out android.app.Activity>, height: Int, crop: IntRange? = null, setup: () -> Unit = {}) {
        org.robolectric.RuntimeEnvironment.setQualifiers("w393dp-h${height}dp-xxhdpi")
        setup()
        val a = Robolectric.buildActivity(cls).setup().get()
        repeat(3) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300)) }
        val v = a.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply { drawColor(Color.WHITE); v.draw(this) }
        write(name, bmp)
    }

    @Test fun settingsPages() {
        assumeTrue(dir != null)
        clearPrefs()
        page("settings_full", SettingsActivity::class.java, 5200) {
            org.iosclone.keyboard.settings.KeyboardPreferences(ctx).apply {
                aiProvider = "custom"; aiPreset = "ollama"; customAiBaseUrl = "http://192.168.1.20:11434/v1"; customAiModel = "llama3.2"
                customSymbols = "→✓°©"; keyRemap = mapOf("q" to "@")
            }
        }
    }

    @Test fun keyCustomizer() {
        assumeTrue(dir != null)
        clearPrefs()
        page("key_customizer_full", KeyCustomizationActivity::class.java, 1500) {
            org.iosclone.keyboard.settings.KeyboardPreferences(ctx).apply { keyRemap = mapOf("a" to "@"); customLongPress = mapOf("a" to "€£") }
        }
    }
}
