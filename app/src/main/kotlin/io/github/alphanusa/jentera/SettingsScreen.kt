package io.github.alphanusa.jentera

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.alphanusa.jentera.core.LiveState

@Composable
fun SettingsScreen(model: AppModel, connected: Connected, state: LiveState) = Page(model, connected, state, live = false) {
    val workspace = connected.workspace
    val context = LocalContext.current
    var leaving by remember { mutableStateOf(false) }
    PageHead("Pengaturan aplikasi", "Hanya berlaku di HP ini")
    Notifications(model, connected)
    Panel {
        Heading("Workspace ${workspace.name}")
        Caption("${hostOf(workspace)}, login sebagai ${workspace.me.email.ifEmpty { workspace.me.name }}")
        Button("Keluar dari workspace", R.drawable.ic_logout) { leaving = true }
    }
    Caption("Jentera untuk Android ${remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }}")
    Button("Lisensi", R.drawable.ic_info, kind = Kind.GHOST) { model.open(Route.Licenses) }
    if (leaving) Confirm(
        "Keluar dari ${workspace.name}?",
        "HP ini tidak lagi menerima notifikasinya. Terminal yang berjalan tidak ikut berhenti.",
        "Keluar",
        R.drawable.ic_logout,
        onClose = { leaving = false },
    ) { model.signOut(workspace) }
}

@Composable
private fun Notifications(model: AppModel, connected: Connected) = Panel {
    val saved by model.saved.collectAsState()
    val context = LocalContext.current
    val name = connected.workspace.name
    val subscription = saved.find(connected.workspace.id)?.push
    val testing = rememberAction()
    var sent by remember { mutableStateOf(false) }
    Heading("Notifikasi")
    if (!remember { Push.available(context) }) {
        Notice("HP ini tidak bisa menerima notifikasi", Tone.WARNING, text = "Notifikasi butuh Google Play services, atau aplikasi UnifiedPush seperti ntfy. Permintaan izin tetap muncul saat aplikasi dibuka.")
        return@Panel
    }
    rememberNotificationSwitch(model)?.let { turnOn ->
        Notice("Notifikasi masih mati", Tone.WARNING, text = "Izin bisa kedaluwarsa sebelum kamu lihat.") {
            Button("Nyalakan", R.drawable.ic_notifications, onClick = turnOn)
        }
    }
    for ((kind, title) in pushKinds()) Toggle(title, kind in saved.pushKinds) { model.choosePush(kind, it) }
    if (subscription == null) {
        Status(Look("HP ini belum terdaftar di $name", Tone.WARNING, R.drawable.ic_hourglass_top))
        Button("Coba daftarkan lagi", R.drawable.ic_refresh, kind = Kind.GHOST) { model.registerPush() }
    } else {
        Button("Kirim notifikasi percobaan", R.drawable.ic_notifications, busy = testing.busy) {
            sent = false
            testing.run { connected.api.testPush(subscription); sent = true }
        }
        ErrorNotice(testing)
        if (sent) Caption("Terkirim. Notifikasinya muncul sebentar lagi.")
    }
}

/** The texts that the licenses of the parts of this app ask to pass on. */
@Composable
fun LicensesScreen(model: AppModel) = Column(Modifier.fillMaxSize()) {
    val resources = LocalContext.current.resources
    // Split, because one text of this length is slow to lay out.
    val parts = remember { resources.openRawResource(R.raw.licenses).bufferedReader().readText().split("\n\n") }
    DetailBar("Lisensi", model::back)
    LazyColumn(Modifier.weight(1f).navigationBarsPadding().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(parts) { Text(it, style = Type.monoCaption) }
    }
}
