package io.github.alphanusa.jentera.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlin.time.Instant

// Mirrors api/openapi.yaml of PUBLIC_Jentera_BE. Statuses stay strings, so a newer backend
// with a new status does not break an installed app.

val json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

@Serializable
data class Envelope<T>(val data: T, val meta: PageMeta? = null)

@Serializable
data class PageMeta(@SerialName("total_page") val totalPage: Int, val page: Int)

@Serializable
data class ApiError(val message: String, val error: String, val data: JsonElement? = null)

@Serializable
data class Ref(val id: String, val name: String)

@Serializable
data class Me(val id: String, val name: String, val email: String = "", val permissions: List<String>) {
    /** Only shapes the screen: the backend checks every request itself. */
    fun can(permission: String) = "admin" in permissions || permission in permissions
}

@Serializable
data class Server(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val username: String,
    val description: String = "",
    val platform: String = "linux",
    val status: String,
    @SerialName("status_reason") val statusReason: String? = null,
    @SerialName("agent_version") val agentVersion: String? = null,
    /** Null for Windows. */
    @SerialName("latest_agent_version") val latestAgentVersion: String? = null,
    val sudo: String,
    @SerialName("sudo_held_reason") val sudoHeldReason: String? = null,
    val readiness: Readiness? = null,
)

@Serializable
data class Readiness(val tools: List<Tool>, val files: List<ProtectedFile>)

@Serializable
data class Tool(val name: String, val path: String? = null)

@Serializable
data class ProtectedFile(val path: String, val ok: Boolean, val detail: String)

@Serializable
data class Session(
    val id: String,
    val server: Ref,
    val name: String,
    val purpose: String = "",
    @SerialName("working_directory") val workingDirectory: String = "",
    val origin: String = "manual",
    val status: String,
    @SerialName("ended_reason") val endedReason: String? = null,
    val persistent: Boolean,
    val cols: Int,
    val rows: Int,
    val control: Control,
    /** The AI connection that opened it. */
    val connection: Ref? = null,
    /** The chat that works in it, for a session of an AI. */
    val chat: Ref? = null,
    val project: Ref? = null,
    /** Codex or Claude Code, when one runs in it. */
    val agent: AiRun? = null,
    @SerialName("created_by") val createdBy: Ref,
    @SerialName("created_at") val createdAt: Instant,
    @SerialName("last_activity_at") val lastActivityAt: Instant,
)

@Serializable
data class Control(
    val holder: Ref? = null,
    /** With `ai`, the holder is a chat. */
    val kind: String? = null,
    /** Someone at the computer itself has control, so there is no holder. */
    val local: Boolean = false,
)

@Serializable
data class AiRun(
    val server: Ref,
    val provider: String,
    val account: Ref,
    val state: String,
    val results: List<AiResult> = emptyList(),
)

/** One thing that the work of an agent left behind, as the agent itself says: a commit, pull request, file, or test. */
@Serializable
data class AiResult(val kind: String, val text: String)

@Serializable
data class Approval(
    val id: String,
    val server: Ref,
    val session: Ref? = null,
    @SerialName("session_check") val sessionCheck: String,
    val username: String,
    val exe: String,
    val command: String,
    @SerialName("has_hidden_characters") val hasHiddenCharacters: Boolean,
    val reason: String = "",
    @SerialName("writable_args") val writableArgs: List<String> = emptyList(),
    /** What is typed in its terminal goes to a root program. */
    val terminal: Boolean = false,
    @SerialName("can_always_allow") val canAlwaysAllow: Boolean,
    val status: String,
    @SerialName("rule_id") val ruleId: String? = null,
    @SerialName("decided_by") val decidedBy: Ref? = null,
    @SerialName("decided_at") val decidedAt: Instant? = null,
    @SerialName("created_at") val createdAt: Instant,
    @SerialName("expires_at") val expiresAt: Instant,
)

@Serializable
data class ApprovalRule(
    val id: String,
    val server: Ref,
    val command: String,
    @SerialName("created_by") val createdBy: Ref,
    @SerialName("created_at") val createdAt: Instant,
)

@Serializable
data class AuditEvent(
    val id: String,
    @SerialName("created_at") val createdAt: Instant,
    val action: String,
    val outcome: String,
    val actor: Ref? = null,
    val server: Ref? = null,
    val session: Ref? = null,
    val details: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class Info(val name: String, @SerialName("api_version") val apiVersion: String)

/** The emergency stop of every AI. */
@Serializable
data class Emergency(
    val stopped: Boolean = false,
    val by: Ref? = null,
    val at: Instant? = null,
    val sessions: List<StoppedSession> = emptyList(),
)

@Serializable
data class StoppedSession(val session: Ref, val server: Ref, val state: String)

@Serializable
data class PushKey(@SerialName("public_key") val publicKey: String)

@Serializable
data class PushSubscription(val id: String)

/** What a notification says, once decrypted. It never holds the command. */
@Serializable
data class PushMessage(
    val type: String,
    val id: String? = null,
    val title: String,
    val body: String = "",
    /** The page of the web app that it is about. */
    val path: String? = null,
    @SerialName("expires_at") val expiresAt: Instant? = null,
)

// What AIs in a chat do through MCP

/** Work that an AI divided over Codex and Claude Code. */
@Serializable
data class TaskList(
    val id: String,
    val title: String,
    val status: String,
    @SerialName("max_parallel") val maxParallel: Int,
    val connection: Ref,
    val chat: Ref,
    val project: Ref? = null,
    val tasks: List<Task>,
    @SerialName("created_at") val createdAt: Instant,
) {
    val over get() = status == "done" || status == "cancelled"
}

@Serializable
data class Task(
    val id: String,
    @SerialName("list_id") val listId: String,
    val title: String,
    val instructions: String = "",
    @SerialName("instructions_file") val instructionsFile: String? = null,
    val criteria: String = "",
    @SerialName("check_command") val checkCommand: String? = null,
    val server: Ref,
    @SerialName("working_directory") val workingDirectory: String,
    val branch: String? = null,
    val provider: String,
    val account: Ref,
    @SerialName("account_reason") val accountReason: String = "",
    val model: String,
    @SerialName("model_used") val modelUsed: String? = null,
    @SerialName("model_reason") val modelReason: String = "",
    val effort: String? = null,
    @SerialName("depends_on") val dependsOn: List<String> = emptyList(),
    val status: String,
    @SerialName("waiting_for") val waitingFor: String? = null,
    val attempt: Int = 0,
    val session: Ref? = null,
    val summary: String = "",
    val links: List<String> = emptyList(),
    val results: List<AiResult> = emptyList(),
    val error: String? = null,
    val check: TaskCheck? = null,
    val usage: AiUsage? = null,
    val position: Int = 0,
    /** The names of the skills that the leader chose for it. */
    val skills: List<String> = emptyList(),
    @SerialName("started_at") val startedAt: Instant? = null,
    @SerialName("ended_at") val endedAt: Instant? = null,
) {
    /** Nothing moves until a person does something. */
    val needsUser get() = status in setOf("waiting_input", "waiting_login", "review", "failed")
    val reviewable get() = status == "review" || status == "failed"
    val retryable get() = status == "failed" || status == "cancelled" || status == "review"
    val cancellable get() = status !in setOf("done", "cancelled", "failed")
}

@Serializable
data class TaskCheck(@SerialName("exit_code") val exitCode: Int? = null, val output: String = "", val at: Instant)

/** Null means that it is not known, which is not the same as nothing. */
@Serializable
data class AiUsage(@SerialName("total_tokens") val totalTokens: Long? = null)

/** Without an id, it holds the chats that belong to no project. */
@Serializable
data class Project(
    val id: String? = null,
    val name: String,
    val app: AiApp? = null,
    val chats: List<Chat> = emptyList(),
    val folders: List<Folder> = emptyList(),
    @SerialName("active_sessions") val activeSessions: Int = 0,
)

/** The name comes from the app itself and can be made up, so it is never shown without the host. */
@Serializable
data class AiApp(val name: String, val host: String = "")

@Serializable
data class Chat(val id: String, val label: String, val connection: Ref, @SerialName("active_sessions") val activeSessions: Int = 0)

@Serializable
data class Folder(val server: Ref, val path: String, val branch: String? = null, val chat: Ref)

/** An AI asks to reach more than it was given. */
@Serializable
data class AccessRequest(
    val id: String,
    val connection: Ref,
    val chat: Ref? = null,
    val kind: String,
    val server: Ref? = null,
    val folder: String? = null,
    val session: Ref? = null,
    @SerialName("task_list") val taskList: Ref? = null,
    /** The AI account that it wants to use once, and the task that it is for. */
    val account: Ref? = null,
    val task: Ref? = null,
    /** The MCP server that it wants to use, and for one call the tool with everything it gets, as JSON. */
    val mcp: Ref? = null,
    val tool: String? = null,
    /** The repo on GitHub that git wants to use, as OWNER/NAME. Then `reason` says where that git is. */
    val repo: String? = null,
    val arguments: String? = null,
    val purpose: String? = null,
    val step: String? = null,
    val reason: String = "",
    val status: String,
    @SerialName("created_at") val createdAt: Instant,
)

@Serializable
data class AiAccount(
    val id: String,
    val provider: String,
    val label: String,
    val email: String = "",
    val kind: String,
    val machine: Ref? = null,
    val owner: Ref? = null,
    /** Missing in events, because it differs per user. */
    @SerialName("can_manage") val canManage: Boolean? = null,
    @SerialName("max_sessions") val maxSessions: Int = 1,
    val servers: List<AiAccountServer> = emptyList(),
    val active: List<AiRun> = emptyList(),
    val limits: AiLimits? = null,
)

@Serializable
data class AiAccountServer(
    val server: Ref,
    val status: String,
    val email: String? = null,
    @SerialName("expires_at") val expiresAt: Instant? = null,
    @SerialName("checked_at") val checkedAt: Instant? = null,
)

@Serializable
data class AiLimits(
    @SerialName("five_hour") val fiveHour: AiLimit? = null,
    @SerialName("seven_day") val sevenDay: AiLimit? = null,
    /** Limits that the provider counts for one model only, next to those for all models. */
    val models: List<ModelLimits> = emptyList(),
    @SerialName("measured_at") val measuredAt: Instant,
)

@Serializable
data class ModelLimits(
    val name: String,
    @SerialName("five_hour") val fiveHour: AiLimit? = null,
    @SerialName("seven_day") val sevenDay: AiLimit? = null,
)

@Serializable
data class AiLimit(@SerialName("used_percent") val usedPercent: Double, @SerialName("resets_at") val resetsAt: Instant? = null)

/** A login that the official program on the server is waiting for. */
@Serializable
data class AiLogin(
    val id: String,
    val status: String,
    val url: String? = null,
    @SerialName("user_code") val userCode: String? = null,
    @SerialName("needs_code") val needsCode: Boolean = false,
    val error: String? = null,
) {
    val failed get() = status in setOf("failed", "expired", "cancelled")
    val over get() = failed || status == "succeeded"
}

// Files

@Serializable
data class RemoteFile(
    val name: String,
    val path: String,
    val type: String,
    val size: Long,
    val mode: String,
    @SerialName("modified_at") val modifiedAt: Instant,
    /** Where a symlink leads, and what is there: null when nothing is. */
    val target: String? = null,
    @SerialName("target_type") val targetType: String? = null,
) {
    val isFolder get() = type == "directory" || targetType == "directory"
    val isFile get() = type == "file" || targetType == "file"
}

/** What a folder holds, or what a search found. [path] has its symlinks resolved. */
@Serializable
data class FileList(val path: String, val entries: List<RemoteFile>, val truncated: Boolean = false)

/** An upload that the backend is receiving. */
@Serializable
data class RemoteUpload(val id: String, val size: Long, val received: Long, @SerialName("chunk_size") val chunkSize: Long)
