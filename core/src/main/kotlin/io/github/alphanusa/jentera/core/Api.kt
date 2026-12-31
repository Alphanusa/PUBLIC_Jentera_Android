package io.github.alphanusa.jentera.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.serializer
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.coroutines.executeAsync
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant

/** The backend answered with an error. [code] is stable, [message] is for the user. */
class ApiException(val status: Int, val code: String, override val message: String, val data: JsonElement? = null) :
    IOException(message)

/** Shared by the API and both WebSockets. */
fun httpClient(): OkHttpClient = OkHttpClient.Builder()
    // An API that redirects is not Jentera, and the login must not follow it elsewhere.
    .followRedirects(false)
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    // Finds a dead WebSocket when the phone changes networks.
    .pingInterval(30, TimeUnit.SECONDS)
    .build()

private val jsonType = "application/json".toMediaType()

/** One Jentera, as one logged-in user. Without a [token], only the login calls work. */
class Api(val base: HttpUrl, private val http: OkHttpClient, private val token: String? = null) {
    @Volatile
    private var offset: Duration = Duration.ZERO

    /** The backend's clock. Expiry times follow it, and phones can be minutes off. */
    fun now(): Instant = Clock.System.now() + offset

    fun request(path: String, query: Map<String, String?> = emptyMap()): Request {
        val url = base.newBuilder().addPathSegments(path)
        for ((name, value) in query) if (value != null) url.addQueryParameter(name, value)
        val request = Request.Builder().url(url.build())
        if (token != null) request.header("Authorization", "Bearer $token")
        return request.build()
    }

    suspend fun info(): Info = get("v1/info", serializer())
    suspend fun me(): Me = get("v1/auth/me", serializer())
    suspend fun logout() = send<JsonElement>("POST", "v1/auth/logout")

    suspend fun servers(): List<Server> = get("v1/servers", serializer())
    suspend fun checkServer(id: String): Server = send("POST", "v1/servers/$id/check")

    suspend fun sessions(active: Boolean, size: Int): List<Session> =
        get("v1/sessions", serializer(), mapOf("active" to "$active", "size" to "$size"))

    suspend fun session(id: String): Session = get("v1/sessions/$id", serializer())

    suspend fun openSession(serverId: String, name: String, workingDirectory: String = "", purpose: String = ""): Session =
        send("POST", "v1/sessions", buildJsonObject {
            put("server_id", serverId)
            put("name", name)
            if (workingDirectory.isNotEmpty()) put("working_directory", workingDirectory)
            if (purpose.isNotEmpty()) put("purpose", purpose)
        })

    suspend fun control(id: String, action: String): Session =
        send("POST", "v1/sessions/$id/control", buildJsonObject { put("action", action) })

    suspend fun interrupt(id: String): Session = send("POST", "v1/sessions/$id/interrupt")
    suspend fun terminate(id: String): Session = send("POST", "v1/sessions/$id/terminate")

    suspend fun pendingApprovals(): List<Approval> =
        get("v1/approvals", serializer(), mapOf("status" to "pending", "size" to "1000"))

    /** The newest first, whatever their status. */
    suspend fun recentApprovals(): List<Approval> = get("v1/approvals", serializer(), mapOf("size" to "20"))

    suspend fun approval(id: String): Approval = get("v1/approvals/$id", serializer())
    suspend fun deny(id: String): Approval = send("POST", "v1/approvals/$id/deny")

    /** Null when the user has to verify in the browser first, at the address given to [verify]. */
    suspend fun approve(id: String, always: Boolean, verify: (String) -> Unit): Approval? = try {
        send("POST", "v1/approvals/$id/approve", buildJsonObject {
            put("always", always)
            put("return_to", CALLBACK)
        })
    } catch (e: ApiException) {
        val url = ((e.data as? JsonObject)?.get("confirmation_url") as? JsonPrimitive)?.contentOrNull
        if (e.code != "confirmation_required" || url == null || !Regex("https?://.*").matches(url)) throw e
        verify(url)
        null
    }

    suspend fun rules(): List<ApprovalRule> = get("v1/approval-rules", serializer())
    suspend fun revokeRule(id: String) = send<Unit>("DELETE", "v1/approval-rules/$id")

    suspend fun emergency(): Emergency = get("v1/emergency", serializer())
    suspend fun stopAi(): Emergency = send("POST", "v1/emergency/stop", JsonObject(emptyMap()))
    suspend fun resumeAi(): Emergency = send("POST", "v1/emergency/resume", JsonObject(emptyMap()))

    suspend fun taskLists(active: Boolean, size: Int): List<TaskList> =
        get("v1/task-lists", serializer(), mapOf("active" to "$active".takeIf { active }, "size" to "$size"))

    suspend fun taskList(id: String): TaskList = get("v1/task-lists/$id", serializer())

    /** Pauses, resumes, or cancels it. */
    suspend fun changeTaskList(id: String, action: String): TaskList = send("POST", "v1/task-lists/$id/$action", JsonObject(emptyMap()))

    suspend fun task(id: String): Task = get("v1/tasks/$id", serializer())
    suspend fun cancelTask(id: String): Task = send("POST", "v1/tasks/$id/cancel", JsonObject(emptyMap()))
    suspend fun retryTask(id: String, note: String): Task =
        send("POST", "v1/tasks/$id/retry", buildJsonObject { if (note.isNotEmpty()) put("note", note) })

    suspend fun reviewTask(id: String, passed: Boolean, note: String): Task = send("POST", "v1/tasks/$id/review", buildJsonObject {
        put("passed", passed)
        if (note.isNotEmpty()) put("note", note)
    })

    suspend fun projects(): List<Project> = get("v1/projects", serializer())

    suspend fun accessRequests(): List<AccessRequest> = get("v1/access-requests", serializer())
    /** With [forChat], the chat and its agents may go on using the tool of an MCP server. */
    suspend fun answerAccess(id: String, allow: Boolean, forChat: Boolean = false): AccessRequest =
        send("POST", "v1/access-requests/$id/${if (allow) "approve" else "deny"}", buildJsonObject { if (allow && forChat) put("for_chat", true) })

    suspend fun aiAccounts(): List<AiAccount> = get("v1/ai/accounts", serializer())

    suspend fun startAiLogin(accountId: String, serverId: String, restart: Boolean): AiLogin =
        send("POST", "v1/ai/accounts/$accountId/login", buildJsonObject {
            put("server_id", serverId)
            put("restart", restart)
        })

    suspend fun aiLogin(id: String): AiLogin = get("v1/ai/logins/$id", serializer())
    suspend fun sendAiCode(id: String, code: String): AiLogin = send("POST", "v1/ai/logins/$id/code", buildJsonObject { put("code", code) })

    suspend fun pushKey(): String = get("v1/push", serializer<PushKey>()).publicKey

    suspend fun subscribePush(endpoint: String, p256dh: String, auth: String, name: String, kinds: Set<String>): PushSubscription =
        send("POST", "v1/push/subscriptions", buildJsonObject {
            put("endpoint", endpoint)
            putJsonObject("keys") {
                put("p256dh", p256dh)
                put("auth", auth)
            }
            put("name", name)
            put("kinds", json.encodeToJsonElement(kinds))
        })

    suspend fun unsubscribePush(id: String) = send<Unit>("DELETE", "v1/push/subscriptions/$id")
    suspend fun testPush(id: String) = send<Unit>("POST", "v1/push/subscriptions/$id/test")

    suspend fun audit(page: Int, outcome: String? = null): Envelope<List<AuditEvent>> = execute(
        request("v1/audit", mapOf("page" to "$page", "size" to "30", "outcome" to outcome)),
        ListSerializer(serializer<AuditEvent>()),
    )

    private suspend fun <T> get(path: String, type: KSerializer<T>, query: Map<String, String?> = emptyMap()): T =
        execute(request(path, query), type).data

    internal suspend inline fun <reified T> send(method: String, path: String, body: JsonObject? = null): T {
        val payload = (body?.toString() ?: "").toRequestBody(if (body == null) null else jsonType)
        return execute(request(path).newBuilder().method(method, payload).build(), serializer<T>()).data
    }

    private suspend fun <T> execute(request: Request, type: KSerializer<T>): Envelope<T> = withContext(Dispatchers.IO) {
        http.newCall(request).executeAsync().use { response ->
            val text = response.body.string()
            response.headers.getInstant("Date")?.let { offset = Instant.fromEpochMilliseconds(it.toEpochMilli()) - Clock.System.now() }
            try {
                if (!response.isSuccessful) {
                    val error = json.decodeFromString<ApiError>(text)
                    throw ApiException(response.code, error.error, error.message, error.data)
                }
                @Suppress("UNCHECKED_CAST")
                if (type.descriptor.serialName == "kotlin.Unit") return@use Envelope(Unit as T)
                json.decodeFromString(Envelope.serializer(type), text)
            } catch (_: SerializationException) {
                throw ApiException(response.code, "not_jentera", "Jawaban dari ${base.host} bukan dari Jentera. Cek alamatnya.")
            }
        }
    }
}
