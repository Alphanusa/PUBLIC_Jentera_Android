package io.github.alphanusa.jentera

import io.github.alphanusa.jentera.core.AiAccount
import io.github.alphanusa.jentera.core.AiAccountServer
import io.github.alphanusa.jentera.core.AiRun
import io.github.alphanusa.jentera.core.Approval
import io.github.alphanusa.jentera.core.Me
import io.github.alphanusa.jentera.core.Server
import io.github.alphanusa.jentera.core.Session
import io.github.alphanusa.jentera.core.Task
import io.github.alphanusa.jentera.core.TaskList
import io.github.alphanusa.jentera.core.report
import java.time.format.DateTimeFormatter

// The same words as the web app, in src/lib/labels.ts of PUBLIC_Jentera_FE.

fun look(server: Server) = when (server.status) {
    "pending" -> Look("Belum terhubung", Tone.WARNING, R.drawable.ic_hourglass_top)
    "connected" -> Look("Terhubung", Tone.SUCCESS, R.drawable.ic_check_circle)
    "disconnected" -> Look("Terputus", Tone.DANGER, R.drawable.ic_link_off)
    "host_key_changed" -> Look("Identitas berubah", Tone.DANGER, R.drawable.ic_error)
    "disabled" -> Look("Dinonaktifkan", Tone.NEUTRAL, R.drawable.ic_pause)
    else -> Look(server.status, Tone.NEUTRAL, R.drawable.ic_info)
}

fun reason(server: Server): String? = when (server.statusReason) {
    null -> null
    "unreachable" -> "Server tidak bisa dihubungi. Cek alamat, port SSH, dan jaringan atau VPN."
    "login_rejected" -> "Server menolak login Jentera. Jalankan perintah instalasi sampai selesai."
    "connection_lost" -> "Koneksi putus. Jentera mencoba menyambung lagi."
    else -> server.statusReason
}

/** What its agent is doing, when it has one that still runs. */
fun look(session: Session) = when (session.status) {
    "running" -> session.agent?.let(::look) ?: Look("Berjalan", Tone.SUCCESS, R.drawable.ic_play_arrow)
    "disconnected" -> Look("Terputus", Tone.DANGER, R.drawable.ic_link_off)
    "ended" -> Look("Selesai", Tone.INFO, R.drawable.ic_check)
    else -> Look(session.status, Tone.NEUTRAL, R.drawable.ic_info)
}

fun provider(id: String) = when (id) {
    "codex" -> "Codex"
    "claude" -> "Claude Code"
    else -> id
}

/** One provider can have several accounts, so the label is always there. */
fun name(account: AiAccount) = "${provider(account.provider)}, ${account.label}${account.machine?.let { " di ${it.name}" }.orEmpty()}"

private fun look(run: AiRun) = when (run.state) {
    "starting" -> Look("Memulai", Tone.NEUTRAL, R.drawable.ic_hourglass_top)
    "working" -> Look("Bekerja", Tone.SUCCESS, R.drawable.ic_play_arrow)
    "waiting_input" -> Look("Menunggu kamu", Tone.WARNING, R.drawable.ic_front_hand)
    "idle" -> Look("Menunggu perintah", Tone.NEUTRAL, R.drawable.ic_pause)
    "logged_out" -> Look("Akun logout", Tone.WARNING, R.drawable.ic_logout)
    "limited" -> Look("Kena limit", Tone.WARNING, R.drawable.ic_schedule)
    "finished" -> Look("Selesai", Tone.INFO, R.drawable.ic_check)
    "failed" -> Look("Gagal", Tone.DANGER, R.drawable.ic_error)
    else -> Look("Tidak pasti", Tone.NEUTRAL, R.drawable.ic_info)
}

fun look(login: AiAccountServer) = when (login.status) {
    "logged_in" -> Look("Sudah login", Tone.SUCCESS, R.drawable.ic_check_circle)
    "other_account" -> Look("Akun tidak cocok", Tone.WARNING, R.drawable.ic_warning)
    "logged_out" -> Look("Belum login", Tone.WARNING, R.drawable.ic_logout)
    "expired" -> Look("Login habis", Tone.WARNING, R.drawable.ic_schedule)
    "cli_missing" -> Look("CLI belum ada", Tone.NEUTRAL, R.drawable.ic_info)
    "disconnected" -> Look("Server terputus", Tone.DANGER, R.drawable.ic_link_off)
    else -> Look("Belum dicek", Tone.NEUTRAL, R.drawable.ic_info)
}

fun look(list: TaskList) = when (list.status) {
    "active" -> Look("Berjalan", Tone.SUCCESS, R.drawable.ic_play_arrow)
    "paused" -> Look("Dijeda", Tone.WARNING, R.drawable.ic_pause)
    "done" -> Look("Selesai", Tone.INFO, R.drawable.ic_check)
    "cancelled" -> Look("Dibatalkan", Tone.NEUTRAL, R.drawable.ic_close)
    else -> Look(list.status, Tone.NEUTRAL, R.drawable.ic_info)
}

fun look(task: Task) = when (task.status) {
    "queued" -> Look("Antre", Tone.NEUTRAL, R.drawable.ic_schedule)
    "running" -> Look("Dikerjakan", Tone.SUCCESS, R.drawable.ic_play_arrow)
    "waiting_input" -> Look("Menunggu kamu", Tone.WARNING, R.drawable.ic_front_hand)
    "waiting_login" -> Look("Menunggu login", Tone.WARNING, R.drawable.ic_pause)
    "checking" -> Look("Diperiksa", Tone.INFO, R.drawable.ic_hourglass_top)
    "review" -> Look("Menunggu pemeriksaan", Tone.WARNING, R.drawable.ic_visibility)
    "done" -> Look("Selesai", Tone.INFO, R.drawable.ic_check)
    "failed" -> Look("Gagal", Tone.DANGER, R.drawable.ic_error)
    "cancelled" -> Look("Dibatalkan", Tone.NEUTRAL, R.drawable.ic_close)
    else -> Look(task.status, Tone.NEUTRAL, R.drawable.ic_info)
}

/** Why a queued task has not started, or its check. */
fun waitingFor(task: Task, list: TaskList?): String? = when (task.waitingFor) {
    null -> null
    "tasks" -> list?.tasks.orEmpty().filter { it.id in task.dependsOn && it.status != "done" }.joinToString { it.title }
        .let { if (it.isEmpty()) "Menunggu tugas lain selesai" else "Menunggu $it selesai" }
    "account" -> "Akun AI-nya sedang penuh"
    "parallel" -> "Menunggu giliran"
    "server" -> "Server terputus"
    "paused" -> "Daftar tugas dijeda"
    "stopped" -> "AI sedang dihentikan"
    "access" -> "Izin aplikasi AI berubah, jadi tugas ini tidak boleh jalan"
    "approval" -> "Menunggu izinmu untuk memakai profil AI ini"
    "heavy" -> "Menunggu giliran, karena pekerjaan berat lain sedang berjalan di server ini"
    else -> task.waitingFor
}

/** One line under the title: why it waits, what went wrong, or what came out of it. */
fun detail(task: Task, list: TaskList): String = when {
    (task.status == "queued" || task.status == "checking") && task.waitingFor != null -> waitingFor(task, list).orEmpty()
    task.status == "waiting_login" -> "Dijeda karena akun AI-nya logout di ${task.server.name}"
    task.error != null -> task.error!!
    else -> listOf(task.report, task.criteria, task.instructions).firstOrNull { it.isNotEmpty() }.orEmpty()
}

fun endedReason(session: Session): String = when (session.endedReason) {
    "exited" -> "Shell sudah selesai."
    "terminated" -> "Diakhiri oleh user."
    "connection_lost" -> "Koneksi putus, dan server ini tidak punya tmux."
    "backend_restarted" -> "Jentera dimulai ulang, dan server ini tidak punya tmux."
    "not_found" -> "Terminal sudah tidak ada di server saat Jentera menyambung lagi."
    else -> ""
}

private val time = DateTimeFormatter.ofPattern("HH.mm")

/** How a request ended, as [me] reads it. */
fun outcome(approval: Approval, me: Me): Look {
    val at = approval.decidedAt?.local(time).orEmpty()
    fun decided(mine: String, others: String) = when (val by = approval.decidedBy) {
        null -> others
        else -> if (by.id == me.id) "Kamu $mine $at" else "$others ${by.name} $at"
    }.trim()
    return when (approval.status) {
        "approved" ->
            if (approval.ruleId != null) Look("Diizinkan oleh izin permanen", Tone.SUCCESS, R.drawable.ic_check)
            else Look(decided("izinkan", "Diizinkan"), Tone.SUCCESS, R.drawable.ic_check)
        "denied" -> Look(decided("tolak", "Ditolak") + ", tidak dijalankan", Tone.DANGER, R.drawable.ic_close)
        "cancelled" -> Look("Dibatalkan oleh peminta", Tone.NEUTRAL, R.drawable.ic_close)
        else -> Look("Kedaluwarsa, AI harus minta lagi", Tone.NEUTRAL, R.drawable.ic_timer_off)
    }
}

/** All sessions share one OS user, so the session is a hint and never proof. */
fun sessionLabel(approval: Approval) = if (approval.sessionCheck == "match") "Sesi" else "Mengaku dari sesi"

fun auditOutcome(value: String) = when (value) {
    "success" -> Look("Berhasil", Tone.SUCCESS, R.drawable.ic_check)
    "denied" -> Look("Ditolak", Tone.DANGER, R.drawable.ic_close)
    else -> Look("Gagal", Tone.DANGER, R.drawable.ic_error)
}

val auditActions = mapOf(
    "auth.login" to "Masuk ke Jentera",
    "auth.logout" to "Keluar dari Jentera",
    "auth.access_revoked" to "Akses dicabut",
    "server.create" to "Mendaftarkan server",
    "server.update" to "Mengubah server",
    "server.delete" to "Menghapus server",
    "server.enrollment_create" to "Membuat link instalasi",
    "server.enrollment_use" to "Link instalasi dipakai",
    "server.connect" to "Menghubungkan server",
    "server.host_key_changed" to "Identitas server berubah",
    "server.agent_key" to "Mendaftarkan kunci komputer",
    "server.ai_accounts" to "Mengatur akun AI di server",
    "server.ai_install" to "Memasang Codex atau Claude Code",
    "session.create" to "Membuka terminal",
    "session.control_take" to "Mengambil alih terminal",
    "session.control_release" to "Melepas kendali terminal",
    "session.handover" to "Menyerahkan terminal ke AI",
    "session.interrupt" to "Mengirim Ctrl+C",
    "session.terminate" to "Mengakhiri terminal",
    "session.end" to "Terminal berakhir",
    "sudo.request" to "Meminta izin sudo",
    "sudo.approve" to "Mengizinkan sudo",
    "sudo.deny" to "Menolak sudo",
    "sudo.expire" to "Permintaan sudo kedaluwarsa",
    "sudo.cancel" to "Permintaan sudo dibatalkan",
    "sudo.rule_create" to "Selalu mengizinkan command",
    "sudo.rule_revoke" to "Mencabut izin permanen",
    "settings.update" to "Mengubah pengaturan",
    "emergency.stop" to "Menghentikan semua AI",
    "emergency.resume" to "Mengizinkan AI lagi",
    "file.read" to "Membaca file",
    "file.write" to "Menulis file",
    "file.mkdir" to "Membuat folder",
    "file.move" to "Memindahkan file",
    "file.copy" to "Menyalin file",
    "file.chmod" to "Mengubah izin file",
    "file.delete" to "Menghapus file",
    "recording.read" to "Membuka rekaman",
    "recording.delete" to "Menghapus rekaman",
    "connection.create" to "Menyambungkan aplikasi AI",
    "connection.update" to "Mengubah izin aplikasi AI",
    "connection.revoke" to "Memutus aplikasi AI",
    "connection.token_reuse" to "Token lama dipakai lagi, koneksi diputus",
    "access.request" to "AI meminta akses",
    "access.approve" to "Memberi akses ke AI",
    "access.deny" to "Menolak akses AI",
    "chat.register" to "Chat mendaftar",
    "command.run" to "Menjalankan command lewat AI",
    "task_list.create" to "Membuat daftar tugas",
    "task_list.update" to "Mengubah daftar tugas",
    "task_list.pause" to "Menjeda daftar tugas",
    "task_list.resume" to "Melanjutkan daftar tugas",
    "task_list.cancel" to "Membatalkan daftar tugas",
    "task.review" to "Memeriksa hasil tugas",
    "task.retry" to "Mengulang tugas",
    "task.cancel" to "Membatalkan tugas",
    "agent.start" to "Memulai Codex atau Claude Code",
    "agent.prompt" to "Memberi perintah ke agent",
    "session.input" to "Mengetik di terminal",
    "mcp.create" to "Menambah MCP",
    "mcp.update" to "Mengubah MCP",
    "mcp.delete" to "Menghapus MCP",
    "mcp.login" to "Login MCP",
    "mcp.call" to "Memakai tool MCP",
    "mcp.restore_point" to "Menyimpan titik balik",
    "git.connect" to "Menghubungkan GitHub",
    "git.disconnect" to "Memutus GitHub",
    "git.token" to "Membuka repo GitHub",
    "skill.create" to "Menambah skill",
    "skill.update" to "Mengubah skill",
    "skill.delete" to "Menghapus skill",
    "skill.enable" to "Mengaktifkan skill",
    "skill.disable" to "Menonaktifkan skill",
    "skill.propose" to "Mengusulkan skill",
    "skill.reject" to "Menolak usulan skill",
    "ai_account.create" to "Menambah akun AI",
    "ai_account.update" to "Mengubah akun AI",
    "ai_account.delete" to "Menghapus akun AI",
    "ai_account.login_start" to "Memulai login akun AI",
    "ai_account.login" to "Login akun AI",
    "ai_account.logout" to "Logout akun AI",
    "ai_account.key_install" to "Memasang API key",
    "ai_account.key_remove" to "Menghapus API key",
)

/** What an agent can leave behind. */
val resultKinds = mapOf("commit" to "Commit", "pr" to "Pull request", "file" to "File", "test" to "Tes")

/** Which worker gets a skill, with what that means. */
val skillWorkers = mapOf(
    "chosen" to ("Leader yang memilih" to "Worker hanya mendapatnya kalau tugasnya membutuhkannya. Paling hemat konteks."),
    "always" to ("Selalu dipakai" to "Setiap worker membacanya sebelum mulai. Cocok untuk skill yang pendek."),
    "never" to ("Tidak untuk worker" to "Misalnya skill yang hanya untuk leader."),
)

/** What a file that the server checks is for. */
fun fileName(path: String) = when {
    path == "/etc/ssh/jentera/authorized_keys" -> "Kunci login"
    path == "/etc/ssh/sshd_config.d/00-jentera.conf" -> "Pengaturan SSH"
    path == "/usr/local/bin/jentera-sudo" -> "Program izin sudo"
    path == "/etc/sudoers.d/jentera" -> "Aturan sudo"
    // Several Jenteras can share a server, each with a folder of its own.
    path.startsWith("/etc/jentera/") && path.endsWith("/izin.pub") -> "Kunci pemeriksa izin"
    else -> path
}
