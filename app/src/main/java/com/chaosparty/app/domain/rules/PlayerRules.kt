package com.chaosparty.app.domain.rules

object PlayerRules {
    const val MAX_PLAYERS = 20
    const val MAX_NAME = 16

    fun clean(name: String) = name.trim().replace(Regex("\\s+"), " ")

    /** Returns an error per index for invalid names (empty, too long, duplicates). */
    fun validate(names: List<String>): Map<Int, String> {
        val errors = mutableMapOf<Int, String>()
        val seen = mutableMapOf<String, Int>()
        names.forEachIndexed { i, raw ->
            val n = clean(raw)
            when {
                n.isEmpty() -> errors[i] = "Enter a name"
                n.length > MAX_NAME -> errors[i] = "Max $MAX_NAME characters"
                seen.containsKey(n.lowercase()) -> errors[i] = "Name already used"
            }
            seen.putIfAbsent(n.lowercase(), i)
        }
        return errors
    }

    fun canAddMore(count: Int) = count < MAX_PLAYERS

    /** Picks a sample name not already used. */
    fun randomName(existing: List<String>, pool: List<String>, random: kotlin.random.Random = kotlin.random.Random): String {
        val used = existing.map { it.lowercase() }.toSet()
        return pool.filter { it.lowercase() !in used }.randomOrNull(random) ?: "Player ${existing.size + 1}"
    }
}
