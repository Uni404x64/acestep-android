package io.github.uni404x64.synthkit404.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.Mono
import io.github.uni404x64.synthkit404.ui.theme.SectionStyle

/**
 * Glass card: translucent panel color (Panel Opacity slider) + thin accent
 * border. Never blurred: in Compose a blur on the card would blur its own
 * text and buttons. Only the background canvas is blurred.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    padding: Dp = 14.dp,
    radius: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalPalette.current
    Column(
        modifier
            .clip(RoundedCornerShape(radius))
            .background(p.glass)
            .border(1.dp, p.border, RoundedCornerShape(radius))
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    val p = LocalPalette.current
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text.uppercase(), style = SectionStyle, color = p.accent, modifier = Modifier.weight(1f))
        trailing()
    }
}

/** Primary action: cyan-ish gradient from the accent into the purple. */
@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: List<Color>? = null,
    textColor: Color? = null,
) {
    val p = LocalPalette.current
    val brush = Brush.horizontalGradient(colors ?: listOf(p.accent, p.accent.copy(alpha = 0.75f), p.purple))
    Box(
        modifier
            .defaultMinSize(minHeight = 50.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (enabled) brush else Brush.horizontalGradient(listOf(p.surface2, p.surface2)))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = textColor ?: if (enabled) (if (p.light) Color.White else Color.Black) else p.text3,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            textAlign = TextAlign.Center,
        )
    }
}

/** Compact outlined action, 48dp tall. */
@Composable
fun GhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color? = null,
    filled: Boolean = false,
) {
    val p = LocalPalette.current
    val c = color ?: p.accent
    if (filled) {
        Button(
            onClick = onClick, enabled = enabled, modifier = modifier.defaultMinSize(minHeight = 48.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = c, contentColor = if (p.light) Color.White else Color.Black),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        ) { Text(text, fontWeight = FontWeight.SemiBold) }
    } else {
        OutlinedButton(
            onClick = onClick, enabled = enabled, modifier = modifier.defaultMinSize(minHeight = 48.dp),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, c.copy(alpha = if (enabled) 0.55f else 0.2f)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = c),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        ) { Text(text, fontWeight = FontWeight.SemiBold) }
    }
}

/** Round corner button for the docked bars (44dp+ target). */
@Composable
fun CornerButton(label: String, active: Boolean, onClick: () -> Unit, badge: Int = 0) {
    val p = LocalPalette.current
    Box(contentAlignment = Alignment.TopEnd) {
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(if (active) p.accent.copy(alpha = 0.18f) else p.glass)
                .border(1.dp, if (active) p.borderActive else p.border, CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Text(label, fontSize = 20.sp) }
        if (badge > 0) {
            Box(
                Modifier.size(18.dp).clip(CircleShape).background(p.accent),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (badge > 9) "9+" else badge.toString(),
                    fontSize = 10.sp, color = if (p.light) Color.White else Color.Black, fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/** Selectable pill (mode bar, tags, toggles). */
@Composable
fun Pill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: String? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(50)
    val base = modifier
        .defaultMinSize(minHeight = 40.dp)
        .clip(shape)
        .background(if (selected) p.accent.copy(alpha = 0.16f) else p.surface.copy(alpha = 0.6f))
        .border(1.dp, if (selected) p.accent else p.border, shape)
    val clickable = if (onLongClick != null) {
        base.combinedClickableCompat(onClick, onLongClick)
    } else {
        base.clickable(onClick = onClick)
    }
    Row(
        clickable.padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) Text(leading, color = p.yellow, fontSize = 13.sp, modifier = Modifier.padding(end = 4.dp))
        Text(text, color = if (selected) p.accent else p.text, fontSize = 14.sp, maxLines = 1)
    }
}

@Composable
fun glassFieldColors(): TextFieldColors {
    val p = LocalPalette.current
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = p.input,
        unfocusedContainerColor = p.input,
        disabledContainerColor = p.input,
        focusedBorderColor = p.borderActive,
        unfocusedBorderColor = p.border,
        focusedLabelColor = p.accent,
        unfocusedLabelColor = p.text2,
        cursorColor = p.accent,
        focusedTextColor = p.text,
        unfocusedTextColor = p.text,
        focusedPlaceholderColor = p.text3,
        unfocusedPlaceholderColor = p.text3,
    )
}

/** Single-line field for the settings grid; monospace numbers. */
@Composable
fun GridField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    numeric: Boolean = false,
    placeholder: String = "",
    trailing: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, maxLines = 1) },
        placeholder = { Text(placeholder, maxLines = 1) },
        singleLine = true,
        modifier = modifier,
        textStyle = TextStyle(fontFamily = if (numeric) Mono else null, fontSize = 14.sp),
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text),
        colors = glassFieldColors(),
        shape = RoundedCornerShape(12.dp),
        trailingIcon = trailing,
    )
}

/** Two cells per row, never three: readable on a phone. */
@Composable
fun GridRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
fun DimText(text: String, modifier: Modifier = Modifier, mono: Boolean = false) {
    val p = LocalPalette.current
    Text(text, color = p.text2, fontSize = 13.sp, fontFamily = if (mono) Mono else null, modifier = modifier)
}

@Composable
fun Tappable(modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(modifier.clickable(onClick = onClick)) { content() }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun Modifier.combinedClickableCompat(onClick: () -> Unit, onLongClick: () -> Unit): Modifier =
    this.then(Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick))
