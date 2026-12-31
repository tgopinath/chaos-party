package com.chaosparty.app.online.room

import java.text.Normalizer

/**
 * Nicknames for online rooms: 2–16 characters of letters (any script), digits, spaces, dots, dashes and underscores,
 * with at least one letter, and nothing on the block list (insults and slurs in English and Indian languages,
 * unsafe words, and impersonation such as "admin"). Leetspeak and spacing tricks ("1d10t", "i d i o t") are folded before matching.
 * The database rules repeat the length/character check and a shorter list (firebase/chaos-party.rules.jsonc).
 */
object Nickname {
    const val MIN = 2
    const val MAX = 16

    enum class Problem { TOO_SHORT, TOO_LONG, BAD_CHARACTERS, BLOCKED }

    /** Matched anywhere in the folded name (only words that never hide inside ordinary names). */
    private val blockedAnywhere = listOf(
        "fuck", "cunt", "bitch", "bastard", "asshole", "pussy", "whore", "slut", "porn", "nazi", "hitler", "nigg", "fagg",
        "retard", "idiot", "stupid", "moron", "motherf", "chutiya", "chutia", "madarchod", "behenchod", "bhenchod", "bhosd",
        "gandu", "harami", "thevidiya", "moderator",
    )
    /**
     * Matched only as a whole word: these hide inside ordinary names ("Kshitij" has "shit", "Draper" has "rape",
     * "Closer" has "loser", "Cassandra" has "ass").
     */
    private val blockedWords = setOf(
        "ass", "sex", "sexy", "dick", "shit", "rape", "loser", "dumb", "ugly", "fat", "kill", "killer", "die", "hate", "slave",
        "nude", "naked", "drunk", "weed", "murder", "suicide", "cocaine", "punda", "otha", "admin",
    )

    private val allowed = Regex("^[\\p{L}\\p{M}\\p{N} ._-]+$")
    private val leet = mapOf('0' to 'o', '1' to 'i', '3' to 'e', '4' to 'a', '5' to 's', '7' to 't', '8' to 'b', '@' to 'a', '$' to 's', '!' to 'i')

    fun clean(name: String) = name.trim().replace(Regex("\\s+"), " ")

    fun check(raw: String): Problem? {
        val n = clean(raw)
        return when {
            n.codePointCount(0, n.length) < MIN -> Problem.TOO_SHORT
            n.codePointCount(0, n.length) > MAX -> Problem.TOO_LONG
            !allowed.matches(n) || n.none { it.isLetter() } -> Problem.BAD_CHARACTERS
            isBlocked(n) -> Problem.BLOCKED
            else -> null
        }
    }

    fun isBlocked(name: String): Boolean {
        val lower = Normalizer.normalize(name.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        val folded = lower.map { leet[it] ?: it }.joinToString("")
        val squashed = folded.replace(Regex("[^\\p{L}\\p{N}]"), "")
        // Repeated letters collapse too ("fuuuck").
        val collapsed = squashed.replace(Regex("(.)\\1+"), "$1")
        if (blockedAnywhere.any { squashed.contains(it) || collapsed.contains(it.replace(Regex("(.)\\1+"), "$1")) }) return true
        val words = folded.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        return words.any { it in blockedWords }
    }
}
