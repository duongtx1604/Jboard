package com.jboard.keyboard.settings

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.jboard.keyboard.settings.ui.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jboard.keyboard.settings.ui.ColorSwatches
import com.jboard.keyboard.settings.ui.IOSDarkBackground
import com.jboard.keyboard.settings.ui.IOSDarkText
import com.jboard.keyboard.settings.ui.IOSDarkTextSecondary
import com.jboard.keyboard.settings.ui.JboardGroupedCard
import com.jboard.keyboard.settings.ui.IOSLightBackground
import com.jboard.keyboard.settings.ui.IOSLightText
import com.jboard.keyboard.settings.ui.IOSLightTextSecondary
import com.jboard.keyboard.settings.ui.JboardSectionHeader
import com.jboard.keyboard.settings.ui.JboardSettingsActionRow
import com.jboard.keyboard.settings.ui.JboardSettingsSliderRow
import com.jboard.keyboard.settings.ui.IOSSettingsTheme
import com.jboard.keyboard.settings.ui.JboardSettingsToggleRow
import com.jboard.keyboard.settings.ui.KeyboardPreview
import com.jboard.keyboard.theme.AppearanceConfig
import com.jboard.keyboard.theme.AppearanceStore
import com.jboard.keyboard.theme.KeyIds
import com.jboard.keyboard.theme.KeyImageCache
import com.jboard.keyboard.theme.KeyStyle
import java.io.File
import java.io.FileOutputStream

/**
 * Per-key editor: tap a key on the live preview, then give it a tint, a label
 * colour or a picture (PNG/JPG, cropped to the key and finished with Liquid Glass).
 */
class KeyCustomizationActivity : ComponentActivity() {

    private lateinit var store: AppearanceStore
    private lateinit var prefs: KeyboardPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = AppearanceStore(this)
        prefs = KeyboardPreferences(this)
        com.jboard.keyboard.i18n.I18n.init(this)
        setContent { IOSSettingsTheme { Screen() } }
    }

    /** Copies the picked image into app storage, downscaled to at most 256 px. */
    private fun importImage(uri: Uri, keyId: String): String? = try {
        val bmp = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return null
        val scale = minOf(1f, 256f / maxOf(bmp.width, bmp.height))
        val scaled = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true) else bmp
        val dir = File(filesDir, "key_images").apply { mkdirs() }
        val safe = keyId.map { if (it.isLetterOrDigit()) it else '_' }.joinToString("")
        dir.listFiles()?.filter { it.name.startsWith("${safe}_") }?.forEach { it.delete() }
        val file = File(dir, "${safe}_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
        KeyImageCache.clear()
        file.absolutePath
    } catch (_: Exception) {
        null
    }

    @Composable
    private fun Screen() {
        val dark = isSystemInDarkTheme()
        var config by remember { mutableStateOf(store.load().let { if (!it.customEnabled) it.copy(customEnabled = true) else it }) }
        var selected by remember { mutableStateOf("a") }
        var resetTick by remember { mutableStateOf(0) }
        val style = config.perKey[selected] ?: KeyStyle()

        fun save(c: AppearanceConfig) { config = c; store.save(c) }
        fun update(s: KeyStyle) {
            val map = config.perKey.toMutableMap()
            if (s.isEmpty) map.remove(selected) else map[selected] = s
            save(config.copy(perKey = map))
        }

        val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) importImage(uri, selected)?.let { update(style.copy(imagePath = it)) }
        }

        com.jboard.keyboard.settings.ui.GlassBackdrop(dark)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = 24.dp, bottom = 32.dp)
        ) {
            Text("Customize Keys", fontSize = 30.sp, fontWeight = FontWeight.Bold,
                color = if (dark) IOSDarkText else IOSLightText, modifier = Modifier.padding(start = 16.dp, bottom = 4.dp))
            Text("Tap a key to edit it.", fontSize = 15.sp,
                color = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary, modifier = Modifier.padding(start = 16.dp, bottom = 12.dp))

            KeyboardPreview(prefs, config, selectedKeyId = selected, pickMode = true) { selected = it }

            JboardSectionHeader(title = "Key “${KeyIds.displayName(selected)}”")
            JboardGroupedCard {
                Text("Tint", fontSize = 13.sp, color = IOSLightTextSecondary, modifier = Modifier.padding(start = 16.dp, top = 10.dp))
                ColorSwatches(style.tint, allowNone = true, onPick = { update(style.copy(tint = it)) })
                if (style.tint != null) {
                    JboardSettingsSliderRow(
                        title = "Tint Strength",
                        value = style.tintStrength * 100f,
                        valueRange = 10f..100f,
                        onValueChange = { update(style.copy(tintStrength = it / 100f)) },
                        valueDisplay = "${(style.tintStrength * 100).toInt()}%"
                    )
                }
                Text("Label Colour", fontSize = 13.sp, color = IOSLightTextSecondary, modifier = Modifier.padding(start = 16.dp, top = 6.dp))
                ColorSwatches(style.textColor, allowNone = true, onPick = { update(style.copy(textColor = it)) })
                JboardSettingsActionRow(
                    title = if (style.imagePath == null) "Choose Image…" else "Replace Image…",
                    subtitle = "PNG with transparency works best",
                    onClick = { picker.launch("image/*") }
                )
                if (style.imagePath != null) {
                    JboardSettingsActionRow(
                        title = "Remove Image",
                        titleColor = Color(0xFFFF3B30),
                        showChevron = false,
                        onClick = {
                            style.imagePath.let { File(it).delete() }
                            KeyImageCache.clear()
                            update(style.copy(imagePath = null))
                        }
                    )
                }
                JboardSettingsToggleRow(
                    title = "Liquid Glass",
                    subtitle = "Glossy sheen over the tint or image",
                    checked = style.glass,
                    onCheckedChange = { update(style.copy(glass = it)) }
                )
                JboardSettingsToggleRow(
                    title = "Hide Label",
                    checked = style.hideLabel,
                    onCheckedChange = { update(style.copy(hideLabel = it)) },
                    showDivider = selected.length == 1 && selected[0].isLetter()
                )
                // Remap: the key types (and shows) something else; its own letter moves to long-press.
                if (selected.length == 1 && selected[0].isLetter()) {
                    var to by remember(selected, resetTick) { mutableStateOf(prefs.keyRemap[selected].orEmpty()) }
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text("Key Types", fontSize = 16.sp, color = if (dark) IOSDarkText else IOSLightText)
                        Text("What this key types instead (a letter, symbol or emoji). Its own letter moves to long-press. Leave empty to keep it.",
                            fontSize = 13.sp, color = IOSLightTextSecondary, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
                        androidx.compose.foundation.text.BasicTextField(
                            value = to,
                            onValueChange = { v ->
                                val t = com.jboard.keyboard.layout.KeyboardLayoutFactory.symbolList(v).take(1).joinToString("")
                                to = t
                                prefs.keyRemap = prefs.keyRemap.toMutableMap().apply { if (t.isEmpty()) remove(selected) else put(selected, t) }
                            },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 18.sp, color = if (dark) IOSDarkText else IOSLightText),
                            modifier = Modifier.fillMaxWidth()
                                .background(com.jboard.keyboard.settings.ui.glassCapsule(dark), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }
                // Your own long-press characters for this letter (shown after its accents).
                if (selected.length == 1 && selected[0].isLetter()) {
                    var extra by remember(selected, resetTick) { mutableStateOf(prefs.customLongPress[selected].orEmpty()) }
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text("Long-Press Characters", fontSize = 16.sp, color = if (dark) IOSDarkText else IOSLightText)
                        Text("Extra characters when you hold this key, e.g. €£¥ or a symbol you use a lot",
                            fontSize = 13.sp, color = IOSLightTextSecondary, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
                        androidx.compose.foundation.text.BasicTextField(
                            value = extra,
                            onValueChange = { v ->
                                val trimmed = v.replace(" ", "").take(12)
                                extra = trimmed
                                prefs.customLongPress = prefs.customLongPress.toMutableMap().apply { put(selected, trimmed) }
                            },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 18.sp, color = if (dark) IOSDarkText else IOSLightText),
                            modifier = Modifier.fillMaxWidth()
                                .background(com.jboard.keyboard.settings.ui.glassCapsule(dark), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                    // Your own hint: one character shown small on the key and typed when held.
                    var hint by remember(selected, resetTick) { mutableStateOf(prefs.customHints[selected].orEmpty()) }
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text("Key Hint", fontSize = 16.sp, color = if (dark) IOSDarkText else IOSLightText)
                        Text("One character shown small on the key; hold the key to type it. Leave empty for none",
                            fontSize = 13.sp, color = IOSLightTextSecondary, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
                        androidx.compose.foundation.text.BasicTextField(
                            value = hint,
                            onValueChange = { v ->
                                val t = com.jboard.keyboard.layout.KeyboardLayoutFactory.symbolList(v.replace(" ", "")).take(1).joinToString("")
                                hint = t
                                prefs.customHints = prefs.customHints.toMutableMap().apply { if (t.isEmpty()) remove(selected) else put(selected, t) }
                            },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 18.sp, color = if (dark) IOSDarkText else IOSLightText),
                            modifier = Modifier.fillMaxWidth()
                                .background(com.jboard.keyboard.settings.ui.glassCapsule(dark), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }
            }

            JboardSectionHeader(title = "All Keys")
            JboardGroupedCard {
                JboardSettingsActionRow(
                    title = "Apply This Style to All Letters",
                    showChevron = false,
                    onClick = {
                        val map = config.perKey.toMutableMap()
                        for (c in "abcdefghijklmnopqrstuvwxyz") map[c.toString()] = style
                        save(config.copy(perKey = map))
                    }
                )
                JboardSettingsActionRow(
                    title = "Reset This Key",
                    showChevron = false,
                    onClick = {
                        update(KeyStyle())
                        prefs.keyRemap = prefs.keyRemap - selected
                        prefs.customLongPress = prefs.customLongPress - selected
                        prefs.customHints = prefs.customHints - selected
                        resetTick++
                    }
                )
                JboardSettingsActionRow(
                    title = "Reset All Keys",
                    titleColor = Color(0xFFFF3B30),
                    showChevron = false,
                    showDivider = false,
                    onClick = {
                        File(filesDir, "key_images").listFiles()?.forEach { it.delete() }
                        KeyImageCache.clear()
                        save(config.copy(perKey = emptyMap()))
                    }
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
