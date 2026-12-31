package io.github.alphanusa.jentera

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.alphanusa.jentera.core.PushMessage
import io.github.alphanusa.jentera.core.json
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.UnifiedPush
import org.unifiedpush.android.connector.data.PushEndpoint
import java.io.IOException
import kotlin.time.Clock
import org.unifiedpush.android.connector.data.PushMessage as RawMessage

/** PushKind of the API, with what the user reads. */
fun pushKinds() = mapOf(
    "approval" to "AI minta izin",
    "agent_waiting" to "AI bertanya",
    "agent_failed" to "Tugas AI gagal",
    "ai_login" to "Akun AI perlu login",
    "agent_done" to "Tugas AI selesai",
)

const val EXTRA_WORKSPACE = "workspace"
const val EXTRA_PATH = "path"

/**
 * Notifications are standard Web Push. The app itself registers at Google's push service with the
 * public key of each Jentera, so no Firebase project is involved. A phone without Google Play
 * services can use an app that speaks UnifiedPush instead, such as ntfy. Each workspace is one
 * registration, named by its id.
 */
object Push {
    /** Our own package stands for Google Play services. */
    private fun distributor(context: Context) =
        UnifiedPush.getDistributors(context).let { all -> all.find { it == context.packageName } ?: all.firstOrNull() }

    /** False on phones without Google Play services or a UnifiedPush app. */
    fun available(context: Context) = distributor(context) != null

    /** Asks for an address to send to. The answer arrives in [JenteraPush.onNewEndpoint]. */
    suspend fun register(app: JenteraApp, workspace: Workspace) {
        val distributor = distributor(app) ?: return
        val key = app.api(workspace).pushKey()
        UnifiedPush.saveDistributor(app, distributor)
        try {
            UnifiedPush.register(app, workspace.id, vapid = key)
        } catch (e: UnifiedPush.VapidNotValidException) {
            Log.w("Jentera", "The push key of ${workspace.name} is not valid", e)
        }
    }

    fun unregister(context: Context, workspace: Workspace) = UnifiedPush.unregister(context, workspace.id)
}

class JenteraPush : PushService() {
    private val app get() = application as JenteraApp

    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        val workspace = app.store.state.value.find(instance) ?: return UnifiedPush.unregister(this, instance)
        val keys = endpoint.pubKeySet ?: return
        app.scope.launch {
            try {
                val kinds = app.store.state.value.pushKinds
                val id = app.api(workspace).subscribePush(endpoint.url, keys.pubKey, keys.auth, deviceName(), kinds).id
                app.store.update { saved -> saved.find(instance)?.let { saved.with(it.copy(push = id)) } ?: saved }
            } catch (e: IOException) {
                // Opening the app registers again.
                Log.w("Jentera", "Subscribing to notifications failed", e)
            }
        }
    }

    override fun onMessage(message: RawMessage, instance: String) {
        val workspace = app.store.state.value.find(instance) ?: return
        // Without the keys, anyone who knows the address could make up a notification.
        if (!message.decrypted) return
        try {
            notify(this, workspace, json.decodeFromString(message.content.decodeToString()))
        } catch (e: SerializationException) {
            Log.w("Jentera", "A notification could not be read", e)
        }
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) {
        Log.w("Jentera", "Registering for notifications failed: $reason")
    }

    override fun onUnregistered(instance: String) =
        app.store.update { saved -> saved.find(instance)?.let { saved.with(it.copy(push = null)) } ?: saved }
}

fun deviceName(): String =
    if (Build.MODEL.startsWith(Build.MANUFACTURER, ignoreCase = true)) Build.MODEL else "${Build.MANUFACTURER} ${Build.MODEL}"

fun createChannels(context: Context) {
    val channels = pushKinds().map { (kind, title) ->
        val importance = if (kind == "agent_done") NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_HIGH
        NotificationChannel(kind, title, importance)
    }
    context.getSystemService(NotificationManager::class.java).createNotificationChannels(channels)
}

private fun tag(workspace: Workspace, type: String, id: String?) = "${workspace.id}/$type/$id"

/** Takes away the notification of a request that was answered. */
fun forgetRequest(context: Context, workspace: Workspace, id: String) =
    NotificationManagerCompat.from(context).cancel(tag(workspace, "approval", id), 0)

/** Shows a notification that opens what it is about. It never approves anything by itself. */
fun notify(context: Context, workspace: Workspace, message: PushMessage) {
    // A phone whose clock is ahead still shows the notification, only without a time limit.
    val left = message.expiresAt?.let { it - Clock.System.now() }?.takeIf { it.isPositive() }
    val tag = tag(workspace, message.type, message.id)
    val open = Intent(context, MainActivity::class.java)
        // Makes each intent its own, so one notification does not open the request of another.
        .setAction(tag)
        .putExtra(EXTRA_WORKSPACE, workspace.id)
        .putExtra(EXTRA_PATH, message.path)
    val notification = NotificationCompat.Builder(context, message.type.takeIf { it in pushKinds() } ?: "approval")
        .setSmallIcon(R.drawable.ic_hub)
        .setContentTitle(message.title)
        .setContentText(message.body)
        .setSubText(workspace.name)
        .setCategory(NotificationCompat.CATEGORY_REMINDER)
        .setAutoCancel(true)
        .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        .apply { if (left != null) setTimeoutAfter(left.inWholeMilliseconds) }
        .build()
    val manager = NotificationManagerCompat.from(context)
    try {
        if (manager.areNotificationsEnabled()) manager.notify(tag, 0, notification)
    } catch (e: SecurityException) {
        Log.w("Jentera", "The permission for notifications was withdrawn", e)
    }
}
