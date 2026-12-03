package org.iosclone.keyboard.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import org.iosclone.keyboard.dictionary.DictionaryEngine
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.settings.DownloadedPacks
import org.iosclone.keyboard.settings.Packs
import org.iosclone.keyboard.settings.ui.DownloadedLanguagesSheet
import org.iosclone.keyboard.settings.ui.GlassBackdrop
import org.iosclone.keyboard.settings.ui.IOSAlertDialog
import org.iosclone.keyboard.settings.ui.IOSAlertSpec
import org.iosclone.keyboard.settings.ui.IOSSettingsTheme
import org.iosclone.keyboard.writingtools.WritingToolsPanelView
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 1.6.0 marketing screenshots, dark mode, high resolution (xxxhdpi): every new dialog and
 * screen. Writes to marketing/screenshots/v1.6.0 only when -Dshowcase.dir is given:
 *   ./gradlew testDebugUnitTest --tests '*V160Shots*' -Dshowcase.dir=$PWD/marketing/screenshots/v1.6.0
 * Without it the screens are still built and drawn (so they're checked on every run).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-night-xxxhdpi")
class V160Shots {
    private val ctx get() = org.robolectric.RuntimeEnvironment.getApplication()
    private val repoPacks = System.getProperty("packs.dir")!!

    @Before fun fresh() {
        ctx.getSharedPreferences("ios_keyboard_prefs", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        File(ctx.filesDir, "packs").deleteRecursively()
        org.iosclone.keyboard.i18n.I18n.load(ctx, "en")
    }
    @After fun restore() { System.setProperty("packs.dir", repoPacks); Packs.fetchForTest = null }

    private fun save(name: String, bmp: Bitmap) {
        assertTrue(bmp.width > 0 && bmp.height > 0)
        val dir = System.getProperty("showcase.dir")?.let { File(it).apply { mkdirs() } } ?: return
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun draw(v: View): Bitmap {
        repeat(3) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300)) }
        return Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
    }

    /** A Compose dialog over the settings' glass backdrop. */
    private fun composeShot(name: String, content: @Composable () -> Unit) {
        val a = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        a.setContent { IOSSettingsTheme { GlassBackdrop(true); content() } }
        save(name, draw(a.window.decorView))
    }

    private fun downloadSome() {
        for (p in DictionaryEngine.packsFor(LanguageLayout.QWERTZ) + DictionaryEngine.packsFor(LanguageLayout.SPANISH) +
            DictionaryEngine.packsFor(LanguageLayout.JAPANESE) + Packs.EMOJI_FONT) {
            File(ctx.filesDir, "packs/$p").apply { parentFile!!.mkdirs(); writeBytes(File(repoPacks, p).readBytes()) }
        }
    }

    @Test fun downloadedLanguages() {
        System.clearProperty("packs.dir")
        downloadSome()
        val items = DownloadedPacks.list(ctx)
        composeShot("downloaded_languages_sheet") { DownloadedLanguagesSheet(items, {}, {}) }
        composeShot("downloaded_languages_delete_confirm") {
            DownloadedLanguagesSheet(items, {}, {})
            IOSAlertDialog(IOSAlertSpec(
                title = "Delete ${LanguageLayout.QWERTZ.shortName}?",
                message = "${LanguageLayout.QWERTZ.shortName} stays in your keyboards. Its autocorrect and predictions download again the next time you switch to it.",
                confirmText = "Delete", dismissText = "Cancel", destructive = true)) {}
        }
        composeShot("downloaded_languages_empty") { DownloadedLanguagesSheet(emptyList(), {}, {}) }
    }

    @Test fun languageDownloadCard() {
        System.clearProperty("packs.dir")
        val gate = java.util.concurrent.CountDownLatch(1)
        Packs.fetchForTest = { p -> gate.await(); null }
        val h = TypingHarness { enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.QWERTZ); themeMode = org.iosclone.keyboard.theme.ThemeMode.DARK }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        h.tapKey(h.keyboard.layout!!.barLeftKeyDefinition); h.settle()
        save("keyboard_language_downloading", draw(h.root))
        gate.countDown()
        val o = h.service.languageOverlayForTest()!!
        val end = System.currentTimeMillis() + 10_000
        while (!o.failed && System.currentTimeMillis() < end) { Thread.sleep(20); shadowOf(Looper.getMainLooper()).idle() }
        assertTrue("failure shown", o.failed)
        h.settle()   // measured like the keyboard (the window itself is full-screen and see-through above)
        save("keyboard_language_download_failed", Bitmap.createBitmap(h.root.width, h.root.height, Bitmap.Config.ARGB_8888).also { h.root.draw(Canvas(it)) })
    }

    @Test fun aiErrorFallback() {
        val h = TypingHarness { themeMode = org.iosclone.keyboard.theme.ThemeMode.DARK }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        val theme = org.iosclone.keyboard.theme.ThemeEngine.apply(org.iosclone.keyboard.theme.ThemeColors.Dark, org.iosclone.keyboard.theme.AppearanceConfig())
        val panel = WritingToolsPanelView(ctx).apply { applyTheme(theme); open("i has went to the store") }
        panel.showErrorForTest(WritingToolsPanelView.Tool.PROOFREAD, Exception("The AI service answered 429: {\"error\":\"rate_limited\"}"))
        val root = android.widget.FrameLayout(ctx).apply {
            setBackgroundColor(theme.keyboardBackground or 0xFF000000.toInt())
            addView(panel, android.widget.FrameLayout.LayoutParams(-1, -1))
        }
        val w = h.root.width; val hh = h.root.height
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(hh, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, hh)
        shadowOf(Looper.getMainLooper()).idle()
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(hh, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, hh)
        val texts = panel.textsForTest()
        assertTrue(texts.toString(), texts.any { it.startsWith("The AI service is busy") } && texts.none { "rate_limited" in it })
        save("writing_tools_error_fallback", Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) })
    }
}
