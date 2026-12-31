package io.github.alphanusa.jentera.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class TextTest {
    @Test
    fun `hidden characters are written out`() {
        assertEquals("rm [U+202E]cod.exe", revealHidden("rm \u202Ecod.exe"))
        assertEquals("a[U+200B]b[U+00A0]c[U+000A]d[U+3164]", revealHidden("a\u200Bb\u00A0c\nd\u3164"))
        assertEquals("[U+E0041]", revealHidden(String(Character.toChars(0xE0041))))
        assertEquals("sudo echo \"café 🚀\"", revealHidden("sudo echo \"café 🚀\""))
    }

    @Test
    fun `a call shows everything it sends, with its own lines`() {
        assertEquals(
            listOf("code" to "a();\n    b[U+202E]();", "n" to "2", "di" to "{\"x\":null}"),
            callArguments("""{"code":"a();\n\tb\u202E();","n":2,"di":{"x":null}}"""),
        )
        assertEquals(listOf("Isi" to "[1]"), callArguments("[1]"))
        assertEquals(emptyList(), callArguments("{}"))
    }

    @Test
    fun `a request that still works never says zero`() {
        assertEquals("1 detik", countdown(200.milliseconds))
        assertEquals("9 menit 41 detik", countdown(581.seconds))
        assertEquals("10 menit", countdown(600.seconds))
        assertEquals("0 detik", countdown((-5).seconds))
    }

    @Test
    fun `durations read like speech`() {
        val expected = listOf("kurang dari 1 menit", "24 menit", "1 jam", "1 jam 5 menit")
        assertEquals(expected, listOf(20.seconds, 24.minutes, 60.minutes, 65.minutes).map(::lasted))
    }

    @Test
    fun `ages use the largest unit`() {
        assertEquals(listOf("12 dtk", "4 mnt", "1 jam", "3 hari"), listOf(12.seconds, 270.seconds, 1.5.hours, 80.hours).map(::age))
    }
}
