package io.github.alphanusa.jentera

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.alphanusa.jentera.core.LiveState
import io.github.alphanusa.jentera.core.Server

@Composable
fun ServersScreen(model: AppModel, connected: Connected, state: LiveState) = Page(model, connected, state) {
    val servers = state.servers.values.sortedBy { it.name }
    val opening = rememberAction()
    var openingId by remember { mutableStateOf<String?>(null) }
    PageHead("Server", "Tempat kamu dan AI membuka terminal")
    ErrorNotice(opening)
    if (!connected.can("server:read")) {
        Notice("Akunmu tidak punya izin melihat server", Tone.WARNING, text = "Izin yang dibutuhkan: server:read.")
        return@Page
    }
    if (!state.loaded && state.failure == null) Muted("Memuat server")
    if (state.loaded && servers.isEmpty()) Panel {
        Heading("Belum ada server")
        Muted("Tambahkan server lewat Jentera di komputer. Pemasangannya satu baris perintah.")
    }
    for (server in servers) Panel(onClick = { model.open(Route.ServerDetail(server.id)) }) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(server.name, style = Type.bodyMedium)
            Caption(server.description.ifEmpty { address(server) })
            Status(look(server))
        }
        if (connected.can("session:control") && server.status == "connected") {
            ButtonRow {
                Button("Buka terminal", R.drawable.ic_terminal, enabled = !opening.busy || openingId == server.id, busy = opening.busy && openingId == server.id) {
                    openingId = server.id
                    opening.run { openTerminal(model, connected, server.id) }
                }
                Button("File", R.drawable.ic_draft) { model.open(Route.Files(server.id)) }
            }
        }
    }
}

/** A PC with Windows connects by itself, so its address says little. */
private fun address(server: Server) =
    if (server.platform == "windows") "PC Windows, ${server.username}" else "${server.username}@${server.host}:${server.port}"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ServerScreen(model: AppModel, connected: Connected, state: LiveState, id: String) = Page(model, connected, state) {
    val back = @Composable { Button("Semua server", R.drawable.ic_arrow_back, kind = Kind.GHOST) { model.open(Route.Menu.SERVERS) } }
    val server = state.servers[id]
    if (server == null) {
        PageHead(if (state.loaded) "Server tidak ditemukan" else "Memuat server")
        back()
        return@Page
    }
    val checking = rememberAction(id)
    val opening = rememberAction(id)
    PageHead(server.name, address(server))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Status(look(server))
        if (server.status == "connected") {
            Button("Cek ulang", R.drawable.ic_refresh, kind = Kind.GHOST, busy = checking.busy) {
                checking.run { connected.live.put(connected.api.checkServer(id)) }
            }
            if (connected.can("session:control")) {
                Button("Buka terminal", R.drawable.ic_terminal, kind = Kind.PRIMARY, busy = opening.busy) {
                    opening.run { openTerminal(model, connected, id) }
                }
                Button("File", R.drawable.ic_draft) { model.open(Route.Files(id)) }
            }
        }
    }
    ErrorNotice(checking)
    ErrorNotice(opening)
    if (server.status == "host_key_changed") Notice(
        "Identitas ${server.name} berubah", Tone.DANGER,
        text = "Koneksi dihentikan. Kalau kamu baru mengganti server, cek dan hubungkan lagi lewat Jentera di komputer.",
    )
    if (server.status != "connected") reason(server)?.let { Notice("Belum terhubung", Tone.WARNING, text = it) }
    if (server.sudo == "held") Notice(
        "Izin sudo ditahan", Tone.DANGER,
        text = "${server.sudoHeldReason ?: "Pemeriksaan keamanan file tidak lolos."} Pasang ulang Agent untuk memperbaikinya.",
    )
    if (server.description.isNotEmpty()) Panel {
        Heading("Deskripsi")
        Muted(server.description)
    }
    server.readiness?.let { readiness ->
        fun tool(name: String) = readiness.tools.find { it.name == name }?.path
        Panel {
            Heading("AI di server")
            for ((name, label) in listOf("codex" to "Codex", "claude" to "Claude Code")) {
                val path = tool(name)
                Check(path != null, label, path?.let { "Terpasang di $it" } ?: "Belum terpasang", bad = Tone.WARNING)
            }
        }
        if (readiness.files.isNotEmpty()) Panel {
            Heading("Keamanan file")
            Muted("Semua file ini harus milik root dan tidak bisa diubah AI. Dicek setiap kali Jentera terhubung.")
            for (file in readiness.files) {
                Check(file.ok, fileName(file.path), "${file.path}, ${file.detail}", if (file.ok) "Aman" else "Berubah")
            }
        }
        if (server.platform == "linux") Panel {
            Heading("Kebutuhan dasar")
            for ((name, use) in listOf("tmux" to "Sesi tetap hidup walau koneksi putus", "git" to "Branch bisa dibaca", "sftp" to "File bisa dikirim")) {
                val ok = tool(name) != null
                Check(ok, name, if (ok) use else "Tidak ada di server", if (ok) "Siap" else "Belum ada")
            }
        }
        Panel {
            Heading("Jentera Agent")
            val newer = server.latestAgentVersion?.takeIf { it != server.agentVersion }
            Check(newer == null && server.agentVersion != null, "Versi ${server.agentVersion ?: "tidak diketahui"}", newer?.let { "Ada versi $it" } ?: "Versi terbaru", bad = Tone.WARNING)
            if (server.platform == "linux") Check(
                server.sudo != "held",
                "Izin sudo",
                when (server.sudo) {
                    "off" -> "Tidak dipasang, AI tidak bisa memakai sudo"
                    "active" -> "Aktif, setiap command butuh persetujuan"
                    else -> "Ditahan"
                },
            )
        }
    }
    back()
}

@Composable
private fun Check(ok: Boolean, title: String, detail: String, badge: String? = null, bad: Tone = Tone.DANGER) =
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(if (ok) R.drawable.ic_check_circle else R.drawable.ic_error, 20.dp, (if (ok) Tone.SUCCESS else bad).color())
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.bodyMedium)
            Caption(detail)
        }
        if (badge != null) Badge(badge, if (ok) Tone.SUCCESS else bad)
    }
