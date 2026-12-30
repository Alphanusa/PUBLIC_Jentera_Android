package io.github.alphanusa.jentera

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import io.github.alphanusa.jentera.core.parseAddress

/** Adds a workspace, or signs in again to [again]. */
@Composable
fun ConnectScreen(model: AppModel, again: Workspace?, canCancel: Boolean) = Centered {
    var address by rememberSaveable(again?.id) { mutableStateOf(again?.address?.removePrefix("https://")?.trimEnd('/').orEmpty()) }
    var wrong by rememberSaveable(again?.id) { mutableStateOf<String?>(null) }
    val action = rememberAction(again?.id)
    val connect = { action.run { wrong = model.signIn(address) } }

    Brand()
    Results(model)
    if (again == null) {
        Muted("Pantau sesi, jawab izin sudo, dan ambil alih terminal dari HP.")
    } else {
        Notice("Login di ${again.name} sudah berakhir", Tone.WARNING, text = "Masuk lagi untuk melanjutkan.")
    }
    Field(
        "Alamat Jentera",
        address,
        { address = it; wrong = null },
        hint = "Alamat yang kamu buka di browser, misalnya jentera.perusahaan.com",
        error = wrong,
        keyboard = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        onDone = connect,
    )
    if (wrong == null && parseAddress(address)?.isHttps == false) {
        Notice("Alamat ini tidak memakai https", Tone.WARNING, text = "Pakai hanya untuk percobaan di jaringan sendiri. Login bisa dibaca perangkat lain di jaringan itu.")
    }
    Button("Masuk lewat browser", R.drawable.ic_login, kind = Kind.PRIMARY, enabled = address.isNotBlank(), busy = action.busy || model.signingIn, onClick = connect)
    if (again != null) {
        Button("Hapus workspace ini", R.drawable.ic_delete, kind = Kind.GHOST) { model.signOut(again) }
    }
    if (canCancel) {
        val other = model.saved.value.workspaces.firstOrNull { it.id != again?.id }
        if (again == null) Button("Batal", R.drawable.ic_close, kind = Kind.GHOST, onClick = model::back)
        else if (other != null) Button("Buka ${other.name}", R.drawable.ic_arrow_back, kind = Kind.GHOST) { model.use(other.id) }
    }
}
