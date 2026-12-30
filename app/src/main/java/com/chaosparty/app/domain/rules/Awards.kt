package com.chaosparty.app.domain.rules

/** A single persisted answer used to compute fun end-of-party titles. */
data class AnswerRow(val playerId: Long, val gameId: String, val value: String, val points: Int)

/**
 * [title] and [detail] are English fallbacks. The UI localizes via [kind] (one of the KIND_* ids) and [count]
 * (votes, dares, truths, ms, guesses or crowd picks, depending on [kind]) — see core/design/DomainText.kt.
 */
data class FunAward(
    val title: String,
    val emoji: String,
    val playerId: Long,
    val detail: String,
    val kind: String = "",
    val count: Long = 0,
) {
    companion object {
        const val KIND_FAMOUS = "famous"
        const val KIND_DRAMA = "drama"
        const val KIND_TRUTH = "truth"
        const val KIND_FASTEST = "fastest"
        const val KIND_DETECTIVE = "detective"
        const val KIND_HIVE_MIND = "hive_mind"
    }
}

object AwardsCalculator {
    fun compute(rows: List<AnswerRow>): List<FunAward> {
        val out = mutableListOf<FunAward>()

        // Most voted in Who's Most Likely (pass-the-phone votes name the target).
        val votesReceived = rows.mapNotNull { r -> r.value.removePrefix("vote:").takeIf { r.value.startsWith("vote:") }?.toLongOrNull() }
            .groupingBy { it }.eachCount()
        val groupVotes = rows.filter { it.value.startsWith("votes:") }
            .groupBy { it.playerId }.mapValues { (_, l) -> l.sumOf { it.value.removePrefix("votes:").toIntOrNull() ?: 0 } }
        val allVotes = (votesReceived.keys + groupVotes.keys).associateWith { (votesReceived[it] ?: 0) + (groupVotes[it] ?: 0) }
        allVotes.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.let {
            out += FunAward("Most Likely to Be Famous", "🌟", it.key, "${it.value} votes", FunAward.KIND_FAMOUS, it.value.toLong())
        }

        val dares = rows.filter { it.value == "dare:done" }.groupingBy { it.playerId }.eachCount()
        dares.maxByOrNull { it.value }?.let { out += FunAward("Biggest Drama Queen", "🎭", it.key, "${it.value} dares done", FunAward.KIND_DRAMA, it.value.toLong()) }

        val truths = rows.filter { it.value == "truth:done" }.groupingBy { it.playerId }.eachCount()
        truths.maxByOrNull { it.value }?.let { out += FunAward("Ultimate Truth Teller", "🗣️", it.key, "${it.value} truths told", FunAward.KIND_TRUTH, it.value.toLong()) }

        val reactions = rows.filter { it.value.startsWith("reaction:") }
            .mapNotNull { r -> r.value.removePrefix("reaction:").toLongOrNull()?.let { r.playerId to it } }
        reactions.minByOrNull { it.second }?.let { out += FunAward("Fastest Finger", "⚡", it.first, "${it.second} ms", FunAward.KIND_FASTEST, it.second) }

        val detective = rows.filter { it.value == "guess:correct" }.groupingBy { it.playerId }.eachCount()
        detective.maxByOrNull { it.value }?.let { out += FunAward("Master Detective", "🕵️", it.key, "${it.value} correct guesses", FunAward.KIND_DETECTIVE, it.value.toLong()) }

        val hiveMind = rows.filter { it.value.startsWith("choice:") && it.points > 0 }.groupingBy { it.playerId }.eachCount()
        hiveMind.maxByOrNull { it.value }?.let { out += FunAward("Hive Mind", "🐝", it.key, "sided with the crowd ${it.value}×", FunAward.KIND_HIVE_MIND, it.value.toLong()) }

        return out
    }
}
