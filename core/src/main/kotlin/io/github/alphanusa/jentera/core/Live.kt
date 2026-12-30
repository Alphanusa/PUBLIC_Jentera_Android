package io.github.alphanusa.jentera.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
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
    val loaded: Boolean = false,
    val failure: String? = null,
)

/**
 * Servers, sessions, and sudo requests of one Jentera, kept current by its events.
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
        ended.await().also { coroutineContext.cancelChildren() }
    }

    fun put(server: Server) = current.update { it.copy(servers = it.servers + (server.id to server)) }
    fun put(session: Session) = current.update { it.copy(sessions = it.sessions + (session.id to session)) }
    fun put(approval: Approval) = current.update { it.copy(approvals = it.approvals + (approval.id to approval)) }

    fun put(emergency: Emergency) = current.update { it.copy(emergency = emergency) }

    private fun apply(event: Event) {
        when (event.type) {
            "server.updated" -> put(json.decodeFromJsonElement<Server>(event.data))
            "session.updated" -> put(json.decodeFromJsonElement<Session>(event.data))
            "approval.updated" -> put(json.decodeFromJsonElement<Approval>(event.data))
            "emergency.updated" -> put(json.decodeFromJsonElement<Emergency>(event.data))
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
        LiveState(
            servers = servers.await().associateBy { it.id },
            sessions = (active.await() + ended.await()).associateBy { it.id },
            approvals = approvals.await().associateBy { it.id },
            emergency = emergency.await(),
            loaded = true,
        )
    }
}

fun messageOf(error: Throwable): String = when (error) {
    is ApiException -> error.message
    is IOException -> "Jentera tidak bisa dihubungi. Cek internet atau VPN."
    else -> throw error
}
