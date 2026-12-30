package com.chaosparty.app.domain.rules

/**
 * Lightweight on-device moderation for user-written prompts, clues and wheel options.
 * Blocks unsafe themes (violence, self-harm, drugs, sexual content, hate) and junk input.
 */
object ContentModerator {
    sealed interface Result {
        data object Ok : Result
        /**
         * [reason] is an English fallback. The UI localizes via [kind] (and [word] for [Kind.BLOCKED_WORD]) —
         * see ContentModerator.Result.Rejected.localReason() in core/design/DomainText.kt.
         */
        data class Rejected(val reason: String, val kind: Kind = Kind.BLOCKED_WORD, val word: String? = null) : Result
    }

    /** Why a text was rejected. */
    enum class Kind { TOO_SHORT, TOO_LONG, NO_LETTERS, BLOCKED_WORD }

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
        if (t.length < MIN_LENGTH) return Result.Rejected("Too short — write at least $MIN_LENGTH characters.", Kind.TOO_SHORT)
        if (t.length > MAX_LENGTH) return Result.Rejected("Keep it under $MAX_LENGTH characters.", Kind.TOO_LONG)
        if (t.none { it.isLetter() }) return Result.Rejected("Use some words, not just symbols.", Kind.NO_LETTERS)
        val hit = blockedWord(t)
        if (hit != null) return Result.Rejected("Let's keep it safe and friendly — \"$hit\" isn't allowed.", Kind.BLOCKED_WORD, hit)
        return Result.Ok
    }

    /** The first blocked word in [text], ignoring length rules (used for short inputs like bluff answers). */
    fun blockedWord(text: String): String? {
        val lower = text.lowercase()
        return blocked.firstOrNull { word -> Regex("\\b${Regex.escape(word)}(s|es|ed|d|ing|er|ers)?\\b").containsMatchIn(lower) }
    }

    fun isSafe(text: String) = check(text) is Result.Ok
}
