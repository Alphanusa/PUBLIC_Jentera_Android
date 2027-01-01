package io.github.alphanusa.jentera

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.alphanusa.jentera.core.AccessRequest
import io.github.alphanusa.jentera.core.ApiException
import io.github.alphanusa.jentera.core.Approval
import io.github.alphanusa.jentera.core.ApprovalRule
import io.github.alphanusa.jentera.core.LiveState
import io.github.alphanusa.jentera.core.Ref
import io.github.alphanusa.jentera.core.callArguments
import io.github.alphanusa.jentera.core.countdown
import io.github.alphanusa.jentera.core.revealHidden
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.time.Instant
import kotlin.time.toJavaInstant

val indonesian: Locale = Locale.forLanguageTag("id-ID")

val dateAndTime = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(indonesian)

fun Instant.local(format: DateTimeFormatter): String = format.withZone(ZoneId.systemDefault()).format(toJavaInstant())

@Composable
fun ApprovalsScreen(model: AppModel, connected: Connected, state: LiveState) = Page(model, connected, state) {
    val now = rememberNow(connected)
    val me = connected.workspace.me
    val waiting = state.approvals.values.count { isPending(it, now) } + state.accessRequests.size + state.proposals.size
    PageHead("Permintaan izin", if (waiting > 0) "$waiting menunggu jawaban, dari semua server" else "Tidak ada yang menunggu")
    if (!connected.can("session:read")) {
        Notice("Akunmu tidak punya izin melihat permintaan", Tone.WARNING, text = "Izin yang dibutuhkan: session:read.")
        return@Page
    }
    for (request in state.accessRequests) AccessPanel(connected, request)
    for (skill in state.proposals) ProposalPanel(model, skill)
    // Answered requests stay in their place. Removing them would move the next one under a finger
    // that is already on its way.
    for (approval in state.approvals.values) {
        val open = isPending(approval, now)
        Panel(border = if (open) palette.warning else palette.border, onClick = { model.open(Route.ApprovalDetail(approval.id)) }) {
            Text("${approval.server.name} minta izin sudo", style = Type.bodyMedium)
            Command(approval.command)
            Caption(approval.reason.ifEmpty { "AI tidak memberi alasan." })
            if (open) {
                Meta("Kedaluwarsa dalam", countdown(approval.expiresAt - now))
                Button(if (connected.can("sudo:approve")) "Periksa dan jawab" else "Lihat", R.drawable.ic_visibility) {
                    model.open(Route.ApprovalDetail(approval.id))
                }
            } else {
                Status(outcome(approval, me))
            }
        }
    }

    var answered by remember { mutableStateOf(emptyList<Approval>()) }
    val loading = rememberAction()
    LaunchedEffect(Unit) { loading.run { answered = connected.api.recentApprovals().filter { it.status != "pending" } } }
    ErrorNotice(loading)
    val earlier = answered.filter { it.id !in state.approvals }
    if (earlier.isNotEmpty()) Heading("Sudah dijawab")
    for (approval in earlier) Panel(onClick = { model.open(Route.ApprovalDetail(approval.id)) }) {
        Text(approval.command, style = Type.monoCode, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Status(outcome(approval, me))
        Caption("${approval.server.name}, ${approval.createdAt.local(dateAndTime)}")
    }
    if (state.loaded && state.approvals.isEmpty() && state.accessRequests.isEmpty() && state.proposals.isEmpty() && earlier.isEmpty()) {
        Empty(R.drawable.ic_check_circle, "Belum ada permintaan", "Permintaan sudo, dan permintaan akses dari AI, muncul di sini.")
    }
    Rules(connected)
}

/** What an AI in a chat wants to reach, and what changes when it may. */
@Composable
fun AccessPanel(connected: Connected, request: AccessRequest) = Panel(border = palette.warning) {
    val (title, effect) = describe(request)
    val denying = rememberAction(request.id)
    var allowing by remember(request.id) { mutableStateOf(false) }
    var forChat by remember(request.id) { mutableStateOf(false) }
    val pause = request.kind == "mcp_pause"
    val yes = if (pause) "Lanjutkan" else "Izinkan"
    val answer: suspend (Boolean) -> Unit = { allow ->
        try {
            connected.api.answerAccess(request.id, allow, forChat)
        } catch (e: ApiException) {
            // Someone else was faster, or the app is gone. Either way nothing waits here any more.
            if (e.code != "already_decided" && e.status != 404) throw e
        }
        connected.live.answered(request)
    }
    Text(title, style = Type.bodyMedium)
    val agent = request.session?.takeIf { request.mcp != null }?.let { "agent ${it.name}" }
    Caption(listOfNotNull(request.connection.name, request.chat?.let { "chat ${it.name}" }, agent, request.createdAt.local(dateAndTime)).joinToString())
    request.purpose?.let {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Caption("Tujuan menurut AI")
            Text(listOfNotNull(it, request.step?.let { step -> "langkah $step" }).joinToString(), style = Type.body)
        }
    }
    if (pause) Text(request.reason, style = Type.body)
    else if (request.kind == "repo") Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Caption("Yang meminta")
        Text(request.reason, style = Type.body)
    }
    else if (request.kind != "mcp_call" || request.reason.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Caption("Alasan dari AI, belum tentu benar")
        Text(request.reason.ifEmpty { "AI tidak memberi alasan." }, style = Type.body)
    }
    for ((name, value) in request.arguments?.let(::callArguments).orEmpty()) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Caption(name)
        Command(value)
    }
    ErrorNotice(denying)
    ButtonRow {
        Button(yes, R.drawable.ic_check, enabled = !denying.busy) { forChat = false; allowing = true }
        if (request.kind == "mcp_call" && request.chat != null) Button("Izinkan selama chat ini", R.drawable.ic_check, enabled = !denying.busy) { forChat = true; allowing = true }
        Button(if (pause) "Hentikan" else "Tolak", R.drawable.ic_close, busy = denying.busy) { denying.run { answer(false) } }
    }
    val question = if (pause) "Lanjutkan AI ini?" else "$title?".replaceFirst("Minta ", "Izinkan ").replaceFirst("Mau memakai", "Izinkan")
    val result = when {
        pause -> "AI meneruskan pekerjaannya dari tempat yang sama."
        forChat -> "Chat ${request.chat?.name} dan semua agent-nya boleh memakai tool ini dengan isi apa pun, tanpa bertanya lagi. Untuk mengakhirinya, ubah aturan tool ini lewat Jentera di komputer."
        else -> effect
    }
    if (allowing) Confirm(question, result, yes, R.drawable.ic_check, onClose = { allowing = false }) { answer(true) }
}

private fun describe(request: AccessRequest): Pair<String, String> {
    fun name(ref: Ref?) = ref?.name ?: "yang sudah dihapus"
    return when (request.kind) {
        "server" -> "Minta membuka server ${name(request.server)}" to "Server ini ditambahkan ke izin aplikasinya, untuk semua chat di sana."
        "folder" -> "Minta membuka folder ${revealHidden(request.folder.orEmpty())}" to
            "Folder ini ditambahkan ke izin aplikasinya, di semua server yang boleh dibukanya."
        "session" -> "Minta membuka sesi ${name(request.session)}" to "Hanya sesi itu yang dibuka untuk chat ini."
        "task_list" -> "Minta membuka daftar tugas ${name(request.taskList)}" to "Hanya daftar tugas itu yang dibuka untuk chat ini."
        "handover" -> "Minta mengendalikan sesi ${name(request.session)}" to "Kendali pindah ke AI, dan ketikan kamu berhenti masuk ke terminal itu."
        "account" -> "Minta memakai profil AI ${name(request.account)} di ${name(request.server)}" to
            (request.task?.let { "Hanya untuk tugas ${it.name}." } ?: "Hanya untuk satu sesi di ${revealHidden(request.folder ?: "folder kerjanya")}, dalam 24 jam.")
        "mcp" -> "Minta memakai MCP ${name(request.mcp)}" to "MCP ini ditambahkan ke izin aplikasinya, untuk semua chat di sana. Aturan setiap tool tetap berlaku."
        "repo" -> "Minta membuka repo ${revealHidden(request.repo.orEmpty())}" to
            "Git di sana sedang menunggu jawabanmu. Repo ini ditambahkan ke izin aplikasinya, untuk semua chat di sana."
        "mcp_call" -> "Mau memakai ${revealHidden(request.tool.orEmpty())} di ${name(request.mcp)}" to "Yang dijalankan persis isi yang ditampilkan, satu kali."
        "mcp_pause" -> "${request.session?.let { "Agent ${it.name}" } ?: "AI di chat ini"} dijeda di ${name(request.mcp)}" to ""
        else -> "Minta akses ${request.kind}" to "Aplikasi ini belum mengenal permintaan seperti ini. Periksa lewat Jentera di komputer."
    }
}

/** The commands that run without asking. */
@Composable
private fun Rules(connected: Connected) {
    var rules by remember { mutableStateOf<List<ApprovalRule>?>(null) }
    var revoking by remember { mutableStateOf<ApprovalRule?>(null) }
    val loading = rememberAction()
    val load = { loading.run { rules = connected.api.rules() } }
    LaunchedEffect(Unit) { load() }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Heading("Selalu diizinkan")
        Muted("Command ini jalan tanpa bertanya, kecuali asal sesinya tidak bisa dipastikan.")
    }
    loading.error?.let {
        Notice(it, Tone.DANGER) { Button("Coba lagi", R.drawable.ic_refresh, kind = Kind.GHOST, onClick = load) }
    }
    for (rule in rules.orEmpty()) Panel {
        Command(rule.command)
        Caption("Oleh ${rule.createdBy.name}, ${rule.createdAt.local(dateAndTime)}, di ${rule.server.name}")
        if (connected.can("sudo:approve")) Button("Cabut", R.drawable.ic_close) { revoking = rule }
    }
    if (rules?.isEmpty() == true) Panel { Muted("Belum ada command yang selalu diizinkan.") }

    revoking?.let { rule ->
        Confirm(
            "Cabut izin permanen?",
            "Setelah dicabut, command ini bertanya lagi setiap kali dijalankan di ${rule.server.name}.\n\n${rule.command}",
            "Cabut",
            R.drawable.ic_close,
            onClose = { revoking = null },
        ) {
            connected.api.revokeRule(rule.id)
            rules = rules?.filter { it.id != rule.id }
        }
    }
}

/** One request in full. Nothing about it is shortened: it runs as root. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ApprovalScreen(model: AppModel, connected: Connected, state: LiveState, id: String) {
    val approval = state.approvals[id]
    val loading = rememberAction(id)
    val load = { loading.run { connected.live.put(connected.api.approval(id)) } }
    // A notification may open a request that was answered or has expired, which the list leaves out.
    LaunchedEffect(id, approval == null, state.loaded) { if (approval == null && state.loaded) load() }

    val action = rememberAction(id)
    var allow by remember(id) { mutableStateOf(false) }
    var always by remember(id) { mutableStateOf(false) }
    val now = rememberNow(connected)
    val open = approval != null && isPending(approval, now)
    var verify by remember(id) { mutableStateOf<String?>(null) }
    val answer = { allowed: Boolean ->
        allow = allowed
        action.run { verify = model.answer(connected, approval!!, allowed, allowed && always) }
    }

    Column(Modifier.fillMaxSize()) {
        DetailBar(approval?.let { "${it.server.name} minta izin sudo" } ?: "Permintaan izin", model::back, icon = R.drawable.ic_close)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(16.dp)) {
            Results(model)
            ErrorNotice(action)
            if (approval == null) {
                loading.error?.let {
                    Notice(it, Tone.DANGER) { Button("Coba lagi", R.drawable.ic_refresh, kind = Kind.GHOST, onClick = load) }
                } ?: Muted("Memuat permintaan")
                return@Column
            }
            Command(approval.command, if (open) palette.warning else palette.border)
            Caption("Program yang dijalankan: ${approval.exe}")
            if (open) Warnings(approval)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Caption("Alasan dari AI, belum tentu benar")
                Text(approval.reason.ifEmpty { "AI tidak memberi alasan." }, style = Type.bodyMedium)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Meta("Server", approval.server.name)
                approval.session?.let { Meta(sessionLabel(approval), it.name) }
                Meta("Diminta user", approval.username)
            }
            if (open) Status(Look("Kedaluwarsa dalam ${countdown(approval.expiresAt - now)}", Tone.WARNING, R.drawable.ic_schedule))
            approval.session?.let { session ->
                Button("Lihat terminalnya", R.drawable.ic_terminal, kind = Kind.GHOST) { model.open(Route.SessionDetail(session.id)) }
            }
            when {
                !open -> Status(outcome(approval, connected.workspace.me))
                !connected.can("sudo:approve") -> Caption("Akunmu tidak punya izin menjawab permintaan ini.")
                approval.canAlwaysAllow -> {
                    Choice(R.drawable.ic_looks_one, "Sekali ini saja", "Permintaan berikutnya tetap bertanya ke kamu", !always, !action.busy) { always = false }
                    Choice(
                        R.drawable.ic_all_inclusive,
                        "Selalu izinkan command persis ini",
                        "Hanya di ${approval.server.name}. Tetap bertanya kalau asal sesinya tidak bisa dipastikan. Bisa dicabut di halaman Permintaan izin.",
                        always,
                        !action.busy,
                    ) { always = true }
                }
                else -> Caption("Hanya bisa diizinkan sekali. Pilihan selalu izinkan tidak tersedia untuk command seperti ini.")
            }
        }
        if (open && connected.can("sudo:approve")) ButtonRow(
            Modifier.fillMaxWidth().background(palette.surface).border(1.dp, palette.border).navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            val suspicious = suspicious(approval)
            val yes = @Composable {
                Button(
                    if (always) "Selalu izinkan" else "Izinkan sekali", R.drawable.ic_check,
                    kind = if (suspicious) Kind.SECONDARY else Kind.PRIMARY, enabled = !action.busy || allow, busy = action.busy && allow,
                ) { answer(true) }
            }
            // The easy answer to a request with a warning is no.
            if (!suspicious) yes()
            Button(
                "Tolak", R.drawable.ic_close,
                kind = if (suspicious) Kind.PRIMARY else Kind.SECONDARY, enabled = !action.busy || !allow, busy = action.busy && !allow,
            ) { answer(false) }
            if (suspicious) yes()
        }
    }

    verify?.let { address ->
        Sheet("Pastikan ini kamu", { verify = null }) {
            Muted("Izin sudo butuh verifikasi ulang. Browser terbuka sebentar, lalu izinnya langsung dikirim.")
            approval?.let { Command(it.command) }
            ButtonRow {
                Button("Verifikasi", R.drawable.ic_fingerprint, kind = Kind.PRIMARY) { model.browser.value = address; verify = null }
                Button("Batal", R.drawable.ic_close, kind = Kind.GHOST) { verify = null }
            }
        }
    }
}

private fun mismatched(approval: Approval) = approval.session != null && approval.sessionCheck == "mismatch"

private fun suspicious(approval: Approval) = mismatched(approval) || approval.hasHiddenCharacters || approval.writableArgs.isNotEmpty() || approval.terminal

@Composable
private fun Warnings(approval: Approval) {
    if (mismatched(approval)) Notice(
        "Asal sesinya tidak cocok",
        Tone.WARNING,
        text = "Permintaan ini mengaku dari ${approval.session?.name}, tetapi login SSH-nya berbeda. Cek terminalnya sebelum mengizinkan.",
    )
    if (approval.hasHiddenCharacters) Notice(
        "Command ini berisi karakter tersembunyi",
        Tone.DANGER,
        text = "Karakternya ditulis sebagai kode di command. Tolak kalau kamu tidak tahu alasannya.",
    )
    if (approval.terminal) Notice(
        "Yang diketik di terminalnya ikut berjalan sebagai root",
        Tone.WARNING,
        text = "Kamu mengizinkan command ini beserta semua ketikan sampai programnya selesai, termasuk ketikan AI. " +
            "Kalau programnya bisa membuka shell, itu sama dengan akses root penuh.",
    )
    if (approval.writableArgs.isNotEmpty()) Notice(
        "AI bisa mengubah isi ${approval.writableArgs.joinToString()}",
        Tone.WARNING,
        text = "Cek isi filenya dulu. Command ini akan berjalan sebagai root.",
    )
}
