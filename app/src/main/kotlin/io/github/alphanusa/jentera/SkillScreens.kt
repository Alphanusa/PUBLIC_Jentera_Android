package io.github.alphanusa.jentera

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.alphanusa.jentera.core.DiffLine
import io.github.alphanusa.jentera.core.FileChange
import io.github.alphanusa.jentera.core.LiveState
import io.github.alphanusa.jentera.core.PhoneException
import io.github.alphanusa.jentera.core.SKILL
import io.github.alphanusa.jentera.core.Skill
import io.github.alphanusa.jentera.core.SkillFile
import io.github.alphanusa.jentera.core.SkillProposal
import io.github.alphanusa.jentera.core.changesOf
import io.github.alphanusa.jentera.core.diffLines
import io.github.alphanusa.jentera.core.revealHidden
import io.github.alphanusa.jentera.core.size

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SkillsScreen(model: AppModel, connected: Connected, state: LiveState) = Page(model, connected, state) {
    PageHead("Skill", "Panduan untuk AI yang mengerjakan tugasmu. Setiap AI hanya mendapat skill yang dibutuhkannya.")
    if (!connected.can("mcp:manage")) {
        Notice("Akunmu tidak punya izin melihat skill", Tone.WARNING, text = "Izin yang dibutuhkan: mcp:manage.")
        return@Page
    }
    if (!state.loaded) return@Page
    val list = state.skills
    if (list == null) {
        Notice("Jentera ini belum punya skill", Tone.INFO, text = "Perbarui backend Jentera di servernya dulu.")
        return@Page
    }
    for (skill in state.proposals) ProposalPanel(model, skill)
    val own = list.skills.filter { it.active }
    for (skill in own) Panel(onClick = { model.open(Route.SkillDetail(skill.id)) }) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(skill.name, style = Type.bodyMedium)
            Text(revealHidden(skill.about), style = Type.caption, color = palette.textSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Badge(workerLabel(skill.worker), if (skill.worker == "always") Tone.INFO else Tone.NEUTRAL)
            if (skill.leader) Badge("Untuk leader", Tone.NEUTRAL)
            if (skill.scripts) Badge("Berisi script", Tone.WARNING)
        }
        Enabled(connected, skill)
    }
    if (own.isEmpty()) Empty(R.drawable.ic_menu_book, "Belum ada skill", "Tambahkan lewat Jentera di komputer, dari folder yang berisi SKILL.md. Usulan skill dari AI muncul di sini.")
    else Caption("Skill yang nonaktif tetap tersimpan, tetapi tidak terlihat oleh AI mana pun. Menambah dan menghapus skill dilakukan lewat Jentera di komputer.")

    var reading by remember { mutableStateOf<Pair<String, String>?>(null) }
    Panel {
        Heading("Panduan bawaan Jentera")
        Caption("Selalu dipakai, dan tidak bisa diubah. Leader adalah AI yang chat denganmu. Worker adalah Codex atau Claude Code yang dimulainya.")
        Button("Panduan leader", R.drawable.ic_visibility, kind = Kind.GHOST) { reading = "Panduan leader" to list.roles.leader }
        Button("Panduan worker", R.drawable.ic_visibility, kind = Kind.GHOST) { reading = "Panduan worker" to list.roles.worker }
    }
    reading?.let { (title, text) -> Sheet(title, { reading = null }) { SelectionContainer { Text(text, style = Type.body) } } }
}

private fun workerLabel(worker: String) = skillWorkers[worker]?.first ?: worker

/** Off, no AI sees the skill, and it stays as it is. */
@Composable
private fun Enabled(connected: Connected, skill: Skill, onChanged: () -> Unit = {}) {
    val action = rememberAction(skill.id)
    Toggle(if (skill.enabled) "Aktif" else "Nonaktif", skill.enabled) { on ->
        action.run {
            connected.api.enableSkill(skill.id, on)
            connected.live.loadSkills()
            onChanged()
        }
    }
    ErrorNotice(action)
}

private fun origin(skill: Skill) = skill.proposal?.let { wanted ->
    listOfNotNull(wanted.agent?.let { "Worker ${it.session.name} (${provider(it.provider)})" }, wanted.app.name, wanted.chat.name.takeIf { it.isNotEmpty() }?.let { "chat $it" }, wanted.createdAt.local(dateAndTime)).joinToString()
}.orEmpty()

private fun proposer(wanted: SkillProposal) = if (wanted.agent != null) "Worker" else "AI"

/** What an AI wrote is only answered on the page of the skill, where all of it can be read. */
@Composable
fun ProposalPanel(model: AppModel, skill: Skill) = Panel(border = palette.warning, onClick = { model.open(Route.SkillDetail(skill.id)) }) {
    val wanted = skill.proposal ?: return@Panel
    Text(proposer(wanted) + if (skill.active) " mau mengubah skill ${skill.name}" else " mengusulkan skill baru: ${skill.name}", style = Type.bodyMedium)
    Caption(origin(skill))
    if (wanted.reason.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Caption("Alasan dari AI, belum tentu benar")
        Text(revealHidden(wanted.reason), style = Type.body)
    }
    if (wanted.scripts) Badge("Berisi script", Tone.WARNING)
    Button("Periksa dan jawab", R.drawable.ic_visibility) { model.open(Route.SkillDetail(skill.id)) }
}

/** One skill: what it is for, who gets it, and its files. Or what an AI wants to make of it, in full. */
@Composable
fun SkillScreen(model: AppModel, connected: Connected, state: LiveState, id: String) {
    /** What is on screen, and so what the user approves. */
    var shown by remember { mutableStateOf<Skill?>(null) }
    /** What Jentera has by now, when that is something else. */
    var newer by remember { mutableStateOf<Skill?>(null) }
    var reading by remember { mutableStateOf<FileChange?>(null) }
    var editing by remember { mutableStateOf(false) }
    var rejecting by remember { mutableStateOf(false) }
    val loading = rememberAction()
    val answering = rememberAction()

    val show = { skill: Skill ->
        shown = skill
        newer = null
        reading = null
    }
    val load = {
        loading.run {
            val fresh = connected.api.skill(id)
            // What the user reads before they approve it never changes under their hands.
            if (shown?.proposal == null) show(fresh) else if (fresh != shown) newer = fresh
        }
    }
    val listed = state.skills?.skills?.find { it.id == id }
    LaunchedEffect(listed) { if (shown?.copy(content = null, proposed = null) != listed || listed == null) load() }

    val change = reading
    if (change != null) {
        BackHandler { reading = null }
        ChangeScreen(change) { reading = null }
        return
    }
    val skill = shown
    val wanted = skill?.proposal
    Column(Modifier.fillMaxSize()) {
        DetailBar(skill?.name ?: "Skill", model::back, skill?.let { "Diubah ${it.updatedAt.local(dateAndTime)}" })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(16.dp)) {
            Results(model)
            loading.error?.let { Notice(it, Tone.DANGER) { Button("Coba lagi", R.drawable.ic_refresh, kind = Kind.GHOST, onClick = load) } }
            if (skill == null) {
                if (loading.error == null) Muted("Memuat skill")
                return@Column
            }
            newer?.let {
                Notice(if (it.proposal != null) "AI baru saja mengubah usulannya" else "Skill ini baru saja berubah", Tone.WARNING, text = "Yang tampil di sini isi yang lama.") {
                    Button("Muat yang baru", R.drawable.ic_refresh, kind = Kind.GHOST) { show(it) }
                }
            }
            ErrorNotice(answering)
            if (wanted == null) Details(model, connected, skill, load) { editing = true } else Proposal(skill) { reading = it }
        }
        if (skill != null && wanted != null) Row(
            Modifier.fillMaxWidth().background(palette.surface).border(1.dp, palette.border).navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            Button("Setujui", R.drawable.ic_check, kind = Kind.PRIMARY, busy = answering.busy) {
                answering.run {
                    val files = skill.proposed ?: throw PhoneException("Usulan ini tidak lengkap. Muat ulang halamannya.")
                    connected.api.saveSkill(skill.copy(about = wanted.about, needs = wanted.needs, worker = wanted.worker), files)
                    connected.live.loadSkills()
                    model.back()
                    model.notice = Outcome("Skill ${skill.name} disetujui. Agent yang dimulai setelah ini memakainya.")
                }
            }
            Button("Tolak", R.drawable.ic_close, enabled = !answering.busy) { rejecting = true }
        }
    }

    if (skill == null) return
    if (rejecting) Confirm(
        "Tolak usulan ini?",
        if (skill.active) "Skill tetap seperti sebelumnya, dan usulannya dihapus." else "Skill yang diusulkan ini dihapus.",
        "Tolak",
        R.drawable.ic_close,
        danger = true,
        onClose = { rejecting = false },
    ) {
        connected.api.rejectSkill(id)
        connected.live.loadSkills()
        model.back()
    }
    if (editing) EditSkill(connected, skill, { editing = false }, show)
}

@Composable
private fun Details(model: AppModel, connected: Connected, skill: Skill, load: () -> Unit, onEdit: () -> Unit) {
    Panel {
        Enabled(connected, skill, load)
        Fact("Kegunaan", skill.about)
        Fact("Yang harus ada di server", skill.needs)
        Fact("Untuk worker", workerLabel(skill.worker))
        Fact("Untuk leader", if (skill.leader) "Ya" else "Tidak")
        Button("Ubah", R.drawable.ic_edit, onClick = onEdit)
    }
    Panel {
        Heading("File")
        for (file in skill.content?.all.orEmpty()) FileRow(file, if (file.data != null) "Bukan teks, ${size(file.size)}" else size(file.size), open = file.data == null) {
            model.open(Route.File(SKILL + skill.id, file.path))
        }
        Caption("Perubahan berlaku untuk agent yang dimulai setelahnya.")
    }
}

@Composable
private fun Proposal(skill: Skill, onRead: (FileChange) -> Unit) {
    val wanted = skill.proposal ?: return
    val changes = remember(skill) { changesOf(skill) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Heading(proposer(wanted) + if (skill.active) " mau mengubah skill ini" else " mengusulkan skill baru")
        Caption(origin(skill))
    }
    if (wanted.reason.isNotEmpty()) Fact("Alasan dari AI, belum tentu benar", wanted.reason)
    if (wanted.scripts) Notice(
        "Skill ini berisi script", Tone.WARNING,
        text = "Baca dulu isinya. Setelah disetujui, worker bisa menjalankannya di servermu sebagai user biasa.",
    )
    Panel {
        Heading(if (skill.active) "File yang berubah" else "File")
        for (change in changes) FileRow(change.after ?: change.before!!, kindOf(change), open = true) { onRead(change) }
        if (changes.isEmpty()) Muted("Tidak ada file yang berubah.")
    }
    Panel {
        fun before(old: String, new: String) = old.takeIf { skill.active && old != new }
        Fact("Kegunaan", wanted.about, before(skill.about, wanted.about))
        Fact("Yang harus ada di server", wanted.needs.ifEmpty { "Tidak disebut" }, before(skill.needs, wanted.needs)?.ifEmpty { "Tidak disebut" })
        Fact("Untuk worker", workerLabel(wanted.worker), before(workerLabel(skill.worker), workerLabel(wanted.worker)))
    }
    if (skill.active && !skill.enabled) Caption("Skill ini sedang nonaktif, dan tetap nonaktif setelah disetujui.")
}

private fun kindOf(change: FileChange) = when {
    change.before == null -> "Baru"
    change.after == null -> "Dihapus"
    else -> "Berubah"
}

@Composable
private fun Fact(title: String, text: String, before: String? = null) {
    if (text.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Caption(title)
        Text(revealHidden(text), style = Type.body)
        if (before != null) Caption("Sebelumnya: ${revealHidden(before)}")
    }
}

@Composable
private fun FileRow(file: SkillFile, detail: String, open: Boolean, onOpen: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(open, role = Role.Button, onClick = onOpen).heightIn(min = 48.dp),
    Arrangement.spacedBy(12.dp),
    Alignment.CenterVertically,
) {
    Glyph(if (file.script) R.drawable.ic_code else R.drawable.ic_draft, 20.dp, palette.textSecondary)
    Column(Modifier.weight(1f)) {
        Text(revealHidden(file.path), style = Type.monoData)
        Caption(detail)
    }
    if (file.script) Badge("Script", Tone.WARNING)
    if (open) Glyph(R.drawable.ic_chevron_right, tint = palette.textSecondary)
}

/** The change of one file, line by line. */
@Composable
private fun ChangeScreen(change: FileChange, onBack: () -> Unit) = Column(Modifier.fillMaxSize().background(palette.bg)) {
    DetailBar(revealHidden(change.path), onBack, kindOf(change) + if (change.script) ", script" else "")
    val binary = change.before?.data != null || change.after?.data != null
    if (binary) Muted("File ini bukan teks, jadi isinya tidak bisa ditampilkan. Ukurannya ${size((change.after ?: change.before)?.size ?: 0)}.", Modifier.padding(16.dp))
    else {
        val lines = remember(change) { diffLines(change.before?.text.orEmpty(), change.after?.text.orEmpty()) }
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) { items(lines) { ChangedLine(it) } }
    }
}

@Composable
private fun ChangedLine(line: DiffLine) {
    val (mark, color) = when (line.kind) {
        DiffLine.Kind.ADDED -> "+" to palette.success
        DiffLine.Kind.REMOVED -> "-" to palette.danger
        DiffLine.Kind.SAME -> "" to palette.text
        DiffLine.Kind.SKIPPED -> "" to palette.textSecondary
    }
    val changed = mark.isNotEmpty()
    Row(
        Modifier.fillMaxWidth().then(if (changed) Modifier.background(palette.subtle(color)) else Modifier).padding(horizontal = 16.dp, vertical = 1.dp),
        Arrangement.spacedBy(8.dp),
    ) {
        if (line.kind == DiffLine.Kind.SKIPPED) Caption("${line.text} baris yang sama", Modifier.padding(vertical = 8.dp))
        else {
            Text(mark.ifEmpty { " " }, style = Type.monoCode, color = color)
            // Tabs are common in code and hide nothing.
            Text(revealHidden(line.text.replace("\t", "    ")), style = Type.monoCode, color = color)
        }
    }
}

/** Everything about a skill except its files, which are edited one by one. */
@Composable
private fun EditSkill(connected: Connected, skill: Skill, onClose: () -> Unit, onSaved: (Skill) -> Unit) = Sheet("Ubah ${skill.name}", onClose) {
    var about by remember { mutableStateOf(skill.about) }
    var needs by remember { mutableStateOf(skill.needs) }
    var worker by remember { mutableStateOf(skill.worker) }
    var leader by remember { mutableStateOf(skill.leader) }
    val action = rememberAction()
    Field("Kegunaan", about, { about = it.take(1024) }, hint = "Satu kalimat: untuk pekerjaan apa. AI memilih skill dari kalimat ini, dan hanya melihat 300 karakter pertamanya.", long = true)
    Field("Yang harus ada di server", needs, { needs = it.take(500) }, hint = "Opsional, misalnya Python 3 atau khusus Linux. Jentera tidak memasangnya.")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Untuk worker", style = Type.label)
        for ((value, text) in skillWorkers) Choice(R.drawable.ic_smart_toy, text.first, text.second, worker == value) { worker = value }
    }
    Column {
        Toggle("Leader juga memakainya", leader) { leader = it }
        Caption("Biasanya tidak perlu. Leader tidak menulis kode, dan setiap skill menambah isi konteksnya.")
    }
    ErrorNotice(action)
    ButtonRow {
        Button("Simpan", R.drawable.ic_save, kind = Kind.PRIMARY, enabled = about.isNotBlank(), busy = action.busy) {
            action.run {
                // The files go along with the rest, so they have to be the newest, and a proposal would be lost.
                val fresh = connected.api.skill(skill.id)
                val files = fresh.content
                if (fresh.proposal != null || files == null) throw PhoneException("AI baru saja mengusulkan perubahan skill ini. Jawab dulu usulannya.")
                val saved = connected.api.saveSkill(fresh.copy(about = about.trim(), needs = needs.trim(), worker = worker, leader = leader), files)
                connected.live.loadSkills()
                onSaved(saved)
                onClose()
            }
        }
        Button("Batal", R.drawable.ic_close, kind = Kind.GHOST, onClick = onClose)
    }
}
