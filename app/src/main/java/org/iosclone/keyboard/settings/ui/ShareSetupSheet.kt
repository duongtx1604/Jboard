package org.iosclone.keyboard.settings.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.iosclone.keyboard.i18n.tr
import org.iosclone.keyboard.settings.ShareSetup

/** Opened from a setup link (Settings shows the import card). */
object SharedSetupStart { @Volatile var pendingCode: String? = null }

/**
 * Share My Setup (1.6.0): what goes into the link, what never does, and Copy / Share.
 */
@Composable
fun ShareSetupSheet(summary: ShareSetup.Summary, onCopy: () -> Unit, onShare: () -> Unit, onDone: () -> Unit) = CompactDialogText {
    val dark = isSystemInDarkTheme()
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val appear by animateFloatAsState(if (shown) 1f else 0f, tween(240), label = "share")
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f * appear))
            .tapOutsideToClose { onDone() }
    ) {
        Column(
            Modifier.align(Alignment.BottomCenter).systemBarsPadding()
                .padding(12.dp).widthIn(max = 420.dp).fillMaxWidth()
                .alpha(appear)
                .clip(RoundedCornerShape(28.dp))
                .background(glassCard(dark).copy(alpha = if (dark) 0.98f else 0.985f))
                .border(0.8.dp, glassEdge(dark), RoundedCornerShape(28.dp))
                .keepTapsInside()
                .padding(20.dp)
        ) {
            Text(tr("Share My Setup"), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text)
            Spacer(Modifier.height(4.dp))
            Text(tr("One link with your keyboard's look and layout. Anyone with iOS Keyboard can open it and use the same setup."), fontSize = 14.sp, color = sub)
            Spacer(Modifier.height(14.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(glassCapsule(dark)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Line(true, tr(if (summary.customLook) "Custom theme and colours" else "Theme (iOS look)"), text)
                Line(true, tr("Settings: {0} (layout, rows, sounds, haptics, fonts, size)").replace("{0}", summary.settings.toString()), text)
                if (summary.layouts > 0) Line(true, tr("Custom layouts: {0}").replace("{0}", summary.layouts.toString()), text)
                if (summary.images > 0) Line(true, tr("Key pictures: {0}").replace("{0}", summary.images.toString()), text)
                summary.font?.let { Line(true, tr("Key font: {0}").replace("{0}", it), text) }
                if (summary.fontTooBig) Line(false, tr("Your imported key font is too big for a link; it shows as Default"), sub)
                Line(false, tr("Never included: API keys, learned words, clipboard, text replacements"), sub)
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassCapsuleButton("Copy Link", onCopy, Modifier.weight(1f))
                GlassCapsuleButton("Share…", onShare, Modifier.weight(1f), prominent = true)
            }
        }
    }
}

@Composable
private fun Line(included: Boolean, label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(20.dp).clip(CircleShape).background(if (included) Color(0xFF34C759) else Color(0xFF8E8E93).copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center) {
            Text(if (included) "✓" else "–", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        Text(label, fontSize = 14.sp, color = color, modifier = Modifier.padding(start = 10.dp))
    }
}
