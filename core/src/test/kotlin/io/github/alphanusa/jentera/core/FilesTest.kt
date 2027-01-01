package io.github.alphanusa.jentera.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class FilesTest {
    @Test fun `walks through paths`() {
        assertEquals("/srv/app", join("/srv", "app"))
        assertEquals("/app", join("/", "app"))
        assertEquals(listOf("/srv", "/", "/"), listOf("/srv/app", "/srv", "/").map(::parent))
        assertEquals(listOf("/" to "/", "C:" to "/C:", "Users" to "/C:/Users"), crumbs("/C:/Users"))
        assertEquals(listOf("/" to "/"), crumbs("/"))
    }

    @Test fun `refuses names that lead elsewhere`() {
        for (name in listOf("", ".", "..", "a/b")) assertNotNull(nameProblem(name), name)
        assertNull(nameProblem("..env baru"))
    }

    @Test fun `writes modes and sizes as the web does`() {
        assertEquals(listOf("rwxr-xr-x", "rw-r-----"), listOf("0755", "0640").map(::modeText))
        assertEquals(listOf("0 B", "1023 B", "2,1 KB", "10 GB"), listOf(0L, 1023L, 2150L, 10L shl 30).map(::size))
    }

    @Test fun `gives text back byte for byte`() {
        for (text in listOf("", "a", "a\nb\n", "a\r\nb\r\n", "\uFEFFsatu é 🙂\n")) {
            val bytes = text.encodeToByteArray()
            val read = readText(bytes)!!
            assertContentEquals(bytes, writeText(read.text, read.eol!!))
        }
        for (text in listOf("a\r\nb\n", "a\rb")) assertNull(readText(text.encodeToByteArray())!!.eol)
    }

    @Test fun `does not take other files for text`() {
        assertNull(readText(byteArrayOf(0x50, 0x4B, 0, 1)))
        assertNull(readText(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 65)))
    }
}
