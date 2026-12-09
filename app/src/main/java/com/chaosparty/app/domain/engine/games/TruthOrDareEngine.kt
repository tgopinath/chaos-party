package com.chaosparty.app.domain.engine.games

import com.chaosparty.app.domain.engine.*
import com.chaosparty.app.domain.model.GameId
import com.chaosparty.app.domain.model.PartySettings
import com.chaosparty.app.domain.model.Player
import com.chaosparty.app.domain.model.VotingMode
import kotlinx.serialization.Serializable
import kotlin.random.Random

@Serializable
data class TruthOrDareState(
    val core: EngineCore = EngineCore(),
    val order: List<Long> = emptyList(),
    val turnIndex: Int = 0,
    val choice: String? = null,
    val prompt: Prompt? = null,
    val truthDeck: Deck = Deck(),
    val dareDeck: Deck = Deck(),
    val privateMode: Boolean = false,
    val revealed: Boolean = true,
    val lastOutcome: String? = null,
) {
    val currentPlayerId get() = order.getOrNull(turnIndex)
}

class TruthOrDareEngine(
    private val players: List<Player>,
    private val settings: PartySettings,
    prompts: List<Prompt>,
    private val random: Random = Random.Default,
) : BaseGameEngine<TruthOrDareState>(TruthOrDareState(), TruthOrDareState.serializer()) {

    override val gameId = GameId.TRUTH_OR_DARE
    private val byId = prompts.associateBy { it.id }
    private val truths = prompts.filter { it.type == TRUTH }.map { it.id }
    private val dares = prompts.filter { it.type == DARE }.map { it.id }

    override fun coreOf(s: TruthOrDareState) = s.core
    override fun withCore(s: TruthOrDareState, core: EngineCore) = s.copy(core = core)

    override fun initializeGame() {
        require(players.isNotEmpty())
        set(
            TruthOrDareState(
                core = EngineCore(
                    phase = GamePhase.SETUP, players = players, totalRounds = settings.rounds,
                    skipLimit = settings.skipLimit, scores = players.associate { it.id to 0 },
                ),
                truthDeck = Deck.of(truths, random), dareDeck = Deck.of(dares, random),
                privateMode = settings.votingMode == VotingMode.PASS_PHONE,
            )
        )
    }

    override fun startGame() {
        if (core.phase != GamePhase.SETUP) return
        update {
            it.copy(
                core = it.core.copy(phase = GamePhase.READY, round = 1, turn = 1),
                order = TurnOrder.next(players.map(Player::id), null, random), turnIndex = 0,
            )
        }
    }

    override fun getCurrentPlayer(): Player? = core.player(current.currentPlayerId)

    /** The chosen player is ready to pick. */
    fun beginTurn() {
        if (accepting && core.phase == GamePhase.READY) updateCore { it.copy(phase = GamePhase.WAITING_FOR_INPUT) }
    }

    fun choose(type: String): Boolean {
        val s = current
        if (!accepting || s.core.phase != GamePhase.WAITING_FOR_INPUT || (type != TRUTH && type != DARE)) return false
        val (id, deck) = (if (type == TRUTH) s.truthDeck else s.dareDeck).draw(random)
        val prompt = id?.let(byId::get) ?: return false
        set(
            (if (type == TRUTH) s.copy(truthDeck = deck) else s.copy(dareDeck = deck)).copy(
                core = s.core.copy(phase = GamePhase.PLAYING), choice = type, prompt = prompt,
                revealed = !s.privateMode,
            )
        )
        return true
    }

    fun revealPrompt() = update { it.copy(revealed = true) }

    /** [answer] is "done". */
    override fun submitAnswer(playerId: Long, answer: String): Boolean {
        val s = current
        if (!accepting || s.core.phase != GamePhase.PLAYING || s.currentPlayerId != playerId || answer != "done") return false
        val choice = s.choice ?: return false
        val pts = if (choice == DARE) 2 else 1
        set(s.copy(core = s.core.copy(phase = GamePhase.ROUND_COMPLETED), lastOutcome = "done"))
        return awardOnce(mapOf(playerId to pts), mapOf(playerId to "$choice:done"), "${core.player(playerId)?.name}: ${s.prompt?.text}")
    }

    override fun skipTurn(): Boolean {
        val s = current
        val pid = s.currentPlayerId ?: return false
        if (!accepting || s.core.phase != GamePhase.PLAYING || !consumeSkip(pid)) return false
        update { it.copy(core = it.core.copy(phase = GamePhase.ROUND_COMPLETED), lastOutcome = "skip") }
        awardOnce(mapOf(pid to 0), mapOf(pid to "${s.choice}:skip"), "${core.player(pid)?.name} skipped")
        return true
    }

    override fun nextRound() {
        val s = current
        if (s.core.phase != GamePhase.ROUND_COMPLETED) return
        if (s.turnIndex + 1 < s.order.size) {
            set(s.copy(core = s.core.copy(phase = GamePhase.READY, turn = s.core.turn + 1), turnIndex = s.turnIndex + 1, choice = null, prompt = null, lastOutcome = null))
        } else if (s.core.round >= s.core.totalRounds) {
            endGame()
        } else {
            set(
                s.copy(
                    core = s.core.copy(phase = GamePhase.READY, round = s.core.round + 1, turn = 1),
                    order = TurnOrder.next(players.map(Player::id), s.order.lastOrNull(), random),
                    turnIndex = 0, choice = null, prompt = null, lastOutcome = null,
                )
            )
        }
    }

    override fun resetGame() { initializeGame(); startGame() }

    companion object {
        const val TRUTH = "truth"
        const val DARE = "dare"
    }
}
