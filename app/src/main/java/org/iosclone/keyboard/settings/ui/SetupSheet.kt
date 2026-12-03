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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.iosclone.keyboard.i18n.tr

/** One choice on the setup card. */
data class SetupChoice(val title: String, val subtitle: String, val initial: Boolean)

/**
 * First-run setup (1.6.0, tiny APK): a Liquid Glass card asking which optional parts to
 * download. Nothing is downloaded unless the user turns it on; all of it can be changed
 * later in Settings.
 */
@Composable
fun SetupSheet(
    choices: List<SetupChoice>,
    onContinue: (List<Boolean>) -> Unit,
    onSkip: () -> Unit
) = CompactDialogText {
    val dark = isSystemInDarkTheme()
    val text = if (dark) IOSDarkText else IOSLightText
    val sub = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val values = remember { choices.map { mutableStateOf(it.initial) } }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val appear by animateFloatAsState(if (shown) 1f else 0f, tween(260), label = "setup")

    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f * appear))) {
        Column(
            Modifier.align(Alignment.BottomCenter).systemBarsPadding()
                .padding(12.dp).widthIn(max = 420.dp).fillMaxWidth()
                .alpha(appear)
                .clip(RoundedCornerShape(28.dp))
                .background(glassCard(dark).copy(alpha = if (dark) 0.94f else 0.96f))
                .border(0.8.dp, glassEdge(dark), RoundedCornerShape(28.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(20.dp)
        ) {
            androidx.compose.material3.Text(tr("Set Up iOS Keyboard"), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = text)
            Spacer(Modifier.height(4.dp))
            androidx.compose.material3.Text(tr("The app is small. Pick what to download; you can change any of it later in Settings."),
                fontSize = 14.sp, color = sub)
            Spacer(Modifier.height(14.dp))
            Column(Modifier.clip(RoundedCornerShape(18.dp)).background(glassCapsule(dark))) {
                choices.forEachIndexed { i, c ->
                    var on by values[i]
                    Row(
                        Modifier.fillMaxWidth()
                            .toggleable(value = on, role = Role.Switch, onValueChange = { on = it })
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            androidx.compose.material3.Text(tr(c.title), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = text)
                            androidx.compose.material3.Text(c.subtitle, fontSize = 12.sp, color = sub)
                        }
                        Switch(
                            checked = on, onCheckedChange = null,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = if (dark) Color(0xFF8E8E93) else Color(0xFF3A3A3C),
                                checkedBorderColor = Color.Transparent,
                                uncheckedThumbColor = Color.White,
                                uncheckedTrackColor = if (dark) Color(0x52787880) else Color(0x29787880),
                                uncheckedBorderColor = Color.Transparent
                            )
                        )
                    }
                    if (i < choices.lastIndex) Box(Modifier.fillMaxWidth().padding(start = 14.dp).height(0.5.dp).background(sub.copy(alpha = 0.25f)))
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassCapsuleButton("Skip", onSkip, Modifier.weight(1f))
                GlassCapsuleButton("Continue", { onContinue(values.map { it.value }) }, Modifier.weight(1f), prominent = true)
            }
        }
    }
}
