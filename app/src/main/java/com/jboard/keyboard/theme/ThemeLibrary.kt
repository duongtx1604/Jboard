package com.jboard.keyboard.theme

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/**
 * The keyboard's look: a keyboard type ([ThemeCatalog]) and a colour set ([ColorSets]), picked
 * apart from each other. A type brings its own values for the few settings in [MANAGED]; the
 * user's values are kept and come back with Jboard's own type. Everything else, the number row
 * included, stays as the user set it.
 */
object ThemeLibrary {
    const val KEY_THEME = "keyboard_theme"
    const val KEY_BASE = "keyboard_theme_base"
    /** The user's background picture is kept but not shown while a colour set is in use. */
    const val KEY_HIDE_PICTURE = "background_hidden"

    /** Settings a keyboard type may set, with their kind. */
    val MANAGED: Map<String, Char> = mapOf(
        "show_comma_key" to 'b', "show_period_key" to 'b', "top_corner_radius_dp" to 'i', "side_padding_dp" to 'i'
    )

    /** 2.4.0 names, still in backups and share links. */
    private val RENAMED = mapOf("samsung" to "classic", "gboard" to "rounded")

    private fun prefs(context: Context): SharedPreferences = context.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)
    private fun storedId(context: Context): String? = prefs(context).getString(KEY_THEME, null)?.let { RENAMED[it] ?: it }

    fun activeId(context: Context): String = ThemeCatalog.find(context, storedId(context))?.id ?: ThemeCatalog.DEFAULT_ID

    /** The keyboard type in use, or null for Jboard's own. */
    fun active(context: Context): ThemeSpec? =
        storedId(context)?.let { ThemeCatalog.find(context, it) }?.takeIf { it.model != null }

    fun activeModel(context: Context): KeyboardModel? = active(context)?.model

    /** Colours come from a type or a colour set, so tints, glass and the Colour Editor don't apply. */
    fun isThemed(context: Context): Boolean = active(context) != null || ColorSets.active(context) != null

    /** What a change replaced, for [undo]. */
    class Before internal constructor(internal val values: Map<String, Any?>)

    private val ALL_KEYS = MANAGED.keys + listOf(KEY_THEME, KEY_BASE, KEY_HIDE_PICTURE, ColorSets.KEY_ACTIVE, ColorSets.KEY_MINE)

    fun snapshot(context: Context): Before = prefs(context).all.let { all -> Before(ALL_KEYS.associateWith { all[it] }) }

    fun undo(context: Context, before: Before) {
        val e = prefs(context).edit()
        for ((k, v) in before.values) when (v) {
            is Boolean -> e.putBoolean(k, v)
            is Int -> e.putInt(k, v)
            is Float -> e.putFloat(k, v)
            is String -> e.putString(k, v)
            else -> e.remove(k)
        }
        e.apply()
    }

    /** Switches the keyboard type; the colour set stays. */
    fun applyType(context: Context, id: String): Before? {
        val spec = ThemeCatalog.find(context, id) ?: return null
        val before = snapshot(context)
        if (spec.id == activeId(context)) return before
        val p = prefs(context)
        val onJboard = active(context) == null
        val base = if (onJboard) capture(p) else parse(p.getString(KEY_BASE, null))
        val e = p.edit()
        if (spec.model == null) {
            write(e, base)
            e.remove(KEY_THEME).remove(KEY_BASE)
        } else {
            // From the user's own values, then the type's: nothing of the previous type stays.
            write(e, JSONObject(base.toString()).apply { for ((k, v) in spec.settings) put(k, v) })
            e.putString(KEY_THEME, spec.id).putString(KEY_BASE, base.toString())
        }
        e.putBoolean(KEY_HIDE_PICTURE, spec.model != null || ColorSets.active(context) != null)
        e.apply()
        return before
    }

    /** Switches the colours; the keyboard type stays. [id] null = the type's default colours. */
    fun applyColors(context: Context, id: String?): Before {
        val before = snapshot(context)
        val set = ColorSets.find(context, id)
        val e = prefs(context).edit()
        if (set == null) e.remove(ColorSets.KEY_ACTIVE) else e.putString(ColorSets.KEY_ACTIVE, set.id)
        e.putBoolean(KEY_HIDE_PICTURE, set != null || active(context) != null)
        e.apply()
        return before
    }

    /**
     * 2.4.0 themes also changed the number row, key height, glass and tints. Gives those back
     * from the saved copy and renames the theme. Does nothing after the first time.
     */
    fun migrate(p: SharedPreferences) {
        val new = RENAMED[p.getString(KEY_THEME, null) ?: return] ?: return
        val base = parse(p.getString(KEY_BASE, null))
        val e = p.edit().putString(KEY_THEME, new).putBoolean(KEY_HIDE_PICTURE, true)
        write(e, base, mapOf("show_number_row" to 'b', "long_press_numbers" to 'b', "symbol_hints" to 'b', "keyboard_height_factor" to 'f',
            "glass_background" to 'b', "appearance_custom" to 'b', "blue_accents" to 'b'))
        e.putString(KEY_BASE, JSONObject().apply { for (k in MANAGED.keys) base.opt(k)?.let { put(k, it) } }.toString())
        e.apply()
    }

    private fun parse(s: String?): JSONObject = try { JSONObject(s ?: "{}") } catch (_: Exception) { JSONObject() }

    private fun capture(p: SharedPreferences): JSONObject = JSONObject().apply {
        val all = p.all
        for (k in MANAGED.keys) all[k]?.let { put(k, it) }
    }

    /** Sets every key to its value in [o]; one that isn't there goes back to its default. */
    private fun write(e: SharedPreferences.Editor, o: JSONObject, keys: Map<String, Char> = MANAGED) {
        for ((k, t) in keys) {
            val v = o.opt(k)
            when {
                t == 'b' && v is Boolean -> e.putBoolean(k, v)
                t == 'i' && v is Number -> e.putInt(k, v.toInt())
                t == 'f' && v is Number && v.toFloat().isFinite() -> e.putFloat(k, v.toFloat())
                else -> e.remove(k)
            }
        }
    }
}
