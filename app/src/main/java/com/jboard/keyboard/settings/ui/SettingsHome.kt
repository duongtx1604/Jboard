package com.jboard.keyboard.settings.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jboard.keyboard.R
import com.jboard.keyboard.i18n.tr

/**
 * 1.6.2 Settings layout: a large coloured title per category, an auto-moving banner row,
 * grouped cards with an icon on every row, and the categories in a floating Frosted Glass
 * tab bar at the bottom.
 */

/** Title and tab colour (Jboard indigo, like the banners). */
fun settingsAccent(dark: Boolean): Color = if (dark) Color(0xFF7D7AFF) else Color(0xFF5856D6)

/** The categories in the bottom bar, in order. */
enum class SettingsTab(val label: String, @DrawableRes val iconRes: Int? = null, val vector: ImageVector? = null) {
    KEYBOARD("Look & Size", iconRes = R.drawable.ic_kb_full),
    TYPING("Typing", vector = Icons.Outlined.Edit),
    LANGUAGES("Layout", iconRes = R.drawable.ic_globe),
    TOOLS("Tools", vector = Icons.Outlined.Build),
    ABOUT("About", vector = Icons.Outlined.Info);
}

/** Which category each section of Settings lives in. */
fun tabOfSection(section: String): SettingsTab = when {
    section in setOf(
        "App Language", "Setup", "Size & Position", "Appearance & Style", "Fonts, Effects & Sound",
        "Appearance", "Keyboard Style", "Colours & Background", "Key Sounds & Haptics"
    ) -> SettingsTab.KEYBOARD
    section in setOf(
        "Typing & Autocorrect", "Gestures & Trackpad", "Text Replacement & Dictionaries",
        "Touch Accuracy", "Text Replacement & Backup", "Word Lists"
    ) -> SettingsTab.TYPING
    section in setOf(
        "Top Bar", "Bottom Bar", "Keys & Layouts", "Languages & Input Methods",
        "Languages & Layouts", "Vietnamese Telex", "Korean (2-Beolsik)", "Keys & Popups"
    ) -> SettingsTab.LANGUAGES
    section in setOf(
        "Clipboard Manager", "Dictation", "Incognito & Privacy", "Backup & Share",
        "Incognito", "Toolbar", "Share Setup"
    ) || section.startsWith("Jboard 26.4 Emojis") -> SettingsTab.TOOLS
    else -> SettingsTab.ABOUT
}

@Composable
fun SettingsLargeTitle(text: String) {
    val dark = isSystemInDarkTheme()
    Text(
        tr(text),
        fontSize = 34.sp,
        fontWeight = FontWeight.Bold,
        color = settingsAccent(dark),
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 6.dp).testTag("largeTitle")
    )
}

/** Floating glass capsule with every category; the current one sits on a lighter pill. */
@Composable
fun SettingsTabBar(selected: SettingsTab, onSelect: (SettingsTab) -> Unit, modifier: Modifier = Modifier) {
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(36.dp)
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .shadow(18.dp, shape, ambientColor = Color(0x40000000), spotColor = Color(0x55000000))
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    if (dark) listOf(Color(0xFF2A2A2E), Color(0xFF1A1A1C)) else listOf(Color(0xFFFFFFFF), Color(0xFFF4F4F8))
                )
            )
            .border(0.8.dp, if (dark) Color(0x2EFFFFFF) else Color(0x1A000000), shape)
            .padding(5.dp)
            .testTag("tabBar"),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (t in SettingsTab.entries) {
            val on = t == selected
            val src = remember { MutableInteractionSource() }
            val pressed by src.collectIsPressedAsState()
            val scale by animateFloatAsState(if (pressed) 0.92f else 1f, spring(dampingRatio = 0.55f, stiffness = 700f), label = "tabScale")
            val bg by animateColorAsState(if (on) (if (dark) Color(0x24FFFFFF) else Color(0x14000000)) else Color.Transparent, tween(220), label = "tabBg")
            val fg by animateColorAsState(if (on) settingsAccent(dark) else (if (dark) Color(0xFFEBEBF0) else Color(0xFF3C3C43)), tween(220), label = "tabFg")
            val label = tr(t.label)
            Column(
                Modifier
                    .weight(1f)
                    .scale(scale)
                    .clip(RoundedCornerShape(30.dp))
                    .background(bg)
                    .semantics { this.selected = on; contentDescription = label }
                    .testTag("tab_" + t.name)
                    .clickable(interactionSource = src, indication = null, role = Role.Tab) { onSelect(t) }
                    .padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (t.iconRes != null) Icon(painterResource(t.iconRes), null, tint = fg, modifier = Modifier.size(24.dp))
                else Icon(t.vector!!, null, tint = fg, modifier = Modifier.size(24.dp))
                Text(label, fontSize = 11.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, color = fg, maxLines = 1,
                    modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

/** One banner: its picture, what screen readers say, and what a tap does. */
data class SettingsBanner(val id: String, @DrawableRes val image: Int, val description: String, val onClick: () -> Unit)

/** The tab Settings opens on next (screenshots, links); used once. */
object SettingsStart { @Volatile var tab: SettingsTab? = null }

/** Turned off in tests that take screenshots (a moving banner would make them flaky). */
object BannerAutoplay {
    @Volatile var enabled = android.os.Build.FINGERPRINT != "robolectric"
    @Volatile var intervalMs = 4500L
}

/**
 * Banners that move on by themselves every few seconds (and can be swiped), with dots
 * under them. They loop: after the last comes the first again.
 */
@Composable
fun BannerCarousel(banners: List<SettingsBanner>) {
    if (banners.isEmpty()) return
    val dark = isSystemInDarkTheme()
    val loops = 1000
    val start = (loops / 2) * banners.size
    val pager = rememberPagerState(initialPage = start) { banners.size * loops }
    val key = banners.joinToString { it.id }
    LaunchedEffect(key) {
        if (banners.size < 2 || !BannerAutoplay.enabled) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(BannerAutoplay.intervalMs)
            if (BannerAutoplay.enabled && !pager.isScrollInProgress && com.jboard.keyboard.view.Motion.speed != 0f) {
                try { pager.animateScrollToPage(pager.currentPage + 1, animationSpec = tween(650)) } catch (_: Exception) {}
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        HorizontalPager(
            state = pager,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
            pageSpacing = 10.dp,
            modifier = Modifier.fillMaxWidth().testTag("banners")
        ) { page ->
            val b = banners[page % banners.size]
            val src = remember { MutableInteractionSource() }
            val pressed by src.collectIsPressedAsState()
            val scale by animateFloatAsState(if (pressed) 0.97f else 1f, spring(dampingRatio = 0.6f, stiffness = 600f), label = "bannerScale")
            val shape = RoundedCornerShape(26.dp)
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f)
                    .scale(scale)
                    .shadow(if (dark) 0.dp else 8.dp, shape, ambientColor = Color(0x22000000), spotColor = Color(0x33000000))
                    .clip(shape)
                    .border(0.8.dp, if (dark) Color(0x2EFFFFFF) else Color(0x14000000), shape)
                    .semantics { contentDescription = tr(b.description) }
                    .testTag("banner_" + b.id)
                    .clickable(interactionSource = src, indication = null, role = Role.Button, onClick = b.onClick)
            ) {
                Image(painterResource(b.image), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(2f))
            }
        }
        if (banners.size > 1) Row(
            Modifier.fillMaxWidth().padding(top = 8.dp).height(8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val current = pager.currentPage % banners.size
            for (i in banners.indices) {
                val on = i == current
                val w by androidx.compose.animation.core.animateDpAsState(if (on) 18.dp else 6.dp, tween(250), label = "dot")
                Box(
                    Modifier.padding(horizontal = 3.dp).height(6.dp).size(w, 6.dp).clip(CircleShape)
                        .background(if (on) settingsAccent(dark) else (if (dark) Color(0x4DFFFFFF) else Color(0x33000000)))
                )
            }
        }
    }
}

/** A row's icon: a drawable from the app or a Material icon. */
sealed class RowIcon {
    data class Res(@DrawableRes val id: Int) : RowIcon()
    data class Vector(val image: ImageVector) : RowIcon()
}

/**
 * The icon in front of a settings row, picked from its (English) title. Every row gets one,
 * so the text in each card lines up.
 */
fun rowIconFor(title: String): RowIcon {
    val t = title.lowercase()
    fun has(vararg k: String) = k.any { t.contains(it) }
    return when {
        has("incognito") -> RowIcon.Res(R.drawable.ic_t_incognito)
        has("toolbar", "in the prediction bar", "top bar", "tools button") -> RowIcon.Res(R.drawable.ic_more_vert)
        has("quick menu", "bottom bar") -> RowIcon.Res(R.drawable.ic_more_vert)
        has("spacebar swipe") -> RowIcon.Res(R.drawable.ic_kb_full)
        has("link & email") -> RowIcon.Res(R.drawable.ic_link)
        has("word list") -> RowIcon.Res(R.drawable.ic_text_doc)
        has("smart fix", "auto-correction", "spell check", "dynamic hit-target", "adaptive touch", "touch accuracy") -> RowIcon.Vector(Icons.Outlined.CheckCircle)
        has("fonts, emoji", "sound & haptics") -> RowIcon.Res(R.drawable.ic_s_volume)
        has("colour", "keyboard style", "appearance", "picture", "save theme", "load theme", "share theme") -> RowIcon.Res(R.drawable.ic_s_palette)
        has("landscape", "side padding") -> RowIcon.Res(R.drawable.ic_s_size)
        has("symbol hints", "long-press for symbols", "popup order", "popup delay") -> RowIcon.Res(R.drawable.ic_number)
        has("custom layouts", "keys, symbols") -> RowIcon.Res(R.drawable.ic_kb_full)
        has("translate") -> RowIcon.Res(R.drawable.ic_translate)
        has("emoji", "zfont", "nothing phone") -> RowIcon.Res(R.drawable.ic_emoji)
        has("clipboard") -> RowIcon.Res(R.drawable.ic_clipboard)
        has("dictation", "engine", "voice", "high-accuracy", "microphone") -> RowIcon.Res(R.drawable.ic_dictation)
        has("app language", "keyboards", "multilingual", "downloaded languages", "vietnamese", "korean", "tense consonants") -> RowIcon.Res(R.drawable.ic_globe)
        has("theme", "accent", "tint", "custom look", "liquid glass", "glass", "blur", "transparency") -> RowIcon.Res(R.drawable.ic_s_palette)
        has("customize individual keys", "remap", "your symbols") -> RowIcon.Vector(Icons.Outlined.Create)
        has("one-handed") -> RowIcon.Res(R.drawable.ic_onehand_left)
        has("floating", "dock") -> RowIcon.Res(R.drawable.ic_float)
        has("height", "width", "position", "offset", "space below", "original key size", "split") -> RowIcon.Res(R.drawable.ic_s_size)
        has("sound", "keystroke") -> RowIcon.Res(R.drawable.ic_s_volume)
        has("haptic", "vibration", "pulse") -> RowIcon.Res(R.drawable.ic_s_vibration)
        has("animation") -> RowIcon.Vector(Icons.Outlined.PlayArrow)
        has("key font", "character preview", "hidden & ignored", "ignored words") -> RowIcon.Res(R.drawable.ic_text_doc)
        has("capitalization") -> RowIcon.Res(R.drawable.ic_shift)
        has("predictive") -> RowIcon.Res(R.drawable.ic_wt_list)
        has("glide", "swipe trail", "drag selected", "gestures", "cursor") -> RowIcon.Vector(Icons.Outlined.Edit)
        has("undo") -> RowIcon.Res(R.drawable.ic_undo)
        has("delete words") -> RowIcon.Res(R.drawable.ic_backspace)
        has("number", "gboard", "long-press") -> RowIcon.Res(R.drawable.ic_number)
        has("tools key") -> RowIcon.Res(R.drawable.ic_more_vert)
        has("writing tools", "ai service", "server address", "model", "gemini") -> RowIcon.Res(R.drawable.ic_wt_compose)
        has("api key", "privacy") -> RowIcon.Vector(Icons.Outlined.Lock)
        has("text replacement", "instant expand") -> RowIcon.Res(R.drawable.ic_text_doc)
        has("layout editor", "space", "punctuation", "comma", "period", "keys below") -> RowIcon.Res(R.drawable.ic_kb_full)
        has("share my setup", "export") -> RowIcon.Vector(Icons.Outlined.Share)
        has("import a setup", "import shortcuts") -> RowIcon.Res(R.drawable.ic_link)
        has("update", "wi-fi") -> RowIcon.Vector(Icons.Outlined.Refresh)
        has("credits") -> RowIcon.Vector(Icons.Outlined.Star)
        has("open source") -> RowIcon.Vector(Icons.Outlined.FavoriteBorder)
        has("legal", "version", "how ") -> RowIcon.Vector(Icons.Outlined.Info)
        has("restore") -> RowIcon.Res(R.drawable.ic_retry)
        has("back up", "backup") -> RowIcon.Res(R.drawable.ic_copy)
        has("reset", "uninstall") -> RowIcon.Vector(Icons.Outlined.Delete)
        else -> RowIcon.Vector(Icons.Outlined.Settings)
    }
}

/** Width of the icon column (icon + gap), so dividers start under the text like Jboard. */
val RowIconInset = 40.dp

@Composable
fun RowIconView(icon: RowIcon, tint: Color) {
    when (icon) {
        is RowIcon.Res -> Icon(painterResource(icon.id), null, tint = tint, modifier = Modifier.padding(end = 14.dp).size(24.dp, 22.dp))
        is RowIcon.Vector -> Icon(icon.image, null, tint = tint, modifier = Modifier.padding(end = 14.dp).size(24.dp, 22.dp))
    }
}
