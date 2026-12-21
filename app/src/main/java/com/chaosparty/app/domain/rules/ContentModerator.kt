package com.chaosparty.app.domain.rules

/**
 * Lightweight on-device moderation for user-written prompts, clues and wheel options.
 * Blocks unsafe themes (violence, self-harm, drugs, sexual content, hate) and junk input.
 */
object ContentModerator {
    sealed interface Result {
        data object Ok : Result
        data class Rejected(val reason: String) : Result
    }

    private val blocked = listOf(
        "kill", "murder", "suicide", "self harm", "self-harm", "cut yourself", "weapon", "gun", "knife", "bomb",
        "drug", "cocaine", "weed", "meth", "vape", "drunk", "shots", "alcohol", "beer", "vodka",
        "naked", "nude", "sex", "porn", "kiss", "grope",
        "rob", "shoplift", "vandal", "racist", "slur", "punch", "slap", "choke", "burn yourself",
        "hurt", "blood", "starve",
    )

    const val MIN_LENGTH = 4
    const val MAX_LENGTH = 160

    fun check(text: String): Result {
        val t = text.trim()
        if (t.length < MIN_LENGTH) return Result.Rejected("Too short — write at least $MIN_LENGTH characters.")
        if (t.length > MAX_LENGTH) return Result.Rejected("Keep it under $MAX_LENGTH characters.")
        if (t.none { it.isLetter() }) return Result.Rejected("Use some words, not just symbols.")
        val hit = blockedWord(t)
        if (hit != null) return Result.Rejected("Let's keep it safe and friendly — \"$hit\" isn't allowed.")
        return Result.Ok
    }

    /** The first blocked word in [text], ignoring length rules (used for short inputs like bluff answers). */
    fun blockedWord(text: String): String? {
        val lower = text.lowercase()
        return blocked.firstOrNull { word -> Regex("\\b${Regex.escape(word)}(s|es|ed|d|ing|er|ers)?\\b").containsMatchIn(lower) }
    }

    fun isSafe(text: String) = check(text) is Result.Ok
}
