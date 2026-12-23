package com.jboard.keyboard.theme

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/**
 * Applies store themes. A theme brings its own values for a few keyboard settings ([MANAGED]);
 * the user's values from before are kept and come back with Jboard's own look, so trying themes
 * never loses a setting, and theme B looks the same whether or not theme A came first.
 */
object ThemeLibrary {
    const val KEY_THEME = "keyboard_theme"
    const val KEY_BASE = "keyboard_theme_base"

    /** Settings a theme may set, with their type. Everything else is left alone. */
    val MANAGED: Map<String, Char> = mapOf(
        "show_number_row" to 'b', "long_press_numbers" to 'b', "symbol_hints" to 'b',
        "show_comma_key" to 'b', "show_period_key" to 'b',
        "keyboard_height_factor" to 'f', "top_corner_radius_dp" to 'i', "side_padding_dp" to 'i',
        "glass_background" to 'b', "appearance_custom" to 'b', "blue_accents" to 'b', "background_hidden" to 'b'
    )

    private fun prefs(context: Context): SharedPreferences = context.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)

    fun activeId(context: Context): String = ThemeCatalog.find(context, prefs(context).getString(KEY_THEME, null))?.id ?: ThemeCatalog.DEFAULT_ID

    /** The store theme in use, or null for Jboard's own look. */
    fun active(context: Context): ThemeSpec? {
        val id = prefs(context).getString(KEY_THEME, null) ?: return null
        return ThemeCatalog.find(context, id)?.takeIf { it.model != null || it.light != null }
    }

    fun activeModel(context: Context): KeyboardModel? = active(context)?.model

    /** What [apply] replaced, for [undo]. */
    class Before internal constructor(internal val theme: String?, internal val base: String?, internal val values: JSONObject)

    fun apply(context: Context, id: String): Before? {
        val spec = ThemeCatalog.find(context, id) ?: return null
        val p = prefs(context)
        val before = Before(p.getString(KEY_THEME, null), p.getString(KEY_BASE, null), capture(p))
        val onJboard = active(context) == null
        val e = p.edit()
        if (spec.id == ThemeCatalog.DEFAULT_ID) {
            if (!onJboard) write(e, before.base?.let { parse(it) } ?: JSONObject())
            e.remove(KEY_THEME).remove(KEY_BASE)
        } else {
            val base = if (onJboard) before.values else before.base?.let { parse(it) } ?: JSONObject()
            // Start from the user's own values, then the theme's: nothing of a previous theme stays.
            write(e, JSONObject(base.toString()).apply { for ((k, v) in spec.settings) put(k, v) })
            e.putString(KEY_THEME, spec.id).putString(KEY_BASE, base.toString())
        }
        e.apply()
        return before
    }

    fun undo(context: Context, before: Before) {
        val e = prefs(context).edit()
        write(e, before.values)
        if (before.theme == null) e.remove(KEY_THEME) else e.putString(KEY_THEME, before.theme)
        if (before.base == null) e.remove(KEY_BASE) else e.putString(KEY_BASE, before.base)
        e.apply()
    }

    private fun parse(s: String): JSONObject = try { JSONObject(s) } catch (_: Exception) { JSONObject() }

    private fun capture(p: SharedPreferences): JSONObject = JSONObject().apply {
        val all = p.all
        for (k in MANAGED.keys) all[k]?.let { put(k, if (it is Float) it.toDouble() else it) }
    }

    /** Sets every managed setting to its value in [o]; one that isn't there goes back to its default. */
    private fun write(e: SharedPreferences.Editor, o: JSONObject) {
        for ((k, t) in MANAGED) {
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
