package io.github.alphanusa.jentera

import android.app.Application
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.alphanusa.jentera.core.Api
import io.github.alphanusa.jentera.core.ApiException
import io.github.alphanusa.jentera.core.Approval
import io.github.alphanusa.jentera.core.Ended
import io.github.alphanusa.jentera.core.Live
import io.github.alphanusa.jentera.core.LiveSocket
import io.github.alphanusa.jentera.core.LoginAttempt
import io.github.alphanusa.jentera.core.SKILL
import io.github.alphanusa.jentera.core.confirmationErrors
import io.github.alphanusa.jentera.core.finishConfirmation
import io.github.alphanusa.jentera.core.finishLogin
import io.github.alphanusa.jentera.core.isSafeAddress
import io.github.alphanusa.jentera.core.loginErrors
import io.github.alphanusa.jentera.core.messageOf
import io.github.alphanusa.jentera.core.parseAddress
import io.github.alphanusa.jentera.core.parseCallback
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException

sealed interface Route {
    enum class Tab(val label: String, val icon: Int) : Route {
        DASHBOARD("Dashboard", R.drawable.ic_dashboard),
        SESSIONS("Sesi", R.drawable.ic_terminal),
        TASKS("Tugas", R.drawable.ic_checklist),
        PROJECTS("Project", R.drawable.ic_folder_open),
        MORE("Lainnya", R.drawable.ic_more_horiz),
    }

    /** The pages under Lainnya. */
    enum class Menu(val label: String, val icon: Int) : Route {
        SERVERS("Server", R.drawable.ic_dns),
        FILES("File", R.drawable.ic_draft),
        ACCOUNTS("Akun AI", R.drawable.ic_badge),
        SKILLS("Skill", R.drawable.ic_menu_book),
        APPROVALS("Permintaan izin", R.drawable.ic_shield_person),
        AUDIT("Audit", R.drawable.ic_history),
        SETTINGS("Pengaturan", R.drawable.ic_settings),
    }

    data class ApprovalDetail(val id: String) : Route
    data class SessionDetail(val id: String) : Route
    data class ServerDetail(val id: String) : Route
    data class TaskDetail(val id: String) : Route

    /** A folder. Without a path the home folder, and without a server the first one that is connected. */
    data class Files(val serverId: String? = null, val path: String = "") : Route

    /** A file as text, of a server or of a skill: then [serverId] is [SKILL] and the id of that. */
    data class File(val serverId: String, val path: String) : Route
    data class SkillDetail(val id: String) : Route

    /** Without an id, the chats that belong to no project. */
    data class ProjectDetail(val id: String?) : Route
    data class AiLogin(val accountId: String, val serverId: String) : Route
    data object AddWorkspace : Route
    data object Licenses : Route
}

/** The screen for a page of the web app, which is how a notification names what it is about. */
fun routeOf(path: String): Route? {
    val url = "https://jentera.invalid$path".toHttpUrlOrNull() ?: return null
    val id = url.pathSegments.getOrNull(1)
    return when (url.pathSegments.first()) {
        "izin" -> url.queryParameter("id")?.let(Route::ApprovalDetail) ?: Route.Menu.APPROVALS
        "sesi" -> id?.let(Route::SessionDetail)
        "tugas" -> id?.let(Route::TaskDetail) ?: Route.Tab.TASKS
        "skill" -> id?.let(Route::SkillDetail) ?: Route.Menu.SKILLS
        "akun-ai" -> {
            val account = url.queryParameter("account")
            val server = url.queryParameter("server")
            if (account != null && server != null) Route.AiLogin(account, server) else Route.Menu.ACCOUNTS
        }
        else -> null
    }
}

/** The workspace on screen, with its connection. */
class Connected(app: JenteraApp, val workspace: Workspace) {
    val api = app.api(workspace)
    val live = Live(api, LiveSocket(app.http) { api.request("v1/events") }, workspace.me)
    val desk = Desk(app.scope)
    fun can(permission: String) = workspace.me.can(permission)
}

class AppModel(application: Application) : AndroidViewModel(application) {
    val app = application as JenteraApp
    val saved: StateFlow<Saved> = app.store.state

    /** The screens on top of each other. The first one is always a tab. */
    val stack = mutableStateListOf<Route>(Route.Tab.DASHBOARD)

    /** A result to show once, such as the outcome of a verification in the browser. */
    var notice by mutableStateOf<Outcome?>(null)
    var signingIn by mutableStateOf(false)
        private set

    /** Set to an address that the browser should open. The activity clears it. */
    val browser = MutableStateFlow<String?>(null)

    /** Whether the app is on screen. Off screen it holds no connection; notifications take over. */
    val visible = MutableStateFlow(false)

    val connected: StateFlow<Connected?> = saved
        .map { it.find(it.active) }
        // A new subscription for notifications must not restart the connection.
        .map { workspace -> workspace?.takeIf { it.token != null }?.copy(push = null) }
        .let { flow ->
            var last: Connected? = null
            flow.map { workspace ->
                if (workspace != last?.workspace) last = workspace?.let { Connected(app, it) }
                last
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch {
            combine(connected, visible) { connected, visible -> connected?.takeIf { visible } }.collectLatest { it?.let { run(it) } }
        }
        viewModelScope.launch {
            // Addresses and keys can change, and an earlier attempt may have failed without a network.
            for (workspace in saved.value.workspaces) if (workspace.token != null) registerPush(workspace)
        }
    }

    private suspend fun run(connected: Connected) {
        val id = connected.workspace.id
        while (true) {
            when (connected.live.run()) {
                Ended.SIGNED_OUT, Ended.GONE -> return signedOut(id)
                Ended.FORBIDDEN -> {
                    // The permissions changed. New ones restart the connection through the store.
                    val me = try {
                        connected.api.me()
                    } catch (e: IOException) {
                        notice = Outcome(messageOf(e), failed = true)
                        return
                    }
                    if (me == connected.workspace.me) return
                    app.store.update { saved -> saved.find(id)?.let { saved.with(it.copy(me = me)) } ?: saved }
                }
            }
        }
    }

    private fun signedOut(id: String) =
        app.store.update { saved -> saved.find(id)?.let { saved.with(it.copy(token = null, push = null)) } ?: saved }

    // Navigation

    fun open(route: Route) {
        notice = null
        if (route is Route.Tab) stack.clear()
        if (stack.lastOrNull() != route) stack += route
    }

    fun back() {
        notice = null
        if (stack.size > 1) stack.removeAt(stack.lastIndex) else open(Route.Tab.DASHBOARD)
    }

    fun use(workspaceId: String) {
        if (saved.value.active == workspaceId) return
        app.store.update { it.copy(active = workspaceId) }
        open(Route.Tab.DASHBOARD)
    }

    // Signing in

    /** Null when the browser is opening, else what is wrong with the address. */
    suspend fun signIn(typed: String, name: String): String? {
        val address = parseAddress(typed) ?: return "Alamat ini tidak bisa dibaca. Contoh: jentera.perusahaan.com"
        if (!isSafeAddress(address)) return "Pakai https. Lewat http, login kamu bisa dibaca orang lain di jaringan."
        val api = Api(address, app.http)
        val shown = try {
            // Two servers may both call themselves Jentera.
            val own = api.info().name
            name.trim().ifEmpty { if (saved.value.workspaces.any { it.name == own }) address.host else own }
        } catch (e: IOException) {
            return messageOf(e)
        }
        app.store.update { it.copy(pending = PendingLogin(address.toString(), shown, LoginAttempt())) }
        openLogin()
        return null
    }

    fun openLogin() {
        val pending = saved.value.pending ?: return
        browser.value = pending.attempt.url(Api(pending.address.toHttpUrl(), app.http), deviceName())
    }

    fun cancelLogin() = app.store.update { it.copy(pending = null) }

    fun onIntent(intent: Intent) {
        val callback = intent.dataString?.let(::parseCallback)
        if (callback != null) {
            viewModelScope.launch { returned(callback) }
            return
        }
        val workspace = saved.value.find(intent.getStringExtra(EXTRA_WORKSPACE)) ?: return
        app.store.update { it.copy(active = workspace.id) }
        open(Route.Tab.DASHBOARD)
        intent.getStringExtra(EXTRA_PATH)?.let(::routeOf)?.let(::open)
    }

    /** The browser came back from a login or a verification. */
    private suspend fun returned(query: Map<String, String>) {
        val pending = saved.value.pending
        if ("confirmation" in query || "confirmation_code" in query) return verified(query)
        // Any app can open this address, so a login that we did not start is ignored.
        if (pending == null || query["state"] != pending.attempt.state) return
        app.store.update { it.copy(pending = null) }
        val code = query["code"]
        if (code == null) {
            notice = Outcome(loginErrors[query["error"]] ?: "Gagal masuk. Coba lagi.", failed = true)
            return
        }
        signingIn = true
        try {
            val address = pending.address.toHttpUrl()
            val token = Api(address, app.http).finishLogin(pending.attempt, code).token
            val me = Api(address, app.http, token).me()
            val old = saved.value.workspaces.find { it.address == pending.address && (it.me.id == me.id || it.token == null) }
            val workspace = Workspace(pending.address, pending.name, me, token)
            app.store.update {
                val kept = it.workspaces.filter { w -> w.id != old?.id }
                it.copy(workspaces = kept + workspace, active = workspace.id)
            }
            old?.let { forget(it) }
            open(Route.Tab.DASHBOARD)
            registerPush(workspace)
        } catch (e: IOException) {
            notice = Outcome(messageOf(e), failed = true)
        } finally {
            signingIn = false
        }
    }

    private suspend fun verified(query: Map<String, String>) {
        val connected = connected.value ?: return
        val code = query["confirmation_code"]
        notice = try {
            if (code == null) throw ApiException(409, query["confirmation"].orEmpty(), "Verifikasi gagal. Coba lagi.")
            connected.api.finishConfirmation(code)
            Outcome("Verifikasi berhasil. Izin sudah diberikan.")
        } catch (e: IOException) {
            Outcome((e as? ApiException)?.let { confirmationErrors[it.code] } ?: messageOf(e), failed = true)
        }
    }

    private suspend fun registerPush(workspace: Workspace) {
        try {
            Push.register(app, workspace)
        } catch (_: IOException) {
            // Opening the app tries again. The settings show that notifications are off.
        }
    }

    /** Called again after the user allowed notifications or changed their kinds. */
    fun registerPush() = viewModelScope.launch {
        for (workspace in saved.value.workspaces) if (workspace.token != null) registerPush(workspace)
    }

    fun choosePush(kind: String, on: Boolean) {
        app.store.update { it.copy(pushKinds = if (on) it.pushKinds + kind else it.pushKinds - kind) }
        registerPush()
    }

    fun signOut(workspace: Workspace) {
        app.store.update { saved ->
            val left = saved.workspaces.filter { it.id != workspace.id }
            saved.copy(workspaces = left, active = if (saved.active == workspace.id) left.firstOrNull()?.id else saved.active)
        }
        open(Route.Tab.DASHBOARD)
        forget(workspace)
    }

    private fun forget(workspace: Workspace) {
        Push.unregister(app, workspace)
        if (workspace.token != null) app.scope.launch {
            // Without a network the login ends by itself later, or from the web's list of devices.
            runCatching { app.api(workspace).logout() }
        }
    }

    // Sudo requests

    /** Null once answered, else the address where the user has to verify first. */
    suspend fun answer(connected: Connected, approval: Approval, allow: Boolean, always: Boolean): String? {
        var verify: String? = null
        val answered = if (allow) connected.api.approve(approval.id, always) { verify = it } else connected.api.deny(approval.id)
        answered?.let(connected.live::put)
        return verify
    }
}

/** What came of something the user did, shown on top of the next screen. */
data class Outcome(val text: String, val failed: Boolean = false)
