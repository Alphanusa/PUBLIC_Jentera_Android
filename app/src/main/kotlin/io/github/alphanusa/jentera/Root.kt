package io.github.alphanusa.jentera

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.alphanusa.jentera.core.Approval
import io.github.alphanusa.jentera.core.Connection
import io.github.alphanusa.jentera.core.LiveState
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@Composable
fun Root(model: AppModel) {
    val saved by model.saved.collectAsState()
    val connected by model.connected.collectAsState()
    val route = model.stack.last()
    val workspace = saved.find(saved.active)
    BackHandler(model.stack.size > 1 || (route != Route.Tab.DASHBOARD && workspace != null), model::back)

    Box(Modifier.fillMaxSize().background(palette.bg)) {
        Aurora()
        val current = connected
        when {
            workspace == null || route == Route.AddWorkspace -> ConnectScreen(model, null)
            current == null || current.workspace.id != workspace.id -> ConnectScreen(model, workspace)
            // Nothing of one workspace may stay on screen in another.
            else -> key(current) { Inside(model, current, route) }
        }
    }
}

@Composable
private fun Inside(model: AppModel, connected: Connected, route: Route) {
    val state by connected.live.state.collectAsState()
    val context = LocalContext.current
    val open = state.approvals.values.filter { it.status == "pending" }.map { it.id }.toSet() +
        state.accessRequests.map { it.id } + state.proposals.map { it.id }
    var before by remember { mutableStateOf(open) }
    LaunchedEffect(open) {
        for (id in before - open) forgetRequest(context, connected.workspace, id)
        before = open
    }
    when (route) {
        is Route.ApprovalDetail -> ApprovalScreen(model, connected, state, route.id)
        is Route.SessionDetail -> key(route.id) { SessionScreen(model, connected, state, route.id) }
        is Route.TaskDetail -> TaskScreen(model, connected, state, route.id)
        is Route.File -> key(route) { FileScreen(model, connected, state, route) }
        is Route.SkillDetail -> key(route.id) { SkillScreen(model, connected, state, route.id) }
        is Route.AiLogin -> AiLoginScreen(model, connected, state, route.accountId, route.serverId)
        Route.Licenses -> LicensesScreen(model)
        else -> Column(Modifier.fillMaxSize()) {
            TopBar(model, connected, state)
            Column(Modifier.weight(1f)) {
                when (route) {
                    Route.Tab.DASHBOARD -> DashboardScreen(model, connected, state)
                    Route.Tab.SESSIONS -> SessionsScreen(model, connected, state)
                    Route.Tab.TASKS -> TasksScreen(model, connected, state)
                    Route.Tab.PROJECTS -> ProjectsScreen(model, connected, state)
                    Route.Tab.MORE -> MoreScreen(model, connected, state)
                    Route.Menu.SERVERS -> ServersScreen(model, connected, state)
                    Route.Menu.FILES -> FilesScreen(model, connected, state, Route.Files())
                    Route.Menu.ACCOUNTS -> AiAccountsScreen(model, connected, state)
                    Route.Menu.SKILLS -> SkillsScreen(model, connected, state)
                    Route.Menu.APPROVALS -> ApprovalsScreen(model, connected, state)
                    Route.Menu.AUDIT -> AuditScreen(model, connected, state)
                    Route.Menu.SETTINGS -> SettingsScreen(model, connected, state)
                    is Route.ProjectDetail -> ProjectScreen(model, connected, state, route.id)
                    is Route.ServerDetail -> ServerScreen(model, connected, state, route.id)
                    is Route.Files -> key(route) { FilesScreen(model, connected, state, route) }
                    else -> Unit
                }
            }
            BottomBar(model, route)
        }
    }
    AskToNotify(model)
}

/** Whether the connection has been gone for longer than a normal reconnect takes. */
@Composable
fun rememberLost(connected: Connected): Boolean {
    val connection by connected.live.socket.connection.collectAsState()
    val lost by produceState(false, connection == Connection.OPEN) {
        value = false
        if (connection == Connection.OPEN) return@produceState
        delay(3.seconds)
        value = true
    }
    return lost
}

/** The page body: scrolls, with what belongs on every page on top. */
@Composable
fun Page(
    model: AppModel,
    connected: Connected,
    state: LiveState,
    /** False for a page that also makes sense without a connection. */
    live: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    Arrangement.spacedBy(16.dp),
) {
    Results(model)
    if (live) {
        val retry = connected.live.socket::retryNow
        if (state.failure != null && !state.loaded) {
            Empty(R.drawable.ic_cloud_off, "${connected.workspace.name} tidak bisa dihubungi", "${state.failure} Terminal di server tidak ikut berhenti.")
            Button("Coba lagi", R.drawable.ic_refresh, onClick = retry)
            return@Column
        }
        if (rememberLost(connected)) Notice("Koneksi ke ${connected.workspace.name} putus", Tone.WARNING, text = "Yang tampil di sini bisa sudah berubah. Jentera menyambung lagi sendiri.") {
            Button("Coba sekarang", R.drawable.ic_refresh, kind = Kind.GHOST, onClick = retry)
        }
    }
    content()
}

@Composable
fun Results(model: AppModel) = model.notice?.let { notice ->
    Notice(notice.text, if (notice.failed) Tone.DANGER else Tone.SUCCESS, onClose = { model.notice = null })
}

@Composable
fun PageHead(title: String, subtitle: String? = null) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(title, style = Type.headingXl)
    if (subtitle != null) Muted(subtitle)
}

/** The bar of a screen that covers the tabs. */
@Composable
fun DetailBar(title: String, onBack: () -> Unit, subtitle: String? = null, icon: Int = R.drawable.ic_arrow_back, actions: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().background(palette.surface).statusBarsPadding().heightIn(min = 56.dp).padding(horizontal = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    ToolButton(icon, "Kembali", onClick = onBack)
    Column(Modifier.weight(1f)) {
        Text(title, style = if (subtitle == null) Type.headingL else Type.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (subtitle != null) Text(subtitle, style = Type.caption, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    actions()
}

@Composable
fun Brand() = Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(32.dp).background(palette.brandSubtle).border(1.dp, palette.brand), Alignment.Center) {
        Glyph(R.drawable.ic_hub, 22.dp, palette.brand)
    }
    Text("Jentera", style = Type.headingL)
}

/** Which workspace is on screen, a way to another, and what waits in this one. */
@Composable
private fun TopBar(model: AppModel, connected: Connected, state: LiveState) = Row(
    Modifier.fillMaxWidth().background(palette.glass).statusBarsPadding().height(56.dp).padding(horizontal = 16.dp),
    Arrangement.spacedBy(12.dp),
    Alignment.CenterVertically,
) {
    var choosing by remember { mutableStateOf(false) }
    Row(
        Modifier.weight(1f).height(48.dp).clickable(onClickLabel = "Ganti workspace", role = Role.Button) { choosing = true },
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).background(palette.brand))
        Text(connected.workspace.name, Modifier.weight(1f, fill = false), style = Type.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Glyph(R.drawable.ic_keyboard_arrow_down, tint = palette.textSecondary)
    }
    val waiting = waiting(connected, state)
    if (rememberLost(connected)) Badge("Terputus", Tone.WARNING)
    else if (state.emergency.stopped) Badge("AI dihentikan", Tone.DANGER)
    else if (waiting > 0) Box(Modifier.clickable(role = Role.Button) { model.open(Route.Menu.APPROVALS) }.padding(vertical = 12.dp)) {
        Badge("$waiting izin menunggu", Tone.WARNING)
    }
    if (choosing) WorkspaceSheet(model, waiting) { choosing = false }
}

@Composable
private fun WorkspaceSheet(model: AppModel, waiting: Int, onClose: () -> Unit) = Sheet("Workspace", onClose) {
    val saved by model.saved.collectAsState()
    for (workspace in saved.workspaces) {
        val open = workspace.id == saved.active
        // Only the open workspace is connected, so nothing is known about the others.
        val detail = when {
            workspace.token == null -> "Login sudah berakhir"
            !open -> hostOf(workspace)
            waiting > 0 -> "$waiting izin menunggu"
            else -> "Tidak ada yang menunggu"
        }
        Choice(R.drawable.ic_hub, workspace.name, detail, open) { onClose(); model.use(workspace.id) }
    }
    Button("Tambah workspace", R.drawable.ic_add) { onClose(); model.open(Route.AddWorkspace) }
}

fun hostOf(workspace: Workspace) = workspace.address.removePrefix("https://").trimEnd('/')

@Composable
private fun MoreScreen(model: AppModel, connected: Connected, state: LiveState) = Page(model, connected, state) {
    PageHead("Lainnya", "Di workspace ${connected.workspace.name}")
    val waiting = waiting(connected, state)
    Panel {
        for (menu in Route.Menu.entries) Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { model.open(menu) }.heightIn(min = 48.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Glyph(menu.icon, 20.dp, palette.textSecondary)
            Text(menu.label, Modifier.weight(1f), style = Type.bodyMedium)
            if (menu == Route.Menu.APPROVALS && waiting > 0) Badge("$waiting menunggu", Tone.WARNING)
            Glyph(R.drawable.ic_chevron_right, tint = palette.textSecondary)
        }
    }
}

@Composable
private fun BottomBar(model: AppModel, route: Route) = Row(
    Modifier.fillMaxWidth().background(palette.surface).border(1.dp, palette.border).navigationBarsPadding().height(64.dp),
) {
    val tab = when (route) {
        is Route.Tab -> route
        is Route.ProjectDetail -> Route.Tab.PROJECTS
        is Route.Menu, is Route.ServerDetail, is Route.Files -> Route.Tab.MORE
        else -> Route.Tab.DASHBOARD
    }
    for (each in Route.Tab.entries) {
        val selected = each == tab
        val tint = if (selected) palette.brand else palette.textSecondary
        val line = palette.brand
        Column(
            Modifier.weight(1f).height(64.dp).background(if (selected) palette.brandSubtle else Color.Transparent)
                .drawBehind { if (selected) drawRect(line, size = size.copy(height = 2.dp.toPx())) }
                .selectable(selected, role = Role.Tab) { model.open(each) },
            Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            Alignment.CenterHorizontally,
        ) {
            Glyph(each.icon, 20.dp, tint)
            Text(each.label, style = Type.caption, color = if (selected) palette.text else palette.textSecondary, maxLines = 1)
        }
    }
}

@Composable
private fun Aurora() {
    val color = palette.aurora
    Canvas(Modifier.fillMaxSize()) {
        val center = Offset(size.width * 0.18f, 0f)
        val radius = 290.dp.toPx()
        drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center, radius), radius, center)
    }
}

/** The backend's time, every second, for countdowns. */
@Composable
fun rememberNow(connected: Connected): Instant {
    val now by produceState(connected.api.now(), connected) {
        while (true) {
            value = connected.api.now()
            delay(1.seconds)
        }
    }
    return now
}

fun isPending(approval: Approval, now: Instant) = approval.status == "pending" && approval.expiresAt > now

/** How many requests wait for an answer: for sudo, and from AIs that want to reach more or change a skill. */
@Composable
fun waiting(connected: Connected, state: LiveState) = pending(connected, state).size + state.accessRequests.size + state.proposals.size

@Composable
fun pending(connected: Connected, state: LiveState): List<Approval> {
    val now = rememberNow(connected)
    return state.approvals.values.filter { isPending(it, now) }.sortedBy { it.expiresAt }
}
