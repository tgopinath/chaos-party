package com.chaosparty.app.domain.engine.games

import com.chaosparty.app.domain.engine.*
import com.chaosparty.app.domain.model.Difficulty
import com.chaosparty.app.domain.model.GameId
import com.chaosparty.app.domain.model.PartySettings
import com.chaosparty.app.domain.model.Player
import kotlinx.serialization.Serializable
import kotlin.random.Random

@Serializable
enum class FingerMode(val label: String, val emoji: String, val higherIsBetter: Boolean, val instructions: String) {
    REACTION("Reaction Test", "🚦", false, "Wait for TAP NOW!, then tap as fast as you can. Tapping early is a false start."),
    TAP_RACE("Tap Race", "👆", true, "Tap as many times as you can in 10 seconds."),
    NUMBER("Number Challenge", "🔢", false, "Find and tap each target number. Wrong taps add a 1-second penalty."),
    COLOR("Color Reaction", "🎨", false, "Colors flash by. Tap only when the target color appears."),
    MEMORY("Memory Tap", "🧠", true, "Watch the tiles light up, then repeat the sequence."),
}

@Serializable
data class FingerChallenge(
    val mode: FingerMode,
    val delayMs: Long = 0,
    val durationMs: Long = 10_000,
    val grid: List<Int> = emptyList(),
    val targets: List<Int> = emptyList(),
    val colorSequence: List<Int> = emptyList(),
    val targetColor: Int = 0,
    val intervalMs: Long = 900,
    val gridSize: Int = 3,
    val memorySequence: List<Int> = emptyList(),
)

@Serializable
data class FastestFingerState(
    val core: EngineCore = EngineCore(),
    val fixedMode: FingerMode? = null,
    val mode: FingerMode = FingerMode.REACTION,
    val challenge: FingerChallenge? = null,
    val turnIndex: Int = 0,
    val results: Map<Long, Long> = emptyMap(),
    val failed: Set<Long> = emptySet(),
    val roundPoints: Map<Long, Int> = emptyMap(),
    val bestReactionMs: Long? = null,
) {
    val currentPlayer get() = core.players.getOrNull(turnIndex)
}

class FastestFingerEngine(
    private val players: List<Player>,
    private val settings: PartySettings,
    private val fixedMode: FingerMode? = null,
    private val random: Random = Random.Default,
) : BaseGameEngine<FastestFingerState>(FastestFingerState(), FastestFingerState.serializer()) {

    override val gameId = GameId.FASTEST_FINGER

    override fun coreOf(s: FastestFingerState) = s.core
    override fun withCore(s: FastestFingerState, core: EngineCore) = s.copy(core = core)

    override fun initializeGame() {
        require(players.isNotEmpty())
        set(
            FastestFingerState(
                core = EngineCore(
                    phase = GamePhase.SETUP, players = players, totalRounds = settings.rounds,
                    skipLimit = settings.skipLimit, scores = players.associate { it.id to 0 },
                ),
                fixedMode = fixedMode,
            )
        )
    }

    fun modeForRound(round: Int): FingerMode =
        current.fixedMode ?: FingerMode.entries[(round - 1).mod(FingerMode.entries.size)]

    override fun startGame() {
        if (core.phase == GamePhase.SETUP) startRound(1)
    }

    private fun startRound(round: Int) = update {
        it.copy(
            core = it.core.copy(phase = GamePhase.READY, round = round, turn = 0),
            mode = modeForRound(round), turnIndex = 0, results = emptyMap(), failed = emptySet(),
            roundPoints = emptyMap(), challenge = null,
        )
    }

    override fun getCurrentPlayer() = current.currentPlayer

    /** Current player starts their attempt; a fresh randomized challenge is generated. */
    fun startTurn(): FingerChallenge? {
        if (!accepting || core.phase != GamePhase.READY) return null
        val ch = generate(current.mode)
        update { it.copy(core = it.core.copy(phase = GamePhase.PLAYING), challenge = ch) }
        return ch
    }

    /** Abandon an attempt in progress (e.g. app went to background) so the player can retry. */
    fun restartTurn() {
        if (core.phase == GamePhase.PLAYING) update { it.copy(core = it.core.copy(phase = GamePhase.READY), challenge = null) }
    }

    fun generate(mode: FingerMode): FingerChallenge {
        val d = settings.difficulty
        return when (mode) {
            FingerMode.REACTION -> FingerChallenge(mode, delayMs = random.nextLong(1_500, 4_500))
            FingerMode.TAP_RACE -> FingerChallenge(mode, durationMs = 10_000)
            FingerMode.NUMBER -> {
                val size = when (d) { Difficulty.EASY -> 3; Difficulty.MEDIUM -> 4; Difficulty.HARD -> 5 }
                val max = when (d) { Difficulty.EASY -> 20; Difficulty.MEDIUM -> 60; Difficulty.HARD -> 99 }
                val grid = (1..max).shuffled(random).take(size * size)
                FingerChallenge(mode, grid = grid, gridSize = size, targets = grid.shuffled(random).take(5))
            }
            FingerMode.COLOR -> {
                val target = random.nextInt(COLOR_COUNT)
                val seq = MutableList(12) { (target + 1 + random.nextInt(COLOR_COUNT - 1)) % COLOR_COUNT }
                // Exactly three targets, never first, never back to back.
                val slots = (1 until seq.size).filter { it % 2 == 1 }.shuffled(random).take(3)
                slots.forEach { seq[it] = target }
                val interval = when (d) { Difficulty.EASY -> 1_100L; Difficulty.MEDIUM -> 850L; Difficulty.HARD -> 650L }
                FingerChallenge(mode, colorSequence = seq, targetColor = target, intervalMs = interval)
            }
            FingerMode.MEMORY -> {
                val side = if (d == Difficulty.HARD) 4 else 3
                val len = when (d) { Difficulty.EASY -> 4; Difficulty.MEDIUM -> 5; Difficulty.HARD -> 7 }
                val seq = mutableListOf<Int>()
                while (seq.size < len) {
                    val next = random.nextInt(side * side)
                    if (seq.lastOrNull() != next) seq += next
                }
                FingerChallenge(mode, gridSize = side, memorySequence = seq)
            }
        }
    }

    /**
     * [answer] is the measured value (ms, taps, or memory score) or "fail".
     * Each player can submit once per round.
     */
    override fun submitAnswer(playerId: Long, answer: String): Boolean {
        val s = current
        if (!accepting || s.core.phase != GamePhase.PLAYING || s.currentPlayer?.id != playerId) return false
        if (playerId in s.results || playerId in s.failed) return false
        val value = answer.toLongOrNull()
        val next = if (value == null || value < 0) s.copy(failed = s.failed + playerId)
        else s.copy(
            results = s.results + (playerId to value),
            bestReactionMs = if (s.mode == FingerMode.REACTION) minOf(value, s.bestReactionMs ?: Long.MAX_VALUE) else s.bestReactionMs,
        )
        val idx = s.turnIndex + 1
        if (idx >= s.core.players.size) {
            set(next.copy(turnIndex = idx))
            finishRound()
        } else {
            set(next.copy(turnIndex = idx, core = next.core.copy(phase = GamePhase.READY), challenge = null))
        }
        return true
    }

    private fun finishRound() {
        val s = current
        val points = Ranking.placementPoints(s.results, s.mode.higherIsBetter).toMutableMap()
        s.failed.forEach { points[it] = 0 }
        val answers = s.results.mapValues { (_, v) -> "${s.mode.name.lowercase()}:$v" } + s.failed.associateWith { "${s.mode.name.lowercase()}:fail" }
        set(s.copy(core = s.core.copy(phase = GamePhase.REVEAL), roundPoints = points, challenge = null))
        awardOnce(points, answers, s.mode.label)
    }

    /** Current player forfeits this attempt. */
    override fun skipTurn(): Boolean {
        val pid = current.currentPlayer?.id ?: return false
        if (!accepting || (core.phase != GamePhase.READY && core.phase != GamePhase.PLAYING) || !consumeSkip(pid)) return false
        if (core.phase == GamePhase.READY) update { it.copy(core = it.core.copy(phase = GamePhase.PLAYING)) }
        return submitAnswer(pid, "fail")
    }

    override fun nextRound() {
        if (core.phase != GamePhase.REVEAL) return
        if (core.round >= core.totalRounds) endGame() else startRound(core.round + 1)
    }

    override fun resetGame() { initializeGame(); startGame() }

    companion object {
        const val COLOR_COUNT = 5

        /** Memory score: correct taps dominate, faster time breaks ties. */
        fun memoryScore(correct: Int, timeMs: Long) = correct * 100_000L - timeMs.coerceIn(0, 99_999)
        fun memoryCorrect(score: Long) = (score + 99_999) / 100_000
    }
}
