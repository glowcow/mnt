package dev.glowcow.mnt.ui.components

import android.content.pm.ActivityInfo
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import dev.glowcow.mnt.R
import dev.glowcow.mnt.ui.theme.AppFont
import dev.glowcow.mnt.ui.theme.MntIcons
import dev.glowcow.mnt.ui.theme.MntTheme
import dev.glowcow.mnt.ui.theme.inked
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** Rounded block of rows on the grouped background. */
@Composable
fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MntTheme.colors.group), content = content)
}

@Composable
fun GroupDivider() {
    Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(1.dp).background(MntTheme.colors.line))
}

/**
 * A row of a [Group]. A clickable one ends with a chevron unless it brings its own [trailing]; an icon is
 * `text` at 22 dp unless told otherwise; [below] stands under the text, so icon and chevron centre on all of it.
 */
@Composable
fun GroupRow(
    title: String,
    modifier: Modifier = Modifier,
    titleColor: Color = MntTheme.colors.text,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = MntTheme.colors.text,
    iconSize: Dp = 22.dp,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    below: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MntTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick) else Modifier)
            .heightIn(min = 58.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = iconTint, modifier = Modifier.size(iconSize))
        // Beside a value the title keeps its words whole, up to half a phone's width; the value takes what is left.
        Column(if (value == null) Modifier.weight(1f) else Modifier.widthIn(max = TITLE_BESIDE_VALUE), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, Modifier.inked(titleColor), color = titleColor, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            if (subtitle != null) Text(subtitle, color = colors.muted, fontSize = 13.sp)
            below?.invoke()
        }
        if (value != null) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { RunningText(value, colors.muted) }
        }
        when {
            trailing != null -> trailing()
            // The chevron points along the reading direction.
            onClick != null -> Icon(
                MntIcons.Chevron,
                null,
                tint = colors.muted,
                modifier = Modifier.size(18.dp).scale(if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f, 1f),
            )
        }
    }
}

/**
 * One line of [text] that, when it is longer than its place — a long value, a large font on a small phone —
 * runs to its end and back, pausing at each, instead of breaking into lines.
 */
@Composable
fun RunningText(text: String, color: Color, modifier: Modifier = Modifier) {
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    LaunchedEffect(text, scroll.maxValue) {
        val far = scroll.maxValue
        if (far <= 0) {
            scroll.scrollTo(0)
            return@LaunchedEffect
        }
        val millis = (far / with(density) { RUN_SPEED.toPx() } * 1000).toInt()
        while (true) {
            delay(RUN_PAUSE)
            scroll.animateScrollTo(far, tween(millis, easing = LinearEasing))
            delay(RUN_PAUSE)
            scroll.animateScrollTo(0, tween(millis, easing = LinearEasing))
        }
    }
    Text(
        text,
        modifier
            // The side the line goes on past fades out, so it is seen to go on.
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val fade = RUN_FADE.toPx()
                if (scroll.value > 0) drawRect(Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black, endX = fade), size = Size(fade, size.height), blendMode = BlendMode.DstIn)
                if (scroll.value < scroll.maxValue) drawRect(
                    Brush.horizontalGradient(0f to Color.Black, 1f to Color.Transparent, startX = size.width - fade, endX = size.width),
                    topLeft = Offset(size.width - fade, 0f),
                    size = Size(fade, size.height),
                    blendMode = BlendMode.DstIn,
                )
            }
            .horizontalScroll(scroll, enabled = false),
        color = color,
        maxLines = 1,
        softWrap = false,
    )
}

/** A row to tick: one of several that may be on at once. A tap anywhere on it ticks and unticks. */
@Composable
fun CheckRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = MntTheme.colors
    GroupRow(title, onClick = { onChange(!checked) }, trailing = {
        Box(
            Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .then(if (checked) Modifier.background(colors.accent) else Modifier.border(1.5.dp, colors.muted, RoundedCornerShape(6.dp))),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) Icon(MntIcons.Check, null, tint = colors.onAccent, modifier = Modifier.size(16.dp))
        }
    })
}

/** A row with a switch; a tap anywhere on it flips the switch. */
@Composable
fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    var tapped by remember { mutableStateOf(false) }
    GroupRow(title, subtitle = subtitle, onClick = { tapped = true; onChange(!checked) }, trailing = { SwitchMark(checked, tapped) })
}

/** The switch itself: track, border and thumb ride one fraction; it moves only after a tap, else it jumps. */
@Composable
private fun SwitchMark(checked: Boolean, animate: Boolean) {
    val colors = MntTheme.colors
    val fraction = remember { Animatable(if (checked) 1f else 0f) }
    LaunchedEffect(checked) {
        val target = if (checked) 1f else 0f
        if (animate) fraction.animateTo(target, tween(SWITCH_MS)) else fraction.snapTo(target)
    }
    val on = fraction.value
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(
        Modifier.size(52.dp, 32.dp).semantics {
            role = Role.Switch
            toggleableState = ToggleableState(checked)
        },
    ) {
        val radius = size.height / 2
        val edge = 2.dp.toPx()
        drawRoundRect(lerp(colors.chip, colors.accent, on), cornerRadius = CornerRadius(radius))
        drawRoundRect(
            colors.line.copy(alpha = 1f - on),
            Offset(edge / 2, edge / 2),
            Size(size.width - edge, size.height - edge),
            CornerRadius(radius - edge / 2),
            Stroke(edge),
        )
        val x = radius + (size.width - size.height) * (if (rtl) 1f - on else on)
        drawCircle(lerp(colors.line, colors.onAccent, on), (8 + 4 * on).dp.toPx(), Offset(x, radius))
    }
}

private const val SWITCH_MS = 200

/**
 * Bottom sheet in the grouped style. Rows call `pick` with their action: the sheet slides away first,
 * then the action runs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupSheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.(pick: (() -> Unit) -> Unit) -> Unit) {
    val colors = MntTheme.colors
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // Over a page that keeps the system's bars away (a video), the sheet keeps them away too.
    val page = LocalView.current
    val barsAway = remember(page) { page.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.statusBars()) == false }
    // The top stays below the status bar. Material pads the content there by as much of the bar as the sheet has
    // reached, and a sheet about as tall as the screen then rocks between growing by it and fitting without it.
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.statusBarsPadding(),
        sheetState = state,
        containerColor = colors.groupBg,
        contentWindowInsets = { WindowInsets(0) },
    ) {
        // A sheet is a window of its own, and a window shows Display P3 only when asked to.
        val view = LocalView.current
        SideEffect {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
            window.colorMode = ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT
            if (barsAway) {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.text, modifier = Modifier.padding(start = 4.dp, bottom = 14.dp))
            content { action ->
                scope.launch { state.hide() }.invokeOnCompletion {
                    onDismiss()
                    action()
                }
            }
        }
    }
}

/**
 * A row to type into: a small label above the text. [focused] takes the cursor at once, [secret] hides what
 * is typed until the eye at its end is tapped; text it appears with has the cursor at its end, or its first
 * [selected] characters selected.
 */
@Composable
fun GroupField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    capitalize: Boolean = false,
    focused: Boolean = false,
    secret: Boolean = false,
    selected: Int = 0,
) {
    val colors = MntTheme.colors
    val focus = remember { FocusRequester() }
    var field by remember { mutableStateOf(TextFieldValue(value, if (selected > 0) TextRange(0, selected) else TextRange(value.length))) }
    // The text may be set from outside; the cursor then goes to its end.
    if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    if (focused) LaunchedEffect(Unit) { focus.requestFocus() }
    var shown by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { focus.requestFocus() }
            .heightIn(min = 58.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.weight(1f).padding(start = 16.dp, end = if (secret) 0.dp else 16.dp, top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        ) {
            Text(label, color = colors.muted, fontSize = 13.sp)
            Box {
                if (value.isEmpty() && placeholder != null) Text(placeholder, color = colors.muted, fontSize = 15.sp)
                BasicTextField(
                    value = field,
                    onValueChange = {
                        field = it
                        if (it.text != value) onChange(it.text)
                    },
                    singleLine = true,
                    textStyle = TextStyle(color = colors.text, fontFamily = AppFont, fontSize = 15.sp),
                    cursorBrush = SolidColor(colors.accent),
                    visualTransformation = if (secret && !shown) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (secret) KeyboardType.Password else keyboard,
                        capitalization = if (capitalize) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
                    ),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
        }
        // What is typed blind can be looked at: the eye shows it and hides it again.
        if (secret) {
            Box(Modifier.padding(end = 4.dp)) {
                IconButton48(
                    if (shown) MntIcons.EyeSlash else MntIcons.Eye,
                    stringResource(if (shown) R.string.password_hide else R.string.password_show),
                    tint = colors.muted,
                ) { shown = !shown }
            }
        }
    }
}

/** Single choice in a bottom sheet; the current option carries a check mark. */
@Composable
fun <T> ChoiceSheet(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) = GroupSheet(title, onDismiss) { pick ->
    val accent = MntTheme.colors.accent
    Group {
        options.forEachIndexed { i, (value, label) ->
            if (i > 0) GroupDivider()
            GroupRow(label, onClick = { pick { onSelect(value) } }, trailing = {
                if (value == selected) Icon(MntIcons.Check, null, tint = accent, modifier = Modifier.size(20.dp).inked(accent))
            })
        }
    }
}

/**
 * A choice shown rather than named: two columns of cards, each [preview] over its name; the current one has an
 * `accent` border and a check mark after its name.
 */
@Composable
fun <T> PreviewSheet(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    preview: @Composable (T) -> Unit,
) = GroupSheet(title, onDismiss) { pick ->
    val colors = MntTheme.colors
    options.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { (value, label) ->
                val chosen = value == selected
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable { pick { onSelect(value) } },
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .border(if (chosen) 2.dp else 1.dp, if (chosen) colors.accent else colors.line, RoundedCornerShape(16.dp)),
                    ) { preview(value) }
                    Row(Modifier.padding(start = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(label, color = colors.text, fontSize = 14.sp, fontWeight = if (chosen) FontWeight.Medium else FontWeight.Normal)
                        if (chosen) Icon(MntIcons.Check, null, tint = colors.accent, modifier = Modifier.size(16.dp).inked(colors.accent))
                    }
                }
            }
            if (row.size == 1) Box(Modifier.weight(1f))
        }
    }
}

private val TITLE_BESIDE_VALUE = 220.dp

// A running line moves this far a second and rests this long at each end.
private val RUN_SPEED = 30.dp
private const val RUN_PAUSE = 1500L
private val RUN_FADE = 16.dp
