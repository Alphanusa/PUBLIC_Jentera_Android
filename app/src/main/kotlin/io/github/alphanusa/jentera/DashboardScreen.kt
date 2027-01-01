package io.github.alphanusa.jentera

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.alphanusa.jentera.core.LiveState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(model: AppModel, connected: Connected, state: LiveState) = Page(model, connected, state) {
    val waiting = pending(connected, state)
    val count = waiting.size + state.accessRequests.size + state.proposals.size
    val running = state.sessions.values.filter { it.status != "ended" }
    var opening by remember { mutableStateOf(false) }
    var stopping by remember { mutableStateOf(false) }

    val mayAnswer = connected.can("sudo:approve")
    PageHead(
        if (count == 0) "Dashboard" else "$count izin menunggu" + if (mayAnswer || count > waiting.size) " kamu" else "",
        "Di workspace ${connected.workspace.name}",
    )
    EmergencyNotice(model, connected, state)
    for ((index, approval) in waiting.take(4).withIndex()) Panel(border = palette.warning, onClick = { model.open(Route.ApprovalDetail(approval.id)) }) {
        Text("${approval.server.name} minta izin sudo", style = Type.bodyMedium)
        Caption(approval.reason.ifEmpty { "AI tidak memberi alasan." })
        Button(
            if (mayAnswer) "Periksa dan jawab" else "Lihat",
            R.drawable.ic_visibility,
            kind = if (mayAnswer && index == 0) Kind.PRIMARY else Kind.SECONDARY,
        ) {
            model.open(Route.ApprovalDetail(approval.id))
        }
    }
    for (request in state.accessRequests) AccessPanel(connected, request)
    for (skill in state.proposals) ProposalPanel(model, skill)
    if (connected.can("session:control")) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button("Buka terminal", R.drawable.ic_add) { opening = true }
        if (!state.emergency.stopped) Button("Hentikan semua AI", R.drawable.ic_stop_circle, kind = Kind.GHOST) { stopping = true }
    }
    if (state.loaded) Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(16.dp)) {
        if (connected.can("session:read")) Metric(
            "Sesi aktif",
            "${running.size}",
            "${running.count { it.control.holder?.id == connected.workspace.me.id }} kamu kendalikan",
            Modifier.weight(1f).fillMaxHeight(),
        ) { model.open(Route.Tab.SESSIONS) }
        if (connected.can("server:read")) {
            val away = state.servers.values.filter { it.status != "connected" && it.status != "disabled" }.map { it.name }
            Metric(
                "Server terhubung",
                "${state.servers.values.count { it.status == "connected" }}/${state.servers.size}",
                when {
                    away.isNotEmpty() -> "Belum terhubung: ${away.joinToString()}"
                    state.servers.isEmpty() -> "Belum ada server"
                    else -> "Semua terhubung"
                },
                Modifier.weight(1f).fillMaxHeight(),
            ) { model.open(Route.Menu.SERVERS) }
        }
    }
    val lists = state.taskLists.values.filter { !it.over }
    val stuck = lists.flatMap { list -> list.tasks.filter { it.needsUser }.map { list to it } }
    if (stuck.isNotEmpty()) Panel {
        Heading("Tugas butuh perhatian")
        for ((list, task) in stuck) TaskRow(model, list, task)
    }
    if (running.isNotEmpty()) Panel {
        Heading("Sesi berjalan")
        for (session in running.sortedByDescending { it.lastActivityAt }.take(5)) SessionRow(model, session, "di ${session.server.name}")
    }

    if (opening) OpenTerminal(model, connected, state) { opening = false }
    if (stopping) Confirm(
        "Hentikan semua AI?",
        "Berlaku di semua server. AI kehilangan kendali terminalnya dan menerima Ctrl+C. Permintaan sudo yang menunggu ditolak, " +
            "dan yang baru ditahan sampai AI diizinkan lagi.",
        "Hentikan semua AI",
        R.drawable.ic_stop_circle,
        danger = true,
        onClose = { stopping = false },
    ) { connected.live.put(connected.api.stopAi()) }
}

@Composable
private fun Metric(label: String, value: String, detail: String, modifier: Modifier, onClick: () -> Unit) = Panel(modifier, onClick = onClick) {
    Caption(label)
    Text(value, style = Type.monoMetric)
    Caption(detail)
}

/** Shown while every AI is stopped, with what is known to have stopped. */
@Composable
private fun EmergencyNotice(model: AppModel, connected: Connected, state: LiveState) {
    val emergency = state.emergency
    if (!emergency.stopped) return
    var resuming by remember { mutableStateOf(false) }
    Notice(
        "Semua AI dihentikan${emergency.by?.let { " oleh ${it.name}" }.orEmpty()}",
        Tone.DANGER,
        text = "AI tidak bisa bekerja dan semua permintaan sudo ditahan.",
    ) {
        for (stopped in emergency.sessions) Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stopped.session.name, style = Type.bodyMedium)
                Caption(
                    "${stopped.server.name}: " + when (stopped.state) {
                        "ended" -> "sudah berhenti"
                        "interrupted" -> "Ctrl+C terkirim, belum terbukti berhenti"
                        else -> "server terputus, Ctrl+C belum terkirim"
                    },
                )
            }
            if (stopped.state != "ended") Button("Lihat", R.drawable.ic_visibility, kind = Kind.GHOST) {
                model.open(Route.SessionDetail(stopped.session.id))
            }
        }
        if (connected.can("settings:manage")) Button("Izinkan AI lagi", R.drawable.ic_play_arrow) { resuming = true }
    }
    if (resuming) Confirm(
        "Izinkan AI lagi?",
        "Pastikan masalahnya sudah selesai. Sesi dan permintaan yang tadi dihentikan tidak dilanjutkan otomatis.",
        "Izinkan AI lagi",
        R.drawable.ic_play_arrow,
        onClose = { resuming = false },
    ) { connected.live.put(connected.api.resumeAi()) }
}

/** Whether Android shows our notifications. Read again when the user returns from the system settings. */
@Composable
fun rememberNotificationsEnabled(): Boolean {
    val manager = NotificationManagerCompat.from(LocalContext.current)
    var enabled by remember { mutableStateOf(manager.areNotificationsEnabled()) }
    LifecycleResumeEffect(Unit) {
        enabled = manager.areNotificationsEnabled()
        onPauseOrDispose { }
    }
    return enabled
}

/** Turns notifications on. Null when they already are, or when this phone cannot get them. */
@Composable
fun rememberNotificationSwitch(model: AppModel): (() -> Unit)? {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        // Android asks only twice. After that the switch is only in the system settings.
        if (allowed) model.registerPush() else openNotificationSettings(context)
    }
    if (rememberNotificationsEnabled() || !remember { Push.available(context) }) return null
    return {
        if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else openNotificationSettings(context)
    }
}

/** Asked once, on the first screen after signing in. */
@Composable
fun AskToNotify(model: AppModel) {
    val saved by model.saved.collectAsState()
    val turnOn = rememberNotificationSwitch(model)
    if (saved.askedToNotify || turnOn == null) return
    val asked = { model.app.store.update { it.copy(askedToNotify = true) } }
    Sheet("Beri tahu saat AI minta izin?", asked) {
        Muted("Tanpa notifikasi, izin bisa kedaluwarsa sebelum kamu lihat. Isi command tidak ditampilkan di notifikasi.")
        ButtonRow {
            Button("Nyalakan", R.drawable.ic_notifications, kind = Kind.PRIMARY) { turnOn(); asked() }
            Button("Nanti", R.drawable.ic_close, kind = Kind.GHOST, onClick = asked)
        }
    }
}

private fun openNotificationSettings(context: Context) = context.startActivity(
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
)
