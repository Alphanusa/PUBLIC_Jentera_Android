package io.github.alphanusa.jentera.core

import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

// The same rules as the web app, in src/lib/ai/limits.ts and src/lib/tasks/tasks.ts of PUBLIC_Jentera_FE.

/** How much of one limit of an account is used, as its provider last said. */
data class Limit(
    val label: String,
    /** In percent. Null once the limit was reset after the last look. */
    val used: Int?,
    val resetsAt: Instant?,
) {
    val high get() = used != null && used >= 80
}

/** The limits for all models, then those of one model. */
fun AiAccount.limitsAt(now: Instant): List<Limit> {
    val known = limits ?: return emptyList()
    val groups = listOf(ModelLimits("", known.fiveHour, known.sevenDay)) + known.models
    return groups.flatMap { group ->
        listOf("5 jam" to group.fiveHour, "7 hari" to group.sevenDay).mapNotNull { (window, limit) ->
            if (limit == null) return@mapNotNull null
            val reset = limit.resetsAt != null && limit.resetsAt <= now
            Limit(
                if (group.name.isEmpty()) window else "${group.name}, $window",
                limit.usedPercent.roundToInt().takeIf { !reset },
                limit.resetsAt.takeIf { !reset },
            )
        }
    }
}

/** Whether a server could tell more about the account than what was seen a while ago. */
fun AiAccount.isOld(now: Instant): Boolean {
    val reachable = servers.filter { it.status != "disconnected" }
    return reachable.isNotEmpty() && reachable.all { it.checkedAt == null || now - it.checkedAt > 10.minutes }
}

private val resultList = Regex("""(^|\n)[^\w\n]*results:[^\w\n]*(\n[ \t]*[-*] .*)+\s*$""", RegexOption.IGNORE_CASE)

/** The report of the agent without the list at its end, which is shown as results. */
val Task.report get() = if (results.isEmpty()) summary else summary.replace(resultList, "").trimEnd()

/** Links and results come from an AI, so only web pages are opened. */
fun isWebPage(address: String) = address.startsWith("https://") || address.startsWith("http://")

/** The full path at the start of a result, which has no space, and the rest. */
fun splitPath(text: String): Pair<String, String>? =
    Regex("""(/\S+)(.*)""").matchEntire(text)?.destructured?.let { (path, rest) -> path to rest }
