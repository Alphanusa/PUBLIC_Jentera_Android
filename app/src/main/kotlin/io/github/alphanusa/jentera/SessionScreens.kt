package io.github.alphanusa.jentera

import android.content.ClipboardManager
import android.content.res.Configuration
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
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
    PageHead("Sesi", "Terminal milikmu dan milik AI")
    if (!connected.can("session:read")) {
        Notice("Akunmu tidak punya izin melihat sesi", Tone.WARNING, text = "Izin yang dibutuhkan: session:read.")
        return@Page
    }
    val sessions = state.sessions.values.sortedByDescending { it.createdAt }
    val groups = sessions.filter { it.status != "ended" }.groupBy { it.server }.toSortedMap(compareBy({ it.name }, { it.id }))
    if (state.loaded && groups.isEmpty()) Empty(R.drawable.ic_terminal, "Belum ada sesi", "Sesi yang dibuka AI atau kamu tampil di sini.")
    if (connected.can("session:control")) Button("Buka terminal", R.drawable.ic_add, kind = Kind.PRIMARY) { opening = true }
    val now = rememberNow(connected)
    for ((server, items) in groups) SessionGroup(server.name, R.drawable.ic_dns, items.size) {
        for (session in items) SessionRow(model, session, age(now - session.lastActivityAt))
    }
    val ended = sessions.filter { it.status == "ended" }
    if (ended.isNotEmpty()) SessionGroup("Sudah berakhir", R.drawable.ic_history, ended.size) {
        for (session in ended) SessionRow(model, session, session.server.name)
    }
    if (opening) OpenTerminal(model, connected, state) { opening = false }
}

@Composable
private fun SessionGroup(title: String, icon: Int, count: Int, content: @Composable () -> Unit) = Panel {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(icon, tint = palette.textSecondary)
        Text(title, Modifier.weight(1f), style = Type.bodyMedium)
        Text("$count", style = Type.monoCaption, color = palette.textSecondary)
    }
    content()
}

@Composable
fun SessionRow(model: AppModel, session: Session, detail: String) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button) { model.open(Route.SessionDetail(session.id)) }.padding(vertical = 4.dp),
    Arrangement.spacedBy(12.dp),
    Alignment.CenterVertically,
) {
    Glyph(if (session.origin == "ai") R.drawable.ic_smart_toy else R.drawable.ic_terminal, tint = palette.textSecondary)
    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
        Text(session.name, style = Type.bodyMedium)
        Status(look(session))
    }
    Text(detail, style = Type.monoCaption, color = palette.textSecondary)
}

/** Opens a terminal on one of the connected servers. */
@Composable
fun OpenTerminal(model: AppModel, connected: Connected, state: LiveState, onClose: () -> Unit) = Sheet("Buka terminal", onClose) {
    val servers = state.servers.values.filter { it.status == "connected" }.sortedBy { it.name }
    var picked by remember { mutableStateOf<String?>(null) }
    var folder by remember { mutableStateOf("") }
    var purpose by remember { mutableStateOf("") }
    val action = rememberAction()
    val server = servers.find { it.id == picked } ?: servers.firstOrNull()
    if (server == null) {
        Notice("Belum ada server yang terhubung", Tone.WARNING, text = "Hubungkan server dulu lewat Jentera di komputer.")
        return@Sheet
    }
    Select("Server", servers, server, { it.name }, server.description.ifEmpty { null }) { picked = it.id }
    Field(
        "Folder", folder, { folder = it }, hint = "Kosongkan untuk folder awal",
        keyboard = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false),
    )
    Field("Tujuan (opsional)", purpose, { purpose = it.take(100) }, hint = "Tampil di daftar sesi", keyboard = KeyboardOptions(KeyboardCapitalization.Sentences))
    ErrorNotice(action)
    ButtonRow {
        Button("Buka terminal", R.drawable.ic_terminal, kind = Kind.PRIMARY, busy = action.busy) {
            action.run { openTerminal(model, connected, server.id, purpose.trim(), folder.trim()); onClose() }
        }
        Button("Batal", R.drawable.ic_close, kind = Kind.GHOST, onClick = onClose)
    }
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
    /** Who types, other than this user. */
    val other = when {
        session?.control?.kind == "ai" -> "AI"
        session?.control?.local == true -> "orang di depan komputernya"
        else -> holder?.name
    }
    // Chats work in this session, so releasing it hands it back to them.
    val forAi = session?.origin == "ai"
    val agent = session?.agent?.takeIf { session.status == "running" }
    val results = session?.agent?.results.orEmpty()
    val canType = connection == Connection.OPEN && session?.status == "running" && mine && mayControl
    LaunchedEffect(canType) { terminal.allowTyping(canType) }

    val wide = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val quick = rememberAction()
    var asking by remember { mutableStateOf<String?>(null) }
    val control = { action: String -> quick.run { connected.live.put(connected.api.control(id, action)); notice = null } }
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    // Through the emulator, which marks it as a paste for the program that runs.
    val paste = { clipboard.primaryClip?.getItemAt(0)?.text?.let { terminal.emulator.pasteText(it.toString()) } ?: Unit }

    Column(Modifier.fillMaxSize().background(palette.surface).navigationBarsPadding().imePadding()) {
        // On its side, a phone with its keyboard open has room for a few lines only.
        if (wide && canType && WindowInsets.isImeVisible) Spacer(Modifier.statusBarsPadding())
        else DetailBar(session?.name ?: "Sesi", model::back, session?.let { "${it.server.name}, ${connected.workspace.name}" }) {
            if (mayControl && session?.status == "running") {
                ToolButton(R.drawable.ic_delete, "Akhiri terminal") { asking = "terminate" }
                if (mine) Button(
                    if (forAi) "Ke AI" else "Lepaskan",
                    if (forAi) R.drawable.ic_smart_toy else R.drawable.ic_lock_open,
                    enabled = !quick.busy,
                ) { asking = "release" }
            }
        }
        if (session != null && !canType) FlowRow(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            Arrangement.spacedBy(12.dp),
            Arrangement.spacedBy(8.dp),
            Alignment.CenterVertically,
        ) {
            if (!wide && session.purpose.isNotEmpty() && session.purpose != session.name) {
                Text(session.purpose, Modifier.fillMaxWidth(), style = Type.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Status(look(session))
            if (session.status != "ended") {
                if (mine) Holder("Dikendalikan kamu", true) else if (other != null) Holder("Dikendalikan $other", false)
            }
            if (agent != null) Caption("${provider(agent.provider)}, ${agent.account.name}")
            // Also after the session ended, which a notification may be about.
            if (results.isNotEmpty()) Button("Hasil kerja", R.drawable.ic_checklist) { asking = "results" }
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
        if (agent?.state == "logged_out") Notice("${provider(agent.provider)}, ${agent.account.name} sudah logout", Tone.WARNING) {
            if (state.aiAccounts[agent.account.id]?.canManage == true) Button("Login lagi", R.drawable.ic_login, kind = Kind.GHOST) {
                model.open(Route.AiLogin(agent.account.id, agent.server.id))
            }
        }
        if (canType) KeyBar(terminal, paste)
        // Whoever types needs the room: the keys above do the rest.
        if (session != null && !canType) FlowRow(
            Modifier.fillMaxWidth().border(1.dp, palette.border).padding(horizontal = 16.dp, vertical = 12.dp),
            Arrangement.SpaceBetween,
            Arrangement.spacedBy(8.dp),
            Alignment.CenterVertically,
        ) {
            val (title, detail) = situation(session, connection, mayControl, mine)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = Type.bodyMedium)
                if (detail.isNotEmpty()) Caption(detail)
            }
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
                        // Nobody is interrupted when the terminal is free, so that needs no question.
                        if (!mine) Button("Ambil alih", R.drawable.ic_front_hand, kind = Kind.PRIMARY, enabled = !quick.busy) {
                            if (other == null) control("take") else asking = "take"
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
        "results" -> Sheet("Hasil kerja", close) {
            Caption("Menurut laporan AI")
            WorkResults(model, connected, results, session.server.id, onOpen = close)
            Button("Tutup", R.drawable.ic_close, kind = Kind.GHOST, onClick = close)
        }
        "take" -> Confirm(
            "Ambil alih ${session.name}?",
            "Ketikan dari ${other ?: "pemegang sebelumnya"} berhenti masuk ke terminal ini, dan kamu yang mengetik. " +
                "Command yang sedang berjalan tetap berjalan.",
            "Ambil alih", R.drawable.ic_front_hand, onClose = close,
        ) { connected.live.put(connected.api.control(id, "take")) }
        "release" -> Confirm(
            if (forAi) "Kembalikan ke AI?" else "Lepaskan kendali?",
            if (forAi) "AI bisa mengetik lagi di terminal ini." else "Terminal tetap berjalan, dan orang lain bisa mengambil alih.",
            if (forAi) "Kembalikan" else "Lepaskan",
            if (forAi) R.drawable.ic_smart_toy else R.drawable.ic_lock_open,
            onClose = close,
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
    mine -> "Kamu memegang kendali" to ""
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
