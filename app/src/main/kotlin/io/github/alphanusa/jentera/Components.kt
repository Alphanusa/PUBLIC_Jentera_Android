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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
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
fun Notice(
    title: String,
    tone: Tone,
    modifier: Modifier = Modifier,
    text: String? = null,
    onClose: (() -> Unit)? = null,
    action: @Composable (() -> Unit)? = null,
) = Row(
    modifier.fillMaxWidth().background(palette.subtle(tone.color())).border(1.dp, tone.color()).padding(12.dp)
        .semantics { liveRegion = LiveRegionMode.Polite },
    Arrangement.spacedBy(12.dp),
) {
    val icon = when (tone) {
        Tone.SUCCESS -> R.drawable.ic_check_circle
        Tone.INFO -> R.drawable.ic_info
        else -> R.drawable.ic_warning
    }
    Glyph(icon, 20.dp, tone.color())
    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
        Text(title, style = Type.bodyMedium)
        if (text != null) Caption(text)
        action?.invoke()
    }
    if (onClose != null) Box(Modifier.clickable(role = Role.Button, onClick = onClose)) { Glyph(R.drawable.ic_close, 20.dp, label = "Tutup pesan") }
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
    hint: String? = null,
    wrong: String? = null,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    onDone: (() -> Unit)? = null,
    long: Boolean = false,
) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(label, style = Type.label)
    BasicTextField(
        value,
        onChange,
        Modifier.fillMaxWidth().semantics { contentDescription = label; if (wrong != null) error(wrong) },
        textStyle = Type.monoData.copy(color = palette.text),
        keyboardOptions = keyboard,
        keyboardActions = onDone?.let { KeyboardActions { it() } } ?: KeyboardActions.Default,
        singleLine = !long,
        minLines = if (long) 3 else 1,
        maxLines = if (long) 8 else 1,
        cursorBrush = SolidColor(palette.brand),
    ) { input ->
        Box(
            Modifier.heightIn(min = 48.dp).background(palette.surface).background(palette.bg.copy(alpha = 0.4f))
                .border(1.dp, if (wrong != null) palette.danger else palette.border).padding(horizontal = 12.dp, vertical = if (long) 12.dp else 0.dp),
            Alignment.CenterStart,
        ) { input() }
    }
    (wrong ?: hint)?.let { Text(it, style = Type.caption, color = if (wrong != null) palette.danger else palette.textSecondary) }
}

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
    Sheet(title, onClose) {
        Muted(text)
        ErrorNotice(action)
        ButtonRow {
            Button(label, icon, kind = if (danger) Kind.DANGER else Kind.PRIMARY, busy = action.busy) {
                action.run { onConfirm(); onClose() }
            }
            Button("Batal", R.drawable.ic_close, kind = Kind.GHOST, onClick = onClose)
        }
    }
}

/** Rises from the bottom, within reach of a thumb. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(
    onClose,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    shape = RectangleShape,
    containerColor = palette.surface,
    contentColor = palette.text,
    dragHandle = null,
) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(16.dp)) {
        Heading(title)
        content()
    }
}

/** One of many, such as a server. */
@Composable
fun <T> Select(label: String, options: List<T>, picked: T?, name: (T) -> String, hint: String? = null, onPick: (T) -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        var open by remember { mutableStateOf(false) }
        Text(label, style = Type.label)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).background(palette.bg).border(1.dp, palette.border)
                .clickable(onClickLabel = "Pilih", role = Role.DropdownList) { open = true }.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(picked?.let(name).orEmpty(), Modifier.weight(1f), style = Type.monoData)
            Glyph(R.drawable.ic_keyboard_arrow_down, tint = palette.textSecondary)
        }
        DropdownMenu(open, { open = false }, shape = RectangleShape, containerColor = palette.surface) {
            for (option in options) DropdownMenuItem({ Text(name(option), style = Type.monoData) }, { open = false; onPick(option) })
        }
        if (hint != null) Caption(hint)
    }

/** An empty place, and what will appear in it. */
@Composable
fun Empty(@DrawableRes icon: Int, title: String, text: String) = Panel {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Glyph(icon, 24.dp, palette.textSecondary)
        Text(title, style = Type.bodyMedium)
        Text(text, style = Type.body, color = palette.textSecondary, textAlign = TextAlign.Center)
    }
}

/** On or off, in the square shape of the design. */
@Composable
fun Toggle(label: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Switch, onValueChange = onChange),
    Arrangement.spacedBy(12.dp),
    Alignment.CenterVertically,
) {
    Box(
        Modifier.size(36.dp, 20.dp).background(if (on) palette.brand else palette.border).padding(2.dp),
        if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) { Box(Modifier.size(16.dp).background(if (on) palette.brandOn else palette.textSecondary)) }
    Text(label, style = Type.body)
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
