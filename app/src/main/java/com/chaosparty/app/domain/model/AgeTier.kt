package com.chaosparty.app.domain.model

import kotlinx.serialization.Serializable

/**
 * Audience tier for every prompt, pack and mode. Content is tagged with a rating
 * ("kids", "teen" or "adult"); a tier shows its own rating and everything below it.
 * Unknown ratings are treated as adult, so a mistagged prompt can never leak down.
 */
@Serializable
enum class AgeTier(val rating: String, val rank: Int) {
    KIDS("kids", 0), TEENS("teen", 1), ADULTS("adult", 2);

    fun allows(rating: String): Boolean = rankOf(rating) <= rank

    companion object {
        val DEFAULT = KIDS
        val ratings = entries.map { it.rating }.toSet()

        fun rankOf(rating: String): Int = when (rating) {
            "kids", "everyone" -> 0 // "everyone" is the v1 tag, migrated to "kids"
            "teen" -> 1
            else -> 2
        }

        fun fromName(name: String?): AgeTier = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/**
 * Wording that must never appear below a given tier. Bundled packs are checked against these
 * lists by a unit test, so a romance prompt tagged "kids" or an adult prompt tagged "teen" fails the build.
 */
object AgeTierRules {
    /** Romance, dating and morbid themes: teen or adult only. */
    val notForKids: List<Regex> = listOf(
        "\\bcrush(es)?\\b", "\\b(first|perfect|surprise|best|a|romantic) date\\b", "\\bdating\\b", "\\bromantic\\b", "\\bromance\\b",
        "\\blove letter\\b", "\\bi love you\\b", "\\bsoulmate\\b", "\\bboyfriend\\b", "\\bgirlfriend\\b", "\\b(your|my|a) partner\\b",
        "\\bpartner's\\b", "\\bmarri(ed|age)\\b", "\\bmarry\\b", "\\bwedding vows\\b", "\\banniversary\\b", "\\bex\\b", "\\battractive\\b",
        "\\bflirt", "\\bask(ed)? (you|someone|them) out\\b", "\\bpick-up line\\b", "\\badmirer\\b", "\\brelationship\\b",
        "\\blove at first sight\\b", "\\blove language\\b", "\\bsomeone special\\b", "\\bgreen flag\\b", "\\bjealous\\b",
        "\\bhow you will die\\b", "\\btalk to the dead\\b", "\\bdealbreaker\\b",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    /** Grown-up life themes: adult only. */
    val notForTeens: List<Regex> = listOf(
        "\\bhangover\\b", "\\bwine\\b", "\\bcocktails?\\b", "\\bnightclubs?\\b", "\\bpubs?\\b", "\\btipsy\\b", "\\bdating apps?\\b",
        "\\bswipe right\\b", "\\bin-laws?\\b", "\\b(mother|father)-in-law\\b", "\\bhoneymoon\\b", "\\bdivorce", "\\bmortgage\\b",
        "\\bhome loan\\b", "\\bincome tax\\b", "\\bsalary hike\\b", "\\bcalled in sick\\b", "\\bflirted\\b", "\\blife partner\\b",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    /** Lowest tier this wording is acceptable for. */
    fun minimumTier(text: String): AgeTier = when {
        notForTeens.any { it.containsMatchIn(text) } -> AgeTier.ADULTS
        notForKids.any { it.containsMatchIn(text) } -> AgeTier.TEENS
        else -> AgeTier.KIDS
    }
}
