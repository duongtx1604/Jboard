package com.jboard.keyboard.settings

/**
 * The 4 configurable corner button slots in the top suggestion bar:
 * `[LEFT_OUTER] [LEFT_INNER]  [ suggestion 1 | suggestion 2 | suggestion 3 ]  [RIGHT_INNER] [RIGHT_OUTER]`
 */
enum class TopBarSlot(
    val index: Int,
    val prefKey: String,
    val label: String,
    val shortLabel: String,
    val defaultAction: String
) {
    LEFT_OUTER(
        index = 0,
        prefKey = "top_bar_slot_left_outer",
        label = "Left Outer",
        shortLabel = "L1",
        defaultAction = TopBarSlotCatalog.ACTION_DICTATION
    ),
    LEFT_INNER(
        index = 1,
        prefKey = "top_bar_slot_left_inner",
        label = "Left Inner",
        shortLabel = "L2",
        defaultAction = TopBarSlotCatalog.ACTION_NONE
    ),
    RIGHT_INNER(
        index = 2,
        prefKey = "top_bar_slot_right_inner",
        label = "Right Inner",
        shortLabel = "R1",
        defaultAction = TopBarSlotCatalog.ACTION_NONE
    ),
    RIGHT_OUTER(
        index = 3,
        prefKey = "top_bar_slot_right_outer",
        label = "Right Outer",
        shortLabel = "R2",
        defaultAction = TopBarSlotCatalog.ACTION_CLIPBOARD
    );

    companion object {
        fun fromIndex(index: Int): TopBarSlot? = entries.getOrNull(index)
    }
}

/**
 * Catalog of the 4 top-bar corner slots and all 18 assignable actions (`none` + 17 quick actions).
 */
object TopBarSlotCatalog {
    const val SLOT_COUNT = 4

    const val LEFT_OUTER = 0
    const val LEFT_INNER = 1
    const val RIGHT_INNER = 2
    const val RIGHT_OUTER = 3

    const val ACTION_NONE = "none"
    const val ACTION_DICTATION = "dictation"
    const val ACTION_CLIPBOARD = "clipboard"
    const val ACTION_TOOLS = "tools"
    const val ACTION_EMOJI = "emoji"
    const val ACTION_TEXT_EDIT = "text_edit"
    const val ACTION_NUMPAD = "numpad"
    const val ACTION_UNDO = "undo"
    const val ACTION_REDO = "redo"
    const val ACTION_INCOGNITO = "incognito"
    const val ACTION_ONE_HANDED = "one_handed"
    const val ACTION_FLOATING = "floating"
    const val ACTION_LANGUAGE = "language"
    const val ACTION_SETTINGS = "settings"
    const val ACTION_HIDE = "hide"
    const val ACTION_SELECT_ALL = "select_all"
    const val ACTION_PASTE = "paste"
    const val ACTION_COPY = "copy"

    data class ActionSpec(
        val id: String,
        val label: String,
        val subtitle: String,
        val drawableName: String?
    )

    val SLOTS: List<TopBarSlot> = TopBarSlot.entries

    val ACTIONS: List<ActionSpec> = listOf(
        ActionSpec(
            id = ACTION_NONE,
            label = "None",
            subtitle = "Leave this corner slot empty",
            drawableName = null
        ),
        ActionSpec(
            id = ACTION_DICTATION,
            label = "Voice Dictation",
            subtitle = "Start or stop offline voice typing",
            drawableName = "ic_dictation"
        ),
        ActionSpec(
            id = ACTION_CLIPBOARD,
            label = "Clipboard",
            subtitle = "Open recent and pinned clipboard items",
            drawableName = "ic_clipboard"
        ),
        ActionSpec(
            id = ACTION_TOOLS,
            label = "Tools Menu",
            subtitle = "Open the quick tools drawer",
            drawableName = "ic_more_vert"
        ),
        ActionSpec(
            id = ACTION_EMOJI,
            label = "Emoji",
            subtitle = "Switch to the emoji picker",
            drawableName = "ic_emoji"
        ),
        ActionSpec(
            id = ACTION_TEXT_EDIT,
            label = "Text Editing",
            subtitle = "Open cursor arrows and selection controls",
            drawableName = "ic_text_doc"
        ),
        ActionSpec(
            id = ACTION_NUMPAD,
            label = "Number Pad",
            subtitle = "Switch to the dedicated number pad",
            drawableName = "ic_number"
        ),
        ActionSpec(
            id = ACTION_UNDO,
            label = "Undo",
            subtitle = "Undo the last text edit",
            drawableName = "ic_undo"
        ),
        ActionSpec(
            id = ACTION_REDO,
            label = "Redo",
            subtitle = "Redo the last undone edit",
            drawableName = "ic_t_redo"
        ),
        ActionSpec(
            id = ACTION_INCOGNITO,
            label = "Incognito",
            subtitle = "Pause learning new words and history",
            drawableName = "ic_t_incognito"
        ),
        ActionSpec(
            id = ACTION_ONE_HANDED,
            label = "One-Handed Mode",
            subtitle = "Toggle docked one-handed layout",
            drawableName = "ic_onehand_right"
        ),
        ActionSpec(
            id = ACTION_FLOATING,
            label = "Floating Keyboard",
            subtitle = "Toggle draggable floating keyboard",
            drawableName = "ic_float"
        ),
        ActionSpec(
            id = ACTION_LANGUAGE,
            label = "Switch Language",
            subtitle = "Tap to cycle languages, hold for menu",
            drawableName = "ic_globe"
        ),
        ActionSpec(
            id = ACTION_SETTINGS,
            label = "Keyboard Settings",
            subtitle = "Open Jboard settings",
            drawableName = "ic_settings"
        ),
        ActionSpec(
            id = ACTION_HIDE,
            label = "Hide Keyboard",
            subtitle = "Dismiss the keyboard",
            drawableName = "ic_t_down"
        ),
        ActionSpec(
            id = ACTION_SELECT_ALL,
            label = "Select All",
            subtitle = "Select all text in the current field",
            drawableName = "ic_t_select_all"
        ),
        ActionSpec(
            id = ACTION_PASTE,
            label = "Paste",
            subtitle = "Paste directly from the clipboard",
            drawableName = "ic_t_paste"
        ),
        ActionSpec(
            id = ACTION_COPY,
            label = "Copy",
            subtitle = "Copy selected text to the clipboard",
            drawableName = "ic_copy"
        )
    )

    private val ACTION_BY_ID: Map<String, ActionSpec> = ACTIONS.associateBy { it.id }

    val ACTION_IDS: Set<String> = ACTION_BY_ID.keys

    val DEFAULT_SLOTS: List<String> = SLOTS.map { it.defaultAction }

    /** Normalizes any raw/saved action id into a valid catalog id (unknown/null becomes `"none"`). */
    fun normalizeAction(id: String?): String {
        val key = id?.trim()?.lowercase() ?: return ACTION_NONE
        return if (key in ACTION_BY_ID) key else ACTION_NONE
    }

    /** Returns the [ActionSpec] for [id], falling back to [ACTION_NONE]. */
    fun actionFor(id: String?): ActionSpec = ACTION_BY_ID[normalizeAction(id)] ?: ACTIONS.first()

    /** Returns the verified `ic_*` drawable name for [id], or null for `"none"`. */
    fun drawableNameFor(id: String?): String? = actionFor(id).drawableName

    /**
     * Assigns [newAction] into [slotIndex] while guaranteeing no two corner slots hold the same
     * non-`"none"` action: if [newAction] is already assigned to another slot, that slot receives
     * the previous action from [slotIndex] (swap).
     */
    fun assignSlotWithSwap(current: List<String>, slotIndex: Int, newAction: String): List<String> {
        val slots = MutableList(SLOT_COUNT) { i -> normalizeAction(current.getOrNull(i)) }
        if (slotIndex !in 0 until SLOT_COUNT) return slots.toList()
        val normalizedNew = normalizeAction(newAction)
        val previous = slots[slotIndex]
        if (normalizedNew == previous) return slots.toList()
        if (normalizedNew != ACTION_NONE) {
            val existingIndex = slots.indexOfFirst { it == normalizedNew }
            if (existingIndex >= 0 && existingIndex != slotIndex) {
                slots[existingIndex] = previous
            }
            for (i in 0 until SLOT_COUNT) {
                if (i != slotIndex && slots[i] == normalizedNew) {
                    slots[i] = ACTION_NONE
                }
            }
        }
        slots[slotIndex] = normalizedNew
        return slots.toList()
    }
}

/**
 * The 2 configurable buttons of the bar below the keys (and of the Emoji panel's bottom bar):
 * `[LEFT]  ···  [RIGHT]`. Each takes any [TopBarSlotCatalog] action, or [ACTION_AUTO] for the
 * built-in button (Left: Emoji, or Globe when Emoji sits in the key row; Right: nothing under the
 * keys, the mic in the Emoji panel).
 */
object BottomBarSlotCatalog {
    const val SLOT_COUNT = 2
    const val LEFT = 0
    const val RIGHT = 1

    const val ACTION_AUTO = "auto"

    val PREF_KEYS: List<String> = listOf("bottom_bar_slot_left", "bottom_bar_slot_right")

    val DEFAULT_SLOTS: List<String> = listOf(ACTION_AUTO, ACTION_AUTO)

    val AUTO_SPEC_LEFT = TopBarSlotCatalog.ActionSpec(
        id = ACTION_AUTO,
        label = "Default",
        subtitle = "Emoji, or Globe when Emoji is in the key row",
        drawableName = "ic_globe"
    )
    val AUTO_SPEC_RIGHT = TopBarSlotCatalog.ActionSpec(
        id = ACTION_AUTO,
        label = "Default",
        subtitle = "Empty below the keys, Mic in the Emoji panel",
        drawableName = "ic_dictation"
    )

    /** Actions offered for a bottom slot: Default first, then every Top Bar action. */
    fun actionsFor(slotIndex: Int): List<TopBarSlotCatalog.ActionSpec> =
        listOf(if (slotIndex == LEFT) AUTO_SPEC_LEFT else AUTO_SPEC_RIGHT) + TopBarSlotCatalog.ACTIONS

    /** Unset / unknown → [ACTION_AUTO]; otherwise a valid [TopBarSlotCatalog] id. */
    fun normalizeAction(id: String?): String {
        val key = id?.trim()?.lowercase()
        if (key.isNullOrEmpty() || key == ACTION_AUTO || key !in TopBarSlotCatalog.ACTION_IDS) return ACTION_AUTO
        return key
    }

    fun actionFor(slotIndex: Int, id: String?): TopBarSlotCatalog.ActionSpec {
        val n = normalizeAction(id)
        return if (n == ACTION_AUTO) actionsFor(slotIndex).first() else TopBarSlotCatalog.actionFor(n)
    }

    /** What the bar under the keys shows, and which of Emoji / Globe go into the key row instead. */
    data class Resolved(
        /** GLOBE / EMOJI on the left (their own keys, with the hold menu), or null. */
        val barLeftKey: com.jboard.keyboard.layout.KeyType?,
        /** Any other action on the left, or null. */
        val barLeftAction: String?,
        /** The right button's action, or null (empty). */
        val barRightAction: String?,
        val emojiInRow: Boolean,
        val globeInRow: Boolean
    )

    /**
     * Resolves the 2 slots for the bar under the keys. Whichever of Emoji / Globe the bar holds stays
     * out of the key row, and Emoji moves into the row when the bar doesn't hold it — with both slots
     * on "Default" this is exactly the classic rule (Emoji bottom-left, or Globe when Emoji is in the row).
     */
    fun resolve(
        left: String,
        right: String,
        keysBelow: Boolean,
        shortLandscape: Boolean,
        emojiInRowPref: Boolean,
        toolsKey: Boolean,
        multiLanguage: Boolean
    ): Resolved {
        val l = normalizeAction(left)
        val r = normalizeAction(right)
        val barOn = keysBelow && !shortLandscape
        val barHasEmoji = barOn && (l == TopBarSlotCatalog.ACTION_EMOJI || r == TopBarSlotCatalog.ACTION_EMOJI ||
            (l == ACTION_AUTO && !emojiInRowPref))
        val barHasGlobe = barOn && (l == TopBarSlotCatalog.ACTION_LANGUAGE || r == TopBarSlotCatalog.ACTION_LANGUAGE ||
            (l == ACTION_AUTO && emojiInRowPref))
        val emojiInRow = !toolsKey && !barHasEmoji
        val globeInRow = !toolsKey && multiLanguage && barOn && !barHasGlobe && !emojiInRow
        val barLeftKey = when {
            !keysBelow -> null
            l == TopBarSlotCatalog.ACTION_LANGUAGE -> com.jboard.keyboard.layout.KeyType.GLOBE
            l == TopBarSlotCatalog.ACTION_EMOJI -> com.jboard.keyboard.layout.KeyType.EMOJI
            l != ACTION_AUTO -> null
            // Emoji moved into the row: the globe keeps the corner (one keyboard: it opens the menu).
            emojiInRowPref -> com.jboard.keyboard.layout.KeyType.GLOBE
            else -> com.jboard.keyboard.layout.KeyType.EMOJI
        }
        val barLeftAction = l.takeIf {
            keysBelow && it != ACTION_AUTO && it != TopBarSlotCatalog.ACTION_NONE &&
                it != TopBarSlotCatalog.ACTION_LANGUAGE && it != TopBarSlotCatalog.ACTION_EMOJI
        }
        val barRightAction = r.takeIf { keysBelow && it != ACTION_AUTO && it != TopBarSlotCatalog.ACTION_NONE }
        return Resolved(barLeftKey, barLeftAction, barRightAction, emojiInRow, globeInRow)
    }

    /** Like [TopBarSlotCatalog.assignSlotWithSwap]: the same real action never sits in both slots. */
    fun assignSlotWithSwap(current: List<String>, slotIndex: Int, newAction: String): List<String> {
        val slots = MutableList(SLOT_COUNT) { i -> normalizeAction(current.getOrNull(i)) }
        if (slotIndex !in 0 until SLOT_COUNT) return slots.toList()
        val normalizedNew = normalizeAction(newAction)
        val previous = slots[slotIndex]
        if (normalizedNew == previous) return slots.toList()
        val other = 1 - slotIndex
        if (normalizedNew != ACTION_AUTO && normalizedNew != TopBarSlotCatalog.ACTION_NONE && slots[other] == normalizedNew) {
            slots[other] = previous
        }
        slots[slotIndex] = normalizedNew
        return slots.toList()
    }
}
