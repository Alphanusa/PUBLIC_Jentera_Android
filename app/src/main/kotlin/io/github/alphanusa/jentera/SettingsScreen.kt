package io.github.alphanusa.jentera

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.alphanusa.jentera.core.LiveState

private val confirmations = mapOf(
    "off" to ("Mati" to "Cukup satu tekan untuk mengizinkan sudo"),
    "basic" to ("Verifikasi biasa" to "Masuk ulang di Logto, misalnya dengan password"),
    "mfa" to ("Passkey atau 2FA" to "Verifikasi yang lebih kuat di Logto"),
)

@Composable
fun SettingsScreen(model: AppModel, connected: Connected, state: LiveState) = Page(model, connected, state) {
    PageHead("Pengaturan")
    Workspaces(model)
    Notifications(model, connected)
    Panel {
        var confirmation by remember { mutableStateOf<String?>(null) }
        val loading = rememberAction()
        LaunchedEffect(Unit) { loading.run { confirmation = connected.api.settings().sudoConfirmation } }
        Heading("Konfirmasi izin sudo")
        ErrorNotice(loading)
        confirmation?.let { value ->
            val (title, detail) = confirmations[value] ?: (value to "")
            Text(title, style = Type.bodyMedium)
            Caption(detail)
        }
        Caption("Berlaku untuk semua orang di Jentera ini. Ubah lewat Jentera di komputer.")
    }
    Panel {
        val context = LocalContext.current
        val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
        Heading("Tentang aplikasi")
        Caption("Jentera untuk Android $version")
        Button("Lisensi", R.drawable.ic_info, kind = Kind.GHOST) { model.open(Route.Licenses) }
    }
}

@Composable
private fun Workspaces(model: AppModel) = Panel {
    val saved by model.saved.collectAsState()
    var leaving by remember { mutableStateOf<Workspace?>(null) }
    Heading("Workspace")
    Muted("Satu workspace adalah satu server Jentera dengan akunmu di sana. Datanya terpisah.")
    for (workspace in saved.workspaces) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Choice(
            R.drawable.ic_hub,
            workspace.name,
            "${workspace.me.name}, ${hostOf(workspace)}" + if (workspace.token == null) ". Login sudah berakhir" else "",
            workspace.id == saved.active,
        ) { model.use(workspace.id) }
        Button("Keluar dari ${workspace.name}", R.drawable.ic_logout, kind = Kind.GHOST) { leaving = workspace }
    }
    Button("Tambah workspace", R.drawable.ic_add) { model.open(Route.AddWorkspace) }
    leaving?.let { workspace ->
        Confirm(
            "Keluar dari ${workspace.name}?",
            "HP ini tidak lagi menerima notifikasinya. Terminal yang berjalan tidak ikut berhenti.",
            "Keluar",
            R.drawable.ic_logout,
            onClose = { leaving = null },
        ) { model.signOut(workspace) }
    }
}

@Composable
private fun Notifications(model: AppModel, connected: Connected) = Panel {
    val saved by model.saved.collectAsState()
    val context = LocalContext.current
    val subscription = saved.find(connected.workspace.id)?.push
    val testing = rememberAction()
    var sent by remember { mutableStateOf(false) }
    Heading("Notifikasi")
    if (!remember { Push.available(context) }) {
        Notice("HP ini tidak bisa menerima notifikasi", Tone.WARNING, text = "Notifikasi butuh Google Play services. Permintaan izin tetap muncul saat aplikasi dibuka.")
        return@Panel
    }
    NotificationsOff(model)
    if (subscription != null) Status(Look("HP ini terdaftar di ${connected.workspace.name}", Tone.SUCCESS, R.drawable.ic_check_circle))
    else {
        Status(Look("HP ini belum terdaftar di ${connected.workspace.name}", Tone.WARNING, R.drawable.ic_hourglass_top))
        Button("Coba daftarkan lagi", R.drawable.ic_refresh, kind = Kind.GHOST) { model.registerPush() }
    }
    for ((kind, title) in pushKinds()) {
        val on = kind in saved.pushKinds
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Switch) { model.choosePush(kind, it) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f), style = Type.body)
            Switch(
                on,
                null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = palette.brandOn,
                    checkedTrackColor = palette.brand,
                    uncheckedThumbColor = palette.textSecondary,
                    uncheckedTrackColor = palette.surface,
                    uncheckedBorderColor = palette.border,
                ),
            )
        }
    }
    if (subscription != null) {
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
