package io.github.alphanusa.jentera

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.alphanusa.jentera.core.AiAccount
import io.github.alphanusa.jentera.core.AiAccountServer
import io.github.alphanusa.jentera.core.AiLogin
import io.github.alphanusa.jentera.core.Limit
import io.github.alphanusa.jentera.core.LiveState
import io.github.alphanusa.jentera.core.age
import io.github.alphanusa.jentera.core.isOld
import io.github.alphanusa.jentera.core.limitsAt
import io.github.alphanusa.jentera.core.messageOf
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@Composable
fun AiAccountsScreen(model: AppModel, connected: Connected, state: LiveState) = Page(model, connected, state) {
    PageHead("Akun AI", "Login dilakukan sekali per server, dan disimpan di server itu")
    if (!connected.can("session:read")) {
        Notice("Akunmu tidak punya izin melihat akun AI", Tone.WARNING, text = "Izin yang dibutuhkan: session:read.")
        return@Page
    }
    val checking = rememberAction()
    val check = { wanted: (AiAccount) -> Boolean ->
        checking.run {
            coroutineScope {
                for (account in state.aiAccounts.values.filter(wanted)) launch { connected.live.put(connected.api.checkAiAccount(account.id)) }
            }
        }
    }
    LaunchedEffect(state.loaded) { if (state.loaded) check { it.isOld(connected.api.now()) } }
    if (!state.loaded) return@Page Muted("Memuat akun AI")
    if (state.aiAccounts.isEmpty()) Empty(
        R.drawable.ic_badge,
        "Belum ada akun AI",
        "Tambahkan akun Codex atau Claude Code lewat Jentera di komputer. Loginnya bisa dari sini.",
    ) else Button("Cek status", R.drawable.ic_refresh, busy = checking.busy) { check { true } }
    ErrorNotice(checking)
    val now = rememberNow(connected)
    for (account in state.aiAccounts.values.sortedBy(::name)) AccountPanel(model, connected, account, now)
}

@Composable
private fun AccountPanel(model: AppModel, connected: Connected, account: AiAccount, now: Instant) = Panel {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(name(account), style = Type.bodyMedium)
        if (account.email.isNotEmpty()) Caption(account.email)
        Caption("${account.active.size} dari ${account.maxSessions} sesi terpakai")
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val limits = account.limitsAt(now)
        for (limit in limits) LimitMeter(limit)
        Caption(
            when {
                limits.isNotEmpty() -> "Limit dicek ${age(now - account.limits!!.measuredAt)} lalu"
                account.kind == "api_key" -> "Tidak ada limit langganan"
                else -> "Limit belum diketahui"
            },
        )
    }
    for (target in account.servers) Row(
        Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            Text(target.server.name, style = Type.monoData)
            Status(condition(connected, target))
        }
        if (account.mayLogin && condition(connected, target).tone == Tone.WARNING) Button(
            if (target.status == "logged_out") "Login" else "Login lagi", R.drawable.ic_login,
        ) { model.open(Route.AiLogin(account.id, target.server.id)) }
    }
    if (account.servers.isEmpty()) Caption("Belum dipasang di server.")
}

@Composable
private fun LimitMeter(limit: Limit) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    val tone = if (limit.high) palette.warning else palette.brand
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Limit ${limit.label}", Modifier.weight(1f), style = Type.body)
        Text(
            limit.used?.let { "$it% terpakai" } ?: "Sudah direset",
            style = Type.bodyMedium,
            color = if (limit.high) palette.warning else palette.text,
        )
    }
    limit.used?.let { used ->
        Box(Modifier.fillMaxWidth().height(6.dp).background(palette.border)) {
            Box(Modifier.fillMaxWidth(used.coerceIn(0, 100) / 100f).fillMaxHeight().background(tone))
        }
    }
    limit.resetsAt?.let { Caption("Direset ${it.local(dateAndTime)}") }
}

/** An API key is installed, and a login that came with the machine is left alone. */
private val AiAccount.mayLogin get() = canManage == true && kind in setOf("subscription", "team")

private fun condition(connected: Connected, target: AiAccountServer): Look {
    val left = target.expiresAt?.let { it - connected.api.now() }
    return if (target.status == "logged_in" && left != null && left < 7.days) {
        Look("Habis ${maxOf(0, left.inWholeDays)} hari lagi", Tone.WARNING, R.drawable.ic_schedule)
    } else look(target)
}

/** The official program on the server gives a link, and the user signs in with it. Nothing starts before a press. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiLoginScreen(model: AppModel, connected: Connected, state: LiveState, accountId: String, serverId: String) =
    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        val account = state.aiAccounts[accountId]
        val target = account?.servers?.find { it.server.id == serverId }
        DetailBar("Login akun AI", model::back, target?.server?.name)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(16.dp)) {
            when {
                !state.loaded -> Muted("Memuat akun AI")
                account == null || target == null ->
                    Notice("Akun atau server ini tidak ditemukan", Tone.WARNING, text = "Mungkin sudah dihapus. Cek di halaman Akun AI.")
                account.canManage != true ->
                    Notice("Akun ini bukan milikmu", Tone.WARNING, text = "Minta ${account.owner?.name ?: "pengelola Jentera"} yang login.")
                !account.mayLogin ->
                    Notice("Akun ini tidak login lewat browser", Tone.WARNING, text = "Atur API key-nya lewat Jentera di komputer.")
                else -> LoginSteps(model, connected, account, target)
            }
        }
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LoginSteps(model: AppModel, connected: Connected, account: AiAccount, target: AiAccountServer) {
    val server = target.server.name
    val program = provider(account.provider)
    var login by remember { mutableStateOf<AiLogin?>(null) }
    var lost by remember { mutableStateOf<String?>(null) }
    val starting = rememberAction()
    val start = {
        starting.run { login = connected.api.startAiLogin(account.id, target.server.id, restart = login != null || target.status == "other_account") }
    }
    // The backend sends no event for a login, because its link is only for this user.
    LaunchedEffect(login?.id, login?.over) {
        val id = login?.takeIf { !it.over }?.id ?: return@LaunchedEffect
        while (true) {
            delay(2.seconds)
            lost = try {
                login = connected.api.aiLogin(id)
                null
            } catch (e: IOException) {
                messageOf(e)
            }
        }
    }

    Text(name(account), style = Type.headingL)
    val now = login
    // The address comes from a program on the server, so only a web page may be opened.
    val link = now?.url?.takeIf { it.startsWith("https://") }
    when {
        now?.status == "succeeded" -> {
            Notice("Sudah login di $server", Tone.SUCCESS, text = "Tugas yang tadi menunggu login lanjut sendiri.")
            Button("Selesai", R.drawable.ic_check, kind = Kind.PRIMARY, onClick = model::back)
            return
        }
        now == null -> {
            Muted("Login ini berlaku untuk $server. Hasilnya disimpan $program di server itu, bukan di Jentera.")
            if (target.status == "other_account") Notice(
                "Akun yang login tidak cocok", Tone.WARNING,
                text = "Di $server yang login ${target.email ?: "akun lain"}, sedangkan akun ini ${account.email.ifEmpty { "belum punya email" }}.",
            )
        }
        now.failed -> Notice(now.error ?: "Login belum berhasil.", Tone.WARNING, text = "Minta link baru, lalu coba lagi.")
        now.status == "checking" -> Status(Look("Memeriksa hasil login di $server", Tone.INFO, R.drawable.ic_hourglass_top))
        link != null -> {
            Muted(
                if (now.needsCode) "Buka link ini dan masuk ke akun Claude kamu. Browser lalu menampilkan kode, tempelkan di bawah. Link dikeluarkan $program di $server."
                else "Buka link ini, masuk ke akunmu, lalu ketik kodenya. Link dan kode dikeluarkan $program di $server.",
            )
            now.userCode?.let { code ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Caption("Kode untuk diketik di browser")
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(code, style = Type.monoMetric)
                        Copy(code, "Salin kode")
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button("Buka link login", R.drawable.ic_open_in_new, kind = Kind.PRIMARY) { model.browser.value = link }
                Copy(link, "Salin link")
            }
            if (now.needsCode) CodeField { code -> login = connected.api.sendAiCode(now.id, code) }
            Status(Look("Menunggu kamu login di browser", Tone.WARNING, R.drawable.ic_hourglass_top))
            if (now.userCode != null) Caption("Kode ditolak? Aktifkan login lewat device code di pengaturan keamanan ChatGPT, lalu minta link baru.")
        }
        else -> Muted("Meminta link login dari $program di $server")
    }
    ErrorNotice(starting)
    lost?.let { Notice(it, Tone.DANGER) }
    Button(
        if (now == null) "Minta link login" else "Minta link baru",
        if (now == null) R.drawable.ic_login else R.drawable.ic_refresh,
        kind = if (now == null) Kind.PRIMARY else Kind.GHOST,
        busy = starting.busy,
        onClick = start,
    )
}

@Composable
private fun CodeField(send: suspend (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    val sending = rememberAction()
    val go = { if (code.isNotBlank()) sending.run { send(code.trim()); code = "" } }
    Field(
        "Kode dari browser", code, { code = it.take(2000) }, hint = "Diteruskan ke Claude Code di server, tidak disimpan Jentera",
        // Keyboards do not learn from or suggest for this type.
        keyboard = KeyboardOptions(keyboardType = KeyboardType.Password), onDone = go,
    )
    ErrorNotice(sending)
    Button("Kirim kode", R.drawable.ic_check, enabled = code.isNotBlank(), busy = sending.busy, onClick = go)
}

@Composable
private fun Copy(text: String, label: String) {
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    var copied by remember(text) { mutableStateOf(false) }
    Button(if (copied) "Tersalin" else label, if (copied) R.drawable.ic_check else R.drawable.ic_content_copy) {
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        copied = true
    }
}
