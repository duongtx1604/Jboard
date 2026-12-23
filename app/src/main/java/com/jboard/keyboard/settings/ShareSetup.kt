package com.jboard.keyboard.settings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.jboard.keyboard.theme.AppearanceConfig
import com.jboard.keyboard.theme.KeyImageCache
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Share links (1.6.0): the keyboard's look and layout in one link anyone can import:
 * theme, colours, glass, per-key styles with their pictures, custom layouts, remapped
 * keys, rows and keys, sounds and haptics, fonts and sizes.
 *
 * Never in a link: API keys or AI addresses, learned words, clipboard, text replacements,
 * languages, update settings. Importing reads only the settings listed here and checks
 * every value, so a link from anyone can't change anything else.
 */
object ShareSetup {
    const val SCHEME = "jboard"
    private const val PREFIX = "jboard://setup?d="
    private const val VERSION = 1
    private const val MAX_CODE_LENGTH = 1_500_000
    private const val MAX_JSON = 2_000_000
    private const val MAX_IMAGES = 80
    private const val MAX_IMAGE_BYTES = 96 * 1024
    private const val MAX_IMAGE_DIMENSION = 1024

    /** Settings a link may carry, with their type. Prefixes cover per-language layouts. */
    private val KEYS: Map<String, Char> = mapOf(
        "appearance_custom" to 'b', "appearance_preset" to 's', "appearance_key_tint" to 'i', "appearance_key_tint_strength" to 'f',
        "appearance_panel_tint" to 'i', "appearance_panel_tint_strength" to 'f', "appearance_glass_keys" to 'b', "appearance_per_key" to 's',
        "glass_background" to 'b', "glass_tint" to 'i', "glass_tint_strength" to 'f', "glass_transparency" to 'f', "glass_blur" to 'b',
        "theme_mode" to 's', "blue_accents" to 'b', "animation_speed" to 's', "key_font" to 's', "key_press_animation" to 's',
        "key_popups_enabled" to 'b', "sound_enabled" to 'b', "sound_pack" to 's', "sound_volume" to 'f', "haptics_enabled" to 'b',
        "haptics_intensity" to 'f', "haptic_pattern" to 's', "haptic_custom_ms" to 'i', "show_number_row" to 'b', "show_comma_key" to 'b',
        "show_period_key" to 'b', "gboard_symbols" to 'b', "keys_below_keyboard" to 'b', "emoji_key_in_row" to 'b', "show_mic_key" to 'b',
        "show_clipboard_button" to 'b', "long_press_numbers" to 'b', "custom_symbols" to 's', "key_remap" to 's', "custom_long_press" to 's',
        "keyboard_height_factor" to 'f', "keyboard_width_percent" to 'i', "keyboard_width_manual" to 'b', "keyboard_horizontal_bias" to 'i',
        "bottom_spacing_dp" to 'i', "space_below_percent" to 'i', "use_space_below" to 'b', "original_key_size" to 'b',
        "show_glide_trail" to 'b', "ios_emoji_font" to 'b', "translate_key" to 'b', "split_keyboard" to 'b',
        // 1.6.3
        "appearance_colors_light" to 's', "appearance_colors_dark" to 's', "web_keys" to 'b', "toolbar_tools" to 's',
        "tools_button_in_bar" to 'b', "space_bar_text" to 's', "landscape_height_factor" to 'f', "side_padding_dp" to 'i',
        "landscape_side_padding_dp" to 'i', "symbol_hints" to 'b', "custom_hints" to 's', "popup_order" to 's',
        // 2.1.0..2.2.0
        "top_spacing_dp" to 'i', "top_corner_radius_dp" to 'i', "show_top_bar" to 'b',
        "top_bar_slot_left_outer" to 's', "top_bar_slot_left_inner" to 's',
        "top_bar_slot_right_inner" to 's', "top_bar_slot_right_outer" to 's',
        "keyboard_theme" to 's', "color_set" to 's', "color_sets" to 's', "background_hidden" to 'b',
        "bottom_bar_slot_left" to 's', "bottom_bar_slot_right" to 's',
        "floating_keyboard" to 'b', "floating_width_percent" to 'i', "floating_alpha_percent" to 'i',
        "landscape_width_percent" to 'i', "landscape_horizontal_bias" to 'i',
        "landscape_bottom_spacing_dp" to 'i', "landscape_top_spacing_dp" to 'i',
        "landscape_floating_width_percent" to 'i',
        "split_in_landscape" to 'b', "split_gap_percent" to 'i',
        "one_handed_mode" to 's', "one_handed_width_percent" to 'i',
        "globe_menu_items" to 's', "period_menu_items" to 's',
        "ko_hanja_suggestions" to 'b', "korean_double_tap_tense" to 'b',
        "vi_input_method" to 's', "ko_layout_style" to 's', "bilingual_en_vi_enabled" to 'b'
    )
    private const val SETS = com.jboard.keyboard.theme.ColorSets.KEY_MINE
    private const val ACTIVE_SET = com.jboard.keyboard.theme.ColorSets.KEY_ACTIVE
    private const val LAYOUT_PREFIX = "layout_rows_"

    private fun typeOf(key: String): Char? = KEYS[key] ?: if (key.startsWith(LAYOUT_PREFIX) &&
        com.jboard.keyboard.layout.LanguageLayout.entries.any { LAYOUT_PREFIX + it.name == key }) 's'
        else if (key in PAGE_KEYS) 's' else null
    /** Custom Layouts pages. */
    private val PAGE_KEYS: Set<String> = (listOf("numbers", "symbols") + com.jboard.keyboard.layout.LanguageLayout.entries.map { "letters_" + it.name })
        .map { "custom_page_$it" }.toSet()

    data class Summary(val settings: Int, val images: Int, val layouts: Int, val customLook: Boolean,
                       val font: String? = null, val fontTooBig: Boolean = false)

    // ------------------------------------------------------------------ export

    fun exportJson(context: Context): JSONObject {
        val prefs = context.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)
        val out = JSONObject().put("v", VERSION)
        val values = JSONObject()
        for ((k, v) in prefs.all) {
            val t = typeOf(k) ?: continue
            if (v == null) continue
            if ((t == 'b' && v is Boolean) || (t == 'i' && v is Int) || (t == 'f' && v is Float) || (t == 's' && v is String))
                values.put(k, if (v is Float) v.toDouble() else v)
        }
        // Only the colour set in use, not the whole collection.
        val set = com.jboard.keyboard.theme.ColorSets.active(context)
        values.remove(SETS)
        if (set?.isCustom == true) values.put(SETS, org.json.JSONArray().put(set.toJson()).toString())
        // Pictures travel in "img"; paths on this phone mean nothing elsewhere.
        if (values.has("appearance_per_key")) values.put("appearance_per_key",
            AppearanceConfig(perKey = AppearanceConfig.parsePerKey(values.getString("appearance_per_key")).mapValues { if (it.value.imagePath != null) it.value.copy(imagePath = "picture") else it.value }).perKeyJson())
        out.put("p", values)
        // Key pictures: small WebP copies, named by key.
        val images = JSONObject()
        val perKey = AppearanceConfig.parsePerKey(prefs.getString("appearance_per_key", null))
        for ((id, style) in perKey) {
            val path = style.imagePath ?: continue
            shrink(File(path))?.let { images.put(id, Base64.encodeToString(it, Base64.NO_WRAP)) }
        }
        if (images.length() > 0) out.put("img", images)
        // An imported key font travels along when it's small enough; otherwise the link
        // says Default (and Share My Setup tells the user).
        val font = prefs.getString("key_font", null)
        if (font != null && font.startsWith(CustomFonts.PREFIX)) {
            val f = CustomFonts.fileFor(context, font)
            if (f != null && f.length() <= CustomFonts.MAX_SHARE_BYTES) {
                out.put("font", JSONObject().put("name", f.name).put("data", Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)))
            } else {
                values.put("key_font", "system")
                out.put("fontTooBig", f != null)
            }
        }
        return out
    }

    /** The share link. */
    fun exportLink(context: Context): String = PREFIX + encode(exportJson(context).toString())

    /** What to send: a line of text and the link (messengers show it as a link). */
    fun shareText(context: Context): String =
        com.jboard.keyboard.i18n.tr("My Jboard setup. Open this link on a phone with Jboard to use it:") + "\n" + exportLink(context)

    private fun shrink(f: File): ByteArray? = try {
        val bmp = f.inputStream().use { BitmapFactory.decodeStream(it) }
        bmp?.let {
            val s = minOf(1f, 128f / maxOf(it.width, it.height))
            val small = if (s < 1f) Bitmap.createScaledBitmap(it, (it.width * s).toInt().coerceAtLeast(1), (it.height * s).toInt().coerceAtLeast(1), true) else it
            try {
                ByteArrayOutputStream().use { o ->
                    @Suppress("DEPRECATION")
                    small.compress(if (android.os.Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP, 82, o)
                    o.toByteArray()
                }
            } finally {
                if (small !== it) small.recycle()
                it.recycle()
            }
        }
    } catch (_: Exception) { null }

    internal fun encode(s: String): String {
        val input = s.toByteArray(Charsets.UTF_8)
        val d = Deflater(Deflater.BEST_COMPRESSION, true).apply { setInput(input); finish() }
        val buf = ByteArray(64 * 1024); val out = ByteArrayOutputStream()
        while (!d.finished()) out.write(buf, 0, d.deflate(buf))
        d.end()
        return Base64.encodeToString(out.toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun decode(code: String): String? {
        if (code.length > MAX_CODE_LENGTH) return null
        return try {
            val bytes = Base64.decode(code, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            val inf = Inflater(true).apply { setInput(bytes) }
            val out = ByteArrayOutputStream(); val buf = ByteArray(64 * 1024)
            try {
                while (!inf.finished()) {
                    val n = inf.inflate(buf)
                    if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_JSON) return null   // not a setup (or a zip bomb)
                }
            } finally { inf.end() }
            out.toString("UTF-8")
        } catch (_: Exception) { null }
    }

    // ------------------------------------------------------------------ import

    /** Finds a setup link in any text (a whole message, or the link alone). */
    fun findCode(text: String?): String? =
        text?.let { Regex("""jboard://setup\?d=([A-Za-z0-9_\-]+)""").find(it)?.groupValues?.get(1) }

    /** The setup in a link, checked; null when it isn't one. */
    fun parse(code: String): JSONObject? {
        val json = decode(code) ?: return null
        return try { JSONObject(json).takeIf { it.optInt("v") in 1..VERSION && it.has("p") } } catch (_: Exception) { null }
    }

    fun summarize(setup: JSONObject): Summary {
        val p = setup.optJSONObject("p") ?: JSONObject()
        val keys = p.keys().asSequence().filter { typeOf(it) != null }.toList()
        // The font's own name (as Key Font shows it), else its file name.
        val font = setup.optJSONObject("font")?.let { f ->
            val bytes = try { Base64.decode(f.optString("data"), Base64.NO_WRAP) } catch (_: Exception) { null }
            (bytes?.let { try { CustomFonts.fontName(it) } catch (_: Exception) { null } } ?: f.optString("name").substringBeforeLast('.'))
                .takeIf { it.isNotBlank() }
        }
        return Summary(keys.size, setup.optJSONObject("img")?.length() ?: 0,
            keys.count { it.startsWith(LAYOUT_PREFIX) }, p.optBoolean("appearance_custom"),
            font, setup.optBoolean("fontTooBig"))
    }

    /** Applies a checked setup; returns the setup it replaced (for Undo). */
    fun apply(context: Context, setup: JSONObject): JSONObject {
        val before = exportJson(context)
        val prefs = context.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)
        val p = setup.optJSONObject("p") ?: JSONObject()
        val edit = prefs.edit()
        // A setup describes the whole look: anything shareable it doesn't set goes back to
        // its default (so the result is exactly the sender's, and Undo is exact too).
        // The receiver's own colour sets stay.
        prefs.all.keys.filter { typeOf(it) != null && it != SETS }.forEach { edit.remove(it) }
        // Pictures first, so per-key styles can point at them.
        val dir = File(context.filesDir, "key_images").apply { mkdirs() }
        val imgs = setup.optJSONObject("img")
        val pictures = HashMap<String, String>()
        if (imgs != null) for ((n, id) in imgs.keys().asSequence().take(MAX_IMAGES).withIndex()) {
            val encoded = imgs.optString(id, "")
            if (encoded.isEmpty() || encoded.length > MAX_CODE_LENGTH) continue
            val bytes = try { Base64.decode(encoded, Base64.NO_WRAP) } catch (_: Exception) { continue }
            if (bytes.size > MAX_IMAGE_BYTES) continue
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0 ||
                bounds.outWidth > MAX_IMAGE_DIMENSION || bounds.outHeight > MAX_IMAGE_DIMENSION
            ) continue
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
            decoded.recycle()
            val safe = id.map { if (it.isLetterOrDigit()) it else '_' }.joinToString("").take(24)
            dir.listFiles()?.filter { it.name.startsWith("${safe}_") }?.forEach { it.delete() }
            val f = File(dir, "${safe}_shared_${System.currentTimeMillis()}_$n.webp")
            f.writeBytes(bytes)
            pictures[id] = f.absolutePath
        }
        for (k in p.keys()) {
            val t = typeOf(k) ?: continue
            try {
                when (t) {
                    'b' -> edit.putBoolean(k, p.getBoolean(k))
                    'i' -> edit.putInt(k, p.getInt(k))
                    'f' -> edit.putFloat(k, p.getDouble(k).toFloat().takeIf { it.isFinite() } ?: continue)
                    's' -> {
                        val v = p.getString(k).take(20_000)
                        when {
                            k == "appearance_per_key" -> {
                                // Rebuilt from parsed styles: only known fields, pictures from this link.
                                val styles = AppearanceConfig.parsePerKey(v).mapValues { (id, s) -> s.copy(imagePath = pictures[id]) }
                                edit.putString(k, AppearanceConfig(perKey = styles).perKeyJson())
                            }
                            k.startsWith(LAYOUT_PREFIX) -> {
                                val lang = com.jboard.keyboard.layout.LanguageLayout.valueOf(k.removePrefix(LAYOUT_PREFIX))
                                val rows = v.split('|')
                                if (com.jboard.keyboard.layout.KeyboardLayoutFactory.isValidArrangement(lang, rows)) edit.putString(k, v)
                            }
                            k == SETS -> continue
                            // The sender's own set joins the receiver's; without room its colours are left out.
                            k == ACTIVE_SET && v.startsWith(com.jboard.keyboard.theme.ColorSet.CUSTOM_PREFIX) -> {
                                val sent = com.jboard.keyboard.theme.ColorSets.parse(p.getString(SETS)).first { it.id == v }
                                com.jboard.keyboard.theme.ColorSets.adopt(context, sent)?.let { edit.putString(k, it) }
                            }
                            k == "key_remap" -> edit.putString(k, JSONObject(v).toString())
                            k == "key_font" && v.startsWith(CustomFonts.PREFIX) -> {
                                // The font comes from this link (checked like an import), else Default.
                                val fo = setup.optJSONObject("font")
                                val r = fo?.let { CustomFonts.importBytes(context, Base64.decode(it.getString("data"), Base64.NO_WRAP), it.optString("name")) }
                                edit.putString(k, (r as? CustomFonts.Result.Ok)?.font?.id ?: "system")
                            }
                            k.startsWith("top_bar_slot_") -> edit.putString(k, TopBarSlotCatalog.normalizeAction(v))
                            k.startsWith("bottom_bar_slot_") -> edit.putString(k, BottomBarSlotCatalog.normalizeAction(v))
                            else -> edit.putString(k, v)
                        }
                    }
                }
            } catch (_: Exception) { /* a bad value is skipped, the rest still applies */ }
        }
        edit.apply()
        KeyImageCache.clear()
        com.jboard.keyboard.emoji.EmojiTextView.reset()
        return before
    }
}
