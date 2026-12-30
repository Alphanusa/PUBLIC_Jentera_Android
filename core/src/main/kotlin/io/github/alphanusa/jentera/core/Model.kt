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
    val environment: String,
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
    @SerialName("created_by") val createdBy: Ref,
    @SerialName("created_at") val createdAt: Instant,
    @SerialName("last_activity_at") val lastActivityAt: Instant,
)

@Serializable
data class Control(val holder: Ref? = null)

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
    @SerialName("can_always_allow") val canAlwaysAllow: Boolean,
    val status: String,
    @SerialName("rule_id") val ruleId: String? = null,
    @SerialName("decided_by") val decidedBy: Ref? = null,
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
data class Settings(@SerialName("sudo_confirmation") val sudoConfirmation: String)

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
    @SerialName("expires_at") val expiresAt: Instant? = null,
)
