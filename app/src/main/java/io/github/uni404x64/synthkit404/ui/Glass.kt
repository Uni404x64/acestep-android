package io.github.uni404x64.synthkit404.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import io.github.uni404x64.synthkit404.ui.theme.LocalPalette
import io.github.uni404x64.synthkit404.ui.theme.Palette
import io.github.uni404x64.synthkit404.ui.theme.Mono
import io.github.uni404x64.synthkit404.ui.theme.SectionStyle

/** The shape for a panel, card, field or button: the theme's corner radius, else [default]. */
@Composable
@ReadOnlyComposable
fun themedShape(default: Dp): Shape = RoundedCornerShape(LocalPalette.current.cornerRadius ?: default)

/** An outline at the theme's width; none at 0 (Compose would draw 0 dp as a hairline). */
fun Modifier.themedBorder(p: Palette, color: Color, shape: Shape): Modifier =
    if (p.borderWidth <= 0.dp) this else border(p.borderWidth, color, shape)

private fun Outline.toPath(): Path = when (this) {
    is Outline.Rectangle -> Path().apply { addRect(rect) }
    is Outline.Rounded -> Path().apply { addRoundRect(roundRect) }
    is Outline.Generic -> path
}

/**
 * Outer glow: a blur outside the shape only (BlurMaskFilter OUTER), so translucent glass
 * shows nothing of it inside. Put it before clip(). Radius 0 adds no modifier, so it
 * costs nothing. Path and paint are cached until the size or the theme changes.
 */
fun Modifier.themedGlow(p: Palette, shape: Shape, on: Boolean = true): Modifier =
    if (!on || p.glowRadius <= 0.dp || p.glowColor.alpha <= 0f) this else drawWithCache {
        val path = shape.createOutline(size, layoutDirection, this).toPath().asAndroidPath()
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = p.glowColor.toArgb()
            maskFilter = android.graphics.BlurMaskFilter(p.glowRadius.toPx(), android.graphics.BlurMaskFilter.Blur.OUTER)
        }
        onDrawBehind { drawIntoCanvas { it.nativeCanvas.drawPath(path, paint) } }
    }

/**
 * Inner shadow: a blurred stroke along the edge, kept inside the shape. Drawn over the
 * content, at the edges only. Blur and spread 0 add no modifier.
 */
fun Modifier.themedInset(p: Palette, shape: Shape): Modifier =
    if (p.insetBlur <= 0.dp && p.insetSpread <= 0.dp) this else drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this).toPath()
        val native = outline.asAndroidPath()
        val blur = p.insetBlur.toPx()
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = maxOf(2f * p.insetSpread.toPx(), 1f) + blur
            color = p.insetColor.toArgb()
            if (blur > 0f) maskFilter = android.graphics.BlurMaskFilter(blur, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        onDrawWithContent {
            drawContent()
            clipPath(outline) { drawIntoCanvas { it.nativeCanvas.drawPath(native, paint) } }
        }
    }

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
    val shape = themedShape(radius)
    Column(
        modifier
            .themedGlow(p, shape)
            .clip(shape)
            .background(p.glass)
            .themedInset(p, shape)
            .themedBorder(p, p.border, shape)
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
            .themedGlow(p, themedShape(14.dp), on = enabled)
            .clip(themedShape(14.dp))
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
            shape = themedShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = c, contentColor = if (p.light) Color.White else Color.Black),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        ) { Text(text, fontWeight = FontWeight.SemiBold) }
    } else {
        OutlinedButton(
            onClick = onClick, enabled = enabled, modifier = modifier.defaultMinSize(minHeight = 48.dp),
            shape = themedShape(12.dp),
            border = if (p.borderWidth <= 0.dp) null else BorderStroke(p.borderWidth, c.copy(alpha = if (enabled) 0.55f else 0.2f)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = c),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        ) { Text(text, fontWeight = FontWeight.SemiBold) }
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
    centered: Boolean = false,
) {
    val p = LocalPalette.current
    val shape = p.cornerRadius?.let { RoundedCornerShape(it) } ?: RoundedCornerShape(50)
    val base = modifier
        .defaultMinSize(minHeight = 40.dp)
        .themedGlow(p, shape, on = selected)
        .clip(shape)
        .background(if (selected) p.accent.copy(alpha = 0.16f) else p.surface.copy(alpha = p.surface.alpha * 0.6f))
        .themedBorder(p, if (selected) p.accent else p.border, shape)
    val clickable = if (onLongClick != null) {
        base.combinedClickableCompat(onClick, onLongClick)
    } else {
        base.clickable(onClick = onClick)
    }
    Row(
        clickable.padding(horizontal = if (centered) 6.dp else 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (centered) Arrangement.Center else Arrangement.Start,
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
        focusedBorderColor = if (p.borderWidth <= 0.dp) Color.Transparent else p.borderActive,
        unfocusedBorderColor = if (p.borderWidth <= 0.dp) Color.Transparent else p.border,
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
    val p = LocalPalette.current
    val shape = themedShape(12.dp)
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, maxLines = 1) },
        placeholder = { Text(placeholder, maxLines = 1) },
        singleLine = true,
        modifier = modifier.themedInset(p, shape),
        textStyle = TextStyle(fontFamily = if (numeric) Mono else null, fontSize = 14.sp),
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text),
        colors = glassFieldColors(),
        shape = shape,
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

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun Modifier.combinedClickableCompat(onClick: () -> Unit, onLongClick: () -> Unit): Modifier =
    this.then(Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick))

/**
 * A panel over the screen with a title and Done: the controls behind a row
 * (Tune) or a song's More menu (Library). Tap outside or Done to close.
 */
@Composable
fun PanelDialog(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier.fillMaxWidth().systemBarsPadding().imePadding().padding(horizontal = 14.dp, vertical = 24.dp)
                .themedGlow(p, themedShape(18.dp))
                .clip(themedShape(18.dp))
                .background(p.panelBase.copy(alpha = maxOf(p.panelAlpha, 0.96f)))
                .themedInset(p, themedShape(18.dp))
                .themedBorder(p, p.border, themedShape(18.dp)),
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = p.accent, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f),
                    maxLines = 2)
                Box(
                    Modifier.defaultMinSize(minHeight = 48.dp, minWidth = 48.dp).clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onClose).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("Done", color = p.accent, fontWeight = FontWeight.SemiBold) }
            }
            Column(
                Modifier.fillMaxWidth().weight(1f, fill = false)
                    .verticalScroll(androidx.compose.foundation.rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
        }
    }
}
