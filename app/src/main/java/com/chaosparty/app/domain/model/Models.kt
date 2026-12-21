package com.chaosparty.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class Player(
    val id: Long,
    val name: String,
    val avatar: String = Avatars.all.first(),
    val color: Long = AvatarColors.all.first(),
)

object Avatars {
    val all = listOf("🦊", "🐼", "🐸", "🦄", "🐙", "🐯", "🐨", "🐵", "🦁", "🐧", "🐲", "👽", "🤖", "👻", "🎃", "🦖", "🐳", "🦉", "🐝", "🍕")
}

object AvatarColors {
    val all = listOf(0xFF8B5CF6, 0xFFFF4FA3, 0xFFFF9F43, 0xFFFFD166, 0xFF35D6E8, 0xFF4ADE80, 0xFFF87171, 0xFF60A5FA)
}

object SampleNames {
    val defaults = listOf("Alex", "Sam", "Jordan", "Taylor")
    val random = listOf(
        "Riley", "Casey", "Morgan", "Jamie", "Avery", "Quinn", "Parker", "Rowan", "Skyler", "Drew",
        "Kai", "Robin", "Emerson", "Reese", "Hayden", "Charlie", "Finley", "Sage", "Blake", "Remy",
        "Arjun", "Priya", "Mei", "Leo", "Zara", "Omar", "Nia", "Mateo", "Ivy", "Theo",
    )
}

enum class PartyType(val label: String, val emoji: String) {
    FRIENDS("Friends", "🎉"), COUPLES("Couples", "💞"), FAMILY("Family", "🏡"),
    COLLEGE("College", "🎓"), OFFICE("Office", "💼"), CUSTOM("Custom", "✨");

    /** Question packs that suit this party type. */
    val packs: Set<String>
        get() = when (this) {
            FRIENDS -> setOf("friendship", "funny", "crazy", "ultimate")
            COUPLES -> setOf("couples", "funny", "friendship", "ultimate")
            FAMILY -> setOf("family", "funny", "friendship")
            COLLEGE -> setOf("college", "funny", "crazy", "friendship", "ultimate")
            OFFICE -> setOf("office", "funny", "friendship")
            CUSTOM -> Packs.all.map { it.id }.toSet()
        }
}

enum class GameMode(val label: String, val description: String) {
    RANDOM("Random Game", "Let chaos pick for you"),
    CHOOSE("Choose Game", "Pick exactly what to play"),
    MARATHON("Game Marathon", "Several games, one champion"),
}

enum class Difficulty(val label: String) { EASY("Easy"), MEDIUM("Medium"), HARD("Hard") }

enum class VotingMode(val label: String, val description: String) {
    PASS_PHONE("Pass the phone", "Everyone votes secretly"),
    GROUP("Group vote", "One player records the group's votes"),
}

@Serializable
data class PartySettings(
    val rounds: Int = 5,
    val soundEffects: Boolean = true,
    val timerEnabled: Boolean = true,
    val timerSeconds: Int = 30,
    val difficulty: Difficulty = Difficulty.MEDIUM,
    val skipLimit: Int = 3,
    val scoreTracking: Boolean = true,
    val votingMode: VotingMode = VotingMode.PASS_PHONE,
    val privacyCountdown: Int = 3,
    val wheelEnabled: Boolean = true,
    /** Audience tier: filters every pack and mode. Kids-safe by default. */
    val ageTier: AgeTier = AgeTier.DEFAULT,
    val disabledCategories: Set<String> = emptySet(),
    val packs: Set<String> = emptySet(),
) {
    companion object {
        const val MIN_ROUNDS = 1
        const val MAX_ROUNDS = 20
    }
}

@Serializable
data class MarathonPlan(val games: List<String>, val index: Int = 0) {
    val isFinished get() = index >= games.size
    val current: String? get() = games.getOrNull(index)
}

data class Question(
    val id: Long,
    val gameId: String,
    val packId: String,
    val category: String,
    val content: String,
    val alt: String? = null,
    val difficulty: String = "medium",
    val rating: String = "kids",
    val isPremium: Boolean = false,
    val isCustom: Boolean = false,
)

/** [themed] packs are opt-in decks picked per party (Party setup → Themed decks); the rest follow the party type. */
data class QuestionPack(val id: String, val name: String, val emoji: String, val isPremium: Boolean, val themed: Boolean = false)

object Packs {
    val all = listOf(
        QuestionPack("friendship", "Friendship Pack", "🤝", false),
        QuestionPack("funny", "Funny Pack", "😂", false),
        QuestionPack("crazy", "Crazy Pack", "🤪", false),
        QuestionPack("couples", "Couples Pack", "💞", false),
        QuestionPack("family", "Family Pack", "🏡", false),
        QuestionPack("college", "College Pack", "🎓", false),
        QuestionPack("office", "Office Pack", "💼", false),
        QuestionPack("ultimate", "Ultimate Party Pack", "👑", true),
        QuestionPack("custom", "My Questions", "✍️", false),
        // Themed decks (English only for now).
        QuestionPack("cricket", "Cricket", "🏏", false, themed = true),
        QuestionPack("bollywood", "Bollywood", "🎬", false, themed = true),
        QuestionPack("desi_food", "Desi Food", "🍛", false, themed = true),
        QuestionPack("school", "School Days", "🎒", false, themed = true),
        QuestionPack("wedding", "Shaadi Season", "💐", false, themed = true),
        QuestionPack("road_trip", "Road Trips", "🚗", false, themed = true),
        QuestionPack("festivals", "Festivals", "🪔", false, themed = true),
    )
    val themed get() = all.filter { it.themed }
    fun byId(id: String) = all.firstOrNull { it.id == id }
}

data class PartySession(
    val id: Long,
    val name: String,
    val type: PartyType,
    val startedAt: Long,
    val endedAt: Long?,
    val totalGames: Int,
    val status: String,
    val settings: PartySettings,
    val marathon: MarathonPlan?,
) {
    val isActive get() = status == STATUS_ACTIVE
    companion object {
        const val STATUS_ACTIVE = "ACTIVE"
        const val STATUS_ENDED = "ENDED"
    }
}

data class PlayerStanding(
    val player: Player,
    val totalScore: Int,
    val gamesPlayed: Int,
    val wins: Int,
    val rank: Int,
)
