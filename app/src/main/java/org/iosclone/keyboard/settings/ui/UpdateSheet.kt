package org.iosclone.keyboard.settings.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import org.iosclone.keyboard.i18n.tr

/** Where an in-app update is: offered, downloading, waiting for the install permission, failed. */
sealed class UpdateState {
    data class Available(val version: String, val sizeBytes: Long, val highlights: List<String>) : UpdateState()
    data class Downloading(val version: String, val percent: Int) : UpdateState()
    data class NeedsPermission(val version: String) : UpdateState()
    data class Installing(val version: String) : UpdateState()
    data class Failed(val version: String, val message: String) : UpdateState()
}

/** Short what-is-new lines from the release notes: the bold titles of the newest section. */
fun updateHighlights(notes: String, max: Int = 4): List<String> {
    val newest = notes.split(Regex("(?m)^## ")).firstOrNull { it.isNotBlank() && it.contains("- ") } ?: notes
    val bold = Regex("""(?m)^\s*- \*\*(.+?)\*\*""")
    val titles = bold.findAll(newest).map { it.groupValues[1].trim().trimEnd(':', '.') }.toList()
    val lines = titles.ifEmpty {
        val item = Regex("""(?m)^\s*- (.+)$""")
        val marks = Regex("""[*`]""")
        item.findAll(newest).map { it.groupValues[1].replace(marks, "").trim() }.toList()
    }
    return lines.filter { it.isNotBlank() }.distinct().take(max).map { if (it.length > 60) it.take(57).trimEnd() + "…" else it }
}

/**
 * A small update card (not a wall of release notes): icon, version and size, a few
 * highlights, and one button. Downloading and installing happen in the same card.
 */
@Composable
fun UpdateSheet(state: UpdateState, onUpdate: () -> Unit, onLater: () -> Unit, onOpenPermission: () -> Unit) = CompactDialogText {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val card = if (dark) Color(0xF22C2C2E) else Color(0xF7F9F9FB)
    val busy = state is UpdateState.Downloading
    val tapOutside = remember { MutableInteractionSource() }
    val icon = remember {
        try { context.packageManager.getApplicationIcon(context.packageName) } catch (_: Exception) { null }
            ?.let { d -> d.toBitmap(128, 128).asImageBitmap() }
    }
    val version = when (state) {
        is UpdateState.Available -> state.version; is UpdateState.Downloading -> state.version
        is UpdateState.NeedsPermission -> state.version; is UpdateState.Installing -> state.version
        is UpdateState.Failed -> state.version
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))
            .clickable(interactionSource = tapOutside, indication = null) { if (!busy) onLater() }
    ) {
        Column(
            Modifier.align(Alignment.BottomCenter).systemBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp).widthIn(max = 400.dp).fillMaxWidth()
                .clip(RoundedCornerShape(24.dp)).background(card)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) Image(icon, null, Modifier.size(44.dp).clip(RoundedCornerShape(11.dp)))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    androidx.compose.material3.Text("iOS Keyboard ${version.removePrefix("v")}", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = text)
                    val line = when (state) {
                        is UpdateState.Available -> if (state.sizeBytes > 0) tr("{0} MB · New update").replace("{0}", (state.sizeBytes / 1_000_000).toString()) else tr("New update")
                        is UpdateState.Downloading -> tr("Downloading… {0}%").replace("{0}", state.percent.toString())
                        is UpdateState.Installing -> tr("Installing…")
                        is UpdateState.NeedsPermission -> tr("One permission needed")
                        is UpdateState.Failed -> tr("Couldn't update")
                    }
                    androidx.compose.material3.Text(line, fontSize = 13.sp, color = sub, maxLines = 1)
                }
            }

            when (state) {
                is UpdateState.Available -> if (state.highlights.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    for (h in state.highlights) Row(Modifier.padding(vertical = 2.dp)) {
                        androidx.compose.material3.Text("•", fontSize = 14.sp, color = sub, modifier = Modifier.width(14.dp))
                        androidx.compose.material3.Text(h, fontSize = 14.sp, color = text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                is UpdateState.Downloading -> {
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)).background(glassCapsule(dark))) {
                        Box(Modifier.fillMaxWidth(state.percent.coerceIn(2, 100) / 100f).height(5.dp).clip(RoundedCornerShape(50))
                            .background(if (dark) Color(0xFFF2F2F7) else Color(0xFF1C1C1E)))
                    }
                }
                is UpdateState.NeedsPermission -> {
                    Spacer(Modifier.height(12.dp))
                    Text("Allow iOS Keyboard to install updates, then come back. The update continues by itself.", fontSize = 14.sp, color = text)
                }
                is UpdateState.Failed -> {
                    Spacer(Modifier.height(12.dp))
                    androidx.compose.material3.Text(state.message, fontSize = 14.sp, color = text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                is UpdateState.Installing -> Unit
            }

            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!busy) GlassCapsuleButton("Later", onLater, Modifier.weight(1f))
                when (state) {
                    is UpdateState.Available -> GlassCapsuleButton("Update", onUpdate, Modifier.weight(1f), prominent = true)
                    is UpdateState.NeedsPermission -> GlassCapsuleButton("Allow", onOpenPermission, Modifier.weight(1f), prominent = true)
                    is UpdateState.Failed -> GlassCapsuleButton("Try Again", onUpdate, Modifier.weight(1f), prominent = true)
                    else -> Unit
                }
            }
        }
    }
}
