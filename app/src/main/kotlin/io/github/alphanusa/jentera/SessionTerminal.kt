package io.github.alphanusa.jentera

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import io.github.alphanusa.jentera.core.Screen
import io.github.alphanusa.jentera.core.Session
import io.github.alphanusa.jentera.core.TerminalLink
import okhttp3.OkHttpClient
import org.connectbot.terminal.ModifierManager
import org.connectbot.terminal.Terminal
import org.connectbot.terminal.TerminalEmulatorFactory
import org.connectbot.terminal.VTermKey

// Modifiers of libvterm.
private const val ALT = 2
private const val CTRL = 4

/** The terminal of one session: what it shows, and the link that feeds it. Close it when done. */
class SessionTerminal(
    http: OkHttpClient,
    connected: Connected,
    id: String,
    onSession: (Session) -> Unit,
    private val onNotice: (String) -> Unit,
) : Screen, ModifierManager, AutoCloseable {
    private val main = Handler(Looper.getMainLooper())

    /** Whether keys go to the server. Observers can only look and scroll. */
    var canType by mutableStateOf(false)
        private set

    /**
     * Replayed output may hold old terminal queries. The emulator answers those as if typed, so
     * nothing it produces from a replay may reach the server.
     */
    private var replaying = 0

    val emulator = TerminalEmulatorFactory.create(
        onKeyboardInput = ::typed,
        onResize = { if (canType) link.resize(it.columns, it.rows) },
        maxScrollbackLines = 10_000,
    )

    val link: TerminalLink = TerminalLink(http, connected.api, id, this, onSession) { code, message ->
        if (code != "not_running") onNotice(message)
    }

    override fun write(data: ByteArray, offset: Int, count: Int, replay: Boolean) {
        if (replay) replaying++
        emulator.writeInput(data, offset, count)
        // Answers are posted to this same handler, so they arrive before this.
        if (replay) main.post { replaying-- }
    }

    /** A full reset (RIS), then the history too. */
    override fun reset() = emulator.writeInput("\u001Bc\u001B[3J".toByteArray())

    private fun typed(data: ByteArray) {
        if (!canType || replaying > 0) return
        if (!link.input(data)) onNotice("Ketikan tadi tidak terkirim karena koneksi putus.")
    }

    fun allowTyping(allowed: Boolean) {
        canType = allowed
        // The server follows whoever holds control, also when this screen did not change its size.
        if (allowed) emulator.dimensions.let { link.resize(it.columns, it.rows) }
    }

    fun key(key: Int) {
        emulator.dispatchKey((if (alt) ALT else 0) or (if (ctrl) CTRL else 0), key)
        clearTransients()
    }

    override fun close() = emulator.close()

    // Ctrl and Alt on screen hold for one key.
    var ctrl by mutableStateOf(false)
    var alt by mutableStateOf(false)
    override fun isCtrlActive() = ctrl
    override fun isAltActive() = alt
    override fun isShiftActive() = false
    override fun clearTransients() {
        ctrl = false
        alt = false
    }
}

@Composable
fun TerminalPane(terminal: SessionTerminal, session: Session?, onPaste: () -> Unit, modifier: Modifier = Modifier) {
    val p = palette
    LaunchedEffect(terminal, p) {
        // The same mapping as the web terminal: ANSI 0 to 7, then the bright ones.
        val ansi = listOf(
            p.textInverse, p.danger, p.success, p.warning, p.info, p.info, p.brand, p.textSecondary,
            p.textMuted, p.danger, p.success, p.warning, p.info, p.info, p.brandHover, p.text,
        )
        terminal.emulator.applyColorScheme(ansi.map { it.toArgb() }.toIntArray(), p.text.toArgb(), p.bg.toArgb())
    }
    val context = LocalContext.current
    val typeface = remember { ResourcesCompat.getFont(context, R.font.kode_mono)!! }
    var keyboard by remember(terminal) { mutableStateOf(true) }
    var keyboardSeen by remember(terminal) { mutableStateOf(false) }
    Terminal(
        terminal.emulator,
        modifier.background(p.bg).padding(horizontal = 8.dp, vertical = 4.dp),
        typeface = typeface,
        initialFontSize = 12.sp,
        // Small enough to fit the wide terminal of a desktop. Pinching makes it readable.
        minFontSize = 2.sp,
        backgroundColor = p.bg,
        foregroundColor = p.text,
        selectionBackgroundColor = p.brand,
        selectionForegroundColor = p.brandOn,
        keyboardEnabled = terminal.canType,
        showSoftKeyboard = keyboard,
        onTerminalTap = { keyboard = true },
        onImeVisibilityChanged = { visible ->
            // It starts hidden, which is not the user putting it away.
            if (!visible && keyboardSeen) keyboard = false
            keyboardSeen = visible
        },
        // Observers see the whole screen of whoever is typing. Pinching zooms in.
        forcedSize = session?.takeIf { !terminal.canType }?.let { it.rows to it.cols },
        modifierManager = terminal,
        onPasteRequest = onPaste.takeIf { terminal.canType },
    )
}

/** The keys that a phone keyboard does not have. */
@Composable
fun KeyBar(terminal: SessionTerminal, onPaste: () -> Unit) = Row(
    Modifier.fillMaxWidth().background(palette.surface).border(1.dp, palette.border).horizontalScroll(rememberScrollState()),
    verticalAlignment = Alignment.CenterVertically,
) {
    Key("Esc") { terminal.key(VTermKey.ESCAPE) }
    Key("Tab") { terminal.key(VTermKey.TAB) }
    Key("Ctrl", terminal.ctrl) { terminal.ctrl = !terminal.ctrl }
    Key("←", label = "Kiri") { terminal.key(VTermKey.LEFT) }
    Key("↓", label = "Bawah") { terminal.key(VTermKey.DOWN) }
    Key("↑", label = "Atas") { terminal.key(VTermKey.UP) }
    Key("→", label = "Kanan") { terminal.key(VTermKey.RIGHT) }
    Key("Ctrl+C") { terminal.emulator.dispatchCharacter(CTRL, 'c'.code) }
    Key("Alt", terminal.alt) { terminal.alt = !terminal.alt }
    Key("Tempel", onClick = onPaste)
    for (character in "/-|~") Key("$character") { terminal.emulator.dispatchCharacter(0, character.code) }
}

@Composable
private fun Key(text: String, active: Boolean = false, label: String = text, onClick: () -> Unit) = Box(
    Modifier.height(48.dp).widthIn(min = 48.dp)
        .background(if (active) palette.brandSubtle else palette.surface)
        .clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label; if (active) selected = true }
        .padding(horizontal = 12.dp),
    Alignment.Center,
) { Text(text, style = Type.monoData, color = if (active) palette.brand else palette.text) }
