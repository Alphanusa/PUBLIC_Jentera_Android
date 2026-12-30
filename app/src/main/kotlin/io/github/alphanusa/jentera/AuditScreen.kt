package io.github.alphanusa.jentera

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import io.github.alphanusa.jentera.core.AuditEvent
import io.github.alphanusa.jentera.core.LiveState
import io.github.alphanusa.jentera.core.revealHidden
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuditScreen(model: AppModel, connected: Connected, state: LiveState) = Page(model, connected, state) {
    PageHead("Audit", "Siapa melakukan apa, di mana, dan hasilnya")
    if (!connected.can("session:read")) {
        Notice("Akunmu tidak punya izin melihat audit", Tone.WARNING, text = "Izin yang dibutuhkan: session:read.")
        return@Page
    }
    var outcome by remember { mutableStateOf<String?>(null) }
    var events by remember(outcome) { mutableStateOf<List<AuditEvent>?>(null) }
    var page by remember(outcome) { mutableIntStateOf(0) }
    var pages by remember(outcome) { mutableIntStateOf(1) }
    // One per filter, so a slower answer to an older filter does not end up under this one.
    val loading = rememberAction(outcome)
    val more = {
        loading.run {
            val answer = connected.api.audit(page + 1, outcome)
            page++
            pages = answer.meta?.totalPage ?: 1
            // A new event moves the pages along, so the next one can repeat the last of this one.
            events = (events.orEmpty() + answer.data).distinctBy { it.id }
        }
    }
    LaunchedEffect(outcome) { more() }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (value in listOf(null, "success", "denied", "failed")) Button(
            value?.let { auditOutcome(it).label } ?: "Semua hasil",
            value?.let { auditOutcome(it).icon } ?: R.drawable.ic_history,
            kind = if (value == outcome) Kind.PRIMARY else Kind.SECONDARY,
        ) { outcome = value }
    }
    ErrorNotice(loading)
    val shown = events
    if (shown?.isNotEmpty() == true) Panel { for (event in shown) AuditRow(event) }
    else if (shown != null) Panel { Muted("Tidak ada catatan untuk pilihan ini.") }
    else if (loading.error == null) Muted("Memuat audit")
    if (page < pages || loading.error != null) Button("Muat lagi", R.drawable.ic_keyboard_arrow_down, busy = loading.busy, onClick = more)
}

private val timeToday = DateTimeFormatter.ofPattern("HH:mm:ss")
private val timeBefore = DateTimeFormatter.ofPattern("d MMM HH:mm:ss", indonesian)
private val day = DateTimeFormatter.ISO_LOCAL_DATE

@Composable
fun AuditRow(event: AuditEvent) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(auditActions[event.action] ?: event.action, style = Type.bodyMedium)
    detail(event).takeIf { it.isNotEmpty() }?.let { Caption(it) }
    val format = if (event.createdAt.local(day) == LocalDate.now().toString()) timeToday else timeBefore
    Caption(listOfNotNull(event.createdAt.local(format), event.actor?.name ?: "Jentera", event.session?.name, event.server?.name).joinToString())
    Status(auditOutcome(event.outcome))
}

/** The most useful part of the details: what was run, or why. */
private fun detail(event: AuditEvent): String {
    val texts = listOf("command", "reason", "note").mapNotNull { (event.details[it] as? JsonPrimitive)?.contentOrNull }
    val fields = (event.details["fields"] as? JsonArray)?.joinToString { (it as? JsonPrimitive)?.contentOrNull.orEmpty() }
    return (texts + listOfNotNull(fields?.let { "Diubah: $it" })).filter { it.isNotEmpty() }.joinToString(" · ", transform = ::revealHidden)
}
