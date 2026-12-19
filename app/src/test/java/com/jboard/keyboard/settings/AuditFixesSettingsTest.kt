package com.jboard.keyboard.settings

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import com.jboard.keyboard.dictionary.UserDictionaryDb
import com.jboard.keyboard.layout.OneHandedMode
import com.jboard.keyboard.service.FrostedGlassPanelDrawable
import com.jboard.keyboard.settings.ui.FEEL_HAPTIC_PATTERNS
import com.jboard.keyboard.settings.ui.FEEL_SOUND_PACKS
import com.jboard.keyboard.settings.ui.applyPreviewPanelStyle
import com.jboard.keyboard.settings.ui.backgroundOverGlassTintNote
import com.jboard.keyboard.settings.ui.blueAccentsInterlockSubtitle
import com.jboard.keyboard.settings.ui.buildPreviewLayoutSpec
import com.jboard.keyboard.settings.ui.characterPreviewSubtitle
import com.jboard.keyboard.settings.ui.clearAllHiddenAndIgnoredWords
import com.jboard.keyboard.settings.ui.countHiddenAndIgnoredWords
import com.jboard.keyboard.settings.ui.createPreviewLayout
import com.jboard.keyboard.settings.ui.isCharacterPreviewEnabledForAnimation
import com.jboard.keyboard.settings.ui.previewCornerShape
import com.jboard.keyboard.settings.ui.unblockHiddenSuggestion
import com.jboard.keyboard.settings.ui.unblockIgnoredAutocorrectWord
import com.jboard.keyboard.settings.ui.updatePreviewFrame
import com.jboard.keyboard.settings.ui.updateTopBarPreviewContainer
import com.jboard.keyboard.theme.AppearanceConfig
import com.jboard.keyboard.theme.ThemeColors
import com.jboard.keyboard.theme.ThemePreset
import com.jboard.keyboard.view.JboardKeyboardView
import com.jboard.keyboard.view.SuggestionStripView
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

    @Test
    fun keyboardPreviewUsesTopCornerRadiusPrefAndDisablesBarShowsMic() {
        val density1 = Density(1f)
        val size = Size(400f, 200f)

        // Live IME parity: barShowsMic must always be false even when dictation & bottom bar are enabled.
        prefs.dictationEnabled = true
        prefs.keysBelowKeyboard = true
        val previewLayout = createPreviewLayout(prefs, rows = null, previewLandscape = false)
        assertFalse("applyPreviewLayoutSettings must set barShowsMic = false matching live IME", previewLayout.barShowsMic)

        // Docked mode: only topStart & topEnd use prefs.topCornerRadiusDp (not hardcoded 26dp); bottom stays 0dp.
        prefs.floatingKeyboard = false
        prefs.topCornerRadiusDp = 10
        val docked10 = previewCornerShape(prefs)
        assertEquals(10f, docked10.topStart.toPx(size, density1), 0.01f)
        assertEquals(10f, docked10.topEnd.toPx(size, density1), 0.01f)
        assertEquals(0f, docked10.bottomStart.toPx(size, density1), 0.01f)
        assertEquals(0f, docked10.bottomEnd.toPx(size, density1), 0.01f)

        prefs.topCornerRadiusDp = 0
        val dockedSquare = previewCornerShape(prefs)
        assertEquals(0f, dockedSquare.topStart.toPx(size, density1), 0.01f)
        assertEquals(0f, dockedSquare.topEnd.toPx(size, density1), 0.01f)
        assertEquals(0f, dockedSquare.bottomStart.toPx(size, density1), 0.01f)
        assertEquals(0f, dockedSquare.bottomEnd.toPx(size, density1), 0.01f)

        // Floating mode: all 4 corners use prefs.topCornerRadiusDp.
        prefs.floatingKeyboard = true
        prefs.topCornerRadiusDp = 18
        val floating18 = previewCornerShape(prefs)
        assertEquals(18f, floating18.topStart.toPx(size, density1), 0.01f)
        assertEquals(18f, floating18.topEnd.toPx(size, density1), 0.01f)
        assertEquals(18f, floating18.bottomStart.toPx(size, density1), 0.01f)
        assertEquals(18f, floating18.bottomEnd.toPx(size, density1), 0.01f)

        // FrostedGlassPanelDrawable mirrors topCornerRadiusDp and floatingKeyboard.
        val d = appContext.resources.displayMetrics.density
        val panel = FrostedGlassPanelDrawable(d)
        applyPreviewPanelStyle(panel, prefs, ThemeColors.Light, appContext, previewLandscape = false)
        assertEquals(18f * d, panel.cornerRadius, 0.01f)
        assertTrue("Floating preview must round all 4 corners on FrostedGlassPanelDrawable", panel.roundAllCorners)

        prefs.floatingKeyboard = false
        prefs.topCornerRadiusDp = 6
        applyPreviewPanelStyle(panel, prefs, ThemeColors.Dark, appContext, previewLandscape = false)
        assertEquals(6f * d, panel.cornerRadius, 0.01f)
        assertFalse("Docked preview must only round top corners on FrostedGlassPanelDrawable", panel.roundAllCorners)
    }

    @Test
    fun topBarKeyboardPreviewRendersConfiguredFourSlotsSamplePredictionsAndHidesWithTopSpacing() {
        val d = appContext.resources.displayMetrics.density
        val customSlots = listOf(
            TopBarSlotCatalog.ACTION_EMOJI,
            TopBarSlotCatalog.ACTION_ONE_HANDED,
            TopBarSlotCatalog.ACTION_TOOLS,
            TopBarSlotCatalog.ACTION_CLIPBOARD
        )
        prefs.topBarSlots = customSlots
        prefs.showTopBar = true
        prefs.predictiveTextEnabled = true
        prefs.oneHandedMode = OneHandedMode.LEFT_DOCKED
        prefs.topCornerRadiusDp = 14
        prefs.topSpacingDp = 18

        val panel = FrostedGlassPanelDrawable(d)
        val strip = SuggestionStripView(appContext)
        val keyFrame = FrameLayout(appContext)
        val kv = JboardKeyboardView(appContext).apply {
            previewMode = true
            preferences = prefs
        }
        keyFrame.addView(kv)

        // With showTopBar = true: strip is VISIBLE, displays all 4 configured slots, highlights active toggle, and shows sample predictions.
        updateTopBarPreviewContainer(
            panel = panel,
            strip = strip,
            keyFrame = keyFrame,
            kv = kv,
            prefs = prefs,
            config = AppearanceConfig(),
            theme = ThemeColors.Light,
            previewLandscape = false,
            showBar = prefs.showTopBar
        )

        assertEquals("Top bar strip must be VISIBLE when showTopBar is true", View.VISIBLE, strip.visibility)
        assertEquals("TopBarKeyboardPreview must render all 4 configured topBarSlots", customSlots, strip.topBarSlotsForTest())
        assertEquals(
            "TopBarKeyboardPreview must populate sample predictions [Jboard, Tiếng Việt, 한국어]",
            listOf("Jboard", "Tiếng Việt", "한국어"),
            strip.visibleSuggestionsForTest()
        )
        assertTrue(
            "Active one-handed toggle slot must be highlighted with active accent color",
            strip.isCornerSlotHighlightedForTest(TopBarSlotCatalog.LEFT_INNER)
        )
        assertEquals("Active slot must use theme accentBlue", ThemeColors.Light.accentBlue, strip.cornerSlotTintForTest(TopBarSlotCatalog.LEFT_INNER))
        assertEquals("Key frame top padding must be 0 when top bar is shown", 0, keyFrame.paddingTop)
        assertEquals("Unified panel corner radius must match topCornerRadiusDp", 14f * d, panel.cornerRadius, 0.01f)

        // With showTopBar = false: strip is GONE and topSpacingDp padding is applied above the keys.
        prefs.showTopBar = false
        updateTopBarPreviewContainer(
            panel = panel,
            strip = strip,
            keyFrame = keyFrame,
            kv = kv,
            prefs = prefs,
            config = AppearanceConfig(),
            theme = ThemeColors.Light,
            previewLandscape = false,
            showBar = prefs.showTopBar
        )

        assertEquals("Top bar strip must be GONE when showTopBar is false", View.GONE, strip.visibility)
        assertEquals("Key frame must apply topSpacingDp padding when top bar is hidden", (18 * d).toInt(), keyFrame.paddingTop)
    }

    @Test
    fun feelStudioInterlockDisablesCharacterPreviewWhenKeyPressAnimationIsNotIos() {
        assertTrue("Character Preview must be enabled for Classic ('ios') animation", isCharacterPreviewEnabledForAnimation("ios"))
        assertFalse("Character Preview must be disabled for 'bounce' animation", isCharacterPreviewEnabledForAnimation("bounce"))
        assertFalse("Character Preview must be disabled for 'glow' animation", isCharacterPreviewEnabledForAnimation("glow"))
        assertFalse("Character Preview must be disabled for 'classic' animation", isCharacterPreviewEnabledForAnimation("classic"))

        assertTrue(
            "Disabled subtitle must explain why Character Preview is locked",
            characterPreviewSubtitle("bounce").contains("Classic (Letter Preview)")
        )
        assertFalse(
            "Enabled subtitle must show normal description",
            characterPreviewSubtitle("ios").contains("Only available")
        )

        // Verify Feel Studio exposes all 5 sound packs and all 6 haptic patterns.
        assertEquals("FeelStudioSheet must offer 5 sound packs", 5, FEEL_SOUND_PACKS.size)
        assertEquals("FeelStudioSheet must offer 6 haptic patterns", 6, FEEL_HAPTIC_PATTERNS.size)

        // Verify Style Studio interlock explanations for Blue Accents & Background Picture over Glass Tint.
        val presetConfig = AppearanceConfig(customEnabled = true, preset = ThemePreset.OCEAN)
        assertTrue(
            "Blue Accents interlock subtitle must mention Custom Preset interaction",
            blueAccentsInterlockSubtitle(presetConfig, blueAccents = true).contains("Custom Preset")
        )
        val colorEditorConfig = AppearanceConfig(
            customEnabled = true,
            colorsLight = mapOf("returnKeyBlue" to 0xFFFF0000.toInt())
        )
        assertTrue(
            "Blue Accents interlock subtitle must mention Colour Editor priority",
            blueAccentsInterlockSubtitle(colorEditorConfig, blueAccents = true).contains("Colour Editor")
        )
        val glassTintConfig = AppearanceConfig(glassBackground = true, glassTint = 0xFF007AFF.toInt())
        assertTrue(
            "Background Picture interlock note must explain Glass Tint coverage",
            backgroundOverGlassTintNote(hasBackgroundPicture = true, config = glassTintConfig)!!.contains("Glass Tint")
        )
        assertNull(
            "No background interlock note when no picture is set",
            backgroundOverGlassTintNote(hasBackgroundPicture = false, config = glassTintConfig)
        )
    }
}
