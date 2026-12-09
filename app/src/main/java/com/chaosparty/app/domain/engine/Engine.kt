package com.chaosparty.app.domain.engine

import com.chaosparty.app.domain.model.GameId
import com.chaosparty.app.domain.model.Player
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class GamePhase { IDLE, SETUP, READY, COUNTDOWN, PLAYING, WAITING_FOR_INPUT, REVEAL, ROUND_COMPLETED, GAME_COMPLETED }

/** One scored event (a voting round, a Truth-or-Dare turn, a reflex round...). */
@Serializable
data class RoundRecord(
    val seq: Int,
    val round: Int,
    val turn: Int,
    val points: Map<Long, Int>,
    val answers: Map<Long, String>,
    val summary: String,
)

/** Content item handed to an engine. Only ids live in saved state; text is re-supplied on restore. */
@Serializable
data class Prompt(
    val id: Long,
    val text: String,
    val alt: String? = null,
    val category: String = "",
    val type: String = "",
    val difficulty: String = "medium",
)

@Serializable
data class EngineCore(
    val phase: GamePhase = GamePhase.IDLE,
    val round: Int = 0,
    val turn: Int = 0,
    val totalRounds: Int = 0,
    val players: List<Player> = emptyList(),
    val scores: Map<Long, Int> = emptyMap(),
    val paused: Boolean = false,
    val skipLimit: Int = 3,
    val skipsUsed: Map<Long, Int> = emptyMap(),
    val log: List<RoundRecord> = emptyList(),
) {
    fun player(id: Long?) = players.firstOrNull { it.id == id }
    val isOver get() = phase == GamePhase.GAME_COMPLETED
}

/** The common contract every mini-game follows. */
interface GameEngine {
    val gameId: GameId
    fun initializeGame()
    fun startGame()
    fun getCurrentPlayer(): Player?
    fun getCurrentRound(): Int
    fun submitAnswer(playerId: Long, answer: String): Boolean
    fun calculateScore(): Map<Long, Int>
    fun skipTurn(): Boolean
    fun nextRound()
    fun pauseGame()
    fun resumeGame()
    fun endGame()
    fun resetGame()
}

val EngineJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; allowStructuredMapKeys = true }

/** Key used for group-wide skips (e.g. skipping a voting question). */
const val GROUP_SKIP_KEY = 0L

abstract class BaseGameEngine<S : Any>(
    initial: S,
    private val serializer: KSerializer<S>,
) : GameEngine {
    private val _state = MutableStateFlow(initial)
    val state: StateFlow<S> = _state.asStateFlow()
    protected val current: S get() = _state.value

    protected abstract fun coreOf(s: S): EngineCore
    protected abstract fun withCore(s: S, core: EngineCore): S

    val core: EngineCore get() = coreOf(current)

    protected fun set(s: S) { _state.value = s }
    protected fun update(f: (S) -> S) = _state.update(f)
    protected fun updateCore(f: (EngineCore) -> EngineCore) = _state.update { withCore(it, f(coreOf(it))) }

    override fun getCurrentRound() = core.round
    override fun calculateScore(): Map<Long, Int> = core.players.associate { it.id to (core.scores[it.id] ?: 0) }
    override fun pauseGame() { if (!core.isOver) updateCore { it.copy(paused = true) } }
    override fun resumeGame() = updateCore { it.copy(paused = false) }
    override fun endGame() = updateCore { it.copy(phase = GamePhase.GAME_COMPLETED, paused = false) }

    /** Interactions are ignored while paused or finished. */
    protected val accepting get() = !core.paused && !core.isOver

    /**
     * Records points for the current (round, turn) exactly once.
     * Returns false if this round/turn was already scored — protects against double taps.
     */
    protected fun awardOnce(points: Map<Long, Int>, answers: Map<Long, String>, summary: String): Boolean {
        var awarded = false
        updateCore { c ->
            if (c.log.any { it.round == c.round && it.turn == c.turn }) c
            else {
                awarded = true
                val merged = c.scores.toMutableMap()
                points.forEach { (id, p) -> merged[id] = (merged[id] ?: 0) + p }
                c.copy(scores = merged, log = c.log + RoundRecord(c.log.size + 1, c.round, c.turn, points, answers, summary))
            }
        }
        return awarded
    }

    fun skipsLeft(key: Long): Int = (core.skipLimit - (core.skipsUsed[key] ?: 0)).coerceAtLeast(0)

    protected fun consumeSkip(key: Long): Boolean {
        if (skipsLeft(key) <= 0) return false
        updateCore { it.copy(skipsUsed = it.skipsUsed + (key to ((it.skipsUsed[key] ?: 0) + 1))) }
        return true
    }

    fun snapshot(): String = EngineJson.encodeToString(serializer, current)

    fun restore(snapshot: String): Boolean = runCatching {
        set(EngineJson.decodeFromString(serializer, snapshot))
    }.isSuccess

    fun standings(): List<Pair<Player, Int>> = core.players
        .map { it to (core.scores[it.id] ?: 0) }
        .sortedByDescending { it.second }
}
