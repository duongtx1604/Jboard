package com.jboard.keyboard.theme

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/**
 * Optional colour themes. [STOCK] is the untouched iOS keyboard; every other preset
 * tints the keys and the glass panel. [CUSTOM] uses the user's own colours.
 */
enum class ThemePreset(val title: String, val keyTint: Int, val panelTint: Int) {
    STOCK("iOS", 0, 0),
    OCEAN("Ocean", 0xFF0A84FF.toInt(), 0xFF5AC8FA.toInt()),
    SUNSET("Sunset", 0xFFFF9F0A.toInt(), 0xFFFF375F.toInt()),
    FOREST("Forest", 0xFF30D158.toInt(), 0xFF248A3D.toInt()),
    LAVENDER("Lavender", 0xFFBF5AF2.toInt(), 0xFF5E5CE6.toInt()),
    ROSE("Rose", 0xFFFF6482.toInt(), 0xFFFF2D55.toInt()),
    MINT("Mint", 0xFF63E6E2.toInt(), 0xFF00C7BE.toInt()),
    GRAPHITE("Graphite", 0xFF8E8E93.toInt(), 0xFF3A3A3C.toInt()),
    MIDNIGHT("Midnight", 0xFF5E5CE6.toInt(), 0xFF101036.toInt()),
    /** Material You: the phone's wallpaper colours (Android 12+). */
    DYNAMIC("Material You", 0, 0),
    CUSTOM("Custom", 0, 0);
}

/** Style override for one key (letters by their lowercase char, others by key type). */
data class KeyStyle(
    val tint: Int? = null,
    val tintStrength: Float = 0.55f,
    val textColor: Int? = null,
    val imagePath: String? = null,
    val glass: Boolean = true,
    val hideLabel: Boolean = false
) {
    val isEmpty: Boolean get() = tint == null && textColor == null && imagePath == null

    fun toJson(): JSONObject = JSONObject().apply {
        tint?.let { put("tint", it) }
        put("strength", tintStrength.toDouble())
        textColor?.let { put("text", it) }
        imagePath?.let { put("image", it) }
        put("glass", glass)
        put("hideLabel", hideLabel)
    }

    companion object {
        fun fromJson(o: JSONObject) = KeyStyle(
            tint = if (o.has("tint")) o.getInt("tint") else null,
            tintStrength = o.optDouble("strength", 0.55).toFloat(),
            textColor = if (o.has("text")) o.getInt("text") else null,
            imagePath = if (o.has("image")) o.getString("image") else null,
            glass = o.optBoolean("glass", true),
            hideLabel = o.optBoolean("hideLabel", false)
        )
    }
}

/** Everything the user can change about the look of the keys. */
data class AppearanceConfig(
    val customEnabled: Boolean = false,
    val preset: ThemePreset = ThemePreset.STOCK,
    val keyTint: Int = 0xFF0A84FF.toInt(),
    val keyTintStrength: Float = 0.35f,
    val panelTint: Int = 0xFF5AC8FA.toInt(),
    val panelTintStrength: Float = 0.25f,
    val glassKeys: Boolean = true,
    val perKey: Map<String, KeyStyle> = emptyMap(),
    /** iOS 26 Liquid Glass panel (see-through, blurred). Off = the solid panel. */
    val glassBackground: Boolean = true,
    /** 0 = no tint, otherwise the colour mixed into the glass. */
    val glassTint: Int = 0,
    val glassTintStrength: Float = 0.25f,
    /** How see-through the glass is (0 = solid, 1 = almost clear). */
    val glassTransparency: Float = 0.45f,
    /** Blur what is behind the keyboard (Android 12+ window blur). */
    val glassBlur: Boolean = true,
    /** Colour Editor: element id (ThemeElements) → ARGB, for the light and the dark look. */
    val colorsLight: Map<String, Int> = emptyMap(),
    val colorsDark: Map<String, Int> = emptyMap(),
    /** Material You colours of this phone (filled in when loaded; 0 = not available). */
    val dynamicKey: Int = 0,
    val dynamicPanel: Int = 0
) {
    /** Stock iOS look: no tints, no glass sheen, no per-key overrides. */
    val isStock: Boolean get() = !customEnabled

    fun perKeyJson(): String {
        val root = JSONObject()
        for ((id, style) in perKey) if (!style.isEmpty) root.put(id, style.toJson())
        return root.toString()
    }

    companion object {
        fun parsePerKey(json: String?): Map<String, KeyStyle> {
            if (json.isNullOrBlank()) return emptyMap()
            return try {
                val o = JSONObject(json)
                val out = LinkedHashMap<String, KeyStyle>()
                val it = o.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    out[k] = KeyStyle.fromJson(o.getJSONObject(k))
                }
                out
            } catch (_: Exception) {
                emptyMap()
            }
        }
    }
}

/** Persists [AppearanceConfig] in the keyboard's SharedPreferences. */
class AppearanceStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)

    fun load(): AppearanceConfig = AppearanceConfig(
        customEnabled = prefs.getBoolean("appearance_custom", false),
        preset = runCatching { ThemePreset.valueOf(prefs.getString("appearance_preset", "STOCK")!!) }
            .getOrDefault(ThemePreset.STOCK),
        keyTint = prefs.getInt("appearance_key_tint", 0xFF0A84FF.toInt()),
        keyTintStrength = prefs.getFloat("appearance_key_tint_strength", 0.35f),
        panelTint = prefs.getInt("appearance_panel_tint", 0xFF5AC8FA.toInt()),
        panelTintStrength = prefs.getFloat("appearance_panel_tint_strength", 0.25f),
        glassKeys = prefs.getBoolean("appearance_glass_keys", true),
        perKey = AppearanceConfig.parsePerKey(prefs.getString("appearance_per_key", null)),
        glassBackground = prefs.getBoolean("glass_background", true),
        glassTint = prefs.getInt("glass_tint", 0),
        glassTintStrength = prefs.getFloat("glass_tint_strength", 0.25f),
        glassTransparency = prefs.getFloat("glass_transparency", 0.45f),
        glassBlur = prefs.getBoolean("glass_blur", true),
        colorsLight = ThemeElements.parse(prefs.getString("appearance_colors_light", null)),
        colorsDark = ThemeElements.parse(prefs.getString("appearance_colors_dark", null)),
        dynamicKey = dynamicColor(appContext, "system_accent1_500"),
        dynamicPanel = dynamicColor(appContext, "system_accent2_500")
    )

    private val appContext = context.applicationContext ?: context

    /** A Material You system colour (Android 12+), or 0. */
    private fun dynamicColor(ctx: Context, name: String): Int {
        if (android.os.Build.VERSION.SDK_INT < 31) return 0
        return try {
            val id = ctx.resources.getIdentifier(name, "color", "android")
            if (id == 0) 0 else ctx.getColor(id)
        } catch (_: Exception) { 0 }
    }

    fun save(c: AppearanceConfig) {
        prefs.edit()
            .putBoolean("appearance_custom", c.customEnabled)
            .putString("appearance_preset", c.preset.name)
            .putInt("appearance_key_tint", c.keyTint)
            .putFloat("appearance_key_tint_strength", c.keyTintStrength)
            .putInt("appearance_panel_tint", c.panelTint)
            .putFloat("appearance_panel_tint_strength", c.panelTintStrength)
            .putBoolean("appearance_glass_keys", c.glassKeys)
            .putString("appearance_per_key", c.perKeyJson())
            .putBoolean("glass_background", c.glassBackground)
            .putInt("glass_tint", c.glassTint)
            .putFloat("glass_tint_strength", c.glassTintStrength)
            .putFloat("glass_transparency", c.glassTransparency)
            .putBoolean("glass_blur", c.glassBlur)
            .putString("appearance_colors_light", ThemeElements.toJson(c.colorsLight))
            .putString("appearance_colors_dark", ThemeElements.toJson(c.colorsDark))
            .apply()
    }
}

/** Pure colour maths used to derive tinted themes. */
object ColorMath {
    fun alpha(c: Int) = (c ushr 24) and 0xFF
    fun red(c: Int) = (c shr 16) and 0xFF
    fun green(c: Int) = (c shr 8) and 0xFF
    fun blue(c: Int) = c and 0xFF
    fun argb(a: Int, r: Int, g: Int, b: Int) =
        (a.coerceIn(0, 255) shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    /** Mixes the RGB of [over] into [base] by [amount] (0..1); keeps the alpha of [base]. */
    fun mix(base: Int, over: Int, amount: Float): Int {
        val t = amount.coerceIn(0f, 1f)
        fun ch(a: Int, b: Int) = (a + (b - a) * t + 0.5f).toInt()
        return argb(alpha(base), ch(red(base), red(over)), ch(green(base), green(over)), ch(blue(base), blue(over)))
    }

    fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

    /** Relative luminance (sRGB, 0..1). */
    fun luminance(c: Int): Double {
        fun lin(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * lin(red(c)) + 0.7152 * lin(green(c)) + 0.0722 * lin(blue(c))
    }

    /** Black or white, whichever reads better on [background]. */
    fun contrastText(background: Int): Int =
        if (luminance(background) > 0.36) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
}

/** Builds the final [ThemeColors] from the stock palette and the user's appearance config. */
object ThemeEngine {
    fun apply(base: ThemeColors, cfg: AppearanceConfig): ThemeColors =
        if (base.themed) base else applyCustom(applyGlass(base, cfg), cfg)

    /**
     * Liquid Glass panel: the keyboard background becomes see-through (and is blurred
     * by the window on Android 12+), optionally tinted. Keys turn very slightly
     * translucent so the colour behind glows through them like on iOS 26.
     */
    fun applyGlass(base: ThemeColors, cfg: AppearanceConfig): ThemeColors {
        if (!cfg.glassBackground) return base
        val t = cfg.glassTransparency.coerceIn(0f, 1f)
        // With a real blur behind: 100% leaves a quarter of the frosted panel (never invisible).
        val panelAlpha = (255 * (1f - t * 0.75f)).toInt()
        var panel = if (base.isDark) 0xFF1C1C1E.toInt() else 0xFFE8E9EE.toInt()
        if (cfg.glassTint != 0) panel = ColorMath.mix(panel, cfg.glassTint, cfg.glassTintStrength)
        val keyAlpha = if (base.isDark) 0xC4 else 0xF2
        return base.copy(
            keyboardBackground = ColorMath.withAlpha(panel, panelAlpha),
            keyBackground = ColorMath.withAlpha(base.keyBackground, keyAlpha),
            modifierKeyBackground = ColorMath.withAlpha(base.modifierKeyBackground, keyAlpha),
            keyShadow = ColorMath.withAlpha(base.keyShadow, ColorMath.alpha(base.keyShadow) / 2),
            panelHighlight = if (base.isDark) 0x4DFFFFFF else 0xE6FFFFFF.toInt()
        )
    }

    private fun applyCustom(base: ThemeColors, cfg: AppearanceConfig): ThemeColors {
        if (cfg.isStock) return base
        val (keyTint, keyAmt, panelTint, panelAmt) = when (cfg.preset) {
            ThemePreset.STOCK -> return base.copy(glassKeys = cfg.glassKeys)
            ThemePreset.CUSTOM -> Quad(cfg.keyTint, cfg.keyTintStrength, cfg.panelTint, cfg.panelTintStrength)
            ThemePreset.DYNAMIC -> if (cfg.dynamicKey == 0) return base.copy(glassKeys = cfg.glassKeys) else Quad(
                cfg.dynamicKey, if (base.isDark) 0.40f else 0.24f,
                cfg.dynamicPanel, if (base.isDark) 0.30f else 0.26f
            )
            else -> Quad(
                cfg.preset.keyTint, if (base.isDark) 0.45f else 0.28f,
                cfg.preset.panelTint, if (base.isDark) 0.35f else 0.30f
            )
        }
        // Glass keys are a little see-through so the tinted panel glows through them.
        val keyAlpha = if (cfg.glassKeys) (if (base.isDark) 0xD0 else 0xE0) else 0xFF
        val key = ColorMath.withAlpha(ColorMath.mix(base.keyBackground, keyTint, keyAmt), keyAlpha)
        val keyPressed = ColorMath.withAlpha(ColorMath.mix(base.keyBackgroundPressed, keyTint, keyAmt + 0.1f), keyAlpha)
        val panel = ColorMath.mix(base.keyboardBackground, panelTint, panelAmt)
        val text = ColorMath.contrastText(ColorMath.withAlpha(key, 0xFF))
        val accent = ColorMath.withAlpha(keyTint, 0xFF)
        return base.copy(
            keyboardBackground = panel,
            keyBackground = key,
            keyBackgroundPressed = keyPressed,
            modifierKeyBackground = key,
            modifierKeyBackgroundPressed = keyPressed,
            textPrimary = text,
            modifierText = 0,
            shiftActive = 0,
            accentBlue = accent,
            returnKeyBlue = accent,
            gestureTrailColor = ColorMath.withAlpha(accent, 0x88),
            popupBackground = ColorMath.withAlpha(ColorMath.mix(base.popupBackground, keyTint, keyAmt * 0.6f), 0xFF),
            suggestionAutocorrectBackground = ColorMath.withAlpha(key, 0xFF),
            glassKeys = cfg.glassKeys
        )
    }

    private data class Quad(val a: Int, val b: Float, val c: Int, val d: Float)

    /**
     * The last step of every keyboard look: Blue Accents, then the Colour Editor's own
     * colours (only while Custom Look is on). Used by the keyboard and the Settings preview.
     */
    fun finish(t: ThemeColors, cfg: AppearanceConfig, blueAccents: Boolean): ThemeColors {
        if (t.themed) return t
        val blue = if (blueAccents) KeyboardTheme.withBlueAccents(t) else t
        if (!cfg.customEnabled) return blue
        return ThemeElements.applyAll(blue, if (blue.isDark) cfg.colorsDark else cfg.colorsLight)
    }
}

/** The parts of the keyboard the Colour Editor can colour. */
object ThemeElements {
    data class Element(val label: String, val id: String)

    private fun item(label: String, id: String) = Element(label, id)

    val ALL = listOf(
        item("Background", "keyboardBackground"),
        item("Keys", "keyBackground"),
        item("Pressed Keys", "keyBackgroundPressed"),
        item("Function Keys", "modifierKeyBackground"),
        item("Key Text", "textPrimary"),
        item("Hint Text", "textSecondary"),
        item("Action Key", "returnKeyBlue"),
        item("Action Key Text", "returnKeyText"),
        item("Prediction Text", "suggestionStripText"),
        item("Popups", "popupBackground"),
        item("Swipe Trail", "gestureTrailColor"),
        item("Icons Below Keys", "bottomIcon"),
        item("Accent", "accentBlue")
    )

    /** The colour [id] has in [t] (what the editor starts from). */
    fun get(t: ThemeColors, id: String): Int = when (id) {
        "keyboardBackground" -> t.keyboardBackground
        "keyBackground" -> t.keyBackground
        "keyBackgroundPressed" -> t.keyBackgroundPressed
        "modifierKeyBackground" -> t.modifierKeyBackground
        "textPrimary" -> t.textPrimary
        "textSecondary" -> t.textSecondary
        "returnKeyBlue" -> t.returnKeyBlue
        "returnKeyText" -> t.returnKeyText
        "suggestionStripText" -> t.suggestionStripText
        "popupBackground" -> t.popupBackground
        "gestureTrailColor" -> t.gestureTrailColor
        "bottomIcon" -> t.bottomIcon
        "accentBlue" -> t.accentBlue
        else -> 0
    }

    fun applyAll(t: ThemeColors, colors: Map<String, Int>): ThemeColors {
        var r = t
        for ((id, c) in colors) r = when (id) {
            "keyboardBackground" -> r.copy(keyboardBackground = c)
            "keyBackground" -> r.copy(keyBackground = c, suggestionAutocorrectBackground = ColorMath.withAlpha(c, 0xFF))
            "keyBackgroundPressed" -> r.copy(keyBackgroundPressed = c, modifierKeyBackgroundPressed = c)
            "modifierKeyBackground" -> r.copy(modifierKeyBackground = c)
            "textPrimary" -> r.copy(textPrimary = c, modifierText = 0, shiftActive = 0)
            "textSecondary" -> r.copy(textSecondary = c)
            "returnKeyBlue" -> r.copy(returnKeyBlue = c)
            "returnKeyText" -> r.copy(returnKeyText = c)
            "suggestionStripText" -> r.copy(suggestionStripText = c, suggestionHighlight = 0)
            "popupBackground" -> r.copy(popupBackground = c)
            "gestureTrailColor" -> r.copy(gestureTrailColor = c)
            "bottomIcon" -> r.copy(bottomIcon = c)
            "accentBlue" -> r.copy(accentBlue = c)
            else -> r
        }
        return r
    }

    fun parse(json: String?): Map<String, Int> {
        if (json.isNullOrBlank()) return emptyMap()
        return try {
            val o = JSONObject(json)
            o.keys().asSequence().filter { k -> ALL.any { it.id == k } }.associateWith { o.getLong(it).toInt() }
        } catch (_: Exception) { emptyMap() }
    }

    fun toJson(m: Map<String, Int>): String = JSONObject().apply { for ((k, v) in m) put(k, v.toLong() and 0xFFFFFFFFL) }.toString()
}

/**
 * Theme files (Settings › Save / Load / Share Theme): the whole look as JSON, without
 * key pictures (those stay on the phone they were picked on).
 */
object ThemeFile {
    const val FORMAT = "ios-keyboard-theme"

    fun export(c: AppearanceConfig, themeMode: String, blueAccents: Boolean, keyboardType: String? = null, colorSet: ColorSet? = null): String = JSONObject().apply {
        put("format", FORMAT); put("version", 1)
        put("themeMode", themeMode); put("blueAccents", blueAccents)
        put("custom", c.customEnabled); put("preset", c.preset.name)
        put("keyTint", c.keyTint.toLong() and 0xFFFFFFFFL); put("keyTintStrength", c.keyTintStrength.toDouble())
        put("panelTint", c.panelTint.toLong() and 0xFFFFFFFFL); put("panelTintStrength", c.panelTintStrength.toDouble())
        put("glassKeys", c.glassKeys); put("glassBackground", c.glassBackground)
        put("glassTint", c.glassTint.toLong() and 0xFFFFFFFFL); put("glassTintStrength", c.glassTintStrength.toDouble())
        put("glassTransparency", c.glassTransparency.toDouble()); put("glassBlur", c.glassBlur)
        put("colorsLight", JSONObject(ThemeElements.toJson(c.colorsLight)))
        put("colorsDark", JSONObject(ThemeElements.toJson(c.colorsDark)))
        val keys = JSONObject()
        for ((id, st) in c.perKey) { val k = st.copy(imagePath = null); if (!k.isEmpty) keys.put(id, k.toJson()) }
        put("perKey", keys)
        keyboardType?.let { put("keyboardType", it) }
        colorSet?.let { put("colorSet", it.toJson()) }
    }.toString(2)

    /** The theme as it is on this phone now, with its keyboard type and colour set. */
    fun export(context: Context, c: AppearanceConfig, themeMode: String, blueAccents: Boolean): String =
        export(c, themeMode, blueAccents, ThemeLibrary.activeId(context), ColorSets.active(context))

    data class Loaded(val config: AppearanceConfig, val themeMode: String?, val blueAccents: Boolean?,
                      val keyboardType: String? = null, val colorSet: ColorSet? = null) {
        /** Switches to the file's type and colours; a file from before 2.5 has Jboard's own. */
        fun applyTheme(context: Context) {
            ThemeLibrary.applyType(context, keyboardType ?: ThemeCatalog.DEFAULT_ID)
            val id = colorSet?.let { if (it.isCustom) ColorSets.adopt(context, it) else it.id }
            ThemeLibrary.applyColors(context, id)
        }
    }

    /** The theme in [json] applied over [current] (key pictures kept), or null if it isn't a theme file. */
    fun import(json: String, current: AppearanceConfig): Loaded? = try {
        val o = JSONObject(json)
        if (o.optString("format") != FORMAT) null else {
            fun color(k: String, d: Int) = if (o.has(k)) o.getLong(k).toInt() else d
            fun f(k: String, d: Float) = o.optDouble(k, d.toDouble()).toFloat()
            val per = AppearanceConfig.parsePerKey(o.optJSONObject("perKey")?.toString())
            val merged = current.perKey.mapValues { (_, v) -> v } .toMutableMap()
            for ((id, st) in per) merged[id] = st.copy(imagePath = current.perKey[id]?.imagePath)
            Loaded(current.copy(
                customEnabled = o.optBoolean("custom", true),
                preset = runCatching { ThemePreset.valueOf(o.optString("preset", "CUSTOM")) }.getOrDefault(ThemePreset.CUSTOM),
                keyTint = color("keyTint", current.keyTint), keyTintStrength = f("keyTintStrength", current.keyTintStrength),
                panelTint = color("panelTint", current.panelTint), panelTintStrength = f("panelTintStrength", current.panelTintStrength),
                glassKeys = o.optBoolean("glassKeys", current.glassKeys), glassBackground = o.optBoolean("glassBackground", current.glassBackground),
                glassTint = color("glassTint", current.glassTint), glassTintStrength = f("glassTintStrength", current.glassTintStrength),
                glassTransparency = f("glassTransparency", current.glassTransparency), glassBlur = o.optBoolean("glassBlur", current.glassBlur),
                colorsLight = ThemeElements.parse(o.optJSONObject("colorsLight")?.toString()),
                colorsDark = ThemeElements.parse(o.optJSONObject("colorsDark")?.toString()),
                perKey = merged
            ), o.optString("themeMode").takeIf { it.isNotEmpty() }, if (o.has("blueAccents")) o.getBoolean("blueAccents") else null,
                o.optString("keyboardType").takeIf { it.isNotEmpty() }, o.optJSONObject("colorSet")?.let { ColorSet.fromJson(it) })
        }
    } catch (_: Exception) { null }
}
