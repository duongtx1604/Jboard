package com.jboard.keyboard.theme

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * One colour, or a gradient of two or three. [angle] is the direction the gradient runs:
 * 0 down, 45 to the bottom right, 90 to the right, 135 to the top right.
 */
data class Fill(val colors: List<Int>, val angle: Int = 0) {
    init { require(colors.size in 1..MAX_COLORS) { "a fill has 1 to $MAX_COLORS colours" } }
    val isGradient: Boolean get() = colors.size > 1

    /** Start and end in a 1 × 1 box: x0, y0, x1, y1. */
    fun line(): FloatArray {
        val r = Math.toRadians(angle.toDouble())
        val dx = sin(r).toFloat(); val dy = cos(r).toFloat()
        val k = (abs(dx) + abs(dy)) / 2f
        return floatArrayOf(0.5f - dx * k, 0.5f - dy * k, 0.5f + dx * k, 0.5f + dy * k)
    }

    /** For a 1 × 1 box; scale it to the area with a local matrix. */
    fun unitShader(): Shader {
        val l = line()
        return LinearGradient(l[0], l[1], l[2], l[3], colors.toIntArray(), null, Shader.TileMode.CLAMP)
    }

    /** The colour at [x], [y] of the 1 × 1 box. */
    fun at(x: Float, y: Float): Int {
        if (!isGradient) return colors[0]
        val l = line()
        val dx = l[2] - l[0]; val dy = l[3] - l[1]
        val t = (((x - l[0]) * dx + (y - l[1]) * dy) / (dx * dx + dy * dy)).coerceIn(0f, 1f) * (colors.size - 1)
        val i = t.toInt().coerceAtMost(colors.size - 2)
        return blend(colors[i], colors[i + 1], t - i)
    }

    /** One colour that stands for the whole fill. */
    fun average(): Int = blend(blend(at(0.5f, 0.2f), at(0.5f, 0.8f), 0.5f), blend(at(0.2f, 0.5f), at(0.8f, 0.5f), 0.5f), 0.5f)
    fun bottom(): Int = blend(blend(at(0f, 1f), at(1f, 1f), 0.5f), at(0.5f, 1f), 0.5f)

    fun map(f: (Int) -> Int) = copy(colors = colors.map(f))
    fun fade(amount: Float) = map { ColorMath.withAlpha(it, (Color.alpha(it) * amount).roundToInt()) }

    companion object {
        const val MAX_COLORS = 3
        fun of(vararg c: Int) = Fill(c.toList())
        fun blend(a: Int, b: Int, t: Float): Int {
            fun ch(x: Int, y: Int) = (x + (y - x) * t).roundToInt()
            return Color.argb(ch(Color.alpha(a), Color.alpha(b)), ch(Color.red(a), Color.red(b)), ch(Color.green(a), Color.green(b)), ch(Color.blue(a), Color.blue(b)))
        }
    }
}

/** The colours of one side (light or dark) of a [ColorSet]. A null part follows the others. */
data class Look(
    val background: Fill,
    val keys: Fill,
    val text: Int,
    val accent: Int,
    val functionKeys: Fill? = null,
    val action: Fill? = null,
    val functionText: Int? = null,
    val hint: Int? = null,
    val barText: Int? = null,
    val popup: Int? = null,
    val trail: Int? = null,
    /** Lines of the set's drawing: in the corner, then further away. */
    val lines: Fill? = null
)

/** A colour set for any keyboard type: a light and a dark look, and how the keys are finished. */
data class ColorSet(
    val id: String,
    val name: String,
    val light: Look,
    val dark: Look,
    /** Key corners in dp, or -1 for the keyboard type's own. */
    val corners: Int = -1,
    val shadow: Boolean = true,
    val gloss: Boolean = false,
    /** A key gradient runs over the whole keyboard instead of over each key. */
    val spread: Boolean = false,
    /** 0 = solid background, 1 = almost clear (with blur behind it where the phone can). */
    val transparency: Float = 0f,
    val names: Map<String, String> = emptyMap(),
    /** The drawing behind the keys, or null for none. */
    val art: PanelArt.Kind? = null
) {
    val isCustom: Boolean get() = id.startsWith(CUSTOM_PREFIX)
    val isGradient: Boolean get() = listOf(light, dark).any { it.background.isGradient || it.keys.isGradient }

    fun look(isDark: Boolean) = if (isDark) dark else light
    fun with(isDark: Boolean, look: Look) = if (isDark) copy(dark = look) else copy(light = look)
    /** The name in the app's language. */
    fun title(): String = names[com.jboard.keyboard.i18n.I18n.current] ?: name

    fun colors(isDark: Boolean): ThemeColors {
        val l = look(isDark)
        val paper = opaque(l.background.average(), if (isDark) Color.BLACK else Color.WHITE)
        val key = l.keys.average()
        val keySolid = opaque(key, paper)
        // What the look really is, so icons and menus fit a "light" side with a dark background too.
        val dark = ColorMath.luminance(paper) < 0.22
        val base = if (dark) ThemeColors.Dark else ThemeColors.Light
        val seeThrough = Color.alpha(key) < 0xF0
        val function = l.functionKeys ?: if (seeThrough) l.keys.fade(0.55f) else l.keys.map { Fill.blend(it, ColorMath.withAlpha(paper, Color.alpha(it)), 0.5f) }
        val functionSolid = opaque(function.average(), paper)
        val functionText = l.functionText ?: readable(l.text, functionSolid)
        val action = l.action ?: Fill.of(l.accent)
        val actionSolid = opaque(action.average(), paper)
        val bar = l.barText ?: readable(l.text, paper)
        val popup = l.popup ?: keySolid
        fun pressed(c: Int, on: Int) = ColorMath.withAlpha(ColorMath.mix(c, on, 0.2f), maxOf(Color.alpha(c), 0x60))
        val panel = l.background.fade(1f - transparency.coerceIn(0f, 1f) * 0.75f)
        return base.copy(
            keyboardBackground = panel.average(),
            keyBackground = key,
            keyBackgroundPressed = pressed(key, l.text),
            // Through a see-through key the shadow would show as grey.
            keyShadow = if (!shadow) 0 else if (seeThrough) 0x0E000000 else if (dark) 0x33000000 else 0x26000000,
            modifierKeyBackground = function.average(),
            modifierKeyBackgroundPressed = pressed(function.average(), functionText),
            textPrimary = l.text,
            textSecondary = l.hint ?: ColorMath.withAlpha(l.text, 0xB4),
            accentBlue = l.accent,
            returnKeyBlue = action.average(),
            returnKeyText = readable(l.text, actionSolid),
            suggestionStripBackground = Color.TRANSPARENT,
            suggestionStripText = bar,
            suggestionAutocorrectBackground = keySolid,
            popupBackground = popup,
            gestureTrailColor = l.trail ?: ColorMath.withAlpha(l.accent, 0x88),
            panelHighlight = Color.TRANSPARENT,
            bottomIcon = bar,
            separator = ColorMath.withAlpha(bar, 0x33),
            glassKeys = gloss,
            modifierText = functionText,
            shiftActive = if (contrast(l.accent, functionSolid) >= 2.5) l.accent else functionText,
            toolDisc = ColorMath.withAlpha(bar, 0x1C),
            backgroundFill = panel.takeIf { it.isGradient },
            keyFill = l.keys.takeIf { it.isGradient },
            functionFill = function.takeIf { it.isGradient },
            actionFill = action.takeIf { it.isGradient },
            spreadKeys = spread,
            cornerDp = corners.toFloat(),
            themed = true,
            art = art?.let { PanelArt(it, l.lines ?: Fill.of(l.accent), dark) },
            actionAlways = true
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name)
        put("light", lookJson(light)); put("dark", lookJson(dark))
        put("corners", corners); put("shadow", shadow); put("gloss", gloss); put("spread", spread)
        put("transparency", (transparency * 100).roundToInt())
        art?.let { put("art", it.id) }
    }

    companion object {
        const val CUSTOM_PREFIX = "my_"
        const val MAX_NAME = 32
        const val MAX_CORNERS = 24

        fun opaque(c: Int, on: Int): Int = ColorMath.withAlpha(ColorMath.mix(on, c, Color.alpha(c) / 255f), 0xFF)

        fun contrast(a: Int, b: Int): Double {
            val x = ColorMath.luminance(a) + 0.05; val y = ColorMath.luminance(b) + 0.05
            return if (x > y) x / y else y / x
        }

        /** [wanted] if it can be read on [on], else near-black or white. */
        fun readable(wanted: Int, on: Int): Int = if (contrast(wanted, on) >= 4.5) wanted else
            listOf(0xFF151517.toInt(), 0xFFFFFFFF.toInt()).maxByOrNull { contrast(it, on) }!!

        private fun hex(c: Int) = String.format("#%08X", c)
        private fun fillJson(f: Fill) = JSONObject().put("c", JSONArray(f.colors.map { hex(it) })).put("a", f.angle)
        private fun lookJson(l: Look) = JSONObject().apply {
            put("bg", fillJson(l.background)); put("keys", fillJson(l.keys)); put("text", hex(l.text)); put("accent", hex(l.accent))
            l.functionKeys?.let { put("fn", fillJson(it)) }; l.action?.let { put("enter", fillJson(it)) }
            l.functionText?.let { put("fnText", hex(it)) }; l.hint?.let { put("hint", hex(it)) }; l.barText?.let { put("bar", hex(it)) }
            l.popup?.let { put("popup", hex(it)) }; l.trail?.let { put("trail", hex(it)) }; l.lines?.let { put("lines", fillJson(it)) }
        }

        private fun fill(o: JSONObject): Fill {
            val c = o.getJSONArray("c")
            return Fill((0 until c.length()).map { Color.parseColor(c.getString(it)) }, ((o.optInt("a") % 360) + 360) % 360)
        }
        private fun look(o: JSONObject): Look {
            fun color(k: String) = if (o.has(k)) Color.parseColor(o.getString(k)) else null
            // Letters and popups are never see-through: a set from a link can't hide them.
            fun solid(k: String) = color(k)?.let { ColorMath.withAlpha(it, 0xFF) }
            return Look(
                background = fill(o.getJSONObject("bg")).map { ColorMath.withAlpha(it, 0xFF) }, keys = fill(o.getJSONObject("keys")),
                text = requireNotNull(solid("text")), accent = requireNotNull(solid("accent")),
                functionKeys = o.optJSONObject("fn")?.let { fill(it) }, action = o.optJSONObject("enter")?.let { fill(it) },
                functionText = solid("fnText"), hint = color("hint"), barText = solid("bar"), popup = solid("popup"), trail = color("trail"),
                lines = o.optJSONObject("lines")?.let { fill(it) }
            )
        }

        /** Throws on a set that isn't complete. */
        fun fromJson(o: JSONObject): ColorSet {
            val names = LinkedHashMap<String, String>()
            o.optJSONObject("names")?.let { n -> for (k in n.keys()) names[k] = n.getString(k) }
            return ColorSet(
                id = o.getString("id"), name = o.getString("name").trim().take(MAX_NAME).also { require(it.isNotEmpty()) },
                light = look(o.getJSONObject("light")), dark = look(o.getJSONObject("dark")),
                corners = o.optInt("corners", -1).coerceIn(-1, MAX_CORNERS), shadow = o.optBoolean("shadow", true),
                gloss = o.optBoolean("gloss", false), spread = o.optBoolean("spread", false),
                transparency = (o.optInt("transparency", 0) / 100f).coerceIn(0f, 1f), names = names,
                // A drawing this version doesn't know is left out; the colours still work.
                art = PanelArt.Kind.of(o.optString("art"))
            )
        }

        /** A whole set from one colour, solid or gradient. */
        fun fromOneColor(id: String, name: String, seed: Int, gradient: Boolean): ColorSet {
            val hsv = FloatArray(3).also { Color.colorToHSV(seed, it) }
            val grey = hsv[1] < 0.08f
            fun c(hue: Float, s: Float, v: Float) = Color.HSVToColor(floatArrayOf((hue + 360f) % 360f, if (grey) 0f else s, v))
            val h = hsv[0]; val h2 = h + 38f
            fun strong(on: Int, v0: Float, step: Float): Int {
                var v = v0; var out = c(h, 0.78f, v)
                while (contrast(out, on) < 3.2 && v in 0.1f..0.98f) { v += step; out = c(h, if (step > 0) 0.45f else 0.85f, v) }
                return out
            }
            val lightBg = if (gradient) Fill.of(c(h, 0.16f, 0.99f), c(h2, 0.34f, 0.96f)) else Fill.of(c(h, 0.14f, 0.94f))
            val darkBg = if (gradient) Fill.of(c(h, 0.62f, 0.15f), c(h2, 0.62f, 0.31f)) else Fill.of(c(h, 0.5f, 0.13f))
            return ColorSet(
                id, name,
                light = Look(lightBg, if (gradient) Fill.of(0xD9FFFFFF.toInt()) else Fill.of(c(h, 0.02f, 1f)), c(h, 0.7f, 0.22f), strong(Color.WHITE, 0.8f, -0.05f)),
                dark = Look(darkBg, if (gradient) Fill.of(0x2BFFFFFF) else Fill.of(c(h, 0.42f, 0.27f)), c(h, 0.05f, 1f), strong(c(h, 0.42f, 0.27f), 0.85f, 0.04f))
            )
        }
    }
}

/** The colour sets in the app (`assets/themes/colors.json`) and the user's own. */
object ColorSets {
    const val KEY_ACTIVE = "color_set"
    const val KEY_MINE = "color_sets"
    const val DEFAULT_ID = "default"
    const val MAX_MINE = 40
    private const val ASSET = "themes/colors.json"

    @Volatile private var builtIn: List<ColorSet>? = null
    @Volatile private var mineCache: Pair<String, List<ColorSet>>? = null

    private fun prefs(context: Context): SharedPreferences = context.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)

    fun builtIn(context: Context): List<ColorSet> = builtIn ?: synchronized(this) {
        builtIn ?: (try {
            parse(context.assets.open(ASSET).bufferedReader().use { it.readText() })
        } catch (e: Exception) {
            android.util.Log.e("ColorSets", "The colour sets can't be read", e)
            emptyList()
        }).also { builtIn = it }
    }

    /** Strict, for the file in the app. */
    fun parse(json: String): List<ColorSet> = JSONArray(json).let { a -> (0 until a.length()).map { ColorSet.fromJson(a.getJSONObject(it)) } }

    fun mine(context: Context): List<ColorSet> {
        val raw = prefs(context).getString(KEY_MINE, null) ?: return emptyList()
        mineCache?.let { if (it.first == raw) return it.second }
        // One broken set (from a link or a backup) doesn't take the others with it.
        val list = try {
            val a = JSONArray(raw)
            (0 until minOf(a.length(), MAX_MINE)).mapNotNull { i ->
                try { ColorSet.fromJson(a.getJSONObject(i)).takeIf { it.isCustom } } catch (_: Exception) { null }
            }.distinctBy { it.id }
        } catch (_: Exception) { emptyList() }
        mineCache = raw to list
        return list
    }

    fun find(context: Context, id: String?): ColorSet? = when {
        id == null || id == DEFAULT_ID -> null
        id.startsWith(ColorSet.CUSTOM_PREFIX) -> mine(context).firstOrNull { it.id == id }
        else -> builtIn(context).firstOrNull { it.id == id }
    }

    /** The set in use, or null for the keyboard type's default colours. */
    fun active(context: Context): ColorSet? = find(context, prefs(context).getString(KEY_ACTIVE, null))

    fun newId(context: Context): String {
        val taken = mine(context).map { it.id }.toSet()
        var n = System.currentTimeMillis()
        while (ColorSet.CUSTOM_PREFIX + n in taken) n++
        return ColorSet.CUSTOM_PREFIX + n
    }

    /** Adds or replaces one of the user's sets. False when there is no room for another. */
    fun save(context: Context, set: ColorSet): Boolean {
        require(set.isCustom)
        val list = mine(context)
        val next = if (list.any { it.id == set.id }) list.map { if (it.id == set.id) set else it }
            else if (list.size >= MAX_MINE) return false else list + set
        store(context, next)
        return true
    }

    /**
     * Takes in a set from a link or file next to the user's own, never over one of them.
     * Returns the id it has here, or null when there is no room.
     */
    fun adopt(context: Context, set: ColorSet): String? {
        val same = mine(context).firstOrNull { it.id == set.id }
        if (same == set) return set.id
        val own = if (same == null && set.isCustom) set else set.copy(id = newId(context))
        return own.id.takeIf { save(context, own) }
    }

    fun delete(context: Context, id: String) {
        store(context, mine(context).filter { it.id != id })
        if (prefs(context).getString(KEY_ACTIVE, null) == id) prefs(context).edit().remove(KEY_ACTIVE).apply()
    }

    private fun store(context: Context, sets: List<ColorSet>) {
        val json = JSONArray(sets.map { it.toJson() }).toString()
        prefs(context).edit().putString(KEY_MINE, json).apply()
    }
}
