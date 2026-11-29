package org.iosclone.keyboard.service

import android.content.Context
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodSubtype
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.iosclone.keyboard.audio.AudioHapticFeedback
import org.iosclone.keyboard.audio.SoundType
import org.iosclone.keyboard.clipboard.ClipboardManagerHelper
import org.iosclone.keyboard.dictation.DictationOverlayView
import org.iosclone.keyboard.dictation.DictationPermissionActivity
import org.iosclone.keyboard.dictation.VoiceDictationEngine
import org.iosclone.keyboard.dictionary.DictionaryEngine
import org.iosclone.keyboard.dictionary.Trie
import org.iosclone.keyboard.layout.KeyDefinition
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardLayout
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.layout.OneHandedMode
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.settings.SettingsActivity
import org.iosclone.keyboard.theme.KeyboardTheme
import org.iosclone.keyboard.theme.ThemeColors
import org.iosclone.keyboard.translate.InlineTranslator
import org.iosclone.keyboard.translate.TranslationEngine
import org.iosclone.keyboard.view.ClipboardDrawerView
import org.iosclone.keyboard.view.EmojiPickerView
import org.iosclone.keyboard.view.IOSKeyboardView
import org.iosclone.keyboard.view.SuggestionStripView
import org.iosclone.keyboard.view.TranslationBarView
import org.iosclone.keyboard.writingtools.WritingToolsBottomSheet

class IOSInputMethodService : InputMethodService(), KeyboardActionListener {

    private val tag = "IOSInputMethodService"
    private val bottomGapDrawable = BottomGapDrawable()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val locationBuf = IntArray(2)
    private val screenBuf = IntArray(2)
    private var gapRetryPending = false
    /**
     * Whether the system allows cross-window blur (Android 12+). Battery Saver and the
     * "Remove animations" accessibility switch turn it off, in which case the keyboard
     * falls back to the solid canvas so text stays readable.
     */
    private var crossWindowBlurAvailable = false
    private var lastLoggedOverlap = Int.MIN_VALUE
    private var lastLoggedBelowWindow = Int.MIN_VALUE
    private var lastLoggedContentBottom = Int.MIN_VALUE
    private lateinit var preferences: KeyboardPreferences
    private lateinit var themeResolver: KeyboardTheme
    private lateinit var audioHapticFeedback: AudioHapticFeedback
    private lateinit var dictionaryEngine: DictionaryEngine
    private lateinit var clipboardHelper: ClipboardManagerHelper
    private lateinit var translationEngine: TranslationEngine
    private lateinit var inlineTranslator: InlineTranslator
    private lateinit var voiceDictationEngine: VoiceDictationEngine

    // Views
    private var rootFrame: FrameLayout? = null
    private var rootLayout: LinearLayout? = null
    private var keyPopupOverlayView: org.iosclone.keyboard.view.KeyPopupOverlayView? = null
    private var suggestionStripView: SuggestionStripView? = null
    private var translationBarView: TranslationBarView? = null
    private var contentContainer: FrameLayout? = null
    private var keyboardView: IOSKeyboardView? = null
    private var emojiPickerView: EmojiPickerView? = null
    private var clipboardDrawerView: ClipboardDrawerView? = null
    private var dictationOverlayView: DictationOverlayView? = null
    private var spellingCalloutView: org.iosclone.keyboard.view.IOSSpellingCalloutView? = null

    // State
    private var currentMode = KeyboardMode.LOWERCASE

    /** Whether the current text field is suitable for auto-capitalization (no passwords/URIs/e-mails). */
    private var autoCapEligibleField = false
    private var currentLanguage = LanguageLayout.QWERTY
    private var oneHandedMode = OneHandedMode.NORMAL
    private var currentTheme: ThemeColors = ThemeColors.Light

    private val wordBuffer = StringBuilder()
    private val currentWordTouches = mutableListOf<org.iosclone.keyboard.dictionary.TouchPoint>()
    private var lastShiftPressTime = 0L
    private var lastSpacePressTime = 0L
    private var returnActionId = EditorInfo.IME_ACTION_NONE
    private var returnActionLabel = "return"

    override fun onCreate() {
        super.onCreate()
        preferences = KeyboardPreferences(this)
        themeResolver = KeyboardTheme(this)
        audioHapticFeedback = AudioHapticFeedback(this)
        dictionaryEngine = DictionaryEngine(this)
        clipboardHelper = ClipboardManagerHelper(this)
        translationEngine = TranslationEngine()
        inlineTranslator = InlineTranslator(translationEngine)
        voiceDictationEngine = VoiceDictationEngine(this)

        currentLanguage = preferences.activeLanguage
        dictionaryEngine.setLanguage(currentLanguage)

        org.iosclone.keyboard.settings.UpdateJobService.sync(this)
        clipboardHelper.startListening()
        clipboardHelper.onNewClipAvailable = { clip ->
            Handler(Looper.getMainLooper()).post {
                if (preferences.clipboardAutoSuggest) {
                    suggestionStripView?.showQuickPaste(clip)
                }
            }
        }

        // Voice Dictation callbacks
        voiceDictationEngine.onTextRecognized = { spokenText ->
            currentInputConnection?.commitText(spokenText + " ", 1)
            dictationOverlayView?.setPartialText("")
            updateNextWordPredictions()
        }
        voiceDictationEngine.onPartialTextRecognized = { partial ->
            dictationOverlayView?.setPartialText(partial)
        }
        voiceDictationEngine.onCommandRecognized = { command ->
            when (command) {
                VoiceDictationEngine.VoiceCommand.DELETE_LAST_WORD -> {
                    val ic = currentInputConnection
                    val before = ic?.getTextBeforeCursor(50, 0)?.toString() ?: ""
                    val lastWord = before.trimEnd().substringAfterLast(' ', "")
                    if (lastWord.isNotEmpty()) {
                        ic?.deleteSurroundingText(lastWord.length + 1, 0)
                    }
                }
                VoiceDictationEngine.VoiceCommand.SELECT_ALL -> {
                    currentInputConnection?.performContextMenuAction(android.R.id.selectAll)
                }
                VoiceDictationEngine.VoiceCommand.CLEAR_ALL -> {
                    currentInputConnection?.performContextMenuAction(android.R.id.selectAll)
                    currentInputConnection?.commitText("", 1)
                }
                VoiceDictationEngine.VoiceCommand.NEW_LINE -> {
                    currentInputConnection?.commitText("\n", 1)
                }
                VoiceDictationEngine.VoiceCommand.NEW_PARAGRAPH -> {
                    currentInputConnection?.commitText("\n\n", 1)
                }
                VoiceDictationEngine.VoiceCommand.STOP -> {
                    voiceDictationEngine.stopListening()
                    suggestionStripView?.setDictationStatus(null)
                }
            }
        }
        voiceDictationEngine.onPartialTextRecognized = { partial ->
            suggestionStripView?.setDictationStatus("🎙 $partial")
        }
        voiceDictationEngine.onStatusChanged = { status ->
            if (voiceDictationEngine.isDictationActive) {
                suggestionStripView?.setDictationStatus(status)
            }
        }
        voiceDictationEngine.onPermissionNeeded = {
            requestAudioPermission()
        }
        voiceDictationEngine.onDictationStateChanged = { listening ->
            if (!listening) {
                suggestionStripView?.setDictationStatus(null)
            }
        }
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
        win.setBackgroundDrawable(bottomGapDrawable)
        win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            win.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Real "Liquid Glass": hardware-accelerated window BACKGROUND blur (Android 12+).
            // The blur is clipped to the window background drawable (BottomGapDrawable),
            // which paints only the keyboard region — unlike FLAG_BLUR_BEHIND, which would
            // blur the entire app behind the now full-screen IME window.
            try {
                win.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                win.windowManager.addCrossWindowBlurEnabledListener(
                    java.util.concurrent.Executor { runnable -> mainHandler.post(runnable) },
                    java.util.function.Consumer<Boolean> { enabled ->
                        crossWindowBlurAvailable = enabled
                        applyLiquidGlassWindowEffects()
                    }
                )
            } catch (_: Throwable) {}
        }
        applyLiquidGlassWindowEffects()
    }

    /** True when the frosted glass effect should render (pref on + Android 12+ + system blur available). */
    private fun isLiquidGlassActive(): Boolean =
        preferences.backgroundBlurEnabled &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            crossWindowBlurAvailable

    /** Glass canvas: the theme canvas colour at a translucency that lets the blur show through. */
    private fun glassCanvasColor(): Int =
        ColorUtils.setAlphaComponent(currentTheme.keyboardBackground, 205)

    /** Applies or removes the window background blur and repaints canvas translucency accordingly. */
    private fun applyLiquidGlassWindowEffects() {
        val win = window?.window ?: return
        val active = isLiquidGlassActive()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                // ~32dp radius ≈ the "frosted glass" density Google recommends (80px on a 2.6x screen)
                win.setBackgroundBlurRadius(if (active) (resources.displayMetrics.density * 32).toInt() else 0)
            } catch (_: Throwable) {}
        }
        applyCurrentTheme()
    }

    @Suppress("DEPRECATION")
    private fun applySystemBarColors() {
        val win = window?.window ?: return
        // Opaque so the navigation-bar area cannot read as a see-through gap.
        // With Liquid Glass active the same translucent glass tint is used instead,
        // because the background blur keeps the strip frosted and readable.
        val bg = if (isLiquidGlassActive()) glassCanvasColor() else opaqueBackground()
        bottomGapDrawable.color = bg
        // Pre-Android 15: the system draws the nav bar outside our window, so tint it.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            win.navigationBarColor = bg
        }
        WindowInsetsControllerCompat(win, win.decorView).isAppearanceLightNavigationBars = !currentTheme.isDark
    }

    override fun onCreateInputView(): View {
        configureWindowTranslucency(window?.window)
        currentTheme = themeResolver.resolveTheme(preferences.themeMode)

        val density = resources.displayMetrics.density

        val frame = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        rootFrame = frame

        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            isHapticFeedbackEnabled = true
            isSoundEffectsEnabled = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        }
        frame.addView(rootLayout)

        keyPopupOverlayView = org.iosclone.keyboard.view.KeyPopupOverlayView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setTheme(currentTheme)
        }
        frame.addView(keyPopupOverlayView)

        // 1. Suggestion Strip
        suggestionStripView = SuggestionStripView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (44 * density).toInt()
            )
            onCandidateSelected = { candidate -> commitCandidate(candidate) }
            onQuickPasteSelected = { pasteText ->
                currentInputConnection?.commitText(pasteText, 1)
                showQuickPaste(null)
            }
            onWritingToolsRequested = {
                val parent = rootFrame ?: rootLayout ?: this
                val textBefore = currentInputConnection?.getTextBeforeCursor(300, 0)?.toString() ?: ""
                val selectedText = currentInputConnection?.getSelectedText(0)?.toString() ?: ""
                val textToProcess = if (selectedText.isNotBlank()) selectedText else textBefore.takeLast(160).trim()

                if (preferences.geminiApiKey.isBlank()) {
                    val isReminder = preferences.writingToolsSetupDeclined
                    org.iosclone.keyboard.writingtools.WritingToolsSetupSheet(
                        context = this@IOSInputMethodService,
                        theme = currentTheme,
                        preferences = preferences
                    ) {
                        openWritingToolsSheet(parent, textToProcess, selectedText)
                    }.show(parent, isReminder = isReminder)
                } else {
                    openWritingToolsSheet(parent, textToProcess, selectedText)
                }
            }
        }
        spellingCalloutView = org.iosclone.keyboard.view.IOSSpellingCalloutView(this)
        rootLayout?.addView(suggestionStripView)

        // 2. Translation Bar (collapsible)
        translationBarView = TranslationBarView(this).apply {
            visibility = View.GONE
            setLanguages(inlineTranslator.sourceLang, inlineTranslator.targetLang)
            onSwapLanguages = {
                val temp = inlineTranslator.sourceLang
                inlineTranslator.sourceLang = inlineTranslator.targetLang
                inlineTranslator.targetLang = temp
                setLanguages(inlineTranslator.sourceLang, inlineTranslator.targetLang)
                inlineTranslator.onTextChanged(wordBuffer.toString())
            }
            onInsertClicked = { previewText ->
                if (previewText.isNotEmpty()) {
                    currentInputConnection?.commitText(previewText, 1)
                }
            }
            onCloseClicked = {
                visibility = View.GONE
            }
        }
        rootLayout?.addView(translationBarView)

        inlineTranslator.onTranslationResult = { translated ->
            translationBarView?.setTranslationPreview(translated)
        }

        // 3. Content Container (Switches between Main Keyboard, Emoji, Clipboard, Dictation)
        contentContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        // 4. Main Keyboard View
        keyboardView = IOSKeyboardView(this).apply {
            actionListener = this@IOSInputMethodService
            audioHapticFeedback = this@IOSInputMethodService.audioHapticFeedback
            preferences = this@IOSInputMethodService.preferences
            popupOverlay = keyPopupOverlayView
            isHapticFeedbackEnabled = true
            isSoundEffectsEnabled = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        contentContainer?.addView(keyboardView)

        // 5. Emoji Picker View
        emojiPickerView = EmojiPickerView(this).apply {
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                (260 * density).toInt()
            )
            onEmojiSelected = { emoji ->
                // Normal tap: ALWAYS standard text emoji across all apps!
                currentInputConnection?.commitText(emoji, 1)
            }
            onEmojiLarpRequested = { emoji ->
                // Long-press "Larp?": commits authentic Apple iOS PNG sticker or copies to clipboard
                val handled = org.iosclone.keyboard.emoji.EmojiStickerHelper.commitEmojiSticker(
                    this@IOSInputMethodService,
                    currentInputConnection,
                    currentInputEditorInfo,
                    emoji
                )
                if (!handled) {
                    val copied = org.iosclone.keyboard.emoji.EmojiStickerHelper.copyStickerToClipboard(
                        this@IOSInputMethodService,
                        emoji
                    )
                    if (copied) {
                        android.widget.Toast.makeText(
                            this@IOSInputMethodService,
                            "🍎 iOS Emoji sticker copied to clipboard! Paste anywhere",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            onBackspaceClicked = {
                onDelete()
            }
            onBackToAlphaClicked = {
                showMainKeyboard()
            }
            onGlobeClicked = {
                showMainKeyboard()
                keyboardView?.showLanguageContextMenu()
            }
            onDictationClicked = {
                onKey(KeyDefinition(code = -11, label = "🎙", keyType = KeyType.DICTATION, weight = 1.0f))
            }
        }
        contentContainer?.addView(emojiPickerView)

        // 6. Clipboard Drawer View
        clipboardDrawerView = ClipboardDrawerView(this).apply {
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                (260 * density).toInt()
            )
            bindHelper(clipboardHelper)
            onClipSelected = { text ->
                currentInputConnection?.commitText(text, 1)
                showMainKeyboard()
            }
            onCloseRequested = {
                showMainKeyboard()
            }
        }
        contentContainer?.addView(clipboardDrawerView)

        // 7. Dictation Overlay View
        dictationOverlayView = DictationOverlayView(this).apply {
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                (240 * density).toInt()
            )
            onDoneClicked = {
                voiceDictationEngine.stopListening()
                visibility = View.GONE
                keyboardView?.visibility = View.VISIBLE
            }
            onRetryClicked = {
                if (voiceDictationEngine.hasAudioPermission()) {
                    startDictationMode()
                } else {
                    requestAudioPermission()
                }
            }
        }
        contentContainer?.addView(dictationOverlayView)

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
        val winParams = win.attributes
        if (winParams.height != ViewGroup.LayoutParams.MATCH_PARENT) {
            winParams.height = ViewGroup.LayoutParams.MATCH_PARENT
            win.attributes = winParams
        }
        if (inputView == null) return
        // In non-fullscreen mode the input area and our input view expand to the whole
        // window and sit at its bottom; in fullscreen mode they stay wrap-content so the
        // extracted-text area can coexist above. See setInputView and the framework's
        // internal input_method layout.
        val layoutHeight =
            if (isFullscreenMode) ViewGroup.LayoutParams.WRAP_CONTENT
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

    override fun onComputeInsets(outInsets: InputMethodService.Insets) {
        super.onComputeInsets(outInsets)
        // The window now covers the whole screen (see expandSoftInputWindow); apps must
        // still be told that only the region below the keyboard content is occupied, and
        // only that region may intercept touches, so taps above the keyboard reach the
        // app and adjust-resize apps only shrink by the visible keyboard height.
        val content = rootLayout ?: return
        if (!content.isAttachedToWindow || content.height == 0) return
        content.getLocationInWindow(locationBuf)
        val visibleTop = locationBuf[1].coerceAtLeast(0)
        val visibleBottom = visibleTop + content.height
        outInsets.contentTopInsets = visibleTop
        outInsets.visibleTopInsets = visibleTop
        if (content.isShown) {
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
            outInsets.touchableRegion.set(0, visibleTop, content.width, visibleBottom)
        }
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        wordBuffer.clear()
        currentWordTouches.clear()
        suggestionStripView?.clearSuggestions()
        spellingCalloutView?.dismiss()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)

        rootFrame?.post { updateBottomGap() }

        // Determine return key label & action
        val imeAction = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        returnActionId = imeAction
        returnActionLabel = when (imeAction) {
            EditorInfo.IME_ACTION_GO -> "go"
            EditorInfo.IME_ACTION_SEARCH -> "search"
            EditorInfo.IME_ACTION_SEND -> "send"
            EditorInfo.IME_ACTION_NEXT -> "next"
            EditorInfo.IME_ACTION_DONE -> "done"
            else -> "return"
        }

        // Auto capitalization
        val inputType = info?.inputType ?: 0
        val isCapSentences = (inputType and EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES) != 0
        val isCapWords = (inputType and EditorInfo.TYPE_TEXT_FLAG_CAP_WORDS) != 0
        val isCapCharacters = (inputType and EditorInfo.TYPE_TEXT_FLAG_CAP_CHARACTERS) != 0

        // Auto-capitalization only makes sense in free-text fields; never in passwords,
        // URIs or e-mail addresses where capitals are wrong or meaningless.
        val inputClass = inputType and EditorInfo.TYPE_MASK_CLASS
        val inputVariation = inputType and EditorInfo.TYPE_MASK_VARIATION
        val noCapVariation = inputVariation == EditorInfo.TYPE_TEXT_VARIATION_URI ||
            inputVariation == EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            inputVariation == EditorInfo.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
            inputVariation == EditorInfo.TYPE_TEXT_VARIATION_PASSWORD ||
            inputVariation == EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            inputVariation == EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        autoCapEligibleField = inputClass == EditorInfo.TYPE_CLASS_TEXT && !noCapVariation
        val autoCapWanted = preferences.autoCapitalizationEnabled && autoCapEligibleField

        val textBeforeCursor = try {
            currentInputConnection?.getTextBeforeCursor(48, 0)?.toString()
        } catch (e: Exception) {
            null
        }

        currentMode = when {
            isCapCharacters -> KeyboardMode.CAPS_LOCK
            isCapWords -> KeyboardMode.UPPERCASE
            // Capitalize when the cursor sits at the start of a field or of a sentence
            isCapSentences || autoCapWanted ->
                if (isAtSentenceStart(textBeforeCursor)) KeyboardMode.UPPERCASE else KeyboardMode.LOWERCASE
            else -> KeyboardMode.LOWERCASE
        }

        currentTheme = themeResolver.resolveTheme(preferences.themeMode)
        applyCurrentTheme()
        updateKeyboardLayout()
        showMainKeyboard()
        updateNextWordPredictions()
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)

        // When user taps on a word or moves cursor without active typing in progress
        if (newSelStart == newSelEnd && wordBuffer.isEmpty()) {
            checkCursorWordForSuggestions()
            // Cursor moved: keep the shift state in sync with the sentence position
            refreshAutoCapitalization()
        } else {
            spellingCalloutView?.dismiss()
        }
    }

    private fun checkCursorWordForSuggestions() {
        try {
            val ic = currentInputConnection ?: return
            val textBefore = ic.getTextBeforeCursor(40, 0)?.toString() ?: ""
            val textAfter = ic.getTextAfterCursor(40, 0)?.toString() ?: ""

            val wordBefore = textBefore.takeLastWhile { it.isLetter() || it == '\'' }
            val wordAfter = textAfter.takeWhile { it.isLetter() || it == '\'' }
            val currentWord = (wordBefore + wordAfter).trim()

            if (currentWord.length >= 2) {
                val trie = dictionaryEngine.getTrie(currentLanguage)
                val isKnown = trie?.contains(currentWord.lowercase()) == true
                val undoRecord = dictionaryEngine.undoManager.shouldUndoOnDelete(textBefore)

                if (!isKnown || undoRecord != null) {
                    val suggestions = dictionaryEngine.getFuzzySuggestions(currentWord, limit = 3)
                    if (suggestions.isNotEmpty() || undoRecord != null) {
                        val anchor = rootLayout ?: rootFrame ?: return
                        if (!anchor.isAttachedToWindow || anchor.windowToken == null) return
                        spellingCalloutView?.showCallout(
                            anchorView = anchor,
                            word = currentWord,
                            candidates = suggestions,
                            revertOption = undoRecord?.originalTyped,
                            theme = currentTheme,
                            onCandidateSelected = { chosen ->
                                ic.deleteSurroundingText(wordBefore.length, wordAfter.length)
                                ic.commitText(chosen, 1)
                                dictionaryEngine.onWordCommitted(chosen)
                                spellingCalloutView?.dismiss()
                                updateNextWordPredictions()
                            },
                            onNeverAutocorrect = { ignored ->
                                dictionaryEngine.undoManager.ignoreWordPermanently(ignored)
                                dictionaryEngine.onWordCommitted(ignored)
                                spellingCalloutView?.dismiss()
                                updateNextWordPredictions()
                            }
                        )
                        return
                    }
                }
            }
            spellingCalloutView?.dismiss()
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

        frame.getLocationOnScreen(screenBuf)
        val contentScreenBottom = screenBuf[1] + frame.height
        decor.getLocationOnScreen(screenBuf)
        val decorScreenBottom = screenBuf[1] + decor.height
        val screenBottom = realScreenHeight()

        // Navigation-bar inset as observed inside our window (0 when the system keeps
        // the navigation bar outside of the IME window).
        val navInset = ViewCompat.getRootWindowInsets(decor)
            ?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0

        // 1. Pad only the part of our view that really sits under the system nav area.
        val overlap = (contentScreenBottom - (screenBottom - navInset)).coerceIn(0, navInset)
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
        // 2b. The frosted glass region spans the whole keyboard content (rounded top).
        val contentTopInWindow = locationBuf[1]
        if (bottomGapDrawable.glassTop != contentTopInWindow) {
            bottomGapDrawable.glassTop = contentTopInWindow
            bottomGapDrawable.invalidateSelf()
        }

        // 3. Diagnostics (issue #1): log the measured geometry whenever it changes.
        //    Capture with: adb logcat -s IOSInputMethodService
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
        val density = resources.displayMetrics.density
        val topRadius = 24f * density
        // Liquid Glass: translucent canvas when the system blur is active, solid otherwise
        val canvasColor = if (isLiquidGlassActive()) glassCanvasColor() else currentTheme.keyboardBackground
        val radii = floatArrayOf(
            topRadius, topRadius, // top-left
            topRadius, topRadius, // top-right
            0f, 0f,               // bottom-right
            0f, 0f                // bottom-left
        )
        rootLayout?.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = radii
            setColor(canvasColor)
            setStroke(0, Color.TRANSPARENT)
        }
        // The window background drawable carries the same tint over the whole keyboard
        // region (including the navigation-bar strip), and the system background blur
        // is clipped to exactly that shape.
        bottomGapDrawable.glassCornerRadius = 24f * density
        bottomGapDrawable.glassColor = canvasColor
        rootLayout?.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height + (topRadius * 2).toInt(), topRadius)
            }
        }
        rootLayout?.clipToOutline = true
        applySystemBarColors()

        keyboardView?.applyTheme(currentTheme)
        suggestionStripView?.applyTheme(currentTheme)
        translationBarView?.applyTheme(currentTheme)
        emojiPickerView?.applyTheme(currentTheme)
        clipboardDrawerView?.applyTheme(currentTheme)
        dictationOverlayView?.applyTheme(currentTheme)
        keyPopupOverlayView?.setTheme(currentTheme)
    }

    private fun updateKeyboardLayout() {
        val layout = KeyboardLayoutFactory.createLayout(
            language = currentLanguage,
            mode = currentMode,
            oneHandedMode = oneHandedMode,
            returnKeyLabel = returnActionLabel,
            showNumberRow = preferences.showNumberRow,
            showPeriodKey = preferences.showPeriodKey
        )
        keyboardView?.layout = layout
    }

    private fun showMainKeyboard() {
        keyboardView?.visibility = View.VISIBLE
        emojiPickerView?.visibility = View.GONE
        clipboardDrawerView?.visibility = View.GONE
        dictationOverlayView?.visibility = View.GONE
        suggestionStripView?.visibility = View.VISIBLE
    }

    private fun showEmojiPicker() {
        keyboardView?.visibility = View.GONE
        clipboardDrawerView?.visibility = View.GONE
        dictationOverlayView?.visibility = View.GONE
        emojiPickerView?.visibility = View.VISIBLE
    }

    private fun showClipboardDrawer() {
        keyboardView?.visibility = View.GONE
        emojiPickerView?.visibility = View.GONE
        dictationOverlayView?.visibility = View.GONE
        clipboardDrawerView?.refreshClips()
        clipboardDrawerView?.visibility = View.VISIBLE
    }

    // KeyboardActionListener Callbacks

    override fun onKey(key: KeyDefinition) {
        val ic = currentInputConnection ?: return
        spellingCalloutView?.dismiss()

        when (key.keyType) {
            KeyType.SPACE -> {
                val now = System.currentTimeMillis()
                // Double tap space for period
                if (preferences.doubleSpacePeriodEnabled && (now - lastSpacePressTime < 350) && wordBuffer.isEmpty()) {
                    ic.deleteSurroundingText(1, 0)
                    ic.commitText(". ", 1)
                    lastSpacePressTime = 0
                    currentMode = KeyboardMode.UPPERCASE
                    updateKeyboardLayout()
                    updateNextWordPredictions()
                    return
                }
                lastSpacePressTime = now

                val textBefore = ic.getTextBeforeCursor(100, 0)?.toString() ?: ""
                val previousWords = extractPreviousWords(textBefore)

                // Check Autocorrect on space
                if (preferences.autocorrectEnabled && wordBuffer.isNotEmpty()) {
                    val typed = wordBuffer.toString()
                    val keyMatrix = keyboardView?.layout?.keyMatrix
                    val result = dictionaryEngine.getSuggestions(
                        rawInput = typed,
                        previousWords = previousWords,
                        autocorrectEnabled = true,
                        touchPoints = currentWordTouches,
                        keyMatrix = keyMatrix
                    )
                    if (result.isAutocorrectCandidate && result.centerCandidate.isNotEmpty() && !result.centerCandidate.equals(typed, ignoreCase = true)) {
                        // If the corrected word begins a sentence, capitalize it like the layout would
                        val replacement =
                            if (isAtSentenceStart(textBefore.dropLast(typed.length)))
                                result.centerCandidate.replaceFirstChar { if (it == 'ß') 'ẞ' else it.uppercaseChar() }
                            else
                                result.centerCandidate
                        // Replace misspelled word with autocorrect candidate!
                        ic.deleteSurroundingText(typed.length, 0)
                        ic.commitText(replacement + " ", 1)
                        dictionaryEngine.undoManager.recordReplacement(typed, replacement)
                        dictionaryEngine.onWordCommitted(replacement, previousWords.lastOrNull())
                        wordBuffer.clear()
                        currentWordTouches.clear()
                        updateNextWordPredictions()
                        refreshAutoCapitalization()
                        return
                    }
                }

                if (wordBuffer.isNotEmpty()) {
                    val typed = wordBuffer.toString()
                    dictionaryEngine.onWordCommitted(typed, previousWords.lastOrNull())
                }
                ic.commitText(" ", 1)
                wordBuffer.clear()
                currentWordTouches.clear()
                updateNextWordPredictions()
                refreshAutoCapitalization()
            }

            KeyType.RETURN -> {
                if (returnActionId != EditorInfo.IME_ACTION_NONE && returnActionId != EditorInfo.IME_ACTION_UNSPECIFIED) {
                    ic.performEditorAction(returnActionId)
                } else {
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                }
                wordBuffer.clear()
                currentWordTouches.clear()
                suggestionStripView?.clearSuggestions()
                // After a newline the next sentence usually begins; re-check once the
                // newline has been committed to the editor.
                keyboardView?.post { refreshAutoCapitalization() }
            }

            KeyType.DICTATION -> {
                if (voiceDictationEngine.isDictationActive) {
                    voiceDictationEngine.stopListening()
                    suggestionStripView?.setDictationStatus(null)
                } else {
                    if (!voiceDictationEngine.hasAudioPermission()) {
                        requestAudioPermission()
                    } else {
                        startDictationMode()
                    }
                }
            }

            else -> {}
        }
    }

    override fun onText(text: String, touchX: Float, touchY: Float) {
        if (voiceDictationEngine.isDictationActive) {
            voiceDictationEngine.stopListening()
            suggestionStripView?.setDictationStatus(null)
        }
        val ic = currentInputConnection ?: return
        spellingCalloutView?.dismiss()
        ic.commitText(text, 1)

        if (text.length == 1 && (text[0].isLetter() || text[0] == '\'')) {
            if (touchX >= 0f && touchY >= 0f) {
                currentWordTouches.add(org.iosclone.keyboard.dictionary.TouchPoint(text[0], touchX, touchY))
            }
            wordBuffer.append(text)
            updateSuggestions()
            inlineTranslator.onTextChanged(wordBuffer.toString())

            // Revert uppercase back to lowercase after typing a letter (unless CAPS_LOCK)
            if (currentMode == KeyboardMode.UPPERCASE) {
                currentMode = KeyboardMode.LOWERCASE
                updateKeyboardLayout()
            }
        } else {
            wordBuffer.clear()
            currentWordTouches.clear()
            updateNextWordPredictions()
        }
    }

    override fun onDelete() {
        if (voiceDictationEngine.isDictationActive) {
            voiceDictationEngine.stopListening()
            suggestionStripView?.setDictationStatus(null)
        }
        val ic = currentInputConnection ?: return
        spellingCalloutView?.dismiss()
        val textBefore = ic.getTextBeforeCursor(100, 0)?.toString() ?: ""

        // Signature iOS feature: Undo Autocorrect on immediate backspace!
        val undoRecord = dictionaryEngine.undoManager.shouldUndoOnDelete(textBefore)
        if (undoRecord != null) {
            val replacedWithSpace = undoRecord.autocorrectedTo + " "
            val len = if (textBefore.endsWith(replacedWithSpace)) replacedWithSpace.length else undoRecord.autocorrectedTo.length
            ic.deleteSurroundingText(len, 0)
            ic.commitText(undoRecord.originalTyped, 1)
            wordBuffer.clear()
            currentWordTouches.clear()
            wordBuffer.append(undoRecord.originalTyped)
            updateSuggestions()
            return
        }

        ic.deleteSurroundingText(1, 0)

        if (currentWordTouches.isNotEmpty()) {
            currentWordTouches.removeAt(currentWordTouches.size - 1)
        }

        if (wordBuffer.isNotEmpty()) {
            wordBuffer.deleteCharAt(wordBuffer.length - 1)
            updateSuggestions()
            inlineTranslator.onTextChanged(wordBuffer.toString())
        } else {
            updateNextWordPredictions()
        }
    }

    override fun onShiftToggle() {
        val now = System.currentTimeMillis()
        currentMode = when (currentMode) {
            KeyboardMode.LOWERCASE -> KeyboardMode.UPPERCASE
            KeyboardMode.UPPERCASE -> {
                if (now - lastShiftPressTime < 300) {
                    KeyboardMode.CAPS_LOCK
                } else {
                    KeyboardMode.LOWERCASE
                }
            }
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
    private fun refreshAutoCapitalization() {
        if (currentMode == KeyboardMode.CAPS_LOCK ||
            currentMode == KeyboardMode.NUMERIC ||
            currentMode == KeyboardMode.SYMBOL
        ) return
        val wanted = preferences.autoCapitalizationEnabled && autoCapEligibleField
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
        currentMode = mode
        updateKeyboardLayout()
    }

    override fun onLanguageSwitch() {
        keyboardView?.showLanguageContextMenu()
    }

    override fun onLanguageSelected(language: LanguageLayout) {
        currentLanguage = language
        preferences.activeLanguage = currentLanguage
        dictionaryEngine.setLanguage(currentLanguage)
        updateKeyboardLayout()
    }

    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype?) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        // Follow the subtype selected in the system input settings (e.g. the German
        // IME subtype) instead of only switching via the in-keyboard language menu.
        val locale = newSubtype?.locale?.takeIf { it.isNotBlank() } ?: return
        val layout = LanguageLayout.fromLocale(locale)
        if (layout != currentLanguage) {
            onLanguageSelected(layout)
        }
    }

    override fun onOneHandedModeChange(oneHandedMode: OneHandedMode) {
        this.oneHandedMode = oneHandedMode
        updateKeyboardLayout()
    }

    override fun onEmojiPickerRequested() {
        showEmojiPicker()
    }

    override fun onCursorMoved(deltaSteps: Int) {
        val ic = currentInputConnection ?: return
        val textBefore = ic.getTextBeforeCursor(100, 0) ?: ""
        val textAfter = ic.getTextAfterCursor(100, 0) ?: ""
        val currentPos = textBefore.length
        val targetPos = (currentPos + deltaSteps).coerceIn(0, currentPos + textAfter.length)

        if (targetPos != currentPos) {
            ic.setSelection(targetPos, targetPos)
            audioHapticFeedback.performHapticFeedback(SoundType.STANDARD, preferences.hapticsEnabled, preferences.hapticsIntensity)
        }
    }

    override fun onGlideTypingCompleted(candidates: List<String>) {
        if (candidates.isEmpty()) return
        val topWord = candidates.first()
        val ic = currentInputConnection ?: return
        val isSymbolOrNumeric = (currentMode == KeyboardMode.NUMERIC || currentMode == KeyboardMode.SYMBOL)
        if (isSymbolOrNumeric) {
            ic.commitText(topWord, 1)
        } else {
            ic.commitText(topWord + " ", 1)
            val textBefore = ic.getTextBeforeCursor(100, 0)?.toString() ?: ""
            val previousWords = extractPreviousWords(textBefore)
            dictionaryEngine.onWordCommitted(topWord, previousWords.dropLast(1).lastOrNull())
        }
        wordBuffer.clear()
        currentWordTouches.clear()
        updateNextWordPredictions()
    }

    override fun getDictionaryTrie(): Trie? {
        return dictionaryEngine.getTrie(currentLanguage)
    }

    private fun commitCandidate(candidate: String) {
        val ic = currentInputConnection ?: return
        if (wordBuffer.isNotEmpty()) {
            ic.deleteSurroundingText(wordBuffer.length, 0)
        }
        ic.commitText(candidate + " ", 1)
        val textBefore = ic.getTextBeforeCursor(100, 0)?.toString() ?: ""
        val previousWords = extractPreviousWords(textBefore)
        dictionaryEngine.onWordCommitted(candidate, previousWords.dropLast(1).lastOrNull())
        wordBuffer.clear()
        currentWordTouches.clear()
        updateNextWordPredictions()
    }

    private fun updateSuggestions() {
        if (!preferences.predictiveTextEnabled || wordBuffer.isEmpty()) {
            updateNextWordPredictions()
            return
        }
        val ic = currentInputConnection ?: return
        val textBefore = ic.getTextBeforeCursor(100, 0)?.toString() ?: ""
        val previousWords = extractPreviousWords(textBefore)
        val keyMatrix = keyboardView?.layout?.keyMatrix
        val result = dictionaryEngine.getSuggestions(
            rawInput = wordBuffer.toString(),
            previousWords = previousWords,
            autocorrectEnabled = preferences.autocorrectEnabled,
            touchPoints = currentWordTouches,
            keyMatrix = keyMatrix
        )
        suggestionStripView?.setSuggestions(result)
    }

    private fun updateNextWordPredictions() {
        if (!preferences.predictiveTextEnabled) {
            suggestionStripView?.clearSuggestions()
            return
        }
        val ic = currentInputConnection ?: return
        val textBefore = ic.getTextBeforeCursor(100, 0)?.toString() ?: ""
        val previousWords = extractPreviousWords(textBefore)
        if (previousWords.isNotEmpty()) {
            val nextResult = dictionaryEngine.getSuggestions(
                rawInput = "",
                previousWords = previousWords,
                autocorrectEnabled = preferences.autocorrectEnabled
            )
            suggestionStripView?.setSuggestions(nextResult)
        } else {
            suggestionStripView?.clearSuggestions()
        }
    }

    private fun extractPreviousWords(text: String): List<String> {
        return text.split(Regex("[^a-zA-Z'0-9]+"))
            .filter { it.isNotBlank() }
            .takeLast(4)
    }

    private fun requestAudioPermission() {
        val intent = Intent(this, DictationPermissionActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        DictationPermissionActivity.onPermissionResult = { granted ->
            if (granted) {
                Handler(Looper.getMainLooper()).post {
                    startDictationMode()
                }
            }
        }
        startActivity(intent)
    }

    private fun startDictationMode() {
        showMainKeyboard()
        suggestionStripView?.setDictationStatus("🎙 Listening…")
        voiceDictationEngine.startListening(currentLanguage.localeCode)
    }

    private fun openWritingToolsSheet(parent: ViewGroup, textToProcess: String, selectedText: String) {
        WritingToolsBottomSheet(
            context = this@IOSInputMethodService,
            theme = currentTheme,
            currentText = textToProcess
        ) { replacement ->
            if (selectedText.isNotBlank()) {
                currentInputConnection?.commitText(replacement, 1)
            } else if (textToProcess.isNotEmpty()) {
                currentInputConnection?.deleteSurroundingText(textToProcess.length, 0)
                currentInputConnection?.commitText(replacement, 1)
            }
            wordBuffer.clear()
            updateNextWordPredictions()
        }.show(parent)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        // Battery: never keep the mic / continuous-dictation restart loop alive
        // once the keyboard is hidden.
        if (voiceDictationEngine.isDictationActive) {
            voiceDictationEngine.stopListening()
            dictationOverlayView?.visibility = View.GONE
            keyboardView?.visibility = View.VISIBLE
        }
        keyboardView?.cancelPendingTouchWork()
    }

    override fun onDestroy() {
        clipboardHelper.stopListening()
        voiceDictationEngine.destroy()
        audioHapticFeedback.release()
        super.onDestroy()
    }
}
