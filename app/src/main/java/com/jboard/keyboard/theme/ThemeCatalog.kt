package com.jboard.keyboard.theme

import android.content.Context
import android.graphics.Color
import org.json.JSONObject

/** One theme in the Theme Store. [light] / [dark] are null only for Jboard's own look. */
data class ThemeSpec(
    val id: String,
    val name: String,
    val summary: String,
    val model: KeyboardModel?,
    val light: ThemeColors?,
    val dark: ThemeColors?,
    /** Keyboard settings this theme starts with (see [ThemeLibrary.MANAGED]). */
    val settings: Map<String, Any>
) {
    fun colors(isDark: Boolean): ThemeColors = (if (isDark) dark else light) ?: if (isDark) ThemeColors.Dark else ThemeColors.Light
}

/** Every theme that ships in the app: `assets/themes/catalog.json`. Nothing is downloaded. */
object ThemeCatalog {
    const val DEFAULT_ID = "jboard"
    private const val ASSET = "themes/catalog.json"

    @Volatile private var loaded: List<ThemeSpec>? = null

    fun all(context: Context): List<ThemeSpec> = loaded ?: synchronized(this) {
        loaded ?: (try {
            parse(context.assets.open(ASSET).bufferedReader().use { it.readText() })
        } catch (e: Exception) {
            android.util.Log.e("ThemeCatalog", "The theme catalog can't be read", e)
            listOf(ThemeSpec(DEFAULT_ID, "Jboard", "", null, null, null, emptyMap()))
        }).also { loaded = it }
    }

    fun find(context: Context, id: String?): ThemeSpec? = all(context).firstOrNull { it.id == id }

    /** Strict: a theme with a missing colour or an unknown model is an error, not a half-drawn keyboard. */
    fun parse(json: String): List<ThemeSpec> {
        val arr = JSONObject(json).getJSONArray("themes")
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val id = o.getString("id")
            val modelId = o.optString("model").takeIf { it.isNotEmpty() }
            val model = KeyboardModel.byId(modelId)
            require(modelId == null || model != null) { "$id: unknown model $modelId" }
            val settings = LinkedHashMap<String, Any>()
            o.optJSONObject("settings")?.let { s -> for (k in s.keys()) settings[k] = s.get(k) }
            ThemeSpec(
                id = id, name = o.getString("name"), summary = o.optString("summary"), model = model,
                light = o.optJSONObject("light")?.let { colors(it, false) },
                dark = o.optJSONObject("dark")?.let { colors(it, true) },
                settings = settings
            ).also { require(model == null || (it.light != null && it.dark != null)) { "$id: needs light and dark colours" } }
        }
    }

    private fun colors(o: JSONObject, dark: Boolean): ThemeColors {
        fun c(k: String) = Color.parseColor(o.getString(k))
        val key = c("key"); val text = c("text"); val function = c("function"); val functionText = c("functionText")
        return (if (dark) ThemeColors.Dark else ThemeColors.Light).copy(
            keyboardBackground = c("background"),
            keyBackground = key,
            keyBackgroundPressed = c("keyPressed"),
            keyShadow = c("shadow"),
            modifierKeyBackground = function,
            modifierKeyBackgroundPressed = c("functionPressed"),
            textPrimary = text,
            textSecondary = c("hint"),
            accentBlue = c("accent"),
            returnKeyBlue = function,
            returnKeyText = functionText,
            suggestionStripBackground = c("strip"),
            suggestionStripText = text,
            suggestionAutocorrectBackground = key,
            popupBackground = c("popup"),
            gestureTrailColor = ColorMath.withAlpha(c("accent"), 0x88),
            panelHighlight = Color.TRANSPARENT,
            bottomIcon = text,
            separator = c("divider"),
            modifierText = functionText,
            shiftActive = c("shiftActive"),
            suggestionHighlight = c("suggestion"),
            toolDisc = c("toolDisc")
        )
    }
}
