package io.github.alphanusa.jentera

import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.alphanusa.jentera.core.Connection
import io.github.alphanusa.jentera.core.Ended
import io.github.alphanusa.jentera.core.LiveState
import io.github.alphanusa.jentera.core.Session
import io.github.alphanusa.jentera.core.age
import kotlinx.coroutines.cancel
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
fun SessionsScreen(model: AppModel, connected: Connected, state: LiveState) = Page(model, connected, state) {
    var opening by remember { mutableStateOf(false) }
    PageHead("Sesi", "Terminal yang kamu dan AI buka")
    if (!connected.can("session:read")) {
        Notice("Akunmu tidak punya izin melihat sesi", Tone.WARNING, text = "Izin yang dibutuhkan: session:read.")
        return@Page
    }
    if (connected.can("session:control")) Button("Buka terminal", R.drawable.ic_add) { opening = true }
    val sessions = state.sessions.values.sortedByDescending { it.createdAt }
    val groups = sessions.filter { it.status != "ended" }.groupBy { it.server }.toSortedMap(compareBy({ it.name }, { it.id }))
    for ((server, items) in groups) SessionGroup(model, connected, server.name, R.drawable.ic_dns, items)
    if (state.loaded && groups.isEmpty()) Panel { Muted("Belum ada terminal yang berjalan.") }
    val ended = sessions.filter { it.status == "ended" }
    if (ended.isNotEmpty()) SessionGroup(model, connected, "Sudah berakhir", R.drawable.ic_history, ended)
    if (opening) OpenTerminal(model, connected, state) { opening = false }
}

@Composable
private fun SessionGroup(model: AppModel, connected: Connected, title: String, icon: Int, sessions: List<Session>) = Column {
    val now = rememberNow(connected)
    Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Glyph(icon, tint = palette.textSecondary)
        Text(title, Modifier.weight(1f), style = Type.bodyMedium)
        Text("${sessions.size}", style = Type.monoCaption, color = palette.textSecondary)
    }
    for (session in sessions) Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { model.open(Route.SessionDetail(session.id)) }.padding(vertical = 12.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Glyph(if (session.origin == "ai") R.drawable.ic_smart_toy else R.drawable.ic_terminal, tint = palette.textSecondary)
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            Text(session.name, style = Type.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Status(look(session))
                if (session.status == "ended") Caption(session.server.name)
            }
        }
        Text(age(now - session.lastActivityAt), style = Type.monoCaption, color = palette.textSecondary)
    }
}

/** Opens a terminal on one of the connected servers. */
@Composable
fun OpenTerminal(model: AppModel, connected: Connected, state: LiveState, onClose: () -> Unit) {
    val servers = state.servers.values.filter { it.status == "connected" }.sortedBy { it.name }
    var picked by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    val action = rememberAction()
    val server = servers.find { it.id == picked } ?: servers.firstOrNull()
    AlertDialog(
        onDismissRequest = { if (!action.busy) onClose() },
        confirmButton = {
            Button("Buka terminal", R.drawable.ic_terminal, kind = Kind.PRIMARY, enabled = server != null, busy = action.busy) {
                action.run { openTerminal(model, connected, server!!.id, name); onClose() }
            }
        },
        dismissButton = { Button("Batal", R.drawable.ic_close, kind = Kind.GHOST, onClick = onClose) },
        title = { Text("Buka terminal", style = Type.headingL) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (servers.isEmpty()) {
                    Notice("Belum ada server yang terhubung", Tone.WARNING, text = "Hubungkan server dulu lewat Jentera di komputer.")
                } else {
                    for (each in servers) Choice(
                        R.drawable.ic_dns, each.name, each.description.ifEmpty { "${each.username}@${each.host}" }, each == server, !action.busy,
                    ) { picked = each.id }
                    Field("Nama sesi", name, { name = it.take(100) }, hint = "Opsional")
                }
                ErrorNotice(action)
            }
        },
        shape = RectangleShape,
        containerColor = palette.surface,
    )
}

suspend fun openTerminal(model: AppModel, connected: Connected, serverId: String, name: String = "", folder: String = "") {
    val time = LocalTime.now().format(DateTimeFormatter.ofPattern("HH.mm"))
    val session = connected.api.openSession(serverId, name.trim().ifEmpty { "Terminal $time" }, folder)
    connected.live.put(session)
    model.open(Route.SessionDetail(session.id))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SessionScreen(model: AppModel, connected: Connected, state: LiveState, id: String) {
    val session = state.sessions[id]
    var notice by remember { mutableStateOf<String?>(null) }
    var missing by remember { mutableStateOf<String?>(null) }
    val terminal = remember { SessionTerminal(model.app.http, connected, id, connected.live::put) { notice = it } }
    DisposableEffect(terminal) { onDispose { terminal.close() } }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(terminal) {
        // Off screen the connection closes. The terminal on the server keeps running.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            missing = when (terminal.link.run()) {
                // The other connection notices this too, and asks to sign in again.
                Ended.SIGNED_OUT -> null
                Ended.GONE -> "Sesi ini sudah tidak ada."
                Ended.FORBIDDEN -> "Akunmu tidak punya izin melihat sesi ini."
            }
            this@LaunchedEffect.cancel()
        }
    }

    val connection by terminal.link.socket.connection.collectAsState()
    val mayControl = connected.can("session:control")
    val holder = session?.control?.holder
    val mine = holder != null && holder.id == connected.workspace.me.id
    val canType = connection == Connection.OPEN && session?.status == "running" && mine && mayControl
    LaunchedEffect(canType) { terminal.allowTyping(canType) }

    val quick = rememberAction()
    var asking by remember { mutableStateOf<String?>(null) }
    val control = { action: String -> quick.run { connected.live.put(connected.api.control(id, action)); notice = null } }
    val typing = canType && WindowInsets.isImeVisible
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    // Through the emulator, which marks it as a paste for the program that runs.
    val paste = { clipboard.primaryClip?.getItemAt(0)?.text?.let { terminal.emulator.pasteText(it.toString()) } ?: Unit }

    Column(Modifier.fillMaxSize().background(palette.surface).navigationBarsPadding().imePadding()) {
        DetailBar(session?.name ?: "Sesi", model::back) {
            if (mayControl && session?.status == "running") {
                ToolButton(R.drawable.ic_delete, "Akhiri terminal") { asking = "terminate" }
            }
        }
        if (session != null && !typing) FlowRow(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            Arrangement.spacedBy(12.dp),
            Arrangement.spacedBy(8.dp),
        ) {
            Status(look(session))
            Caption(session.server.name)
            if (session.status != "ended" && holder != null) Holder(if (mine) "Dikendalikan kamu" else "Dikendalikan ${holder.name}", mine)
        }
        missing?.let {
            Notice(it, Tone.DANGER, Modifier.padding(16.dp))
            return@Column
        }
        TerminalPane(terminal, session, paste, Modifier.weight(1f).fillMaxWidth())
        notice?.let { text ->
            Row(Modifier.padding(start = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Glyph(R.drawable.ic_warning, tint = palette.warning)
                Text(text, Modifier.weight(1f), style = Type.caption, color = palette.warning)
                ToolButton(R.drawable.ic_close, "Tutup pesan") { notice = null }
            }
        }
        ErrorNotice(quick)
        if (canType) KeyBar(terminal, paste)
        if (session != null && !typing) Column(
            Modifier.fillMaxWidth().border(1.dp, palette.border).padding(horizontal = 16.dp, vertical = 12.dp),
            Arrangement.spacedBy(8.dp),
        ) {
            val (title, detail) = situation(session, connection, mayControl, mine)
            Text(title, style = Type.bodyMedium)
            if (detail.isNotEmpty()) Caption(detail)
            ButtonRow {
                when {
                    connection == Connection.WAITING && session.status != "ended" ->
                        Button("Sambungkan sekarang", R.drawable.ic_refresh, onClick = terminal.link.socket::retryNow)
                    session.status == "ended" -> if (mayControl && state.servers[session.server.id]?.status == "connected") {
                        Button("Buka lagi di folder ini", R.drawable.ic_terminal, busy = quick.busy) {
                            quick.run { openTerminal(model, connected, session.server.id, session.name, session.workingDirectory) }
                        }
                    }
                    session.status == "running" && mayControl -> {
                        if (mine) Button("Lepaskan", R.drawable.ic_lock_open, enabled = !quick.busy) { asking = "release" }
                        // Nobody is interrupted when the terminal is free, so that needs no question.
                        else Button("Ambil alih", R.drawable.ic_front_hand, kind = Kind.PRIMARY, enabled = !quick.busy) {
                            if (holder == null) control("take") else asking = "take"
                        }
                        Button("Interrupt", R.drawable.ic_stop_circle, enabled = !quick.busy) {
                            quick.run { connected.live.put(connected.api.interrupt(id)) }
                        }
                    }
                }
            }
        }
    }

    val close = { asking = null }
    if (session != null) when (asking) {
        "take" -> Confirm(
            "Ambil alih ${session.name}?",
            "Ketikan dari ${holder?.name ?: "pemegang sebelumnya"} berhenti masuk ke terminal ini, dan kamu yang mengetik. " +
                "Command yang sedang berjalan tetap berjalan.",
            "Ambil alih", R.drawable.ic_front_hand, onClose = close,
        ) { connected.live.put(connected.api.control(id, "take")) }
        "release" -> Confirm(
            "Lepaskan kendali?", "Terminal tetap berjalan, dan orang lain bisa mengambil alih.",
            "Lepaskan", R.drawable.ic_lock_open, onClose = close,
        ) { connected.live.put(connected.api.control(id, "release")) }
        "terminate" -> Confirm(
            "Akhiri ${session.name}?",
            "Terminal dan proses yang berjalan di dalamnya dihentikan, termasuk Codex atau Claude Code. Ini tidak bisa dibatalkan.",
            "Akhiri terminal", R.drawable.ic_delete, danger = true, onClose = close,
        ) { connected.live.put(connected.api.terminate(id)) }
    }
}

/** What the user can do here now, and why. */
private fun situation(session: Session, connection: Connection, mayControl: Boolean, mine: Boolean): Pair<String, String> = when {
    session.status == "ended" -> "Terminal sudah berakhir" to endedReason(session)
    connection != Connection.OPEN ->
        (if (connection == Connection.CONNECTING) "Menyambung" else "Koneksi ke Jentera putus") to
            "Terminal di server tidak ikut berhenti. Layar terakhir masih bisa kamu baca."
    session.status == "disconnected" -> "Koneksi ke ${session.server.name} putus" to
        if (session.persistent) "Terminal memakai tmux, jadi mungkin masih hidup. Jentera mencoba menyambung lagi."
        else "Server ini tidak punya tmux, jadi terminalnya mungkin ikut berhenti."
    !mayControl -> "Kamu hanya bisa melihat" to "Akunmu tidak punya izin mengendalikan sesi"
    mine -> "Kamu memegang kendali" to "Menutup layar ini tidak menghentikan terminal"
    else -> "Kamu sedang mengamati" to "Ketikan kamu belum masuk ke terminal"
}

@Composable
private fun Holder(text: String, mine: Boolean) = Row(
    Modifier.background(if (mine) palette.inverse else palette.brandSubtle).border(1.dp, if (mine) palette.inverse else palette.brand)
        .padding(horizontal = 8.dp, vertical = 4.dp),
    Arrangement.spacedBy(6.dp),
    Alignment.CenterVertically,
) {
    val color = if (mine) palette.textInverse else palette.brand
    Glyph(R.drawable.ic_person, 16.dp, color)
    Text(text, style = Type.label, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
