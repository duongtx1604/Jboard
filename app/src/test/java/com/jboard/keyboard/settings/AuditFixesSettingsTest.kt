package com.jboard.keyboard.settings

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import com.jboard.keyboard.dictionary.UserDictionaryDb
import com.jboard.keyboard.layout.OneHandedMode
import com.jboard.keyboard.settings.ui.buildPreviewLayoutSpec
import com.jboard.keyboard.settings.ui.clearAllHiddenAndIgnoredWords
import com.jboard.keyboard.settings.ui.countHiddenAndIgnoredWords
import com.jboard.keyboard.settings.ui.createPreviewLayout
import com.jboard.keyboard.settings.ui.unblockHiddenSuggestion
import com.jboard.keyboard.settings.ui.unblockIgnoredAutocorrectWord
import com.jboard.keyboard.settings.ui.updatePreviewFrame
import com.jboard.keyboard.view.JboardKeyboardView
import com.jboard.keyboard.view.ToolCatalog
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class AuditFixesSettingsTest {

    private lateinit var appContext: Context
    private lateinit var prefs: KeyboardPreferences

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        prefs = KeyboardPreferences(appContext)
        UserDictionaryDb.getInstance(appContext).clearIgnoredWords()
        FullBackupManager.getPersonalBigramsFile(appContext).delete()
    }

    @Test
    fun toolCatalogExcludesOfflineBrokenTranslate() {
        assertFalse(
            "ToolCatalog.ALL must not expose offline-broken 'translate'",
            ToolCatalog.ALL.any { it.id == "translate" }
        )
        assertNull("ToolCatalog.byId('translate') must return null", ToolCatalog.byId("translate"))
    }

    @Test
    fun symmetricUnblockClearsBothPersonalBigramsAndIgnoredWordsAndBumpsReloadTimestamp() {
        val rawPrefs = appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)
        val bigramsFile = FullBackupManager.getPersonalBigramsFile(appContext)
        bigramsFile.parentFile?.mkdirs()
        bigramsFile.writeText(
            JSONObject().apply {
                put("blocked", JSONObject().apply {
                    put("en", JSONArray().put("teh").put("keepme"))
                })
            }.toString(2),
            Charsets.UTF_8
        )
        val userDb = UserDictionaryDb.getInstance(appContext)
        userDb.addIgnoredWord("teh")
        userDb.addIgnoredWord("other")
        rawPrefs.edit().putLong("personal_ngrams_reload_at", 1L).commit()

        unblockHiddenSuggestion(appContext, prefs, "en", "teh")

        val updatedRoot = JSONObject(bigramsFile.readText(Charsets.UTF_8))
        val enBlocked = updatedRoot.getJSONObject("blocked").getJSONArray("en")
        val remainingBlocked = (0 until enBlocked.length()).map { enBlocked.getString(it) }
        assertFalse("Unblocked word removed from personal_bigrams.json", "teh" in remainingBlocked)
        assertTrue("Other blocked words preserved", "keepme" in remainingBlocked)

        val remainingIgnored = userDb.getAllIgnoredWords()
        assertFalse("Unblocked word symmetrically removed from user_ignored_words", "teh" in remainingIgnored)
        assertTrue("Other ignored words preserved", "other" in remainingIgnored)

        val reloadAt = rawPrefs.getLong("personal_ngrams_reload_at", 0L)
        assertTrue("personal_ngrams_reload_at must be bumped ($reloadAt > 1)", reloadAt > 1L)
    }

    @Test
    fun unblockIgnoredAutocorrectWordNotifiesPersonalNgramsReload() {
        val rawPrefs = appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)
        val userDb = UserDictionaryDb.getInstance(appContext)
        userDb.addIgnoredWord("qwertz")
        rawPrefs.edit().putLong("personal_ngrams_reload_at", 1L).commit()

        unblockIgnoredAutocorrectWord(appContext, prefs, "qwertz")

        assertFalse("Word removed from user_ignored_words", "qwertz" in userDb.getAllIgnoredWords())
        val reloadAt = rawPrefs.getLong("personal_ngrams_reload_at", 0L)
        assertTrue("personal_ngrams_reload_at must be bumped ($reloadAt > 1)", reloadAt > 1L)
    }

    @Test
    fun clearAllHiddenAndIgnoredWordsClearsBothAndBumpsReloadTimestamp() {
        val rawPrefs = appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)
        val bigramsFile = FullBackupManager.getPersonalBigramsFile(appContext)
        bigramsFile.parentFile?.mkdirs()
        bigramsFile.writeText(
            JSONObject().apply {
                put("blocked", JSONObject().apply {
                    put("vi", JSONArray().put("khong"))
                })
            }.toString(2),
            Charsets.UTF_8
        )
        val userDb = UserDictionaryDb.getInstance(appContext)
        userDb.addIgnoredWord("khong")
        userDb.addIgnoredWord("abcc")
        rawPrefs.edit().putLong("personal_ngrams_reload_at", 1L).commit()

        clearAllHiddenAndIgnoredWords(appContext, prefs)

        val updatedBlocked = JSONObject(bigramsFile.readText(Charsets.UTF_8)).getJSONObject("blocked")
        assertEquals("All blocked suggestions cleared", 0, updatedBlocked.length())
        assertTrue("All ignored words cleared", userDb.getAllIgnoredWords().isEmpty())
        val reloadAt = rawPrefs.getLong("personal_ngrams_reload_at", 0L)
        assertTrue("personal_ngrams_reload_at must be bumped ($reloadAt > 1)", reloadAt > 1L)
    }

    @Test
    fun keyboardPreviewSpecAndLayoutReflectSplitGapOneHandedSpaceBelowFloatingAndLandscape() {
        val baseSpec = buildPreviewLayoutSpec(prefs, rows = null, previewLandscape = false)

        prefs.splitKeyboard = true
        prefs.splitGapPercent = 34
        val splitSpec = buildPreviewLayoutSpec(prefs, rows = null, previewLandscape = false)
        assertNotEquals("Changing splitKeyboard/splitGapPercent must change preview spec", baseSpec, splitSpec)

        val splitLayout = createPreviewLayout(prefs, rows = null, previewLandscape = false)
        assertTrue("createPreviewLayout must enable split layout", splitLayout.split)
        assertEquals(0.34f, splitLayout.splitGapFraction, 0.001f)

        prefs.splitKeyboard = false
        prefs.oneHandedMode = OneHandedMode.RIGHT_DOCKED
        prefs.oneHandedWidthPercent = 76
        prefs.spaceBelowPercent = 0
        val oneHandedSpec = buildPreviewLayoutSpec(prefs, rows = null, previewLandscape = false)
        assertNotEquals("Changing oneHandedWidthPercent/spaceBelowPercent must change preview spec", splitSpec, oneHandedSpec)

        val oneHandedLayout = createPreviewLayout(prefs, rows = null, previewLandscape = false)
        assertEquals(OneHandedMode.RIGHT_DOCKED, oneHandedLayout.oneHandedMode)
        assertEquals(0.76f, oneHandedLayout.oneHandedWidthFraction, 0.001f)
        assertEquals(2f, oneHandedLayout.keysBottomPaddingDp, 0.001f)
        assertEquals(32f, oneHandedLayout.barHeightDp, 0.001f)

        // Landscape overrides when previewLandscape = true
        prefs.landscapeWidthPercent = 72
        prefs.landscapeHorizontalBias = -50
        prefs.landscapeSidePaddingDp = 28
        val landSpec = buildPreviewLayoutSpec(prefs, rows = null, previewLandscape = true)
        assertNotEquals("previewLandscape toggle must change preview spec", oneHandedSpec, landSpec)

        val landLayout = createPreviewLayout(prefs, rows = null, previewLandscape = true)
        assertEquals(0.72f, landLayout.widthFraction, 0.001f)
        assertEquals(-0.50f, landLayout.horizontalBias, 0.001f)
        assertEquals(28f, landLayout.extraSideDp, 0.001f)

        // Floating width override
        prefs.floatingKeyboard = true
        prefs.floatingWidthPercent = 66
        prefs.landscapeFloatingWidthPercent = 54
        val floatPortrait = createPreviewLayout(prefs, rows = null, previewLandscape = false)
        assertEquals(0.66f, floatPortrait.widthFraction, 0.001f)
        val floatLandscape = createPreviewLayout(prefs, rows = null, previewLandscape = true)
        assertEquals(0.54f, floatLandscape.widthFraction, 0.001f)
    }

    @Test
    fun unblockIgnoredAutocorrectWordSymmetricallyRemovesFromPersonalBigramsAndUnionCountDeduplicates() {
        val rawPrefs = appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)
        val bigramsFile = FullBackupManager.getPersonalBigramsFile(appContext)
        bigramsFile.parentFile?.mkdirs()
        bigramsFile.writeText(
            JSONObject().apply {
                put("blocked", JSONObject().apply {
                    put("en", JSONArray().put("teh").put("keepme"))
                    put("vi", JSONArray().put("teh"))
                })
            }.toString(2),
            Charsets.UTF_8
        )
        val userDb = UserDictionaryDb.getInstance(appContext)
        userDb.addIgnoredWord("teh")
        userDb.addIgnoredWord("other")
        rawPrefs.edit().putLong("personal_ngrams_reload_at", 1L).commit()

        assertEquals(
            "Union count must deduplicate words present in both blocked and ignored lists",
            3,
            countHiddenAndIgnoredWords(appContext)
        )

        unblockIgnoredAutocorrectWord(appContext, prefs, "teh")

        assertFalse("Word removed from user_ignored_words", "teh" in userDb.getAllIgnoredWords())
        assertTrue("Other ignored word preserved", "other" in userDb.getAllIgnoredWords())

        val updatedBlocked = JSONObject(bigramsFile.readText(Charsets.UTF_8)).getJSONObject("blocked")
        val enBlocked = updatedBlocked.getJSONArray("en")
        val remainingEn = (0 until enBlocked.length()).map { enBlocked.getString(it) }
        assertFalse("Word symmetrically removed from blocked.en", "teh" in remainingEn)
        assertTrue("Other blocked word preserved in blocked.en", "keepme" in remainingEn)
        assertFalse("Empty language bucket removed after symmetric unblock", updatedBlocked.has("vi"))

        assertEquals("Union count drops to 2 after symmetric unblock", 2, countHiddenAndIgnoredWords(appContext))
        val reloadAt = rawPrefs.getLong("personal_ngrams_reload_at", 0L)
        assertTrue("personal_ngrams_reload_at must be bumped ($reloadAt > 1)", reloadAt > 1L)
    }

    @Test
    fun previewFrameUpdatesRenderedHeightPaddingNumberRowAndLandscapeImmediately() {
        val d = appContext.resources.displayMetrics.density
        prefs.showNumberRow = false
        prefs.topSpacingDp = 8
        prefs.bottomSpacingDp = 0
        prefs.keyboardHeightFactor = 1.0f

        val frame = FrameLayout(appContext)
        val kv = JboardKeyboardView(appContext).apply {
            previewMode = true
            preferences = prefs
        }
        frame.addView(kv)

        fun measureKvHeight(): Int {
            kv.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            return kv.measuredHeight
        }

        updatePreviewFrame(frame, kv, prefs, previewLandscape = false)
        assertFalse("Portrait preview must clear previewLandscape on JboardKeyboardView", kv.previewLandscape)
        assertEquals("Portrait preview applies topSpacingDp", (8 * d).toInt(), frame.paddingTop)
        assertEquals("4 rows without number row", 4, kv.layout!!.rows.size)
        val portrait4RowH = measureKvHeight()

        prefs.showNumberRow = true
        updatePreviewFrame(frame, kv, prefs, previewLandscape = false)
        assertEquals("5 rows with showNumberRow = true", 5, kv.layout!!.rows.size)
        val portrait5RowH = measureKvHeight()
        assertTrue("Enabling showNumberRow must increase rendered preview height ($portrait5RowH > $portrait4RowH)", portrait5RowH > portrait4RowH)

        prefs.topSpacingDp = 22
        updatePreviewFrame(frame, kv, prefs, previewLandscape = false)
        assertEquals("Updating topSpacingDp updates preview container paddingTop", (22 * d).toInt(), frame.paddingTop)

        // Switch to landscape preview and verify landscape height, bottom offset, and top padding.
        prefs.landscapeHeightFactor = 1.30f
        prefs.landscapeBottomSpacingDp = 24
        prefs.landscapeTopSpacingDp = 16
        updatePreviewFrame(frame, kv, prefs, previewLandscape = true)
        assertTrue("Landscape preview must wire previewLandscape = true onto JboardKeyboardView", kv.previewLandscape)
        assertEquals("Landscape preview applies landscapeTopSpacingDp", (16 * d).toInt(), frame.paddingTop)
        val landTallH = measureKvHeight()

        prefs.landscapeHeightFactor = 0.75f
        prefs.landscapeBottomSpacingDp = 0
        prefs.landscapeTopSpacingDp = -1
        updatePreviewFrame(frame, kv, prefs, previewLandscape = true)
        assertEquals("Auto landscapeTopSpacingDp (-1) falls back to portrait topSpacingDp", (22 * d).toInt(), frame.paddingTop)
        val landShortH = measureKvHeight()
        assertTrue(
            "Lowering landscapeHeightFactor & landscapeBottomSpacingDp must shrink rendered landscape height ($landShortH < $landTallH)",
            landShortH < landTallH
        )
    }

    @Test
    fun previewLayoutEnforcesImePrecedenceFloatingOverSplitOverOneHanded() {
        // Split beats One-Handed
        prefs.floatingKeyboard = false
        prefs.splitKeyboard = true
        prefs.splitInLandscape = true
        prefs.oneHandedMode = OneHandedMode.LEFT_DOCKED
        val splitWins = createPreviewLayout(prefs, rows = null, previewLandscape = false)
        assertTrue("Split must be active when floating is off", splitWins.split)
        assertEquals("Split must override one-handed mode to NORMAL", OneHandedMode.NORMAL, splitWins.oneHandedMode)

        // Floating beats both Split and One-Handed
        prefs.floatingKeyboard = true
        val floatingWins = createPreviewLayout(prefs, rows = null, previewLandscape = false)
        assertFalse("Floating must override split to false", floatingWins.split)
        assertEquals("Floating must override one-handed mode to NORMAL", OneHandedMode.NORMAL, floatingWins.oneHandedMode)

        // splitInLandscape = false disables split in landscape preview, allowing one-handed mode
        prefs.floatingKeyboard = false
        prefs.splitKeyboard = true
        prefs.splitInLandscape = false
        prefs.oneHandedMode = OneHandedMode.RIGHT_DOCKED
        val landNoSplit = createPreviewLayout(prefs, rows = null, previewLandscape = true)
        assertFalse("splitInLandscape = false must disable split in landscape preview", landNoSplit.split)
        assertEquals("With split inactive in landscape, one-handed mode applies", OneHandedMode.RIGHT_DOCKED, landNoSplit.oneHandedMode)
    }
}
