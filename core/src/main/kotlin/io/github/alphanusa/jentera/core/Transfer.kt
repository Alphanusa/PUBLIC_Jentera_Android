package io.github.alphanusa.jentera.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okio.BufferedSink
import okio.buffer
import okio.sink
import okio.source
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** A file on the phone to send. Android can take away the right to read it at any time. */
interface PhoneSource {
    fun size(): Long
    fun open(): InputStream
}

/** A new file on the phone, hidden from other apps until [keep]. */
interface PhoneTarget {
    fun open(): OutputStream
    fun keep()
    fun discard()
}

private inline fun <T> phone(message: String, work: () -> T): T = try {
    work()
} catch (_: IOException) {
    throw PhoneException(message)
} catch (_: SecurityException) {
    throw PhoneException(message)
}

/** Whether trying again later can help: Jentera or the server could not be reached. */
private fun isTemporary(error: IOException) = when (error) {
    is PhoneException -> false
    // A part arrived twice. The next attempt asks where to go on.
    is ApiException -> error.status >= 502 || error.code == "server_not_connected" || error.code == "upload_offset"
    else -> true
}

/** One file on its way between the phone and a server. A lost connection only makes it wait. */
sealed class Transfer(protected val api: Api, val server: Ref, val path: String) {
    enum class State { WAITING, MOVING, RETRYING, DONE, EXISTS, FAILED }
    data class Progress(val state: State = State.WAITING, val done: Long = 0, val size: Long = 0, val error: String? = null)

    private val current = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> = current

    protected fun moved(done: Long, size: Long) = current.update { it.copy(state = State.MOVING, done = done, size = size) }

    /** One attempt, which goes on where the last one ended. */
    protected abstract suspend fun move()

    /** Throws away what was moved so far. */
    abstract suspend fun discard()

    /** Moves the file, and keeps trying for as long as something arrives every [patience]. */
    suspend fun run(patience: Duration = 10.minutes, firstPause: Duration = 1.seconds) {
        current.update { it.copy(state = State.MOVING, error = null) }
        var reached = current.value.done
        var since = TimeSource.Monotonic.markNow()
        var pause = firstPause
        while (true) try {
            move()
            current.update { it.copy(state = State.DONE, done = it.size) }
            return
        } catch (e: IOException) {
            if (current.value.done > reached) {
                reached = current.value.done
                since = TimeSource.Monotonic.markNow()
                pause = firstPause
            }
            if (isTemporary(e) && since.elapsedNow() < patience) {
                current.update { it.copy(state = State.RETRYING) }
                delay(pause)
                pause = minOf(pause * 2, 30.seconds)
                continue
            }
            // After a lost connection, what has arrived is still of use to the next run.
            if (!isTemporary(e)) discard()
            val state = if (e is ApiException && e.code == "file_exists") State.EXISTS else State.FAILED
            current.update { Progress(state, if (isTemporary(e)) it.done else 0, it.size, messageOf(e)) }
            return
        }
    }

    /** Puts it back in the queue after it failed. */
    fun again() = current.update { it.copy(state = State.WAITING, error = null) }
}

private const val UNREADABLE = "File di HP ini tidak bisa dibaca lagi. Pilih lagi filenya."
private const val SMALLEST_PART = 64L * 1024

class Upload(api: Api, server: Ref, path: String, private val source: PhoneSource) : Transfer(api, server, path) {
    /** Replaces the file that is already there. Set it while nothing runs. */
    var overwrite = false
    private var remote: RemoteUpload? = null

    /** The backend wants each part within 15 seconds, so a slow connection gets smaller ones. */
    private var part = Long.MAX_VALUE

    override suspend fun move() = withContext(Dispatchers.IO) {
        var at = remote?.let { find(it.id) } ?: api.startUpload(server.id, path, phone(UNREADABLE, source::size), overwrite)
        remote = at
        moved(at.received, at.size)
        phone(UNREADABLE, source::open).source().buffer().use { input ->
            phone(UNREADABLE) { input.skip(at.received) }
            while (at.received < at.size) {
                val bytes = phone(UNREADABLE) { input.readByteString(minOf(at.size - at.received, at.chunkSize, part)) }
                val started = TimeSource.Monotonic.markNow()
                part = maxOf(bytes.size / 2L, SMALLEST_PART)
                at = api.sendPart(at.id, at.received, bytes)
                part = if (started.elapsedNow() < 3.seconds) bytes.size * 2L else bytes.size.toLong()
                moved(at.received, at.size)
            }
        }
        api.completeUpload(at.id)
        remote = null
    }

    /** Null when the backend has thrown it away. */
    private suspend fun find(id: String) = try {
        api.upload(id)
    } catch (e: ApiException) {
        if (e.status == 404) null else throw e
    }

    override suspend fun discard() {
        val id = remote?.id ?: return
        remote = null
        try {
            api.cancelUpload(id)
        } catch (_: IOException) {
            // The backend removes a silent upload by itself after an hour.
        }
    }
}

private const val UNWRITABLE = "File ini tidak bisa disimpan di HP. Cek sisa penyimpanannya."

class Download(api: Api, server: Ref, path: String, val target: PhoneTarget) : Transfer(api, server, path) {
    private var file: RemoteFile? = null
    private var output: BufferedSink? = null

    override suspend fun move() = withContext(Dispatchers.IO) {
        fun changed() = ApiException(409, "file_changed", "File ini berubah saat diunduh.")
        val now = api.file(server.id, path)
        if (file != null && file != now) throw changed()
        file = now
        val sink = output ?: phone(UNWRITABLE) { target.open().sink().buffer() }.also { output = it }
        var done = progress.value.done
        var size = progress.value.size
        // With everything here, only the end was missing, and there is no range to ask for.
        if (done == 0L || done < size) api.download(server.id, path, done, begin = {
            if (done > 0 && it != size) throw changed()
            size = it
            moved(done, size)
        }) { bytes ->
            done += bytes.size
            phone(UNWRITABLE) { sink.writeAll(bytes) }
            moved(done, size)
        }
        phone(UNWRITABLE) {
            sink.close()
            target.keep()
        }
    }

    override suspend fun discard() = withContext(Dispatchers.IO) {
        try {
            output?.close()
        } catch (_: IOException) {
            // It is deleted next.
        }
        output = null
        file = null
        target.discard()
    }
}
