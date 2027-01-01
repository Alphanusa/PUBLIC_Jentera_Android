package io.github.alphanusa.jentera.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

/** In front of the id of a skill, where else the id of a server stands. */
const val SKILL = "skill:"

/** The guide itself, which is listed like the other files of a skill. */
const val GUIDE = "SKILL.md"

/** The user's skills, and what Jentera itself tells every AI. */
@Serializable
data class SkillList(val skills: List<Skill>, val roles: SkillRoles)

@Serializable
data class SkillRoles(val leader: String, val worker: String)

/** A guide for AIs, in a folder that can also hold scripts. */
@Serializable
data class Skill(
    val id: String,
    val name: String,
    val about: String,
    val needs: String = "",
    /** chosen, always, or never. */
    val worker: String,
    val leader: Boolean,
    val enabled: Boolean,
    /** False until the user approved it for the first time. */
    val active: Boolean,
    val scripts: Boolean = false,
    val proposal: SkillProposal? = null,
    @SerialName("updated_at") val updatedAt: Instant,
    /** The files, which a list leaves out. */
    val content: SkillContent? = null,
    /** The files of [proposal]. */
    val proposed: SkillContent? = null,
)

/** What an AI wants to make of a skill. It waits until the user answers. */
@Serializable
data class SkillProposal(
    val about: String,
    val needs: String = "",
    val worker: String,
    val scripts: Boolean = false,
    val reason: String = "",
    val chat: Ref,
    val app: Ref,
    /** The worker that proposed it. Null when the leading chat did. */
    val agent: SkillAgent? = null,
    @SerialName("created_at") val createdAt: Instant,
)

@Serializable
data class SkillAgent(val provider: String, val session: Ref, val task: Ref? = null)

@Serializable
data class SkillContent(val text: String, val files: List<SkillFile> = emptyList()) {
    /** Every file, with the guide first. */
    val all get() = listOf(SkillFile(GUIDE, text, size = text.encodeToByteArray().size.toLong())) + files
}

/** Without [text] it is no text, and [data] has it in base64. */
@Serializable
data class SkillFile(val path: String, val text: String? = null, val data: String? = null, val size: Long = 0, val script: Boolean = false)

/** What happens to a file. Null means that it is not there. */
data class FileChange(val path: String, val before: SkillFile?, val after: SkillFile?) {
    val script get() = (after ?: before)?.script == true
}

/** What the proposal of a skill changes in its files. Nothing was there before the first approval. */
fun changesOf(skill: Skill): List<FileChange> {
    val before = if (skill.active) skill.content?.all.orEmpty() else emptyList()
    val after = skill.proposed?.all.orEmpty()
    fun same(a: SkillFile?, b: SkillFile) = a != null && a.text == b.text && a.data == b.data
    return after.mapNotNull { file -> before.find { it.path == file.path }.let { old -> if (same(old, file)) null else FileChange(file.path, old, file) } } +
        before.filter { old -> after.none { it.path == old.path } }.map { FileChange(it.path, it, null) }
}

/** A line of a change, or with [SKIPPED] how many lines in between stay the same. */
data class DiffLine(val kind: Kind, val text: String) {
    enum class Kind { SAME, ADDED, REMOVED, SKIPPED }
}

/** How many lines around a change are shown with it. */
private const val AROUND = 3

/** What changes between two texts, in order, with what goes before what comes in its place. */
fun diffLines(before: String, after: String): List<DiffLine> {
    val a = if (before.isEmpty()) emptyList() else before.split('\n')
    val b = if (after.isEmpty()) emptyList() else after.split('\n')
    val start = a.zip(b).takeWhile { (old, new) -> old == new }.size
    val end = a.drop(start).asReversed().zip(b.drop(start).asReversed()).takeWhile { (old, new) -> old == new }.size
    val lines = a.take(start).map { DiffLine(DiffLine.Kind.SAME, it) } +
        between(a.subList(start, a.size - end), b.subList(start, b.size - end)) +
        a.takeLast(end).map { DiffLine(DiffLine.Kind.SAME, it) }

    val near = BooleanArray(lines.size)
    for ((i, line) in lines.withIndex()) if (line.kind != DiffLine.Kind.SAME) {
        for (j in maxOf(0, i - AROUND)..minOf(lines.lastIndex, i + AROUND)) near[j] = true
    }
    return buildList {
        var i = 0
        while (i < lines.size) {
            val from = i
            while (i < lines.size && !near[i]) i++
            if (i > from) add(DiffLine(DiffLine.Kind.SKIPPED, "${i - from}"))
            if (i < lines.size) add(lines[i++])
        }
    }
}

private fun between(old: List<String>, new: List<String>): List<DiffLine> {
    // shortcut: a table of all pairs, so two long texts that differ everywhere show as one block.
    if (old.size.toLong() * new.size > 1_000_000) return old.map { DiffLine(DiffLine.Kind.REMOVED, it) } + new.map { DiffLine(DiffLine.Kind.ADDED, it) }
    val common = Array(old.size + 1) { IntArray(new.size + 1) }
    for (i in old.indices.reversed()) for (j in new.indices.reversed()) {
        common[i][j] = if (old[i] == new[j]) common[i + 1][j + 1] + 1 else maxOf(common[i + 1][j], common[i][j + 1])
    }
    return buildList {
        var i = 0
        var j = 0
        while (i < old.size || j < new.size) when {
            i < old.size && j < new.size && old[i] == new[j] -> { add(DiffLine(DiffLine.Kind.SAME, old[i++])); j++ }
            i < old.size && (j == new.size || common[i + 1][j] >= common[i][j + 1]) -> add(DiffLine(DiffLine.Kind.REMOVED, old[i++]))
            else -> add(DiffLine(DiffLine.Kind.ADDED, new[j++]))
        }
    }
}
