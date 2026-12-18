package org.iosclone.keyboard.settings.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.iosclone.keyboard.i18n.tr

/**
 * iOS 26 Liquid Glass switch: a capsule track, a white thumb that springs across, and
 * while it's held the thumb stretches into a clear glass lens (like iOS 26).
 */
@Composable
fun IOSGlassSwitch(checked: Boolean, enabled: Boolean = true, pressed: Boolean = false, modifier: Modifier = Modifier) {
    val dark = isSystemInDarkTheme()
    // Authentic Apple iOS green for ON, crisp neutral grey for OFF so states are unmistakable.
    val trackOn = if (dark) Color(0xFF30D158) else Color(0xFF34C759)
    val trackOff = if (dark) Color(0xFF39393D) else Color(0xFFE5E5EA)
    val track by animateColorAsState(if (checked) trackOn else trackOff, tween(220), label = "track")
    val thumbW by animateDpAsState(if (pressed) 36.dp else 27.dp, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium), label = "thumbW")
    val travel by animateFloatAsState(if (checked) 1f else 0f, spring(dampingRatio = 0.62f, stiffness = 520f), label = "thumbX")
    val glass by animateFloatAsState(if (pressed) 1f else 0f, tween(140), label = "glass")
    val trackW = 51.dp; val trackH = 31.dp; val inset = 2.dp
    val x = inset + (trackW - inset * 2 - thumbW) * travel
    Box(
        modifier.size(trackW, trackH).clip(RoundedCornerShape(50)).background(track)
            .then(if (enabled) Modifier else Modifier.background(Color.Transparent))
    ) {
        Box(
            Modifier.offset(x = x, y = inset).size(thumbW, trackH - inset * 2)
                .shadow((2.5f * (1 - glass)).dp + 1.dp, RoundedCornerShape(50), ambientColor = Color(0x33000000), spotColor = Color(0x40000000))
                .clip(RoundedCornerShape(50))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 1f - 0.55f * glass),
                            Color.White.copy(alpha = 1f - 0.75f * glass)
                        )
                    )
                )
                .border(
                    (0.6f + 0.6f * glass).dp,
                    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.9f), Color.White.copy(alpha = 0.25f + 0.2f * glass))),
                    RoundedCornerShape(50)
                )
        )
    }
}

/** iOS row press: the row greys a little while held (no Material ripple). */
@Composable
fun Modifier.iosPressHighlight(source: MutableInteractionSource): Modifier {
    val dark = isSystemInDarkTheme()
    val pressed by source.collectIsPressedAsState()
    val c by animateColorAsState(
        if (pressed) (if (dark) Color(0x1FFFFFFF) else Color(0x14000000)) else Color.Transparent,
        tween(if (pressed) 60 else 260), label = "press"
    )
    return this.background(c)
}

/** Where each settings section starts (filled in by [IOSSectionHeader]), for the jump bar. */
class SectionJumps { val offsets = mutableStateMapOf<String, Int>() }
val LocalSectionJumps = staticCompositionLocalOf<SectionJumps?> { null }

/** One chip of the jump bar: its label and the section header it goes to (a prefix is enough). */
data class SectionChip(val label: String, val header: String)

/**
 * Easy-to-reach sections: a row of glass capsules under the title. Tapping one glides to
 * that section; the chip of the section on screen lights up and stays in view.
 */
@Composable
fun SectionJumpBar(chips: List<SectionChip>, jumps: SectionJumps, scroll: androidx.compose.foundation.ScrollState, modifier: Modifier = Modifier) {
    val dark = isSystemInDarkTheme()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val slack = with(density) { 48.dp.roundToPx() }
    fun offsetOf(c: SectionChip) = jumps.offsets.entries.firstOrNull { it.key.startsWith(c.header) }?.value
    val current = chips.indices.lastOrNull { i -> offsetOf(chips[i])?.let { it <= scroll.value + slack } == true } ?: 0
    val rowState = rememberLazyListState()
    LaunchedEffect(current) { rowState.animateScrollToItem((current - 1).coerceAtLeast(0)) }
    LazyRow(
        state = rowState,
        modifier = modifier.fillMaxWidth().height(44.dp).testTag("jumpBar"),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        itemsIndexed(chips) { i, c ->
            val on = i == current
            val bg by animateColorAsState(
                if (on) (if (dark) Color(0xFFF2F2F7) else Color(0xFF1C1C1E)) else glassCapsule(dark), tween(220), label = "chip"
            )
            val fg by animateColorAsState(
                if (on) (if (dark) Color(0xFF1C1C1E) else Color.White) else (if (dark) IOSDarkText else IOSLightText), tween(220), label = "chipText"
            )
            val src = remember { MutableInteractionSource() }
            val pressed by src.collectIsPressedAsState()
            val scale by animateFloatAsState(if (pressed) 0.94f else 1f, spring(dampingRatio = 0.55f, stiffness = 700f), label = "chipScale")
            Box(
                Modifier
                    .scale(scale)
                    .clip(RoundedCornerShape(50))
                    .background(bg)
                    .border(0.6.dp, if (on) Color.Transparent else glassEdge(dark).copy(alpha = if (dark) 0.14f else 0.8f), RoundedCornerShape(50))
                    .testTag("jump_" + c.header)
                    .clickable(interactionSource = src, indication = null) {
                        // The first chip goes all the way up (App Language and Setup sit above it).
                        if (i == 0) scope.launch { scroll.animateScrollTo(0, tween(520)) }
                        else offsetOf(c)?.let { y -> scope.launch { scroll.animateScrollTo((y - with(density) { 4.dp.roundToPx() }).coerceAtLeast(0), tween(520)) } }
                    }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) { Text(tr(c.label), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1) }
        }
    }
}


/**
 * Sheets: a tap on the dimmed backdrop closes; taps on the card stay in it. Done with
 * pointer input (not clickable) so screen readers still see every control inside.
 */
fun Modifier.tapOutsideToClose(onClose: () -> Unit): Modifier =
    this.pointerInput(onClose) { detectTapGestures(onTap = { onClose() }) }

fun Modifier.keepTapsInside(): Modifier = this.pointerInput(Unit) { detectTapGestures { } }
