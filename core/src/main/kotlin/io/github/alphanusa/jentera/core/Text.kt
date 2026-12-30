package io.github.alphanusa.jentera.core

import kotlin.time.Duration

/** "9 menit 41 detik", never negative. */
fun countdown(left: Duration): String {
    // Rounded up, so a request that still works never says 0.
    val seconds = maxOf(0, (left.inWholeMilliseconds + 999) / 1000)
    val minutes = seconds / 60
    return listOfNotNull(
        "$minutes menit".takeIf { minutes > 0 },
        "${seconds % 60} detik".takeIf { minutes == 0L || seconds % 60 > 0 },
    ).joinToString(" ")
}

/** Short age for session lists: "12 dtk", "4 mnt", "1 jam", "3 hari". */
fun age(since: Duration): String {
    val seconds = maxOf(0, since.inWholeSeconds)
    return when {
        seconds < 60 -> "$seconds dtk"
        seconds < 3600 -> "${seconds / 60} mnt"
        seconds < 86400 -> "${seconds / 3600} jam"
        else -> "${seconds / 86400} hari"
    }
}

private const val INVISIBLE_LETTERS = "\u115F\u1160\u3164\uFFA0\u2800"

/**
 * Writes characters that a reader cannot see, or that reorder what they see, as `[U+202E]`.
 * Text from a server must not look like something it is not.
 */
fun revealHidden(text: String): String = buildString {
    text.codePoints().forEach { code ->
        val hidden = when (Character.getType(code).toByte()) {
            Character.CONTROL, Character.FORMAT, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR,
            Character.PRIVATE_USE, Character.UNASSIGNED, Character.SURROGATE -> true
            Character.SPACE_SEPARATOR -> code != ' '.code
            else -> code < 0x10000 && code.toChar() in INVISIBLE_LETTERS || code in 0xFE00..0xFE0F || code in 0xE0100..0xE01EF
        }
        if (hidden) append("[U+%04X]".format(code)) else appendCodePoint(code)
    }
}

/** "24 menit", or "1 jam 5 menit" from an hour on. */
fun lasted(time: Duration): String {
    val minutes = maxOf(0, (time.inWholeSeconds + 30) / 60)
    return when {
        minutes < 1 -> "kurang dari 1 menit"
        minutes < 60 -> "$minutes menit"
        minutes % 60 == 0L -> "${minutes / 60} jam"
        else -> "${minutes / 60} jam ${minutes % 60} menit"
    }
}
