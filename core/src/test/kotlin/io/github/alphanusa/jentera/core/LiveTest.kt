package io.github.alphanusa.jentera.core

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.Buffer
import okio.ByteString.Companion.encodeUtf8
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

private val me = Me("u1", "Sari", permissions = listOf("admin"))

class LiveTest {
    private val web = MockWebServer()
    private val http = httpClient()

    @BeforeTest fun start() = web.start()
    @AfterTest fun stop() = web.close()

    /** Answers the lists over HTTP and hands every WebSocket to [onSocket]. */
    private fun backend(beforeServers: () -> Unit = {}, access: () -> String = { "[]" }, skills: () -> String = ::skillsJson, onSocket: (WebSocket) -> Unit) {
        web.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/v1/events" -> socket(onSocket)
                "/v1/servers" -> { beforeServers(); ok("[${serverJson()}]") }
                "/v1/sessions" -> ok(if (request.url.queryParameter("active") == "true") "[${sessionJson()}]" else "[]")
                "/v1/approvals" -> ok("[${approvalJson()}]")
                "/v1/emergency" -> ok("""{"stopped":false,"by":null,"at":null,"note":"","sessions":[]}""")
                "/v1/task-lists" -> ok("[${taskListJson()}]")
                "/v1/projects" -> ok("[]")
                "/v1/access-requests" -> ok(access())
                "/v1/skills" -> ok(skills())
                "/v1/ai/accounts" -> ok("[${accountJson(mine = """"can_manage":true,""")}]")
                else -> MockResponse(code = 404)
            }
        }
    }

    private fun socket(onOpen: (WebSocket) -> Unit) = MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) = onOpen(webSocket)
    }).build()

    private fun live(): Live {
        val api = web.api(http)
        return Live(api, LiveSocket(http) { api.request("v1/events") }, me)
    }

    @Test fun `applies events that arrive during a reload after its answer`() = runBlocking {
        val sent = CountDownLatch(1)
        backend(beforeServers = { sent.await() }) {
            it.send("""{"type":"server.updated","data":${serverJson(name = "baru")}}""")
            it.send("""{"type":"tidak.dikenal","data":{"x":1}}""")
            // Long enough for the event to be read before the list is answered.
            Thread { Thread.sleep(200); sent.countDown() }.start()
        }
        val live = live()
        val job = launch { live.run() }
        val state = withTimeout(10.seconds) { live.state.first { it.loaded && it.servers["a"]?.name == "baru" } }
        assertEquals(setOf("s1") to setOf("p1"), state.sessions.keys to state.approvals.keys)
        job.cancel()
    }

    @Test fun `a deleted server takes its sessions along`() = runBlocking {
        val loaded = CountDownLatch(1)
        backend { Thread { loaded.await(); it.send("""{"type":"server.deleted","data":{"id":"a"}}""") }.start() }
        val live = live()
        val job = launch { live.run() }
        withTimeout(10.seconds) {
            live.state.first { it.loaded }
            loaded.countDown()
            assertTrue(live.state.first { it.servers.isEmpty() }.sessions.isEmpty())
        }
        job.cancel()
    }

    @Test fun `follows tasks, accounts, and what an AI asks for`() = runBlocking {
        val loaded = CountDownLatch(1)
        var access = "[]"
        var skill = skillJson()
        backend(access = { access }, skills = { skillsJson(skill) }) {
            Thread {
                loaded.await()
                access = "[${accessJson()}]"
                skill = skillJson(about = "Baru")
                it.send("""{"type":"access_request.updated","data":{"id":"r1"}}""")
                it.send("""{"type":"skill.updated","data":{"id":"k1"}}""")
                it.send("""{"type":"task_list.updated","data":${taskListJson(taskJson("review"))}}""")
                it.send("""{"type":"ai_account.updated","data":${accountJson(label = "Baru")}}""")
            }.start()
        }
        val live = live()
        val job = launch { live.run() }
        withTimeout(10.seconds) {
            assertEquals(412_000, live.state.first { it.loaded }.taskLists["l1"]?.tasks?.single()?.usage?.totalTokens)
            loaded.countDown()
            val state = live.state.first { it.accessRequests.isNotEmpty() && it.aiAccounts["k1"]?.label == "Baru" && it.skills?.skills?.single()?.about == "Baru" }
            assertTrue(state.taskLists.getValue("l1").tasks.single().needsUser)
            // The event does not say who may manage it, so the earlier answer stays.
            assertEquals(true, state.aiAccounts.getValue("k1").canManage)
        }
        job.cancel()
    }

    @Test fun `stops when the login ends`() = runBlocking {
        backend { it.close(4401, "logged out") }
        assertEquals(Ended.SIGNED_OUT, withTimeout(10.seconds) { live().run() })
    }

    @Test fun `stops when the handshake is refused`() = runBlocking {
        web.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = refused(401, """{"message":"x","error":"unauthenticated"}""")
        }
        assertEquals(Ended.SIGNED_OUT, withTimeout(10.seconds) { live().run() })
    }

    private class Recorder : Screen {
        val log = CopyOnWriteArrayList<String>()
        override fun write(data: ByteArray, offset: Int, count: Int, replay: Boolean) {
            log += (if (replay) "lama:" else "baru:") + String(data, offset, count)
        }
        override fun reset() { log += "reset" }
    }

    private fun frame(offset: Long, text: String) = Buffer().writeLong(offset).writeUtf8(text).readByteString()

    @Test fun `resumes the terminal without repeating or losing output`() = runBlocking {
        val hello = { offset: Int, end: Int, reset: Boolean ->
            """{"type":"hello","stream":"x","offset":$offset,"end":$end,"reset":$reset,"session":${sessionJson()}}"""
        }
        web.enqueue(socket {
            it.send(hello(0, 4, false))
            it.send(frame(0, "abcdef"))
            it.close(1001, "restart")
        })
        web.enqueue(socket {
            it.send(hello(6, 6, false))
            it.send(frame(4, "efgh"))
            it.send("""{"type":"reset","offset":100,"end":100}""")
            it.send(frame(100, "z"))
            it.close(4404, "gone")
        })
        val screen = Recorder()
        val sessions = mutableListOf<Session>()
        val link = TerminalLink(http, web.api(http), "s1", screen, sessions::add) { _, _ -> }
        assertEquals(Ended.GONE, withTimeout(10.seconds) { link.run() })
        assertEquals(listOf("lama:abcd", "baru:ef", "baru:gh", "reset", "baru:z"), screen.log.toList())
        assertEquals(2, sessions.size)
        assertEquals("/v1/sessions/s1/terminal", web.takeRequest().target)
        assertEquals("/v1/sessions/s1/terminal?stream=x&after=6", web.takeRequest().target)
    }

    @Test fun `sends keys and sizes, and says when it cannot`() = runBlocking {
        val received = CopyOnWriteArrayList<Any>()
        web.enqueue(MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) { received += bytes }
            override fun onMessage(webSocket: WebSocket, text: String) {
                received += text
                webSocket.close(4403, "forbidden")
            }
        }).build())
        val link = TerminalLink(http, web.api(http), "s1", Recorder(), {}) { _, _ -> }
        assertEquals(false, link.input("x".toByteArray()))
        launch {
            link.socket.connection.first { it == Connection.OPEN }
            assertTrue(link.input("ls\r".toByteArray()))
            assertTrue(link.resize(1000, 40))
        }
        assertEquals(Ended.FORBIDDEN, withTimeout(10.seconds) { link.run() })
        assertEquals(listOf<Any>("ls\r".encodeUtf8(), """{"type":"resize","cols":500,"rows":40}"""), received.toList())
    }
}
