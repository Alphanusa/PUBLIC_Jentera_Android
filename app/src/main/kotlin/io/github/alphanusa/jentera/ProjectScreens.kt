package io.github.alphanusa.jentera

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.alphanusa.jentera.core.AiApp
import io.github.alphanusa.jentera.core.LiveState
import io.github.alphanusa.jentera.core.Project
import io.github.alphanusa.jentera.core.age

private fun title(project: Project) = project.name.ifEmpty { "Tanpa project" }

private fun name(app: AiApp) = if (app.host.isEmpty()) app.name else "${app.name} (${app.host})"

@Composable
fun ProjectsScreen(model: AppModel, connected: Connected, state: LiveState) = Page(model, connected, state) {
    PageHead("Project", "Nama project dari aplikasi chat, dikirim AI saat tersambung")
    if (!connected.can("session:read")) {
        Notice("Akunmu tidak punya izin melihat project", Tone.WARNING, text = "Izin yang dibutuhkan: session:read.")
        return@Page
    }
    if (!state.loaded) return@Page Muted("Memuat project")
    if (state.projects.isEmpty()) Empty(
        R.drawable.ic_folder_open,
        "Belum ada project",
        "Project muncul sendiri saat AI di chat mulai bekerja lewat Jentera.",
    )
    for (project in state.projects) Panel(onClick = { model.open(Route.ProjectDetail(project.id)) }) {
        Text(title(project), style = Type.bodyMedium)
        Caption(listOfNotNull(project.app?.let(::name), "${project.chats.size} chat", "${project.activeSessions} sesi berjalan").joinToString())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProjectScreen(model: AppModel, connected: Connected, state: LiveState, id: String?) = Page(model, connected, state) {
    val project = state.projects.find { it.id == id }
    if (project == null) {
        PageHead(if (state.loaded) "Project tidak ditemukan" else "Memuat project")
        return@Page
    }
    PageHead(title(project), project.app?.let(::name))
    val now = rememberNow(connected)
    val sessions = state.sessions.values.filter { it.chat != null && it.project?.id == id }.sortedByDescending { it.lastActivityAt }
    Panel {
        Heading("Sesi")
        if (sessions.isEmpty()) Muted("Belum ada sesi.")
        for (session in sessions) SessionRow(model, session, "${session.server.name}, ${age(now - session.lastActivityAt)}")
    }
    val lists = state.taskLists.values.filter { !it.over && it.project?.id == id }
    if (lists.isNotEmpty()) Panel {
        Heading("Tugas")
        for (list in lists) Column(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { model.open(Route.Tab.TASKS) }.padding(vertical = 4.dp),
            Arrangement.spacedBy(4.dp),
        ) {
            Text(list.title, style = Type.bodyMedium)
            Caption("${list.tasks.count { it.status == "done" }} dari ${list.tasks.size} selesai")
        }
    }
    if (project.folders.isNotEmpty()) Panel {
        Heading("Folder kerja")
        for (folder in project.folders) FlowRow(
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Meta("Server", folder.server.name)
            Meta("Folder", folder.path)
            Meta("Branch", folder.branch ?: "Tidak diketahui")
            Meta("Chat", folder.chat.name)
        }
    }
    Panel {
        Heading("Chat di project ini")
        for (chat in project.chats) Column {
            Text(chat.label, style = Type.bodyMedium)
            Caption("${chat.connection.name}, ${chat.activeSessions} sesi berjalan")
        }
        Caption("Izin aplikasi AI diatur lewat Jentera di komputer.")
    }
}
