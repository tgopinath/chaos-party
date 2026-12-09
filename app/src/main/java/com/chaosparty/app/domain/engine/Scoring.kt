package com.chaosparty.app.domain.engine

import kotlinx.serialization.Serializable
import kotlin.random.Random

object Ranking {
    /** Standard competition ranking ("1224"): tied scores share a rank. */
    fun ranks(scores: Map<Long, Int>): Map<Long, Int> {
        val sorted = scores.entries.sortedByDescending { it.value }
        val out = mutableMapOf<Long, Int>()
        sorted.forEachIndexed { i, e ->
            out[e.key] = if (i > 0 && sorted[i - 1].value == e.value) out.getValue(sorted[i - 1].key) else i + 1
        }
        return out
    }

    /** Everyone tied for the top score; empty if nobody scored. */
    fun winners(scores: Map<Long, Int>): List<Long> {
        val max = scores.values.maxOrNull() ?: return emptyList()
        if (max <= 0) return emptyList()
        return scores.filterValues { it == max }.keys.toList()
    }

    /** 3/2/1 placement points with ties sharing points. */
    fun placementPoints(values: Map<Long, Long>, higherIsBetter: Boolean): Map<Long, Int> {
        val asScore = values.mapValues { (_, v) -> if (higherIsBetter) v else -v }
        val ordered = asScore.entries.sortedByDescending { it.value }
        val out = mutableMapOf<Long, Int>()
        var rank = 0
        ordered.forEachIndexed { i, e ->
            if (i == 0 || ordered[i - 1].value != e.value) rank = i + 1
            out[e.key] = when (rank) { 1 -> 3; 2 -> 2; 3 -> 1; else -> 0 }
        }
        return out
    }
}

object VoteTally {
    fun count(targets: Collection<Long>): Map<Long, Int> = targets.groupingBy { it }.eachCount()

    /** All targets tied at the highest count. */
    fun top(counts: Map<Long, Int>): List<Long> {
        val max = counts.values.maxOrNull() ?: return emptyList()
        if (max <= 0) return emptyList()
        return counts.filterValues { it == max }.keys.sorted()
    }
}

/** Shuffled draw pile that never repeats an item until all have been drawn. */
@Serializable
data class Deck(val order: List<Long> = emptyList(), val cursor: Int = 0) {
    val isEmpty get() = order.isEmpty()

    fun draw(random: Random): Pair<Long?, Deck> {
        if (order.isEmpty()) return null to this
        if (cursor < order.size) return order[cursor] to copy(cursor = cursor + 1)
        // Exhausted: reshuffle, and avoid repeating the last item first.
        val last = order.last()
        var next = order.shuffled(random)
        if (next.size > 1 && next.first() == last) next = next.drop(1) + next.first()
        return next.first() to Deck(next, 1)
    }

    companion object {
        fun of(ids: List<Long>, random: Random) = Deck(ids.distinct().shuffled(random), 0)
    }
}

object TurnOrder {
    /** New shuffled order that does not start with [previousLast] (so nobody goes twice in a row). */
    fun next(ids: List<Long>, previousLast: Long?, random: Random): List<Long> {
        var order = ids.shuffled(random)
        if (order.size > 1 && order.first() == previousLast) order = order.drop(1) + order.first()
        return order
    }
}
