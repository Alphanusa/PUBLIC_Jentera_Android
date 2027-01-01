package io.github.alphanusa.jentera

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.alphanusa.jentera.core.ApiException
import io.github.alphanusa.jentera.core.Download
import io.github.alphanusa.jentera.core.FileList
import io.github.alphanusa.jentera.core.LiveState
import io.github.alphanusa.jentera.core.Ref
import io.github.alphanusa.jentera.core.RemoteFile
import io.github.alphanusa.jentera.core.Server
import io.github.alphanusa.jentera.core.Transfer
import io.github.alphanusa.jentera.core.Upload
import io.github.alphanusa.jentera.core.base
import io.github.alphanusa.jentera.core.crumbs
import io.github.alphanusa.jentera.core.join
import io.github.alphanusa.jentera.core.messageOf
import io.github.alphanusa.jentera.core.modeText
import io.github.alphanusa.jentera.core.nameProblem
import io.github.alphanusa.jentera.core.parent
import io.github.alphanusa.jentera.core.revealHidden
import io.github.alphanusa.jentera.core.size
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** What the user left open in the files of a workspace, whatever screen is in front of it. */
class Desk(scope: CoroutineScope) {
    /** Folders as they were last seen, so that going back is instant and ends at the same place. */
    val folders = mutableMapOf<Route.Files, FolderView>()
    val editors = mutableMapOf<Route.File, Editor>()

    /** Files that wait for the folder that they go to. */
    var carried by mutableStateOf<Carried?>(null)

    /** Puts them there, also when the user does not wait for it. */
    val putting = Action(scope)
}

class FolderView {
    var list by mutableStateOf<FileList?>(null)
    val scroll = LazyListState()
}

data class Carried(val serverId: String, val files: List<RemoteFile>, val move: Boolean)

@Composable
fun FilesScreen(model: AppModel, connected: Connected, state: LiveState, route: Route.Files) {
    val servers = state.servers.values.sortedBy { it.name }
    val server = servers.find { it.id == route.serverId } ?: servers.find { it.status == "connected" } ?: servers.firstOrNull()
    val allowed = connected.can("session:control")
    val picker = @Composable {
        if (servers.size > 1) Select(
            "Server", servers, server,
            { if (it.status == "connected") it.name else "${it.name}, ${look(it).label.lowercase()}" },
        ) { model.open(Route.Files(it.id)) }
    }
    if (allowed && server?.status == "connected") return key(server.id) { FolderScreen(model, connected, state, server, route.path, picker) }
    Page(model, connected, state) {
        PageHead("File", "Lihat, ubah, unggah, dan unduh file di server")
        when {
            !allowed -> Notice("Akunmu tidak punya izin membuka file", Tone.WARNING, text = "Izin yang dibutuhkan: session:control.")
            server != null -> {
                picker()
                Notice("${server.name} belum terhubung", Tone.WARNING, text = "File bisa dibuka setelah servernya terhubung lagi.")
            }
            state.loaded -> Empty(R.drawable.ic_dns, "Belum ada server", "Tambahkan server lewat Jentera di komputer.")
            state.failure == null -> Muted("Memuat server")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FolderScreen(model: AppModel, connected: Connected, state: LiveState, server: Server, path: String, picker: @Composable () -> Unit) {
    val api = connected.api
    val desk = connected.desk
    val transfers = model.app.transfers
    val view = remember { desk.folders.getOrPut(Route.Files(server.id, path), ::FolderView) }
    val here = view.list?.path ?: path

    // A new request replaces the one that still runs, which may not know of the last change.
    var wanted by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf<String?>(null) }
    val refresh = { wanted++; Unit }
    LaunchedEffect(wanted) {
        loading = true
        failure = null
        try {
            view.list = api.files(server.id, path)
        } catch (e: IOException) {
            failure = messageOf(e)
        }
        loading = false
    }
    LaunchedEffect(Unit) { transfers.arrived.collect { if (it == server.id to view.list?.path) refresh() } }

    var found by remember { mutableStateOf<Pair<String, FileList>?>(null) }
    /** The files that are picked, by path. */
    val picked = remember { mutableStateMapOf<String, RemoteFile>() }
    var sheet by remember { mutableStateOf<(@Composable () -> Unit)?>(null) }
    val close = { sheet = null }
    val opening = rememberAction()
    BackHandler(found != null) { found = null }
    BackHandler(picked.isNotEmpty(), picked::clear)

    suspend fun change(work: suspend () -> Unit) = try {
        work()
    } finally {
        // Also after an error: some of it may have been done.
        found = null
        picked.clear()
        refresh()
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val download = rememberDownloader(model, connected, server)
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        scope.launch {
            transfers.add(withContext(Dispatchers.IO) {
                uris.map { uri -> PickedFile(model.app, uri).let { Upload(api, Ref(server.id, server.name), join(here, it.name()), it) } }
            })
        }
    }

    fun carry(files: List<RemoteFile>, move: Boolean) {
        desk.carried = Carried(server.id, files, move)
        picked.clear()
    }

    fun askDelete(files: List<RemoteFile>) {
        sheet = { DeleteSheet(files, close) { change { for (file in files) api.deleteFile(server.id, file) } } }
    }

    /** Puts what is carried into this folder. Returns the names that are already taken here. */
    suspend fun put(overwrite: Boolean): List<String> {
        val carried = desk.carried ?: return emptyList()
        val taken = mutableListOf<RemoteFile>()
        var left = carried.files
        try {
            for (file in carried.files) {
                val same = parent(file.path) == here
                val to = join(here, if (same) "salinan-${file.name}" else file.name)
                try {
                    if (!carried.move) api.copyFile(server.id, file.path, to, overwrite)
                    else if (!same) api.moveFile(server.id, file.path, to, overwrite)
                } catch (e: ApiException) {
                    if (e.code != "file_exists" || overwrite) throw e
                    taken += file
                }
                left = left - file
            }
        } finally {
            desk.carried = carried.copy(files = taken + left).takeIf { it.files.isNotEmpty() }
        }
        return taken.map { if (parent(it.path) == here) "salinan-${it.name}" else it.name }
    }

    fun paste() = desk.putting.run {
        change {
            val taken = put(overwrite = false)
            if (taken.isNotEmpty()) sheet = {
                Confirm(
                    "Timpa yang sudah ada?",
                    "Di folder ini sudah ada ${names(taken)}. Kalau ditimpa, file yang lama hilang dan tidak bisa dikembalikan. Folder tidak pernah ditimpa.",
                    "Timpa", R.drawable.ic_content_paste, danger = true, onClose = close,
                ) { change { put(overwrite = true) } }
            }
        }
    }

    fun showActions(file: RemoteFile) {
        sheet = {
            Sheet(revealHidden(file.name), close) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(revealHidden(file.path), style = Type.monoCaption, color = palette.textSecondary)
                    Caption(facts(file) + if (server.platform == "windows") "" else ", ${modeText(file.mode)}")
                }
                Column {
                    if (file.isFile) {
                        Item(R.drawable.ic_visibility, "Buka") { close(); model.open(Route.File(server.id, file.path)) }
                        Item(R.drawable.ic_download, "Unduh") { close(); download(listOf(file)) }
                    }
                    Item(R.drawable.ic_edit, "Ganti nama") {
                        sheet = {
                            NameSheet("Ganti nama", "Nama baru", "Simpan", R.drawable.ic_check, file.name, close) { name ->
                                if (name != file.name) change { api.moveFile(server.id, file.path, join(parent(file.path), name)) }
                            }
                        }
                    }
                    Item(R.drawable.ic_drive_file_move, "Pindahkan") { close(); carry(listOf(file), move = true) }
                    Item(R.drawable.ic_content_copy, "Salin") { close(); carry(listOf(file), move = false) }
                    if (server.platform != "windows" && file.type != "symlink") Item(R.drawable.ic_key, "Ubah izin") {
                        sheet = { ModeSheet(file, close) { mode -> change { api.setFileMode(server.id, file.path, mode) } } }
                    }
                    Item(R.drawable.ic_delete, "Hapus", danger = true) { askDelete(listOf(file)) }
                }
            }
        }
    }

    fun showNew() {
        sheet = {
            Sheet("Buat di folder ini", close) {
                Column {
                    Item(R.drawable.ic_create_new_folder, "Folder baru") {
                        sheet = {
                            NameSheet("Folder baru", "Nama folder", "Buat", R.drawable.ic_create_new_folder, "", close) { change { api.makeFolder(server.id, join(here, it)) } }
                        }
                    }
                    Item(R.drawable.ic_draft, "File baru") {
                        sheet = {
                            NameSheet("File baru", "Nama file", "Buat", R.drawable.ic_add, "", close) { change { api.writeFile(server.id, join(here, it), ByteArray(0), null) } }
                        }
                    }
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        PullToRefreshBox(loading, refresh, Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), view.scroll, PaddingValues(16.dp)) {
                item(key = "") {
                    Column(Modifier.padding(bottom = 16.dp), Arrangement.spacedBy(12.dp)) {
                        Results(model)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) { PageHead("File", server.name) }
                            if (view.list != null) ToolButton(R.drawable.ic_search, "Cari di folder ini") {
                                sheet = { SearchSheet(close) { text -> found = text to api.searchFiles(server.id, here, text) } }
                            }
                        }
                        picker()
                        if (here.isNotEmpty()) Crumbs(here) { model.open(Route.Files(server.id, it)) }
                        if (view.list != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button("Unggah", R.drawable.ic_upload, kind = Kind.PRIMARY) {
                                try {
                                    upload.launch(arrayOf("*/*"))
                                } catch (_: ActivityNotFoundException) {
                                    model.notice = Outcome("HP ini tidak punya aplikasi untuk memilih file.", failed = true)
                                }
                            }
                            Button("Baru", R.drawable.ic_add, onClick = ::showNew)
                            Button("Terminal", R.drawable.ic_terminal, kind = Kind.GHOST, busy = opening.busy) {
                                opening.run { openTerminal(model, connected, server.id, folder = here) }
                            }
                        }
                        TransferPanel(model, state)
                        ErrorNotice(opening)
                        desk.putting.error?.let { Notice(it, Tone.DANGER, onClose = { desk.putting.error = null }) }
                        failure?.let {
                            Notice(it, Tone.DANGER) {
                                ButtonRow {
                                    Button("Coba lagi", R.drawable.ic_refresh, kind = Kind.GHOST, onClick = refresh)
                                    if (path.isNotEmpty()) Button("Ke folder home", R.drawable.ic_folder, kind = Kind.GHOST) { model.open(Route.Files(server.id)) }
                                }
                            }
                        }
                        val result = found
                        if (result != null) Row(verticalAlignment = Alignment.CenterVertically) {
                            val (text, list) = result
                            Muted(
                                "${list.entries.size} hasil untuk \"$text\" di folder ini dan di dalamnya." +
                                    if (list.truncated) " Pencarian berhenti lebih awal, jadi mungkin masih ada yang lain." else "",
                                Modifier.weight(1f),
                            )
                            ToolButton(R.drawable.ic_close, "Tutup hasil") { found = null }
                        } else if (view.list?.truncated == true) {
                            Notice("Isi folder ini terlalu banyak", Tone.INFO, text = "Hanya 5.000 yang tampil. Pakai pencarian untuk menemukan sisanya.")
                        }
                        val shown = result?.second ?: view.list
                        if (shown?.entries?.isEmpty() == true) Muted(if (result != null) "Tidak ada yang cocok." else "Folder ini kosong.")
                    }
                }
                items((found?.second ?: view.list)?.entries.orEmpty(), { it.path }) { file ->
                    val pick = { if (file.path in picked) picked -= file.path else picked[file.path] = file }
                    FileRow(
                        file, if (found != null) parent(file.path) else null, (file.path in picked).takeIf { picked.isNotEmpty() },
                        onMore = { showActions(file) }, onPick = pick,
                    ) {
                        when {
                            picked.isNotEmpty() -> pick()
                            file.isFolder -> model.open(Route.Files(server.id, file.path))
                            file.isFile -> model.open(Route.File(server.id, file.path))
                            else -> showActions(file)
                        }
                    }
                }
            }
        }
        val carried = desk.carried?.takeIf { it.serverId == server.id }
        if (picked.isNotEmpty()) Bar("${picked.size} dipilih", { picked.clear() }) {
            val files = picked.values.toList()
            if (files.all { it.isFile }) ToolButton(R.drawable.ic_download, "Unduh") { picked.clear(); download(files) }
            ToolButton(R.drawable.ic_drive_file_move, "Pindahkan") { carry(files, move = true) }
            ToolButton(R.drawable.ic_content_copy, "Salin") { carry(files, move = false) }
            ToolButton(R.drawable.ic_delete, "Hapus", tint = palette.danger) { askDelete(files) }
        } else if (carried != null) Bar(
            (if (carried.move) "Pindahkan " else "Salin ") + (carried.files.singleOrNull()?.let { revealHidden(it.name) } ?: "${carried.files.size} item"),
            { desk.carried = null; desk.putting.error = null },
        ) {
            Button("Taruh di sini", R.drawable.ic_content_paste, kind = Kind.PRIMARY, enabled = view.list != null, busy = desk.putting.busy, onClick = ::paste)
        }
    }
    sheet?.let { key(it) { it() } }
}

/** What can be done with something that waits for it, below the folder. */
@Composable
private fun Bar(title: String, onClose: () -> Unit, actions: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().background(palette.surface).border(1.dp, palette.border).heightIn(min = 56.dp).padding(start = 4.dp, end = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    ToolButton(R.drawable.ic_close, "Batal", onClick = onClose)
    Text(title, Modifier.weight(1f), style = Type.bodyMedium, maxLines = 2)
    actions()
}

@Composable
private fun Crumbs(path: String, onOpen: (String) -> Unit) {
    val scroll = rememberScrollState()
    // The end says where the user is.
    LaunchedEffect(path, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(Modifier.horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
        crumbs(path).forEachIndexed { i, (name, to) ->
            if (i > 1) Text("/", style = Type.monoData, color = palette.textSecondary)
            Box(Modifier.clickable(to != path, role = Role.Button) { onOpen(to) }.heightIn(min = 48.dp).padding(horizontal = 6.dp), Alignment.Center) {
                Text(revealHidden(name), style = Type.monoData, color = if (to == path) palette.text else palette.brand)
            }
        }
    }
}

/** "2,1 KB, 30 Des 2026 18.40" */
private fun facts(file: RemoteFile) = listOfNotNull(
    size(file.size).takeIf { file.type == "file" },
    file.modifiedAt.local(dateAndTime),
    file.target?.let { "tautan ke ${revealHidden(it)}${if (file.targetType == null) ", tujuannya tidak ada" else ""}" },
).joinToString()

@Composable
private fun FileRow(
    file: RemoteFile,
    folder: String?,
    /** Null while the user is not picking files. */
    picked: Boolean?,
    onMore: () -> Unit,
    onPick: () -> Unit,
    onOpen: () -> Unit,
) = Row(
    Modifier.fillMaxWidth().background(if (picked == true) palette.brandSubtle else palette.surface).border(0.5.dp, palette.border)
        .combinedClickable(role = Role.Button, onLongClickLabel = "Pilih", onLongClick = onPick, onClick = onOpen)
        .heightIn(min = 60.dp).padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
    Arrangement.spacedBy(12.dp),
    Alignment.CenterVertically,
) {
    val icon = if (file.isFolder) R.drawable.ic_folder else if (file.isFile) R.drawable.ic_draft else R.drawable.ic_link
    when (picked) {
        null -> Glyph(icon, 22.dp, if (file.isFolder) palette.brand else palette.textSecondary)
        true -> Glyph(R.drawable.ic_check_circle, 22.dp, palette.brand, "Dipilih")
        false -> Glyph(R.drawable.ic_radio_button_unchecked, 22.dp, palette.textSecondary, "Belum dipilih")
    }
    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
        Text(revealHidden(file.name), style = Type.bodyMedium)
        if (folder != null) Text(revealHidden(folder), style = Type.monoCaption, color = palette.textSecondary)
        Caption(facts(file))
    }
    if (picked == null) ToolButton(R.drawable.ic_more_vert, "Tindakan untuk ${file.name}", tint = palette.textSecondary, onClick = onMore)
}

@Composable
private fun Item(icon: Int, label: String, danger: Boolean = false, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp),
    Arrangement.spacedBy(12.dp),
    Alignment.CenterVertically,
) {
    val tint = if (danger) palette.danger else palette.text
    Glyph(icon, 20.dp, tint)
    Text(label, style = Type.bodyMedium, color = tint)
}

private val plain = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Done)

@Composable
private fun NameSheet(title: String, field: String, label: String, icon: Int, name: String, onClose: () -> Unit, onConfirm: suspend (String) -> Unit) =
    Sheet(title, onClose) {
        var value by remember { mutableStateOf(name) }
        var wrong by remember { mutableStateOf<String?>(null) }
        val action = rememberAction()
        val confirm = {
            wrong = nameProblem(value)
            if (wrong == null) action.run { onConfirm(value); onClose() }
        }
        Field(field, value, { value = it; wrong = null }, wrong = wrong, keyboard = plain, onDone = confirm)
        ErrorNotice(action)
        ButtonRow {
            Button(label, icon, kind = Kind.PRIMARY, busy = action.busy, onClick = confirm)
            Button("Batal", R.drawable.ic_close, kind = Kind.GHOST, onClick = onClose)
        }
    }

@Composable
private fun SearchSheet(onClose: () -> Unit, onSearch: suspend (String) -> Unit) = Sheet("Cari di folder ini", onClose) {
    var text by remember { mutableStateOf("") }
    val action = rememberAction()
    val search = { if (text.isNotBlank()) action.run { onSearch(text.trim()); onClose() } }
    Field("Bagian dari nama", text, { text = it }, hint = "Folder di dalamnya ikut dicari", keyboard = plain.copy(imeAction = ImeAction.Search), onDone = search)
    ErrorNotice(action)
    ButtonRow {
        Button("Cari", R.drawable.ic_search, kind = Kind.PRIMARY, enabled = text.isNotBlank(), busy = action.busy, onClick = search)
        Button("Batal", R.drawable.ic_close, kind = Kind.GHOST, onClick = onClose)
    }
}

/** "a, b, c, dan 4 lainnya" */
private fun names(all: List<String>) =
    all.take(3).joinToString { revealHidden(it) } + if (all.size > 3) ", dan ${all.size - 3} lainnya" else ""

@Composable
private fun DeleteSheet(files: List<RemoteFile>, onClose: () -> Unit, onConfirm: suspend () -> Unit) {
    val one = files.singleOrNull()
    val what = when {
        one == null -> "${names(files.map { it.name })}. Folder dihapus bersama semua isinya."
        one.type == "directory" -> "${revealHidden(one.path)}\n\nFolder ini dan semua isinya dihapus."
        one.type == "symlink" -> "${revealHidden(one.path)}\n\nHanya tautannya yang dihapus, tujuannya tidak."
        else -> "${revealHidden(one.path)}\n\nFile ini dihapus."
    }
    Confirm(
        "Hapus ${one?.let { revealHidden(it.name) } ?: "${files.size} item"}?",
        "$what Tidak ada tempat sampah, jadi tidak bisa dikembalikan.",
        "Hapus", R.drawable.ic_delete, danger = true, onClose, onConfirm,
    )
}

@Composable
private fun ModeSheet(file: RemoteFile, onClose: () -> Unit, onConfirm: suspend (String) -> Unit) = Sheet("Izin ${revealHidden(file.name)}", onClose) {
    var mode by remember { mutableIntStateOf((file.mode.toIntOrNull(8) ?: 0) and 0x1FF) }
    val action = rememberAction()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Pemilik", "Grup", "Orang lain").forEachIndexed { i, who ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(who, Modifier.weight(1f), style = Type.bodyMedium)
                listOf("Baca", "Tulis", "Jalankan").forEachIndexed { j, what ->
                    val bit = 1 shl (8 - i * 3 - j)
                    val on = mode and bit != 0
                    Box(
                        Modifier.heightIn(min = 48.dp).toggleable(on, role = Role.Checkbox) { mode = mode xor bit }.semantics { contentDescription = "$who: $what" },
                        Alignment.Center,
                    ) { Badge(what, if (on) Tone.SUCCESS else Tone.NEUTRAL) }
                }
            }
        }
    }
    val octal = "0" + mode.toString(8).padStart(3, '0')
    Text("$octal ${modeText(octal)}", style = Type.monoData)
    if (mode and 2 != 0) Text("Semua user di server ini bisa mengubah ${if (file.type == "directory") "isi folder" else "file"} ini.", style = Type.caption, color = palette.warning)
    ErrorNotice(action)
    ButtonRow {
        Button("Simpan", R.drawable.ic_check, kind = Kind.PRIMARY, busy = action.busy) { action.run { onConfirm(octal); onClose() } }
        Button("Batal", R.drawable.ic_close, kind = Kind.GHOST, onClick = onClose)
    }
}

/** Downloads files to the phone. Android 9 and older ask for a permission first. */
@Composable
fun rememberDownloader(model: AppModel, connected: Connected, server: Server): (List<RemoteFile>) -> Unit {
    val context = LocalContext.current
    val asked = remember { mutableStateListOf<RemoteFile>() }
    val start = { files: List<RemoteFile> ->
        model.app.transfers.add(files.map { Download(connected.api, Ref(server.id, server.name), it.path, SavedFile(model.app, it.name)) })
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) start(asked.toList())
        else model.notice = Outcome("Tanpa izin penyimpanan, file tidak bisa disimpan di folder Download.", failed = true)
    }
    return { files ->
        val needed = Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q || ContextCompat.checkSelfPermission(context, needed) == PackageManager.PERMISSION_GRANTED) start(files)
        else {
            asked.clear()
            asked += files
            permission.launch(needed)
        }
    }
}

/** What is on its way in this workspace, or only to and from one file, and what came of it. */
@Composable
fun TransferPanel(model: AppModel, state: LiveState, only: Route.File? = null) {
    val transfers = model.app.transfers
    val all = transfers.items.filter { it.server.id in state.servers && (only == null || only == Route.File(it.server.id, it.path)) }.map { transfer ->
        transfer to key(transfer) { transfer.progress.collectAsState().value }
    }
    if (all.isEmpty()) return
    val (queued, shown) = all.partition { (_, progress) -> progress.state == Transfer.State.WAITING }
    val done = shown.filter { (_, progress) -> progress.state == Transfer.State.DONE }
    Panel {
        for ((transfer, progress) in shown) key(transfer) { TransferRow(model, transfer, progress) }
        if (queued.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
            Muted("${queued.size} file antre", Modifier.weight(1f))
            Button("Batalkan", R.drawable.ic_close, kind = Kind.GHOST) { for ((transfer) in queued) transfers.remove(transfer) }
        }
        if (done.size > 1) Button("Tutup yang selesai", R.drawable.ic_check, kind = Kind.GHOST) { for ((transfer) in done) transfers.remove(transfer) }
    }
}

private fun look(transfer: Transfer, progress: Transfer.Progress) = when (progress.state) {
    Transfer.State.WAITING -> Look("Antre", Tone.NEUTRAL, R.drawable.ic_schedule)
    Transfer.State.MOVING -> if (transfer is Download) Look("Mengunduh", Tone.INFO, R.drawable.ic_download) else Look("Mengunggah", Tone.INFO, R.drawable.ic_upload)
    Transfer.State.RETRYING -> Look("Koneksi putus, mencoba lagi", Tone.WARNING, R.drawable.ic_hourglass_top)
    Transfer.State.DONE -> Look("Tersimpan di folder Download", Tone.SUCCESS, R.drawable.ic_check_circle)
    Transfer.State.EXISTS -> Look("Sudah ada file dengan nama ini", Tone.WARNING, R.drawable.ic_warning)
    Transfer.State.FAILED -> Look("Gagal", Tone.DANGER, R.drawable.ic_error)
}

@Composable
private fun TransferRow(model: AppModel, transfer: Transfer, progress: Transfer.Progress) = Row(verticalAlignment = Alignment.CenterVertically) {
    val transfers = model.app.transfers
    val moving = progress.state == Transfer.State.MOVING || progress.state == Transfer.State.RETRYING
    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
        Text(revealHidden(if (transfer is Download) transfer.saved.name else base(transfer.path)), style = Type.bodyMedium)
        Status(look(transfer, progress))
        if (moving) {
            Box(Modifier.fillMaxWidth().height(4.dp).background(palette.border).progressSemantics(progress.fraction)) {
                Box(Modifier.fillMaxWidth(progress.fraction).height(4.dp).background(palette.brand))
            }
            Caption(if (progress.size > 0) "${size(progress.done)} dari ${size(progress.size)}, ${transfer.server.name}" else transfer.server.name)
        }
        if (progress.state == Transfer.State.FAILED) progress.error?.let { Caption(it) }
        when (progress.state) {
            Transfer.State.EXISTS -> Button("Timpa", R.drawable.ic_upload) {
                (transfer as Upload).overwrite = true
                transfers.again(transfer)
            }
            Transfer.State.FAILED -> Button("Coba lagi", R.drawable.ic_refresh) { transfers.again(transfer) }
            Transfer.State.DONE -> if (transfer is Download) OpenSaved(model, transfer.saved)
            else -> Unit
        }
    }
    ToolButton(R.drawable.ic_close, "${if (moving) "Batalkan" else "Tutup"} ${base(transfer.path)}", tint = palette.textSecondary) { transfers.remove(transfer) }
}

@Composable
private fun OpenSaved(model: AppModel, saved: SavedFile) {
    val context = LocalContext.current
    val address = saved.address ?: return
    Button("Buka", R.drawable.ic_open_in_new) {
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(address, context.contentResolver.getType(address))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            model.notice = Outcome("Tidak ada aplikasi di HP ini yang bisa membuka ${saved.name}.", failed = true)
        }
    }
}
