package com.jboard.keyboard.service

import kotlin.math.roundToInt
import com.jboard.keyboard.i18n.tr

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import android.content.SharedPreferences
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodSubtype
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.jboard.keyboard.audio.AudioHapticFeedback
import com.jboard.keyboard.audio.SoundType
import com.jboard.keyboard.clipboard.ClipboardManagerHelper
import com.jboard.keyboard.core.JboardCore
import com.jboard.keyboard.dictation.DictationPermissionActivity
import com.jboard.keyboard.dictation.VoiceDictationEngine
import com.jboard.keyboard.dictionary.DictionaryEngine
import com.jboard.keyboard.dictionary.Trie
import com.jboard.keyboard.dictionary.UserDictionaryDb
import com.jboard.keyboard.layout.KeyDefinition
import com.jboard.keyboard.layout.KeyType
import com.jboard.keyboard.layout.KeyboardLayoutFactory
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.layout.OneHandedMode
import com.jboard.keyboard.settings.BottomBarSlotCatalog
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.SettingsActivity
import com.jboard.keyboard.settings.TopBarSlotCatalog
import com.jboard.keyboard.settings.ui.TouchOffsetResetter
import com.jboard.keyboard.theme.KeyboardTheme
import com.jboard.keyboard.theme.ThemeColors
import com.jboard.keyboard.view.ClipboardDrawerView
import com.jboard.keyboard.view.EmojiPickerView
import com.jboard.keyboard.view.JboardContextMenu
import com.jboard.keyboard.view.JboardKeyboardView
import com.jboard.keyboard.view.SuggestionStripView
import com.jboard.keyboard.writingtools.WritingToolsPanelView

class JboardInputMethodService : InputMethodService(), KeyboardActionListener {

    private val tag = "JboardInputMethodService"
    private val bottomGapDrawable = BottomGapDrawable()
    private val locationBuf = IntArray(2)
    private val screenBuf = IntArray(2)
    private var gapRetryPending = false
    private var lastLoggedOverlap = Int.MIN_VALUE
    private var lastLoggedBelowWindow = Int.MIN_VALUE
    private var lastLoggedContentBottom = Int.MIN_VALUE
    private lateinit var preferences: KeyboardPreferences
    private lateinit var themeResolver: KeyboardTheme
    private lateinit var audioHapticFeedback: AudioHapticFeedback
    private lateinit var dictionaryEngine: DictionaryEngine
    private lateinit var userDictionaryDb: UserDictionaryDb
    private lateinit var clipboardHelper: ClipboardManagerHelper
    private lateinit var voiceDictationEngine: VoiceDictationEngine
    @Volatile
    private var coreHandle: Long = 0L
    private val liveDictation = com.jboard.keyboard.dictation.LiveDictationWriter { currentInputConnection }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val checkClipRunnables = listOf(
        Runnable { if (::clipboardHelper.isInitialized) clipboardHelper.checkCurrentClip() },
        Runnable { if (::clipboardHelper.isInitialized) clipboardHelper.checkCurrentClip() }
    )

    // Views
    private var rootFrame: FrameLayout? = null
    private var rootLayout: LinearLayout? = null
    private var panelDrawable: FrostedGlassPanelDrawable? = null
    private var keyPopupOverlayView: com.jboard.keyboard.view.KeyPopupOverlayView? = null
    private var suggestionStripView: SuggestionStripView? = null
    private var contentContainer: LinearLayout? = null
    private var keyboardView: JboardKeyboardView? = null
    private var emojiPickerView: EmojiPickerView? = null
    private var clipboardDrawerView: ClipboardDrawerView? = null
    private var writingToolsView: WritingToolsPanelView? = null
    private var textEditPanelView: com.jboard.keyboard.view.TextEditPanelView? = null
    private var textEditSelectionAnchor: Int = -1
    private var wtDescribeActive = false
    private var wtSource = ""
    private var wtSelection = false
    private var appearanceCache: com.jboard.keyboard.theme.AppearanceConfig? = null

    /** Appearance settings, parsed once and refreshed when preferences change. */
    /** The keyboard type's model (null = Jboard's own), refreshed with the appearance. */
    private var modelCache: Pair<com.jboard.keyboard.theme.KeyboardModel?, Boolean> = null to false
    private fun model(): com.jboard.keyboard.theme.KeyboardModel? {
        if (!modelCache.second) modelCache = com.jboard.keyboard.theme.ThemeLibrary.activeModel(this) to true
        return modelCache.first
    }
    private fun appearance() = appearanceCache ?: themeResolver.appearance().also { appearanceCache = it }
    private var openMenu: JboardContextMenu? = null

    // State
    private var currentMode = KeyboardMode.LOWERCASE

    /** Whether the current text field is suitable for auto-capitalization (no passwords/URIs/e-mails). */
    private var autoCapEligibleField = false
    /** Whether the current text field permits autocorrection (false for URL/Email/Password/NO_SUGGESTIONS/non-text). */
    private var autocorrectEligibleField = true
    /** Link / email / plain field (KeyboardLayoutFactory.FIELD_*): web fields get "/" "@" and .com keys. */
    private var fieldKind = KeyboardLayoutFactory.FIELD_TEXT
    private var currentLanguage = LanguageLayout.QWERTY
    private var oneHandedMode = OneHandedMode.NORMAL
    private var currentTheme: ThemeColors = ThemeColors.Light
    private var emojiSearchActive = false
    private var clipboardEditActive = false

    private val wordBuffer = StringBuilder()
    private val currentWordTouches = mutableListOf<com.jboard.keyboard.dictionary.TouchPoint>()
    private val coreTouchChars = ArrayList<Char>(32)
    private val coreTouchX = ArrayList<Float>(32)
    private val coreTouchY = ArrayList<Float>(32)
    private data class PendingShortcutUndo(
        val originalTyped: String,
        val expandedBeforeCursor: String,
        val expandedAfterCursor: String,
        val timestamp: Long
    ) {
        val fullExpanded: String get() = expandedBeforeCursor + expandedAfterCursor
    }

    private data class ShortcutCommitResult(
        val cleanPhrase: String,
        val beforeCursor: String,
        val afterCursor: String,
        val hasCursorMarker: Boolean
    )

    private enum class ShortcutExpandOutcome {
        NONE,
        EXPANDED,
        EXPANDED_WITH_CURSOR
    }

    private var pendingShortcutUndo: PendingShortcutUndo? = null
    private var lastComposeEndExpandedShortcut: Boolean = false
    /** Shortcut just undone via Backspace: skip re-expanding it on the immediately following Space/punctuation. */
    private var suppressedShortcutOnce: String? = null
    /** Uptime when reopenKoreanLastSyllable() put a committed syllable back into the composer. */
    private var lastKoReopenAt = 0L
    /** Uptime when reopenVietnameseWord() last re-attached a committed word (guards stale onUpdateSelection). */
    private var lastViReopenAt: Long = 0L
    private var telexDisabledField: Boolean = false
    private var isPasswordField: Boolean = false
    private var shortcutFieldBlocked: Boolean = false
    private var shortcutEmailField: Boolean = false
    /** Uptime when Backspace last undid an autocorrection (guards stale onUpdateSelection). */
    private var lastAutocorrectUndoAt: Long = 0L
    /** Uptime of last smooth undo revert (swallows accidental held-Backspace key-repeat for 240ms). */
    private var lastUndoRevertUptimeMs: Long = 0L
    /** Uptime of previous onDelete() invocation to distinguish key-repeat (<130ms) from a fresh tap. */
    private var lastDeleteEventUptimeMs: Long = 0L
    /**
     * Set whenever the user backspaces into / manually reopens an existing word, or undoes an
     * autocorrection via Backspace. Suggestions still appear on the strip, but Space/punctuation
     * preserves the manual edit verbatim until a new word begins.
     */
    private var manualEditNoAutocorrect = false
    private var lastShiftPressTime = 0L
    private var lastSpacePressTime = 0L
    private var returnActionId = EditorInfo.IME_ACTION_NONE
    private var returnActionLabel = "return"

    /** Background single-thread executor for suggestion/prediction lookups so keystrokes never block the UI thread. */
    private val suggestionExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "jboard-suggest").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
        }
    }
    private val suggestionGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    /** Synchronous in Robolectric unit tests for determinism; async on real Android devices for 120Hz zero-jank. */
    internal var asyncSuggestionsEnabled: Boolean = !"robolectric".equals(Build.FINGERPRINT, ignoreCase = true)

    /** Settings changed while the keyboard is up (e.g. from the settings preview): restyle live. */
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == TouchOffsetResetter.PREF_RESET_AT && coreHandle != 0L) {
            JboardCore.resetTouchOffsets(coreHandle)
            clearCoreTouches()
            touchOffsetResetCountForTest++
        }
        if (key == "vi_input_method" || key == "bilingual_en_vi_enabled" || key == "vi_modern_ios_tone" ||
            key == "korean_double_tap_tense" || key == "ko_hanja_suggestions"
        ) {
            applyCoreConfig()
        }
        if (key == "ko_layout_style") {
            val flushCheonjiin = {
                if (isComposing() || !cheonjiin.isEmpty) {
                    resetComposition(commit = true)
                } else {
                    cheonjiin.reset()
                }
            }
            if (Looper.myLooper() == Looper.getMainLooper()) flushCheonjiin() else mainHandler.post(flushCheonjiin)
        }
        if (key == com.jboard.keyboard.dictionary.TextReplacementManager.KEY_SHORTCUTS_UPDATED_AT) {
            syncCoreShortcuts()
            return@OnSharedPreferenceChangeListener
        }
        if (key == "personal_ngrams_reload_at" || key == com.jboard.keyboard.settings.FullBackupManager.KEY_FULL_BACKUP_RESTORED_AT) {
            val handle = coreHandle
            if (handle != 0L) {
                JboardCore.reloadPersonalNgrams(handle)
            }
            if (::dictionaryEngine.isInitialized) {
                dictionaryEngine.undoManager.reload()
                dictionaryEngine.reloadPersonal()
            }
            syncCoreShortcuts()
        }
        mainHandler.removeCallbacks(refreshFromPrefs)
        mainHandler.postDelayed(refreshFromPrefs, 120)
    }
    private val refreshFromPrefs = Runnable {
        appearanceCache = null; modelCache = null to false
        if (rootLayout?.isAttachedToWindow == true) {
            applyNonVisualSettings()
            if (!supportsAutoCapitalization(currentLanguage) && currentMode == KeyboardMode.UPPERCASE) {
                currentMode = KeyboardMode.LOWERCASE
            }
            currentTheme = themeResolver.resolveTheme(preferences.themeMode)
            configureWindowTranslucency(window?.window)
            expandSoftInputWindow(rootFrame)
            applyCurrentTheme()
            updateKeyboardLayout()
            rootFrame?.post { updateBottomGap() }
            // Prediction / autocorrect toggles show straight away in the bar.
            if (!preferences.predictiveTextEnabled) suggestionStripView?.clearSuggestions()
            else if (wordBuffer.isEmpty()) updateNextWordPredictions() else updateSuggestions()
        }
    }

    /**
     * Settings that aren't drawn (languages, one-handed side, dictation and translation
     * options): applied when the keyboard opens and again whenever a setting changes
     * while it's open, so every toggle takes effect immediately.
     */
    private fun updateSecondaryLanguages() {
        val langs = preferences.enabledLanguages
        dictionaryEngine.setSecondaryLanguages(
            if (preferences.multilingualTyping && currentLanguage.isLatin && currentLanguage != LanguageLayout.VIETNAMESE) {
                langs.filter { it.isLatin && it != LanguageLayout.VIETNAMESE }
            } else emptyList()
        )
    }

    private fun coreLangCode(lang: LanguageLayout = currentLanguage): Int = when (lang) {
        LanguageLayout.VIETNAMESE -> JboardCore.LANG_VI
        LanguageLayout.KOREAN -> JboardCore.LANG_KO
        else -> JboardCore.LANG_EN
    }

    private fun currentCorePrefix(): String = when (currentLanguage) {
        LanguageLayout.VIETNAMESE -> viComposing
        LanguageLayout.KOREAN -> koWordBuffer.toString()
        else -> wordBuffer.toString()
    }

    private fun applyCoreConfig() {
        if (coreHandle == 0L) return
        val isVni = preferences.viInputMethod == KeyboardPreferences.VI_INPUT_VNI
        JboardCore.viConfig(
            handle = coreHandle,
            modernIosTone = preferences.viModernIosTone,
            wToU = !isVni,
            enPassthrough = true
        )
        JboardCore.viInputMethod(coreHandle, isVni)
        JboardCore.setBilingualEnVi(coreHandle, preferences.bilingualEnViEnabled)
        JboardCore.setKoConfig(
            handle = coreHandle,
            doubleTapTense = preferences.koDoubleTapTense,
            hanjaEnabled = preferences.koHanjaSuggestions
        )
        syncCoreShortcuts()
    }

    /** Pushes shortcuts + personal / learned words to the Rust core (incremental, off the UI thread). */
    private val coreShortcutSync = CoreShortcutSync { work ->
        if (asyncSuggestionsEnabled) {
            try { suggestionExecutor.execute(work) } catch (_: java.util.concurrent.RejectedExecutionException) {}
        } else {
            work.run()
        }
    }

    private fun syncCoreShortcuts(force: Boolean = false) {
        if (!::dictionaryEngine.isInitialized) return
        coreShortcutSync.sync(
            handle = coreHandle,
            textReplacements = dictionaryEngine.textReplacementManager,
            globalInstantExpand = preferences.globalInstantExpand,
            userDictionary = if (::userDictionaryDb.isInitialized) userDictionaryDb else null,
            force = force
        )
    }

    private fun recordCoreTouch(ch: Char, x: Float, y: Float) {
        if (x >= 0f && y >= 0f && coreTouchChars.size < 64) {
            coreTouchChars.add(ch.lowercaseChar())
            coreTouchX.add(x)
            coreTouchY.add(y)
        }
    }

    private fun popCoreTouch() {
        if (coreTouchChars.isNotEmpty()) {
            val last = coreTouchChars.size - 1
            coreTouchChars.removeAt(last)
            coreTouchX.removeAt(last)
            coreTouchY.removeAt(last)
        }
    }

    private fun clearCoreTouches() {
        coreTouchChars.clear()
        coreTouchX.clear()
        coreTouchY.clear()
    }

    private fun snapshotCoreTouchCoords(): Pair<FloatArray?, FloatArray?> {
        val n = minOf(coreTouchX.size, coreTouchY.size)
        if (n <= 0) return null to null
        return FloatArray(n) { coreTouchX[it] } to FloatArray(n) { coreTouchY[it] }
    }

    private fun isAutocorrectEligibleInputType(inputType: Int): Boolean = InputFieldPolicy.isAutocorrectEligible(inputType)

    private fun isAutocorrectAllowedForCurrentField(): Boolean {
        if (!preferences.autocorrectEnabled) return false
        if (!autocorrectEligibleField) return false
        if (fieldKind == KeyboardLayoutFactory.FIELD_EMAIL) return false
        return true
    }

    private fun isViKoSpatialAutocorrectAllowed(): Boolean =
        isAutocorrectAllowedForCurrentField() && preferences.viKoSpatialAutocorrectEnabled

    private fun isPasswordInputType(inputType: Int): Boolean = InputFieldPolicy.isPassword(inputType)

    internal fun isManualEditNoAutocorrectForTest(): Boolean = manualEditNoAutocorrect
    internal fun undoManagerForTest() = dictionaryEngine.undoManager
    internal fun isPasswordFieldForTest(): Boolean = isPasswordField
    internal fun clipboardHistoryEnabledForTest(): Boolean = clipboardHelper.historyEnabled()
    internal fun wordBufferForTest(): String = wordBuffer.toString()

    private fun flushAcceptedCoreTouches() {
        if (!isIncognito() && !isPasswordField && coreHandle != 0L && preferences.adaptiveTouchOffset && coreTouchChars.isNotEmpty()) {
            val n = coreTouchChars.size
            val chars = CharArray(n) { coreTouchChars[it] }
            val xs = FloatArray(n) { coreTouchX[it] }
            val ys = FloatArray(n) { coreTouchY[it] }
            JboardCore.recordAcceptedTouches(coreHandle, coreLangCode(), chars, xs, ys)
        }
        clearCoreTouches()
    }

    private var accentBarActive = false
    private var loupeActive = false
    private var trackEditHistory = false

    internal var hideSelfRequestCountForTest = 0
        private set

    override fun requestHideSelf(flags: Int) {
        hideSelfRequestCountForTest++
        super.requestHideSelf(flags)
    }

    private fun isLandscape(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun effectiveTopSpacingDp(): Int =
        if (isLandscape() && preferences.landscapeTopSpacingDp >= 0) preferences.landscapeTopSpacingDp else preferences.topSpacingDp

    private fun effectiveBottomSpacingDp(): Int =
        if (isLandscape() && preferences.landscapeBottomSpacingDp >= 0) preferences.landscapeBottomSpacingDp else preferences.bottomSpacingDp

    private fun updateTopBarVisibility() {
        val mainShowing = keyboardView?.visibility == View.VISIBLE
        // A clipboard offer never brings a hidden Top Bar back (Settings: "clipboard suggestions will
        // not appear until Top Bar is enabled").
        val showBar = !translateActive && mainShowing && (preferences.showTopBar || accentBarActive || loupeActive)
        suggestionStripView?.visibility = if (showBar) View.VISIBLE else View.GONE
        // When Top Bar is hidden, add customizable topSpacingDp padding above the keys
        // so the rounded Liquid Glass / keyboard top corners never clip Q/P.
        val topPadPx = if (!showBar && mainShowing) {
            (effectiveTopSpacingDp() * resources.displayMetrics.density).toInt()
        } else 0
        contentContainer?.setPadding(0, topPadPx, 0, 0)
    }

    fun topBarVisibilityForTest(): Int = suggestionStripView?.visibility ?: View.GONE

    private fun syncTopBarSlots() {
        val strip = suggestionStripView ?: return
        val effective = preferences.topBarSlots.map { action ->
            if (action == TopBarSlotCatalog.ACTION_DICTATION && !preferences.dictationEnabled) {
                TopBarSlotCatalog.ACTION_NONE
            } else {
                action
            }
        }
        strip.setTopBarSlots(
            effective.getOrElse(TopBarSlotCatalog.LEFT_OUTER) { TopBarSlotCatalog.ACTION_NONE },
            effective.getOrElse(TopBarSlotCatalog.LEFT_INNER) { TopBarSlotCatalog.ACTION_NONE },
            effective.getOrElse(TopBarSlotCatalog.RIGHT_INNER) { TopBarSlotCatalog.ACTION_NONE },
            effective.getOrElse(TopBarSlotCatalog.RIGHT_OUTER) { TopBarSlotCatalog.ACTION_NONE }
        )
        trackEditHistory = preferences.swipeUndoRedo ||
            TopBarSlotCatalog.ACTION_UNDO in effective ||
            TopBarSlotCatalog.ACTION_REDO in effective
        syncTopBarActiveStates()
    }

    private fun syncTopBarActiveStates() {
        val strip = suggestionStripView ?: return
        val active = HashSet<String>(5)
        if (voiceDictationEngine.isDictationActive || strip.micActive) active.add(TopBarSlotCatalog.ACTION_DICTATION)
        if (currentMode == KeyboardMode.NUMPAD) active.add(TopBarSlotCatalog.ACTION_NUMPAD)
        if (isIncognito()) active.add(TopBarSlotCatalog.ACTION_INCOGNITO)
        if (preferences.oneHandedMode != OneHandedMode.NORMAL) active.add(TopBarSlotCatalog.ACTION_ONE_HANDED)
        if (isFloating()) active.add(TopBarSlotCatalog.ACTION_FLOATING)
        strip.setActiveSlotActions(active)
    }

    private fun toggleOneHandedFromTopBar() {
        val next = if (preferences.oneHandedMode == OneHandedMode.NORMAL) {
            OneHandedMode.RIGHT_DOCKED
        } else {
            OneHandedMode.NORMAL
        }
        if (next != OneHandedMode.NORMAL) {
            var exitedFloating = false
            if (preferences.floatingKeyboard) {
                preferences.floatingKeyboard = false
                exitedFloating = true
            }
            if (preferences.splitKeyboard) {
                preferences.splitKeyboard = false
            }
            if (exitedFloating) {
                configureWindowTranslucency(window?.window)
                expandSoftInputWindow(rootFrame)
            }
            onOneHandedModeChange(next)
            if (exitedFloating) {
                applyCurrentTheme()
            }
        } else {
            onOneHandedModeChange(OneHandedMode.NORMAL)
        }
    }

    fun handleTopBarSlotTap(actionId: String) {
        if (actionId == com.jboard.keyboard.theme.KeyboardModel.TOOL_TRANSLATE) {
            if (translationOn()) startTranslate() else openSettings()
            return
        }
        when (TopBarSlotCatalog.normalizeAction(actionId)) {
            TopBarSlotCatalog.ACTION_DICTATION -> suggestionStripView?.onMicRequested?.invoke() ?: toggleDictation()
            TopBarSlotCatalog.ACTION_CLIPBOARD -> suggestionStripView?.onClipboardRequested?.invoke() ?: showClipboardDrawer()
            TopBarSlotCatalog.ACTION_TOOLS -> suggestionStripView?.onToolsRequested?.invoke() ?: showToolsBar(null)
            TopBarSlotCatalog.ACTION_EMOJI -> showEmojiPicker()
            TopBarSlotCatalog.ACTION_TEXT_EDIT -> showTextEditPanel()
            TopBarSlotCatalog.ACTION_NUMPAD -> toggleNumpad()
            TopBarSlotCatalog.ACTION_UNDO -> runEditTool("undo")
            TopBarSlotCatalog.ACTION_REDO -> runEditTool("redo")
            TopBarSlotCatalog.ACTION_INCOGNITO -> {
                toggleIncognito()
                applyCurrentTheme()
            }
            TopBarSlotCatalog.ACTION_ONE_HANDED -> toggleOneHandedFromTopBar()
            TopBarSlotCatalog.ACTION_FLOATING -> toggleFloating()
            TopBarSlotCatalog.ACTION_LANGUAGE -> onLanguageSwitch()
            TopBarSlotCatalog.ACTION_SETTINGS -> openSettings()
            TopBarSlotCatalog.ACTION_HIDE -> requestHideSelf(0)
            TopBarSlotCatalog.ACTION_SELECT_ALL -> runEditTool("select_all")
            TopBarSlotCatalog.ACTION_PASTE -> runEditTool("paste")
            TopBarSlotCatalog.ACTION_COPY -> runEditTool("copy")
        }
    }

    fun handleTopBarSlotLongPress(actionId: String, anchor: RectF) {
        if (TopBarSlotCatalog.normalizeAction(actionId) == TopBarSlotCatalog.ACTION_LANGUAGE) {
            val strip = suggestionStripView ?: return
            openMenu?.dismiss()
            val menu = buildGlobeContextMenu()
            openMenu = menu
            val alignRight = anchor.centerX() > strip.width / 2f
            val x = if (alignRight) anchor.right else anchor.left
            menu.show(strip, x, anchor.bottom, below = true, alignRight = alignRight)
        }
    }

    private fun applyNonVisualSettings() {
        suggestionStripView?.onSwipe = if (preferences.swipeUndoRedo) { dir -> undoRedo(redo = dir > 0) } else null
        syncTopBarSlots()
        updateTopBarVisibility()
        syncVisiblePanelHeight()
        panelDrawable?.cornerRadius = preferences.topCornerRadiusDp * resources.displayMetrics.density
        updateBlurBackdrop()
        suggestionStripView?.invalidate()
        // Keep the language inside the user's keyboard list.
        val langs = preferences.enabledLanguages
        // Settings switched the keyboard language (App Language follows through to here).
        val active = preferences.activeLanguage
        if (active != currentLanguage && active in langs) {
            if (isComposing()) resetComposition(commit = true)
            currentLanguage = active
            dictionaryEngine.setLanguage(currentLanguage)
        }
        if (currentLanguage !in langs) {
            currentLanguage = langs.first()
            dictionaryEngine.setLanguage(currentLanguage)
        }
        ensureLanguagePacks(currentLanguage)
        oneHandedMode = preferences.oneHandedMode
        audioHapticFeedback.soundPack = preferences.soundPack
        audioHapticFeedback.hapticPattern = preferences.hapticPattern
        audioHapticFeedback.customPulseMs = preferences.hapticCustomMs
        updateSecondaryLanguages()
        applyCoreConfig()
        voiceDictationEngine.autoCapitalize = preferences.dictationAutoPunctuation
        if (!preferences.dictationEnabled && voiceDictationEngine.isDictationActive) { voiceDictationEngine.stopListening(); setDictationUi(false) }
        if (!translationOn() && translateActive) endTranslate()
        syncEmojiPickerBottomBar()
        applyIncognito()
    }

    private fun syncEmojiPickerBottomBar(picker: EmojiPickerView? = emojiPickerView) {
        val showBottom = preferences.keysBelowKeyboard && !isShortLandscape()
        // Settings › Bottom Bar. "Emoji" means nothing inside the Emoji panel: that button stays empty there.
        val (left, right) = bottomBarSlotActions()
        fun custom(a: String) = a.takeIf { it != BottomBarSlotCatalog.ACTION_AUTO }
        fun shown(a: String) = a != TopBarSlotCatalog.ACTION_NONE && a != TopBarSlotCatalog.ACTION_EMOJI
        picker?.setBarActions(custom(left), custom(right))
        picker?.showBottomBar = showBottom
        picker?.showGlobe = showBottom && if (left == BottomBarSlotCatalog.ACTION_AUTO) preferences.enabledLanguages.size > 1 else shown(left)
        picker?.showMic = showBottom && if (right == BottomBarSlotCatalog.ACTION_AUTO) preferences.dictationEnabled && preferences.showMicKey else shown(right)
        picker?.applyOrientationMetrics()
    }

    /** Settings › Bottom Bar (left, right): a slot whose feature is off (Dictation) counts as empty. */
    private fun bottomBarSlotActions(): Pair<String, String> {
        val slots = preferences.bottomBarSlots.map {
            if (it == TopBarSlotCatalog.ACTION_DICTATION && !preferences.dictationEnabled) TopBarSlotCatalog.ACTION_NONE else it
        }
        return slots[BottomBarSlotCatalog.LEFT] to slots[BottomBarSlotCatalog.RIGHT]
    }

    override fun onBarAction(actionId: String) = handleTopBarSlotTap(actionId)

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        JboardContextMenu.dismissAll()
        syncSuggestionStripHeight()
        keyboardView?.refreshSize()
        updateKeyboardLayout()
        syncEmojiPickerBottomBar()
        clipboardDrawerView?.refreshClips()
        textEditPanelView?.applyOrientationMetrics()
        syncVisiblePanelHeight()
        val isLand = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        panelDrawable?.image = com.jboard.keyboard.theme.KeyboardBackgrounds.bitmap(this, isLand)
        updateBottomGap()
    }

    override fun onCreate() {
        super.onCreate()
        running = java.lang.ref.WeakReference(this)
        com.jboard.keyboard.view.Motion.fontDir = com.jboard.keyboard.settings.CustomFonts.dir(this)
        preferences = KeyboardPreferences(this)
        com.jboard.keyboard.settings.FirstRun.decide(this, preferences)
        themeResolver = KeyboardTheme(this)
        audioHapticFeedback = AudioHapticFeedback(this)
        dictionaryEngine = DictionaryEngine.shared(this)
        userDictionaryDb = UserDictionaryDb.getInstance(this)
        coreHandle = if (JboardCore.isNativeLoaded) {
            JboardCore.initFromAssets(this)
        } else {
            JboardCore.init(
                stateDir = java.io.File(filesDir, "jboard_core").apply { mkdirs() }.absolutePath
            )
        }
        if (JboardCore.isNativeLoaded && coreHandle != 0L) {
            Log.i(tag, "JboardCore native library loaded (handle=$coreHandle)")
        } else if (JboardCore.isNativeLoaded) {
            Log.e(tag, "JboardCore native library loaded but initFromAssets returned handle=0")
        } else {
            Log.w(
                tag,
                "JboardCore native library unavailable; running JVM fallback (handle=$coreHandle)",
                JboardCore.nativeLoadError
            )
        }
        if (coreHandle != 0L) {
            JboardCore.registerActiveHandle(coreHandle)
            dictionaryEngine.externalCoreHandle = coreHandle
        }
        applyCoreConfig()
        // A language that just finished loading (e.g. right after its download): the bar was
        // empty while it loaded, so show its predictions now if nothing is being typed.
        dictionaryEngine.onLanguageLoaded = { lang ->
            mainHandler.post { if (lang == currentLanguage && wordBuffer.isEmpty()) updateNextWordPredictions() }
        }
        clipboardHelper = ClipboardManagerHelper(this)
        voiceDictationEngine = VoiceDictationEngine(this)

        preferences.setUpKeyboardLanguageOnce()
        currentLanguage = preferences.activeLanguage
        oneHandedMode = preferences.oneHandedMode
        dictionaryEngine.setLanguage(currentLanguage)
        getSharedPreferences("jboard_prefs", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(prefListener)

        clipboardHelper.historyEnabled = { preferences.clipboardHistoryEnabled && !isIncognito() && !isPasswordField }
        clipboardHelper.startListening()
        clipboardHelper.onNewClipAvailable = { clip ->
            mainHandler.post {
                if (preferences.clipboardAutoSuggest && preferences.showTopBar && clip != pastedClip) {
                    clipOfferedAt = android.os.SystemClock.uptimeMillis()
                    suggestionStripView?.showQuickPaste(clip)
                    updateTopBarVisibility()
                    mainHandler.removeCallbacks(expireQuickPaste)
                    mainHandler.postDelayed(expireQuickPaste, com.jboard.keyboard.clipboard.ClipboardManagerHelper.OFFER_FOR_MS)
                }
            }
        }
        clipboardHelper.onNewMediaClipAvailable = { entry ->
            mainHandler.post {
                val key = entry.mediaPath ?: entry.uriString ?: entry.text
                if (preferences.clipboardAutoSuggest && preferences.showTopBar && key != pastedClip) {
                    clipOfferedAt = android.os.SystemClock.uptimeMillis()
                    suggestionStripView?.showQuickPasteMedia(entry)
                    updateTopBarVisibility()
                    mainHandler.removeCallbacks(expireQuickPaste)
                    mainHandler.postDelayed(expireQuickPaste, com.jboard.keyboard.clipboard.ClipboardManagerHelper.OFFER_FOR_MS)
                }
            }
        }

        // Dictation
        voiceDictationEngine.textBeforeProvider = {
            liveDictation.clearLive()
            try { currentInputConnection?.getTextBeforeCursor(64, 0)?.toString() ?: "" } catch (_: Exception) { "" }
        }
        voiceDictationEngine.onTextRecognized = { text ->
            liveDictation.final(text)
            updateNextWordPredictions()
        }
        voiceDictationEngine.onCommandRecognized = { command ->
            val ic = currentInputConnection
            // The spoken command itself may be showing as live words: take those away first.
            if (command != VoiceDictationEngine.VoiceCommand.STOP) liveDictation.clearLive()
            when (command) {
                VoiceDictationEngine.VoiceCommand.DELETE_LAST_WORD -> {
                    val before = ic?.getTextBeforeCursor(50, 0)?.toString() ?: ""
                    val trimmed = before.trimEnd()
                    val lastWord = trimmed.substringAfterLast(' ', trimmed)
                    if (lastWord.isNotEmpty()) ic?.deleteSurroundingText(before.length - trimmed.length + lastWord.length, 0)
                }
                VoiceDictationEngine.VoiceCommand.SELECT_ALL -> ic?.performContextMenuAction(android.R.id.selectAll)
                VoiceDictationEngine.VoiceCommand.CLEAR_ALL -> {
                    ic?.performContextMenuAction(android.R.id.selectAll)
                    ic?.commitText("", 1)
                }
                VoiceDictationEngine.VoiceCommand.NEW_LINE -> ic?.commitText("\n", 1)
                VoiceDictationEngine.VoiceCommand.NEW_PARAGRAPH -> ic?.commitText("\n\n", 1)
                VoiceDictationEngine.VoiceCommand.STOP -> setDictationUi(false)
            }
        }
        voiceDictationEngine.onPartialTextRecognized = { partial ->
            suggestionStripView?.setDictationStatus(partial)
            // iOS: the words appear in the field as they're spoken.
            if (!wtDescribeActive && !emojiSearchActive) liveDictation.partial(partial)
        }
        voiceDictationEngine.onStatusChanged = { status ->
            if (voiceDictationEngine.isDictationActive) suggestionStripView?.setDictationStatus(status)
        }
        voiceDictationEngine.onPermissionNeeded = { requestAudioPermission() }
        voiceDictationEngine.enginePreference = {
            com.jboard.keyboard.dictation.VoskModels.preferHighAccuracy = preferences.voskHighAccuracy
            preferences.dictationEngine
        }
        voiceDictationEngine.onUnavailable = { message ->
            setDictationUi(false)
            showStripMessage(message)
        }
        voiceDictationEngine.onDictationStateChanged = { listening -> if (!listening) setDictationUi(false) }
    }

    override fun onConfigureWindow(win: Window, isFullscreen: Boolean, isCandidatesOnly: Boolean) {
        super.onConfigureWindow(win, isFullscreen, isCandidatesOnly)
        configureWindowTranslucency(win)
    }

    private fun configureWindowTranslucency(win: Window?) {
        if (win == null) return
        win.setFormat(PixelFormat.TRANSLUCENT)
        // Transparent everywhere except the strip *below* our content (the system
        // navigation-bar / gesture-handle area), which gets the keyboard colour so the
        // keyboard visually reaches the bottom edge instead of floating over a gap.
        win.setBackgroundDrawable(if (useWindowBlur()) blurShapeDrawable() else bottomGapDrawable)
        win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            win.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                // Never blur the whole screen; only the window background (keyboard area).
                win.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                // The blur covers the whole window, so it is only switched on once the
                // window is known to be keyboard-sized (see checkBlurWindowSize).
                win.setBackgroundBlurRadius(if (useWindowBlur() && blurWindowVerified) blurRadiusPx() else 0)
                watchBlurWindowSize(win)
                listenForSystemBlurChanges()
            } catch (_: Throwable) {}
        }
    }

    private fun blurRadiusPx() = (30 * resources.displayMetrics.density).toInt()

    /** Battery Saver, "Reduce transparency" etc. switch cross-window blur on/off: follow live. */
    private var blurListener: java.util.function.Consumer<Boolean>? = null

    private fun listenForSystemBlurChanges() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || blurListener != null) return
        val wm = getSystemService(WindowManager::class.java) ?: return
        val l = java.util.function.Consumer<Boolean> { _ ->
            mainHandler.post {
                configureWindowTranslucency(window?.window)
                expandSoftInputWindow(rootFrame)
                applyCurrentTheme()
            }
        }
        try { wm.addCrossWindowBlurEnabledListener(mainExecutor, l); blurListener = l } catch (_: Throwable) {}
    }

    /** Window blur verified to cover only the keyboard on this device (this session). */
    private var blurWindowVerified = false
    private var blurSizeWatcherAdded = false

    /**
     * Some systems (Xiaomi HyperOS / MIUI and others) keep the IME window taller than the
     * keyboard even when it asks to wrap its content; window blur there would blur the
     * app above the keyboard too. Measured each session once the window has really been
     * asked to wrap (an earlier version measured too early, flagged every phone and
     * stored it — that stored flag is ignored now). Those phones get the backdrop blur.
     */
    private var windowTooTall = false

    private fun watchBlurWindowSize(win: Window) {
        if (blurSizeWatcherAdded) return
        blurSizeWatcherAdded = true
        win.decorView.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val content = rootLayout ?: return@addOnLayoutChangeListener
            if (content.height > 0 && v.height > 0) checkBlurWindowSize(v.height, content.height)
            updateBlurBackdrop()
        }
    }

    /**
     * Called with the IME window's and the keyboard's laid-out heights. [wrapRequested]:
     * the window has been asked to wrap the keyboard (else this is the old full-height
     * layout and says nothing about the phone).
     */
    fun checkBlurWindowSize(windowHeight: Int, keyboardHeight: Int,
                            wrapRequested: Boolean = window?.window?.attributes?.height == ViewGroup.LayoutParams.WRAP_CONTENT) {
        blurDebug = "window ${windowHeight}px, keyboard ${keyboardHeight}px" + if (!wrapRequested) ", not wrapped yet" else ""
        if (!blurWanted() || windowTooTall || !wrapRequested) return
        val win = window?.window
        if (blurFitsWindow(windowHeight, keyboardHeight, resources.displayMetrics.density)) {
            if (!blurWindowVerified) {
                blurWindowVerified = true
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) try { win?.setBackgroundBlurRadius(blurRadiusPx()) } catch (_: Throwable) {}
                mainHandler.post { applyCurrentTheme() }
            }
        } else {
            android.util.Log.i("IOSKeyboard", "IME window ${windowHeight}px for a ${keyboardHeight}px keyboard: using the backdrop blur")
            windowTooTall = true
            blurWindowVerified = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) try { win?.setBackgroundBlurRadius(0) } catch (_: Throwable) {}
            mainHandler.post {
                configureWindowTranslucency(window?.window)
                expandSoftInputWindow(rootFrame)
                applyCurrentTheme()
            }
        }
    }

    private val blurBackdrop by lazy { BlurBackdrop(this) }
    private var backdropRefused = false

    /**
     * Phones that keep the keyboard window full-screen get the blur from a keyboard-sized
     * window behind the keyboard instead (see BlurBackdrop).
     */
    private fun useBackdropBlur(): Boolean {
        if (backdropRefused) return false
        return windowTooTall && blurWanted()
    }

    private var backdropPlacePending = false

    /**
     * Keeps the backdrop exactly under the keyboard panel. Layout passes (Return, caps,
     * the prediction bar, the app resizing its text box) are coalesced into one move per
     * frame, and a half-laid-out moment never tears the backdrop down: that used to drop
     * the blur, switch the glass to its frosted colour and fade the blur back in — a dark
     * shade flashing over the keys on every Return (1.5.8 bug, video). It is hidden only
     * when the keyboard itself hides (onFinishInputView / onWindowHidden) or blur goes off.
     */
    private fun updateBlurBackdrop() {
        if (!useBackdropBlur()) {
            if (blurBackdrop.isShowing) blurBackdrop.hide()
            return
        }
        if (backdropPlacePending) return
        val content = rootLayout ?: return
        backdropPlacePending = true
        content.postOnAnimation { backdropPlacePending = false; placeBlurBackdrop() }
    }

    private fun placeBlurBackdrop() {
        val content = rootLayout ?: return
        if (!useBackdropBlur()) { if (blurBackdrop.isShowing) blurBackdrop.hide(); return }
        // Mid-layout or hidden for a moment: leave the backdrop as it is.
        if (!(inputViewShownForTest ?: isInputViewShown) || !content.isShown || content.height == 0 || content.width == 0) return
        val wasShowing = blurBackdrop.isShowing
        val loc = IntArray(2); content.getLocationOnScreen(loc)
        val r = android.graphics.Rect(loc[0], loc[1], loc[0] + content.width, loc[1] + content.height)
        if (!blurBackdrop.show(window?.window?.decorView?.windowToken ?: backdropTokenForTest, r, preferences.topCornerRadiusDp * resources.displayMetrics.density, blurRadiusPx())) {
            blurDebug += ", backdrop refused"
            backdropRefused = true
            applyCurrentTheme()
        } else if (!wasShowing) applyCurrentTheme() // the glass can clear up now that the blur is there
    }

    /** Tests: backdrop window state. */
    fun backdropForTest(): Pair<Boolean, Int> = blurBackdrop.isShowing to blurBackdrop.createdCount
    /** Tests: the harness has no real IME window (no token, never "shown"). */
    var backdropTokenForTest: android.os.IBinder? = null
    var inputViewShownForTest: Boolean? = null


    /** Tests: dictation shows [partial] live, then recognises [final] (commands included). */
    fun dictateForTest(partial: String, final: String) {
        voiceDictationEngine.onPartialTextRecognized?.invoke(partial)
        voiceDictationEngine.speakForTest(final)
    }

    /**
     * A blur is really behind the glass right now: the window blur once the window was
     * measured keyboard-sized (and the radius set), or the backdrop window while it shows.
     * Until then the glass stays frosted — "blur allowed" alone used to make the panel
     * 88% see-through with nothing blurring behind it (it looked like plain transparency).
     */
    private fun hasRealBlur() = isWindowBlurActive() || (useBackdropBlur() && blurBackdrop.isShowing)

    /** For the Settings status line: what the glass is doing on this phone right now. */
    enum class BlurStatus { WORKING, WAITING, OFF_IN_SETTINGS, OFF_BY_ANDROID, UNSUPPORTED }

    /** Short technical note for testers (Settings shows it when blur isn't running). */
    @Volatile var blurDebug: String = "keyboard not measured yet"
        private set

    fun blurStatus(): BlurStatus {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return BlurStatus.UNSUPPORTED
        if (!::themeResolver.isInitialized) return BlurStatus.WAITING
        val cfg = appearance()
        if (!cfg.glassBackground || !cfg.glassBlur) return BlurStatus.OFF_IN_SETTINGS
        if (!blurWanted()) return BlurStatus.OFF_BY_ANDROID
        return if (hasRealBlur()) BlurStatus.WORKING else BlurStatus.WAITING
    }

    /** Tests: pretend the system does (or doesn't) support cross-window blur. */
    var crossWindowBlurForTest: Boolean? = null

    /** True when the blur rectangle (the window) is about the keyboard's size. */
    fun isWindowBlurActive(): Boolean = useWindowBlur() && blurWindowVerified

    /** Tests: the blur that applies now ("window", "backdrop" or "none"). */
    fun blurModeForTest(): String = when { useWindowBlur() -> "window"; useBackdropBlur() -> "backdrop"; else -> "none" }

    /** Tests: the panel colour actually drawn behind the keys. */
    fun panelFillForTest(): Int = panelDrawable?.fillColor ?: 0

    /**
     * Liquid Glass blur: Android 12+ can blur what is behind a window (the app under the
     * keyboard). It needs the window to be exactly keyboard-sized, so in this mode the
     * IME window wraps its content instead of using the full-height window from the
     * bottom-gap fix. Off when the user turns blur off, when Liquid Glass is off, or when
     * the system disables cross-window blur (e.g. battery saver).
     */
    private fun useWindowBlur(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !::themeResolver.isInitialized) return false
        val cfg = appearance()
        if (!cfg.glassBackground || !cfg.glassBlur || isFloating()) return false
        return blurWanted() && !windowTooTall
    }

    /** Liquid Glass with blur is on and the system allows cross-window blur right now. */
    private fun blurWanted(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !::themeResolver.isInitialized) return false
        val cfg = appearance()
        if (!cfg.glassBackground || !cfg.glassBlur || isFullscreenMode) return false
        crossWindowBlurForTest?.let { return it }
        val wm = getSystemService(WindowManager::class.java) ?: return false
        return try { wm.isCrossWindowBlurEnabled } catch (_: Throwable) { false }
    }

    /** Transparent window background whose rounded shape the system blur follows. */
    private fun blurShapeDrawable() = android.graphics.drawable.GradientDrawable().apply {
        setColor(0x01FFFFFF)
        cornerRadius = preferences.topCornerRadiusDp * resources.displayMetrics.density
    }

    @Suppress("DEPRECATION")
    private fun applySystemBarColors() {
        val win = window?.window ?: return
        // Solid keyboards: opaque so the navigation-bar area cannot read as a gap.
        // Liquid Glass: the same see-through glass colour as the panel.
        // Under a gradient: the colour it ends in.
        val bg = currentTheme.backgroundFill?.bottom()
            ?: if (appearance().glassBackground) currentTheme.keyboardBackground else opaqueBackground()
        bottomGapDrawable.color = bg
        // Pre-Android 15: the system draws the nav bar outside our window, so tint it.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            win.navigationBarColor = bg
        }
        WindowInsetsControllerCompat(win, win.decorView).isAppearanceLightNavigationBars = !currentTheme.isDark
    }

    /** App language the keyboard's own text (panels, menus) was built in. */
    private var builtLanguage = ""

    override fun onCreateInputView(): View {
        com.jboard.keyboard.i18n.I18n.init(this)
        builtLanguage = com.jboard.keyboard.i18n.I18n.current
        // Panels are built lazily inside the old view tree: start them afresh.
        emojiPickerView = null; clipboardDrawerView = null; writingToolsView = null; translatePanel = null; textEditPanelView = null
        configureWindowTranslucency(window?.window)
        currentTheme = themeResolver.resolveTheme(preferences.themeMode)
        val density = resources.displayMetrics.density

        val frame = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        rootFrame = frame

        panelDrawable = FrostedGlassPanelDrawable(density).apply {
            cornerRadius = preferences.topCornerRadiusDp * density
        }
        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
            background = panelDrawable
        }
        // The backdrop follows the panel through every layout (coalesced per frame).
        rootLayout?.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateBlurBackdrop() }
        frame.addView(rootLayout)

        keyPopupOverlayView = com.jboard.keyboard.view.KeyPopupOverlayView(this).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            setTheme(currentTheme)
        }
        frame.addView(keyPopupOverlayView)

        // Language data downloading (tiny APK): covers the keyboard, swallows touches.
        languageOverlay = com.jboard.keyboard.view.LanguageDownloadOverlay(this).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, 0, Gravity.BOTTOM)
            applyTheme(currentTheme)
            onRetry = { ensureLanguagePacks(currentLanguage) }
            onUsePrevious = { languageBeforeDownload?.let { prev -> languageBeforeDownload = null; onLanguageSelected(prev) } }
        }
        frame.addView(languageOverlay)
        rootLayout?.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> sizeLanguageOverlay(v) }

        // 0. Grab handle (floating keyboard only): drag it to move, tap ⤓ to dock back.
        floatHandle = FloatHandleView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (26 * density).toInt())
            visibility = View.GONE
            onMoved = { dx, dy -> moveFloatingKeyboard(dx, dy) }
            onReleased = { saveFloatingPosition() }
            onDockRequested = {
                preferences.floatingKeyboard = false
                applyFloating()
                updateKeyboardLayout()
            }
        }
        rootLayout?.addView(floatHandle)

        // 1. Prediction bar
        suggestionStripView = SuggestionStripView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (46 * density).toInt())
            onCandidateSelected = { candidate -> commitCandidate(candidate) }
            onCandidateLongPressed = { candidate, anchor -> showRemoveSuggestionMenu(candidate, anchor) }
            onQuickPasteSelected = { pasteText ->
                pasteTextReplacingComposing(pasteText)
                clipPasted(pasteText)
            }
            onQuickPasteMediaSelected = { entry ->
                commitMediaClip(entry)
                clipPasted(entry.mediaPath ?: entry.uriString ?: entry.text)
            }
            onQuickPasteDismissed = {
                updateTopBarVisibility()
                mainHandler.removeCallbacks(expireQuickPaste)
            }
            onClipboardRequested = { showClipboardDrawer() }
            onMicRequested = { toggleDictation() }
            onToolsRequested = { showToolsBar(null) }
            onSlotTapped = { actionId -> handleTopBarSlotTap(actionId) }
            onSlotLongPressed = { actionId, anchor -> handleTopBarSlotLongPress(actionId, anchor) }
            showOrb = false
            visibility = if (preferences.showTopBar) View.VISIBLE else View.GONE
            onStatusTapped = {
                // tr("Download the offline voice model…") and similar hints open Settings.
                if (!voiceDictationEngine.isDictationActive) openSettings()
            }
            onWritingToolsRequested = { openWritingTools() }
            onSwipe = if (preferences.swipeUndoRedo) { dir -> undoRedo(redo = dir > 0) } else null
        }
        syncTopBarSlots()
        rootLayout?.addView(suggestionStripView)

        // 3. Content: emoji / clipboard panels stacked above the key area
        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        keyboardView = JboardKeyboardView(this).apply {
            actionListener = this@JboardInputMethodService
            audioHapticFeedback = this@JboardInputMethodService.audioHapticFeedback
            preferences = this@JboardInputMethodService.preferences
            popupOverlay = keyPopupOverlayView
            onKeyGridMeasured = { snapshot ->
                if (coreHandle != 0L) {
                    JboardCore.updateKeyGrid(
                        handle = coreHandle,
                        langCode = coreLangCode(snapshot.language),
                        chars = snapshot.chars,
                        cx = snapshot.centerX,
                        cy = snapshot.centerY,
                        kw = snapshot.keyWidth,
                        kh = snapshot.keyHeight
                    )
                }
            }
            touchResolver = { x, y, _, dynamicEnabled, adaptiveEnabled ->
                if (coreHandle != 0L && (dynamicEnabled || adaptiveEnabled)) {
                    val resolved = JboardCore.resolveTouch(
                        handle = coreHandle,
                        langCode = coreLangCode(currentLanguage),
                        prefix = currentCorePrefix(),
                        x = x,
                        y = y,
                        dynamicEnabled = dynamicEnabled
                    )
                    resolved.takeIf { it != '\u0000' }
                } else {
                    null
                }
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        contentContainer?.addView(keyboardView)
        rootLayout?.addView(contentContainer)

        val container = rootFrame ?: rootLayout!!
        ViewCompat.setOnApplyWindowInsetsListener(container) { _, insets ->
            container.post { updateBottomGap() }
            insets
        }
        container.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateBottomGap() }
        container.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                ViewCompat.requestApplyInsets(v)
                v.post { updateBottomGap() }
            }
            override fun onViewDetachedFromWindow(v: View) {}
        })

        updateKeyboardLayout()
        applyCurrentTheme()
        return container
    }

    override fun setInputView(view: View?) {
        super.setInputView(view)
        expandSoftInputWindow(view)
    }

    /**
     * Expands the SoftInputWindow to the full screen height and bottom-anchors the
     * input area, the approach used by simple-keyboard / HeliBoard / OpenBoard.
     *
     * Depending on Android version, OEM and navigation mode, the system may place the
     * IME window above the system navigation bar, leaving a transparent system-owned
     * strip under the keyboard that cannot be painted from inside the IME (issue #1).
     * A full-height window always reaches the physical bottom edge, and with the
     * keyboard content bottom-anchored inside it, the whole area under the key rows
     * belongs to our own view tree and is painted by the keyboard background itself.
     */
    private fun expandSoftInputWindow(inputView: View?) {
        val win = window?.window ?: return
        val blur = useWindowBlur()
        val winParams = win.attributes
        val winHeight = if (blur) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT
        if (winParams.height != winHeight) {
            winParams.height = winHeight
            win.attributes = winParams
        }
        if (inputView == null) return
        // In non-fullscreen mode the input area and our input view expand to the whole
        // window and sit at its bottom; in fullscreen mode they stay wrap-content so the
        // extracted-text area can coexist above. See setInputView and the framework's
        // internal input_method layout.
        val layoutHeight =
            if (isFullscreenMode || blur) ViewGroup.LayoutParams.WRAP_CONTENT
            else ViewGroup.LayoutParams.MATCH_PARENT
        val inputArea = win.findViewById<View?>(android.R.id.inputArea)
        if (inputArea != null) {
            anchorInputAreaToBottom(inputArea, layoutHeight)
        }
        val lp = inputView.layoutParams
        if (lp != null && lp.height != layoutHeight) {
            lp.height = layoutHeight
            inputView.layoutParams = lp
        }
    }

    private fun anchorInputAreaToBottom(inputArea: View, height: Int) {
        when (val lp = inputArea.layoutParams) {
            is LinearLayout.LayoutParams -> {
                if (lp.height != height || lp.gravity != Gravity.BOTTOM) {
                    lp.height = height
                    lp.gravity = Gravity.BOTTOM
                    inputArea.layoutParams = lp
                }
            }
            is FrameLayout.LayoutParams -> {
                if (lp.height != height || lp.gravity != Gravity.BOTTOM) {
                    lp.height = height
                    lp.gravity = Gravity.BOTTOM
                    inputArea.layoutParams = lp
                }
            }
            else -> {
                if (lp.height != height) {
                    lp.height = height
                    inputArea.layoutParams = lp
                }
            }
        }
    }

    /** The keyboard's last laid-out height, for insets asked before the next layout. */
    private var lastKeyboardHeight = 0

    override fun onComputeInsets(outInsets: InputMethodService.Insets) {
        super.onComputeInsets(outInsets)
        // The window now covers the whole screen (see expandSoftInputWindow); apps must
        // still be told that only the region below the keyboard content is occupied, and
        // only that region may intercept touches, so taps above the keyboard reach the
        // app and adjust-resize apps only shrink by the visible keyboard height.
        val content = rootLayout ?: return
        if (!content.isAttachedToWindow || content.height == 0) {
            // Not laid out yet: report the height it's about to have, so apps (Instagram's
            // comment box…) move up with the keyboard right away instead of a moment later.
            val decorH = window?.window?.decorView?.height ?: 0
            // Never fall back to the framework's guess here: with our full-height window it
            // can claim the whole screen for a moment, and apps that move their text box
            // only while the keyboard slides in (Instagram) then put it in the wrong place.
            val expected = content.measuredHeight.takeIf { it > 0 } ?: lastKeyboardHeight.takeIf { it > 0 } ?: return
            val top = (if (window?.window?.attributes?.height == ViewGroup.LayoutParams.MATCH_PARENT) decorH - expected else 0).coerceAtLeast(0)
            if (isFloating() || decorH == 0) return
            outInsets.contentTopInsets = top
            outInsets.visibleTopInsets = top
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
            outInsets.touchableRegion.set(0, top, content.measuredWidth, top + expected)
            return
        }
        content.getLocationInWindow(locationBuf)
        if (isFloating()) {
            // Floating: the app keeps its full height and stays usable around the keyboard;
            // only the keyboard itself catches touches.
            val full = window?.window?.decorView?.height ?: return
            outInsets.contentTopInsets = full
            outInsets.visibleTopInsets = full
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
            outInsets.touchableRegion.set(locationBuf[0], locationBuf[1], locationBuf[0] + content.width, locationBuf[1] + content.height)
            return
        }
        val visibleTop = locationBuf[1].coerceAtLeast(0)
        val visibleBottom = visibleTop + content.height
        lastKeyboardHeight = content.height
        outInsets.contentTopInsets = visibleTop
        outInsets.visibleTopInsets = visibleTop
        if (content.isShown) {
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
            outInsets.touchableRegion.set(0, visibleTop, content.width, visibleBottom)
        }
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        cachedIc?.invalidate() // new / restarted field: nothing cached may survive
        directComposeField = attribute != null && attribute.inputType == android.text.InputType.TYPE_NULL &&
            isTerminalPackage(attribute.packageName)
        punctSpaceRemoved = null
        pendingShortcutUndo = null
        suppressedShortcutOnce = null
        resetDoubleSpaceState()
        manualEditNoAutocorrect = false
        lastAutocorrectUndoAt = 0L
        updateInputFieldFlags(attribute?.inputType ?: 0)
        // Hardware-keyboard path may never reach onStartInputView: gate learning here too.
        if (::dictionaryEngine.isInitialized) applyIncognito()
        if (isPasswordField) editHistory.clear()
        lastUndoRevertUptimeMs = 0L
        lastDeleteEventUptimeMs = 0L
        super.onStartInput(attribute, restarting)
        wordBuffer.clear()
        currentWordTouches.clear()
        clearCoreTouches()
        viComposing = ""
        viRaw = ""
        if (coreHandle != 0L) JboardCore.viReset(coreHandle)
        resetKoState()
        suggestionStripView?.clearSuggestions()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        if (!restarting) editHistory.clear()
        ensureLanguagePacks(currentLanguage)
        if (!restarting) com.jboard.keyboard.settings.FirstRun.restoreAfterUpdate(this, preferences)
        editingFrom = null
        // App Language changed in Settings: rebuild the keyboard's text in the new language.
        com.jboard.keyboard.i18n.I18n.init(this)
        if (com.jboard.keyboard.i18n.I18n.current != builtLanguage && rootLayout != null) setInputView(onCreateInputView())
        super.onStartInputView(info, restarting)
        isPasswordField = isPasswordInputType(info?.inputType ?: 0)
        updateShortcutFieldFlags(info?.inputType ?: 0)
        updateTopBarVisibility()
        checkClipRunnables.forEach { mainHandler.removeCallbacks(it) }
        clipboardHelper.checkCurrentClip()
        // Android 13+: clipboard access requires IME window focus, which can arrive ~150ms after onStartInputView.
        mainHandler.postDelayed(checkClipRunnables[0], 220L)
        mainHandler.postDelayed(checkClipRunnables[1], 700L)
        appearanceCache = null; modelCache = null to false
        rootFrame?.post { updateBottomGap() }

        val imeAction = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val noEnterAction = ((info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        returnActionId = if (noEnterAction) EditorInfo.IME_ACTION_NONE else imeAction
        returnActionLabel = when (returnActionId) {
            EditorInfo.IME_ACTION_GO -> "go"
            EditorInfo.IME_ACTION_SEARCH -> "search"
            EditorInfo.IME_ACTION_SEND -> "send"
            EditorInfo.IME_ACTION_NEXT -> "next"
            EditorInfo.IME_ACTION_DONE -> "done"
            else -> "return"
        }

        val inputType = info?.inputType ?: 0
        val isCapSentences = (inputType and EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES) != 0
        val isCapWords = (inputType and EditorInfo.TYPE_TEXT_FLAG_CAP_WORDS) != 0
        val isCapCharacters = (inputType and EditorInfo.TYPE_TEXT_FLAG_CAP_CHARACTERS) != 0
        updateInputFieldFlags(inputType)
        fieldNoLearning = ((info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        if (!restarting) fieldIncognitoOff = false
        val autoCapWanted = preferences.autoCapitalizationEnabled && autoCapEligibleField
        val textBeforeCursor = try { currentInputConnection?.getTextBeforeCursor(48, 0)?.toString() } catch (e: Exception) { null }

        // Number, phone, and date/time fields open directly on the tailored vertical 10-key Numpad
        // (Gboard / Samsung Keyboard / iOS style).
        val numericField = InputFieldPolicy.isNumericInputType(inputType)
        currentMode = when {
            numericField -> KeyboardMode.NUMPAD
            // Auto-Capitalization off wins over the app's own caps hints (issue #5).
            !autoCapWanted -> KeyboardMode.LOWERCASE
            isCapCharacters -> KeyboardMode.CAPS_LOCK
            isCapWords -> KeyboardMode.UPPERCASE
            isCapSentences || autoCapWanted ->
                if (isAtSentenceStart(textBeforeCursor)) KeyboardMode.UPPERCASE else KeyboardMode.LOWERCASE
            else -> KeyboardMode.LOWERCASE
        }

        applyNonVisualSettings()
        if (!supportsAutoCapitalization(currentLanguage) && currentMode == KeyboardMode.UPPERCASE) {
            currentMode = KeyboardMode.LOWERCASE
        }

        currentTheme = themeResolver.resolveTheme(preferences.themeMode)
        configureWindowTranslucency(window?.window)
        expandSoftInputWindow(rootFrame)
        applyCurrentTheme()
        updateKeyboardLayout()
        showMainKeyboard()
        updateNextWordPredictions()
        // Coming back from the microphone permission screen: start what the user asked for.
        if (dictationAfterPermission && voiceDictationEngine.hasAudioPermission()) {
            dictationAfterPermission = false
            mainHandler.postDelayed({ startDictation() }, 250)
        }
    }

    // ---- Cached InputConnection: repeated reads per key are served locally (see CachingInputConnection).
    private var cachedIc: CachingInputConnection? = null
    private var cachedIcTarget: android.view.inputmethod.InputConnection? = null

    /**
     * Terminal-style field (Termux, SSH apps: inputType TYPE_NULL): composing text isn't drawn there,
     * so Telex / Hangul words are typed straight in ([DirectComposeInputConnection]).
     */
    @Volatile private var directComposeField = false
    private var directIc: DirectComposeInputConnection? = null
    private var directIcTarget: android.view.inputmethod.InputConnection? = null

    override fun getCurrentInputConnection(): android.view.inputmethod.InputConnection? {
        val raw = super.getCurrentInputConnection() ?: return null
        synchronized(this) {
            val target = if (!directComposeField) raw else {
                if (raw !== directIcTarget || directIc == null) {
                    directIc = DirectComposeInputConnection(raw)
                    directIcTarget = raw
                }
                directIc!!
            }
            if (target !== cachedIcTarget || cachedIc == null) {
                cachedIc = CachingInputConnection(target)
                cachedIcTarget = target
            }
            return cachedIc
        }
    }

    internal fun isDirectComposeFieldForTest(): Boolean = directComposeField

    /** Termux and its forks: terminals that read DEL (0x7f) as Backspace. */
    private fun isTerminalPackage(pkg: String?): Boolean =
        pkg != null && (pkg == "com.termux" || pkg.startsWith("com.termux."))

    /** Tests / diagnostics: blocking reads actually sent to the app through the current connection. */
    internal fun remoteIcReadsForTest(): Int = cachedIc?.remoteReads ?: 0

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int
    ) {
        cachedIc?.onSelectionUpdate(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (trackEditHistory || preferences.swipeUndoRedo) recordHistory()
        // "word ." → "word." leaves the cursor where it was; any other move ends the backspace undo.
        if (punctSpaceRemoved != null && (newSelStart != oldSelStart || newSelEnd != newSelStart)) punctSpaceRemoved = null
        // Don't wipe pendingShortcutUndo on the async selection callback triggered by the expansion itself!
        if (newSelStart != newSelEnd) {
            resetDoubleSpaceState()
        }
        pendingShortcutUndo?.let { undo ->
            val elapsed = System.currentTimeMillis() - undo.timestamp
            if (newSelStart != newSelEnd) {
                pendingShortcutUndo = null
            } else if (elapsed > 250L && newSelStart != oldSelStart) {
                val before = try {
                    if (undo.expandedBeforeCursor.isEmpty()) "" else
                        currentInputConnection?.getTextBeforeCursor(undo.expandedBeforeCursor.length + 4, 0)?.toString().orEmpty()
                } catch (_: Exception) { "" }
                val after = try {
                    if (undo.expandedAfterCursor.isEmpty()) "" else
                        currentInputConnection?.getTextAfterCursor(undo.expandedAfterCursor.length + 4, 0)?.toString().orEmpty()
                } catch (_: Exception) { "" }
                if (!before.endsWith(undo.expandedBeforeCursor) || !after.startsWith(undo.expandedAfterCursor)) {
                    pendingShortcutUndo = null
                }
            }
        }
        // Cursor moved away from a word being composed (Vietnamese / Korean / Japanese / Chinese): keep it as it is.
        val nowUptime = android.os.SystemClock.uptimeMillis()
        val recentlyReopenedVi = currentLanguage == LanguageLayout.VIETNAMESE &&
            viComposing.isNotEmpty() &&
            newSelStart == newSelEnd &&
            (nowUptime - lastViReopenAt) < 250L
        val recentlyReopenedKo = currentLanguage == LanguageLayout.KOREAN &&
            koComposing.isNotEmpty() &&
            newSelStart == newSelEnd &&
            (nowUptime - lastKoReopenAt) < 250L
        val recentlyUndidAutocorrect = newSelStart == newSelEnd &&
            (nowUptime - lastAutocorrectUndoAt) < 250L
        if (isComposing() && !recentlyReopenedVi && !recentlyReopenedKo && !recentlyUndidAutocorrect && (newSelStart != newSelEnd || newSelEnd != candidatesEnd)) resetComposition(commit = true)
        // Cursor moved by the user while live dictation words are showing: they step aside.
        if (liveDictation.showingLive && (newSelStart != newSelEnd || newSelEnd != candidatesEnd)) liveDictation.userEdited()
        if (keyboardView?.isTrackpadMode == true) return
        noticeAppPaste()
        if (newSelStart == newSelEnd && wordBuffer.isEmpty() && !recentlyUndidAutocorrect) {
            checkCursorWordForSuggestions()
            refreshAutoCapitalization()
        } else if (!recentlyUndidAutocorrect) {
        }
    }

    // ---------------------------------------------------------------- learning from fixes

    /** A typo the user backspaced into to fix by hand (set when the word is reopened). */
    private var editingFrom: String? = null

    /**
     * The user fixed [editingFrom] themselves and ended up with [finalWord]: if the old
     * one wasn't a word and the new one is (and they start alike), learn that fix.
     */
    private fun learnFromEdit(finalWord: String) {
        val from = editingFrom ?: return
        editingFrom = null
        val to = finalWord.trim()
        if (to.isEmpty() || from.equals(to, true) || to.any { !(it.isLetter() || it == '\'') }) return
        if (from[0].lowercaseChar() != to[0].lowercaseChar()) return
        if (dictionaryEngine.isKnownWord(from) || !dictionaryEngine.isKnownWord(to)) return
        dictionaryEngine.learnFix(from, to)
    }

    // ---------------------------------------------------------------- paste offer

    /** The last clip pasted (from the bar, the clipboard panel or the app's own Paste). */
    private var pastedClip: String? = null
    private var clipOfferedAt = 0L
    private val expireQuickPaste = Runnable {
        suggestionStripView?.showQuickPaste(null)
        updateTopBarVisibility()
    }

    /** A clip was pasted: stop offering it (it isn't offered again after page switches). */
    private fun clipPasted(text: String) {
        pastedClip = text
        mainHandler.removeCallbacks(expireQuickPaste)
        suggestionStripView?.showQuickPaste(null)
        updateTopBarVisibility()
    }

    /** The app pasted the offered clip itself (its own Paste menu): it shows up before the cursor. */
    private fun noticeAppPaste() {
        val offered = suggestionStripView?.quickPasteText ?: return
        val probe = offered.takeLast(64)
        val before = try { currentInputConnection?.getTextBeforeCursor(probe.length, 0)?.toString() } catch (_: Exception) { null } ?: return
        if (before == probe) clipPasted(offered)
    }

    /** Tests: the clip the bar is offering. */
    fun quickPasteForTest(): String? = suggestionStripView?.quickPasteText

    /** Word around the cursor whose fixes are showing in the prediction bar. */
    private var cursorWordFix: Pair<Int, Int>? = null // (chars before cursor, chars after)

    /**
     * Cursor moved into a misspelled word (or one that was just autocorrected): show
     * fixes in the prediction bar — tapping one replaces the whole word. No pop-ups.
     */
    private fun checkCursorWordForSuggestions() {
        cursorWordFix = null
        try {
            val ic = currentInputConnection ?: return
            val textBefore = ic.getTextBeforeCursor(40, 0)?.toString() ?: ""
            val textAfter = ic.getTextAfterCursor(40, 0)?.toString() ?: ""
            val wordBefore = textBefore.takeLastWhile { it.isLetter() || it == '\'' }
            val wordAfter = textAfter.takeWhile { it.isLetter() || it == '\'' }
            val currentWord = wordBefore + wordAfter
            if (currentWord.length < 2 || wordAfter.isEmpty() && wordBefore.isEmpty()) return
            // Only inside a word (not right after it while typing on).
            if (wordAfter.isEmpty()) return
            val undoRecord = dictionaryEngine.undoManager.shouldUndoOnDelete(textBefore)
            if (dictionaryEngine.isKnownWord(currentWord) && undoRecord == null) return
            val fixes = dictionaryEngine.getFuzzySuggestions(currentWord, limit = 3).toMutableList()
            undoRecord?.originalTyped?.let { if (it !in fixes) fixes.add(0, it) }
            if (fixes.isEmpty()) return
            cursorWordFix = wordBefore.length to wordAfter.length
            suggestionStripView?.setSuggestions(com.jboard.keyboard.dictionary.AutocorrectResult(
                centerCandidate = fixes[0], leftCandidate = fixes.getOrNull(1) ?: "", rightCandidate = fixes.getOrNull(2) ?: "",
                isExactMatch = true, rawTypedWord = ""
            ))
        } catch (e: Exception) {
            Log.e(tag, "checkCursorWordForSuggestions handled safely", e)
        }
    }

    /**
     * Fixes the keyboard "floating" above the bottom of the screen (issue #1, follow-up).
     *
     * The framework does not place the navigation-bar area consistently across Android
     * versions, OEMs and navigation modes:
     *  - Android 13+ gesture nav (Pixel, GrapheneOS, ...): a transparent navigation-bar
     *    frame is reserved *inside* the IME window below our input view.
     *  - Other builds / navigation modes: the IME window already ends above the system
     *    navigation bar, which the system draws below our window.
     *
     * The previous window-relative math could not tell these two cases apart: when the
     * window already ended above the navigation bar it re-added the navigation inset as
     * padding, inflating the empty strip under the key rows (reported on Pixel 7 /
     * GrapheneOS even with 3-button navigation). All geometry is therefore measured
     * on screen now:
     *  1. lift the key rows only over the part that really overlaps the system
     *     navigation area,
     *  2. paint everything below our view that lives inside our window with an opaque
     *     keyboard colour (the semi-transparent canvas colour read as an empty strip
     *     over app content), and
     *  3. log the measured geometry, including the system-owned distance between our
     *     window and the physical screen bottom that cannot be painted from inside the
     *     IME, so remaining cases can be diagnosed straight from a bug report.
     *
     * Together with expandSoftInputWindow() the window itself always covers the strip
     * under the key rows, so case 2 applies everywhere.
     */
    private fun updateBottomGap() {
        val win = window?.window ?: return
        val decor = win.decorView
        val frame = rootFrame ?: return
        val root = rootLayout ?: return
        if (!frame.isAttachedToWindow || frame.height == 0 || decor.height == 0) {
            // Views are not laid out yet; retry on the next frame (guarded so a
            // never-laid-out window cannot loop forever).
            if (!gapRetryPending) {
                gapRetryPending = true
                decor.post {
                    gapRetryPending = false
                    updateBottomGap()
                }
            }
            return
        }

        if (isFloating()) {
            if (root.paddingBottom != 0) root.setPadding(root.paddingLeft, root.paddingTop, root.paddingRight, 0)
            if (bottomGapDrawable.fillTop != Int.MAX_VALUE) { bottomGapDrawable.fillTop = Int.MAX_VALUE; bottomGapDrawable.invalidateSelf() }
            return
        }
        frame.getLocationOnScreen(screenBuf)
        val contentScreenBottom = screenBuf[1] + frame.height
        decor.getLocationOnScreen(screenBuf)
        val decorScreenBottom = screenBuf[1] + decor.height
        val screenBottom = realScreenHeight()

        // Navigation-bar & gesture-bar insets as observed inside our window.
        // On Gesture Navigation devices (e.g. Samsung One UI / Android 13-15 with the
        // hide-keyboard chevron and IME switcher button at the bottom corners),
        // navigationBars().bottom can report only the thin gesture pill (~16-24dp)
        // while the system corner buttons occupy ~44-48dp. Take the largest bottom inset
        // and reserve at least 44dp when Gesture Navigation is active with keysBelowKeyboard
        // so the Globe and Mic icons never overlap the system hide-keyboard / IME buttons.
        val rootInsets = ViewCompat.getRootWindowInsets(decor)
        val navInset = rootInsets?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
        val gestureInset = rootInsets?.getInsets(WindowInsetsCompat.Type.systemGestures())?.bottom ?: 0
        val mandatoryGestureInset = rootInsets?.getInsets(WindowInsetsCompat.Type.mandatorySystemGestures())?.bottom ?: 0
        var effectiveNavInset = maxOf(navInset, gestureInset, mandatoryGestureInset)
        if (gestureNavigationNow() && preferences.keysBelowKeyboard && !isShortLandscape()) {
            val minGestureButtonBarPx = (44f * resources.displayMetrics.density).roundToInt()
            if (effectiveNavInset < minGestureButtonBarPx) {
                effectiveNavInset = minGestureButtonBarPx
            }
        }

        // 1. Pad only the part of our view that really sits under the system nav/gesture area —
        //    unless the user explicitly reduced Space Below the Keys (gesture navigation only).
        val navOverlap = (contentScreenBottom - (screenBottom - effectiveNavInset)).coerceIn(0, effectiveNavInset)
        val overlap = (navOverlap * gestureAreaKept()).roundToInt()
        if (root.paddingBottom != overlap) {
            root.setPadding(root.paddingLeft, root.paddingTop, root.paddingRight, overlap)
        }

        // 2. Fill everything below our content that is still inside our window.
        frame.getLocationInWindow(locationBuf)
        val contentBottom = locationBuf[1] + frame.height
        if (bottomGapDrawable.fillTop != contentBottom) {
            bottomGapDrawable.fillTop = contentBottom
            bottomGapDrawable.invalidateSelf()
        }

        // 3. Diagnostics (issue #1): log the measured geometry whenever it changes.
        //    Capture with: adb logcat -s JboardInputMethodService
        val belowWindow = (screenBottom - decorScreenBottom).coerceAtLeast(0)
        if (overlap != lastLoggedOverlap || belowWindow != lastLoggedBelowWindow ||
            contentScreenBottom != lastLoggedContentBottom
        ) {
            Log.i(
                tag,
                "updateBottomGap: view=${frame.width}x${frame.height} " +
                    "contentBottomOnScreen=$contentScreenBottom " +
                    "decorBottomOnScreen=$decorScreenBottom screenBottom=$screenBottom " +
                    "navInset=$navInset keyLiftPadding=$overlap belowWindowUnpaintable=$belowWindow"
            )
            lastLoggedOverlap = overlap
            lastLoggedBelowWindow = belowWindow
            lastLoggedContentBottom = contentScreenBottom
        }
    }

    /**
     * Share of the gesture-bar area kept empty under the keys (Space Below the Keys). With
     * the three navigation buttons that space belongs to the buttons, so it's always kept.
     */
    // ---------------------------------------------------------------- floating keyboard

    private var floatHandle: FloatHandleView? = null

    /** Floating keyboard (Settings › Size & Position, or the keyboard menu); works on phones, landscape & tablets. */
    fun isFloating(): Boolean = preferences.floatingKeyboard

    /** Size, position and look for docked or floating mode (separate Portrait vs Landscape memory). */
    private fun applyFloating() {
        val root = rootLayout ?: return
        val lp = root.layoutParams as? FrameLayout.LayoutParams ?: return
        val floating = isFloating()
        val land = isLandscape()
        val d = resources.displayMetrics.density
        if (floating) {
            val sw = resources.displayMetrics.widthPixels
            val widthPct = if (land) preferences.landscapeFloatingWidthPercent else preferences.floatingWidthPercent
            val w = (sw * widthPct / 100f).toInt().coerceAtLeast((240 * d).toInt().coerceAtMost(sw))
            lp.width = w
            lp.gravity = Gravity.BOTTOM or Gravity.START
            val fx = if (land) preferences.landscapeFloatingX else preferences.floatingX
            lp.leftMargin = ((sw - w) * fx).toInt().coerceIn(0, (sw - w).coerceAtLeast(0))
            val maxBottom = (resources.displayMetrics.heightPixels * 0.6f).toInt()
            val fBottom = if (land) preferences.landscapeFloatingBottomDp else preferences.floatingBottomDp
            lp.bottomMargin = (fBottom * d).toInt().coerceIn(0, maxBottom)
            root.alpha = preferences.floatingAlphaPercent / 100f
        } else {
            lp.width = FrameLayout.LayoutParams.MATCH_PARENT
            lp.gravity = Gravity.BOTTOM
            lp.leftMargin = 0; lp.bottomMargin = 0
            root.alpha = 1f
        }
        root.layoutParams = lp
        floatingDragRemainderX = 0f
        floatingDragRemainderY = 0f
        floatHandle?.visibility = if (floating) View.VISIBLE else View.GONE
        floatHandle?.dark = currentTheme.isDark
        panelDrawable?.roundAllCorners = floating
        syncTopBarActiveStates()
        rootFrame?.post { updateBottomGap() }
    }

    private var floatingDragRemainderX = 0f
    private var floatingDragRemainderY = 0f

    private fun moveFloatingKeyboard(dx: Float, dy: Float) {
        val root = rootLayout ?: return
        val lp = root.layoutParams as? FrameLayout.LayoutParams ?: return
        val sw = resources.displayMetrics.widthPixels
        val maxLeft = (sw - root.width).coerceAtLeast(0)
        val maxBottom = (resources.displayMetrics.heightPixels * 0.6f).toInt()
        floatingDragRemainderX += dx
        floatingDragRemainderY += dy
        val stepX = floatingDragRemainderX.toInt()
        val stepY = floatingDragRemainderY.toInt()
        if (stepX == 0 && stepY == 0) return
        floatingDragRemainderX -= stepX
        floatingDragRemainderY -= stepY
        val newLeft = (lp.leftMargin + stepX).coerceIn(0, maxLeft)
        val newBottom = (lp.bottomMargin - stepY).coerceIn(0, maxBottom)
        if (newLeft == 0 || newLeft == maxLeft) floatingDragRemainderX = 0f
        if (newBottom == 0 || newBottom == maxBottom) floatingDragRemainderY = 0f
        lp.leftMargin = newLeft
        lp.bottomMargin = newBottom
        root.layoutParams = lp
    }

    private fun saveFloatingPosition() {
        floatingDragRemainderX = 0f
        floatingDragRemainderY = 0f
        val root = rootLayout ?: return
        val lp = root.layoutParams as? FrameLayout.LayoutParams ?: return
        val free = resources.displayMetrics.widthPixels - root.width
        val normX = if (free > 0) lp.leftMargin.toFloat() / free else 0.5f
        val bottomDp = (lp.bottomMargin / resources.displayMetrics.density).toInt()
        if (isLandscape()) {
            preferences.landscapeFloatingX = normX
            preferences.landscapeFloatingBottomDp = bottomDp
        } else {
            preferences.floatingX = normX
            preferences.floatingBottomDp = bottomDp
        }
    }

    /** Tests: where the keyboard panel is, in window pixels (left, top, width, height). */
    fun keyboardRectForTest(): IntArray {
        val r = rootLayout ?: return intArrayOf()
        val loc = IntArray(2); r.getLocationInWindow(loc)
        return intArrayOf(loc[0], loc[1], r.width, r.height)
    }

    fun gestureAreaKept(): Float =
        if (gestureNavigationNow()) preferences.spaceBelowPercent / 100f else 1f

    /**
     * Gesture navigation, from what the window reports: a navigation area with no tappable
     * buttons in it is a gesture handle (works on every brand), else the system setting.
     */
    private fun gestureNavigationNow(): Boolean {
        gestureNavigationForTest?.let { return it }
        val insets = window?.window?.decorView?.let { ViewCompat.getRootWindowInsets(it) }
        if (insets != null) {
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            val tappable = insets.getInsets(WindowInsetsCompat.Type.tappableElement()).bottom
            if (nav > 0) return tappable == 0
        }
        return usesGestureNavigation(this)
    }

    /** Physical height, in pixels, of the display this IME is currently shown on. */
    @Suppress("DEPRECATION")
    private fun realScreenHeight(): Int {
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            ?: return resources.displayMetrics.heightPixels
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wm.maximumWindowMetrics.bounds.height()
        } else {
            val metrics = DisplayMetrics()
            wm.defaultDisplay?.getRealMetrics(metrics)
            if (metrics.heightPixels > 0) metrics.heightPixels else resources.displayMetrics.heightPixels
        }
    }

    /**
     * Opaque variant of the (semi-transparent) keyboard background, used for the
     * navigation-bar area: compositing the canvas colour over white/black gives the
     * strip the same solid look as the keyboard instead of a see-through wash.
     */
    private fun opaqueBackground(): Int = ColorUtils.compositeColors(
        currentTheme.keyboardBackground,
        if (currentTheme.isDark) Color.BLACK else Color.WHITE
    )

    private fun applyCurrentTheme() {
        updateBlurBackdrop()
        val appearance = appearance()
        panelDrawable?.apply {
            // Without any blur, see-through glass would show sharp text behind the keys:
            // keep it frosted, but still follow the Transparency slider (default look as
            // before, 100% → about 30% opaque).
            fillColor = if (appearance.glassBackground && !hasRealBlur())
                com.jboard.keyboard.theme.ColorMath.withAlpha(currentTheme.keyboardBackground, frostedAlpha(appearance.glassTransparency))
            else if (appearance.glassBackground) {
                // Even with blur "on", some phones (HyperOS) accept the blur and then don't draw
                // it; never so clear that sharp text behind reads through the keys.
                val bg = currentTheme.keyboardBackground
                // (Still a little clearer than the frosted look, so the Transparency slider keeps working.)
                val floor = minOf(MIN_BLUR_ALPHA, frostedAlpha(appearance.glassTransparency) - 0x10)
                com.jboard.keyboard.theme.ColorMath.withAlpha(bg, maxOf(android.graphics.Color.alpha(bg), floor))
            } else currentTheme.keyboardBackground
            // A gradient follows the same see-through rules as the plain colour.
            gradient = currentTheme.backgroundFill?.let { g ->
                val a = android.graphics.Color.alpha(fillColor); g.map { com.jboard.keyboard.theme.ColorMath.withAlpha(it, a) }
            }
            art = currentTheme.art
            highlightColor = currentTheme.panelHighlight
            // Your background picture, under a layer that keeps the keys readable.
            image = com.jboard.keyboard.theme.KeyboardBackgrounds.bitmap(this@JboardInputMethodService,
                resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            imageScrim = com.jboard.keyboard.theme.ColorMath.withAlpha(
                if (currentTheme.isDark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt(), preferences.backgroundDim * 255 / 100)
        }
        rootLayout?.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        rootLayout?.clipToOutline = true
        applySystemBarColors()

        keyboardView?.applyTheme(currentTheme)
        keyboardView?.appearance = appearance()
        suggestionStripView?.model = model()
        suggestionStripView?.applyTheme(currentTheme)
        suggestionStripView?.showOrb = false
        syncTopBarSlots()
        val panelTheme = currentTheme.forPanels()
        emojiPickerView?.applyTheme(panelTheme)
        syncEmojiPickerBottomBar()
        clipboardDrawerView?.historyEnabled = preferences.clipboardHistoryEnabled
        clipboardDrawerView?.applyTheme(panelTheme)
        writingToolsView?.applyTheme(panelTheme)
        textEditPanelView?.applyTheme(panelTheme)
        translatePanel?.applyTheme(panelTheme)
        keyPopupOverlayView?.setTheme(currentTheme)
    }

    private fun isShortLandscape() =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
            resources.configuration.screenHeightDp < 500

    /**
     * Foldable inner screens and tablets. Landscape phones are wide too, but should keep a
     * full-width keyboard like the iPhone, so this looks at the smallest screen side.
     */
    private fun isWideScreen() = resources.configuration.smallestScreenWidthDp >= 600

    private fun languageTag(lang: LanguageLayout) = when (lang) {
        LanguageLayout.CHINESE_PINYIN -> "拼"
        LanguageLayout.JAPANESE -> "日"
        LanguageLayout.KOREAN -> "한"
        else -> lang.localeCode.substringBefore('_').uppercase()
    }

    private val layoutCache = object : LinkedHashMap<String, com.jboard.keyboard.layout.KeyboardLayout>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, com.jboard.keyboard.layout.KeyboardLayout>?): Boolean = size > 12
    }

    private fun updateKeyboardLayout() {
        val langs = preferences.enabledLanguages
        val multi = langs.size > 1
        val shortLand = isShortLandscape()
        val land = isLandscape()
        val wide = isWideScreen()
        val canSplit = (wide || (land && resources.configuration.screenWidthDp >= 600 && preferences.splitInLandscape)) && !isFloating()
        val split = canSplit && preferences.splitKeyboard
        val emojiInRowPref = preferences.emojiKeyInRow
        val tools = toolsKeyOn(shortLand)
        // Translate key with no bar under the keys: it takes the mic's place in the bottom row
        // (the top bar's corner slots hold dictation, not Translate), otherwise it had no key at all.
        val translateInRow = !tools && !shortLand && !preferences.keysBelowKeyboard && translateKeyOn()
        com.jboard.keyboard.view.Motion.apply(preferences.animationSpeed, preferences.keyFont)
        val returnLabel = when {
            emojiSearchActive -> "search"
            translateActive -> "insert"
            wtDescribeActive -> "go"
            else -> returnActionLabel
        }
        val effectiveOneHanded = if (split || isFloating()) OneHandedMode.NORMAL else oneHandedMode
        val effectiveFieldKind = when {
            emojiSearchActive || translateActive || wtDescribeActive || clipboardEditActive -> KeyboardLayoutFactory.FIELD_TEXT
            KeyboardLayoutFactory.isNumericFieldKind(fieldKind) -> fieldKind
            preferences.webKeys -> fieldKind
            else -> KeyboardLayoutFactory.FIELD_TEXT
        }
        // Settings › Bottom Bar: the 2 buttons under the keys, and which of Emoji / Globe go in the row.
        val (barSlotLeft, barSlotRight) = bottomBarSlotActions()
        val bar = BottomBarSlotCatalog.resolve(
            left = barSlotLeft, right = barSlotRight, keysBelow = preferences.keysBelowKeyboard,
            shortLandscape = shortLand, emojiInRowPref = emojiInRowPref, toolsKey = tools, multiLanguage = multi
        )
        val themeModel = model()
        // Other keyboard types: emoji lives in the bar above, the globe always in the row, nothing below the keys.
        val emojiInRowFlag = bar.emojiInRow && themeModel == null
        val globeInRowFlag = if (themeModel != null) multi else bar.globeInRow
        val customRows = preferences.customLetterRows(currentLanguage)
        val customLetters = preferences.customPage("letters_" + currentLanguage.name)
        val customNumbers = preferences.customPage("numbers")
        val customSymbolPage = preferences.customPage("symbols")
        val cacheKey = buildString(128) {
            append(themeModel?.id).append('|').append(currentLanguage.name).append('|').append(currentMode.name).append('|')
            append(effectiveOneHanded.name).append('|').append(returnLabel).append('|')
            append(preferences.showNumberRow).append('|').append(preferences.showPeriodKey).append('|')
            append(preferences.showCommaKey).append('|').append(emojiInRowFlag).append('|')
            append(tools).append('|').append(translateInRow).append('|').append(globeInRowFlag).append('|')
            append(preferences.longPressNumbers).append('|').append(split).append('|')
            append(preferences.gboardSymbols).append('|').append(effectiveFieldKind).append('|')
            append(preferences.symbolHints).append('|').append(preferences.koreanLongPressTense).append('|')
            append(preferences.koLayoutStyle).append('|')
            append(preferences.keyRemap.hashCode()).append('|')
            append(preferences.customSymbols.hashCode()).append('|').append(preferences.customHints.hashCode()).append('|')
            append(customRows.hashCode()).append('|')
            append(customLetters.hashCode()).append('|')
            append(customNumbers.hashCode()).append('|')
            append(customSymbolPage.hashCode())
        }
        val useCheonjiin = isCheonjiinActive() &&
            (currentMode == KeyboardMode.LOWERCASE || currentMode == KeyboardMode.UPPERCASE || currentMode == KeyboardMode.CAPS_LOCK)
        val layout = (layoutCache[cacheKey] ?: if (useCheonjiin) {
            KeyboardLayoutFactory.createCheonjiinLayout(
                oneHandedMode = effectiveOneHanded,
                returnKeyLabel = returnLabel
            )
        } else {
            KeyboardLayoutFactory.createLayout(
                language = currentLanguage,
                mode = currentMode,
                oneHandedMode = effectiveOneHanded,
                returnKeyLabel = returnLabel,
                showNumberRow = preferences.showNumberRow,
                showPeriodKey = preferences.showPeriodKey,
                showCommaKey = preferences.showCommaKey,
                // Mic lives in the top suggestion strip (left, matching clipboard on the right)
                // so the space bar stays wide even when keysBelowKeyboard is turned off.
                emojiInRow = emojiInRowFlag,
                dictationInRow = (tools || translateInRow) && themeModel == null,
                // When keysBelowKeyboard is off, hide Globe from the bottom row to keep Space wide
                // (hold Emoji for the language menu or swipe left/right on Space to switch languages).
                globeInRow = globeInRowFlag,
                numberHints = preferences.longPressNumbers,
                split = split,
                remap = preferences.keyRemap,
                customSymbols = preferences.customSymbols,
                gboardSymbols = preferences.gboardSymbols,
                customRows = customRows,
                fieldKind = effectiveFieldKind,
                symbolHints = preferences.symbolHints,
                customHints = preferences.customHints,
                customLetters = customLetters,
                customNumbers = customNumbers,
                customSymbolPage = customSymbolPage,
                koreanLongPressTense = preferences.koreanLongPressTense,
                model = themeModel
            )
        }.also { layoutCache[cacheKey] = it }).apply {
            // Space Below the Keys also tightens the bar of icons under the keys (46 → 32 dp;
            // the icons shrink with it).
            barHeightDp = if (shortLand) 0f else 32f + 14f * preferences.spaceBelowPercent / 100f
            barLeftKey = bar.barLeftKey
            barLeftAction = bar.barLeftAction
            barShowsMic = false
            barRightAction = bar.barRightAction
            micIsTranslate = !tools && translateKeyOn()
            micIsTools = tools
            barShowsLayoutMenu = wide
            // Nothing left in the bar under the keys (emoji key moved in, mic in top strip): collapse it.
            if (!shortLand && barLeftKey == null && barLeftAction == null && !barShowsMic && barRightAction == null && !wide) barHeightDp = 14f * preferences.spaceBelowPercent / 100f
            model = themeModel
            if (themeModel != null) {
                barLeftKey = null; barLeftAction = null; barRightAction = null; barShowsLayoutMenu = false; barHeightDp = 0f
            }
            val floating = isFloating()
            autoNarrow = !floating && wide && !preferences.keyboardWidthManual
            originalKeySize = preferences.originalKeySize
            keysBottomPaddingDp = 2f + 4f * preferences.spaceBelowPercent / 100f
            if (floating) {
                widthFraction = 1f
                horizontalBias = 0f
            } else {
                val effectiveWidthPct = if (land && preferences.landscapeWidthPercent > 0) preferences.landscapeWidthPercent else preferences.keyboardWidthPercent
                val effectiveBias = if (land && preferences.landscapeHorizontalBias >= -100) preferences.landscapeHorizontalBias else preferences.keyboardHorizontalBias
                widthFraction = effectiveWidthPct / 100f
                horizontalBias = effectiveBias / 100f
            }
            splitGapFraction = preferences.splitGapPercent / 100f
            oneHandedWidthFraction = preferences.oneHandedWidthPercent / 100f
            spaceTag = if (multi && themeModel == null) languageTag(currentLanguage) else null
            spaceText = preferences.spaceBarText.takeIf { it.isNotBlank() }
            extraSideDp = (if (land && preferences.landscapeSidePaddingDp >= 0) preferences.landscapeSidePaddingDp else preferences.sidePaddingDp).toFloat()
        }
        keyboardView?.layout = layout
        syncSuggestionStripHeight()
        applyFloating()
        syncVisiblePanelHeight()
    }

    // ---------------------------------------------------------------- panels

    private fun suggestionStripHeightPx(): Int {
        val density = resources.displayMetrics.density
        val dp = if (isShortLandscape()) 38f else model()?.stripDp ?: 46f
        return (dp * density).toInt()
    }

    private fun syncSuggestionStripHeight() {
        val h = suggestionStripHeightPx()
        val lp = suggestionStripView?.layoutParams
        if (lp != null && lp.height != h) {
            lp.height = h
            suggestionStripView?.layoutParams = lp
        }
    }

    private fun configuredTopAreaHeightPx(): Int {
        val density = resources.displayMetrics.density
        return if (preferences.showTopBar) {
            suggestionStripHeightPx()
        } else {
            (effectiveTopSpacingDp() * density).toInt()
        }
    }

    /** Exact height shared by Emoji / Clipboard / Writing Tools / Text Editing panels
     *  so every layout stays locked to the user's Keyboard Height setting with zero jump. */
    private fun panelHeight(): Int {
        val top = configuredTopAreaHeightPx()
        val keys = keyboardView?.computeFixedKeyboardHeightPx()
            ?: keyboardView?.height?.takeIf { it > 0 }
            ?: keyboardView?.measuredHeight?.takeIf { it > 0 }
            ?: (300 * resources.displayMetrics.density).toInt()
        return top + keys
    }

    private fun syncVisiblePanelHeight() {
        val h = panelHeight()
        val d = resources.displayMetrics.density
        val inset = keyboardView?.let { (it.bottomInset + effectiveBottomSpacingDp() * d).toInt() } ?: 0
        if (emojiPickerView?.visibility == View.VISIBLE) {
            if (emojiSearchActive) {
                val hDp = if (isShortLandscape()) 76f else 104f
                setPanelHeight(emojiPickerView, (hDp * d).toInt())
                emojiPickerView?.setPadding(0, 0, 0, 0)
            } else {
                setPanelHeight(emojiPickerView, h)
                emojiPickerView?.setPadding(0, 0, 0, inset)
            }
        }
        if (clipboardDrawerView?.visibility == View.VISIBLE) {
            if (clipboardEditActive) {
                val hDp = if (isShortLandscape()) 92f else 124f
                setPanelHeight(clipboardDrawerView, (hDp * d).toInt())
                clipboardDrawerView?.setPadding(0, 0, 0, 0)
            } else {
                setPanelHeight(clipboardDrawerView, h)
                clipboardDrawerView?.setPadding(0, 0, 0, inset)
            }
        }
        if (writingToolsView?.visibility == View.VISIBLE) {
            if (wtDescribeActive) {
                val hDp = if (isShortLandscape()) 82f else 108f
                setPanelHeight(writingToolsView, (hDp * d).toInt())
                writingToolsView?.setPadding(0, 0, 0, 0)
            } else {
                setPanelHeight(writingToolsView, h)
                writingToolsView?.setPadding(0, 0, 0, inset)
            }
        }
        if (textEditPanelView?.visibility == View.VISIBLE) {
            setPanelHeight(textEditPanelView, h)
            textEditPanelView?.setPadding(0, 0, 0, inset)
        }
    }

    fun panelHeightForTest(): Int = panelHeight()

    fun openEmojiPickerForTest(): EmojiPickerView {
        showEmojiPicker()
        return ensureEmojiPicker()
    }

    fun openMainKeyboardForTest() {
        showMainKeyboard()
    }

    fun keyboardViewForTest(): JboardKeyboardView? = keyboardView

    fun contentContainerTopPaddingForTest(): Int = contentContainer?.paddingTop ?: 0

    private fun setPanelHeight(v: View?, h: Int) {
        val lp = v?.layoutParams ?: return
        if (lp.height != h) { lp.height = h; v.layoutParams = lp }
    }

    // ---------------------------------------------------------------- lazily built pages
    // The emoji page loads a 34 MB colour-emoji font and the other pages are rarely used,
    // so none of them are created until first opened (faster start, less memory).

    private fun ensureEmojiPicker(): EmojiPickerView {
        emojiPickerView?.let { return it }
        emojiPickerView = EmojiPickerView(this).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, panelHeight())
            setRecents(preferences.recentEmojis)
            onRecentsChanged = { used -> if (!isIncognito()) used.forEach { preferences.recordEmojiUse(it) } }
            onEmojiSelected = { emoji -> currentInputConnection?.commitText(emoji, 1) }
            onEmojiLarpRequested = { emoji ->
                val handled = com.jboard.keyboard.emoji.EmojiStickerHelper.commitEmojiSticker(
                    this@JboardInputMethodService, currentInputConnection, currentInputEditorInfo, emoji
                )
                if (!handled && com.jboard.keyboard.emoji.EmojiStickerHelper.copyStickerToClipboard(this@JboardInputMethodService, emoji)) {
                    android.widget.Toast.makeText(this@JboardInputMethodService, tr("Emoji sticker copied"), android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            onBackspaceClicked = { onDelete() }
            onBackToAlphaClicked = { showMainKeyboard() }
            onGlobeClicked = {
                if (preferences.enabledLanguages.size > 1) { showMainKeyboard(); onLanguageSwitch() } else showMainKeyboard()
            }
            onDictationClicked = { showMainKeyboard(); toggleDictation() }
            onBarActionClicked = { action -> showMainKeyboard(); handleTopBarSlotTap(action) }
            onSearchRequested = { startEmojiSearch() }
            onSearchClosed = { endEmojiSearch() }
        }

        contentContainer?.addView(emojiPickerView, 0)
        emojiPickerView!!.applyTheme(currentTheme.forPanels())
        syncEmojiPickerBottomBar(emojiPickerView)
        return emojiPickerView!!
    }

    private fun ensureClipboard(): ClipboardDrawerView {
        clipboardDrawerView?.let { return it }
        clipboardDrawerView = ClipboardDrawerView(this).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, panelHeight())
            bindHelper(clipboardHelper)
            onClipSelected = { text ->
                pasteTextReplacingComposing(text)
                clipPasted(text)
                showMainKeyboard()
            }
            onMediaClipSelected = { entry ->
                commitMediaClip(entry)
                clipPasted(entry.mediaPath ?: entry.uriString ?: entry.text)
                showMainKeyboard()
            }
            onEditClipRequested = { clip -> startClipboardEdit(clip) }
            onEditClipFinished = { endClipboardEdit(reopenDrawer = true) }
            onCloseRequested = {
                if (clipboardEditActive) endClipboardEdit(reopenDrawer = false)
                showMainKeyboard()
            }
        }

        contentContainer?.addView(clipboardDrawerView, 0)
        clipboardDrawerView!!.historyEnabled = preferences.clipboardHistoryEnabled
        clipboardDrawerView!!.applyTheme(currentTheme.forPanels())
        return clipboardDrawerView!!
    }

    private fun commitMediaClip(entry: com.jboard.keyboard.clipboard.ClipboardEntry) {
        val path = entry.mediaPath ?: return
        val file = java.io.File(path)
        if (!file.exists()) return
        try {
            val contentUri = androidx.core.content.FileProvider.getUriForFile(
                this,
                "${packageName}.fileprovider",
                file
            )
            val ic = currentInputConnection
            val info = currentInputEditorInfo
            val committed = if (ic != null && info != null) {
                val contentInfo = androidx.core.view.inputmethod.InputContentInfoCompat(
                    contentUri,
                    android.content.ClipDescription(entry.text.ifBlank { "Image" }, arrayOf(entry.mimeType)),
                    null
                )
                androidx.core.view.inputmethod.InputConnectionCompat.commitContent(
                    ic,
                    info,
                    contentInfo,
                    androidx.core.view.inputmethod.InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,
                    null
                )
            } else false
            if (!committed) {
                val cm = getSystemService(CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                cm?.setPrimaryClip(android.content.ClipData.newUri(contentResolver, entry.text.ifBlank { "Image" }, contentUri))
                android.widget.Toast.makeText(this, tr("Image copied to clipboard"), android.widget.Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            android.util.Log.w("JboardInputMethodService", "Failed to paste media clip: ${e.message}")
        }
    }

    private fun ensureWritingTools(): WritingToolsPanelView {
        writingToolsView?.let { return it }
        val v = WritingToolsPanelView(this).apply {
            speller = dictionaryEngine.proofreadSpeller()
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, panelHeight())
            applyTheme(currentTheme)
            onClose = { showMainKeyboard() }
            onDescribeRequested = { startWritingToolsDescribe() }
            onReplace = { result -> replaceWithWritingToolsResult(result) }
        }
        writingToolsView = v
        contentContainer?.addView(v, 0)
        return v
    }

    /** Siri button: Writing Tools page for the selection or the text before the cursor. */
    private fun openWritingTools() {
        val ic = currentInputConnection
        val selected = ic?.getSelectedText(0)?.toString().orEmpty()
        val before = ic?.getTextBeforeCursor(1000, 0)?.toString().orEmpty()
        wtSelection = selected.isNotBlank()
        wtSource = if (wtSelection) selected else before.trim().let { t ->
            // Use the current paragraph so long documents are not sent whole.
            t.substring(t.lastIndexOf("\n\n").let { if (it < 0) 0 else it + 2 }).takeLast(1500)
        }
        val v = ensureWritingTools()
        v.open(wtSource)
        showPanel(v)
    }

    private fun replaceWithWritingToolsResult(result: String) {
        val ic = currentInputConnection ?: return
        if (wtSelection) {
            ic.commitText(result, 1)
        } else if (wtSource.isNotEmpty()) {
            val before = ic.getTextBeforeCursor(wtSource.length + 16, 0)?.toString().orEmpty()
            val trailing = before.length - before.trimEnd().length
            ic.deleteSurroundingText(wtSource.length + trailing, 0)
            ic.commitText(result, 1)
        } else {
            ic.commitText(result, 1)
        }
        wordBuffer.clear()
        showMainKeyboard()
        updateNextWordPredictions()
    }

    private fun startWritingToolsDescribe() {
        val v = writingToolsView ?: return
        wtDescribeActive = true
        v.beginDescribe()
        v.setPadding(0, 0, 0, 0)
        val hDp = if (isShortLandscape()) 82f else 108f
        setPanelHeight(v, (hDp * resources.displayMetrics.density).toInt())
        currentMode = KeyboardMode.LOWERCASE
        updateKeyboardLayout()
        keyboardView?.visibility = View.VISIBLE
    }

    private fun endWritingToolsDescribe(submit: Boolean) {
        if (!wtDescribeActive) return
        wtDescribeActive = false
        val v = writingToolsView ?: return
        updateKeyboardLayout()
        showPanel(v)
        if (submit) v.submitInstruction() else v.endDescribe()
    }

    private fun ensureTextEditPanel(): com.jboard.keyboard.view.TextEditPanelView {
        textEditPanelView?.let { return it }
        val v = com.jboard.keyboard.view.TextEditPanelView(this, currentTheme).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                panelHeight()
            )
            onMoveCursor = { direction, selecting -> handleTextEditMoveCursor(direction, selecting) }
            onMoveLineStart = { selecting -> handleTextEditMoveLineEdge(start = true, selecting = selecting) }
            onMoveLineEnd = { selecting -> handleTextEditMoveLineEdge(start = false, selecting = selecting) }
            onSelectToggle = { selecting -> handleTextEditSelectToggle(selecting) }
            onSelectAll = { runEditTool("select_all") }
            onCut = {
                runEditTool("cut")
                setSelecting(false)
                textEditSelectionAnchor = -1
            }
            onCopy = {
                runEditTool("copy")
                setSelecting(false)
                textEditSelectionAnchor = -1
            }
            onPaste = {
                runEditTool("paste")
                setSelecting(false)
                textEditSelectionAnchor = -1
            }
            onBackspace = { onDelete() }
            onClose = { showMainKeyboard() }
        }
        textEditPanelView = v
        contentContainer?.addView(v, 0)
        return v
    }

    fun showTextEditPanel() {
        val panel = ensureTextEditPanel()
        panel.applyTheme(currentTheme.forPanels())
        panel.applyOrientationMetrics()
        panel.setSelecting(false)
        textEditSelectionAnchor = -1
        showPanel(panel)
    }

    fun textEditPanelForTest(): com.jboard.keyboard.view.TextEditPanelView? = textEditPanelView

    private fun handleTextEditSelectToggle(selecting: Boolean) {
        if (selecting) {
            val sel = selectionNow()
            textEditSelectionAnchor = sel?.first ?: -1
        } else {
            textEditSelectionAnchor = -1
        }
    }

    private fun handleTextEditMoveCursor(
        direction: com.jboard.keyboard.view.TextEditPanelView.Direction,
        selecting: Boolean
    ) {
        val ic = currentInputConnection ?: return
        if (isComposing()) resetComposition(commit = true)
        wordBuffer.clear()
        currentWordTouches.clear()
        val sel = selectionNow()
        val shiftMeta = if (selecting) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
        fun sendKey(code: Int) {
            val now = android.os.SystemClock.uptimeMillis()
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, shiftMeta))
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, shiftMeta))
        }
        when (direction) {
            com.jboard.keyboard.view.TextEditPanelView.Direction.LEFT -> {
                if (sel != null) {
                    val (a, b, _) = sel
                    val start = minOf(a, b)
                    val end = maxOf(a, b)
                    if (!selecting) {
                        val target = if (start != end) start else (start - 1).coerceAtLeast(0)
                        ic.setSelection(target, target)
                    } else {
                        if (textEditSelectionAnchor < 0) textEditSelectionAnchor = start
                        val active = if (end != textEditSelectionAnchor) end else start
                        val next = (active - 1).coerceAtLeast(0)
                        ic.setSelection(minOf(textEditSelectionAnchor, next), maxOf(textEditSelectionAnchor, next))
                    }
                } else {
                    sendKey(KeyEvent.KEYCODE_DPAD_LEFT)
                }
            }
            com.jboard.keyboard.view.TextEditPanelView.Direction.RIGHT -> {
                if (sel != null) {
                    val (a, b, len) = sel
                    val start = minOf(a, b)
                    val end = maxOf(a, b)
                    if (!selecting) {
                        val target = if (start != end) end else (end + 1).coerceAtMost(len)
                        ic.setSelection(target, target)
                    } else {
                        if (textEditSelectionAnchor < 0) textEditSelectionAnchor = start
                        val active = if (end != textEditSelectionAnchor) end else start
                        val next = (active + 1).coerceAtMost(len)
                        ic.setSelection(minOf(textEditSelectionAnchor, next), maxOf(textEditSelectionAnchor, next))
                    }
                } else {
                    sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
                }
            }
            com.jboard.keyboard.view.TextEditPanelView.Direction.UP -> {
                if (selecting) textEditSelectionAnchor = -1
                sendKey(KeyEvent.KEYCODE_DPAD_UP)
            }
            com.jboard.keyboard.view.TextEditPanelView.Direction.DOWN -> {
                if (selecting) textEditSelectionAnchor = -1
                sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
            }
        }
        audioHapticFeedback.performHapticFeedback(SoundType.STANDARD, preferences.hapticsEnabled, preferences.hapticsIntensity)
    }

    private fun handleTextEditMoveLineEdge(start: Boolean, selecting: Boolean) {
        val ic = currentInputConnection ?: return
        if (isComposing()) resetComposition(commit = true)
        wordBuffer.clear()
        currentWordTouches.clear()
        fun sendEdgeKey() {
            val shiftMeta = if (selecting) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
            val code = if (start) KeyEvent.KEYCODE_MOVE_HOME else KeyEvent.KEYCODE_MOVE_END
            val now = android.os.SystemClock.uptimeMillis()
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, shiftMeta))
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, shiftMeta))
            if (selecting) textEditSelectionAnchor = -1
        }
        val sel = selectionNow()
        if (sel != null) {
            val (a, b, len) = sel
            val selStart = minOf(a, b)
            val selEnd = maxOf(a, b)
            val target = if (start) {
                val before = ic.getTextBeforeCursor(512, 0)?.toString().orEmpty()
                val lastNl = before.lastIndexOf('\n')
                if (lastNl < 0 && before.length == 512) {
                    sendEdgeKey()
                    audioHapticFeedback.performHapticFeedback(SoundType.STANDARD, preferences.hapticsEnabled, preferences.hapticsIntensity)
                    return
                }
                val dist = if (lastNl >= 0) before.length - lastNl - 1 else before.length
                (selStart - dist).coerceAtLeast(0)
            } else {
                val after = ic.getTextAfterCursor(512, 0)?.toString().orEmpty()
                val nextNl = after.indexOf('\n')
                if (nextNl < 0 && after.length == 512) {
                    sendEdgeKey()
                    audioHapticFeedback.performHapticFeedback(SoundType.STANDARD, preferences.hapticsEnabled, preferences.hapticsIntensity)
                    return
                }
                val dist = if (nextNl >= 0) nextNl else after.length
                (selEnd + dist).coerceAtMost(len)
            }
            if (selecting) {
                if (textEditSelectionAnchor < 0) textEditSelectionAnchor = selStart
                ic.setSelection(minOf(textEditSelectionAnchor, target), maxOf(textEditSelectionAnchor, target))
            } else {
                ic.setSelection(target, target)
            }
        } else {
            sendEdgeKey()
        }
        audioHapticFeedback.performHapticFeedback(SoundType.STANDARD, preferences.hapticsEnabled, preferences.hapticsIntensity)
    }

    /** Shows one full-size page (emoji / clipboard / Writing Tools / Text Editing) in place of the keys. */
    private fun showPanel(panel: View) {
        val h = panelHeight()
        val inset = keyboardView?.let { (it.bottomInset + effectiveBottomSpacingDp() * resources.displayMetrics.density).toInt() } ?: 0
        contentContainer?.setPadding(0, 0, 0, 0)
        setPanelHeight(panel, h)
        panel.setPadding(0, 0, 0, inset)
        for (other in listOf(emojiPickerView, clipboardDrawerView, writingToolsView, textEditPanelView)) if (other !== panel) other?.visibility = View.GONE
        keyboardView?.visibility = View.GONE
        suggestionStripView?.visibility = View.GONE
        translatePanel?.visibility = View.GONE
        panel.visibility = View.VISIBLE
    }

    private fun showMainKeyboard() {
        if (emojiSearchActive) endEmojiSearch(relayout = false)
        if (clipboardEditActive) endClipboardEdit(reopenDrawer = false)
        if (wtDescribeActive) { wtDescribeActive = false; updateKeyboardLayout() }
        writingToolsView?.close()
        keyboardView?.visibility = View.VISIBLE
        emojiPickerView?.visibility = View.GONE
        clipboardDrawerView?.visibility = View.GONE
        writingToolsView?.visibility = View.GONE
        textEditPanelView?.visibility = View.GONE
        updateTopBarVisibility()
        translatePanel?.visibility = if (translateActive) View.VISIBLE else View.GONE
    }

    private fun showEmojiPicker() {
        val picker = ensureEmojiPicker()
        picker.setRecents(preferences.recentEmojis.take(32))
        syncEmojiPickerBottomBar(picker)
        picker.showFromStart()
        showPanel(picker)
    }

    private fun showClipboardDrawer() {
        val c = ensureClipboard()
        c.refreshClips()
        showPanel(c)
    }

    /** iOS emoji search: search field + one row of results above the letter keyboard. */
    private fun startEmojiSearch() {
        emojiSearchActive = true
        ensureEmojiPicker().beginSearch()
        emojiPickerView?.setPadding(0, 0, 0, 0)
        val hDp = if (isShortLandscape()) 76f else 104f
        setPanelHeight(emojiPickerView, (hDp * resources.displayMetrics.density).toInt())
        currentMode = KeyboardMode.LOWERCASE
        updateKeyboardLayout()
        keyboardView?.visibility = View.VISIBLE
    }

    private fun endEmojiSearch(relayout: Boolean = true) {
        if (!emojiSearchActive) return
        emojiSearchActive = false
        emojiPickerView?.endSearch()
        if (relayout) {
            updateKeyboardLayout()
            showEmojiPicker()
        } else {
            updateKeyboardLayout()
        }
    }

    /**
     * Commits [text] of any length. One commit travels to the app in a single binder transaction,
     * which Android drops above ~1 MB, so a long paste goes in 16k-char pieces (never splitting a
     * surrogate pair); every 8 pieces a small synchronous read lets the app catch up first.
     */
    private fun commitTextChunked(ic: android.view.inputmethod.InputConnection, text: String) {
        if (text.length <= PASTE_CHUNK_CHARS) { ic.commitText(text, 1); return }
        var start = 0
        var pieces = 0
        while (start < text.length) {
            var end = minOf(start + PASTE_CHUNK_CHARS, text.length)
            if (end < text.length && Character.isHighSurrogate(text[end - 1])) end--
            ic.commitText(text.substring(start, end), 1)
            start = end
            if (++pieces % 8 == 0 && start < text.length) {
                try { ic.getTextBeforeCursor(1, 0) } catch (_: Exception) {}
            }
        }
    }

    /** Samsung-style paste: replaces active composing word or selected text cleanly. */
    private fun pasteTextReplacingComposing(text: String) {
        val ic = currentInputConnection ?: return
        ic.beginBatchEdit()
        if (currentLanguage == LanguageLayout.VIETNAMESE && viComposing.isNotEmpty()) {
            viComposing = ""
            viRaw = ""
            if (coreHandle != 0L) JboardCore.viReset(coreHandle)
            ic.setComposingText("", 1)
        } else if (currentLanguage == LanguageLayout.KOREAN && (koComposing.isNotEmpty() || koWordBuffer.isNotEmpty())) {
            val prefixLen = koCommittedPrefix.length
            if (koComposing.isNotEmpty()) ic.setComposingText("", 1)
            ic.finishComposingText()
            if (prefixLen > 0) ic.deleteSurroundingText(prefixLen, 0)
            resetKoState()
        } else if (wordBuffer.isNotEmpty()) {
            val len = wordBuffer.length
            val before = try { ic.getTextBeforeCursor(len, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
            if (before == wordBuffer.toString()) ic.deleteSurroundingText(len, 0)
            wordBuffer.clear()
            currentWordTouches.clear()
        }
        clearCoreTouches()
        commitTextChunked(ic, text)
        ic.endBatchEdit()
        updateNextWordPredictions()
        refreshAutoCapitalization()
    }

    /** Inline Samsung-style clipboard item editor above the live keyboard. */
    private fun startClipboardEdit(clip: com.jboard.keyboard.clipboard.ClipboardEntry) {
        clipboardEditActive = true
        val drawer = ensureClipboard()
        drawer.beginEdit(clip)
        drawer.setPadding(0, 0, 0, 0)
        val hDp = if (isShortLandscape()) 92f else 124f
        setPanelHeight(drawer, (hDp * resources.displayMetrics.density).toInt())
        currentMode = KeyboardMode.LOWERCASE
        updateKeyboardLayout()
        keyboardView?.visibility = View.VISIBLE
    }

    internal fun startClipboardEditForTest(clip: com.jboard.keyboard.clipboard.ClipboardEntry) =
        startClipboardEdit(clip)

    internal fun isClipboardEditActiveForTest(): Boolean = clipboardEditActive
    internal fun showClipboardDrawerForTest() = showClipboardDrawer()

    private fun endClipboardEdit(reopenDrawer: Boolean) {
        if (!clipboardEditActive) return
        clipboardEditActive = false
        clipboardDrawerView?.endEdit()
        if (reopenDrawer) {
            setPanelHeight(clipboardDrawerView, panelHeight())
            showClipboardDrawer()
        } else {
            updateKeyboardLayout()
        }
    }

    // ---------------------------------------------------------------- KeyboardActionListener

    override fun onKey(key: KeyDefinition) {
        cachedIc?.beginEvent() // new input event: revalidate cached field text on first read
        lastUndoRevertUptimeMs = 0L
        lastDeleteEventUptimeMs = 0L
        if (translateActive) {
            when (key.keyType) {
                KeyType.SPACE -> { translatePanel?.append(" "); retranslate() }
                KeyType.RETURN -> insertTranslation()
                else -> Unit
            }
            if (key.keyType == KeyType.SPACE || key.keyType == KeyType.RETURN) return
        }
        val ic = currentInputConnection ?: return

        if (wtDescribeActive) {
            when (key.keyType) {
                KeyType.SPACE -> writingToolsView?.appendInstruction(" ")
                KeyType.RETURN -> endWritingToolsDescribe(submit = true)
                else -> Unit
            }
            return
        }
        if (emojiSearchActive) {
            when (key.keyType) {
                KeyType.SPACE -> emojiPickerView?.appendSearch(" ")
                KeyType.RETURN -> endEmojiSearch()
                else -> Unit
            }
            return
        }
        if (clipboardEditActive) {
            when (key.keyType) {
                KeyType.SPACE -> clipboardDrawerView?.appendEditText(" ")
                KeyType.RETURN -> {
                    clipboardDrawerView?.saveEdit()
                    endClipboardEdit(reopenDrawer = true)
                }
                else -> Unit
            }
            return
        }

        if ((key.keyType == KeyType.SPACE || key.keyType == KeyType.RETURN) && composeEnd(space = key.keyType == KeyType.SPACE)) return

        when (key.keyType) {
            KeyType.SPACE -> {
                pendingShortcutUndo = null
                val now = android.os.SystemClock.uptimeMillis()
                // Double tap space for period
                val spaceBefore = ic.getTextBeforeCursor(48, 0)?.toString().orEmpty()
                val inUrlTokenBeforeSpace = fieldKind == KeyboardLayoutFactory.FIELD_URL &&
                    InputFieldPolicy.isInActiveUrlToken(spaceBefore.trimEnd())
                val endsWithWordSpace = spaceBefore.length >= 2 &&
                    spaceBefore.last() == ' ' &&
                    isDoubleSpacePeriodAnchor(spaceBefore[spaceBefore.length - 2])
                val endsWithWordTwoSpaces = spaceBefore.length >= 3 &&
                    spaceBefore.endsWith("  ") &&
                    isDoubleSpacePeriodAnchor(spaceBefore[spaceBefore.length - 3])
                // A suggestion or glide commit already appended a trailing space: absorb a redundant
                // Space tap so tapping the bar + double-space inserts ". " cleanly instead of "  ".
                if (autoSpacePending && wordBuffer.isEmpty() && endsWithWordSpace) {
                    autoSpacePending = false
                    lastKeyWasSpace = true
                    spaceFollowedWord = true
                    spaceAfterWordSpace = false
                    lastSpacePressTime = now
                    updateNextWordPredictions()
                    return
                }
                autoSpacePending = false
                val allowDoubleSpacePeriod = preferences.doubleSpacePeriodEnabled && !inUrlTokenBeforeSpace &&
                    currentMode != KeyboardMode.NUMPAD && !KeyboardLayoutFactory.isNumericFieldKind(fieldKind)
                // Our own record of "the last key was a space right after a word" decides; what the
                // app reports only vetoes when it clearly disagrees (some apps answer late).
                val appAgrees = spaceBefore.length < 2 || endsWithWordSpace
                if (allowDoubleSpacePeriod && lastKeyWasSpace && spaceFollowedWord &&
                    (now - lastSpacePressTime < 700) && wordBuffer.isEmpty() && appAgrees) {
                    ic.deleteSurroundingText(1, 0)
                    ic.commitText(". ", 1)
                    lastSpacePressTime = 0L
                    spaceFollowedWord = false
                    spaceAfterWordSpace = false
                    if (preferences.autoCapitalizationEnabled && autoCapEligibleField && supportsAutoCapitalization(currentLanguage)) {
                        currentMode = KeyboardMode.UPPERCASE
                    } else if (currentMode == KeyboardMode.UPPERCASE) {
                        currentMode = KeyboardMode.LOWERCASE
                    }
                    updateKeyboardLayout()
                    updateNextWordPredictions()
                    return
                }
                // Delayed double-space right after an existing word-trailing space (e.g. user paused
                // > 700 ms after autocorrect finished on Space #1, then tapped Space twice).
                if (allowDoubleSpacePeriod && lastKeyWasSpace && spaceAfterWordSpace &&
                    (now - lastSpacePressTime < 700) && wordBuffer.isEmpty() && endsWithWordTwoSpaces) {
                    ic.deleteSurroundingText(2, 0)
                    ic.commitText(". ", 1)
                    lastSpacePressTime = 0L
                    spaceFollowedWord = false
                    spaceAfterWordSpace = false
                    if (preferences.autoCapitalizationEnabled && autoCapEligibleField && supportsAutoCapitalization(currentLanguage)) {
                        currentMode = KeyboardMode.UPPERCASE
                    } else if (currentMode == KeyboardMode.UPPERCASE) {
                        currentMode = KeyboardMode.LOWERCASE
                    }
                    updateKeyboardLayout()
                    updateNextWordPredictions()
                    return
                }
                spaceFollowedWord = !lastKeyWasSpace &&
                    (wordBuffer.isNotEmpty() || spaceBefore.lastOrNull()?.let { isDoubleSpacePeriodAnchor(it) } == true)
                spaceAfterWordSpace = wordBuffer.isEmpty() && endsWithWordSpace
                lastSpacePressTime = now
                lastKeyWasSpace = true
                // iOS: a space after punctuation typed on the 123 / #+= page goes back to letters
                // (after digits it stays, for "10 20 30").
                if ((currentMode == KeyboardMode.NUMERIC || currentMode == KeyboardMode.SYMBOL) &&
                    spaceBefore.lastOrNull()?.let { !it.isDigit() && !it.isWhitespace() } == true) {
                    currentMode = KeyboardMode.LOWERCASE
                    updateKeyboardLayout()
                }

                when (tryExpandEnglishShortcut(ic, " ")) {
                    ShortcutExpandOutcome.EXPANDED_WITH_CURSOR -> {
                        resetDoubleSpaceState()
                        return
                    }
                    ShortcutExpandOutcome.EXPANDED -> return
                    ShortcutExpandOutcome.NONE -> Unit
                }
                suppressedShortcutOnce = null
                if (autocorrectPendingWord(" ")) return
                val textBefore = ic.getTextBeforeCursor(100, 0)?.toString() ?: ""
                val previousWords = extractPreviousWords(textBefore)

                if (wordBuffer.isNotEmpty()) {
                    val typed = wordBuffer.toString()
                    dictionaryEngine.undoManager.consumeSuppressedOnce(typed)
                    if (!isIncognito() && !isPasswordField) {
                        dictionaryEngine.onWordCommitted(typed, previousWords = previousWords)
                    }
                    learnFromEdit(typed)
                    flushAcceptedCoreTouches()
                } else {
                    editingFrom = null
                    clearCoreTouches()
                }
                manualEditNoAutocorrect = false
                ic.commitText(" ", 1)
                applyContextFix()
                wordBuffer.clear()
                currentWordTouches.clear()
                updateNextWordPredictions()
                refreshAutoCapitalization()
            }

            KeyType.RETURN -> {
                val handledByComposeEnd = lastComposeEndExpandedShortcut
                lastComposeEndExpandedShortcut = false
                if (!handledByComposeEnd) {
                    pendingShortcutUndo = null
                }
                resetDoubleSpaceState()
                if (!handledByComposeEnd) {
                    val urlSingleToken = fieldKind == KeyboardLayoutFactory.FIELD_URL &&
                        !(ic.getTextBeforeCursor(64, 0)?.toString().orEmpty().any { it.isWhitespace() })
                    val expandOutcome = if (urlSingleToken) {
                        ShortcutExpandOutcome.NONE
                    } else {
                        tryExpandEnglishShortcut(ic, "")
                    }
                    suppressedShortcutOnce = null
                    if (expandOutcome == ShortcutExpandOutcome.EXPANDED_WITH_CURSOR) {
                        wordBuffer.clear()
                        currentWordTouches.clear()
                        clearCoreTouches()
                        manualEditNoAutocorrect = false
                        suggestionStripView?.clearSuggestions()
                        return
                    }
                    if (expandOutcome == ShortcutExpandOutcome.NONE && !urlSingleToken) {
                        autocorrectPendingWord("")
                    }
                }
                if (returnActionId != EditorInfo.IME_ACTION_NONE && returnActionId != EditorInfo.IME_ACTION_UNSPECIFIED) {
                    ic.performEditorAction(returnActionId)
                } else {
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                }
                wordBuffer.clear()
                currentWordTouches.clear()
                clearCoreTouches()
                manualEditNoAutocorrect = false
                suggestionStripView?.clearSuggestions()
                // New line (or the field sent and cleared): sentence-start predictions, like iOS,
                // once the app has applied the Enter.
                keyboardView?.post { refreshAutoCapitalization(); updateNextWordPredictions() }
            }

            KeyType.DICTATION -> if (keyboardView?.layout?.micIsTools == true) showToolsBar(key) else if (translateKeyOn()) { if (translateActive) endTranslate() else startTranslate() } else toggleDictation()

            else -> {}
        }
    }

    override fun onText(text: String, touchX: Float, touchY: Float) {
        cachedIc?.beginEvent() // new input event: revalidate cached field text on first read
        lastUndoRevertUptimeMs = 0L
        lastDeleteEventUptimeMs = 0L
        lastGlideWord = null
        cursorWordFix = null
        if (wtDescribeActive) {
            writingToolsView?.appendInstruction(text)
            if (currentMode == KeyboardMode.UPPERCASE) { currentMode = KeyboardMode.LOWERCASE; updateKeyboardLayout() }
            return
        }
        if (emojiSearchActive) {
            emojiPickerView?.appendSearch(text)
            return
        }
        if (clipboardEditActive) {
            clipboardDrawerView?.appendEditText(text)
            return
        }
        if (translateActive) {
            translatePanel?.append(text)
            retranslate()
            if (currentMode == KeyboardMode.UPPERCASE) { currentMode = KeyboardMode.LOWERCASE; updateKeyboardLayout() }
            return
        }
        pendingShortcutUndo = null
        val hadAutoSpace = autoSpacePending
        resetDoubleSpaceState()
        if (composeText(text, touchX, touchY)) return
        // Typing while dictating (iOS): keep listening; the live words step aside.
        if (voiceDictationEngine.isDictationActive) liveDictation.userEdited()
        val ic = currentInputConnection ?: return
        punctSpaceRemoved = null
        // URL fields: ".com", ".vn", "://", or "/" hug the word when a trailing space was just inserted.
        if (fieldKind == KeyboardLayoutFactory.FIELD_URL && wordBuffer.isEmpty() &&
            (InputFieldPolicy.isUrlTldOrSchemeChip(text) || text == "/")
        ) {
            val before = ic.getTextBeforeCursor(64, 0)?.toString().orEmpty()
            val selected = ic.getSelectedText(0)
            val shouldHug = InputFieldPolicy.isUrlTldOrSchemeChip(text) ||
                (text == "/" && (hadAutoSpace || !before.dropLast(1).any { it.isWhitespace() }))
            if (shouldHug && selected.isNullOrEmpty() && before.length >= 2 &&
                before.last() == ' ' && before[before.length - 2].isLetterOrDigit()
            ) {
                ic.beginBatchEdit()
                ic.deleteSurroundingText(1, 0)
                ic.commitText(text, 1)
                ic.endBatchEdit()
                punctSpaceRemoved = if (text.length == 1) text[0] else null
                wordBuffer.clear(); currentWordTouches.clear()
                refreshAutoCapitalization()
                updateNextWordPredictions()
                return
            }
        }
        // "word ." → "word." and "word? ?" → "word??": punctuation typed after a space hugs the word
        // (and repeated .!? hugs the previous .!? so "???", "...", "!!!", "?!" never get split by auto-space).
        // French keeps its space before ! and ? (French typography); ; and : are left alone so ":)" still works.
        if (text.length == 1 && text[0] in SPACE_HUGGING_PUNCT && wordBuffer.isEmpty() &&
            currentMode != KeyboardMode.NUMPAD && !KeyboardLayoutFactory.isNumericFieldKind(fieldKind) &&
            !(preferences.activeLanguage == LanguageLayout.AZERTY && text[0] in "!?")) {
            val before = ic.getTextBeforeCursor(3, 0)?.toString().orEmpty()
            val selected = ic.getSelectedText(0)
            val prevChar = if (before.length >= 2 && before.last() == ' ') before[before.length - 2] else '\u0000'
            val hugsWord = prevChar.isLetterOrDigit() || prevChar in ")\"'’”»"
            val hugsRepeatedPunct = text[0] in ".!?" && prevChar in ".!?"
            if ((hugsWord || hugsRepeatedPunct) && selected.isNullOrEmpty()) {
                ic.beginBatchEdit()
                ic.deleteSurroundingText(1, 0)
                ic.commitText(text, 1)
                ic.endBatchEdit()
                punctSpaceRemoved = if (hugsWord) text[0] else null
                wordBuffer.clear(); currentWordTouches.clear()
                if (text[0] in ".!?" && currentMode != KeyboardMode.NUMERIC && currentMode != KeyboardMode.SYMBOL && currentMode != KeyboardMode.NUMPAD &&
                    preferences.autoCapitalizationEnabled && autoCapEligibleField && supportsAutoCapitalization(currentLanguage)) {
                    currentMode = KeyboardMode.UPPERCASE; updateKeyboardLayout()
                } else refreshAutoCapitalization()
                updateNextWordPredictions()
                return
            }
        }
        // Punctuation ends the word: expand Text Replacement first, then autocorrect ("helo," → "hello,").
        val autoSpacePunct = shouldAutoSpaceAfterPunctuation(ic, text)
        val punctSeparator = if (autoSpacePunct) "$text " else text
        val allowPunctFix = text.length == 1 && text[0] in ".,!?;:" &&
            (fieldKind != KeyboardLayoutFactory.FIELD_URL || text[0] !in ".:/?;")
        if (allowPunctFix) {
            if (tryExpandEnglishShortcut(ic, punctSeparator) != ShortcutExpandOutcome.NONE) {
                if (text[0] in ".!?" && currentMode != KeyboardMode.NUMERIC && currentMode != KeyboardMode.SYMBOL && currentMode != KeyboardMode.NUMPAD &&
                    preferences.autoCapitalizationEnabled && autoCapEligibleField && supportsAutoCapitalization(currentLanguage)) {
                    currentMode = KeyboardMode.UPPERCASE; updateKeyboardLayout()
                }
                return
            }
            if (autocorrectPendingWord(punctSeparator)) {
                if (text[0] in ".!?" && currentMode != KeyboardMode.NUMERIC && currentMode != KeyboardMode.SYMBOL && currentMode != KeyboardMode.NUMPAD &&
                    preferences.autoCapitalizationEnabled && autoCapEligibleField && supportsAutoCapitalization(currentLanguage)) {
                    currentMode = KeyboardMode.UPPERCASE; updateKeyboardLayout()
                }
                return
            }
        }
        ic.commitText(if (autoSpacePunct) "$text " else text, 1)
        if (text.length == 1 && text[0] in ".,!?" && !(fieldKind == KeyboardLayoutFactory.FIELD_URL && text[0] in ".?")) {
            applyContextFix()
        }

        if (text.length == 1 && (text[0].isLetter() || text[0] == '\'')) {
            wordKeyMatrix()
            if (touchX >= 0f && touchY >= 0f) {
                currentWordTouches.add(com.jboard.keyboard.dictionary.TouchPoint(text[0], touchX, touchY))
                recordCoreTouch(text[0], touchX, touchY)
            }
            // The current word lives only in memory and drives autocorrect / suggestions; incognito
            // stops *learning* (gated where words are committed and in DictionaryEngine), it must not
            // switch autocorrect off. Password fields keep nothing at all.
            if (!isPasswordField) wordBuffer.append(text)
            if (tryInstantExpandEnglish(ic)) {
                if (currentMode == KeyboardMode.UPPERCASE) {
                    currentMode = KeyboardMode.LOWERCASE
                    updateKeyboardLayout()
                }
                return
            }
            updateSuggestions()

            if (currentMode == KeyboardMode.UPPERCASE) {
                currentMode = KeyboardMode.LOWERCASE
                updateKeyboardLayout()
            }
        } else {
            if (wordBuffer.isNotEmpty()) {
                dictionaryEngine.undoManager.consumeSuppressedOnce(wordBuffer.toString())
                flushAcceptedCoreTouches()
            } else {
                clearCoreTouches()
            }
            manualEditNoAutocorrect = false
            wordBuffer.clear()
            currentWordTouches.clear()
            if (tryInstantExpandEnglish(ic)) return
            updateNextWordPredictions()
            // iOS returns to letters after typing a space-ending symbol like "'" on the 123 page
            if (currentMode == KeyboardMode.NUMERIC && text == "'") onModeChange(KeyboardMode.LOWERCASE)
            refreshAutoCapitalization()
        }
    }

    /** The punctuation that just took the place of a space ("word ." → "word."), for backspace. */
    private var punctSpaceRemoved: Char? = null

    private fun shouldAutoSpaceAfterPunctuation(
        ic: android.view.inputmethod.InputConnection,
        text: String
    ): Boolean {
        if (!preferences.autoSpaceAfterPunctuation || !autoCapEligibleField ||
            fieldKind != KeyboardLayoutFactory.FIELD_TEXT || currentMode == KeyboardMode.NUMPAD
        ) {
            return false
        }
        if (text.length != 1 || text[0] !in ",.!?;:") return false
        val before = try { ic.getTextBeforeCursor(48, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
        if (before.isEmpty() || !before.last().isLetter()) return false
        val token = before.takeLastWhile { !it.isWhitespace() }
        // Never insert auto-space inside URLs, emails, paths, or domain tokens (e.g. https://www.test.com, duong@gmail.com).
        val p = text[0]
        if (p == ':' && token.lowercase() in setOf("http", "https", "ftp", "ssh", "file", "mailto", "tel")) {
            return false
        }
        if (p == '.' && (token.equals("www", ignoreCase = true) || token.any { it == '@' || it == '/' || it == ':' || it == '.' || it == '_' })) {
            return false
        }
        return true
    }

    private fun updateInputFieldFlags(inputType: Int) {
        isPasswordField = isPasswordInputType(inputType)
        autoCapEligibleField = InputFieldPolicy.isAutoCapEligible(inputType)
        telexDisabledField = InputFieldPolicy.isTelexDisabled(inputType)
        autocorrectEligibleField = isAutocorrectEligibleInputType(inputType)
        fieldKind = InputFieldPolicy.fieldKindFor(inputType)
        updateShortcutFieldFlags(inputType)
    }

    private fun updateShortcutFieldFlags(inputType: Int) {
        shortcutFieldBlocked = InputFieldPolicy.isShortcutBlocked(inputType, isPasswordField)
        shortcutEmailField = InputFieldPolicy.isEmailField(inputType)
    }

    private fun performSoftUndoFeedback() {
        if (preferences.hapticsEnabled) {
            keyboardView?.performHapticFeedback(
                android.view.HapticFeedbackConstants.CLOCK_TICK,
                android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
            )
        }
    }

    override fun onDelete() {
        cachedIc?.beginEvent() // new input event: revalidate cached field text on first read
        val nowDeleteMs = android.os.SystemClock.uptimeMillis()
        val deltaSinceLastDelete = nowDeleteMs - lastDeleteEventUptimeMs
        lastDeleteEventUptimeMs = nowDeleteMs
        // Smooth post-undo repeat guard: only throttle hold-repeat right after reverting an
        // autocorrection/shortcut so rapid intentional manual Backspace taps are never swallowed
        // under any setting (including swipeToDeleteWords = false).
        if (keyboardView?.isBackspaceRepeating == true &&
            lastUndoRevertUptimeMs > 0L &&
            (nowDeleteMs - lastUndoRevertUptimeMs) < 240L &&
            deltaSinceLastDelete < 130L
        ) {
            return
        }
        cursorWordFix = null
        if (wtDescribeActive) {
            writingToolsView?.deleteInstructionChar()
            return
        }
        if (emojiSearchActive) {
            emojiPickerView?.deleteSearchChar()
            return
        }
        if (clipboardEditActive) {
            clipboardDrawerView?.deleteEditChar()
            return
        }
        if (translateActive) {
            translatePanel?.deleteChar()
            retranslate()
            return
        }
        resetDoubleSpaceState()
        val icForUndo = currentInputConnection
        if (icForUndo != null && tryUndoTextReplacement(icForUndo)) return
        if (composeDelete()) return
        if (voiceDictationEngine.isDictationActive) liveDictation.userEdited()
        val ic = currentInputConnection ?: return
        val textBefore = ic.getTextBeforeCursor(100, 0)?.toString() ?: ""
        // Backspace right after "word ." became "word.": back to "word " (the space comes back).
        punctSpaceRemoved?.let { p ->
            punctSpaceRemoved = null
            if (textBefore.endsWith(p) && ic.getSelectedText(0).isNullOrEmpty()) {
                ic.beginBatchEdit(); ic.deleteSurroundingText(1, 0); ic.commitText(" ", 1); ic.endBatchEdit()
                refreshAutoCapitalization()
                updateNextWordPredictions()
                return
            }
        }

        // After autocorrection finishes, Backspace deletes normally on the corrected word
        // (removing the trailing separator, then reopening the corrected word char-by-char
        // via the normal delete path below) instead of reverting to the mistyped characters.

        val selected = ic.getSelectedText(0)
        var deleted = 0
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else if (textBefore.isEmpty()) {
            // Nothing before the cursor (or the app hides it): send a real DEL key event.
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
        } else {
            // Delete whole surrogate pairs / emoji so they never break in half.
            val count = if (textBefore.length >= 2 && Character.isLowSurrogate(textBefore.last())) 2 else 1
            ic.deleteSurroundingText(count, 0)
            deleted = count
        }

        if (currentWordTouches.isNotEmpty()) currentWordTouches.removeAt(currentWordTouches.size - 1)
        popCoreTouch()
        if (wordBuffer.isNotEmpty()) {
            wordBuffer.deleteCharAt(wordBuffer.length - 1)
            if (wordBuffer.isEmpty()) manualEditNoAutocorrect = false
            updateSuggestions()
        } else {
            // Backspacing into a word (e.g. to fix a typo): it's the word being typed again,
            // so the bar shows fixes and completions for it instead of next-word guesses (iOS).
            val now = if (deleted > 0) textBefore.dropLast(deleted) else ""
            val after = try { ic.getTextAfterCursor(2, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
            val word = now.takeLastWhile { it.isLetter() || it == '\'' }
            if (currentLanguage == LanguageLayout.VIETNAMESE && !telexDisabledField && !isNonTelexText(now) &&
                word.isNotEmpty() && word.length <= 32 &&
                word.all { isLatinOrVietnameseLetter(it) } && (after.isEmpty() || !isLatinOrVietnameseLetter(after[0]))
            ) {
                reopenVietnameseWord(ic, word)
            } else if (currentLanguage == LanguageLayout.VIETNAMESE && isNonTelexText(now) &&
                fieldKind == KeyboardLayoutFactory.FIELD_URL && word.isNotEmpty() && word.length <= 32 &&
                (after.isEmpty() || !after[0].isLetter())
            ) {
                currentWordTouches.clear()
                clearCoreTouches()
                manualEditNoAutocorrect = true
                if (!isPasswordField) wordBuffer.append(word)
                updateSuggestions()
            } else if (currentLanguage == LanguageLayout.KOREAN && word.isNotEmpty() && word.length <= 32 && (after.isEmpty() || !after[0].isLetter())) {
                clearCoreTouches()
                manualEditNoAutocorrect = true
                // The last syllable goes back into the composer, so the next Backspace removes one
                // jamo (굴 -> 구) and new keys join it (구 + ㄱ -> 국), like a word still being typed.
                if (!reopenKoreanLastSyllable(ic, word)) {
                    koCommittedPrefix.setLength(0)
                    koCommittedPrefix.append(word)
                    koWordBuffer.setLength(0)
                    koWordBuffer.append(word)
                }
                updateKoreanSuggestions()
            } else if (word.isNotEmpty() && word.length <= 32 && (after.isEmpty() || !after[0].isLetter()) && !composerLanguage()) {
                currentWordTouches.clear()
                clearCoreTouches()
                manualEditNoAutocorrect = true
                if (editingFrom == null) editingFrom = word
                if (!isPasswordField) wordBuffer.append(word)
                updateSuggestions()
            } else {
                updateNextWordPredictions()
            }
            keyboardView?.post { refreshAutoCapitalization() }
        }
    }

    override fun onShiftToggle() {
        val now = System.currentTimeMillis()
        currentMode = when (currentMode) {
            KeyboardMode.LOWERCASE -> KeyboardMode.UPPERCASE
            KeyboardMode.UPPERCASE -> if (now - lastShiftPressTime < 300) KeyboardMode.CAPS_LOCK else KeyboardMode.LOWERCASE
            KeyboardMode.CAPS_LOCK -> KeyboardMode.LOWERCASE
            else -> KeyboardMode.LOWERCASE
        }
        lastShiftPressTime = now
        updateKeyboardLayout()
    }

    /**
     * Returns true when the next typed letter should start a capitalized word:
     * at the start of a field or line, or right after sentence-ending punctuation.
     * Common abbreviations ("z.B.", "e.g.", "b.") are deliberately not treated as sentence ends.
     */
    private fun isAtSentenceStart(textBefore: String?): Boolean {
        if (textBefore.isNullOrEmpty()) return true
        val trimmed = textBefore.trimEnd(' ')
        // The cursor must sit at a word boundary (text ends in a space or newline); otherwise we are mid-word
        if (trimmed.isEmpty()) return true
        if (trimmed.last() != '\n' && trimmed.length == textBefore.length) return false
        var i = trimmed.length - 1
        // Skip trailing closing quotes and brackets so `."` or `?)` still count as sentence ends
        while (i >= 0 && (trimmed[i] == '"' || trimmed[i] == '“' || trimmed[i] == '”' ||
                trimmed[i] == '»' || trimmed[i] == '›' || trimmed[i] == '’' ||
                trimmed[i] == '\'' || trimmed[i] == ')' || trimmed[i] == ']')
        ) i--
        if (i < 0) return false
        val c = trimmed[i]
        if (c == '\n') return true
        if (c == '!' || c == '?' || c == '…' || c == '‼' || c == '⁇') return true
        if (c == '.') {
            // Heuristic abbreviation guard: ".<letter>." (z.B., e.g.) or single-letter "b."
            if (i >= 2 && trimmed[i - 1].isLetter() && trimmed[i - 2] == '.') return false
            if (i == 1 && trimmed[0].isLetter()) return false
            return true
        }
        return false
    }

    /**
     * Re-evaluates the shift state from the text around the cursor and lights the
     * shift key up when the next word should be capitalized (Gboard/iOS behaviour).
     * Manual CAPS_LOCK and symbol/number layouts are never touched.
     */
    private fun supportsAutoCapitalization(language: LanguageLayout = currentLanguage): Boolean =
        language !in CASELESS_OR_SHIFT_LAYER_LANGUAGES

    private fun refreshAutoCapitalization() {
        if (currentMode == KeyboardMode.CAPS_LOCK ||
            currentMode == KeyboardMode.NUMERIC ||
            currentMode == KeyboardMode.SYMBOL ||
            currentMode == KeyboardMode.NUMPAD
        ) return
        val wanted = preferences.autoCapitalizationEnabled && autoCapEligibleField && supportsAutoCapitalization(currentLanguage)
        val shouldCap = wanted && isAtSentenceStart(
            try {
                currentInputConnection?.getTextBeforeCursor(48, 0)?.toString()
            } catch (e: Exception) {
                null
            }
        )
        val newMode = if (shouldCap) KeyboardMode.UPPERCASE else KeyboardMode.LOWERCASE
        if (newMode != currentMode) {
            currentMode = newMode
            updateKeyboardLayout()
        }
    }

    override fun onModeChange(mode: KeyboardMode) {
        if (mode == KeyboardMode.LOWERCASE && currentMode == KeyboardMode.LOWERCASE && isCheonjiinActive()) {
            onLanguageSwitch()
            return
        }
        currentMode = if (mode == KeyboardMode.NUMERIC && currentMode == KeyboardMode.NUMERIC) {
            KeyboardMode.NUMPAD
        } else {
            mode
        }
        updateKeyboardLayout()
    }

    override fun onNumpadToggleRequested() {
        toggleNumpad()
    }

    fun toggleNumpad() {
        currentMode = if (currentMode == KeyboardMode.NUMPAD) KeyboardMode.LOWERCASE else KeyboardMode.NUMPAD
        updateKeyboardLayout()
    }

    fun currentModeForTest(): KeyboardMode = currentMode

    /** Globe tap: next keyboard in the user's list (iOS). With one keyboard, open the menu. */
    override fun onLanguageSwitch() {
        if (isComposing()) resetComposition(commit = true)
        val langs = preferences.enabledLanguages
        if (langs.size <= 1) {
            keyboardView?.layout?.let { onGlobeLongPress(RectF(it.globeButtonBounds)) }
            return
        }
        val next = langs[(langs.indexOf(currentLanguage) + 1).mod(langs.size)]
        onLanguageSelected(next)
    }

    override fun onLanguageSwipe(direction: Int) {
        if (isComposing()) resetComposition(commit = true)
        val langs = preferences.enabledLanguages
        if (langs.size <= 1) return
        val step = if (direction >= 0) 1 else -1
        val next = langs[(langs.indexOf(currentLanguage) + step).mod(langs.size)]
        onLanguageSelected(next)
    }

    override fun onLanguageSelected(language: LanguageLayout) {
        if (isComposing()) resetComposition(commit = true)
        if (language != currentLanguage) languageBeforeDownload = currentLanguage
        currentLanguage = language
        ensureLanguagePacks(language)
        preferences.activeLanguage = currentLanguage
        dictionaryEngine.setLanguage(currentLanguage)
        updateSecondaryLanguages()
        if (!supportsAutoCapitalization(currentLanguage) && currentMode == KeyboardMode.UPPERCASE) {
            currentMode = KeyboardMode.LOWERCASE
        }
        updateKeyboardLayout()
    }

    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype?) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        // Follow the subtype selected in the system input settings (e.g. German).
        val locale = newSubtype?.locale?.takeIf { it.isNotBlank() } ?: return
        val layout = LanguageLayout.fromLocale(locale)
        if (layout != currentLanguage) {
            val langs = preferences.enabledLanguages
            if (layout !in langs) preferences.enabledLanguages = langs + layout
            onLanguageSelected(layout)
        }
    }

    override fun onOneHandedModeChange(oneHandedMode: OneHandedMode) {
        this.oneHandedMode = oneHandedMode
        preferences.oneHandedMode = oneHandedMode
        updateKeyboardLayout()
    }

    override fun onEmojiPickerRequested() = showEmojiPicker()

    override fun onAccentBar(items: List<String>?, selectedIndex: Int) {
        accentBarActive = !items.isNullOrEmpty()
        updateTopBarVisibility()
        suggestionStripView?.showAccentBar(items, selectedIndex)
    }

    override fun accentIndexAt(screenX: Float): Int? = suggestionStripView?.accentIndexAtScreenX(screenX)

    /** Builds the Globe long-press menu strictly in [KeyboardPreferences.globeMenuItems] order. */
    private fun buildGlobeContextMenu(): JboardContextMenu {
        val menu = JboardContextMenu(this, currentTheme)
        for (itemId in preferences.globeMenuItems) {
            when (itemId) {
                "languages" -> {
                    for (lang in preferences.enabledLanguages) {
                        menu.item(lang.localName, selected = lang == currentLanguage) { onLanguageSelected(lang) }
                    }
                }
                "settings" -> {
                    menu.item(tr("Keyboard Settings…")) { openSettings() }
                }
                "one_handed" -> {
                    menu.iconItem("ic_kb_left", oneHandedMode == OneHandedMode.LEFT_DOCKED, tr("Left-handed keyboard")) {
                        onOneHandedModeChange(OneHandedMode.LEFT_DOCKED)
                    }
                    menu.iconItem("ic_kb_full", oneHandedMode == OneHandedMode.NORMAL, tr("Full keyboard")) {
                        onOneHandedModeChange(OneHandedMode.NORMAL)
                    }
                    menu.iconItem("ic_kb_right", oneHandedMode == OneHandedMode.RIGHT_DOCKED, tr("Right-handed keyboard")) {
                        onOneHandedModeChange(OneHandedMode.RIGHT_DOCKED)
                    }
                }
                "clipboard" -> {
                    menu.item("Clipboard") { showClipboardDrawer() }
                }
                "floating" -> {
                    menu.item(if (preferences.floatingKeyboard) tr("Dock Keyboard") else tr("Floating Keyboard")) { toggleFloating() }
                    if (isWideScreen() || (isLandscape() && resources.configuration.screenWidthDp >= 600)) {
                        menu.item(tr("Split Keyboard"), selected = preferences.splitKeyboard) {
                            preferences.splitKeyboard = !preferences.splitKeyboard
                            if (preferences.splitKeyboard && preferences.floatingKeyboard) {
                                preferences.floatingKeyboard = false
                                applyFloating()
                            }
                            updateKeyboardLayout()
                        }
                    }
                }
                "incognito" -> {
                    menu.item("Incognito Mode", selected = isIncognito()) { toggleIncognito() }
                }
                "dictation" -> {
                    if (preferences.dictationEnabled) {
                        menu.item("Dictation") { startDictation() }
                    }
                }
                "top_bar" -> {
                    menu.item(if (preferences.showTopBar) "Hide Top Bar" else "Show Top Bar") {
                        preferences.showTopBar = !preferences.showTopBar
                        updateTopBarVisibility()
                    }
                }
                "undo" -> {
                    menu.item("Undo") { undoRedo(redo = false) }
                }
                "emoji" -> {
                    menu.item("Emoji") { showEmojiPicker() }
                }
                "text_edit" -> {
                    menu.item(tr("Text Editing")) { showTextEditPanel() }
                }
            }
        }
        return menu
    }

    /** Globe / emoji held: customizable iOS keyboard menu in user-configured order. */
    override fun onGlobeLongPress(anchor: RectF) {
        val kv = keyboardView ?: return
        openMenu?.dismiss()
        val menu = buildGlobeContextMenu()
        openMenu = menu
        menu.show(kv, anchor.left, anchor.top)
    }

    /** Builds the Period (.) long-press floating popup with quick punctuation chips + power actions. */
    private fun buildPeriodContextMenu(): JboardContextMenu {
        val menu = JboardContextMenu(this, currentTheme)
        val isWebField = preferences.webKeys && KeyboardLayoutFactory.isWebFieldKind(fieldKind)
        var addedAny = false
        fun addPunctuationChips() {
            if (isWebField) {
                menu.chipRow(listOf(".com", ".vn", ".org", ".net", ".io").map { ext ->
                    ext to { onText(ext) }
                })
            } else {
                menu.chipRow(listOf(",", "?", "!", ":", ";").map { ch ->
                    ch to { onText(ch) }
                })
                menu.chipRow(listOf("-", "(", ")", "@", "…").map { ch ->
                    ch to { onText(ch) }
                })
            }
            addedAny = true
        }
        for (itemId in preferences.periodMenuItems) {
            when (itemId) {
                "punctuation" -> addPunctuationChips()
                "clipboard" -> { menu.item("Clipboard") { showClipboardDrawer() }; addedAny = true }
                "text_edit" -> { menu.item(tr("Text Editing")) { showTextEditPanel() }; addedAny = true }
                "numpad" -> { menu.item(tr("Numpad"), selected = currentMode == KeyboardMode.NUMPAD) { toggleNumpad() }; addedAny = true }
                "dictation" -> {
                    if (preferences.dictationEnabled) {
                        menu.item("Dictation") { startDictation() }
                        addedAny = true
                    }
                }
                "undo" -> { menu.item("Undo") { undoRedo(redo = false) }; addedAny = true }
                "top_bar" -> {
                    menu.item(if (preferences.showTopBar) "Hide Top Bar" else "Show Top Bar") {
                        preferences.showTopBar = !preferences.showTopBar
                        updateTopBarVisibility()
                    }
                    addedAny = true
                }
                "incognito" -> { menu.item("Incognito Mode", selected = isIncognito()) { toggleIncognito() }; addedAny = true }
                "settings" -> { menu.item(tr("Keyboard Settings…")) { openSettings() }; addedAny = true }
                "floating" -> { menu.item(if (preferences.floatingKeyboard) tr("Dock Keyboard") else tr("Floating Keyboard")) { toggleFloating() }; addedAny = true }
                "one_handed" -> {
                    menu.iconItem("ic_kb_left", oneHandedMode == OneHandedMode.LEFT_DOCKED, tr("Left-handed keyboard")) {
                        onOneHandedModeChange(OneHandedMode.LEFT_DOCKED)
                    }
                    menu.iconItem("ic_kb_full", oneHandedMode == OneHandedMode.NORMAL, tr("Full keyboard")) {
                        onOneHandedModeChange(OneHandedMode.NORMAL)
                    }
                    menu.iconItem("ic_kb_right", oneHandedMode == OneHandedMode.RIGHT_DOCKED, tr("Right-handed keyboard")) {
                        onOneHandedModeChange(OneHandedMode.RIGHT_DOCKED)
                    }
                    addedAny = true
                }
                "languages" -> {
                    for (lang in preferences.enabledLanguages) {
                        menu.item(lang.localName, selected = lang == currentLanguage) { onLanguageSelected(lang) }
                        addedAny = true
                    }
                }
            }
        }
        if (!addedAny) {
            addPunctuationChips()
        }
        return menu
    }

    /** Period (.) held: show floating quick punctuation & actions menu right above the key. */
    override fun onPeriodLongPress(anchor: RectF) {
        val kv = keyboardView ?: return
        openMenu?.dismiss()
        val menu = buildPeriodContextMenu()
        openMenu = menu
        menu.show(kv, anchor.right, anchor.top, widthDp = 250, alignRight = true)
    }

    fun buildPeriodContextMenuForTest(): JboardContextMenu = buildPeriodContextMenu()

    private fun showRemoveSuggestionMenu(word: String, anchor: RectF) {
        val strip = suggestionStripView ?: return
        val clean = word.trim()
        if (clean.isEmpty()) return
        openMenu?.dismiss()
        val menu = JboardContextMenu(this, currentTheme)
            .item("${tr("Remove suggestion")} “$clean”") {
                blockSuggestionWord(clean)
            }
            .item(tr("Cancel")) {}
        openMenu = menu
        menu.show(strip, anchor.left, anchor.bottom, widthDp = 240, below = true)
    }

    fun blockSuggestionWord(word: String) {
        val clean = word.trim()
        if (clean.isEmpty()) return
        if (coreHandle != 0L) {
            JboardCore.blockSuggestion(coreHandle, coreLangCode(), clean)
        }
        if (::userDictionaryDb.isInitialized) {
            userDictionaryDb.deleteWord(clean, currentLanguage.name)
            userDictionaryDb.addIgnoredWord(clean)
        }
        if (::dictionaryEngine.isInitialized) {
            dictionaryEngine.reloadPersonal()
            dictionaryEngine.undoManager.reload()
        }
        when {
            currentLanguage == LanguageLayout.VIETNAMESE && viComposing.isNotEmpty() -> updateVietnameseSuggestions()
            currentLanguage == LanguageLayout.KOREAN && koWordBuffer.isNotEmpty() -> updateKoreanSuggestions()
            wordBuffer.isNotEmpty() -> updateSuggestions()
            else -> updateNextWordPredictions()
        }
    }

    /** Tests: ordered labels of the Globe long-press menu for the current preferences. */
    fun globeMenuLabelsForTest(): List<String> = buildGlobeContextMenu().titlesForTest()

    /** Tests: inspectable Globe long-press menu instance (including icon row & actions). */
    fun buildGlobeContextMenuForTest(): JboardContextMenu = buildGlobeContextMenu()

    /** "⋯" on foldables / tablets: Split or Full keyboard (iPhone Duo style). */
    override fun onLayoutMenuRequested(anchor: RectF) {
        val kv = keyboardView ?: return
        openMenu?.dismiss()
        val split = preferences.splitKeyboard
        val d = resources.displayMetrics.density
        openMenu = JboardContextMenu(this, currentTheme)
            .item("Full", selected = !split) { preferences.splitKeyboard = false; updateKeyboardLayout() }
            .item("Split", selected = split) { preferences.splitKeyboard = true; updateKeyboardLayout() }
            .also { it.show(kv, anchor.centerX() - 90 * d, anchor.top, widthDp = 180) }
    }

    /** Two-finger trackpad selection: the fixed end and the moving end (absolute offsets). */
    private var selectAnchor = -1
    private var selectEnd = -1
    /** Drag Selected Text: the block being moved, or null. */
    private var dragText: String? = null

    private fun selectionNow(): Triple<Int, Int, Int>? {
        val ex = currentInputConnection?.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0) ?: return null
        val len = ex.startOffset + (ex.text?.length ?: return null)
        return Triple(ex.startOffset + ex.selectionStart, ex.startOffset + ex.selectionEnd, len)
    }

    override fun onTrackpadSelecting(active: Boolean) {
        if (!active) { selectAnchor = -1; selectEnd = -1; return }
        dragText = null
        val (a, b, _) = selectionNow() ?: return
        selectAnchor = minOf(a, b); selectEnd = maxOf(a, b)
    }

    /** Where the dragged text started, to tidy the spaces it leaves behind. */
    private var dragFrom = -1

    /** Dropping moved words: one space where they were, a space on each side where they land (iOS). */
    private fun finishTextDrag() {
        val text = dragText ?: return
        val from = dragFrom
        dragText = null; dragFrom = -1
        if (from < 0) return
        val st = fieldState() ?: return
        val at = minOf(st.selStart, st.selEnd)
        if (at == from || at < 0 || at + text.length > st.text.length || st.text.substring(at, at + text.length) != text) return
        val edits = com.jboard.keyboard.service.MoveTidy.edits(st.text, at, text.length, from)
        if (edits.isEmpty()) return
        val ic = currentInputConnection ?: return
        var start = at
        ic.beginBatchEdit()
        for (e in edits) {
            ic.setSelection(e.pos, e.pos + e.delete)
            ic.commitText(e.insert, 1)
            if (e.pos < start || (e.pos == start && e.insert.isNotEmpty())) start += e.insert.length - e.delete
        }
        ic.setSelection(start, start + text.length)
        ic.endBatchEdit()
    }

    /** Moves the selected text by [steps] characters without touching the clipboard. */
    private fun dragSelection(steps: Int): Boolean {
        val text = dragText ?: return false
        val ic = currentInputConnection ?: return false
        val (a, b, len) = selectionNow() ?: return false
        val start = minOf(a, b)
        val target = (start + steps).coerceIn(0, len - text.length)
        if (target == start) return true
        ic.beginBatchEdit()
        ic.setSelection(start, start + text.length)
        ic.commitText("", 1)
        ic.setSelection(target, target)
        ic.commitText(text, 1)
        ic.setSelection(target, target + text.length)
        ic.endBatchEdit()
        audioHapticFeedback.performHapticFeedback(SoundType.STANDARD, preferences.hapticsEnabled, preferences.hapticsIntensity)
        return true
    }

    private val editHistory = EditHistory()

    private fun fieldState(): EditHistory.State? {
        val req = android.view.inputmethod.ExtractedTextRequest().apply { hintMaxChars = 20_000 }
        val ex = currentInputConnection?.getExtractedText(req, 0) ?: return null
        if (ex.startOffset != 0 || ex.partialStartOffset > 0) return null
        val t = ex.text?.toString() ?: return null
        return EditHistory.State(t, ex.selectionStart, ex.selectionEnd)
    }

    /** Never snapshot password / incognito fields (not even in memory). Opt-in feature only. */
    private fun recordHistory() {
        if (isPasswordField || isIncognito()) { editHistory.clear(); return }
        fieldState()?.let { editHistory.observe(it) }
    }

    /**
     * Swipe Gestures: undo / redo one word, delete run or paste. Uses the keyboard's own
     * history of this field; falls back to the app's Ctrl+Z / Ctrl+Shift+Z.
     */
    fun undoRedo(redo: Boolean) {
        val ic = currentInputConnection ?: return
        if (isComposing()) resetComposition(commit = true)
        val target = if (redo) editHistory.redo() else editHistory.undo()
        val current = fieldState()
        if (target != null && current != null) {
            ic.beginBatchEdit()
            ic.setSelection(0, current.text.length)
            ic.commitText(target.text, 1)
            ic.setSelection(target.selStart, target.selEnd)
            ic.endBatchEdit()
            wordBuffer.clear()
            mainHandler.postDelayed({ reopenWordOrPredict(); refreshAutoCapitalization() }, 40)
            return
        }
        val meta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or
            (if (redo) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0)
        val now = android.os.SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_Z, 0, meta))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_Z, 0, meta))
        wordBuffer.clear()
        mainHandler.postDelayed({ updateNextWordPredictions(); refreshAutoCapitalization() }, 40)
    }

    /**
     * After undo / redo the cursor can land right after a word: like backspacing into it,
     * the bar shows completions and fixes for that word; otherwise next-word predictions.
     */
    private fun reopenWordOrPredict() {
        val ic = currentInputConnection ?: return
        val before = try { ic.getTextBeforeCursor(40, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
        val after = try { ic.getTextAfterCursor(2, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
        val word = before.takeLastWhile { it.isLetter() || it == '\'' }
        if (currentLanguage == LanguageLayout.VIETNAMESE && !telexDisabledField && !isNonTelexText(before) &&
            word.isNotEmpty() && word.length <= 32 &&
            word.all { isLatinOrVietnameseLetter(it) } && (after.isEmpty() || !isLatinOrVietnameseLetter(after[0]))
        ) {
            reopenVietnameseWord(ic, word)
        } else if (word.isNotEmpty() && word.length <= 32 && (after.isEmpty() || !after[0].isLetter()) && !composerLanguage()) {
            currentWordTouches.clear()
            clearCoreTouches()
            manualEditNoAutocorrect = true
            wordBuffer.clear(); if (!isPasswordField) wordBuffer.append(word)
            updateSuggestions()
        } else updateNextWordPredictions()
    }

    override fun onCursorMoved(deltaSteps: Int) {
        cachedIc?.beginEvent() // new input event: revalidate cached field text on first read
        val ic = currentInputConnection ?: return
        if (dragSelection(deltaSteps)) return
        if (selectAnchor >= 0) {
            val len = selectionNow()?.third ?: return
            val end = (selectEnd + deltaSteps).coerceIn(0, len)
            if (end != selectEnd) {
                selectEnd = end
                ic.setSelection(minOf(selectAnchor, end), maxOf(selectAnchor, end))
                audioHapticFeedback.performHapticFeedback(SoundType.STANDARD, preferences.hapticsEnabled, preferences.hapticsIntensity)
            }
            return
        }
        val textBefore = ic.getTextBeforeCursor(1000, 0) ?: ""
        val textAfter = ic.getTextAfterCursor(1000, 0) ?: ""
        if (textBefore.isEmpty() && textAfter.isEmpty()) {
            // Apps that hide their text still understand arrow keys.
            val code = if (deltaSteps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
            repeat(kotlin.math.abs(deltaSteps)) { sendDownUpKeyEvents(code) }
            return
        }
        val extracted = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)
        val currentPos = extracted?.let { it.startOffset + it.selectionStart } ?: textBefore.length
        val minPos = currentPos - textBefore.length
        val target = (currentPos + deltaSteps).coerceIn(minPos, currentPos + textAfter.length)
        if (target != currentPos) {
            ic.setSelection(target, target)
            if (keyboardView?.isTrackpadMode == true) mainHandler.post { updateLoupe() }
            audioHapticFeedback.performHapticFeedback(SoundType.STANDARD, preferences.hapticsEnabled, preferences.hapticsIntensity)
        }
    }

    override fun onCursorMovedVertical(lines: Int) {
        cachedIc?.beginEvent() // new input event: revalidate cached field text on first read
        val code = if (lines < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN
        repeat(kotlin.math.abs(lines)) { sendDownUpKeyEvents(code) }
        mainHandler.postDelayed({ if (keyboardView?.isTrackpadMode == true) updateLoupe() }, 30)
        audioHapticFeedback.performHapticFeedback(SoundType.STANDARD, preferences.hapticsEnabled, preferences.hapticsIntensity)
    }

    /** Last caret position reported by the app (screen px): x, line top, line bottom. */
    private var caretOnScreen: FloatArray? = null
    private val caretBuf = FloatArray(2)

    /**
     * Refreshes the cursor loupe. When the app reports where its caret is, the loupe
     * floats right above it (iOS); otherwise it shows in the prediction bar.
     */
    private fun updateLoupe() {
        val ic = currentInputConnection
        val before = ic?.getTextBeforeCursor(24, 0)?.toString().orEmpty()
        val after = ic?.getTextAfterCursor(24, 0)?.toString().orEmpty()
        val caret = caretOnScreen
        val overlay = keyPopupOverlayView
        if (caret != null && overlay != null && overlay.isAttachedToWindow) {
            overlay.getLocationOnScreen(locationBuf)
            val top = caret[1] - locationBuf[1]
            // Only when the caret is above the keyboard (inside our full-height window).
            if (top >= 0f && top < (rootLayout?.top ?: 0)) {
                overlay.showCursorLoupe(caret[0] - locationBuf[0], top, caret[2] - caret[1], before, after)
                if (loupeActive) {
                    loupeActive = false
                    updateTopBarVisibility()
                }
                suggestionStripView?.showLoupe(null)
                return
            }
        }
        overlay?.hideCursorLoupe()
        if (!loupeActive) {
            loupeActive = true
            updateTopBarVisibility()
        }
        suggestionStripView?.showLoupe(before, after)
    }

    override fun onUpdateCursorAnchorInfo(info: android.view.inputmethod.CursorAnchorInfo) {
        super.onUpdateCursorAnchorInfo(info)
        val x = info.insertionMarkerHorizontal
        if (x.isNaN()) { caretOnScreen = null; return }
        // Local → screen coordinates with the app's matrix.
        val m = info.matrix
        caretBuf[0] = x; caretBuf[1] = info.insertionMarkerTop
        m.mapPoints(caretBuf)
        val sx = caretBuf[0]; val sTop = caretBuf[1]
        caretBuf[0] = x; caretBuf[1] = info.insertionMarkerBottom
        m.mapPoints(caretBuf)
        caretOnScreen = floatArrayOf(sx, sTop, caretBuf[1])
        if (keyboardView?.isTrackpadMode == true) updateLoupe()
    }

    /** Ask the app to report its caret position while the trackpad is on (and only then). */
    private fun monitorCursor(on: Boolean) {
        val ic = currentInputConnection ?: return
        try {
            ic.requestCursorUpdates(
                if (on) android.view.inputmethod.InputConnection.CURSOR_UPDATE_IMMEDIATE or
                    android.view.inputmethod.InputConnection.CURSOR_UPDATE_MONITOR else 0
            )
        } catch (_: Exception) {}
        if (!on) caretOnScreen = null
    }

    override fun onTrackpadStateChanged(active: Boolean) {
        monitorCursor(active)
        selectAnchor = -1; selectEnd = -1
        if (!active) finishTextDrag()
        dragText = if (active && preferences.dragSelectedText) currentInputConnection?.getSelectedText(0)?.toString()?.takeIf { it.isNotEmpty() } else null
        dragFrom = if (dragText != null) selectionNow()?.let { minOf(it.first, it.second) } ?: -1 else -1
        if (active) {
            updateLoupe()
        } else {
            if (loupeActive) {
                loupeActive = false
                updateTopBarVisibility()
            }
            suggestionStripView?.showLoupe(null)
            keyPopupOverlayView?.hideCursorLoupe()
        }
        if (!active) {
            wordBuffer.clear()
            currentWordTouches.clear()
            updateNextWordPredictions()
            refreshAutoCapitalization()
        }
    }

    /** Word inserted by the last swipe, so tapping an alternative in the bar swaps it. */
    private var lastGlideWord: String? = null

    override fun onGlideTypingCompleted(candidates: List<String>) {
        cachedIc?.beginEvent() // new input event: revalidate cached field text on first read
        if (candidates.isEmpty()) return
        if (translateActive) {
            val p = translatePanel ?: return
            p.append((if (p.sourceText.isNotEmpty() && !p.sourceText.endsWith(" ")) " " else "") + candidates.first() + " ")
            retranslate()
            return
        }
        val ic = currentInputConnection ?: return
        if (currentMode == KeyboardMode.NUMERIC || currentMode == KeyboardMode.SYMBOL || currentMode == KeyboardMode.NUMPAD) {
            ic.commitText(candidates.first(), 1)
            return
        }
        if (isComposing()) resetComposition(commit = true)
        val isViOrKo = currentLanguage == LanguageLayout.VIETNAMESE || currentLanguage == LanguageLayout.KOREAN
        val locale = if (currentLanguage == LanguageLayout.VIETNAMESE) java.util.Locale("vi", "VN") else java.util.Locale.ROOT
        fun cased(w: String) = when {
            currentLanguage == LanguageLayout.KOREAN -> w
            currentMode == KeyboardMode.CAPS_LOCK -> w.uppercase(locale)
            currentMode == KeyboardMode.UPPERCASE -> w.replaceFirstChar { it.titlecase(locale) }
            !isViOrKo && (w == "i" || w.startsWith("i'")) -> w.replaceFirstChar { it.uppercaseChar() }
            else -> w
        }
        val words = candidates.map { cased(it) }
        // A swiped word gets a space before it if it would otherwise touch the previous word.
        val before = ic.getTextBeforeCursor(64, 0)?.toString().orEmpty()
        val lead = if (before.isNotEmpty() && !before.last().isWhitespace() && before.last() !in "([{\"'“‘/@#.:=?&-_") " " else ""
        val top = words.first()
        val suppressSpace = fieldKind == KeyboardLayoutFactory.FIELD_URL &&
            InputFieldPolicy.shouldSuppressTrailingSpaceInUrl(before, 0)
        val committed = if (suppressSpace) "$lead$top" else "$lead$top "
        ic.commitText(committed, 1)
        lastGlideWord = if (suppressSpace) top else "$top "
        resetDoubleSpaceState()
        autoSpacePending = !suppressSpace && top.lastOrNull()?.let { isDoubleSpacePeriodAnchor(it) } == true
        if (isViOrKo) {
            recordViKoCommittedWord(top)
        } else {
            val textBefore = ic.getTextBeforeCursor(100, 0)?.toString() ?: ""
            if (!isIncognito() && !isPasswordField) {
                dictionaryEngine.onWordCommitted(top, previousWords = extractPreviousWords(textBefore).dropLast(1))
            }
        }
        wordBuffer.clear()
        currentWordTouches.clear()
        if (currentMode == KeyboardMode.UPPERCASE) { currentMode = KeyboardMode.LOWERCASE; updateKeyboardLayout() }
        // iOS shows the other guesses so a wrong swipe is one tap to fix.
        val alts = words.drop(1)
        if (alts.isNotEmpty() && preferences.predictiveTextEnabled) {
            suggestionStripView?.setSuggestions(com.jboard.keyboard.dictionary.AutocorrectResult(
                centerCandidate = alts.getOrNull(0) ?: "", leftCandidate = top, rightCandidate = alts.getOrNull(1) ?: "",
                isExactMatch = true, rawTypedWord = ""
            ))
        } else {
            updateNextWordPredictions()
        }
    }

    override fun getGlideDecoder() = dictionaryEngine.glideDecoder()

    override fun decodeNativeGlide(xs: FloatArray, ys: FloatArray, maxItems: Int): List<String> {
        if (coreHandle == 0L || isCheonjiinActive()) return emptyList()
        val useNativeEn = currentLanguage == LanguageLayout.QWERTY && JboardCore.isNativeLoaded
        if (currentLanguage != LanguageLayout.VIETNAMESE &&
            currentLanguage != LanguageLayout.KOREAN &&
            !useNativeEn
        ) {
            return emptyList()
        }
        val textBefore = try { currentInputConnection?.getTextBeforeCursor(100, 0)?.toString().orEmpty() } catch (_: Throwable) { "" }
        val prev1 = if (textBefore.isNotEmpty() && !textBefore.last().isWhitespace()) {
            ""
        } else {
            extractPreviousWords(textBefore).lastOrNull().orEmpty()
        }
        return JboardCore.decodeGlideInContext(coreHandle, coreLangCode(), prev1, xs, ys, maxItems)
    }

    override fun getGlideContext(): ((String) -> Long)? {
        val textBefore = currentInputConnection?.getTextBeforeCursor(100, 0)?.toString() ?: return null
        if (textBefore.isNotEmpty() && !textBefore.last().isWhitespace()) return null
        return dictionaryEngine.glideContext(extractPreviousWords(textBefore).lastOrNull())
    }

    override fun getDictionaryTrie(): Trie? {
        return dictionaryEngine.getTrie(currentLanguage)
    }

    /** iOS-style wrong-word fixes from context once a word ends ("your welcome" → "you're welcome"). */
    private fun applyContextFix(): Boolean {
        if (!isAutocorrectAllowedForCurrentField() || currentLanguage != LanguageLayout.QWERTY) return false
        val ic = currentInputConnection ?: return false
        val before = ic.getTextBeforeCursor(60, 0)?.toString() ?: return false
        if (fieldKind == KeyboardLayoutFactory.FIELD_URL && InputFieldPolicy.isInActiveUrlToken(before.trimEnd())) return false
        val (n, repl) = com.jboard.keyboard.dictionary.ContextFixes.fix(before) ?: return false
        val orig = before.takeLast(n)
        val trailingSep = repl.takeLastWhile { it.isWhitespace() || it in ".!?," }
        val origCore = if (trailingSep.isNotEmpty() && orig.endsWith(trailingSep)) orig.dropLast(trailingSep.length) else orig
        val replCore = if (trailingSep.isNotEmpty()) repl.dropLast(trailingSep.length) else repl
        val undoKey = origCore.trim()
        if (dictionaryEngine.undoManager.isIgnored(undoKey)) return false
        if (dictionaryEngine.undoManager.consumeSuppressedOnce(undoKey)) return false
        ic.beginBatchEdit()
        ic.deleteSurroundingText(n, 0)
        ic.commitText(repl, 1)
        ic.endBatchEdit()
        dictionaryEngine.undoManager.recordReplacement(origCore, replCore, trailingSep)
        return true
    }

    // Drag left from ⌫ to delete whole words.
    private var swipeAnchor = -1
    private var swipeLen = 0

    override fun onDeleteSwipe(words: Int) {
        cachedIc?.beginEvent() // new input event: revalidate cached field text on first read
        val ic = currentInputConnection ?: return
        if (swipeAnchor < 0) {
            if (isComposing()) resetComposition(commit = true)
            val et = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)
            swipeAnchor = if (et != null) et.startOffset + et.selectionEnd else -1
            if (swipeAnchor < 0) return
        }
        swipeLen = wordsBackLength(fullTextBeforeAnchor(ic), words)
        ic.setSelection(swipeAnchor - swipeLen, swipeAnchor)
    }

    override fun onDeleteSwipeEnd(delete: Boolean) {
        cachedIc?.beginEvent() // new input event: revalidate cached field text on first read
        val ic = currentInputConnection
        if (ic != null && swipeAnchor >= 0) {
            if (delete && swipeLen > 0) { ic.setSelection(swipeAnchor - swipeLen, swipeAnchor); ic.commitText("", 1) }
            else ic.setSelection(swipeAnchor, swipeAnchor)
        }
        swipeAnchor = -1; swipeLen = 0
        resetDoubleSpaceState()
        wordBuffer.clear(); currentWordTouches.clear()
        updateNextWordPredictions()
        refreshAutoCapitalization()
    }

    private fun fullTextBeforeAnchor(ic: android.view.inputmethod.InputConnection): String {
        val et = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest().apply { hintMaxChars = 4000 }, 0) ?: return ""
        val end = (swipeAnchor - et.startOffset).coerceIn(0, et.text.length)
        return et.text.substring(0, end)
    }

    /** Length of the last [words] words (with the spaces before each) at the end of [before]. */
    private fun wordsBackLength(before: String, words: Int): Int {
        var i = before.length
        repeat(words) {
            while (i > 0 && before[i - 1].isWhitespace()) i--
            if (i > 0 && !before[i - 1].isLetterOrDigit()) { while (i > 0 && !before[i - 1].isLetterOrDigit() && !before[i - 1].isWhitespace()) i-- }
            else while (i > 0 && (before[i - 1].isLetterOrDigit() || before[i - 1] == '\'')) i--
        }
        return before.length - i
    }

    /** Set by the space bar, cleared by any other key (double-space period needs two in a row). */
    private var lastKeyWasSpace = false

    /**
     * Autocorrects the word being typed when it ends: on space, on punctuation (". , ! ? ; :")
     * and on return, like iOS. Commits the fix followed by [separator] and returns true when
     * it changed something (the caller then doesn't type the separator itself).
     */
    /** Letter positions the current word was typed on (the 123 page may be showing now). */
    private var letterKeyMatrix: Map<Char, com.jboard.keyboard.dictionary.KeyCenter>? = null

    private fun wordKeyMatrix(): Map<Char, com.jboard.keyboard.dictionary.KeyCenter>? {
        val l = keyboardView?.layout
        val letters = l != null && (l.mode == KeyboardMode.LOWERCASE || l.mode == KeyboardMode.UPPERCASE || l.mode == KeyboardMode.CAPS_LOCK)
        if (letters) letterKeyMatrix = l!!.keyMatrix
        return letterKeyMatrix ?: if (letters) l!!.keyMatrix else null
    }

    /** The last space typed came straight after a word (so a second one makes a period). */
    private var spaceFollowedWord = false
    /** The last space was typed right after an existing word-trailing space ("word  "). */
    private var spaceAfterWordSpace = false
    /** A trailing space was auto-inserted by a suggestion tap or glide commit. */
    private var autoSpacePending = false

    private fun isDoubleSpacePeriodAnchor(c: Char): Boolean =
        c.isLetterOrDigit() || Character.getType(c) == Character.NON_SPACING_MARK.toInt()

    private fun resetDoubleSpaceState() {
        lastKeyWasSpace = false
        spaceFollowedWord = false
        spaceAfterWordSpace = false
        autoSpacePending = false
        lastSpacePressTime = 0L
    }

    private fun autocorrectPendingWord(separator: String): Boolean {
        val ic = currentInputConnection ?: return false
        if (!isAutocorrectAllowedForCurrentField() || wordBuffer.isEmpty()) return false
        val textBefore = ic.getTextBeforeCursor(100, 0)?.toString() ?: ""
        val previousWords = extractPreviousWords(textBefore)
        val typed = wordBuffer.toString()
        if (!textBefore.endsWith(typed)) return false
        if (fieldKind == KeyboardLayoutFactory.FIELD_URL) {
            if (separator.isNotEmpty() && separator[0] in ".:/?;@") return false
            if (InputFieldPolicy.isUrlSyntaxToken(typed) || InputFieldPolicy.isInActiveUrlToken(textBefore)) return false
        }
        val textAfter = try { ic.getTextAfterCursor(2, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
        if (!com.jboard.keyboard.dictionary.TextReplacementManager.hasBilateralWordBoundary(
                textBeforeCursor = textBefore,
                textAfterCursor = textAfter,
                token = typed
            ) || !isCurrentTokenOnStandaloneLeftBoundary(ic, typed)
        ) {
            return false
        }
        if (manualEditNoAutocorrect) {
            dictionaryEngine.undoManager.consumeSuppressedOnce(typed)
            manualEditNoAutocorrect = false
            return false
        }
        if (dictionaryEngine.undoManager.isIgnored(typed)) return false
        if (dictionaryEngine.undoManager.consumeSuppressedOnce(typed)) return false

        val prev1 = previousWords.lastOrNull() ?: ""
        val prev2 = if (previousWords.size >= 2) previousWords[previousWords.size - 2] else ""
        val (tx, ty) = snapshotCoreTouchCoords()
        val lowerTyped = typed.lowercase()
        val learnedFix = dictionaryEngine.learnedFixFor(typed)?.let { fix ->
            when {
                typed.length > 1 && typed.all { it.isUpperCase() } -> fix.uppercase()
                typed.firstOrNull()?.isUpperCase() == true -> fix.replaceFirstChar { if (it == 'ß') 'ẞ' else it.uppercaseChar() }
                else -> fix
            }
        }?.takeIf { it != typed }
        val contractionFix = if (learnedFix == null && currentLanguage == LanguageLayout.QWERTY) {
            val rawContraction = when {
                lowerTyped == "i" -> "I"
                lowerTyped == "ill" -> null
                else -> EN_CONTRACTIONS[lowerTyped]
            }
            rawContraction?.let { fix ->
                if (fix == "I" || fix.startsWith("I'") || fix.startsWith("I ")) {
                    fix
                } else {
                    when {
                        typed.length > 1 && typed.all { it.isUpperCase() } -> fix.uppercase()
                        typed.firstOrNull()?.isUpperCase() == true -> fix.replaceFirstChar { it.uppercaseChar() }
                        else -> fix
                    }
                }
            }?.takeIf { it != typed }
        } else null
        val deterministicFix = learnedFix ?: contractionFix
        val spatialFix = if (deterministicFix == null && currentLanguage == LanguageLayout.QWERTY && coreHandle != 0L) {
            JboardCore.autocorrectWord(coreHandle, JboardCore.LANG_EN, prev2, prev1, typed, typed, tx, ty)
                ?.takeIf { it.isNotBlank() && it != typed }
        } else null

        val candidate = when {
            deterministicFix != null -> deterministicFix
            spatialFix != null -> spatialFix
            else -> {
                val result = dictionaryEngine.getSuggestions(
                    rawInput = typed,
                    previousWords = previousWords,
                    autocorrectEnabled = true,
                    touchPoints = currentWordTouches.takeIf { it.size == wordBuffer.length },
                    keyMatrix = wordKeyMatrix()
                )
                if (!result.isAutocorrectCandidate || result.shortcutReplacement != null || result.centerCandidate.isEmpty() || result.centerCandidate == typed) return false
                result.centerCandidate
            }
        }
        // A corrected word at the start of a sentence gets its capital like the layout would give it.
        val replacement = if (preferences.autoCapitalizationEnabled && isAtSentenceStart(textBefore.dropLast(typed.length)) && autoCapEligibleField)
            candidate.replaceFirstChar { if (it == 'ß') 'ẞ' else it.uppercaseChar() }
        else candidate
        // Two-word places: "new york" → "New York", "san francisco" → "San Francisco".
        val prevWord = previousWords.lastOrNull()
        val before = textBefore.dropLast(typed.length)
        val fixPrev = replacement.first().isUpperCase() && dictionaryEngine.properForm(typed) != null &&
            prevWord != null && prevWord.lowercase() in PLACE_PREFIXES && prevWord == prevWord.lowercase() && before.endsWith("$prevWord ")
        ic.beginBatchEdit()
        if (fixPrev) {
            ic.deleteSurroundingText(typed.length + prevWord!!.length + 1, 0)
            ic.commitText(prevWord.replaceFirstChar { it.uppercaseChar() } + " " + replacement + separator, 1)
        } else {
            ic.deleteSurroundingText(typed.length, 0)
            ic.commitText(replacement + separator, 1)
        }
        ic.endBatchEdit()
        val contextFixed = applyContextFix()
        if (!contextFixed) {
            dictionaryEngine.undoManager.recordReplacement(typed, replacement, separator)
        }
        if (!isIncognito() && !isPasswordField) {
            dictionaryEngine.onWordCommitted(replacement, previousWords = previousWords)
        }
        learnFromEdit(replacement)
        manualEditNoAutocorrect = false
        wordBuffer.clear()
        currentWordTouches.clear()
        clearCoreTouches()
        updateNextWordPredictions()
        refreshAutoCapitalization()
        return true
    }

    private fun commitCandidate(candidate: String) {
        val ic = currentInputConnection ?: return
        if (composeSelect(candidate)) return
        // An emoji picked from the prediction bar counts as used too.
        if (candidate.isNotEmpty() && candidate.codePoints().allMatch { Character.getType(it) == Character.OTHER_SYMBOL.toInt() || it == 0xFE0F || it == 0x200D || Character.getType(it) == Character.NON_SPACING_MARK.toInt() || it in 0x1F3FB..0x1F3FF })
            if (!isIncognito()) preferences.recordEmojiUse(candidate)
        cursorWordFix?.let { (before, after) ->
            // Replace the word the cursor is in.
            cursorWordFix = null
            ic.beginBatchEdit()
            ic.deleteSurroundingText(before, after)
            ic.commitText(candidate, 1)
            ic.endBatchEdit()
            if (!isIncognito() && !isPasswordField) dictionaryEngine.onWordCommitted(candidate)
            resetDoubleSpaceState()
            updateNextWordPredictions()
            return
        }
        val glided = lastGlideWord
        lastGlideWord = null
        if (glided != null && wordBuffer.isEmpty() &&
            ic.getTextBeforeCursor(glided.length, 0)?.toString() == glided
        ) {
            // Swap the swiped word for the alternative the user picked.
            if (candidate == glided.trim()) { updateNextWordPredictions(); return }
            ic.deleteSurroundingText(glided.length, 0)
            ic.commitText("$candidate ", 1)
            resetDoubleSpaceState()
            autoSpacePending = candidate.lastOrNull()?.let { isDoubleSpacePeriodAnchor(it) } == true
            updateNextWordPredictions()
            return
        }
        // Tapping exactly what you typed (the quoted word in the bar) means "it's a word".
        if (wordBuffer.isNotEmpty() && candidate == wordBuffer.toString()) dictionaryEngine.learnWordNow(candidate)
        // Picking a fix for a non-word: remember it, so that typo is fixed by itself next time.
        else if (wordBuffer.isNotEmpty() && !dictionaryEngine.isKnownWord(wordBuffer.toString()) && candidate.all { it.isLetter() || it == '\'' })
            dictionaryEngine.learnFix(wordBuffer.toString(), candidate)
        learnFromEdit(candidate)
        val beforeCommit = try { ic.getTextBeforeCursor(64, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
        val suppressSpace = fieldKind == KeyboardLayoutFactory.FIELD_URL &&
            InputFieldPolicy.shouldSuppressTrailingSpaceInUrl(beforeCommit, wordBuffer.length)
        if (wordBuffer.isNotEmpty()) {
            ic.deleteSurroundingText(wordBuffer.length, 0)
        }
        ic.commitText(if (suppressSpace) candidate else "$candidate ", 1)
        resetDoubleSpaceState()
        autoSpacePending = !suppressSpace && candidate.lastOrNull()?.let { isDoubleSpacePeriodAnchor(it) } == true
        if (currentLanguage == LanguageLayout.VIETNAMESE || currentLanguage == LanguageLayout.KOREAN) {
            recordViKoCommittedWord(candidate)
        } else {
            val textBefore = ic.getTextBeforeCursor(100, 0)?.toString() ?: ""
            val previousWords = extractPreviousWords(textBefore)
            if (!isIncognito() && !isPasswordField) {
                dictionaryEngine.onWordCommitted(candidate, previousWords = previousWords.dropLast(1))
            }
        }
        wordBuffer.clear()
        currentWordTouches.clear()
        manualEditNoAutocorrect = false
        updateNextWordPredictions()
    }

    private fun updateSuggestions() {
        if (currentMode == KeyboardMode.NUMPAD || KeyboardLayoutFactory.isNumericFieldKind(fieldKind)) {
            suggestionGeneration.incrementAndGet()
            suggestionStripView?.clearSuggestions()
            return
        }
        if (!preferences.predictiveTextEnabled || wordBuffer.isEmpty()) {
            updateNextWordPredictions()
            return
        }
        val ic = currentInputConnection ?: return
        val rawInput = wordBuffer.toString()
        val autocorrectOn = isAutocorrectAllowedForCurrentField() && !manualEditNoAutocorrect &&
            !dictionaryEngine.undoManager.isIgnored(rawInput) &&
            !dictionaryEngine.undoManager.isSuppressedOnce(rawInput)
        val touchPoints = currentWordTouches.takeIf { it.size == rawInput.length }?.toList()
        val keyMatrix = wordKeyMatrix()
        val gen = suggestionGeneration.incrementAndGet()

        val compute: () -> com.jboard.keyboard.dictionary.AutocorrectResult = {
            val textBefore = try { ic.getTextBeforeCursor(100, 0)?.toString() ?: "" } catch (_: Throwable) { "" }
            val urlField = fieldKind == KeyboardLayoutFactory.FIELD_URL
            val tlds = if (urlField) {
                InputFieldPolicy.urlTldCandidates(textBefore, currentLanguage == LanguageLayout.VIETNAMESE)
            } else {
                emptyList()
            }
            if (tlds.isNotEmpty()) {
                com.jboard.keyboard.dictionary.AutocorrectResult(
                    centerCandidate = tlds[0],
                    leftCandidate = tlds.getOrElse(1) { "" },
                    rightCandidate = tlds.getOrElse(2) { "" },
                    isExactMatch = true,
                    rawTypedWord = rawInput,
                    isAutocorrectCandidate = false
                )
            } else {
                val inActiveUrl = urlField && InputFieldPolicy.isInActiveUrlToken(textBefore)
                val previousWords = extractPreviousWordsFor(textBefore, rawInput)
                val rawResult = dictionaryEngine.getSuggestions(
                    rawInput = rawInput,
                    previousWords = previousWords,
                    autocorrectEnabled = autocorrectOn && !inActiveUrl,
                    touchPoints = touchPoints,
                    keyMatrix = keyMatrix
                )
                val cleanedResult = if (inActiveUrl && rawResult.shortcutReplacement != null) {
                    rawResult.copy(shortcutReplacement = null)
                } else {
                    rawResult
                }
                val rep = cleanedResult.shortcutReplacement
                if (rep != null && rep.contains("\$|\$")) {
                    val clean = com.jboard.keyboard.dictionary.TextReplacementManager.splitCursorMarker(rep).first
                    cleanedResult.copy(centerCandidate = clean, shortcutReplacement = clean)
                } else {
                    cleanedResult
                }
            }
        }
        if (!asyncSuggestionsEnabled) {
            suggestionStripView?.setSuggestions(compute())
            return
        }
        try {
            suggestionExecutor.execute {
                if (gen != suggestionGeneration.get()) return@execute
                val result = compute()
                if (gen != suggestionGeneration.get()) return@execute
                mainHandler.post {
                    if (gen == suggestionGeneration.get()) {
                        suggestionStripView?.setSuggestions(result)
                    }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // Service shutting down
        }
    }

    private fun updateNextWordPredictions() {
        if (!preferences.predictiveTextEnabled || currentMode == KeyboardMode.NUMPAD ||
            KeyboardLayoutFactory.isNumericFieldKind(fieldKind)
        ) {
            suggestionGeneration.incrementAndGet()
            suggestionStripView?.clearSuggestions()
            return
        }
        val ic = currentInputConnection ?: return
        val lang = currentLanguage
        val langCode = coreLangCode()
        val handle = coreHandle
        val autoCapOn = preferences.autoCapitalizationEnabled
        val autocorrectOn = preferences.autocorrectEnabled
        val gen = suggestionGeneration.incrementAndGet()
        // Other keyboard types show their tools in an empty field instead of first words.
        val toolsWhenEmpty = model() != null

        val compute: () -> com.jboard.keyboard.dictionary.AutocorrectResult? = {
            val textBefore = try { ic.getTextBeforeCursor(100, 0)?.toString() ?: "" } catch (_: Throwable) { "" }
            val urlField = fieldKind == KeyboardLayoutFactory.FIELD_URL
            val tlds = if (urlField) {
                InputFieldPolicy.urlTldCandidates(textBefore, lang == LanguageLayout.VIETNAMESE)
            } else {
                emptyList()
            }
            if (tlds.isNotEmpty()) {
                com.jboard.keyboard.dictionary.AutocorrectResult(
                    centerCandidate = tlds[0],
                    leftCandidate = tlds.getOrElse(1) { "" },
                    rightCandidate = tlds.getOrElse(2) { "" },
                    isExactMatch = true,
                    rawTypedWord = "",
                    isAutocorrectCandidate = false
                )
            } else if (toolsWhenEmpty && textBefore.isBlank()) {
                null
            } else if (urlField && textBefore.isNotEmpty() && !textBefore.last().isWhitespace() &&
                InputFieldPolicy.isInActiveUrlToken(textBefore)
            ) {
                null
            } else if (textBefore.isNotEmpty() && textBefore.last().isLetterOrDigit()) {
                null
            } else {
                val previousWords = extractPreviousWordsFor(textBefore, "")
                if (lang == LanguageLayout.VIETNAMESE || lang == LanguageLayout.KOREAN) {
                    val prev1 = previousWords.lastOrNull() ?: ""
                    val prev2 = if (previousWords.size >= 2) previousWords[previousWords.size - 2] else ""
                    val rawNextWords = if (handle != 0L) {
                        JboardCore.predictNext(handle, langCode, prev2, prev1, 3)
                    } else {
                        emptyList()
                    }
                    val atSentenceStart = lang == LanguageLayout.VIETNAMESE &&
                        autoCapOn && autoCapEligibleField &&
                        isAtSentenceStart(textBefore)
                    val viLocale = java.util.Locale("vi", "VN")
                    val nextWords = if (atSentenceStart) {
                        rawNextWords.map { w -> w.replaceFirstChar { it.titlecase(viLocale) } }
                    } else {
                        rawNextWords
                    }
                    val activeLang = when (lang) {
                        LanguageLayout.VIETNAMESE -> "vi"
                        LanguageLayout.KOREAN -> "ko"
                        else -> "en"
                    }
                    val emoji = if (prev1.isNotEmpty()) {
                        com.jboard.keyboard.dictionary.PredictiveEmojiEngine
                            .getSuggestedEmojisForPhrase(prev2.takeIf { it.isNotEmpty() }, prev1, activeLang)
                            ?.firstOrNull()
                    } else null
                    if (nextWords.isEmpty() && emoji == null) {
                        null
                    } else {
                        com.jboard.keyboard.dictionary.AutocorrectResult(
                            centerCandidate = nextWords.getOrElse(0) { "" },
                            leftCandidate = nextWords.getOrElse(1) { "" },
                            rightCandidate = emoji ?: nextWords.getOrElse(2) { "" },
                            isExactMatch = true,
                            rawTypedWord = "",
                            isAutocorrectCandidate = false,
                            suggestedEmoji = emoji
                        )
                    }
                } else {
                    dictionaryEngine.getSuggestions(
                        rawInput = "",
                        previousWords = previousWords,
                        autocorrectEnabled = autocorrectOn
                    )
                }
            }
        }
        if (!asyncSuggestionsEnabled) {
            val res = compute()
            if (res == null) suggestionStripView?.clearSuggestions() else suggestionStripView?.setSuggestions(res)
            return
        }
        try {
            suggestionExecutor.execute {
                if (gen != suggestionGeneration.get()) return@execute
                val res = compute()
                if (gen != suggestionGeneration.get()) return@execute
                mainHandler.post {
                    if (gen == suggestionGeneration.get()) {
                        if (res == null) suggestionStripView?.clearSuggestions() else suggestionStripView?.setSuggestions(res)
                    }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // Service shutting down
        }
    }

    /**
     * Context words for prediction: the words of the current sentence before the cursor,
     * without the word being typed (that one is what we are predicting). Works for
     * accented letters (é, ñ, ü …) too.
     */
    private fun extractPreviousWords(text: String): List<String> =
        extractPreviousWordsFor(text, wordBuffer.toString())

    private fun extractPreviousWordsFor(text: String, typing: String): List<String> {
        var t = text
        if (typing.isNotEmpty() && t.endsWith(typing)) t = t.dropLast(typing.length)
        val sentenceStart = t.indexOfLast { it == '.' || it == '!' || it == '?' || it == '\n' }
        if (sentenceStart >= 0) t = t.substring(sentenceStart + 1)
        return t.split(WORD_SPLIT).filter { it.isNotBlank() }.takeLast(4)
    }

    companion object {
        /** Punctuation that takes the place of a space typed just before it ("word ." → "word."). */
        const val SPACE_HUGGING_PUNCT = ".,!?"

        /** Largest piece of a paste sent in one commitText (16k chars ≈ 32 KB in a binder parcel). */
        const val PASTE_CHUNK_CHARS = 16_000

        /** Gesture navigation (swipe bar) rather than the three navigation buttons. */
        @JvmStatic var gestureNavigationForTest: Boolean? = null

        fun usesGestureNavigation(context: Context): Boolean {
            gestureNavigationForTest?.let { return it }
            return try {
                android.provider.Settings.Secure.getInt(context.contentResolver, "navigation_mode", -1) == 2 ||
                    // Xiaomi / HyperOS full-screen gestures
                    android.provider.Settings.Global.getInt(context.contentResolver, "force_fsg_nav_bar", 0) == 1
            } catch (_: Exception) { false }
        }

        /** The keyboard while it runs (Settings shows its blur status). */
        @Volatile var running: java.lang.ref.WeakReference<JboardInputMethodService>? = null
            private set

        private val CASELESS_OR_SHIFT_LAYER_LANGUAGES = setOf(
            LanguageLayout.KOREAN,
            LanguageLayout.HINDI,
            LanguageLayout.THAI,
            LanguageLayout.ARABIC,
            LanguageLayout.CHINESE_PINYIN,
            LanguageLayout.JAPANESE
        )
        private val JA_PARTICLES = setOf("は", "を", "が", "に", "で", "と", "も", "の", "へ", "や", "か", "ね", "よ", "から", "まで", "より", "けど", "です", "ます")
        private val PLACE_PREFIXES = setOf("new", "san", "los", "las", "el", "hong", "saint", "st", "north", "south", "east", "west",
            "united", "sri", "costa", "puerto", "rio", "buenos", "abu", "kuala", "cape", "great", "santa", "le", "la", "de")
        private val EN_CONTRACTIONS = mapOf(
            "dont" to "don't", "cant" to "can't", "wont" to "won't", "im" to "I'm", "ive" to "I've",
            "youre" to "you're", "theyre" to "they're", "isnt" to "isn't", "arent" to "aren't",
            "didnt" to "didn't", "doesnt" to "doesn't", "wasnt" to "wasn't", "werent" to "weren't",
            "couldnt" to "couldn't", "shouldnt" to "shouldn't", "wouldnt" to "wouldn't", "havent" to "haven't",
            "hasnt" to "hasn't", "hadnt" to "hadn't", "thats" to "that's", "whats" to "what's",
            "theres" to "there's", "heres" to "here's", "youve" to "you've", "youll" to "you'll",
            "theyve" to "they've", "weve" to "we've", "shes" to "she's", "hes" to "he's", "itll" to "it'll",
            "lets" to "let's", "ain't" to "ain't", "aint" to "ain't", "yall" to "y'all", "id" to "I'd", "iam" to "I am"
        )

        /** The window may exceed the keyboard by the navigation bar, not by a screenful. */
        /** Lowest panel opacity with blur on (in case the phone doesn't really blur). */
        const val MIN_BLUR_ALPHA = 0x9E

        /** Panel opacity without blur (see [frostedAlpha]). */
        fun frostedAlpha(transparency: Float): Int {
            // Never so clear that sharp text behind reads through (that looks broken, not
            // like glass): 0% → opaque, default 45% → ~87%, 100% → ~58%.
            val t = transparency.coerceIn(0f, 1f)
            return (255 * (1f - 0.42f * t * kotlin.math.sqrt(t))).toInt().coerceIn(0x94, 0xFF)
        }

        fun blurFitsWindow(windowHeight: Int, keyboardHeight: Int, density: Float): Boolean =
            windowHeight - keyboardHeight <= (72 * density).toInt()
        private val WORD_SPLIT = Regex("[^\\p{L}\\p{M}'0-9]+")
    }

    // ---------------------------------------------------------------- helpers

    /** Text of the sentence being typed (for inline translation). */
    // ---------------------------------------------------------------- Vietnamese / Korean / Japanese / Chinese input

    private val hangul = com.jboard.keyboard.ime.HangulComposer()
    private val cheonjiin = com.jboard.keyboard.ime.CheonjiinEngine()

    private fun isCheonjiinActive(): Boolean =
        currentLanguage == LanguageLayout.KOREAN &&
            ::preferences.isInitialized &&
            preferences.koLayoutStyle == KeyboardPreferences.KO_LAYOUT_CHEONJIIN
    /** Vietnamese Telex live composing and raw ASCII buffer (backed by JboardCore). */
    private var viComposing: String = ""
    private var viRaw: String = ""
    /** Korean 2-beolsik active syllable + full multi-syllable word buffer (for Text Replacement & suggestions). */
    private var koComposing: String = ""
    private val koCommittedPrefix = StringBuilder()
    private val koWordBuffer = StringBuilder()
    private var lastKoConsonantChar: Char = '\u0000'
    private var lastKoConsonantTime: Long = 0L
    private val koDoubleTapMap = mapOf(
        'ㅂ' to 'ㅃ',
        'ㅈ' to 'ㅉ',
        'ㄷ' to 'ㄸ',
        'ㄱ' to 'ㄲ',
        'ㅅ' to 'ㅆ'
    )
    /** Japanese: romaji (and leftover kana) being typed; Chinese: pinyin letters. */
    private val reading = StringBuilder()
    private var cjkCandidates: List<com.jboard.keyboard.ime.CjkConverter.Candidate> = emptyList()
    @Volatile private var jaDict: com.jboard.keyboard.ime.CjkConverter? = null
    @Volatile private var zhDict: com.jboard.keyboard.ime.CjkConverter? = null

    private fun composerLanguage() = currentLanguage == LanguageLayout.VIETNAMESE ||
        currentLanguage == LanguageLayout.KOREAN ||
        currentLanguage == LanguageLayout.JAPANESE ||
        currentLanguage == LanguageLayout.CHINESE_PINYIN

    fun isComposing() = viComposing.isNotEmpty() || koComposing.isNotEmpty() || !hangul.isEmpty || !cheonjiin.isEmpty || reading.isNotEmpty()

    /**
     * Backspacing into a committed Korean word: put its last syllable back into the Hangul
     * composer as the keys that make it (굴 = ㄱㅜㄹ, 값 = ㄱㅏㅂㅅ, 와 = ㅇㅗㅏ) so Backspace removes
     * one jamo at a time and new keys combine with it. [word] ends right before the cursor.
     * Returns false (nothing changed) when the word doesn't end in a Hangul syllable.
     */
    private fun reopenKoreanLastSyllable(ic: android.view.inputmethod.InputConnection, word: String): Boolean {
        if (isCheonjiinActive() || word.isEmpty()) return false
        val keys = com.jboard.keyboard.ime.HangulKeys.keysOf(word.last()) ?: return false
        val prefix = word.dropLast(1)
        resetKoState()
        ic.beginBatchEdit()
        ic.deleteSurroundingText(1, 0)
        var composing = ""
        if (JboardCore.isNativeLoaded && coreHandle != 0L) {
            for (k in keys) composing = JboardCore.koPush(coreHandle, k).composing
        } else {
            for (k in keys) hangul.input(k)
            composing = hangul.composing
        }
        koComposing = composing
        ic.setComposingText(koComposing, 1)
        ic.endBatchEdit()
        lastKoReopenAt = android.os.SystemClock.uptimeMillis()
        koCommittedPrefix.append(prefix)
        koWordBuffer.append(prefix).append(koComposing)
        return true
    }

    private fun resetKoState() {
        koComposing = ""
        koCommittedPrefix.setLength(0)
        koWordBuffer.setLength(0)
        lastKoConsonantChar = '\u0000'
        lastKoConsonantTime = 0L
        hangul.flush()
        cheonjiin.reset()
        if (coreHandle != 0L) JboardCore.koReset(coreHandle)
    }

    /**
     * Shortcut keys win over Telex while composing: when the word being typed is one of the user's
     * Text Replacement keys but Telex shows it differently (bamboo-core reverts the invalid
     * syllable "đc" to its raw keys "ddc"), show the key as the user saved it ("đc", "ĐC"), so the
     * field never flashes "ddc" before Space expands it to "được".
     */
    private fun viShownWithShortcutPriority(raw: String, composed: String): String {
        if (raw.isEmpty() || composed.isEmpty() || shortcutFieldBlocked || shortcutEmailField) return composed
        val entry = dictionaryEngine.textReplacementManager.findReplacementEntry(
            rawInput = raw,
            composedInput = composed,
            triggerIsBoundary = true,
            activeLang = activeShortcutLang()
        ) ?: return composed
        val key = entry.shortcut.trim()
        if (key.isEmpty() || key.equals(composed.trim(), ignoreCase = true) || key.contains(' ')) return composed
        return com.jboard.keyboard.dictionary.TextReplacementManager.applyShortcutCase(
            phrase = key.lowercase(currentShortcutLocale()),
            raw = raw,
            composed = composed,
            locale = currentShortcutLocale()
        )
    }

    private fun activeShortcutLang(): String = when (currentLanguage) {
        LanguageLayout.VIETNAMESE -> "vi"
        LanguageLayout.KOREAN -> "ko"
        LanguageLayout.QWERTY -> "en"
        else -> com.jboard.keyboard.dictionary.TextReplacementManager.LANG_ALL
    }

    private fun currentShortcutLocale(): java.util.Locale =
        java.util.Locale.forLanguageTag(currentLanguage.localeCode.replace('_', '-'))

    private fun isCurrentTokenOnStandaloneLeftBoundary(
        ic: android.view.inputmethod.InputConnection?,
        displayedToken: String
    ): Boolean {
        if (ic == null || displayedToken.isEmpty()) return true
        val before = try {
            ic.getTextBeforeCursor(displayedToken.length + 16, 0)?.toString().orEmpty()
        } catch (_: Exception) {
            return true
        }
        val after = try {
            ic.getTextAfterCursor(2, 0)?.toString().orEmpty()
        } catch (_: Exception) {
            ""
        }
        return com.jboard.keyboard.dictionary.TextReplacementManager.hasBilateralWordBoundary(
            textBeforeCursor = before,
            textAfterCursor = after,
            token = displayedToken
        )
    }

    /**
     * Commits an expanded shortcut [phrase] + [separator], honouring Espanso-style `$|$`
     * cursor placement if present (finishing the batch edit BEFORE querying `getExtractedText`,
     * never teleporting via truncated `getTextBeforeCursor` lengths, preserving non-space
     * punctuation separators after `afterMarker`, and falling back to `KEYCODE_DPAD_LEFT`
     * events capped at 64 when `getExtractedText` is unavailable).
     */
    private fun commitShortcutWithCursor(
        ic: android.view.inputmethod.InputConnection,
        phrase: String,
        separator: String,
        beforeCommit: (() -> Unit)? = null
    ): ShortcutCommitResult {
        val (cleanPhrase, charsAfterCursor) =
            com.jboard.keyboard.dictionary.TextReplacementManager.splitCursorMarker(phrase)
        val hasMarker = charsAfterCursor != null
        val trailingSep = if (!hasMarker || separator.isNotBlank()) separator else ""
        val totalText = cleanPhrase + trailingSep

        ic.beginBatchEdit()
        beforeCommit?.invoke()
        ic.commitText(totalText, 1)
        ic.endBatchEdit()

        if (hasMarker) {
            val totalCharsAfter = charsAfterCursor!! + trailingSep.length
            if (totalCharsAfter > 0) {
                val extracted = try {
                    ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)
                } catch (_: Exception) { null }
                if (extracted != null && extracted.selectionEnd >= totalCharsAfter) {
                    val absEnd = extracted.startOffset + extracted.selectionEnd
                    val targetPos = (absEnd - totalCharsAfter).coerceAtLeast(0)
                    ic.setSelection(targetPos, targetPos)
                } else {
                    val steps = totalCharsAfter.coerceAtMost(64)
                    repeat(steps) {
                        val now = android.os.SystemClock.uptimeMillis()
                        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, 0))
                        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT, 0))
                    }
                }
            }
            val splitIdx = (cleanPhrase.length - charsAfterCursor!!).coerceIn(0, cleanPhrase.length)
            return ShortcutCommitResult(
                cleanPhrase = cleanPhrase,
                beforeCursor = cleanPhrase.substring(0, splitIdx),
                afterCursor = cleanPhrase.substring(splitIdx) + trailingSep,
                hasCursorMarker = true
            )
        }
        return ShortcutCommitResult(
            cleanPhrase = cleanPhrase,
            beforeCursor = totalText,
            afterCursor = "",
            hasCursorMarker = false
        )
    }

    private data class MultiWordMatch(
        val originalTyped: String,
        val deleteLen: Int,
        val casedPhrase: String
    )

    private fun matchMultiWordReplacement(
        ic: android.view.inputmethod.InputConnection,
        triggerIsBoundary: Boolean,
        activeComposing: String = "",
        activeRaw: String = ""
    ): MultiWordMatch? {
        if (shortcutFieldBlocked || shortcutEmailField) return null
        val trm = dictionaryEngine.textReplacementManager
        val maxKeyLen = trm.maxMultiWordKeyLength()
        if (maxKeyLen <= 0) return null
        val beforeFull = try {
            ic.getTextBeforeCursor(maxKeyLen + 2, 0)?.toString().orEmpty()
        } catch (_: Exception) { "" }
        if (beforeFull.isEmpty()) return null
        if (fieldKind == KeyboardLayoutFactory.FIELD_URL && InputFieldPolicy.isInActiveUrlToken(beforeFull)) return null
        val afterFull = try {
            ic.getTextAfterCursor(2, 0)?.toString().orEmpty()
        } catch (_: Exception) { "" }
        val lang = activeShortcutLang()
        val suppressed = suppressedShortcutOnce

        fun checkCandidate(textBefore: String, rawTailLen: Int, fieldTailLen: Int): MultiWordMatch? {
            val match = trm.findMultiWordReplacement(
                textBeforeCursor = textBefore,
                textAfterCursor = afterFull,
                triggerIsBoundary = triggerIsBoundary,
                activeLang = lang
            ) ?: return null
            val (matchLen, rawPhrase) = match
            val orig = textBefore.takeLast(matchLen)
            if (suppressed != null && orig.trim().equals(suppressed, ignoreCase = true)) {
                return null
            }
            val fieldDeleteLen = if (rawTailLen > 0 && rawTailLen != fieldTailLen && matchLen >= rawTailLen) {
                matchLen - rawTailLen + fieldTailLen
            } else {
                matchLen
            }
            val cased = com.jboard.keyboard.dictionary.TextReplacementManager.applyShortcutCase(
                phrase = rawPhrase,
                raw = orig,
                composed = orig,
                locale = currentShortcutLocale()
            )
            return MultiWordMatch(
                originalTyped = orig,
                deleteLen = fieldDeleteLen,
                casedPhrase = cased
            )
        }

        checkCandidate(beforeFull, 0, 0)?.let { return it }
        if (activeRaw.isNotEmpty() && activeComposing.isNotEmpty() &&
            activeRaw != activeComposing && beforeFull.endsWith(activeComposing)
        ) {
            val beforeRaw = beforeFull.dropLast(activeComposing.length) + activeRaw
            checkCandidate(beforeRaw, activeRaw.length, activeComposing.length)?.let { return it }
        }
        return null
    }

    private fun matchTextReplacement(raw: String, composed: String, triggerIsBoundary: Boolean): String? {
        if (raw.isEmpty() && composed.isEmpty()) return null
        if (shortcutFieldBlocked) return null
        val displayed = composed.ifEmpty { raw }
        if (shortcutEmailField && displayed.all { it.isLetterOrDigit() }) {
            // In email fields, block plain alphanumeric shorthand (e.g. k, h, omw) while
            // still allowing intentional symbol triggers (e.g. @@ -> myemail@gmail.com).
            return null
        }
        if (!isCurrentTokenOnStandaloneLeftBoundary(currentInputConnection, displayed)) {
            return null
        }
        if (fieldKind == KeyboardLayoutFactory.FIELD_URL) {
            val before = try { currentInputConnection?.getTextBeforeCursor(64, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
            if (InputFieldPolicy.isInActiveUrlToken(before) ||
                InputFieldPolicy.isUrlSyntaxToken(displayed) ||
                InputFieldPolicy.isUrlSyntaxToken(raw)
            ) {
                return null
            }
            if (!triggerIsBoundary) {
                val beforeToken = if (displayed.isNotEmpty() && before.endsWith(displayed)) {
                    before.dropLast(displayed.length)
                } else {
                    before
                }
                if (!beforeToken.any { it.isWhitespace() }) return null
            }
        }
        val suppressed = suppressedShortcutOnce
        if (suppressed != null) {
            val rawTrim = raw.trim()
            val compTrim = composed.trim()
            val exactMatch = rawTrim.equals(suppressed, ignoreCase = true) ||
                compTrim.equals(suppressed, ignoreCase = true)
            val tailOfSuppressedMultiWord = suppressed.contains(' ') && (
                suppressed.endsWith(" ${rawTrim.lowercase()}") ||
                    suppressed.endsWith(" ${compTrim.lowercase()}")
                )
            if (exactMatch || tailOfSuppressedMultiWord) return null
        }
        val lang = activeShortcutLang()
        val phrase = if (JboardCore.isNativeLoaded && coreHandle != 0L) {
            JboardCore.matchShortcut(
                handle = coreHandle,
                raw = raw,
                composed = composed,
                triggerIsBoundary = triggerIsBoundary,
                activeLang = lang
            )
        } else {
            dictionaryEngine.textReplacementManager.findReplacement(
                rawInput = raw,
                composedInput = composed,
                triggerIsBoundary = triggerIsBoundary,
                activeLang = lang
            )
        } ?: return null
        return com.jboard.keyboard.dictionary.TextReplacementManager.applyShortcutCase(
            phrase = phrase,
            raw = raw,
            composed = composed,
            locale = currentShortcutLocale()
        )
    }

    private fun recordTextReplacementUndo(original: String, commitResult: ShortcutCommitResult) {
        suppressedShortcutOnce = null
        pendingShortcutUndo = PendingShortcutUndo(
            originalTyped = original,
            expandedBeforeCursor = commitResult.beforeCursor,
            expandedAfterCursor = commitResult.afterCursor,
            timestamp = System.currentTimeMillis()
        )
        dictionaryEngine.undoManager.recordReplacement(original, commitResult.cleanPhrase)
    }

    private fun tryUndoTextReplacement(ic: android.view.inputmethod.InputConnection): Boolean {
        val undo = pendingShortcutUndo ?: return false
        val now = System.currentTimeMillis()
        if (now - undo.timestamp > 5000L) {
            pendingShortcutUndo = null
            return false
        }
        val before = try {
            if (undo.expandedBeforeCursor.isEmpty()) "" else
                ic.getTextBeforeCursor(undo.expandedBeforeCursor.length + 16, 0)?.toString().orEmpty()
        } catch (_: Exception) { "" }
        val after = try {
            if (undo.expandedAfterCursor.isEmpty()) "" else
                ic.getTextAfterCursor(undo.expandedAfterCursor.length + 16, 0)?.toString().orEmpty()
        } catch (_: Exception) { "" }
        if (!before.endsWith(undo.expandedBeforeCursor) || !after.startsWith(undo.expandedAfterCursor)) return false
        pendingShortcutUndo = null
        val nowUptime = android.os.SystemClock.uptimeMillis()
        ic.beginBatchEdit()
        ic.deleteSurroundingText(undo.expandedBeforeCursor.length, undo.expandedAfterCursor.length)
        if (currentLanguage == LanguageLayout.VIETNAMESE && !undo.originalTyped.contains(' ')) {
            val orig = undo.originalTyped
            if (coreHandle != 0L) {
                val res = JboardCore.viRebuild(coreHandle, orig)
                viComposing = orig
                viRaw = res.raw.ifEmpty { orig }
            } else {
                viComposing = orig
                viRaw = orig
            }
            lastViReopenAt = nowUptime
            ic.setComposingText(orig, 1)
        } else {
            ic.commitText(undo.originalTyped, 1)
        }
        ic.endBatchEdit()
        manualEditNoAutocorrect = true
        lastAutocorrectUndoAt = nowUptime
        lastUndoRevertUptimeMs = nowUptime
        performSoftUndoFeedback()
        dictionaryEngine.undoManager.reset()
        suppressedShortcutOnce = undo.originalTyped.trim().lowercase()
        resetDoubleSpaceState()
        wordBuffer.clear()
        currentWordTouches.clear()
        clearCoreTouches()
        if (currentLanguage == LanguageLayout.KOREAN) {
            resetKoState()
            if (!undo.originalTyped.contains(' ')) {
                koCommittedPrefix.append(undo.originalTyped)
                koWordBuffer.append(undo.originalTyped)
            }
        } else if (currentLanguage != LanguageLayout.VIETNAMESE &&
            !isIncognito() && !isPasswordField &&
            !undo.originalTyped.contains(' ')
        ) {
            wordBuffer.append(undo.originalTyped)
        }
        if (preferences.predictiveTextEnabled) {
            val expandedPlain = undo.fullExpanded.trimEnd()
            suggestionStripView?.showSmoothUndoRevert(undo.originalTyped, expandedPlain)
        }
        return true
    }

    private fun lastTokenBeforeCursor(ic: android.view.inputmethod.InputConnection): String {
        val before = try { ic.getTextBeforeCursor(64, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
        return before.takeLastWhile { !it.isWhitespace() }
    }

    private fun tryExpandEnglishShortcut(
        ic: android.view.inputmethod.InputConnection,
        separator: String
    ): ShortcutExpandOutcome {
        if (shortcutFieldBlocked) return ShortcutExpandOutcome.NONE
        matchMultiWordReplacement(ic = ic, triggerIsBoundary = true)?.let { mw ->
            val commitRes = commitShortcutWithCursor(ic, mw.casedPhrase, separator) {
                ic.deleteSurroundingText(mw.deleteLen, 0)
            }
            recordTextReplacementUndo(original = mw.originalTyped, commitResult = commitRes)
            manualEditNoAutocorrect = false
            wordBuffer.clear()
            currentWordTouches.clear()
            clearCoreTouches()
            updateNextWordPredictions()
            refreshAutoCapitalization()
            return if (commitRes.hasCursorMarker) {
                ShortcutExpandOutcome.EXPANDED_WITH_CURSOR
            } else {
                ShortcutExpandOutcome.EXPANDED
            }
        }
        val word = wordBuffer.toString()
        val token = lastTokenBeforeCursor(ic)
        val candidates = listOf(token, word).filter { it.isNotEmpty() }.distinct()
        for (cand in candidates) {
            val phrase = matchTextReplacement(raw = cand, composed = cand, triggerIsBoundary = true) ?: continue
            val before = try { ic.getTextBeforeCursor(cand.length + 4, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
            if (!before.endsWith(cand)) continue
            val commitRes = commitShortcutWithCursor(ic, phrase, separator) {
                ic.deleteSurroundingText(cand.length, 0)
            }
            recordTextReplacementUndo(original = cand, commitResult = commitRes)
            manualEditNoAutocorrect = false
            wordBuffer.clear()
            currentWordTouches.clear()
            clearCoreTouches()
            updateNextWordPredictions()
            refreshAutoCapitalization()
            return if (commitRes.hasCursorMarker) {
                ShortcutExpandOutcome.EXPANDED_WITH_CURSOR
            } else {
                ShortcutExpandOutcome.EXPANDED
            }
        }
        return ShortcutExpandOutcome.NONE
    }

    private fun tryInstantExpandEnglish(ic: android.view.inputmethod.InputConnection): Boolean {
        if (isIncognito() || isPasswordField || shortcutFieldBlocked) return false
        matchMultiWordReplacement(ic = ic, triggerIsBoundary = false)?.let { mw ->
            val commitRes = commitShortcutWithCursor(ic, mw.casedPhrase, "") {
                ic.deleteSurroundingText(mw.deleteLen, 0)
            }
            recordTextReplacementUndo(original = mw.originalTyped, commitResult = commitRes)
            manualEditNoAutocorrect = false
            wordBuffer.clear()
            currentWordTouches.clear()
            clearCoreTouches()
            updateNextWordPredictions()
            refreshAutoCapitalization()
            return true
        }
        val token = lastTokenBeforeCursor(ic)
        val word = wordBuffer.toString()
        val candidates = listOf(token, word).filter { it.isNotEmpty() }.distinct()
        for (cand in candidates) {
            val phrase = matchTextReplacement(raw = cand, composed = cand, triggerIsBoundary = false) ?: continue
            val before = try { ic.getTextBeforeCursor(cand.length + 4, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
            if (!before.endsWith(cand)) continue
            val commitRes = commitShortcutWithCursor(ic, phrase, "") {
                ic.deleteSurroundingText(cand.length, 0)
            }
            recordTextReplacementUndo(original = cand, commitResult = commitRes)
            manualEditNoAutocorrect = false
            wordBuffer.clear()
            currentWordTouches.clear()
            clearCoreTouches()
            updateNextWordPredictions()
            refreshAutoCapitalization()
            return true
        }
        return false
    }

    private fun isLatinOrVietnameseLetter(c: Char): Boolean {
        if (!c.isLetter()) return false
        val code = c.code
        // Basic Latin, Latin-1 Supplement, Latin Extended-A/B, Latin Extended Additional (Vietnamese 1E00..1EFF)
        return code in 0x0041..0x024F || code in 0x1E00..0x1EFF
    }

    private fun shouldSkipVniDigitReopen(word: String): Boolean {
        if (word.isEmpty()) return true
        // Skip ALL-CAPS abbreviations/codes (e.g. CO2, A4, O2, H2O)
        if (word.all { it.isUpperCase() }) return true
        // Skip mixedCase tokens (e.g. iPhone15, macOS15) where an uppercase appears after index 0
        if (word.length >= 2 && word.drop(1).any { it.isUpperCase() }) return true
        return false
    }

    private fun reopenVietnameseWord(
        ic: android.view.inputmethod.InputConnection,
        forVniDigit: Boolean = false
    ): Boolean {
        if (coreHandle == 0L) return false
        val selected = try { ic.getSelectedText(0) } catch (_: Exception) { null }
        if (!selected.isNullOrEmpty()) return false
        val before = try { ic.getTextBeforeCursor(32, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
        val after = try { ic.getTextAfterCursor(2, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
        val word = before.takeLastWhile { isLatinOrVietnameseLetter(it) }
        if (word.isNotEmpty() && word.length <= 24 && (after.isEmpty() || !isLatinOrVietnameseLetter(after[0]))) {
            if (forVniDigit && shouldSkipVniDigitReopen(word)) return false
            reopenVietnameseWord(ic, word)
        }
        return viComposing.isNotEmpty()
    }

    private fun reopenVietnameseWord(ic: android.view.inputmethod.InputConnection, word: String) {
        if (coreHandle == 0L || word.isEmpty() || !word.all { isLatinOrVietnameseLetter(it) }) return
        val res = JboardCore.viRebuild(coreHandle, word)
        viComposing = res.composed.ifEmpty { word }
        viRaw = res.raw.ifEmpty { word }
        lastViReopenAt = android.os.SystemClock.uptimeMillis()
        manualEditNoAutocorrect = true
        clearCoreTouches()
        ic.beginBatchEdit()
        ic.deleteSurroundingText(word.length, 0)
        ic.setComposingText(viComposing, 1)
        ic.endBatchEdit()
        updateVietnameseSuggestions()
    }

    private fun tryViKoSpatialAutocorrect(
        ic: android.view.inputmethod.InputConnection,
        langCode: Int,
        typed: String,
        raw: String
    ): String? {
        if (typed.isEmpty() || coreHandle == 0L) return null
        if (!isViKoSpatialAutocorrectAllowed()) return null
        if (fieldKind == KeyboardLayoutFactory.FIELD_URL) {
            if (InputFieldPolicy.isUrlSyntaxToken(typed) || InputFieldPolicy.isUrlSyntaxToken(raw)) return null
            val before = try { ic.getTextBeforeCursor(64, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
            if (InputFieldPolicy.isInActiveUrlToken(before)) return null
        }
        if (!isCurrentTokenOnStandaloneLeftBoundary(ic, typed)) return null
        if (manualEditNoAutocorrect) {
            dictionaryEngine.undoManager.consumeSuppressedOnce(typed)
            if (raw.isNotEmpty() && raw != typed) dictionaryEngine.undoManager.consumeSuppressedOnce(raw)
            return null
        }
        if (dictionaryEngine.undoManager.isIgnored(typed) ||
            (raw.isNotEmpty() && dictionaryEngine.undoManager.isIgnored(raw))
        ) {
            return null
        }
        val suppressedTyped = dictionaryEngine.undoManager.consumeSuppressedOnce(typed)
        val suppressedRaw = if (raw.isNotEmpty() && raw != typed) {
            dictionaryEngine.undoManager.consumeSuppressedOnce(raw)
        } else {
            false
        }
        if (suppressedTyped || suppressedRaw) return null
        val (prev2, prev1) = previousTwoWordsBeforeComposing(ic, typed)
        val (tx, ty) = snapshotCoreTouchCoords()
        val fix = JboardCore.autocorrectWord(coreHandle, langCode, prev2, prev1, typed, raw.ifEmpty { typed }, tx, ty)
        return fix?.takeIf { it.isNotBlank() && it != typed }
    }

    private fun previousTwoWordsBeforeComposing(
        ic: android.view.inputmethod.InputConnection?,
        composing: String
    ): Pair<String, String> {
        if (ic == null) return "" to ""
        var textBefore = try { ic.getTextBeforeCursor(100, 0)?.toString() ?: "" } catch (_: Throwable) { "" }
        if (composing.isNotEmpty() && textBefore.endsWith(composing)) {
            textBefore = textBefore.dropLast(composing.length)
        }
        val prevWords = extractPreviousWordsFor(textBefore, "")
        val prev1 = prevWords.lastOrNull() ?: ""
        val prev2 = if (prevWords.size >= 2) prevWords[prevWords.size - 2] else ""
        return prev2 to prev1
    }

    private fun matchSuggestionCase(suggestion: String, typed: String, lang: LanguageLayout = currentLanguage): String {
        if (suggestion.isEmpty() || typed.isEmpty()) return suggestion
        val locale = if (lang == LanguageLayout.VIETNAMESE) java.util.Locale("vi", "VN") else java.util.Locale.ROOT
        return com.jboard.keyboard.dictionary.TextReplacementManager.applyShortcutCase(suggestion, typed, typed, locale)
    }

    private fun updateVietnameseSuggestions() {
        val raw = viRaw
        val composing = viComposing
        if (!preferences.predictiveTextEnabled || composing.isEmpty()) {
            suggestionGeneration.incrementAndGet()
            suggestionStripView?.clearSuggestions()
            return
        }
        val ic = currentInputConnection
        val handle = coreHandle
        val shortcut = matchTextReplacement(raw = raw, composed = composing, triggerIsBoundary = true)
            ?.let { com.jboard.keyboard.dictionary.TextReplacementManager.splitCursorMarker(it).first }
        val spatialAllowed = isViKoSpatialAutocorrectAllowed()
        val manualLocked = manualEditNoAutocorrect
        val suppressedOrIgnored = dictionaryEngine.undoManager.isIgnored(composing) ||
            dictionaryEngine.undoManager.isSuppressedOnce(composing) ||
            (raw.isNotEmpty() && (dictionaryEngine.undoManager.isIgnored(raw) || dictionaryEngine.undoManager.isSuppressedOnce(raw)))
        val (tx, ty) = snapshotCoreTouchCoords()
        val hasUserDb = ::userDictionaryDb.isInitialized
        val activeLang = when (currentLanguage) {
            LanguageLayout.VIETNAMESE -> "vi"
            LanguageLayout.KOREAN -> "ko"
            else -> "en"
        }
        val gen = suggestionGeneration.incrementAndGet()

        val compute: () -> com.jboard.keyboard.dictionary.AutocorrectResult = {
            val candidates = ArrayList<String>(4)
            if (!shortcut.isNullOrBlank()) {
                candidates.add(shortcut)
            }
            var spatialFix: String? = null
            val (prev2, prev1) = previousTwoWordsBeforeComposing(ic, composing)
            if (handle != 0L) {
                if (spatialAllowed) {
                    spatialFix = JboardCore.autocorrectWord(
                        handle,
                        JboardCore.LANG_VI,
                        prev2,
                        prev1,
                        composing,
                        raw.ifEmpty { composing },
                        tx,
                        ty
                    )?.takeIf { it.isNotBlank() && it != composing }
                    if (spatialFix != null && candidates.none { it.equals(spatialFix, ignoreCase = true) }) {
                        candidates.add(spatialFix)
                    }
                }
                for (s in JboardCore.suggestInContext(handle, JboardCore.LANG_VI, prev2, prev1, composing, 3)) {
                    val styled = matchSuggestionCase(s, composing, LanguageLayout.VIETNAMESE)
                    if (styled.isNotBlank() && candidates.none { it.equals(styled, ignoreCase = true) }) {
                        candidates.add(styled)
                    }
                }
            }
            if (hasUserDb && candidates.size < 3) {
                val lower = composing.lowercase()
                for ((w, _) in userDictionaryDb.getAllWordsForLanguage(LanguageLayout.VIETNAMESE.name)) {
                    if (w.lowercase().startsWith(lower) && candidates.none { it.equals(w, ignoreCase = true) }) {
                        candidates.add(w)
                        if (candidates.size >= 3) break
                    }
                }
            }
            val emoji = com.jboard.keyboard.dictionary.PredictiveEmojiEngine
                .getSuggestedEmojisForPhrase(prev1.takeIf { it.isNotEmpty() }, composing, activeLang)
                ?.firstOrNull()
            if (candidates.isEmpty()) {
                com.jboard.keyboard.dictionary.AutocorrectResult(
                    centerCandidate = composing,
                    leftCandidate = "",
                    rightCandidate = emoji ?: "",
                    isExactMatch = true,
                    rawTypedWord = composing,
                    isAutocorrectCandidate = false,
                    suggestedEmoji = emoji
                )
            } else {
                val willSpatialAutocorrect = shortcut == null &&
                    !spatialFix.isNullOrBlank() &&
                    !manualLocked &&
                    !suppressedOrIgnored
                com.jboard.keyboard.dictionary.AutocorrectResult(
                    centerCandidate = candidates.getOrElse(0) { "" },
                    leftCandidate = candidates.getOrElse(1) { "" },
                    rightCandidate = emoji ?: candidates.getOrElse(2) { "" },
                    isExactMatch = !willSpatialAutocorrect,
                    rawTypedWord = composing,
                    isAutocorrectCandidate = willSpatialAutocorrect,
                    suggestedEmoji = emoji,
                    shortcutReplacement = shortcut
                )
            }
        }
        if (!asyncSuggestionsEnabled) {
            suggestionStripView?.setSuggestions(compute())
            return
        }
        try {
            suggestionExecutor.execute {
                if (gen != suggestionGeneration.get()) return@execute
                val res = compute()
                if (gen != suggestionGeneration.get()) return@execute
                mainHandler.post {
                    if (gen == suggestionGeneration.get()) {
                        suggestionStripView?.setSuggestions(res)
                    }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // Service shutting down
        }
    }

    private fun updateKoreanSuggestions() {
        val word = koWordBuffer.toString()
        if (!preferences.predictiveTextEnabled || word.isEmpty()) {
            suggestionGeneration.incrementAndGet()
            suggestionStripView?.clearSuggestions()
            return
        }
        val ic = currentInputConnection
        val handle = coreHandle
        val shortcut = matchTextReplacement(raw = word, composed = word, triggerIsBoundary = true)
            ?.let { com.jboard.keyboard.dictionary.TextReplacementManager.splitCursorMarker(it).first }
        val spatialAllowed = isViKoSpatialAutocorrectAllowed() && !isCheonjiinActive()
        val manualLocked = manualEditNoAutocorrect
        val suppressedOrIgnored = dictionaryEngine.undoManager.isIgnored(word) ||
            dictionaryEngine.undoManager.isSuppressedOnce(word)
        val hanjaEnabled = preferences.koHanjaSuggestions
        val (tx, ty) = snapshotCoreTouchCoords()
        val activeLang = when (currentLanguage) {
            LanguageLayout.VIETNAMESE -> "vi"
            LanguageLayout.KOREAN -> "ko"
            else -> "en"
        }
        val gen = suggestionGeneration.incrementAndGet()

        val compute: () -> com.jboard.keyboard.dictionary.AutocorrectResult? = {
            val candidates = ArrayList<String>(5)
            if (!shortcut.isNullOrBlank()) {
                candidates.add(shortcut)
            }
            var spatialFix: String? = null
            val (prev2, prev1) = previousTwoWordsBeforeComposing(ic, word)
            if (handle != 0L) {
                if (spatialAllowed) {
                    spatialFix = JboardCore.autocorrectWord(
                        handle,
                        JboardCore.LANG_KO,
                        prev2,
                        prev1,
                        word,
                        word,
                        tx,
                        ty
                    )?.takeIf { it.isNotBlank() && it != word }
                    if (spatialFix != null && candidates.none { it.equals(spatialFix, ignoreCase = true) }) {
                        candidates.add(spatialFix)
                    }
                }
                val contextSuggestions = JboardCore.suggestInContext(handle, JboardCore.LANG_KO, prev2, prev1, word, 3)
                if (candidates.isEmpty()) {
                    contextSuggestions.firstOrNull()?.takeIf { it.isNotBlank() }?.let { candidates.add(it) }
                }
                if (hanjaEnabled) {
                    for (h in JboardCore.suggestHanja(handle, word, 2)) {
                        if (h.isNotBlank() && candidates.none { it.equals(h, ignoreCase = true) }) {
                            candidates.add(h)
                        }
                    }
                }
                for (s in contextSuggestions) {
                    if (s.isNotBlank() && candidates.none { it.equals(s, ignoreCase = true) }) {
                        candidates.add(s)
                    }
                }
            }
            val emoji = com.jboard.keyboard.dictionary.PredictiveEmojiEngine
                .getSuggestedEmojisForPhrase(prev1.takeIf { it.isNotEmpty() }, word, activeLang)
                ?.firstOrNull()
            if (candidates.isEmpty() && emoji == null) {
                null
            } else if (candidates.isEmpty()) {
                com.jboard.keyboard.dictionary.AutocorrectResult(
                    centerCandidate = word,
                    leftCandidate = "",
                    rightCandidate = emoji ?: "",
                    isExactMatch = true,
                    rawTypedWord = word,
                    isAutocorrectCandidate = false,
                    suggestedEmoji = emoji
                )
            } else {
                val willSpatialAutocorrect = shortcut == null &&
                    !spatialFix.isNullOrBlank() &&
                    !manualLocked &&
                    !suppressedOrIgnored
                com.jboard.keyboard.dictionary.AutocorrectResult(
                    centerCandidate = candidates.getOrElse(0) { "" },
                    leftCandidate = candidates.getOrElse(1) { "" },
                    rightCandidate = emoji ?: candidates.getOrElse(2) { "" },
                    isExactMatch = !willSpatialAutocorrect,
                    rawTypedWord = word,
                    isAutocorrectCandidate = willSpatialAutocorrect,
                    suggestedEmoji = emoji,
                    shortcutReplacement = shortcut
                )
            }
        }
        if (!asyncSuggestionsEnabled) {
            val res = compute()
            if (res == null) suggestionStripView?.clearSuggestions() else suggestionStripView?.setSuggestions(res)
            return
        }
        try {
            suggestionExecutor.execute {
                if (gen != suggestionGeneration.get()) return@execute
                val res = compute()
                if (gen != suggestionGeneration.get()) return@execute
                mainHandler.post {
                    if (gen == suggestionGeneration.get()) {
                        if (res == null) suggestionStripView?.clearSuggestions() else suggestionStripView?.setSuggestions(res)
                    }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // Service shutting down
        }
    }

    private fun cjkDict(): com.jboard.keyboard.ime.CjkConverter? {
        val ja = currentLanguage == LanguageLayout.JAPANESE
        (if (ja) jaDict else zhDict)?.let { return it }
        val path = if (ja) "dictionaries/ja_kana.txt" else "dictionaries/zh_pinyin.txt"
        return try {
            val input = com.jboard.keyboard.settings.Packs.open(this, path)
            if (input == null) {
                // Not downloaded yet (tiny APK): fetch it; candidates show once it's here.
                com.jboard.keyboard.settings.Packs.download(this, path)
                return null
            }
            input.use { com.jboard.keyboard.ime.CjkConverter.load(it) }.also { if (ja) jaDict = it else zhDict = it }
        } catch (_: Exception) { null }
    }

    /** What the user sees in the text field for the Japanese / Chinese reading. */
    private fun readingDisplay(): String =
        if (currentLanguage == LanguageLayout.JAPANESE) com.jboard.keyboard.ime.KanaConverter.toHiragana(reading.toString()) else reading.toString()

    private fun showComposition() {
        val ic = currentInputConnection ?: return
        if (currentLanguage == LanguageLayout.VIETNAMESE) { ic.setComposingText(viComposing, 1); updateVietnameseSuggestions(); return }
        if (currentLanguage == LanguageLayout.KOREAN) { ic.setComposingText(koComposing, 1); updateKoreanSuggestions(); return }
        ic.setComposingText(readingDisplay(), 1)
        // Candidates: dictionary words, then the kana / katakana themselves (Japanese).
        val key = if (currentLanguage == LanguageLayout.JAPANESE) com.jboard.keyboard.ime.KanaConverter.toHiragana(reading.toString(), finish = true)
            else reading.toString().lowercase()
        val words = ArrayList(cjkDict()?.candidates(key) ?: emptyList())
        if (currentLanguage == LanguageLayout.JAPANESE && key.isNotEmpty()) {
            val kana = com.jboard.keyboard.ime.CjkConverter.Candidate(key, key.length)
            // Particles and single kana stay kana first ("は", "を", "が" …).
            if (key.length == 1 || key in JA_PARTICLES) words.add(0, kana) else words += kana
            words += com.jboard.keyboard.ime.CjkConverter.Candidate(com.jboard.keyboard.ime.KanaConverter.toKatakana(key), key.length)
        }
        cjkCandidates = words.distinctBy { it.text }
        val c = cjkCandidates.map { it.text }
        suggestionStripView?.setSuggestions(com.jboard.keyboard.dictionary.AutocorrectResult(
            centerCandidate = c.getOrNull(0) ?: "", leftCandidate = c.getOrNull(1) ?: "", rightCandidate = c.getOrNull(2) ?: "",
            isExactMatch = true, rawTypedWord = ""))
    }

    /**
     * Returns true when the cursor sits inside an inline technical token (URL, email, handle,
     * file path, snake_case identifier, or digit-attached code) where Vietnamese Telex should pause.
     */
    private fun isNonTelexText(before: String): Boolean {
        if (before.isEmpty()) return false
        val token = before.takeLastWhile { !it.isWhitespace() }
        if (token.isEmpty()) return false
        if (token.last().isDigit()) return true
        return token.any { it in "@/\\_:.=&" || (fieldKind == KeyboardLayoutFactory.FIELD_URL && it == '?') }
    }

    private fun isNonTelexInlineToken(ic: android.view.inputmethod.InputConnection): Boolean {
        val before = try { ic.getTextBeforeCursor(48, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
        return isNonTelexText(before)
    }

    /** Tests: the conversion candidates on offer. */
    fun compositionCandidatesForTest(): List<String> = cjkCandidates.map { it.text }

    private fun composeText(text: String, touchX: Float = -1f, touchY: Float = -1f): Boolean {
        if (isCheonjiinActive()) {
            val ic = currentInputConnection ?: return false
            if (text == ".,?!") {
                if (koComposing.isNotEmpty() || koWordBuffer.isNotEmpty()) {
                    val tail = cheonjiin.flush()
                    if (tail.isNotEmpty()) ic.commitText(tail, 1) else ic.finishComposingText()
                    resetKoState()
                }
                ic.commitText(".", 1)
                updateNextWordPredictions()
                return true
            }
            if (text.isNotEmpty() && cheonjiin.handles(text[0])) {
                val done = cheonjiin.inputKeyLabel(text)
                ic.beginBatchEdit()
                if (done.isNotEmpty()) {
                    ic.commitText(done, 1)
                    koCommittedPrefix.append(done)
                }
                koComposing = cheonjiin.composing
                ic.setComposingText(koComposing, 1)
                ic.endBatchEdit()
                koWordBuffer.setLength(0)
                koWordBuffer.append(koCommittedPrefix).append(koComposing)
                val fullWord = koWordBuffer.toString()
                val instantPhrase = matchTextReplacement(raw = fullWord, composed = fullWord, triggerIsBoundary = false)
                if (instantPhrase != null) {
                    val hadComposing = koComposing.isNotEmpty()
                    val prefixLen = koCommittedPrefix.length
                    val commitRes = commitShortcutWithCursor(ic, instantPhrase, "") {
                        if (hadComposing) ic.setComposingText("", 1)
                        ic.finishComposingText()
                        if (prefixLen > 0) ic.deleteSurroundingText(prefixLen, 0)
                    }
                    recordTextReplacementUndo(original = fullWord, commitResult = commitRes)
                    resetKoState()
                    clearCoreTouches()
                    updateNextWordPredictions()
                } else {
                    updateKoreanSuggestions()
                }
                return true
            }
            if (koComposing.isNotEmpty() || koWordBuffer.isNotEmpty()) {
                val tail = cheonjiin.flush()
                if (tail.isNotEmpty()) ic.commitText(tail, 1) else ic.finishComposingText()
                resetKoState()
            }
            return false
        }
        // URL TLD / scheme chips (e.g. ".com", ".vn", "://") restore raw ASCII keystrokes when
        // composing Vietnamese Telex/VNI in a URL field (e.g. "docs" + ".com" -> "docs.com").
        if (currentLanguage == LanguageLayout.VIETNAMESE && viComposing.isNotEmpty() &&
            fieldKind == KeyboardLayoutFactory.FIELD_URL && InputFieldPolicy.isUrlTldOrSchemeChip(text)
        ) {
            val icChip = currentInputConnection ?: return false
            val beforeRaw = try { icChip.getTextBeforeCursor(64, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
            val beforeComposing = if (beforeRaw.endsWith(viComposing)) beforeRaw.dropLast(viComposing.length) else beforeRaw
            if (InputFieldPolicy.shouldRestoreRawViOnUrlDelimiter(beforeComposing, text)) {
                val restored = viRaw.ifEmpty { viComposing }
                icChip.beginBatchEdit()
                icChip.commitText(restored + text, 1)
                icChip.endBatchEdit()
                viComposing = ""
                viRaw = ""
                manualEditNoAutocorrect = false
                if (coreHandle != 0L) JboardCore.viReset(coreHandle)
                clearCoreTouches()
                updateNextWordPredictions()
                refreshAutoCapitalization()
                return true
            }
        }
        if (!composerLanguage() || text.length != 1) { if (isComposing()) resetComposition(commit = true); return false }
        val c = text[0]
        val ic = currentInputConnection ?: return false
        if (currentLanguage == LanguageLayout.VIETNAMESE) {
            // Never apply Vietnamese Telex in URL, Email, or Password fields.
            if (telexDisabledField) {
                if (viComposing.isNotEmpty()) resetComposition(commit = true)
                return false
            }
            val isVniDigitCandidate = currentMode != KeyboardMode.NUMPAD &&
                preferences.viInputMethod == KeyboardPreferences.VI_INPUT_VNI &&
                c in '0'..'9'
            if (isVniDigitCandidate && viComposing.isEmpty() && !isNonTelexInlineToken(ic)) {
                reopenVietnameseWord(ic, forVniDigit = true)
            }
            val isVniToneDigit = isVniDigitCandidate &&
                viComposing.isNotEmpty() &&
                !shouldSkipVniDigitReopen(viComposing)
            if (!c.isLetter() && !isVniToneDigit) {
                if (viComposing.isNotEmpty()) {
                    if (fieldKind == KeyboardLayoutFactory.FIELD_URL) {
                        val beforeRaw = try { ic.getTextBeforeCursor(64, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
                        val beforeComposing = if (beforeRaw.endsWith(viComposing)) beforeRaw.dropLast(viComposing.length) else beforeRaw
                        if (InputFieldPolicy.shouldRestoreRawViOnUrlDelimiter(beforeComposing, text)) {
                            val restored = viRaw.ifEmpty { viComposing }
                            ic.beginBatchEdit()
                            ic.commitText(restored + text, 1)
                            ic.endBatchEdit()
                            viComposing = ""
                            viRaw = ""
                            manualEditNoAutocorrect = false
                            if (coreHandle != 0L) JboardCore.viReset(coreHandle)
                            clearCoreTouches()
                            updateNextWordPredictions()
                            refreshAutoCapitalization()
                            return true
                        }
                    }
                    val allowPunctFix = c in ".,!?;:" && (fieldKind != KeyboardLayoutFactory.FIELD_URL || c !in ".:/?;")
                    if (allowPunctFix) {
                        matchMultiWordReplacement(
                            ic = ic,
                            triggerIsBoundary = true,
                            activeComposing = viComposing,
                            activeRaw = viRaw
                        )?.let { mw ->
                            val sep = if (shouldAutoSpaceAfterPunctuation(ic, text)) "$text " else text
                            val commitRes = commitShortcutWithCursor(ic, mw.casedPhrase, sep) {
                                ic.finishComposingText()
                                ic.deleteSurroundingText(mw.deleteLen, 0)
                            }
                            recordTextReplacementUndo(original = mw.originalTyped, commitResult = commitRes)
                            manualEditNoAutocorrect = false
                            viComposing = ""
                            viRaw = ""
                            if (coreHandle != 0L) JboardCore.viReset(coreHandle)
                            clearCoreTouches()
                            updateNextWordPredictions()
                            if (c in ".!?" && currentMode != KeyboardMode.NUMERIC && currentMode != KeyboardMode.SYMBOL && currentMode != KeyboardMode.NUMPAD &&
                                preferences.autoCapitalizationEnabled && autoCapEligibleField && supportsAutoCapitalization(currentLanguage)) {
                                currentMode = KeyboardMode.UPPERCASE; updateKeyboardLayout()
                            } else refreshAutoCapitalization()
                            return true
                        }
                    }
                    val phrase = if (allowPunctFix) matchTextReplacement(raw = viRaw, composed = viComposing, triggerIsBoundary = true) else null
                    if (phrase != null) {
                        val orig = viComposing.ifEmpty { viRaw }
                        val sep = if (shouldAutoSpaceAfterPunctuation(ic, text)) "$text " else text
                        val commitRes = commitShortcutWithCursor(ic, phrase, sep)
                        recordTextReplacementUndo(original = orig, commitResult = commitRes)
                        manualEditNoAutocorrect = false
                        viComposing = ""
                        viRaw = ""
                        if (coreHandle != 0L) JboardCore.viReset(coreHandle)
                        clearCoreTouches()
                        updateNextWordPredictions()
                        if (c in ".!?" && currentMode != KeyboardMode.NUMERIC && currentMode != KeyboardMode.SYMBOL && currentMode != KeyboardMode.NUMPAD &&
                            preferences.autoCapitalizationEnabled && autoCapEligibleField && supportsAutoCapitalization(currentLanguage)) {
                            currentMode = KeyboardMode.UPPERCASE; updateKeyboardLayout()
                        } else refreshAutoCapitalization()
                        return true
                    }
                    val currentRaw = viRaw
                    val committed = (if (coreHandle != 0L) JboardCore.viCommitWord(coreHandle) else "").ifEmpty { viComposing }
                    val spatialFix = if (allowPunctFix) {
                        tryViKoSpatialAutocorrect(ic, JboardCore.LANG_VI, committed, currentRaw)
                    } else null
                    if (spatialFix != null) {
                        val sep = if (shouldAutoSpaceAfterPunctuation(ic, text)) "$text " else text
                        ic.beginBatchEdit()
                        ic.commitText(spatialFix + sep, 1)
                        ic.endBatchEdit()
                        dictionaryEngine.undoManager.recordReplacement(original = committed, replaced = spatialFix, separator = sep)
                        suppressedShortcutOnce = null
                        manualEditNoAutocorrect = false
                        viComposing = ""
                        viRaw = ""
                        clearCoreTouches()
                        recordViKoCommittedWord(spatialFix)
                        updateNextWordPredictions()
                        if (c in ".!?" && currentMode != KeyboardMode.NUMERIC && currentMode != KeyboardMode.SYMBOL && currentMode != KeyboardMode.NUMPAD &&
                            preferences.autoCapitalizationEnabled && autoCapEligibleField && supportsAutoCapitalization(currentLanguage)) {
                            currentMode = KeyboardMode.UPPERCASE; updateKeyboardLayout()
                        } else refreshAutoCapitalization()
                        return true
                    }
                    manualEditNoAutocorrect = false
                    ic.commitText(committed, 1)
                    flushAcceptedCoreTouches()
                    viComposing = ""
                    viRaw = ""
                }
                return false
            }
            // Never apply Telex inside inline URLs, handles, file paths, snake_case identifiers, or digit-attached codes
            // (e.g. @duong, /mnt/hdd, user_name, google.com, v1.7, 2d).
            if (viComposing.isEmpty() && isNonTelexInlineToken(ic)) {
                return false
            }
            // iOS-style inline word editing: if cursor was placed right after an already-committed
            // Vietnamese word (e.g. "sữa|") and the user types a tone/modifier letter ('r', 'z', etc.),
            // re-attach that word into the Telex engine first so "sữa" + 'r' -> "sửa".
            if (viComposing.isEmpty() && coreHandle != 0L) {
                reopenVietnameseWord(ic)
            }
            recordCoreTouch(c, touchX, touchY)
            val res = if (coreHandle != 0L) JboardCore.viPush(coreHandle, c) else JboardCore.ViResult(viComposing + c, viRaw + c)
            viRaw = res.raw
            viComposing = viShownWithShortcutPriority(res.raw, res.composed)
            ic.setComposingText(viComposing, 1)

            val instantPhrase = matchTextReplacement(raw = viRaw, composed = viComposing, triggerIsBoundary = false)
            if (instantPhrase != null) {
                val orig = viComposing.ifEmpty { viRaw }
                val commitRes = commitShortcutWithCursor(ic, instantPhrase, "")
                recordTextReplacementUndo(original = orig, commitResult = commitRes)
                viComposing = ""
                viRaw = ""
                if (coreHandle != 0L) JboardCore.viReset(coreHandle)
                clearCoreTouches()
                updateNextWordPredictions()
            } else {
                updateVietnameseSuggestions()
            }
            if (currentMode == KeyboardMode.UPPERCASE) { currentMode = KeyboardMode.LOWERCASE; updateKeyboardLayout() }
            return true
        } else if (currentLanguage == LanguageLayout.KOREAN) {
            if (!hangul.handles(c)) {
                if (koComposing.isNotEmpty() || koWordBuffer.isNotEmpty()) {
                    val allowPunctFix = c in ".,!?;:" && (fieldKind != KeyboardLayoutFactory.FIELD_URL || c !in ".:/?;")
                    val multiWordMatch = if (allowPunctFix) {
                        matchMultiWordReplacement(ic = ic, triggerIsBoundary = true)
                    } else null
                    val tail: String
                    val fullWord: String
                    if (JboardCore.isNativeLoaded && coreHandle != 0L) {
                        val flushed = JboardCore.koFlush(coreHandle)
                        tail = flushed.flushedTail
                        fullWord = flushed.fullWord.ifEmpty { koWordBuffer.toString() }
                    } else {
                        tail = hangul.flush()
                        fullWord = (koCommittedPrefix.toString() + tail).ifEmpty { koWordBuffer.toString() }
                    }
                    if (multiWordMatch != null) {
                        val sep = if (shouldAutoSpaceAfterPunctuation(ic, text)) "$text " else text
                        val commitRes = commitShortcutWithCursor(ic, multiWordMatch.casedPhrase, sep) {
                            ic.finishComposingText()
                            ic.deleteSurroundingText(multiWordMatch.deleteLen, 0)
                        }
                        recordTextReplacementUndo(original = multiWordMatch.originalTyped, commitResult = commitRes)
                        manualEditNoAutocorrect = false
                        resetKoState()
                        clearCoreTouches()
                        updateNextWordPredictions()
                        return true
                    }
                    val phrase = if (allowPunctFix) matchTextReplacement(raw = fullWord, composed = fullWord, triggerIsBoundary = true) else null
                    if (phrase != null) {
                        val sep = if (shouldAutoSpaceAfterPunctuation(ic, text)) "$text " else text
                        val hadComposing = koComposing.isNotEmpty()
                        val prefixLen = koCommittedPrefix.length
                        val commitRes = commitShortcutWithCursor(ic, phrase, sep) {
                            if (hadComposing) ic.setComposingText("", 1)
                            ic.finishComposingText()
                            if (prefixLen > 0) ic.deleteSurroundingText(prefixLen, 0)
                        }
                        recordTextReplacementUndo(original = fullWord, commitResult = commitRes)
                        manualEditNoAutocorrect = false
                        resetKoState()
                        clearCoreTouches()
                        updateNextWordPredictions()
                        return true
                    }
                    val spatialFix = if (allowPunctFix) {
                        tryViKoSpatialAutocorrect(ic, JboardCore.LANG_KO, fullWord, fullWord)
                    } else null
                    if (spatialFix != null) {
                        val sep = if (shouldAutoSpaceAfterPunctuation(ic, text)) "$text " else text
                        ic.beginBatchEdit()
                        if (koComposing.isNotEmpty()) ic.setComposingText("", 1)
                        ic.finishComposingText()
                        if (koCommittedPrefix.isNotEmpty()) ic.deleteSurroundingText(koCommittedPrefix.length, 0)
                        ic.commitText(spatialFix + sep, 1)
                        ic.endBatchEdit()
                        dictionaryEngine.undoManager.recordReplacement(original = fullWord, replaced = spatialFix, separator = sep)
                        suppressedShortcutOnce = null
                        manualEditNoAutocorrect = false
                        resetKoState()
                        clearCoreTouches()
                        recordViKoCommittedWord(spatialFix)
                        updateNextWordPredictions()
                        return true
                    }
                    manualEditNoAutocorrect = false
                    if (tail.isNotEmpty()) ic.commitText(tail, 1) else ic.finishComposingText()
                    flushAcceptedCoreTouches()
                    resetKoState()
                }
                return false
            }
            val now = android.os.SystemClock.uptimeMillis()
            val tenseChar = koDoubleTapMap[c]
            val isDoubleTapTense = preferences.koreanDoubleTapTense &&
                tenseChar != null &&
                c == lastKoConsonantChar &&
                (now - lastKoConsonantTime) <= 320L &&
                koComposing.length == 1 &&
                koComposing[0] == c
            val effectiveChar = if (isDoubleTapTense) tenseChar!! else c
            if (isDoubleTapTense) popCoreTouch()
            recordCoreTouch(effectiveChar, touchX, touchY)
            if (JboardCore.isNativeLoaded && coreHandle != 0L) {
                if (isDoubleTapTense) {
                    JboardCore.koBackspace(coreHandle)
                }
                val res = JboardCore.koPush(coreHandle, effectiveChar)
                ic.beginBatchEdit()
                if (res.committedDelta.isNotEmpty()) {
                    ic.commitText(res.committedDelta, 1)
                    koCommittedPrefix.append(res.committedDelta)
                }
                koComposing = res.composing
                ic.setComposingText(koComposing, 1)
                ic.endBatchEdit()
                koWordBuffer.setLength(0)
                koWordBuffer.append(res.fullWord)
            } else {
                if (isDoubleTapTense) {
                    hangul.backspace()
                }
                val done = hangul.input(effectiveChar)
                ic.beginBatchEdit()
                if (done.isNotEmpty()) {
                    ic.commitText(done, 1)
                    koCommittedPrefix.append(done)
                }
                koComposing = hangul.composing
                ic.setComposingText(koComposing, 1)
                ic.endBatchEdit()
                koWordBuffer.setLength(0)
                koWordBuffer.append(koCommittedPrefix).append(koComposing)
            }
            if (isDoubleTapTense) {
                lastKoConsonantChar = '\u0000'
                lastKoConsonantTime = 0L
            } else if (tenseChar != null && koComposing.length == 1 && koComposing[0] == c) {
                lastKoConsonantChar = c
                lastKoConsonantTime = now
            } else {
                lastKoConsonantChar = '\u0000'
                lastKoConsonantTime = 0L
            }
            val fullWord = koWordBuffer.toString()
            val instantPhrase = matchTextReplacement(raw = fullWord, composed = fullWord, triggerIsBoundary = false)
            if (instantPhrase != null) {
                val hadComposing = koComposing.isNotEmpty()
                val prefixLen = koCommittedPrefix.length
                val commitRes = commitShortcutWithCursor(ic, instantPhrase, "") {
                    if (hadComposing) ic.setComposingText("", 1)
                    ic.finishComposingText()
                    if (prefixLen > 0) ic.deleteSurroundingText(prefixLen, 0)
                }
                recordTextReplacementUndo(original = fullWord, commitResult = commitRes)
                resetKoState()
                clearCoreTouches()
                updateNextWordPredictions()
            } else {
                updateKoreanSuggestions()
            }
        } else {
            val letter = c.isLetter() && c.lowercaseChar() in 'a'..'z' || (c == '-' && currentLanguage == LanguageLayout.JAPANESE && reading.isNotEmpty()) ||
                (c == '\'' && reading.isNotEmpty())
            if (!letter) { resetComposition(commit = true); return false }
            reading.append(c.lowercaseChar())
            showComposition()
        }
        if (currentMode == KeyboardMode.UPPERCASE) { currentMode = KeyboardMode.LOWERCASE; updateKeyboardLayout() }
        return true
    }

    private fun composeDelete(): Boolean {
        val ic = currentInputConnection ?: return false
        if (currentLanguage == LanguageLayout.VIETNAMESE) {
            if (viComposing.isEmpty()) return false
            val res = if (coreHandle != 0L) JboardCore.viBackspace(coreHandle) else JboardCore.ViResult(viComposing.dropLast(1), viRaw.dropLast(1))
            viRaw = res.raw
            viComposing = viShownWithShortcutPriority(res.raw, res.composed)
            popCoreTouch()
            if (viComposing.isEmpty()) {
                manualEditNoAutocorrect = false
                ic.setComposingText("", 1)
                ic.finishComposingText()
                if (coreHandle != 0L) JboardCore.viReset(coreHandle)
                updateNextWordPredictions()
            } else {
                ic.setComposingText(viComposing, 1)
                updateVietnameseSuggestions()
            }
            return true
        }
        if (currentLanguage == LanguageLayout.KOREAN) {
            lastKoConsonantChar = '\u0000'
            lastKoConsonantTime = 0L
            if (koComposing.isNotEmpty() || (isCheonjiinActive() && !cheonjiin.isEmpty)) {
                if (isCheonjiinActive()) {
                    cheonjiin.backspace()
                    koComposing = cheonjiin.composing
                    koWordBuffer.setLength(0)
                    koWordBuffer.append(koCommittedPrefix).append(koComposing)
                } else if (JboardCore.isNativeLoaded && coreHandle != 0L) {
                    val res = JboardCore.koBackspace(coreHandle)
                    koComposing = res.composing
                    koWordBuffer.setLength(0)
                    koWordBuffer.append(res.fullWord)
                } else {
                    hangul.backspace()
                    koComposing = hangul.composing
                    koWordBuffer.setLength(0)
                    koWordBuffer.append(koCommittedPrefix).append(koComposing)
                }
                popCoreTouch()
                ic.setComposingText(koComposing, 1)
                if (koComposing.isEmpty()) ic.finishComposingText()
                if (koWordBuffer.isEmpty()) {
                    manualEditNoAutocorrect = false
                    updateNextWordPredictions()
                } else {
                    updateKoreanSuggestions()
                }
                return true
            }
            if (koCommittedPrefix.isNotEmpty()) {
                koCommittedPrefix.deleteCharAt(koCommittedPrefix.length - 1)
                koWordBuffer.setLength(0)
                koWordBuffer.append(koCommittedPrefix)
                if (koWordBuffer.isEmpty()) manualEditNoAutocorrect = false
                if (JboardCore.isNativeLoaded && coreHandle != 0L) JboardCore.koBackspace(coreHandle)
            }
            return false
        }
        if (!isComposing()) return false
        reading.setLength(reading.length - 1)
        if (reading.isEmpty()) { ic.setComposingText("", 1); ic.finishComposingText(); cjkCandidates = emptyList(); updateNextWordPredictions() }
        else showComposition()
        return true
    }

    /**
     * Records a committed VI/KO word into on-device bigram learning (`JboardCore`) and
     * personal vocabulary (`userDictionaryDb`), respecting incognito mode.
     */
    private fun recordViKoCommittedWord(committedWord: String) {
        if (isIncognito() || isPasswordField) return
        val trimmed = committedWord.trim()
        if (trimmed.isEmpty()) return
        val ic = currentInputConnection
        val textBefore = try { ic?.getTextBeforeCursor(100, 0)?.toString() ?: "" } catch (_: Exception) { "" }
        val words = extractPreviousWords(textBefore)
        val committedParts = trimmed.split(WORD_SPLIT).filter { it.isNotBlank() }
        if (committedParts.isEmpty()) return
        val prevIdx = words.size - committedParts.size - 1
        var prev1 = if (prevIdx >= 0) words[prevIdx] else ""
        var prev2 = if (prevIdx - 1 >= 0) words[prevIdx - 1] else ""
        val langCode = coreLangCode()
        val langName = currentLanguage.name
        for (part in committedParts) {
            if (coreHandle != 0L) {
                JboardCore.recordCommittedContext(coreHandle, langCode, prev2, prev1, part)
            }
            if (::userDictionaryDb.isInitialized && part.any { it.isLetter() }) {
                userDictionaryDb.insertOrIncrementWord(part, langName)
            }
            prev2 = prev1
            prev1 = part
        }
    }

    /** Space: Japanese / Chinese convert to the first candidate; VI / KO check Text Replacement then commit without autocorrect. */
    private fun composeEnd(space: Boolean): Boolean {
        lastComposeEndExpandedShortcut = false
        val ic = currentInputConnection ?: return false
        if (currentLanguage == LanguageLayout.VIETNAMESE) {
            if (viComposing.isEmpty()) return false
            val separator = if (space) " " else ""
            val currentComposing = viComposing
            val currentRaw = viRaw
            val urlReturnSingleToken = if (!space && fieldKind == KeyboardLayoutFactory.FIELD_URL) {
                val beforeAll = try { ic.getTextBeforeCursor(64, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
                val beforeComp = if (beforeAll.endsWith(currentComposing)) beforeAll.dropLast(currentComposing.length) else beforeAll
                !beforeComp.any { it.isWhitespace() }
            } else false
            val multiWordMatch = if (urlReturnSingleToken) null else matchMultiWordReplacement(
                ic = ic,
                triggerIsBoundary = true,
                activeComposing = currentComposing,
                activeRaw = currentRaw
            )
            val phrase = if (multiWordMatch == null && !urlReturnSingleToken) {
                matchTextReplacement(raw = currentRaw, composed = currentComposing, triggerIsBoundary = true)
            } else null
            val committedWord: String
            var expandedWithCursor = false
            if (multiWordMatch != null) {
                viComposing = ""
                viRaw = ""
                manualEditNoAutocorrect = false
                if (coreHandle != 0L) JboardCore.viReset(coreHandle)
                clearCoreTouches()
                val commitRes = commitShortcutWithCursor(ic, multiWordMatch.casedPhrase, separator) {
                    ic.finishComposingText()
                    ic.deleteSurroundingText(multiWordMatch.deleteLen, 0)
                }
                recordTextReplacementUndo(original = multiWordMatch.originalTyped, commitResult = commitRes)
                lastComposeEndExpandedShortcut = true
                expandedWithCursor = commitRes.hasCursorMarker
                committedWord = commitRes.cleanPhrase
            } else if (phrase != null) {
                val orig = currentComposing.ifEmpty { currentRaw }
                viComposing = ""
                viRaw = ""
                manualEditNoAutocorrect = false
                if (coreHandle != 0L) JboardCore.viReset(coreHandle)
                clearCoreTouches()
                val commitRes = commitShortcutWithCursor(ic, phrase, separator)
                recordTextReplacementUndo(original = orig, commitResult = commitRes)
                lastComposeEndExpandedShortcut = true
                expandedWithCursor = commitRes.hasCursorMarker
                committedWord = commitRes.cleanPhrase
            } else {
                val committed = (if (coreHandle != 0L) JboardCore.viCommitWord(coreHandle) else "").ifEmpty { currentComposing }
                val spatialFix = if (space) {
                    tryViKoSpatialAutocorrect(ic, JboardCore.LANG_VI, committed, currentRaw)
                } else null
                suppressedShortcutOnce = null
                manualEditNoAutocorrect = false
                viComposing = ""
                viRaw = ""
                if (spatialFix != null) {
                    ic.beginBatchEdit()
                    ic.commitText(spatialFix + separator, 1)
                    ic.endBatchEdit()
                    dictionaryEngine.undoManager.recordReplacement(original = committed, replaced = spatialFix, separator = separator)
                    clearCoreTouches()
                    committedWord = spatialFix
                } else {
                    ic.beginBatchEdit()
                    if (committed == currentComposing) {
                        ic.finishComposingText()
                        if (separator.isNotEmpty()) ic.commitText(separator, 1)
                    } else {
                        ic.commitText(committed + separator, 1)
                    }
                    ic.endBatchEdit()
                    flushAcceptedCoreTouches()
                    committedWord = committed
                }
            }
            recordViKoCommittedWord(committedWord)
            if (space) {
                lastKeyWasSpace = true
                spaceFollowedWord = !expandedWithCursor
                spaceAfterWordSpace = false
                autoSpacePending = false
                lastSpacePressTime = android.os.SystemClock.uptimeMillis()
            }
            updateNextWordPredictions()
            refreshAutoCapitalization()
            return space || expandedWithCursor
        }
        if (currentLanguage == LanguageLayout.KOREAN) {
            if (space && isCheonjiinActive() && cheonjiin.isCyclingConsonant) {
                cheonjiin.breakConsonantCycle()
                return true
            }
            if (koComposing.isEmpty() && koWordBuffer.isEmpty() && hangul.isEmpty && cheonjiin.isEmpty) return false
            val separator = if (space) " " else ""
            val urlReturnSingleToken = if (!space && fieldKind == KeyboardLayoutFactory.FIELD_URL) {
                val beforeAll = try { ic.getTextBeforeCursor(64, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
                val currentWord = koWordBuffer.toString()
                val beforeComp = if (currentWord.isNotEmpty() && beforeAll.endsWith(currentWord)) beforeAll.dropLast(currentWord.length) else beforeAll
                !beforeComp.any { it.isWhitespace() }
            } else false
            val multiWordMatch = if (urlReturnSingleToken) null else matchMultiWordReplacement(ic = ic, triggerIsBoundary = true)
            val tail: String
            val fullWord: String
            if (!cheonjiin.isEmpty) {
                tail = cheonjiin.flush()
                fullWord = (koCommittedPrefix.toString() + tail).ifEmpty { koWordBuffer.toString() }
            } else if (JboardCore.isNativeLoaded && coreHandle != 0L) {
                val flushed = JboardCore.koFlush(coreHandle)
                tail = flushed.flushedTail
                fullWord = flushed.fullWord.ifEmpty { koWordBuffer.toString() }
            } else {
                tail = hangul.flush()
                fullWord = (koCommittedPrefix.toString() + tail).ifEmpty { koWordBuffer.toString() }
            }
            val phrase = if (multiWordMatch == null && !urlReturnSingleToken) {
                matchTextReplacement(raw = fullWord, composed = fullWord, triggerIsBoundary = true)
            } else null
            val committedWord: String
            var expandedWithCursor = false
            if (multiWordMatch != null) {
                manualEditNoAutocorrect = false
                resetKoState()
                clearCoreTouches()
                val commitRes = commitShortcutWithCursor(ic, multiWordMatch.casedPhrase, separator) {
                    ic.finishComposingText()
                    ic.deleteSurroundingText(multiWordMatch.deleteLen, 0)
                }
                recordTextReplacementUndo(original = multiWordMatch.originalTyped, commitResult = commitRes)
                lastComposeEndExpandedShortcut = true
                expandedWithCursor = commitRes.hasCursorMarker
                committedWord = commitRes.cleanPhrase
            } else if (phrase != null) {
                val hadComposing = koComposing.isNotEmpty()
                val prefixLen = koCommittedPrefix.length
                manualEditNoAutocorrect = false
                resetKoState()
                clearCoreTouches()
                val commitRes = commitShortcutWithCursor(ic, phrase, separator) {
                    if (hadComposing) ic.setComposingText("", 1)
                    ic.finishComposingText()
                    if (prefixLen > 0) ic.deleteSurroundingText(prefixLen, 0)
                }
                recordTextReplacementUndo(original = fullWord, commitResult = commitRes)
                lastComposeEndExpandedShortcut = true
                expandedWithCursor = commitRes.hasCursorMarker
                committedWord = commitRes.cleanPhrase
            } else {
                val spatialFix = if (space && !isCheonjiinActive()) {
                    tryViKoSpatialAutocorrect(ic, JboardCore.LANG_KO, fullWord, fullWord)
                } else null
                val hadComposing = koComposing.isNotEmpty()
                val oldComposing = koComposing
                val prefixLen = koCommittedPrefix.length
                suppressedShortcutOnce = null
                manualEditNoAutocorrect = false
                resetKoState()
                if (spatialFix != null) {
                    ic.beginBatchEdit()
                    if (hadComposing) ic.setComposingText("", 1)
                    ic.finishComposingText()
                    if (prefixLen > 0) ic.deleteSurroundingText(prefixLen, 0)
                    ic.commitText(spatialFix + separator, 1)
                    ic.endBatchEdit()
                    dictionaryEngine.undoManager.recordReplacement(original = fullWord, replaced = spatialFix, separator = separator)
                    clearCoreTouches()
                    committedWord = spatialFix
                } else {
                    ic.beginBatchEdit()
                    if (hadComposing && (tail == oldComposing || tail.isEmpty())) {
                        ic.finishComposingText()
                        if (separator.isNotEmpty()) ic.commitText(separator, 1)
                    } else {
                        ic.commitText(tail + separator, 1)
                    }
                    ic.endBatchEdit()
                    flushAcceptedCoreTouches()
                    committedWord = fullWord
                }
            }
            recordViKoCommittedWord(committedWord)
            if (space) {
                lastKeyWasSpace = true
                spaceFollowedWord = !expandedWithCursor
                spaceAfterWordSpace = false
                autoSpacePending = false
                lastSpacePressTime = android.os.SystemClock.uptimeMillis()
            }
            updateNextWordPredictions()
            return space || expandedWithCursor
        }
        if (!isComposing()) return false
        if (space && cjkCandidates.isNotEmpty()) { composeSelect(cjkCandidates.first().text); return true }
        resetComposition(commit = true)
        return space.also { if (it) ic.commitText(" ", 1) }
    }

    /** A candidate was picked: commit it and keep converting what's left of the reading. */
    private fun composeSelect(word: String): Boolean {
        val ic = currentInputConnection ?: return false
        if (currentLanguage == LanguageLayout.VIETNAMESE && viComposing.isNotEmpty()) {
            ic.commitText("$word ", 1)
            viComposing = ""
            viRaw = ""
            manualEditNoAutocorrect = false
            if (coreHandle != 0L) JboardCore.viReset(coreHandle)
            clearCoreTouches()
            recordViKoCommittedWord(word)
            resetDoubleSpaceState()
            autoSpacePending = word.lastOrNull()?.let { isDoubleSpacePeriodAnchor(it) } == true
            updateNextWordPredictions()
            refreshAutoCapitalization()
            return true
        }
        if (currentLanguage == LanguageLayout.KOREAN && (koComposing.isNotEmpty() || koWordBuffer.isNotEmpty())) {
            ic.beginBatchEdit()
            if (koComposing.isNotEmpty()) ic.setComposingText("", 1)
            ic.finishComposingText()
            if (koCommittedPrefix.isNotEmpty()) ic.deleteSurroundingText(koCommittedPrefix.length, 0)
            ic.commitText("$word ", 1)
            ic.endBatchEdit()
            manualEditNoAutocorrect = false
            resetKoState()
            clearCoreTouches()
            recordViKoCommittedWord(word)
            resetDoubleSpaceState()
            autoSpacePending = word.lastOrNull()?.let { isDoubleSpacePeriodAnchor(it) } == true
            updateNextWordPredictions()
            return true
        }
        if (reading.isEmpty()) return false
        val cand = cjkCandidates.firstOrNull { it.text == word } ?: return false
        val ja = currentLanguage == LanguageLayout.JAPANESE
        val fullKey = if (ja) com.jboard.keyboard.ime.KanaConverter.toHiragana(reading.toString(), finish = true) else reading.toString()
        val rest = fullKey.drop(cand.consumes)
        ic.commitText(word, 1)
        resetDoubleSpaceState()
        reading.setLength(0); reading.append(rest)
        if (reading.isNotEmpty()) showComposition() else { cjkCandidates = emptyList(); suggestionStripView?.clearSuggestions() }
        return true
    }

    private fun resetComposition(commit: Boolean) {
        val ic = currentInputConnection
        if (viComposing.isNotEmpty()) {
            val oldComposing = viComposing
            val t = (if (coreHandle != 0L) JboardCore.viCommitWord(coreHandle) else "").ifEmpty { oldComposing }
            viComposing = ""
            viRaw = ""
            if (commit) {
                if (t == oldComposing) ic?.finishComposingText()
                else if (t.isNotEmpty()) ic?.commitText(t, 1)
            } else {
                ic?.setComposingText("", 1)
            }
        } else if (coreHandle != 0L) {
            JboardCore.viReset(coreHandle)
        }
        if (currentLanguage == LanguageLayout.KOREAN || koComposing.isNotEmpty() || koWordBuffer.isNotEmpty() || !hangul.isEmpty || !cheonjiin.isEmpty) {
            val oldComposing = koComposing
            val t = if (!cheonjiin.isEmpty) {
                cheonjiin.flush()
            } else if (JboardCore.isNativeLoaded && coreHandle != 0L) {
                JboardCore.koFlush(coreHandle).flushedTail
            } else {
                hangul.flush()
            }
            resetKoState()
            if (commit) {
                if (oldComposing.isNotEmpty() && (t == oldComposing || t.isEmpty())) ic?.finishComposingText()
                else if (t.isNotEmpty()) ic?.commitText(t, 1)
            } else {
                ic?.setComposingText("", 1)
            }
        }
        if (reading.isNotEmpty()) {
            val t = if (currentLanguage == LanguageLayout.JAPANESE) com.jboard.keyboard.ime.KanaConverter.toHiragana(reading.toString(), finish = true) else reading.toString()
            reading.setLength(0)
            if (commit) ic?.commitText(t, 1) else ic?.setComposingText("", 1)
        }
        ic?.finishComposingText()
        cjkCandidates = emptyList()
        manualEditNoAutocorrect = false
        clearCoreTouches()
    }

    // ---------------------------------------------------------------- Translate

    /** On-device translation (ML Kit); tests swap in a fake. */
    var translator: com.jboard.keyboard.translate.KeyboardTranslator = com.jboard.keyboard.translate.UnavailableTranslator()
    private var translatePanel: com.jboard.keyboard.view.TranslatePanelView? = null
    /** Translate takes up to this much pasted text at once. */
    private val TRANSLATE_MAX_CHARS = 5000
    private var translateActive = false
    /** Tests: whether Translate mode is showing. */
    internal fun translateActiveForTest() = translateActive
    private var translateFrom = "en"
    private var translateTo = "es"
    private val translateScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
    private var translateJob: kotlinx.coroutines.Job? = null
    private var translateReady = false

    fun isTranslateActive() = translateActive

    /** Tests: the dictionary for the active language has loaded. */
    fun dictionaryReadyForTest() = dictionaryEngine.isReady ||
        currentLanguage == LanguageLayout.VIETNAMESE ||
        currentLanguage == LanguageLayout.KOREAN
    fun activeLanguageForTest(): LanguageLayout = currentLanguage
    fun voiceLocaleForTest(): String = voiceLocaleFor(currentLanguage)
    fun koWordBufferForTest(): String = koWordBuffer.toString()
    fun viStateForTest(): Pair<String, String> = viComposing to viRaw
    fun syncCoreShortcutsForTest() = syncCoreShortcuts(force = true)
    fun coreHandleForTest(): Long = coreHandle
    var touchOffsetResetCountForTest: Int = 0
        private set
    fun panelImageForTest(): android.graphics.Bitmap? = panelDrawable?.image

    /** Tests: tap a word in the prediction bar. */
    fun tapSuggestionForTest(word: String) = commitCandidate(word)
    fun translatePanelForTest() = translatePanel
    fun emojiPickerForTest() = emojiPickerView

    private var languageOverlay: com.jboard.keyboard.view.LanguageDownloadOverlay? = null
    /** The language to go back to if a download fails. */
    private var languageBeforeDownload: LanguageLayout? = null

    private fun sizeLanguageOverlay(panel: View) {
        val o = languageOverlay ?: return
        val lp = o.layoutParams as FrameLayout.LayoutParams
        if (lp.height != panel.height || o.translationY != panel.translationY) {
            lp.height = panel.height; o.layoutParams = lp
            o.translationX = panel.translationX; o.translationY = panel.translationY
        }
    }

    /**
     * Tiny APK: a language's word list and predictions download when the user switches to
     * it (not before). Until they're here the keyboard is covered by "Downloading…" and
     * can't be typed on or closed with Back; a failed download offers Try Again or the
     * previous language.
     */
    fun ensureLanguagePacks(language: LanguageLayout) {
        val missing = com.jboard.keyboard.dictionary.DictionaryEngine.packsFor(language)
            .filter { com.jboard.keyboard.settings.Packs.isPack(this, it) && !com.jboard.keyboard.settings.Packs.isAvailable(this, it) }
        val o = languageOverlay ?: return
        if (missing.isEmpty()) { if (o.isShowing) o.hide(); return }
        rootLayout?.let { sizeLanguageOverlay(it) }
        o.applyTheme(currentTheme)
        o.showDownloading(language.shortName, missing.sumOf { com.jboard.keyboard.settings.Packs.sizeMb(this, it) })
        var left = missing.size
        var ok = true
        for (p in missing) com.jboard.keyboard.settings.Packs.download(this, p) { done ->
            if (!done) ok = false
            if (--left > 0) return@download
            if (language != currentLanguage) return@download
            if (ok) {
                o.hide()
                languageBeforeDownload = null
                jaDict = null; zhDict = null
                dictionaryEngine.reloadLanguage(language)
                updateKeyboardLayout()
            } else o.showFailed(language.shortName, languageBeforeDownload?.shortName)
        }
    }

    /** Tests: the download card. */
    fun languageOverlayForTest() = languageOverlay

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // While a language downloads, Back doesn't close the keyboard (it would come back half-loaded).
        if (keyCode == KeyEvent.KEYCODE_BACK && languageOverlay?.isShowing == true && languageOverlay?.failed == false) return true
        return super.onKeyDown(keyCode, event)
    }

    /** Settings › Translate Button: the mic key opens Translate instead. */
    /** Translate is offered only when the user enabled it AND this build has an engine. */
    private fun translationOn() = preferences.translationEnabled && translator.isAvailable
    private fun translateKeyOn() = preferences.translateKey && translationOn()
    /** Tools Key: only without the bar under the keys (and not in short landscape, which has no room). */
    private fun toolsKeyOn(shortLand: Boolean) = preferences.toolsKey && !preferences.keysBelowKeyboard && !shortLand

    /** The ⋮ key's glass bar: every tool that would otherwise sit in or under the keys. */
    fun showToolsBar(@Suppress("UNUSED_PARAMETER") key: KeyDefinition?) {
        val kv = keyboardView ?: return
        openMenu?.dismiss()
        com.jboard.keyboard.view.ToolsBar.dismissAll()
        val bar = com.jboard.keyboard.view.ToolsBar(this, currentTheme)
        for (id in preferences.toolbarTools) addTool(bar, id)
        // Inside the keyboard (over the prediction bar), never over the app's text field.
        bar.show(rootLayout?.takeIf { it.width > 0 } ?: kv)
    }

    /** One tool of Settings › Toolbar (ToolCatalog id); tools that can't be used here are left out. */
    private fun addTool(bar: com.jboard.keyboard.view.ToolsBar, id: String) {
        when (id) {
            "text_edit" -> {
                bar.tool("ic_t_left", tr("Text Editing")) { showTextEditPanel() }
                return
            }
            "numpad" -> {
                bar.tool("ic_t_page_down", tr("Numpad"), keepOpen = false, active = { currentMode == KeyboardMode.NUMPAD }) { toggleNumpad() }
                return
            }
        }
        val item = com.jboard.keyboard.view.ToolCatalog.byId(id) ?: return
        when (id) {
            "globe" -> if (preferences.enabledLanguages.size > 1) bar.tool(item.icon, tr("Next Keyboard")) { onLanguageSwitch() }
            "emoji" -> bar.tool(item.icon, tr("Emoji")) { showEmojiPicker() }
            "dictation" -> if (preferences.dictationEnabled) bar.tool(item.icon, tr("Dictation")) { toggleDictation() }
            "translate" -> if (translationOn()) bar.tool(item.icon, tr("Translate")) { if (translateActive) endTranslate() else startTranslate() }
            "clipboard" -> if (preferences.clipboardHistoryEnabled) bar.tool(item.icon, tr("Clipboard")) { showClipboardDrawer() }
            "float" -> bar.tool(item.icon, tr(if (preferences.floatingKeyboard) "Dock Keyboard" else "Floating Keyboard")) { toggleFloating() }
            "settings" -> bar.tool(item.icon, tr("Keyboard Settings…")) { openSettings() }
            "autocorrect" -> bar.tool(item.icon, tr(item.label), keepOpen = true, active = { preferences.autocorrectEnabled }) {
                preferences.autocorrectEnabled = !preferences.autocorrectEnabled
            }
            "incognito" -> bar.tool(item.icon, tr(item.label), keepOpen = true, active = { isIncognito() }) {
                toggleIncognito()
            }
            else -> bar.tool(item.icon, tr(item.label), keepOpen = true) { runEditTool(id) }
        }
    }

    /** Editing tools of the ⋮ bar: arrows, word / page jumps, cut, copy, paste, select. */
    fun runEditTool(id: String) {
        val ic = currentInputConnection ?: return
        if (isComposing()) resetComposition(commit = true)
        wordBuffer.clear(); currentWordTouches.clear()
        fun key(code: Int, ctrl: Boolean = false) {
            val meta = if (ctrl) KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON else 0
            val now = android.os.SystemClock.uptimeMillis()
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta))
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, meta))
        }
        when (id) {
            "undo" -> { undoRedo(redo = false); return }
            "redo" -> { undoRedo(redo = true); return }
            "cut" -> ic.performContextMenuAction(android.R.id.cut)
            "copy" -> ic.performContextMenuAction(android.R.id.copy)
            "paste" -> ic.performContextMenuAction(android.R.id.paste)
            "select_all" -> ic.performContextMenuAction(android.R.id.selectAll)
            "select_word" -> {
                val (a, _, _) = selectionNow() ?: return
                val before = ic.getTextBeforeCursor(64, 0)?.toString().orEmpty()
                val after = ic.getTextAfterCursor(64, 0)?.toString().orEmpty()
                fun w(c: Char) = c.isLetterOrDigit() || c == '\'' || c == '’' || c == '_'
                var start = a - before.takeLastWhile(::w).length
                var end = a + after.takeWhile(::w).length
                // Between words: take the word before the cursor.
                if (start == end) { val prev = before.trimEnd(); end = a - (before.length - prev.length); start = end - prev.takeLastWhile(::w).length }
                if (end > start) ic.setSelection(start, end)
            }
            "left" -> key(KeyEvent.KEYCODE_DPAD_LEFT)
            "right" -> key(KeyEvent.KEYCODE_DPAD_RIGHT)
            "up" -> key(KeyEvent.KEYCODE_DPAD_UP)
            "down" -> key(KeyEvent.KEYCODE_DPAD_DOWN)
            "word_left" -> key(KeyEvent.KEYCODE_DPAD_LEFT, ctrl = true)
            "word_right" -> key(KeyEvent.KEYCODE_DPAD_RIGHT, ctrl = true)
            "page_up" -> key(KeyEvent.KEYCODE_PAGE_UP)
            "page_down" -> key(KeyEvent.KEYCODE_PAGE_DOWN)
            "text_start" -> if (selectionNow() != null) ic.setSelection(0, 0) else key(KeyEvent.KEYCODE_MOVE_HOME, ctrl = true)
            "text_end" -> selectionNow()?.let { ic.setSelection(it.third, it.third) } ?: key(KeyEvent.KEYCODE_MOVE_END, ctrl = true)
            else -> return
        }
        audioHapticFeedback.performHapticFeedback(SoundType.STANDARD, preferences.hapticsEnabled, preferences.hapticsIntensity)
        mainHandler.postDelayed({ updateNextWordPredictions(); refreshAutoCapitalization() }, 40)
    }

    /** The field asked not to learn (private tabs), or Incognito is on. */
    private var fieldNoLearning = false
    /** Incognito turned off from the tools bar in a field that asked for it. */
    private var fieldIncognitoOff = false
    fun isIncognito() = preferences.incognitoMode || (preferences.autoIncognito && fieldNoLearning && !fieldIncognitoOff)
    private fun applyIncognito() {
        dictionaryEngine.incognito = isIncognito() || isPasswordField
        suggestionStripView?.incognito = isIncognito()
        syncTopBarActiveStates()
    }

    private fun toggleIncognito() {
        if (isIncognito()) {
            if (preferences.incognitoMode) preferences.incognitoMode = false
            // Still on because this field asked for it: off for this field only.
            if (isIncognito()) fieldIncognitoOff = true
        } else {
            fieldIncognitoOff = false
            preferences.incognitoMode = true
        }
        applyIncognito()
    }

    private fun toggleFloating() {
        preferences.floatingKeyboard = !preferences.floatingKeyboard
        configureWindowTranslucency(window?.window)
        expandSoftInputWindow(rootFrame)
        updateKeyboardLayout()
        applyCurrentTheme()
    }
    private fun micSlotShown() = translateKeyOn() || (preferences.dictationEnabled && preferences.showMicKey)

    /** Translate mode (keyboard menu › Translate): a glass card replaces the prediction bar while in use. */
    fun startTranslate() {
        if (!translationOn()) return
        showMainKeyboard()
        val panel = translatePanel ?: com.jboard.keyboard.view.TranslatePanelView(this, currentTheme).also { p ->
            p.onClose = { endTranslate() }
            p.onSwap = { setTranslateLanguages(translateTo, translateFrom) }
            p.onInsert = { insertTranslation() }
            p.onPickLanguage = { target, anchor -> pickTranslateLanguage(target, anchor) }
            p.canPaste = { clipboardText()?.isNotBlank() == true }
            p.onPaste = {
                clipboardText()?.takeIf { it.isNotBlank() }?.let { t ->
                    p.setSource(t.take(TRANSLATE_MAX_CHARS)); retranslate(immediate = true)
                }
            }
            val index = rootLayout?.indexOfChild(suggestionStripView)?.takeIf { it >= 0 }?.plus(1) ?: 0
            rootLayout?.addView(p, index, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            translatePanel = p
        }
        translateActive = true
        panel.clear()
        panel.applyTheme(currentTheme.forPanels())
        // Start from the app language (App Language in Settings), whichever it is; with
        // the app in English, from the language the keyboard is typing in.
        val global = preferences.appLanguage.takeIf { it != "system" }?.let { com.jboard.keyboard.i18n.I18n.resolve(it) }
        val (from, to) = com.jboard.keyboard.translate.TranslateLanguages.defaults(
            preferences.translationSourceLang, preferences.translationTargetChoice, global,
            com.jboard.keyboard.i18n.I18n.current, currentLanguage.localeCode)
        setTranslateLanguages(from, to)
        suggestionStripView?.visibility = View.GONE
        panel.visibility = View.VISIBLE
        updateKeyboardLayout()
    }

    fun endTranslate() {
        translateActive = false
        translateJob?.cancel()
        translatePanel?.visibility = View.GONE
        updateTopBarVisibility()
        updateKeyboardLayout()
        updateNextWordPredictions()
    }

    private fun setTranslateLanguages(from: String, to: String) {
        translateFrom = from; translateTo = to
        translatePanel?.setLanguages(from, to)
        translateReady = false
        val name = com.jboard.keyboard.translate.TranslateLanguages.name(if (from == "en") to else from)
        translateJob?.cancel()
        translateJob = translateScope.launch {
            // Only show tr("Downloading…") if the packs aren't on the phone yet (takes a moment).
            val hint = launch { kotlinx.coroutines.delay(350); translatePanel?.showDownloading(name) }
            try {
                translator.prepare(from, to)
                hint.cancel()
                translateReady = true
                translatePanel?.showTranslation("")
                retranslate(immediate = true)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                hint.cancel()
                translatePanel?.showError(if (e is IllegalArgumentException) e.message ?: tr("Not supported") else tr("Offline build: online downloads are disabled"))
            }
        }
    }

    private fun retranslate(immediate: Boolean = false) {
        val panel = translatePanel ?: return
        if (!translateReady) return
        val text = panel.sourceText
        translateJob?.cancel()
        if (text.isBlank()) { panel.showTranslation(""); return }
        translateJob = translateScope.launch {
            if (!immediate) kotlinx.coroutines.delay(220)
            try {
                val out = translator.translate(text.trim(), translateFrom, translateTo)
                translatePanel?.showTranslation(out)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (_: Exception) { translatePanel?.showError(tr("Couldn't translate this.")) }
        }
    }

    /** Text on the clipboard (for Translate's Paste), or null. */
    private fun clipboardText(): String? {
        if (isIncognito() || isPasswordField) return null
        return try {
            val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            val clip = cm.primaryClip ?: return null
            val desc = cm.primaryClipDescription ?: clip.description
            val extras = desc?.extras
            if (extras != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    extras.getBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, false)) return null
                if (extras.getBoolean(ClipboardManagerHelper.EXTRA_IS_SENSITIVE_COMPAT, false)) return null
            }
            clip.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        } catch (_: Exception) { null }
    }

    private fun insertTranslation() {
        val panel = translatePanel ?: return
        val out = panel.translationText.trim()
        if (out.isEmpty()) return
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        val lead = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
        ic.commitText("$lead$out ", 1)
        panel.clear()
    }

    private fun pickTranslateLanguage(target: Boolean, anchor: View) {
        val root = rootFrame ?: return
        val current = if (target) translateTo else translateFrom
        val menu = JboardContextMenu(this, currentTheme)
        val codes = (listOf(current) + com.jboard.keyboard.translate.TranslateLanguages.codes).distinct().take(12)
        for (c in codes) menu.item(com.jboard.keyboard.translate.TranslateLanguages.name(c), selected = c == current) {
            if (target) { preferences.translationTargetLang = c; setTranslateLanguages(translateFrom, c) }
            else setTranslateLanguages(c, translateTo)
        }
        val loc = IntArray(2); anchor.getLocationInWindow(loc)
        val rl = IntArray(2); root.getLocationInWindow(rl)
        openMenu?.dismiss()
        openMenu = menu
        menu.show(root, (loc[0] - rl[0]).toFloat(), (loc[1] - rl[1] + anchor.height).toFloat(), widthDp = 220, below = true)
    }

    private fun currentSentence(): String {
        val before = try { currentInputConnection?.getTextBeforeCursor(300, 0)?.toString() ?: "" } catch (_: Exception) { "" }
        val cut = before.indexOfLast { it == '.' || it == '!' || it == '?' || it == '\n' }
        return before.substring(cut + 1).trimStart()
    }

    private fun openSettings() {
        try {
            startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {}
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {}
    }

    /** Set while the permission screen is up; dictation starts when the keyboard is back. */
    private var dictationAfterPermission = false

    private fun requestAudioPermission() {
        val intent = Intent(this, DictationPermissionActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        dictationAfterPermission = true
        DictationPermissionActivity.onPermissionResult = { granted ->
            if (!granted) dictationAfterPermission = false
        }
        startActivity(intent)
    }

    /** Shows a short message in the prediction bar for a few seconds. */
    private fun showStripMessage(message: String) {
        suggestionStripView?.setDictationStatus(message)
        mainHandler.removeCallbacks(clearStripMessage)
        mainHandler.postDelayed(clearStripMessage, 4500)
    }

    private val clearStripMessage = Runnable {
        if (!voiceDictationEngine.isDictationActive) suggestionStripView?.setDictationStatus(null)
    }

    private fun toggleDictation() {
        if (!preferences.dictationEnabled) return
        if (voiceDictationEngine.isDictationActive) {
            voiceDictationEngine.stopListening()
            setDictationUi(false)
        } else if (!voiceDictationEngine.hasAudioPermission()) {
            requestAudioPermission()
        } else {
            startDictation()
        }
    }

    internal fun voiceLocaleFor(language: LanguageLayout = currentLanguage): String = when (language) {
        LanguageLayout.QWERTY -> VoiceDictationEngine.LOCALE_EN_US
        LanguageLayout.VIETNAMESE -> VoiceDictationEngine.LOCALE_VI_VN
        LanguageLayout.KOREAN -> VoiceDictationEngine.LOCALE_KO_KR
        else -> VoiceDictationEngine.normalizeLocale(language.localeCode)
    }

    private fun startDictation() {
        showMainKeyboard()
        voiceDictationEngine.startListening(voiceLocaleFor(currentLanguage))
        if (voiceDictationEngine.isDictationActive) {
            keyboardView?.dictationActive = true
            syncTopBarActiveStates()
        }
    }

    private fun setDictationUi(active: Boolean) {
        if (!active) liveDictation.stop()
        keyboardView?.dictationActive = active
        suggestionStripView?.micActive = active
        suggestionStripView?.setDictationStatus(if (active) "Listening…" else null)
        syncTopBarActiveStates()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        checkClipRunnables.forEach { mainHandler.removeCallbacks(it) }
        com.jboard.keyboard.view.JboardContextMenu.dismissAll()
        com.jboard.keyboard.view.ToolsBar.dismissAll()
        // Battery: never keep the mic / dictation restart loop alive once hidden.
        if (voiceDictationEngine.isDictationActive) voiceDictationEngine.stopListening()
        if (!dictationAfterPermission) setDictationUi(false)
        openMenu?.dismiss()
        if (emojiSearchActive) endEmojiSearch(relayout = false)
        if (clipboardEditActive) endClipboardEdit(reopenDrawer = false)
        if (translateActive) endTranslate()
        if (isComposing()) resetComposition(commit = true)
        wtDescribeActive = false
        writingToolsView?.close()
        accentBarActive = false
        loupeActive = false
        suggestionStripView?.showAccentBar(null, -1)
        suggestionStripView?.showLoupe(null)
        keyPopupOverlayView?.hideCursorLoupe()
        keyboardView?.cancelPendingTouchWork()
        blurBackdrop.hide()
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        com.jboard.keyboard.view.JboardContextMenu.dismissAll()
        com.jboard.keyboard.view.ToolsBar.dismissAll()
        blurBackdrop.hide()
    }

    override fun onDestroy() {
        getSharedPreferences("jboard_prefs", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(prefListener)
        mainHandler.removeCallbacksAndMessages(null)
        clipboardHelper.stopListening()
        voiceDictationEngine.destroy()
        audioHapticFeedback.release()
        blurBackdrop.hide()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) blurListener?.let { l ->
            try { getSystemService(WindowManager::class.java)?.removeCrossWindowBlurEnabledListener(l) } catch (_: Throwable) {}
        }
        if (running?.get() === this) running = null
        suggestionGeneration.incrementAndGet()
        suggestionExecutor.shutdownNow()
        try {
            if (!suggestionExecutor.awaitTermination(200, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                Log.w(tag, "suggestionExecutor did not terminate within 200ms")
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        translateScope.cancel()
        if (::dictionaryEngine.isInitialized) {
            dictionaryEngine.externalCoreHandle = 0L
            dictionaryEngine.close()
        }
        translator.close()
        if (coreHandle != 0L) {
            JboardCore.unregisterActiveHandle(coreHandle)
            JboardCore.destroy(coreHandle)
            coreHandle = 0L
        }
        super.onDestroy()
    }
}
