package io.github.alphanusa.jentera

import io.github.alphanusa.jentera.core.Approval
import io.github.alphanusa.jentera.core.Me
import io.github.alphanusa.jentera.core.Server
import io.github.alphanusa.jentera.core.Session
import java.time.format.DateTimeFormatter

// The same words as the web app, in src/lib/labels.ts of PUBLIC_Jentera_FE.

fun environment(value: String) = value.replaceFirstChar(Char::uppercase)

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

fun look(session: Session) = when (session.status) {
    "running" -> Look("Berjalan", Tone.SUCCESS, R.drawable.ic_play_arrow)
    "disconnected" -> Look("Terputus", Tone.DANGER, R.drawable.ic_link_off)
    "ended" -> Look("Selesai", Tone.INFO, R.drawable.ic_check)
    else -> Look(session.status, Tone.NEUTRAL, R.drawable.ic_info)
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
    "server.pair" to "Memasangkan PC",
    "session.create" to "Membuka terminal",
    "session.control_take" to "Mengambil alih terminal",
    "session.control_release" to "Melepas kendali terminal",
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
