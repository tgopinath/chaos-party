package com.chaosparty.app.domain.model

enum class GameId(val id: String) {
    MOST_LIKELY("most_likely"),
    TRUTH_OR_DARE("truth_or_dare"),
    GUESS_PERSON("guess_person"),
    FASTEST_FINGER("fastest_finger"),
    WOULD_YOU_RATHER("would_you_rather"),
    BLUFF_TRIVIA("bluff_trivia");

    companion object {
        fun from(id: String): GameId = entries.first { it.id == id }
        fun fromOrNull(id: String?): GameId? = entries.firstOrNull { it.id == id }
    }
}

enum class LibraryCategory(val label: String) {
    ALL("All Games"), FAVORITES("Favorites"), FRIENDS("Friends"), COUPLES("Couples"), FAMILY("Family"),
    FUNNY("Funny"), PARTY_CHALLENGES("Party Challenges"), BRAIN("Brain Games"), QUICK("Quick Games"),
}

enum class GameType(val label: String) { VOTING("Voting"), CHALLENGE("Challenge"), GUESSING("Guessing"), SKILL("Skill") }

data class GameInfo(
    val id: GameId,
    val name: String,
    val tagline: String,
    val description: String,
    val howToPlay: List<String>,
    val emoji: String,
    val gradient: List<Long>,
    val minPlayers: Int,
    val maxPlayers: Int,
    val durationMinutes: Int,
    val type: GameType,
    val categories: Set<LibraryCategory>,
    val homeCategories: Set<String>,
    val isPremium: Boolean = false,
) {
    val playerLabel get() = if (minPlayers == 1) "1–$maxPlayers players" else "$minPlayers–$maxPlayers players"
}

object GameCatalog {
    val all: List<GameInfo> = listOf(
        GameInfo(
            id = GameId.MOST_LIKELY,
            name = "Who's Most Likely?",
            tagline = "Point fingers. Lovingly.",
            description = "Vote on which friend best fits each wild question, then reveal who the group picked.",
            howToPlay = listOf(
                "A question appears — like who is most likely to become famous.",
                "Everyone votes for a player, secretly or as a group.",
                "Votes stay hidden until the dramatic reveal.",
                "Voting with the majority earns a point.",
            ),
            emoji = "👉", gradient = listOf(0xFF8B5CF6, 0xFFFF4FA3),
            minPlayers = 3, maxPlayers = 20, durationMinutes = 15, type = GameType.VOTING,
            categories = setOf(LibraryCategory.FRIENDS, LibraryCategory.FUNNY, LibraryCategory.FAMILY, LibraryCategory.COUPLES),
            homeCategories = setOf("Funny", "Friendship", "Icebreakers", "Office", "Family"),
        ),
        GameInfo(
            id = GameId.TRUTH_OR_DARE,
            name = "Truth or Dare",
            tagline = "Spill it or do it.",
            description = "The classic, curated: 300+ safe truths and dares with categories you control.",
            howToPlay = listOf(
                "A random player is chosen.",
                "They pick TRUTH or DARE.",
                "Complete the challenge, then tap Done — or use a skip.",
                "Truths earn 1 point, dares earn 2.",
            ),
            emoji = "🔥", gradient = listOf(0xFFFF4FA3, 0xFFFF9F43),
            minPlayers = 2, maxPlayers = 20, durationMinutes = 20, type = GameType.CHALLENGE,
            categories = setOf(LibraryCategory.FRIENDS, LibraryCategory.COUPLES, LibraryCategory.PARTY_CHALLENGES, LibraryCategory.FUNNY),
            homeCategories = setOf("Crazy", "Challenge", "Couples", "Friendship"),
        ),
        GameInfo(
            id = GameId.GUESS_PERSON,
            name = "Guess the Person",
            tagline = "Who's hiding behind the clues?",
            description = "One player secretly picks clues about themselves. Everyone else guesses who it is.",
            howToPlay = listOf(
                "The phone goes privately to the secret player.",
                "They choose clues that are true about them.",
                "Clues are revealed one by one, then everyone guesses.",
                "Correct guesses score 2. The secret player scores for each correct guess — unless everyone gets it.",
            ),
            emoji = "🕵️", gradient = listOf(0xFF35D6E8, 0xFF8B5CF6),
            minPlayers = 3, maxPlayers = 20, durationMinutes = 15, type = GameType.GUESSING,
            categories = setOf(LibraryCategory.FRIENDS, LibraryCategory.FAMILY, LibraryCategory.BRAIN),
            homeCategories = setOf("Icebreakers", "Friendship", "Family", "Office"),
        ),
        GameInfo(
            id = GameId.FASTEST_FINGER,
            name = "Fastest Finger",
            tagline = "Reflexes on trial.",
            description = "Five reflex challenges: reaction test, tap race, number hunt, color reaction and memory tap.",
            howToPlay = listOf(
                "Players take turns on the same phone.",
                "Each round is a quick reflex challenge.",
                "Fastest (or most accurate) player earns 3 points, then 2, then 1.",
                "Works solo too — chase your best reaction time.",
            ),
            emoji = "⚡", gradient = listOf(0xFFFFD166, 0xFFFF9F43),
            minPlayers = 1, maxPlayers = 20, durationMinutes = 10, type = GameType.SKILL,
            categories = setOf(LibraryCategory.QUICK, LibraryCategory.BRAIN, LibraryCategory.PARTY_CHALLENGES, LibraryCategory.FAMILY),
            homeCategories = setOf("Challenge", "Family", "Office", "Crazy"),
        ),
        GameInfo(
            id = GameId.WOULD_YOU_RATHER,
            name = "Would You Rather?",
            tagline = "Impossible choices, instant debates.",
            description = "Two options, one choice. See how the group splits with live percentages.",
            howToPlay = listOf(
                "Two options appear.",
                "Everyone picks A or B — secretly or as a group.",
                "See the split as animated percentages.",
                "Picking the popular side earns a point.",
            ),
            emoji = "🤔", gradient = listOf(0xFF35D6E8, 0xFF4ADE80),
            minPlayers = 2, maxPlayers = 20, durationMinutes = 10, type = GameType.VOTING,
            categories = setOf(LibraryCategory.FRIENDS, LibraryCategory.COUPLES, LibraryCategory.FAMILY, LibraryCategory.QUICK, LibraryCategory.FUNNY),
            homeCategories = setOf("Funny", "Couples", "Icebreakers", "Family", "Office"),
        ),
        GameInfo(
            id = GameId.BLUFF_TRIVIA,
            name = "Bluff Trivia",
            tagline = "Fake it till they pick it.",
            description = "A real trivia question, everyone's fake answers, one truth. Find the truth and fool your friends.",
            howToPlay = listOf(
                "A real trivia question appears.",
                "Pass the phone: everyone secretly types a fake answer that sounds true.",
                "All the fakes and the real answer are shuffled together.",
                "Pass the phone again and pick the answer you think is real.",
                "Find the truth: +2. Each player your fake fools: +1.",
            ),
            emoji = "🎭", gradient = listOf(0xFF4ADE80, 0xFF8B5CF6),
            minPlayers = 3, maxPlayers = 8, durationMinutes = 20, type = GameType.GUESSING,
            categories = setOf(LibraryCategory.FRIENDS, LibraryCategory.FAMILY, LibraryCategory.BRAIN, LibraryCategory.FUNNY),
            homeCategories = setOf("Icebreakers", "Friendship", "Family", "Office"),
        ),
    )

    fun get(id: GameId) = all.first { it.id == id }
    fun get(id: String) = get(GameId.from(id))

    /** Games that can be played by [players] people. */
    fun playableWith(players: Int) = all.filter { players in it.minPlayers..it.maxPlayers }

    val homeCategories = listOf("Funny", "Crazy", "Friendship", "Couples", "Family", "Office", "Challenge", "Icebreakers")
}
