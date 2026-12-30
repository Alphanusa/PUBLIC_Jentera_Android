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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.RectangleShape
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
            workspace == null || route == Route.AddWorkspace -> ConnectScreen(model, null, canCancel = workspace != null)
            current == null || current.workspace.id != workspace.id -> ConnectScreen(model, workspace, canCancel = saved.workspaces.size > 1)
            // Nothing of one workspace may stay on screen in another.
            else -> key(current) { Inside(model, current, route) }
        }
    }
}

@Composable
private fun Inside(model: AppModel, connected: Connected, route: Route) {
    val state by connected.live.state.collectAsState()
    when (route) {
        is Route.ApprovalDetail -> ApprovalScreen(model, connected, state, route.id)
        is Route.SessionDetail -> key(route.id) { SessionScreen(model, connected, state, route.id) }
        Route.Licenses -> LicensesScreen(model)
        else -> Column(Modifier.fillMaxSize()) {
            TopBar(model, connected, state)
            Column(Modifier.weight(1f)) {
                when (route) {
                    Route.Tab.DASHBOARD -> DashboardScreen(model, connected, state)
                    Route.Tab.SESSIONS -> SessionsScreen(model, connected, state)
                    Route.Tab.SERVERS -> ServersScreen(model, connected, state)
                    Route.Tab.AUDIT -> AuditScreen(model, connected, state)
                    Route.Tab.SETTINGS -> SettingsScreen(model, connected, state)
                    Route.Approvals -> ApprovalsScreen(model, connected, state)
                    is Route.ServerDetail -> ServerScreen(model, connected, state, route.id)
                    else -> Unit
                }
            }
            BottomBar(model, route)
        }
    }
}

/** The page body: scrolls, with the notices that belong on every page on top. */
@Composable
fun Page(model: AppModel, connected: Connected, state: LiveState, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    Arrangement.spacedBy(16.dp),
) {
    Results(model)
    if (state.failure != null && !state.loaded) Notice(state.failure!!, Tone.DANGER)
    else {
        val connection by connected.live.socket.connection.collectAsState()
        val lost by produceState(false, connection) {
            // Reconnecting after the app comes back is normal and takes a moment.
            delay(3.seconds)
            value = connection != Connection.OPEN
        }
        if (lost) Notice("Koneksi ke Jentera putus", Tone.WARNING, text = "Yang tampil di sini bisa sudah berubah. Jentera menyambung lagi sendiri.")
    }
    content()
}

@Composable
fun Results(model: AppModel) = model.notice?.let { notice ->
    Notice(notice.text, if (notice.failed) Tone.DANGER else Tone.SUCCESS) {
        Button("Tutup", R.drawable.ic_close, kind = Kind.GHOST) { model.notice = null }
    }
}

@Composable
fun PageHead(title: String, subtitle: String? = null) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(title, style = Type.headingXl)
    if (subtitle != null) Muted(subtitle)
}

/** The bar of a screen that covers the tabs. */
@Composable
fun DetailBar(title: String, onBack: () -> Unit, icon: Int = R.drawable.ic_arrow_back, actions: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().background(palette.surface).statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    ToolButton(icon, "Kembali", onClick = onBack)
    Text(title, Modifier.weight(1f), style = Type.headingL, maxLines = 1, overflow = TextOverflow.Ellipsis)
    actions()
}

@Composable
fun Brand() = Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(32.dp).background(palette.brandSubtle).border(1.dp, palette.brand), Alignment.Center) {
        Glyph(R.drawable.ic_hub, 22.dp, palette.brand)
    }
    Text("Jentera", style = Type.headingL)
}

@Composable
private fun TopBar(model: AppModel, connected: Connected, state: LiveState) = Row(
    Modifier.fillMaxWidth().background(palette.glass).statusBarsPadding().height(56.dp).padding(horizontal = 16.dp),
    Arrangement.spacedBy(12.dp),
    Alignment.CenterVertically,
) {
    Brand()
    Spacer(Modifier.weight(1f))
    val waiting = pending(connected, state).size
    if (waiting > 0) Box(Modifier.clickable(role = Role.Button) { model.open(Route.Approvals) }.padding(vertical = 8.dp)) {
        Badge("$waiting izin menunggu", Tone.WARNING)
    }
    WorkspaceMenu(model, connected)
}

/** Which Jentera is on screen, and a way to another. */
@Composable
private fun WorkspaceMenu(model: AppModel, connected: Connected) = Box {
    val saved by model.saved.collectAsState()
    var open by remember { mutableStateOf(false) }
    Box(
        Modifier.size(40.dp).background(palette.brandSubtle).clickable(onClickLabel = "Ganti workspace", role = Role.Button) { open = true },
        Alignment.Center,
    ) { Text(initials(connected.workspace.me.name), style = Type.label, color = palette.brand) }
    DropdownMenu(open, { open = false }, shape = RectangleShape, containerColor = palette.surface) {
        for (workspace in saved.workspaces) DropdownMenuItem(
            text = {
                Column {
                    Text(workspace.name, style = Type.bodyMedium)
                    Caption("${workspace.me.name}, ${hostOf(workspace)}")
                }
            },
            onClick = { open = false; model.use(workspace.id) },
            leadingIcon = {
                if (workspace.id == saved.active) Glyph(R.drawable.ic_check, tint = palette.brand) else Spacer(Modifier.size(18.dp))
            },
        )
        DropdownMenuItem(
            text = { Text("Tambah workspace", style = Type.bodyMedium) },
            onClick = { open = false; model.open(Route.AddWorkspace) },
            leadingIcon = { Glyph(R.drawable.ic_add) },
        )
    }
}

fun initials(name: String) = name.split(' ').filter { it.isNotEmpty() }.let { words ->
    if (words.size > 1) "${words[0].first()}${words[1].first()}" else name.take(2)
}.uppercase()

fun hostOf(workspace: Workspace) = workspace.address.removePrefix("https://").trimEnd('/')

@Composable
private fun BottomBar(model: AppModel, route: Route) = Row(
    Modifier.fillMaxWidth().background(palette.surface).border(1.dp, palette.border).navigationBarsPadding().height(64.dp),
) {
    val tab = when (route) {
        is Route.Tab -> route
        is Route.ServerDetail -> Route.Tab.SERVERS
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

@Composable
fun pending(connected: Connected, state: LiveState): List<Approval> {
    val now = rememberNow(connected)
    return state.approvals.values.filter { isPending(it, now) }.sortedBy { it.expiresAt }
}

@Composable
fun Centered(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
    Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
    content = content,
)
