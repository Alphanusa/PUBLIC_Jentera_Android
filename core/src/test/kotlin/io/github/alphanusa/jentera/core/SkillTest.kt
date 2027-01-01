package io.github.alphanusa.jentera.core

import io.github.alphanusa.jentera.core.DiffLine.Kind.ADDED
import io.github.alphanusa.jentera.core.DiffLine.Kind.REMOVED
import io.github.alphanusa.jentera.core.DiffLine.Kind.SAME
import io.github.alphanusa.jentera.core.DiffLine.Kind.SKIPPED
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val PROPOSAL = """{"about":"Tanpa pustaka baru","needs":"Node.js 22","worker":"always","scripts":true,"reason":"Diminta dua kali",
    "chat":{"id":"h1","name":"Booking"},"app":{"id":"c1","name":"ChatGPT"},
    "agent":{"provider":"codex","session":{"id":"s1","name":"Rilis"},"task":null},"created_at":"2026-12-30T10:00:00Z"}"""

class SkillTest {
    private val web = MockWebServer()

    @BeforeTest fun start() = web.start()
    @AfterTest fun stop() = web.close()

    private fun lines(before: String, after: String) = diffLines(before, after).map { it.kind to it.text }

    @Test fun `approves exactly the files that were shown`() = runBlocking {
        val files = """"content":{"text":"Lama","files":[{"path":"a.txt","text":"a","size":1,"script":false},{"path":"b.txt","text":"b","size":1,"script":false}]},
            "proposed":{"text":"Baru","files":[{"path":"a.txt","text":"a","size":1,"script":false},{"path":"gambar.png","data":"iVA=","size":2,"script":false},
            {"path":"kosong.txt","text":"","size":0,"script":false},{"path":"scripts/uji.sh","text":"ls","size":2,"script":true}]},"""
        web.enqueue(ok(skillJson(proposal = PROPOSAL, more = files)))
        val skill = web.api().skill("k1")
        web.takeRequest()
        assertEquals(
            listOf("SKILL.md" to (true to true), "gambar.png" to (false to true), "kosong.txt" to (false to true), "scripts/uji.sh" to (false to true), "b.txt" to (true to false)),
            changesOf(skill).map { it.path to ((it.before != null) to (it.after != null)) },
        )
        assertEquals(listOf("scripts/uji.sh"), changesOf(skill).filter { it.script }.map { it.path })

        web.enqueue(ok(skillJson()))
        val wanted = skill.proposal!!
        assertEquals("Rilis", wanted.agent?.session?.name)
        web.api().saveSkill(skill.copy(about = wanted.about, needs = wanted.needs, worker = wanted.worker), skill.proposed!!)
        val sent = web.takeRequest()
        assertEquals("PUT /v1/skills/k1", "${sent.method} ${sent.target}")
        assertEquals(
            Json.parseToJsonElement(
                """{"name":"ponytail","about":"Tanpa pustaka baru","needs":"Node.js 22","worker":"always","leader":false,"content":{"text":"Baru","files":[
                {"path":"a.txt","text":"a"},{"path":"gambar.png","data":"iVA="},{"path":"kosong.txt","text":""},{"path":"scripts/uji.sh","text":"ls"}]}}""",
            ),
            Json.parseToJsonElement(sent.body!!.utf8()),
        )
    }

    @Test fun `everything in a skill that was never approved is new`() = runBlocking {
        web.enqueue(ok(skillJson(proposal = PROPOSAL, more = """"content":{"text":"","files":[]},"proposed":{"text":"Baru","files":[]},""").replace(""""active":true""", """"active":false""")))
        assertEquals(listOf(FileChange("SKILL.md", null, SkillFile("SKILL.md", "Baru", size = 4))), changesOf(web.api().skill("k1")))
    }

    @Test fun `reads and saves a file of a skill where the backend keeps it`() = runBlocking {
        web.enqueue(MockResponse(body = "halo").newBuilder().addHeader("ETag", "\"v1\"").build())
        web.enqueue(ok("null"))
        web.api().readFile("${SKILL}k1", GUIDE, 10)
        web.api().writeFile("${SKILL}k1", GUIDE, "hai".encodeToByteArray(), "\"v1\"")
        repeat(2) { assertEquals("/v1/skills/k1/files/content?path=SKILL.md", web.takeRequest().target) }
    }

    @Test fun `an older Jentera has no skills`() = runBlocking {
        web.enqueue(refused(404, """{"message":"Tidak ditemukan","error":"not_found"}"""))
        assertNull(web.api().skills())
    }

    @Test fun `shows a change with the lines around it`() {
        val before = (1..20).joinToString("\n")
        assertEquals(
            listOf(SKIPPED to "6", SAME to "7", SAME to "8", SAME to "9", REMOVED to "10", ADDED to "sepuluh", SAME to "11", SAME to "12", SAME to "13", SKIPPED to "7"),
            lines(before, before.replace("10", "sepuluh")),
        )
        assertEquals(listOf(ADDED to "a", ADDED to "b"), lines("", "a\nb"))
        assertEquals(listOf(REMOVED to "a"), lines("a", ""))
        assertEquals(listOf(SAME to "a", ADDED to "x", SAME to "b", REMOVED to "c", SAME to "d"), lines("a\nb\nc\nd", "a\nx\nb\nd"))
        assertEquals(listOf(SKIPPED to "2"), lines("a\nb", "a\nb"))
    }

    @Test fun `a long text that changes everywhere is one block`() {
        val old = (1..1200).joinToString("\n") { "a$it" }
        val new = (1..1200).joinToString("\n") { "b$it" }
        assertEquals(List(1200) { REMOVED } + List(1200) { ADDED }, diffLines(old, new).map { it.kind })
    }
}
