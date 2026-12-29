package id.fch.brankas.ui

import android.view.inputmethod.EditorInfo
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import id.fch.brankas.R
import id.fch.brankas.hideFromOtherApps

/** Settles heavily, like a drawer closing. */
val Glide = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

@Composable
fun T(
    text: String, modifier: Modifier = Modifier, style: TextStyle = Type.body, color: Color = palette.ink,
    maxLines: Int = Int.MAX_VALUE,
) = BasicText(text, modifier, style.copy(color = color), overflow = TextOverflow.Ellipsis, maxLines = maxLines)

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) =
    T(text, modifier.semantics { heading() }, Type.display)

@Composable
fun Icon(@DrawableRes id: Int, label: String?, modifier: Modifier = Modifier, color: Color = palette.ink, size: Dp = 24.dp) =
    Image(painterResource(id), label, modifier.size(size), colorFilter = ColorFilter.tint(color))

/** Clickable that gives way a little under the finger. */
fun Modifier.press(enabled: Boolean = true, label: String? = null, onClick: () -> Unit) = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), label = "press")
    graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (focused) 0.8f else 1f }
        .clickable(source, null, enabled, label, Role.Button, onClick)
}

/** A plate resting in a tray: the outer radius is the inner radius plus the gap. */
@Composable
fun Tray(modifier: Modifier = Modifier, padding: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.clip(RoundedCornerShape(30.dp)).background(palette.tray).padding(6.dp)) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(palette.core).padding(padding),
            content = content,
        )
    }
}

@Composable
fun PrimaryButton(
    text: String, modifier: Modifier = Modifier, @DrawableRes icon: Int = R.drawable.ic_caret_right,
    enabled: Boolean = true, busy: Boolean = false, color: Color = palette.ink, onClick: () -> Unit,
) {
    val on = if (color == palette.ink) palette.ground else palette.onAccent
    val active = enabled && !busy
    Row(
        modifier.fillMaxWidth().press(active, onClick = onClick)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .clip(CircleShape).background(color).heightIn(min = 60.dp).padding(start = 26.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        T(if (busy) "Sebentar…" else text, Modifier.weight(1f).padding(vertical = 10.dp), Type.strong, on)
        Box(Modifier.size(44.dp).clip(CircleShape).background(on.copy(alpha = 0.14f)), Alignment.Center) {
            Icon(if (busy) R.drawable.ic_clock else icon, null, color = on, size = 20.dp)
        }
    }
}

@Composable
fun QuietButton(
    text: String, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, color: Color = palette.ink,
    enabled: Boolean = true, onClick: () -> Unit,
) = Row(
    modifier.press(enabled, onClick = onClick).graphicsLayer { alpha = if (enabled) 1f else 0.4f }
        .clip(CircleShape).background(palette.tray).heightIn(min = 48.dp).padding(horizontal = 18.dp),
    Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
) {
    if (icon != null) Icon(icon, null, color = color, size = 20.dp)
    T(text, style = Type.strong, color = color)
}

@Composable
fun RoundButton(
    @DrawableRes icon: Int, label: String, modifier: Modifier = Modifier,
    back: Color = palette.tray, color: Color = palette.ink, onClick: () -> Unit,
) = Box(
    modifier.size(48.dp).press(label = label, onClick = onClick).clip(CircleShape).background(back), Alignment.Center,
) { Icon(icon, label, color = color, size = 22.dp) }

/** Tells the keyboard not to learn from what is typed, so it does not turn up as a suggestion in other apps. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun PrivateTyping(modifier: Modifier, content: @Composable () -> Unit) = Box(modifier) {
    InterceptPlatformTextInput(
        { request, next ->
            next.startInputMethod { info ->
                request.createInputConnection(info).also { info.imeOptions = info.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING }
            }
        },
        content,
    )
}

@Composable
fun Field(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
    secret: Boolean = false, mono: Boolean = false, lines: Int = 1, hint: String = "", problem: String? = null,
    type: KeyboardType = KeyboardType.Text, capitals: KeyboardCapitalization = KeyboardCapitalization.None,
    ime: ImeAction = ImeAction.Next, onDone: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    var shown by remember { mutableStateOf(false) }
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val edge = when { problem != null -> palette.danger; focused -> palette.accent; else -> Color.Transparent }
    Column(modifier.fillMaxWidth()) {
        T(label, Modifier.padding(start = 6.dp, bottom = 6.dp), Type.small, palette.muted)
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(palette.core)
                .border(1.5.dp, edge, RoundedCornerShape(20.dp)).heightIn(min = 56.dp).padding(start = 18.dp, end = 4.dp),
            verticalAlignment = if (lines > 1) Alignment.Top else Alignment.CenterVertically,
        ) {
            val style = if (secret || mono) Type.secret else Type.body
            PrivateTyping(Modifier.weight(1f)) {
                BasicTextField(
                    value, onChange,
                    Modifier.fillMaxWidth().padding(vertical = 16.dp).semantics {
                        contentDescription = label
                        if (problem != null) error(problem)
                    },
                    textStyle = style.copy(color = palette.ink), singleLine = lines == 1, minLines = lines,
                    cursorBrush = SolidColor(palette.accent), interactionSource = source,
                    visualTransformation = if (secret && !shown) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(
                        capitalization = capitals, autoCorrectEnabled = false,
                        keyboardType = if (secret) KeyboardType.Password else type,
                        imeAction = if (lines > 1) ImeAction.Default else if (onDone != null) ImeAction.Done else ime,
                    ),
                    keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
                    decorationBox = { inner ->
                        if (value.isEmpty() && hint.isNotEmpty()) T(hint, color = palette.muted, maxLines = 1)
                        inner()
                    },
                )
            }
            if (secret) Glyph(if (shown) R.drawable.ic_eye_slash else R.drawable.ic_eye, if (shown) "Sembunyikan" else "Tampilkan") { shown = !shown }
            trailing?.invoke(this)
        }
        if (problem != null) T(problem, Modifier.padding(start = 6.dp, top = 6.dp), Type.small, palette.danger)
    }
}

/** Icon-only button inside a row. */
@Composable
fun Glyph(@DrawableRes icon: Int, label: String, color: Color = palette.muted, onClick: () -> Unit) =
    Box(Modifier.size(48.dp).press(label = label, onClick = onClick), Alignment.Center) { Icon(icon, label, color = color, size = 22.dp) }

@Composable
fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(
    modifier.clip(CircleShape).background(if (selected) palette.ink else palette.tray)
        .selectable(selected, role = Role.RadioButton, onClick = onClick).heightIn(min = 44.dp).padding(horizontal = 18.dp),
    Alignment.Center,
) { T(text, style = Type.strong, color = if (selected) palette.ground else palette.ink, maxLines = 1) }

@Composable
fun SwitchRow(title: String, detail: String?, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, enabled, Role.Switch, onValueChange = onChange).heightIn(min = 64.dp)
        .padding(horizontal = 18.dp, vertical = 12.dp),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        T(title, style = Type.strong, color = if (enabled) palette.ink else palette.muted)
        if (detail != null) T(detail, style = Type.small, color = palette.muted)
    }
    val x by animateDpAsState(if (on) 22.dp else 0.dp, spring(0.7f, Spring.StiffnessMedium), label = "switch")
    Box(
        Modifier.size(54.dp, 32.dp).clip(CircleShape).background(if (on) palette.accent else palette.muted.copy(alpha = 0.35f)).padding(4.dp),
    ) { Box(Modifier.offset(x = x).size(24.dp).clip(CircleShape).background(if (on) palette.onAccent else palette.core)) }
}

@Composable
fun ActionRow(
    @DrawableRes icon: Int, title: String, detail: String? = null, color: Color = palette.ink,
    end: String? = null, onClick: () -> Unit,
) = Row(
    Modifier.fillMaxWidth().press(onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 18.dp, vertical = 12.dp),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Icon(icon, null, color = color)
    Column(Modifier.weight(1f)) {
        T(title, style = Type.strong, color = color)
        if (detail != null) T(detail, style = Type.small, color = palette.muted)
    }
    if (end != null) T(end, style = Type.small, color = palette.muted)
    Icon(R.drawable.ic_caret_right, null, color = palette.muted, size = 16.dp)
}

@Composable
fun Line() = Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(1.dp).background(palette.hairline))

/** Scrolling page with a large heading and an optional back button. */
@Composable
fun Page(
    title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {},
    bottom: Dp = 32.dp, content: @Composable ColumnScope.() -> Unit,
) = Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).statusBarsPadding()
            .navigationBarsPadding().widthIn(max = 640.dp).padding(horizontal = 18.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp).heightIn(min = 48.dp), Arrangement.spacedBy(8.dp)) {
            if (onBack != null) RoundButton(R.drawable.ic_caret_left, "Kembali", onClick = onBack)
            Spacer(Modifier.weight(1f))
            actions()
        }
        if (title.isNotEmpty()) Heading(title, Modifier.padding(start = 6.dp, end = 6.dp, top = 22.dp, bottom = 24.dp))
        content()
        Spacer(Modifier.height(bottom))
    }
}

/** Panel that rises from the bottom edge. */
@Composable
fun Sheet(onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Dialog(
    onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
) {
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { open = true }
    // A dialog is a window of its own and does not inherit this from the activity.
    val view = LocalView.current
    remember(view) { view.hideFromOtherApps() }
    Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
        AnimatedVisibility(open, enter = fadeIn(tween(300)), exit = fadeOut()) {
            Box(
                Modifier.fillMaxSize().background(Color(0x7310181F))
                    .pointerInput(Unit) { detectTapGestures { onClose() } }
                    .semantics { contentDescription = "Tutup" },
            )
        }
        AnimatedVisibility(
            open, enter = slideInVertically(tween(480, easing = Glide)) { it }, exit = slideOutVertically { it },
        ) {
            Column(
                Modifier.imePadding().navigationBarsPadding().padding(10.dp).widthIn(max = 560.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(34.dp)).background(palette.ground)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .verticalScroll(rememberScrollState()).padding(22.dp),
                Arrangement.spacedBy(14.dp), content = content,
            )
        }
    }
}

@Composable
fun ConfirmSheet(title: String, detail: String, action: String, onClose: () -> Unit, onConfirm: () -> Unit) = Sheet(onClose) {
    T(title, style = Type.title)
    T(detail, color = palette.muted)
    PrimaryButton(action, icon = R.drawable.ic_check, color = palette.danger) { onConfirm(); onClose() }
    QuietButton("Batal", Modifier.fillMaxWidth(), onClick = onClose)
}

@Composable
fun Empty(title: String, detail: String, action: String? = null, onAction: () -> Unit = {}) =
    Column(Modifier.fillMaxWidth().padding(6.dp, 18.dp), Arrangement.spacedBy(10.dp)) {
        T(title, style = Type.title)
        T(detail, color = palette.muted)
        if (action != null) QuietButton(action, Modifier.padding(top = 8.dp), R.drawable.ic_plus, onClick = onAction)
    }

@Composable
fun Notice(text: String, @DrawableRes icon: Int = R.drawable.ic_warning, color: Color = palette.ink, action: String? = null, onAction: () -> Unit = {}) =
    Tray(Modifier.fillMaxWidth(), 18.dp) {
        Row(Modifier, Arrangement.spacedBy(14.dp)) {
            Icon(icon, null, color = color)
            Column(Modifier.weight(1f), Arrangement.spacedBy(12.dp)) {
                T(text)
                if (action != null) QuietButton(action, onClick = onAction)
            }
        }
    }

@Composable
fun StrengthBar(score: Int, visible: Boolean) {
    val words = listOf("Sangat lemah", "Lemah", "Lumayan", "Kuat", "Sangat kuat")
    val color = if (score >= 3) palette.accent else palette.danger
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp).graphicsLayer { alpha = if (visible) 1f else 0f },
        Arrangement.spacedBy(5.dp), Alignment.CenterVertically,
    ) {
        repeat(4) { i ->
            Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(if (i < maxOf(score, 1)) color else palette.muted.copy(alpha = 0.25f)))
        }
        if (visible) T(words[score], Modifier.padding(start = 8.dp).width(96.dp), Type.small, color)
    }
}

/** Short confirmation above the navigation, gone after two seconds. */
class Toaster {
    var text by mutableStateOf<String?>(null)
    fun show(message: String) { text = message }
}

@Composable
fun BoxScope.ToastHost(toaster: Toaster) {
    val text = toaster.text
    var last by remember { mutableStateOf("") }
    if (text != null) last = text
    LaunchedEffect(text) { if (text != null) { kotlinx.coroutines.delay(2400); toaster.text = null } }
    AnimatedVisibility(
        text != null, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 104.dp),
        enter = fadeIn(tween(200)) + slideInVertically(tween(380, easing = Glide)) { it }, exit = fadeOut(tween(200)),
    ) {
        Box(Modifier.padding(horizontal = 24.dp).shadow(18.dp, CircleShape, ambientColor = Color(0x3316202B), spotColor = Color(0x3316202B)).clip(CircleShape).background(palette.ink).padding(20.dp, 12.dp)) {
            T(last, style = Type.strong, color = palette.ground)
        }
    }
}
