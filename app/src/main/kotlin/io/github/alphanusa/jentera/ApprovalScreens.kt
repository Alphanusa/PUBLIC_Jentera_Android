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
import androidx.compose.ui.unit.dp
import io.github.alphanusa.jentera.core.Approval
import io.github.alphanusa.jentera.core.ApprovalRule
import io.github.alphanusa.jentera.core.LiveState
import io.github.alphanusa.jentera.core.countdown
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.time.Instant
import kotlin.time.toJavaInstant

val indonesian: Locale = Locale.forLanguageTag("id-ID")

private val dateAndTime = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(indonesian)

fun Instant.local(format: DateTimeFormatter): String = format.withZone(ZoneId.systemDefault()).format(toJavaInstant())

/** The first look at a request, on the dashboard and in the list. */
@Composable
fun ApprovalCard(model: AppModel, approval: Approval, open: Boolean, content: @Composable () -> Unit = {}) = Panel(
    border = if (open) palette.warning else palette.border,
    onClick = { model.open(Route.ApprovalDetail(approval.id)) },
) {
    Text("${approval.server.name} minta izin sudo", style = Type.bodyMedium)
    Command(approval.command)
    Caption(approval.reason.ifEmpty { "AI tidak memberi alasan." })
    content()
}

@Composable
fun ApprovalsScreen(model: AppModel, connected: Connected, state: LiveState) = Page(model, connected, state) {
    val now = rememberNow(connected)
    val waiting = state.approvals.values.count { isPending(it, now) }
    PageHead("Permintaan izin", if (waiting > 0) "$waiting menunggu jawaban, dari semua server" else "Tidak ada yang menunggu")
    if (!connected.can("session:read")) {
        Notice("Akunmu tidak punya izin melihat permintaan", Tone.WARNING, text = "Izin yang dibutuhkan: session:read.")
        return@Page
    }
    // Answered requests stay in their place. Removing them would move the next one under a finger
    // that is already on its way.
    for (approval in state.approvals.values) {
        val open = isPending(approval, now)
        ApprovalCard(model, approval, open) {
            if (open) {
                Meta("Kedaluwarsa dalam", countdown(approval.expiresAt - now))
                Button(if (connected.can("sudo:approve")) "Periksa dan jawab" else "Lihat", R.drawable.ic_visibility) {
                    model.open(Route.ApprovalDetail(approval.id))
                }
            } else {
                Status(outcome(approval))
            }
        }
    }
    if (state.loaded && state.approvals.isEmpty()) Panel { Muted("Permintaan sudo dari server akan muncul di sini.") }
    Rules(connected)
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
    val answer = { allowed: Boolean ->
        allow = allowed
        action.run { model.answer(connected, approval!!, allowed, allowed && always) }
    }

    Column(Modifier.fillMaxSize()) {
        DetailBar(approval?.let { "${it.server.name} minta izin sudo" } ?: "Permintaan izin", model::back, R.drawable.ic_close)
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
                if (open) Meta("Kedaluwarsa dalam", countdown(approval.expiresAt - now))
            }
            approval.session?.let { session ->
                Button("Lihat terminalnya", R.drawable.ic_terminal, kind = Kind.GHOST) { model.open(Route.SessionDetail(session.id)) }
            }
            when {
                !open -> Status(outcome(approval))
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
            Button(
                if (always) "Selalu izinkan" else "Izinkan sekali",
                R.drawable.ic_check,
                kind = Kind.PRIMARY,
                enabled = !action.busy || allow,
                busy = action.busy && allow,
            ) { answer(true) }
            Button("Tolak", R.drawable.ic_close, enabled = !action.busy || !allow, busy = action.busy && !allow) { answer(false) }
        }
    }
}

@Composable
private fun Warnings(approval: Approval) {
    val session = approval.session
    if (session != null && approval.sessionCheck == "mismatch") Notice(
        "Asal sesinya tidak cocok",
        Tone.WARNING,
        text = "Permintaan ini mengaku dari ${session.name}, tetapi login SSH-nya berbeda. Cek terminalnya sebelum mengizinkan.",
    )
    if (approval.hasHiddenCharacters) Notice(
        "Command ini berisi karakter tersembunyi",
        Tone.DANGER,
        text = "Karakternya ditulis sebagai kode di command. Tolak kalau kamu tidak tahu alasannya.",
    )
    if (approval.writableArgs.isNotEmpty()) Notice(
        "AI bisa mengubah isi ${approval.writableArgs.joinToString()}",
        Tone.WARNING,
        text = "Cek isi filenya dulu. Command ini akan berjalan sebagai root.",
    )
}
