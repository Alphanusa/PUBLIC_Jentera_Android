package io.github.alphanusa.jentera.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.decodeFromJsonElement
import java.io.IOException

data class LiveState(
    val servers: Map<String, Server> = emptyMap(),
    val sessions: Map<String, Session> = emptyMap(),
    /** Every request seen since the last reload, also the answered ones. */
    val approvals: Map<String, Approval> = emptyMap(),
    val emergency: Emergency = Emergency(),
    val taskLists: Map<String, TaskList> = emptyMap(),
    /** Only the ones that wait for an answer. */
    val accessRequests: List<AccessRequest> = emptyList(),
    val projects: List<Project> = emptyList(),
    val aiAccounts: Map<String, AiAccount> = emptyMap(),
    /** Null when this Jentera has no skills yet, or the user may not see them. */
    val skills: SkillList? = null,
    val loaded: Boolean = false,
    val failure: String? = null,
) {
    /** The skills that an AI wants to add or change. */
    val proposals get() = skills?.skills.orEmpty().filter { it.proposal != null }
}

/**
 * Servers, sessions, requests, and tasks of one Jentera, kept current by its events.
 * Use it from one thread: a reload and the events that arrive meanwhile are ordered by that.
 */
class Live(private val api: Api, val socket: LiveSocket, private val me: Me) {
    private val current = MutableStateFlow(LiveState())
    val state: StateFlow<LiveState> = current

    @Serializable
    private data class Event(val type: String, val data: JsonElement = JsonNull)

    /** Events that arrive during a reload are newer than its answer, so they are applied after it. */
    private var held: MutableList<Event>? = null
    private var reloading: Job? = null

    /** These events only say that something changed, because the rest differs per user. */
    private val projectsChanged = Channel<Unit>(Channel.CONFLATED)
    private val accessChanged = Channel<Unit>(Channel.CONFLATED)
    private val skillsChanged = Channel<Unit>(Channel.CONFLATED)

    /** Runs until the login ends or loses its permissions. */
    suspend fun run(): Ended = coroutineScope {
        val ended = CompletableDeferred<Ended>()
        // Load over HTTP right away too, so the screen works when WebSocket is blocked.
        reload(this, ended)
        launch {
            ended.complete(
                socket.run(onText = { text ->
                    val event = json.decodeFromString<Event>(text)
                    if (event.type == "ready") reload(this@coroutineScope, ended) else held?.add(event) ?: apply(event)
                }),
            )
        }
        launch {
            for (change in projectsChanged) refresh { val fresh = api.projects(); current.update { it.copy(projects = fresh) } }
        }
        launch {
            for (change in accessChanged) refresh { val fresh = api.accessRequests(); current.update { it.copy(accessRequests = fresh) } }
        }
        launch {
            for (change in skillsChanged) refresh { loadSkills() }
        }
        ended.await().also { coroutineContext.cancelChildren() }
    }

    fun put(server: Server) = current.update { it.copy(servers = it.servers + (server.id to server)) }
    fun put(session: Session) = current.update { it.copy(sessions = it.sessions + (session.id to session)) }
    fun put(approval: Approval) = current.update { it.copy(approvals = it.approvals + (approval.id to approval)) }

    fun put(emergency: Emergency) = current.update { it.copy(emergency = emergency) }
    fun put(list: TaskList) = current.update { it.copy(taskLists = it.taskLists + (list.id to list)) }

    fun put(task: Task) = current.update { state ->
        val list = state.taskLists[task.listId] ?: return@update state
        state.copy(taskLists = state.taskLists + (list.id to list.copy(tasks = list.tasks.map { if (it.id == task.id) task else it })))
    }

    fun put(account: AiAccount) = current.update { state ->
        val mine = account.canManage ?: state.aiAccounts[account.id]?.canManage
        state.copy(aiAccounts = state.aiAccounts + (account.id to account.copy(canManage = mine)))
    }

    fun answered(request: AccessRequest) =
        current.update { state -> state.copy(accessRequests = state.accessRequests.filter { it.id != request.id }) }

    /** Also for after a change of this user, because the event about it may not arrive. */
    suspend fun loadSkills() {
        val fresh = api.skills()
        current.update { it.copy(skills = fresh) }
    }

    /** What fails here comes again with the reload after a reconnect. */
    private suspend fun refresh(load: suspend () -> Unit) = try {
        load()
    } catch (_: IOException) {
    }

    private fun apply(event: Event) {
        when (event.type) {
            "server.updated" -> put(json.decodeFromJsonElement<Server>(event.data))
            "session.updated" -> put(json.decodeFromJsonElement<Session>(event.data))
            "approval.updated" -> put(json.decodeFromJsonElement<Approval>(event.data))
            "emergency.updated" -> put(json.decodeFromJsonElement<Emergency>(event.data))
            "task_list.updated" -> put(json.decodeFromJsonElement<TaskList>(event.data))
            "ai_account.updated" -> put(json.decodeFromJsonElement<AiAccount>(event.data))
            "ai_account.deleted" -> {
                val id = json.decodeFromJsonElement<Deleted>(event.data).id
                current.update { it.copy(aiAccounts = it.aiAccounts - id) }
            }
            "project.updated" -> projectsChanged.trySend(Unit)
            "access_request.updated" -> accessChanged.trySend(Unit)
            "skill.updated" -> skillsChanged.trySend(Unit)
            "server.deleted" -> {
                val id = json.decodeFromJsonElement<Deleted>(event.data).id
                current.update { s ->
                    s.copy(servers = s.servers - id, sessions = s.sessions.filterValues { it.server.id != id })
                }
            }
        }
    }

    @Serializable
    private data class Deleted(val id: String)

    private fun reload(scope: CoroutineScope, ended: CompletableDeferred<Ended>) {
        reloading?.cancel()
        held = mutableListOf()
        reloading = scope.launch {
            try {
                val loaded = load()
                current.value = loaded
            } catch (e: IOException) {
                if (e is ApiException && e.status == 401) ended.complete(Ended.SIGNED_OUT)
                current.update { it.copy(failure = messageOf(e)) }
            }
            val later = held.orEmpty()
            held = null
            later.forEach(::apply)
        }
    }

    private suspend fun load(): LiveState = coroutineScope {
        val sees = me.can("session:read")
        val servers = async { if (me.can("server:read")) api.servers() else emptyList() }
        val active = async { if (sees) api.sessions(active = true, size = 1000) else emptyList() }
        val ended = async { if (sees) api.sessions(active = false, size = 20) else emptyList() }
        val approvals = async { if (sees) api.pendingApprovals() else emptyList() }
        val emergency = async { if (sees) api.emergency() else Emergency() }
        val working = async { if (sees) api.taskLists(active = true, size = 100) else emptyList() }
        val recent = async { if (sees) api.taskLists(active = false, size = 20) else emptyList() }
        val projects = async { if (sees) api.projects() else emptyList() }
        val accounts = async { if (sees) api.aiAccounts() else emptyList() }
        val access = async { if (me.can("mcp:manage")) api.accessRequests() else emptyList() }
        val skills = async { if (me.can("mcp:manage")) api.skills() else null }
        LiveState(
            servers = servers.await().associateBy { it.id },
            sessions = (active.await() + ended.await()).associateBy { it.id },
            approvals = approvals.await().associateBy { it.id },
            emergency = emergency.await(),
            taskLists = (recent.await() + working.await()).associateBy { it.id },
            accessRequests = access.await(),
            projects = projects.await(),
            aiAccounts = accounts.await().associateBy { it.id },
            skills = skills.await(),
            loaded = true,
        )
    }
}

fun messageOf(error: Throwable): String = when (error) {
    is ApiException -> error.message
    is PhoneException -> error.message
    is IOException -> "Jentera tidak bisa dihubungi. Cek internet atau VPN."
    else -> throw error
}
