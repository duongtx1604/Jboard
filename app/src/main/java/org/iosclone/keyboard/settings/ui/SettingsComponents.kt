package org.iosclone.keyboard.settings.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DividerDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun IOSSectionHeader(title: String) {
    val dark = isSystemInDarkTheme()
    val textColor = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary

    Text(
        text = title.uppercase(),
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = textColor,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 6.dp, end = 16.dp)
    )
}

@Composable
fun IOSGroupedCard(content: @Composable ColumnScope.() -> Unit) {
    val dark = isSystemInDarkTheme()
    val bgColor = if (dark) IOSDarkCardBackground else IOSLightCardBackground

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor),
        content = content
    )
}

@Composable
fun IOSSettingsToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    showDivider: Boolean = true
) {
    val dark = isSystemInDarkTheme()
    val primaryText = if (dark) IOSDarkText else IOSLightText
    val secondaryText = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val separatorColor = if (dark) IOSDarkSeparator else IOSLightSeparator

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, fontSize = 16.sp, color = primaryText)
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        fontSize = 13.sp,
                        color = secondaryText,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = IOSGreen,
                    uncheckedThumbColor = Color.White,
                    uncheckedTrackColor = if (dark) Color(0xFF39393D) else Color(0xFFE9E9EA),
                    uncheckedBorderColor = Color.Transparent
                )
            )
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 16.dp),
                thickness = 0.5.dp,
                color = separatorColor
            )
        }
    }
}

@Composable
fun IOSSettingsSliderRow(
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    valueDisplay: String = "${value.toInt()}%",
    showDivider: Boolean = true
) {
    val dark = isSystemInDarkTheme()
    val primaryText = if (dark) IOSDarkText else IOSLightText
    val secondaryText = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val separatorColor = if (dark) IOSDarkSeparator else IOSLightSeparator

    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = title, fontSize = 16.sp, color = primaryText)
                Spacer(modifier = Modifier.weight(1f))
                Text(text = valueDisplay, fontSize = 14.sp, color = secondaryText)
            }
            Slider(
                value = value,
                onValueChange = onValueChange,
                valueRange = valueRange,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = if (dark) IOSBlueDark else IOSBlue,
                    inactiveTrackColor = if (dark) Color(0xFF39393D) else Color(0xFFE9E9EA)
                ),
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 16.dp),
                thickness = 0.5.dp,
                color = separatorColor
            )
        }
    }
}

@Composable
fun IOSSettingsActionRow(
    title: String,
    subtitle: String? = null,
    trailingText: String? = null,
    titleColor: Color? = null,
    onClick: () -> Unit,
    showChevron: Boolean = true,
    showDivider: Boolean = true
) {
    val dark = isSystemInDarkTheme()
    val primaryText = if (dark) IOSDarkText else IOSLightText
    val secondaryText = if (dark) IOSDarkTextSecondary else IOSLightTextSecondary
    val separatorColor = if (dark) IOSDarkSeparator else IOSLightSeparator

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, fontSize = 16.sp, color = titleColor ?: primaryText)
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        fontSize = 13.sp,
                        color = secondaryText,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            if (trailingText != null) {
                Text(
                    text = trailingText,
                    fontSize = 15.sp,
                    color = secondaryText,
                    modifier = Modifier.padding(end = 4.dp)
                )
            }
            if (showChevron) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = secondaryText,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 16.dp),
                thickness = 0.5.dp,
                color = separatorColor
            )
        }
    }
}


/**
 * iOS keeps alerts and sheets compact: their text grows with the system font size only
 * a little. Large font / display sizes (common defaults on some phones) otherwise blow
 * dialogs up past the screen.
 */
@Composable
fun CompactDialogText(content: @Composable () -> Unit) {
    val d = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, d.fontScale.coerceAtMost(1.1f)),
        content = content
    )
}

/** Lists and step-by-step text read better left-aligned; short alerts stay centred as on iOS. */
internal fun alertMessageAlign(message: String): TextAlign =
    if (message.length > 220 || Regex("(?m)^\\s*(•|-|\\d+\\.)\\s").containsMatchIn(message)) TextAlign.Start else TextAlign.Center

/** Description of an iOS-style action sheet: a title and a list of options to pick from. */
data class IOSActionSheetSpec(
    val title: String,
    val options: List<String>,
    val selectedIndex: Int = -1,
    val onSelect: (Int) -> Unit
)

/** Description of an iOS-style alert: title, message, optional text input and up to three buttons. */
data class IOSAlertSpec(
    val title: String,
    val message: String? = null,
    val inputInitial: String? = null,
    val inputHint: String? = null,
    val inputPassword: Boolean = false,
    val confirmText: String = "OK",
    val dismissText: String? = null,
    val neutralText: String? = null,
    val destructive: Boolean = false,
    val onConfirm: (String) -> Unit = {},
    val onNeutral: () -> Unit = {}
)

private val IOSSheetBackgroundDark = Color(0xF21C1C1E)
private val IOSSheetBackgroundLight = Color(0xF2F6F6F6)

@Composable
private fun Modifier.noRippleClickable(onClick: () -> Unit): Modifier = this.clickable(
    interactionSource = remember { MutableInteractionSource() },
    indication = null,
    onClick = onClick
)

/**
 * iOS-style action sheet: dimmed scrim, grouped rounded cards sliding up from the bottom,
 * a checkmark on the selected option and a separate Cancel card — as on iOS.
 */
@Composable
fun IOSActionSheet(spec: IOSActionSheetSpec, onDismiss: () -> Unit) = CompactDialogText {
    val dark = isSystemInDarkTheme()
    val bg = if (dark) IOSSheetBackgroundDark else IOSSheetBackgroundLight
    val textColor = if (dark) IOSDarkText else IOSLightText
    val accent = if (dark) IOSBlueDark else IOSBlue
    val separator = if (dark) IOSDarkSeparator else IOSLightSeparator
    val sheetInteraction = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(interactionSource = sheetInteraction, indication = null) { onDismiss() }
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .systemBarsPadding()
                .padding(start = 8.dp, end = 8.dp, bottom = 8.dp, top = 24.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .fillMaxHeight(0.7f, keepShort = true)
        ) {
            // The options scroll when they don't fit (e.g. long shortcut lists), so the
            // sheet never runs off the screen.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(14.dp))
                    .background(bg)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = spec.title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = IOSDarkTextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp, bottom = 12.dp)
                )
                spec.options.forEachIndexed { index, option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                spec.onSelect(index)
                                onDismiss()
                            }
                            .padding(horizontal = 18.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = option,
                            fontSize = 17.sp,
                            color = textColor,
                            modifier = Modifier.weight(1f)
                        )
                        if (index == spec.selectedIndex) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    if (index != spec.options.lastIndex) {
                        HorizontalDivider(thickness = 0.5.dp, color = separator.copy(alpha = 0.6f))
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(bg)
            ) {
                Text(
                    text = "Cancel",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .noRippleClickable { onDismiss() }
                        .padding(vertical = 15.dp)
                )
            }
        }
    }
}

/**
 * iOS-style alert: centered rounded card with title, message, optional text field
 * and a divided button row (Cancel / optional neutral / Confirm).
 */
@Composable
fun IOSAlertDialog(spec: IOSAlertSpec, onDismiss: () -> Unit) = CompactDialogText {
    var input by remember(spec) { mutableStateOf(spec.inputInitial ?: "") }
    val dark = isSystemInDarkTheme()
    val cardBg = if (dark) Color(0xF22C2C2E) else Color(0xF2F2F2F2)
    val textColor = if (dark) IOSDarkText else IOSLightText
    val accent = if (dark) IOSBlueDark else IOSBlue
    val separator = if (dark) IOSDarkSeparator else IOSLightSeparator
    val fieldBg = if (dark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF)
    val alertInteraction = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.4f))
            .clickable(interactionSource = alertInteraction, indication = null) { onDismiss() }
    ) {
        // iOS alerts are a fixed 270pt card, at most ~70% of the screen tall.
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .systemBarsPadding()
                .imePadding()
                .padding(24.dp)
                .width(270.dp)
                .fillMaxHeight(0.75f, keepShort = true)
                .clip(RoundedCornerShape(14.dp))
                .background(cardBg)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
        ) {
          // Title, message and field scroll inside the card; the buttons always stay visible.
          Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
          ) {
            Spacer(modifier = Modifier.height(19.dp))
            Text(
                text = spec.title,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = textColor,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            )
            spec.message?.let { message ->
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = message,
                    fontSize = 13.sp,
                    color = textColor,
                    textAlign = alertMessageAlign(message),
                    lineHeight = 17.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                )
            }
            if (spec.inputInitial != null || spec.inputHint != null) {
                Spacer(modifier = Modifier.height(12.dp))
                BasicTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    textStyle = TextStyle(color = textColor, fontSize = 13.sp),
                    visualTransformation = if (spec.inputPassword) PasswordVisualTransformation() else VisualTransformation.None,
                    decorationBox = { innerField ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(fieldBg)
                                .padding(horizontal = 8.dp, vertical = 7.dp)
                        ) {
                            if (input.isEmpty()) {
                                Text(
                                    text = spec.inputHint ?: "",
                                    fontSize = 13.sp,
                                    color = IOSDarkTextSecondary
                                )
                            }
                            innerField()
                        }
                    }
                )
            }
            Spacer(modifier = Modifier.height(19.dp))
          }
            HorizontalDivider(thickness = 0.5.dp, color = separator.copy(alpha = 0.6f))
            // iOS stacks the buttons when there are three or the labels are long.
            data class Btn(val text: String, val color: Color, val bold: Boolean, val action: () -> Unit)
            val buttons = buildList {
                add(Btn(spec.confirmText, if (spec.destructive) Color(0xFFFF3B30) else accent, true) { spec.onConfirm(input); onDismiss() })
                spec.neutralText?.let { add(Btn(it, accent, false) { spec.onNeutral(); onDismiss() }) }
                spec.dismissText?.let { add(Btn(it, textColor, false) { onDismiss() }) }
            }
            val stacked = buttons.size > 2 || buttons.any { it.text.length > 11 }
            if (stacked) {
                buttons.forEachIndexed { i, b ->
                    Row(Modifier.fillMaxWidth().height(44.dp)) { AlertButton(text = b.text, color = b.color, bold = b.bold, onClick = b.action) }
                    if (i < buttons.lastIndex) HorizontalDivider(thickness = 0.5.dp, color = separator.copy(alpha = 0.6f))
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    buttons.reversed().forEachIndexed { i, b ->
                        AlertButton(text = b.text, color = b.color, bold = b.bold, onClick = b.action)
                        if (i < buttons.lastIndex) VerticalDivider(thickness = 0.5.dp, color = separator.copy(alpha = 0.6f))
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.AlertButton(text: String, color: Color, bold: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .height(44.dp)
            .noRippleClickable(onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = text,
            fontSize = 17.sp,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            color = color,
            textAlign = TextAlign.Center
        )
    }
}

/** Caps a dialog's height at [fraction] of the available space without stretching short ones. */
internal fun Modifier.fillMaxHeight(fraction: Float, keepShort: Boolean): Modifier =
    if (!keepShort) this.then(Modifier.fillMaxHeight(fraction))
    else this.then(Modifier.layout { measurable, constraints ->
        val max = if (constraints.hasBoundedHeight) (constraints.maxHeight * fraction).toInt() else constraints.maxHeight
        val p = measurable.measure(constraints.copy(maxHeight = max.coerceAtLeast(constraints.minHeight)))
        layout(p.width, p.height) { p.place(0, 0) }
    })
