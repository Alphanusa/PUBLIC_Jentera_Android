package io.github.alphanusa.jentera

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.alphanusa.jentera.core.isSafeAddress
import io.github.alphanusa.jentera.core.parseAddress
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Adds a workspace, or signs in again to [again]. */
@Composable
fun ConnectScreen(model: AppModel, again: Workspace?) = Column(
    Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 48.dp),
    Arrangement.spacedBy(20.dp),
) {
    val saved by model.saved.collectAsState()
    val pending = saved.pending
    Brand()
    when {
        model.signingIn -> Heading("Menyelesaikan login")
        pending != null -> Waiting(model, pending)
        else -> AddressForm(model, again, saved)
    }
}

@Composable
private fun Waiting(model: AppModel, pending: PendingLogin) {
    Text("Selesaikan login di browser", style = Type.headingXl)
    Muted("Setelah login, kamu kembali ke aplikasi dan workspace ${pending.name} terbuka.")
    Status(Look("Menunggu login di ${pending.address.toHttpUrl().host}", Tone.WARNING, R.drawable.ic_hourglass_top))
    ButtonRow {
        Button("Buka browser lagi", R.drawable.ic_open_in_new, onClick = model::openLogin)
        Button("Batal", R.drawable.ic_close, kind = Kind.GHOST, onClick = model::cancelLogin)
    }
}

@Composable
private fun AddressForm(model: AppModel, again: Workspace?, saved: Saved) {
    var address by rememberSaveable(again?.id) { mutableStateOf(again?.address?.trimEnd('/').orEmpty()) }
    var name by rememberSaveable(again?.id) { mutableStateOf(again?.name.orEmpty()) }
    var wrong by rememberSaveable(again?.id) { mutableStateOf<String?>(null) }
    val action = rememberAction(again?.id)
    val connect = { action.run { wrong = model.signIn(address, name) } }

    if (again == null) {
        Text("Tambah workspace", style = Type.headingXl)
        Muted("Aplikasi ini tersambung ke Jentera kantor atau server Jentera milikmu.")
    } else {
        Text("Login di ${again.name} sudah berakhir", style = Type.headingXl)
        Muted("Login lagi untuk melanjutkan. Terminal di server tidak ikut berhenti.")
    }
    Results(model)
    Field(
        "Alamat Jentera",
        address,
        { address = it; wrong = null },
        hint = "Minta ke admin kalau belum tahu",
        wrong = wrong,
        keyboard = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, KeyboardType.Uri, ImeAction.Next),
    )
    if (wrong == null && parseAddress(address)?.let { !it.isHttps && isSafeAddress(it) } == true) {
        Notice("Alamat ini tidak memakai https", Tone.WARNING, text = "Pakai hanya untuk percobaan di jaringan sendiri. Login bisa dibaca perangkat lain di jaringan itu.")
    }
    Field(
        "Nama workspace",
        name,
        { name = it.take(60) },
        hint = "Opsional, misalnya Kantor",
        keyboard = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Go),
        onDone = connect,
    )
    ButtonRow {
        Button("Login lewat browser", R.drawable.ic_open_in_new, kind = Kind.PRIMARY, enabled = address.isNotBlank(), busy = action.busy, onClick = connect)
        if (again == null && saved.workspaces.isNotEmpty()) Button("Batal", R.drawable.ic_close, kind = Kind.GHOST, onClick = model::back)
    }
    if (again != null) {
        for (other in saved.workspaces) if (other.id != again.id) {
            Button("Buka ${other.name}", R.drawable.ic_hub) { model.use(other.id) }
        }
        Button("Hapus workspace ini dari HP", R.drawable.ic_delete, kind = Kind.GHOST) { model.signOut(again) }
    }
}
