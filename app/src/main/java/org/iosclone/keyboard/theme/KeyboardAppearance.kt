package org.iosclone.keyboard.theme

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
    val glassBlur: Boolean = true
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
        context.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE)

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
        glassBlur = prefs.getBoolean("glass_blur", true)
    )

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
    fun apply(base: ThemeColors, cfg: AppearanceConfig): ThemeColors = applyCustom(applyGlass(base, cfg), cfg)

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
            accentBlue = accent,
            returnKeyBlue = accent,
            gestureTrailColor = ColorMath.withAlpha(accent, 0x88),
            popupBackground = ColorMath.withAlpha(ColorMath.mix(base.popupBackground, keyTint, keyAmt * 0.6f), 0xFF),
            suggestionAutocorrectBackground = ColorMath.withAlpha(key, 0xFF),
            glassKeys = cfg.glassKeys
        )
    }

    private data class Quad(val a: Int, val b: Float, val c: Int, val d: Float)
}
