package io.github.alphanusa.jentera.core

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ApiTest {
    private val web = MockWebServer()

    @BeforeTest fun start() = web.start()
    @AfterTest fun stop() = web.close()

    @Test fun `sends the login and reads the answer`() = runBlocking {
        web.enqueue(ok("[${serverJson()}]"))
        assertEquals("web-1", web.api().servers().single().name)
        val request = web.takeRequest()
        assertEquals("Bearer rahasia", request.headers["Authorization"])
        assertEquals("/v1/servers", request.target)
    }

    @Test fun `keeps the code and message of an error`() = runBlocking {
        web.enqueue(refused(409, """{"message":"Sudah dijawab","error":"already_decided"}"""))
        val error = assertFailsWith<ApiException> { web.api().deny("p1") }
        assertEquals("already_decided" to "Sudah dijawab", error.code to error.message)
    }

    @Test fun `says when the address is not Jentera`() = runBlocking {
        web.enqueue(MockResponse(body = "<html>router</html>"))
        web.enqueue(MockResponse(code = 302, body = "").newBuilder().addHeader("Location", "https://lain.example/").build())
        repeat(2) { assertEquals("not_jentera", assertFailsWith<ApiException> { web.api().info() }.code) }
    }

    @Test fun `approving can ask for a verification in the browser`() = runBlocking {
        web.enqueue(refused(403, """{"message":"x","error":"confirmation_required","data":{"confirmation_url":"https://logto.example/a"}}"""))
        var opened: String? = null
        assertNull(web.api().approve("p1", always = true) { opened = it })
        assertEquals("https://logto.example/a", opened)
        val body = web.takeRequest().body!!.utf8()
        assertTrue("\"always\":true" in body && "jentera://auth" in body)
    }

    @Test fun `only opens web addresses for a verification`() = runBlocking<Unit> {
        web.enqueue(refused(403, """{"message":"x","error":"confirmation_required","data":{"confirmation_url":"intent://jahat"}}"""))
        assertFailsWith<ApiException> { web.api().approve("p1", always = false) { error("opened $it") } }
    }

    @Test fun `follows the clock of the backend`() = runBlocking {
        web.enqueue(ok("[]").newBuilder().addHeader("Date", "Wed, 30 Dec 2020 10:00:00 GMT").build())
        val api = web.api()
        api.servers()
        assertTrue(api.now().toString().startsWith("2020-12-30T10:00:0"))
    }

    @Test fun `reads and saves a small file with its version`() = runBlocking {
        web.enqueue(MockResponse(body = "halo").newBuilder().addHeader("ETag", "\"v1\"").build())
        val (bytes, version) = web.api().readFile("a", "/srv/a b+c.txt", 10)!!
        assertEquals("halo" to "\"v1\"", bytes.decodeToString() to version)
        assertEquals("/srv/a b+c.txt", web.takeRequest().url.queryParameter("path"))

        web.enqueue(ok("null").newBuilder().addHeader("ETag", "\"v2\"").build())
        assertEquals("\"v2\"", web.api().writeFile("a", "/srv/a", "hai".encodeToByteArray(), version))
        val saved = web.takeRequest()
        assertEquals("\"v1\"" to "hai", saved.headers["If-Match"] to saved.body!!.utf8())
    }

    @Test fun `does not read more of a file than it can show`() = runBlocking {
        web.enqueue(MockResponse(body = "halo"))
        assertNull(web.api().readFile("a", "/srv/a", 3))
    }
}
