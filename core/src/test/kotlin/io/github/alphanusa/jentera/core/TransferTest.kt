package io.github.alphanusa.jentera.core

import io.github.alphanusa.jentera.core.Transfer.State
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okio.Buffer
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private const val PART = 100_000L

/** One server with one file, as the backend behaves. [trouble] may answer a request first. */
private class Backend : Dispatcher() {
    var file: ByteArray? = null
    var modified = "2026-12-30T10:00:00Z"
    var received: Buffer? = null
    var wanted = 0L
    var overwrite = false
    val requests = mutableListOf<String>()
    var trouble: (String) -> MockResponse? = { null }

    private val upload get() = """{"id":"u1","path":"/srv/a","size":$wanted,"received":${received!!.size},"chunk_size":$PART,"expires_at":"2026-12-30T11:00:00Z"}"""
    private val stat get() = """{"name":"a","path":"/srv/a","type":"file","size":${file?.size ?: 0},"mode":"0644","modified_at":"$modified","target":null,"target_type":null}"""

    override fun dispatch(request: RecordedRequest): MockResponse {
        val name = "${request.method} ${request.url.encodedPath.removePrefix("/v1/")}"
        synchronized(requests) { requests += name }
        return trouble(name) ?: answer(name, request)
    }

    fun answer(name: String, request: RecordedRequest): MockResponse = when (name) {
        "POST servers/s/uploads" -> {
            val body = request.body!!.utf8()
            overwrite = "\"overwrite\":true" in body
            wanted = Regex("\"size\":(\\d+)").find(body)!!.groupValues[1].toLong()
            if (file != null && !overwrite) refused(409, """{"message":"Sudah ada","error":"file_exists"}""")
            else ok(run { received = Buffer(); upload })
        }
        "GET uploads/u1" -> if (received == null) refused(404, """{"message":"Tidak ada","error":"not_found"}""") else ok(upload)
        "PUT uploads/u1" -> {
            val offset = request.url.queryParameter("offset")!!.toLong()
            if (offset != received!!.size) refused(409, """{"message":"x","error":"upload_offset","data":$upload}""")
            else ok(run { received!!.write(request.body!!); upload })
        }
        "POST uploads/u1/complete" -> ok(run { file = received!!.readByteArray(); received = null; stat })
        "DELETE uploads/u1" -> ok("null").also { received = null }
        "GET servers/s/files/stat" -> ok(stat)
        "GET servers/s/files/content" -> {
            val start = request.headers["Range"]?.let { Regex("bytes=(\\d+)-").find(it)!!.groupValues[1].toInt() } ?: 0
            content(start)
        }
        else -> error(name)
    }

    fun content(start: Int) = MockResponse.Builder().code(if (start > 0) 206 else 200)
        .body(Buffer().write(file!!, start, file!!.size - start)).build()
}

private class Phone : PhoneTarget {
    val bytes = ByteArrayOutputStream()
    var kept = false
    var discarded = 0
    override fun open() = bytes.apply { reset() }
    override fun keep() { kept = true }
    override fun discard() { discarded++ }
}

private fun source(bytes: ByteArray) = object : PhoneSource {
    override fun size() = bytes.size.toLong()
    override fun open() = bytes.inputStream()
}

class TransferTest {
    private val web = MockWebServer()
    private val backend = Backend()
    private val server = Ref("s", "web-1")
    private val large = Random(1).nextBytes(350_000)

    @BeforeTest fun start() {
        web.dispatcher = backend
        web.start()
    }
    @AfterTest fun stop() = web.close()

    private fun Transfer.finish(patience: Duration = 5.seconds): Transfer.Progress = runBlocking {
        run(patience, 1.milliseconds)
        progress.value
    }

    private val lost = MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()

    @Test fun `uploads in parts, also an empty file`() {
        for (bytes in listOf(large, ByteArray(0))) {
            backend.file = null
            assertEquals(State.DONE, Upload(web.api(), server, "/srv/a", source(bytes)).finish().state)
            assertContentEquals(bytes, backend.file)
        }
    }

    @Test fun `an upload goes on after the connection was lost`() {
        var parts = 0
        backend.trouble = { if (it == "PUT uploads/u1" && ++parts in 2..3) lost else null }
        assertEquals(State.DONE, Upload(web.api(), server, "/srv/a", source(large)).finish().state)
        assertContentEquals(large, backend.file)
        assertEquals(1, backend.requests.count { it == "POST servers/s/uploads" })
    }

    @Test fun `an upload starts over when the backend forgot it`() {
        var parts = 0
        backend.trouble = { if (it == "PUT uploads/u1" && ++parts == 2) lost.also { backend.received = null } else null }
        assertEquals(State.DONE, Upload(web.api(), server, "/srv/a", source(large)).finish().state)
        assertContentEquals(large, backend.file)
    }

    @Test fun `replaces a file only when told to`() {
        backend.file = byteArrayOf(1)
        val upload = Upload(web.api(), server, "/srv/a", source(large))
        assertEquals(State.EXISTS, upload.finish().state)
        assertContentEquals(byteArrayOf(1), backend.file)
        upload.overwrite = true
        assertEquals(State.DONE, upload.finish().state)
        assertContentEquals(large, backend.file)
    }

    @Test fun `gives up on a file that the phone cannot read, and cleans up`() {
        val broken = object : PhoneSource {
            override fun size() = 10L
            override fun open(): InputStream = throw SecurityException()
        }
        val progress = Upload(web.api(), server, "/srv/a", broken).finish()
        assertEquals(State.FAILED, progress.state)
        assertTrue("HP" in progress.error!!)
        assertNull(backend.received)
    }

    @Test fun `downloads a file`() {
        backend.file = large
        val phone = Phone()
        assertEquals(State.DONE, Download(web.api(), server, "/srv/a", phone).finish().state)
        assertTrue(phone.kept)
        assertContentEquals(large, phone.bytes.toByteArray())
    }

    /** Sends about half of the file, then hangs up. */
    private fun half() = backend.content(0).newBuilder().onResponseBody(SocketEffect.CloseSocket()).build()

    @Test fun `a download goes on after the connection was lost`() {
        backend.file = large
        var tries = 0
        backend.trouble = { if (it == "GET servers/s/files/content" && ++tries == 1) half() else null }
        val phone = Phone()
        assertEquals(State.DONE, Download(web.api(), server, "/srv/a", phone).finish().state)
        assertEquals(2, tries)
        assertContentEquals(large, phone.bytes.toByteArray())
    }

    @Test fun `never joins halves of two different files`() {
        backend.file = large
        backend.trouble = { if (it == "GET servers/s/files/content") half().also { backend.modified = "2026-12-30T10:00:01Z" } else null }
        val phone = Phone()
        val download = Download(web.api(), server, "/srv/a", phone)
        assertEquals("File ini berubah saat diunduh.", download.finish().error)
        assertEquals(1, phone.discarded)
        backend.trouble = { null }
        assertEquals(State.DONE, download.finish().state)
        assertContentEquals(large, phone.bytes.toByteArray())
    }

    @Test fun `keeps what has arrived when Jentera stays away`() {
        backend.file = large
        var reads = 0
        backend.trouble = { if (reads > 0) lost else if (it == "GET servers/s/files/content") half().also { reads++ } else null }
        val phone = Phone()
        val download = Download(web.api(), server, "/srv/a", phone)
        val stopped = download.finish(50.milliseconds)
        assertEquals(State.FAILED, stopped.state)
        assertTrue(stopped.done > 0)
        backend.trouble = { null }
        assertEquals(State.DONE, download.finish().state)
        assertContentEquals(large, phone.bytes.toByteArray())
    }

    @Test fun `stops when the phone is full`() {
        backend.file = large
        val full = object : PhoneTarget {
            override fun open() = object : java.io.OutputStream() {
                override fun write(b: Int): Unit = throw IOException("ENOSPC")
            }
            override fun keep() = error("kept")
            override fun discard() = Unit
        }
        val progress = Download(web.api(), server, "/srv/a", full).finish()
        assertEquals(State.FAILED, progress.state)
        assertTrue("penyimpanan" in progress.error!!)
    }
}
