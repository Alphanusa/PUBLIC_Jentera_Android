package io.github.alphanusa.jentera.core

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.Locale

// Paths on a server are absolute. A Windows path reaches Jentera with `/` too, as SFTP does.

fun join(folder: String, name: String) = if (folder.endsWith('/')) folder + name else "$folder/$name"

fun parent(path: String) = path.substringBeforeLast('/').ifEmpty { "/" }

fun base(path: String) = path.substringAfterLast('/')

/** Every folder from the root down to [path], as its name and its path. */
fun crumbs(path: String): List<Pair<String, String>> {
    val parts = path.split('/').filter { it.isNotEmpty() }
    return listOf("/" to "/") + parts.mapIndexed { i, name -> name to "/" + parts.take(i + 1).joinToString("/") }
}

/** Why a file name cannot be used, or null when it can. */
fun nameProblem(name: String): String? = when {
    name.isEmpty() -> "Wajib diisi"
    name == "." || name == ".." -> "Nama ini tidak bisa dipakai"
    '/' in name || '\u0000' in name -> "Nama tidak boleh memuat /"
    else -> null
}

/** "rwxr-xr-x" for "0755". */
fun modeText(octal: String): String {
    val mode = octal.toIntOrNull(8) ?: return octal
    return (8 downTo 0).joinToString("") { bit -> if (mode shr bit and 1 == 1) "${"xwr"[bit % 3]}" else "-" }
}

/** "2,1 KB". Units step by 1024, as `ls -h` does. */
fun size(bytes: Long): String {
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var step = 0
    while (value >= 1024 && step < units.lastIndex) {
        value /= 1024
        step++
    }
    return String.format(Locale.ROOT, "%.1f", value).removeSuffix(".0").replace('.', ',') + " " + units[step]
}

/** Text from a file. With [eol] null its line endings are mixed, so it cannot be saved as it was. */
data class FileText(val text: String, val eol: String?)

/** Text that an editor can hold and give back byte for byte, or null for anything else. */
fun readText(bytes: ByteArray): FileText? {
    val text = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: CharacterCodingException) {
        return null
    }
    if ('\u0000' in text) return null
    val windows = Regex("\r\n").findAll(text).count()
    val all = Regex("\r\n|\r|\n").findAll(text).count()
    val eol = when (all) {
        text.count { it == '\n' } - windows -> "\n"
        windows -> "\r\n"
        else -> null
    }
    return FileText(text.replace(Regex("\r\n?"), "\n"), eol)
}

/** The bytes to save for text that [readText] gave out. */
fun writeText(text: String, eol: String): ByteArray = text.replace("\n", eol).encodeToByteArray()
