package io.github.alphanusa.jentera.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class AiTest {
    private val now = Instant.parse("2027-01-02T10:00:00Z")

    private fun account(limits: String = "null", servers: String = "[]") = json.decodeFromString<AiAccount>(
        """{"id":"k1","provider":"claude","label":"Kantor","kind":"subscription","limits":$limits,"servers":$servers}""",
    )

    private fun limit(used: Double, resets: String? = null) = """{"used_percent":$used,"resets_at":${resets?.let { "\"$it\"" }}}"""

    private fun limits(five: String, seven: String, more: String = "") =
        """{"five_hour":$five,"seven_day":$seven,$more"measured_at":"2027-01-02T09:00:00Z"}"""

    @Test fun `lists the limits for all models, then those of one model`() {
        val models = """"models":[{"name":"Opus","five_hour":null,"seven_day":${limit(64.0)}}],"""
        val found = account(limits(limit(79.6), limit(12.0), models)).limitsAt(now)
        assertEquals(listOf(Triple("5 jam", 80, true), Triple("7 hari", 12, false), Triple("Opus, 7 hari", 64, false)), found.map { Triple(it.label, it.used, it.high) })
        assertEquals(emptyList(), account().limitsAt(now))
    }

    @Test fun `does not claim a percentage after the reset`() {
        val later = "2027-01-05T00:00:00Z"
        val found = account(limits(limit(100.0, "2027-01-02T09:30:00Z"), limit(0.0, later))).limitsAt(now)
        assertEquals(listOf(Limit("5 jam", null, null), Limit("7 hari", 0, Instant.parse(later))), found)
    }

    @Test fun `asks again only when a server can tell more`() {
        fun on(status: String, checked: String?) =
            """{"server":{"id":"a","name":"web-1"},"status":"$status","checked_at":${checked?.let { "\"$it\"" }}}"""
        val justNow = on("logged_in", "2027-01-02T09:55:00Z")
        val cases = mapOf(
            "[$justNow,${on("logged_in", null)}]" to false,
            "[${on("logged_in", "2027-01-02T09:40:00Z")}]" to true,
            "[${on("disconnected", "2027-01-01T09:00:00Z")}]" to false,
            "[]" to false,
        )
        for ((servers, old) in cases) assertEquals(old, account(servers = servers).isOld(now), servers)
    }

    @Test fun `leaves the list of results out of the report`() {
        val task = json.decodeFromString<Task>(taskJson())
        // A Jentera that does not know results yet leaves them out.
        assertEquals(emptyList(), task.results)
        val results = listOf(AiResult("pr", "https://contoh.test/pr/1"))
        val summary = "Login selesai:\n- form\n\n**Results:**\n- pr: https://contoh.test/pr/1\n- test: npm test passed\n"
        assertEquals("Login selesai:\n- form", task.copy(summary = summary, results = results).report)
        assertEquals("${summary}Masih ada satu bug.", task.copy(summary = "${summary}Masih ada satu bug.", results = results).report)
        assertEquals("Results:\n- belum ada", task.copy(summary = "Results:\n- belum ada").report)
    }

    @Test fun `finds what a result can open`() {
        assertEquals("/srv/docs/login.md" to " cara kerja login", splitPath("/srv/docs/login.md cara kerja login"))
        assertNull(splitPath("docs/login.md"))
        assertEquals(listOf(true, false, false), listOf("https://contoh.test/pr/1", "javascript:alert(1)", "intent://jahat").map(::isWebPage))
    }
}
