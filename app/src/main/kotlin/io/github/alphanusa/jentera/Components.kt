package io.github.alphanusa.jentera

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.alphanusa.jentera.core.messageOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.IOException

enum class Tone {
    SUCCESS, WARNING, DANGER, INFO, NEUTRAL;

    @Composable
    fun color(): Color = when (this) {
        SUCCESS -> palette.success
        WARNING -> palette.warning
        DANGER -> palette.danger
        INFO -> palette.info
        NEUTRAL -> palette.textSecondary
    }
}

/** A label, its tone, and its icon: how a status looks everywhere. */
class Look(val label: String, val tone: Tone, @DrawableRes val icon: Int)

@Composable
fun Glyph(@DrawableRes icon: Int, size: Dp = 18.dp, tint: Color = palette.text, label: String? = null) =
    Icon(painterResource(icon), label, Modifier.size(size), tint)

@Composable
fun Status(look: Look, modifier: Modifier = Modifier) = Row(modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    Glyph(look.icon, 16.dp, look.tone.color())
    Text(look.label, style = Type.label, color = look.tone.color())
}

@Composable
fun Badge(text: String, tone: Tone) = Text(
    text,
    Modifier.background(palette.subtle(tone.color())).padding(horizontal = 8.dp, vertical = 4.dp),
    style = Type.label,
    color = tone.color(),
)

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) = Text(text, modifier.semantics { heading() }, style = Type.headingL)

@Composable
fun Muted(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = Type.body, color = palette.textSecondary)

@Composable
fun Caption(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = Type.caption, color = palette.textSecondary)

@Composable
fun Meta(label: String, value: String, modifier: Modifier = Modifier) = Column(modifier, Arrangement.spacedBy(4.dp)) {
    Caption(label)
    Text(value, style = Type.monoData)
}

@Composable
fun Panel(
    modifier: Modifier = Modifier,
    border: Color = palette.border,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) = Column(
    modifier.fillMaxWidth().background(palette.surface).border(1.dp, border)
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .padding(16.dp),
    Arrangement.spacedBy(12.dp),
    content = content,
)

/** A command exactly as it will run: never shortened, and easy to copy. */
@Composable
fun Command(value: String, border: Color = palette.border) = SelectionContainer(
    Modifier.fillMaxWidth().background(palette.bg).border(1.dp, border).padding(12.dp),
) { Text(value, style = Type.monoCode) }

@Composable
fun Notice(title: String, tone: Tone, modifier: Modifier = Modifier, text: String? = null, action: @Composable (() -> Unit)? = null) = Row(
    modifier.fillMaxWidth().background(palette.subtle(tone.color())).border(1.dp, tone.color()).padding(12.dp)
        .semantics { liveRegion = LiveRegionMode.Polite },
    Arrangement.spacedBy(12.dp),
) {
    Glyph(if (tone == Tone.INFO) R.drawable.ic_info else R.drawable.ic_warning, 20.dp, tone.color())
    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
        Text(title, style = Type.bodyMedium)
        if (text != null) Caption(text)
        action?.invoke()
    }
}

enum class Kind { PRIMARY, SECONDARY, GHOST, DANGER }

@Composable
fun Button(
    label: String,
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    kind: Kind = Kind.SECONDARY,
    enabled: Boolean = true,
    busy: Boolean = false,
    onClick: () -> Unit,
) {
    val background = when (kind) {
        Kind.PRIMARY -> palette.brand
        Kind.DANGER -> palette.danger
        Kind.SECONDARY -> palette.surface
        Kind.GHOST -> Color.Transparent
    }
    val color = when (kind) {
        Kind.PRIMARY -> palette.brandOn
        Kind.DANGER -> palette.surface
        Kind.SECONDARY -> palette.text
        Kind.GHOST -> palette.brand
    }
    // 48 dp to touch around the 40 dp of the design.
    Box(
        modifier.heightIn(min = 48.dp).clickable(enabled && !busy, role = Role.Button, onClick = onClick),
        Alignment.Center,
    ) {
        Row(
            Modifier.alpha(if (enabled) 1f else 0.5f).heightIn(min = 40.dp).background(background)
                .then(if (kind == Kind.SECONDARY) Modifier.border(1.dp, palette.border) else Modifier)
                .padding(horizontal = if (kind == Kind.GHOST) 8.dp else 16.dp),
            Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            Alignment.CenterVertically,
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), color, 2.dp) else Glyph(icon, 18.dp, color)
            Text(label, style = Type.bodyMedium, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun ToolButton(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, tint: Color = palette.text, onClick: () -> Unit) =
    Box(modifier.size(48.dp).clickable(role = Role.Button, onClick = onClick), Alignment.Center) { Glyph(icon, 22.dp, tint, label) }

@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    error: String? = null,
    mono: Boolean = false,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    onDone: (() -> Unit)? = null,
) = OutlinedTextField(
    value,
    onChange,
    modifier.fillMaxWidth(),
    textStyle = if (mono) Type.monoData else Type.body,
    label = { Text(label, style = Type.caption) },
    supportingText = (error ?: hint)?.let { { Text(it, style = Type.caption) } },
    isError = error != null,
    keyboardOptions = keyboard,
    keyboardActions = onDone?.let { KeyboardActions { it() } } ?: KeyboardActions.Default,
    singleLine = true,
    shape = RectangleShape,
    colors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = palette.surface,
        unfocusedContainerColor = palette.surface,
        errorContainerColor = palette.surface,
        unfocusedBorderColor = palette.border,
        cursorColor = palette.brand,
    ),
)

/** Runs one request at a time and keeps its error for the screen. */
class Action(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)

    fun run(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                work()
            } catch (e: IOException) {
                error = messageOf(e)
            } finally {
                busy = false
            }
        }
    }
}

@Composable
fun rememberAction(key: Any? = null): Action {
    val scope = rememberCoroutineScope()
    return remember(key) { Action(scope) }
}

@Composable
fun ErrorNotice(action: Action) = action.error?.let { Notice(it, Tone.DANGER) }

/** Asks before something that others notice or that cannot be undone. */
@Composable
fun Confirm(
    title: String,
    text: String,
    label: String,
    @DrawableRes icon: Int,
    danger: Boolean = false,
    onClose: () -> Unit,
    onConfirm: suspend () -> Unit,
) {
    val action = rememberAction()
    AlertDialog(
        onDismissRequest = { if (!action.busy) onClose() },
        confirmButton = {
            Button(label, icon, kind = if (danger) Kind.DANGER else Kind.PRIMARY, busy = action.busy) {
                action.run { onConfirm(); onClose() }
            }
        },
        dismissButton = { Button("Batal", R.drawable.ic_close, kind = Kind.GHOST, enabled = !action.busy, onClick = onClose) },
        title = { Text(title, style = Type.headingL) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Muted(text)
                ErrorNotice(action)
            }
        },
        shape = RectangleShape,
        containerColor = palette.surface,
    )
}

/** A choice with an explanation, one of several. */
@Composable
fun Choice(@DrawableRes icon: Int, title: String, text: String, selected: Boolean, enabled: Boolean = true, onSelect: () -> Unit) = Row(
    Modifier.fillMaxWidth()
        .background(if (selected) palette.brandSubtle else palette.surface)
        .border(1.dp, if (selected) palette.brand else palette.border)
        .selectable(selected, enabled, Role.RadioButton, onClick = onSelect)
        .padding(12.dp),
    Arrangement.spacedBy(12.dp),
    Alignment.CenterVertically,
) {
    val tint = if (selected) palette.brand else palette.textSecondary
    Glyph(icon, 20.dp, tint)
    Column(Modifier.weight(1f)) {
        Text(title, style = Type.bodyMedium)
        Caption(text)
    }
    Glyph(if (selected) R.drawable.ic_radio_button_checked else R.drawable.ic_radio_button_unchecked, 18.dp, tint)
}

@Composable
fun ButtonRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    Row(modifier, Arrangement.spacedBy(12.dp), Alignment.CenterVertically, content)
