package io.github.alphanusa.jentera.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okio.ByteString
import java.nio.ByteBuffer

/** What the link needs from the terminal on screen. */
interface Screen {
    /** [replay] is output from before we connected: do not answer the queries in it. */
    fun write(data: ByteArray, offset: Int, count: Int, replay: Boolean)
    fun reset()
}

private const val MAX_INPUT = 64 * 1024

/** Speaks the terminal protocol described in docs/websocket.md of the backend. */
class TerminalLink(
    http: OkHttpClient,
    api: Api,
    id: String,
    private val screen: Screen,
    private val onSession: (Session) -> Unit,
    private val onError: (code: String, message: String) -> Unit,
) {
    private var stream: String? = null

    /** Offset of the next output byte this screen has not shown. */
    private var next = 0L

    /** Output before this offset was produced before we connected. */
    private var replayEnd = 0L

    val socket = LiveSocket(http) {
        val resume = stream?.let { mapOf("stream" to it, "after" to "$next") }.orEmpty()
        api.request("v1/sessions/$id/terminal", resume)
    }

    suspend fun run(): Ended = socket.run(::message, ::output)

    fun input(data: ByteArray): Boolean = (data.indices step MAX_INPUT).all {
        socket.send(data, it, minOf(MAX_INPUT, data.size - it))
    }

    fun resize(cols: Int, rows: Int): Boolean = socket.send(
        buildJsonObject {
            put("type", "resize")
            put("cols", cols.coerceIn(2, 500))
            put("rows", rows.coerceIn(1, 200))
        }.toString(),
    )

    @Serializable
    private data class Message(
        val type: String,
        val stream: String = "",
        val offset: Long = 0,
        val end: Long = 0,
        val reset: Boolean = false,
        val session: Session? = null,
        val code: String = "",
        val message: String = "",
    )

    private fun message(text: String) {
        val message = json.decodeFromString<Message>(text)
        when (message.type) {
            "hello" -> {
                if (message.reset || (stream != null && stream != message.stream)) screen.reset()
                stream = message.stream
                next = message.offset
                replayEnd = message.end
                message.session?.let(onSession)
            }
            "reset" -> {
                screen.reset()
                next = message.offset
                replayEnd = message.end
            }
            "session" -> message.session?.let(onSession)
            "error" -> onError(message.code, message.message)
        }
    }

    private fun output(frame: ByteString) {
        if (frame.size < 8) return
        val bytes = frame.toByteArray()
        val start = ByteBuffer.wrap(bytes).getLong()
        val end = start + bytes.size - 8
        val from = maxOf(start, next)
        if (end <= from) return
        val at = 8 + (from - start).toInt()
        val count = bytes.size - at
        next = end
        // A frame can hold both; split it so an answer to a live query is not lost.
        val old = (replayEnd - from).coerceIn(0, count.toLong()).toInt()
        if (old > 0) screen.write(bytes, at, old, replay = true)
        if (old < count) screen.write(bytes, at + old, count - old, replay = false)
    }
}
