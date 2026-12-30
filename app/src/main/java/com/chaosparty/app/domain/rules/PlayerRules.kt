package com.chaosparty.app.domain.rules

object PlayerRules {
    const val MAX_PLAYERS = 20
    const val MAX_NAME = 16

    fun clean(name: String) = name.trim().replace(Regex("\\s+"), " ")

    /** Why a player name is invalid. The UI localizes it via NameError.localMessage() (core/design/DomainText.kt). */
    enum class NameError(val english: String) { EMPTY("Enter a name"), TOO_LONG("Max $MAX_NAME characters"), DUPLICATE("Name already used") }

    /** Returns an error per index for invalid names (empty, too long, duplicates). */
    fun validateCodes(names: List<String>): Map<Int, NameError> {
        val errors = mutableMapOf<Int, NameError>()
        val seen = mutableMapOf<String, Int>()
        names.forEachIndexed { i, raw ->
            val n = clean(raw)
            when {
                n.isEmpty() -> errors[i] = NameError.EMPTY
                n.length > MAX_NAME -> errors[i] = NameError.TOO_LONG
                seen.containsKey(n.lowercase()) -> errors[i] = NameError.DUPLICATE
            }
            seen.putIfAbsent(n.lowercase(), i)
        }
        return errors
    }

    /** English messages per index; prefer [validateCodes] in UI so errors can be translated. */
    fun validate(names: List<String>): Map<Int, String> = validateCodes(names).mapValues { it.value.english }

    fun canAddMore(count: Int) = count < MAX_PLAYERS

    /** Picks a sample name not already used. */
    fun randomName(existing: List<String>, pool: List<String>, random: kotlin.random.Random = kotlin.random.Random): String {
        val used = existing.map { it.lowercase() }.toSet()
        return pool.filter { it.lowercase() !in used }.randomOrNull(random) ?: "Player ${existing.size + 1}"
    }
}
