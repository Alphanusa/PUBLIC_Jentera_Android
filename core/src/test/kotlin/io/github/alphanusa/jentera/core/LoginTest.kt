package io.github.alphanusa.jentera.core

import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class LoginTest {
    @Test fun `opens the login with the challenge of the verifier`() {
        // The example of RFC 7636, appendix B.
        val attempt = LoginAttempt("negara", "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")
        val url = attempt.url(Api("https://jentera.example/".toHttpUrl(), httpClient()), "Pixel 9").toHttpUrl()
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", url.queryParameter("code_challenge"))
        assertEquals("Pixel 9", url.queryParameter("name"))
        assertEquals(CALLBACK, url.queryParameter("redirect_uri"))
        assertNotEquals(LoginAttempt().verifier, LoginAttempt().verifier)
    }

    @Test fun `reads only its own callback`() {
        assertEquals(mapOf("code" to "a/b", "state" to "x"), parseCallback("jentera://auth?code=a%2Fb&state=x"))
        assertNull(parseCallback("jentera://authx?code=a"))
        assertNull(parseCallback("https://auth?code=a"))
    }

    @Test fun `reads an address as people type it`() {
        assertEquals("https://jentera.example/", parseAddress(" jentera.example ").toString())
        assertEquals("http://192.168.1.5:5173/", parseAddress("http://192.168.1.5:5173/izin?x=1").toString())
        assertNull(parseAddress(""))
        assertNull(parseAddress("ftp://jentera.example"))
        assertNull(parseAddress("https://user:pass@jentera.example"))
    }

    @Test fun `plain http only stays inside private networks`() {
        for (host in listOf("192.168.1.5", "10.1.2.3", "172.16.0.1", "100.100.1.1", "127.0.0.1", "localhost")) {
            assertTrue(isSafeAddress("http://$host/".toHttpUrl()), host)
        }
        for (host in listOf("jentera.example", "8.8.8.8", "172.32.0.1", "192.169.1.1", "10.evil.example", "100.128.0.1")) {
            assertFalse(isSafeAddress("http://$host/".toHttpUrl()), host)
        }
        assertTrue(isSafeAddress("https://jentera.example/".toHttpUrl()))
    }

    @Test fun `writes times in words`() {
        assertEquals("9 menit 41 detik", countdown(581.seconds))
        assertEquals("1 menit", countdown(59_001.milliseconds))
        assertEquals("0 detik", countdown((-5).seconds))
        assertEquals(listOf("12 dtk", "4 mnt", "1 jam", "3 hari"), listOf(12, 250, 3700, 260_000).map { age(it.seconds) })
    }
}
