package io.github.alphanusa.jentera

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.Selection
import android.text.SpannableStringBuilder
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import androidx.core.widget.doAfterTextChanged
import io.github.alphanusa.jentera.core.Api
import io.github.alphanusa.jentera.core.ApiException
import io.github.alphanusa.jentera.core.LiveState
import io.github.alphanusa.jentera.core.RemoteFile
import io.github.alphanusa.jentera.core.SKILL
import io.github.alphanusa.jentera.core.base
import io.github.alphanusa.jentera.core.parent
import io.github.alphanusa.jentera.core.readText
import io.github.alphanusa.jentera.core.revealHidden
import io.github.alphanusa.jentera.core.size
import io.github.alphanusa.jentera.core.writeText
import kotlin.math.roundToInt

/** Larger text takes a phone too long to open. The backend would take 2 MiB. */
private const val MAX_TEXT = 128L * 1024

/**
 * One file as text. It outlives its screen, so what the user typed is still there after a
 * notification led them somewhere else.
 */
class Editor(private val api: Api, private val route: Route.File) {
    /** The text in the field on screen, which changes it in place. */
    var text: Editable by mutableStateOf(SpannableStringBuilder(), referentialEqualityPolicy())
    var file by mutableStateOf<RemoteFile?>(null)
        private set

    /** What the server has, or null when this is no text that fits. */
    var original by mutableStateOf<String?>(null)
        private set

    /** Why this file cannot be changed here. */
    var blocked by mutableStateOf<String?>(null)
        private set
    private var eol = "\n"
    private var version: String? = null
    var dirty by mutableStateOf(false)
        private set

    fun changed() {
        dirty = original?.let { !text.contentEquals(it) } ?: false
    }

    suspend fun load(discard: Boolean = false) {
        val file = if (route.serverId.startsWith(SKILL)) null else api.file(route.serverId, route.path)
        val content = if (file?.type == "file" && file.size > MAX_TEXT) null else api.readFile(route.serverId, route.path, MAX_TEXT)
        this.file = file
        // What the user typed while this was loading stays, and so does the cursor when nothing changed.
        if (!discard && original != null && (dirty || content?.second == version)) return
        val read = content?.let { readText(it.first) }
        original = read?.text
        version = content?.second
        eol = read?.eol ?: "\n"
        blocked = when {
            content == null -> "File ini lebih besar dari ${size(MAX_TEXT)}, terlalu besar untuk dibuka di sini. Unduh untuk membukanya."
            read == null -> "Isinya bukan teks UTF-8. Unduh untuk membukanya."
            read.eol == null -> "Akhiran barisnya campuran, jadi file ini hanya bisa dilihat di sini."
            else -> null
        }
        text = SpannableStringBuilder(read?.text.orEmpty())
        dirty = false
    }

    /** False when somebody changed the file after it was opened. */
    suspend fun save(overwrite: Boolean): Boolean {
        val written = text.toString()
        try {
            version = api.writeFile(route.serverId, route.path, writeText(written, eol), if (overwrite) "*" else version)
        } catch (e: ApiException) {
            if (e.code == "file_changed") return false
            throw if (e.code != "file_permission_denied") e
            else ApiException(e.status, e.code, "User Jentera di server tidak boleh mengubah file ini atau foldernya. File milik root hanya bisa diubah lewat terminal, dengan izin sudo.")
        }
        original = written
        changed()
        return true
    }
}

@Composable
fun FileScreen(model: AppModel, connected: Connected, state: LiveState, route: Route.File) {
    val editors = connected.desk.editors
    val editor = remember { editors.getOrPut(route) { Editor(connected.api, route) } }
    val loading = rememberAction()
    val saving = rememberAction()
    var conflict by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val server = state.servers[route.serverId]
    val skill = state.skills?.skills?.find { SKILL + it.id == route.serverId }
    val name = revealHidden(base(route.path))

    LaunchedEffect(Unit) { if (!editor.dirty) loading.run { editor.load() } }
    val leave = {
        editors -= route
        model.back()
    }
    val back = { if (editor.dirty) leaving = true else leave() }
    BackHandler(onBack = back)
    fun save(overwrite: Boolean) = saving.run { conflict = !editor.save(overwrite) }

    Column(Modifier.fillMaxSize().background(palette.bg).navigationBarsPadding().imePadding()) {
        val folder = if (route.serverId.startsWith(SKILL)) listOfNotNull("Skill", skill?.name).joinToString(" ") else listOfNotNull(server?.name, revealHidden(parent(route.path))).joinToString()
        DetailBar(name, back, folder) {
            val file = editor.file
            if (server != null && file != null) {
                val download = rememberDownloader(model, connected, server)
                ToolButton(R.drawable.ic_download, "Unduh") { download(listOf(file)) }
            }
            if (editor.original != null && editor.blocked == null) {
                Button("Simpan", R.drawable.ic_save, Modifier.padding(end = 8.dp), Kind.PRIMARY, enabled = editor.dirty, busy = saving.busy) { save(false) }
            }
        }
        val notices = @Composable {
            Results(model)
            loading.error?.let { Notice(it, Tone.DANGER) { Button("Coba lagi", R.drawable.ic_refresh, kind = Kind.GHOST) { loading.run { editor.load() } } } }
            saving.error?.let { Notice(it, Tone.DANGER, text = "Perubahanmu masih ada di sini.", onClose = { saving.error = null }) }
            editor.blocked?.let { Notice(it, Tone.INFO) }
            if (loading.busy && editor.original == null && editor.blocked == null) Muted("Memuat file")
            TransferPanel(model, state, route)
        }
        Column(Modifier.padding(horizontal = 16.dp).padding(top = 12.dp), Arrangement.spacedBy(12.dp)) { notices() }
        if (editor.original != null) key(editor.blocked) { TextArea(editor, "Isi $name", Modifier.weight(1f).fillMaxWidth()) }
    }

    if (conflict) Sheet("File ini berubah di server", { conflict = false }) {
        Muted(
            "Ada yang mengubah $name setelah kamu membukanya, mungkin AI. Perubahanmu belum disimpan. Kalau ditimpa, perubahan mereka " +
                "hilang. Kalau dimuat ulang, perubahanmu yang hilang.",
        )
        ErrorNotice(saving)
        ErrorNotice(loading)
        Button("Timpa", R.drawable.ic_save, kind = Kind.DANGER, busy = saving.busy) { save(true) }
        Button("Muat ulang", R.drawable.ic_refresh, busy = loading.busy) { loading.run { editor.load(discard = true); conflict = false } }
        Button("Kembali", R.drawable.ic_close, kind = Kind.GHOST) { conflict = false }
    }
    if (leaving) Confirm(
        "Buang perubahan?", "Perubahan di $name belum disimpan.", "Buang", R.drawable.ic_delete, danger = true, onClose = { leaving = false },
    ) { leave() }
}

/** The field of Android itself. The one of Compose lays out the whole text again after every key, which takes too long in a long file. */
@Composable
private fun TextArea(editor: Editor, hint: String, modifier: Modifier) {
    val colors = palette
    AndroidView(
        { context ->
            PlainField(context).apply {
                this.hint = hint
                typeface = ResourcesCompat.getFont(context, R.font.kode_mono)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, Type.monoCode.fontSize.value)
                setLineSpacing(0f, 1.25f)
                gravity = Gravity.TOP
                background = null
                val side = (16 * resources.displayMetrics.density).roundToInt()
                setPadding(side, side / 2, side, side)
                // A file can hold passwords, which a keyboard must not learn.
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                if (editor.blocked != null) {
                    keyListener = null
                    setTextIsSelectable(true)
                }
                doAfterTextChanged { editor.changed() }
            }
        },
        modifier,
    ) { field ->
        field.setTextColor(colors.text.toArgb())
        field.setHintTextColor(colors.textSecondary.toArgb())
        field.highlightColor = colors.brand.copy(alpha = 0.3f).toArgb()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) field.textCursorDrawable?.setTint(colors.brand.toArgb())
        if (field.text !== editor.text) {
            // The field copies the text. When the user comes back to this screen, the cursor is still in the old copy.
            val cursor = Selection.getSelectionEnd(editor.text).coerceAtLeast(0)
            field.setText(editor.text)
            editor.text = field.text
            field.setSelection(cursor)
        }
    }
}

/** Pastes without the fonts and colors of a web page. */
@SuppressLint("AppCompatCustomView")
private class PlainField(context: Context) : EditText(context) {
    override fun onTextContextMenuItem(id: Int) = super.onTextContextMenuItem(if (id == android.R.id.paste) android.R.id.pasteAsPlainText else id)
}
