package io.github.alphanusa.jentera.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import kotlin.random.Random

/** Why a WebSocket must not be opened again. */
enum class Ended { SIGNED_OUT, FORBIDDEN, GONE }

enum class Connection { CONNECTING, OPEN, WAITING }

/**
 * A WebSocket that reconnects with a growing, randomised delay until the backend says to stop.
 * See docs/websocket.md of the backend.
 */
class LiveSocket(private val http: OkHttpClient, private val request: () -> Request) {
    private val state = MutableStateFlow(Connection.CONNECTING)
    val connection: StateFlow<Connection> = state

    private val wake = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var open: WebSocket? = null

    /** False when not connected. Nothing is queued: stale keystrokes must not run later. */
    fun send(text: String): Boolean = open?.send(text) ?: false
    fun send(bytes: ByteArray, offset: Int, count: Int): Boolean = open?.send(bytes.toByteString(offset, count)) ?: false

    /** Skips the current delay, for example when the app comes back to the screen. */
    fun retryNow() {
        if (state.value == Connection.WAITING) wake.trySend(Unit)
    }

    /** Runs until the backend says to stop. Cancelling it closes the socket. */
    suspend fun run(onText: suspend (String) -> Unit, onBinary: suspend (ByteString) -> Unit = {}): Ended {
        var failures = 0
        while (true) {
            state.value = Connection.CONNECTING
            val code = connect { frame ->
                failures = 0
                if (frame is String) onText(frame) else onBinary(frame as ByteString)
            }
            when (code) {
                4401, 401 -> return Ended.SIGNED_OUT
                4403, 403 -> return Ended.FORBIDDEN
                4404, 404 -> return Ended.GONE
            }
            val longest = (1000L shl failures).coerceAtMost(30_000)
            if (failures < 5) failures++
            wake.tryReceive()
            state.value = Connection.WAITING
            withTimeoutOrNull(Random.nextLong(longest / 2, longest + 1)) { wake.receive() }
        }
    }

    /** One connection. Returns its close code, the HTTP status of a refused handshake, or 0. */
    private suspend fun connect(onFrame: suspend (Any) -> Unit): Int {
        // Bounded, so a slow screen slows the backend down instead of filling the memory.
        val frames = Channel<Any>(64)
        val code = CompletableDeferred<Int>()
        fun end(value: Int) {
            open = null
            code.complete(value)
            frames.close()
        }
        val socket = http.newWebSocket(request(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                open = webSocket
                state.value = Connection.OPEN
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                frames.trySendBlocking(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                frames.trySendBlocking(bytes)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                end(code)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = end(response?.code ?: 0)
        })
        try {
            for (frame in frames) onFrame(frame)
            return code.await()
        } finally {
            open = null
            frames.cancel()
            // Also after a clean close: it then does nothing.
            socket.cancel()
        }
    }
}
