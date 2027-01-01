package io.github.alphanusa.jentera

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.alphanusa.jentera.core.Download
import io.github.alphanusa.jentera.core.PhoneSource
import io.github.alphanusa.jentera.core.PhoneTarget
import io.github.alphanusa.jentera.core.Transfer
import io.github.alphanusa.jentera.core.Upload
import io.github.alphanusa.jentera.core.base
import io.github.alphanusa.jentera.core.parent
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import okio.blackholeSink
import okio.buffer
import okio.source
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import kotlin.time.Duration.Companion.seconds

/** A file that the user picked on the phone. */
class PickedFile(private val context: Context, private val uri: Uri) : PhoneSource {
    /** The name that its app gives it. */
    fun name(): String = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null }?.replace('/', '_') ?: "file"

    // The backend wants the exact size before the first byte, and not every app knows it.
    override fun size(): Long {
        val known = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1
        return if (known >= 0) known else open().source().buffer().use { it.readAll(blackholeSink()) }
    }

    override fun open() = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()
}

/** A new file in the Download folder of the phone. */
class SavedFile(private val context: Context, private val wanted: String) : PhoneTarget {
    private val resolver = context.contentResolver

    /** What other apps open it by, once it is complete. */
    var address by mutableStateOf<Uri?>(null)
        private set

    /** Differs from the name on the server when Download already has a file with that name. */
    var name by mutableStateOf(wanted)
        private set
    private var entry: Uri? = null
    private var file: File? = null

    override fun open(): OutputStream {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return openOld()
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, wanted)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = try {
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        } catch (e: RuntimeException) {
            throw IOException("Android did not make the file", e)
        } ?: throw IOException("Android did not make the file")
        entry = uri
        return resolver.openOutputStream(uri) ?: throw FileNotFoundException()
    }

    /** Before Android 10, Download is a folder like any other. */
    private fun openOld(): OutputStream {
        @Suppress("DEPRECATION")
        val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
        val free = generateSequence(0) { it + 1 }.map { File(folder, if (it == 0) wanted else "$it-$wanted") }.first { it.createNewFile() }
        file = free
        name = free.name
        return free.outputStream()
    }

    override fun keep() {
        file?.let { MediaScannerConnection.scanFile(context, arrayOf(it.path), null) { _, uri -> address = uri } }
        val uri = entry ?: return
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) name = it.getString(0) }
        address = uri
    }

    override fun discard() {
        file?.delete()
        entry?.let { resolver.delete(it, null, null) }
        file = null
        entry = null
    }
}

/** A download that remembers where it puts the file. */
val Download.saved get() = target as SavedFile

/**
 * Files on their way, also while the user looks at something else. One at a time, because the
 * connection to a server is shared with its terminals.
 */
class Transfers(private val app: JenteraApp) {
    val items = mutableStateListOf<Transfer>()

    /** The one that moves now, or null when all is done. */
    val moving = MutableStateFlow<Transfer?>(null)

    /** Tells the id of the server and the folder where an upload arrived. */
    val arrived = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 16)
    private var job: Job? = null

    fun add(transfers: List<Transfer>) {
        items += transfers
        work()
    }

    fun again(transfer: Transfer) {
        transfer.again()
        work()
    }

    /** Takes it off the list. What is not complete is thrown away. */
    fun remove(transfer: Transfer) {
        items -= transfer
        if (transfer.progress.value.state == Transfer.State.DONE) return
        val running = job.takeIf { transfer == moving.value }
        app.scope.launch {
            running?.cancelAndJoin()
            transfer.discard()
        }
    }

    private fun next() = items.find { it.progress.value.state == Transfer.State.WAITING }

    private fun work() {
        if (moving.value != null) return
        moving.value = next() ?: return
        TransferService.start(app)
        app.scope.launch {
            while (true) {
                val transfer = moving.value ?: break
                job = launch { transfer.run() }.also { it.join() }
                // The folder shows an upload that arrived, so the list does not have to.
                if (transfer is Upload && transfer.progress.value.state == Transfer.State.DONE) {
                    items -= transfer
                    arrived.tryEmit(transfer.server.id to parent(transfer.path))
                }
                moving.value = next()
            }
        }
    }
}

private const val CHANNEL = "transfer"

/** Keeps the phone awake and the app alive while files are on their way. It does not move them itself. */
class TransferService : Service() {
    private val scope = MainScope()
    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jentera:transfer") }

    override fun onBind(intent: Intent?) = null

    @Suppress("WakelockTimeout") // The queue ends by itself: a transfer gives up after ten minutes without progress.
    override fun onCreate() = awake.acquire()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val moving = (application as JenteraApp).transfers.moving
        ServiceCompat.startForeground(this, NOTIFICATION, notification(moving.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        scope.coroutineContext.cancelChildren()
        scope.launch {
            val manager = getSystemService(NotificationManager::class.java)
            while (true) {
                manager.notify(NOTIFICATION, notification(moving.value ?: break))
                delay(1.seconds)
            }
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    /** Android allows six hours a day. After that, files only move while the app is open. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        scope.cancel()
        awake.release()
    }

    private fun notification(transfer: Transfer?) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(if (transfer is Download) R.drawable.ic_download else R.drawable.ic_upload)
        .setContentTitle(transfer?.let { "${if (it is Download) "Mengunduh" else "Mengunggah"} ${base(it.path)}" } ?: "Memindahkan file")
        .setContentText(transfer?.server?.name)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .apply { transfer?.progress?.value?.let { setProgress(100, (it.fraction * 100).toInt(), it.size == 0L) } }
        .build()

    companion object {
        private const val NOTIFICATION = 1

        fun createChannel(context: Context) = context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Unggahan dan unduhan", NotificationManager.IMPORTANCE_LOW))

        fun start(context: Context) = try {
            ContextCompat.startForegroundService(context, Intent(context, TransferService::class.java))
        } catch (e: IllegalStateException) {
            // Only while the app is off screen. The files move for as long as Android lets the app run.
            Log.w("Jentera", "Files move without a notification", e)
        }
    }
}

val Transfer.Progress.fraction get() = if (size > 0) (done.toFloat() / size).coerceIn(0f, 1f) else 0f
