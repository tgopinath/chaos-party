package com.chaosparty.app.domain.rules

data class Stats(
    val totalParties: Int = 0,
    val gamesPlayed: Int = 0,
    val totalWins: Int = 0,
    val bestReactionMs: Long? = null,
    val highestScore: Int = 0,
    val truthsDone: Int = 0,
    val daresDone: Int = 0,
    val questionsAnswered: Int = 0,
    val marathonsCompleted: Int = 0,
)

data class AchievementDef(
    val id: String,
    val title: String,
    val description: String,
    val icon: String,
    val progress: (Stats) -> Pair<Int, Int>,
) {
    fun isUnlocked(stats: Stats) = progress(stats).let { (v, goal) -> v >= goal }
}

object Achievements {
    val all = listOf(
        AchievementDef("first_party", "First Party", "Start your first party.", "🎈") { it.totalParties to 1 },
        AchievementDef("first_victory", "First Victory", "Crown a winner in any game.", "🏆") { it.totalWins to 1 },
        AchievementDef("chaos_starter", "Chaos Starter", "Host 5 parties.", "🔥") { it.totalParties to 5 },
        AchievementDef("truth_master", "Truth Master", "Answer 25 truths.", "🗣️") { it.truthsDone to 25 },
        AchievementDef("dare_champion", "Dare Champion", "Complete 25 dares.", "😈") { it.daresDone to 25 },
        AchievementDef("speed_demon", "Speed Demon", "React in under 250 ms.", "⚡") { s ->
            (if ((s.bestReactionMs ?: Long.MAX_VALUE) < 250) 1 else 0) to 1
        },
        AchievementDef("question_master", "Question Master", "Play 100 voting questions.", "❓") { it.questionsAnswered to 100 },
        AchievementDef("party_legend", "Party Legend", "Host 25 parties.", "🦄") { it.totalParties to 25 },
        AchievementDef("games_100", "100 Games Played", "Finish 100 mini-games.", "💯") { it.gamesPlayed to 100 },
        AchievementDef("ultimate_champion", "Ultimate Chaos Champion", "Finish a Game Marathon.", "👑") { it.marathonsCompleted to 1 },
    )

    fun byId(id: String) = all.firstOrNull { it.id == id }

    /** Ids that [stats] qualifies for but are not in [alreadyUnlocked]. */
    fun newlyUnlocked(stats: Stats, alreadyUnlocked: Set<String>): List<AchievementDef> =
        all.filter { it.id !in alreadyUnlocked && it.isUnlocked(stats) }
}
