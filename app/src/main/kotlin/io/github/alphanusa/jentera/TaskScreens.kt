package io.github.alphanusa.jentera

import android.icu.text.CompactDecimalFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.alphanusa.jentera.core.AiResult
import io.github.alphanusa.jentera.core.AiUsage
import io.github.alphanusa.jentera.core.LiveState
import io.github.alphanusa.jentera.core.Task
import io.github.alphanusa.jentera.core.TaskList
import io.github.alphanusa.jentera.core.isWebPage
import io.github.alphanusa.jentera.core.lasted
import io.github.alphanusa.jentera.core.report
import io.github.alphanusa.jentera.core.revealHidden
import io.github.alphanusa.jentera.core.splitPath

@Composable
fun TasksScreen(model: AppModel, connected: Connected, state: LiveState) = Page(model, connected, state) {
    val lists = state.taskLists.values.sortedByDescending { it.createdAt }
    val waiting = lists.filter { !it.over }.sumOf { list -> list.tasks.count { it.needsUser } }
    var all by rememberSaveable { mutableStateOf(false) }
    PageHead("Tugas", if (waiting > 0) "$waiting tugas butuh perhatian kamu" else "Dibagi AI di chat, dikerjakan Codex dan Claude Code")
    if (!connected.can("session:read")) {
        Notice("Akunmu tidak punya izin melihat tugas", Tone.WARNING, text = "Izin yang dibutuhkan: session:read.")
        return@Page
    }
    if (!state.loaded) return@Page Muted("Memuat tugas")
    if (lists.any { it.over }) Toggle("Tampilkan yang selesai", all) { all = it }
    // The notification that all tasks are done leads here, so the newest list stays when nothing runs.
    val shown = lists.filter { all || !it.over }.ifEmpty { lists.take(1) }
    for (list in shown) TaskListPanel(model, connected, list)
    if (shown.isEmpty()) Empty(
        R.drawable.ic_checklist,
        "Tidak ada tugas yang berjalan",
        "Minta AI di chat membagi pekerjaan ke Codex atau Claude Code lewat Jentera. Daftarnya muncul di sini.",
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskListPanel(model: AppModel, connected: Connected, list: TaskList) = Panel {
    val action = rememberAction(list.id)
    var cancelling by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Heading(list.title)
        Caption(
            "Dibagi ${list.connection.name} di chat ${list.chat.name}${list.project?.let { ", project ${it.name}" }.orEmpty()}. " +
                "Paling banyak ${list.maxParallel} jalan bersamaan.",
        )
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Status(look(list))
        if (connected.can("session:control") && !list.over) {
            val paused = list.status == "paused"
            Button(if (paused) "Lanjutkan" else "Jeda", if (paused) R.drawable.ic_play_arrow else R.drawable.ic_pause, busy = action.busy) {
                action.run { connected.live.put(connected.api.changeTaskList(list.id, if (paused) "resume" else "pause")) }
            }
            Button("Batalkan semua", R.drawable.ic_close, kind = Kind.GHOST, enabled = !action.busy) { cancelling = true }
        }
    }
    ErrorNotice(action)
    for (task in list.tasks.sortedBy { it.position }) TaskRow(model, list, task)
    if (cancelling) Confirm(
        "Batalkan semua yang belum selesai?",
        "Agent yang sedang berjalan ikut diakhiri. Perubahan file yang sudah dibuat tidak dibatalkan.",
        "Batalkan semua",
        R.drawable.ic_close,
        danger = true,
        onClose = { cancelling = false },
    ) { connected.live.put(connected.api.changeTaskList(list.id, "cancel")) }
}

@Composable
fun TaskRow(model: AppModel, list: TaskList, task: Task) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button) { model.open(Route.TaskDetail(task.id)) }.padding(vertical = 4.dp),
    Arrangement.spacedBy(12.dp),
    Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
        Text(task.title, style = Type.bodyMedium)
        detail(task, list).takeIf { it.isNotEmpty() }?.let {
            Text(it, style = Type.caption, color = palette.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Status(look(task))
    }
    Glyph(R.drawable.ic_chevron_right, tint = palette.textSecondary)
}

private fun tokens(usage: AiUsage?): String =
    usage?.totalTokens?.let { CompactDecimalFormat.getInstance(indonesian, CompactDecimalFormat.CompactStyle.SHORT).format(it) } ?: "Tidak diketahui"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskScreen(model: AppModel, connected: Connected, state: LiveState, id: String) {
    val list = state.taskLists.values.find { list -> list.tasks.any { it.id == id } }
    val task = list?.tasks?.find { it.id == id }
    val loading = rememberAction(id)
    val load = { loading.run { connected.live.put(connected.api.taskList(connected.api.task(id).listId)) } }
    // A notification may open a task of a list that finished long ago.
    LaunchedEffect(id, task == null, state.loaded) { if (task == null && state.loaded) load() }
    var asking by remember(id) { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize()) {
        DetailBar("Tugas", model::back, list?.title)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(16.dp)) {
            Results(model)
            if (task == null) {
                loading.error?.let {
                    Notice(it, Tone.DANGER) { Button("Coba lagi", R.drawable.ic_refresh, kind = Kind.GHOST, onClick = load) }
                } ?: Muted("Memuat tugas")
                return@Column
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(task.title, style = Type.headingXl)
                Status(look(task))
                waitingFor(task, list)?.let { Muted(it) }
            }
            task.error?.let { Notice(it, if (task.status == "failed") Tone.DANGER else Tone.WARNING) }
            if (connected.can("session:control")) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (task.reviewable) Button("Nyatakan hasil", R.drawable.ic_visibility) { asking = "review" }
                if (task.retryable) Button("Ulangi", R.drawable.ic_refresh) { asking = "retry" }
                if (task.cancellable) Button("Batalkan", R.drawable.ic_stop_circle) { asking = "cancel" }
            }
            Part("Laporan", task.report)
            if (task.results.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Caption("Hasil kerja menurut AI")
                WorkResults(model, connected, task.results, task.server.id)
            }
            for (link in task.links.filter { link -> isWebPage(link) && task.results.none { it.text == link } }) Button(
                link, R.drawable.ic_open_in_new, kind = Kind.GHOST,
            ) { model.browser.value = link }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Meta("Server", task.server.name)
                Meta("Folder", task.workingDirectory)
                task.branch?.let { Meta("Branch", it) }
                task.startedAt?.let { start ->
                    Meta("Mulai", start.local(dateAndTime))
                    Meta("Lama", lasted((task.endedAt ?: rememberNow(connected)) - start))
                    Meta("Token", tokens(task.usage))
                }
                if (task.skills.isNotEmpty()) Meta("Skill", task.skills.joinToString())
                if (task.attempt > 1) Meta("Percobaan", "${task.attempt}")
            }
            Part("Instruksi untuk AI", task.instructions.ifEmpty { task.instructionsFile?.let { "Ada di file $it" }.orEmpty() })
            Part("Dianggap selesai kalau", task.criteria)
            task.checkCommand?.let { command ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Caption("Command pemeriksaan")
                    Command(command)
                    task.check?.let { check ->
                        Status(
                            when (check.exitCode) {
                                null -> Look("Hasilnya tidak pasti", Tone.NEUTRAL, R.drawable.ic_info)
                                0 -> Look("Lolos", Tone.SUCCESS, R.drawable.ic_check)
                                else -> Look("Keluar dengan kode ${check.exitCode}", Tone.DANGER, R.drawable.ic_close)
                            },
                        )
                        if (check.output.isNotEmpty()) Command(check.output)
                    }
                }
            }
            Part("Profil", listOf("${provider(task.provider)}, ${task.account.name}", task.accountReason).filter { it.isNotEmpty() }.joinToString("\n"))
            Part("Model", listOf((task.modelUsed ?: task.model) + task.effort?.let { ", effort $it" }.orEmpty(), task.modelReason).filter { it.isNotEmpty() }.joinToString("\n"))
        }
        val login = task?.status == "waiting_login" && state.aiAccounts[task.account.id]?.canManage == true
        if (task != null && (login || task.session != null)) ButtonRow(
            Modifier.fillMaxWidth().background(palette.surface).border(1.dp, palette.border).navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            if (login) Button("Login akun AI", R.drawable.ic_login, kind = Kind.PRIMARY) { model.open(Route.AiLogin(task.account.id, task.server.id)) }
            task.session?.let { session ->
                val answering = task.status == "waiting_input"
                Button(
                    if (answering) "Jawab di terminal" else "Buka terminal",
                    R.drawable.ic_terminal,
                    kind = if (answering) Kind.PRIMARY else Kind.SECONDARY,
                ) { model.open(Route.SessionDetail(session.id)) }
            }
        }
    }

    val close = { asking = null }
    when (asking) {
        "cancel" -> Confirm(
            "Batalkan tugas ini?",
            "Agent yang sedang berjalan diakhiri. Perubahan file yang sudah dibuat tidak dibatalkan, dan tugas yang menunggunya tetap menunggu.",
            "Batalkan tugas",
            R.drawable.ic_close,
            danger = true,
            onClose = close,
        ) { connected.live.put(connected.api.cancelTask(id)) }
        "review" -> Noted("Bagaimana hasilnya?", "Catatan", "Opsional. AI di chat ikut membacanya.", close) { note, action ->
            Button("Sudah benar", R.drawable.ic_check, kind = Kind.PRIMARY, busy = action.busy) {
                action.run { connected.live.put(connected.api.reviewTask(id, true, note)); close() }
            }
            Button("Belum benar", R.drawable.ic_close, enabled = !action.busy) {
                action.run { connected.live.put(connected.api.reviewTask(id, false, note)); close() }
            }
        }
        "retry" -> Noted("Ulangi tugas ini?", "Petunjuk tambahan", "Opsional. Agent melanjutkan percakapan sebelumnya. Akun dan modelnya bisa diganti lewat Jentera di komputer.", close) { note, action ->
            Button("Ulangi", R.drawable.ic_refresh, kind = Kind.PRIMARY, busy = action.busy) {
                action.run { connected.live.put(connected.api.retryTask(id, note)); close() }
            }
            Button("Batal", R.drawable.ic_close, kind = Kind.GHOST, onClick = close)
        }
    }
}

@Composable
private fun Part(title: String, text: String) {
    if (text.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Caption(title)
        Text(text, style = Type.body)
    }
}

/** What an agent says that it left behind. [serverId] is where its files are, and [onOpen] runs before one is opened. */
@Composable
fun WorkResults(model: AppModel, connected: Connected, results: List<AiResult>, serverId: String, onOpen: () -> Unit = {}) = Column {
    for ((kind, text) in results) {
        val file = if (kind == "file" && connected.can("session:control")) splitPath(text) else null
        val open: (() -> Unit)? = when {
            kind == "pr" && isWebPage(text) -> ({ model.browser.value = text })
            file != null -> ({ onOpen(); model.open(Route.File(serverId, file.first)) })
            else -> null
        }
        Row(
            (if (open != null) Modifier.clickable(role = Role.Button, onClick = open) else Modifier).fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 8.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Caption(resultKinds[kind] ?: kind, Modifier.width(84.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    // What a press opens must not look like something else.
                    if (open == null) text else revealHidden(file?.first ?: text),
                    style = if (kind == "pr") Type.body else Type.monoData,
                    color = if (open == null) palette.text else palette.brand,
                )
                file?.second?.trim()?.takeIf { it.isNotEmpty() }?.let { Caption(it) }
            }
            if (open != null) Glyph(if (kind == "pr") R.drawable.ic_open_in_new else R.drawable.ic_chevron_right, tint = palette.brand)
        }
    }
}

/** Asks for a note that goes along with an answer. */
@Composable
private fun Noted(title: String, label: String, hint: String, onClose: () -> Unit, buttons: @Composable (String, Action) -> Unit) = Sheet(title, onClose) {
    val action = rememberAction()
    var note by remember { mutableStateOf("") }
    Field(label, note, { note = it.take(5000) }, hint = hint, long = true)
    ErrorNotice(action)
    ButtonRow { buttons(note.trim(), action) }
}
