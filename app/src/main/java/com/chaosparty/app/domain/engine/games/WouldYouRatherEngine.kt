package com.chaosparty.app.domain.engine.games

import com.chaosparty.app.domain.engine.*
import com.chaosparty.app.domain.model.GameId
import com.chaosparty.app.domain.model.PartySettings
import com.chaosparty.app.domain.model.Player
import com.chaosparty.app.domain.model.VotingMode
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt
import kotlin.random.Random

@Serializable
data class SplitResult(val a: Int, val b: Int) {
    val total get() = a + b
    val percentA get() = if (total == 0) 0 else (a * 100.0 / total).roundToInt()
    val percentB get() = if (total == 0) 0 else 100 - percentA
    /** "A", "B" or null when tied. */
    val popular get() = when { a > b -> "A"; b > a -> "B"; else -> null }
}

@Serializable
data class WouldYouRatherState(
    val core: EngineCore = EngineCore(),
    val deck: Deck = Deck(),
    val question: Prompt? = null,
    val votingMode: VotingMode = VotingMode.PASS_PHONE,
    val voterIndex: Int = 0,
    val handoff: Boolean = true,
    val votes: Map<Long, String> = emptyMap(),
    val groupA: Int = 0,
    val groupB: Int = 0,
    val result: SplitResult? = null,
) {
    val currentVoter get() = core.players.getOrNull(voterIndex)
}

class WouldYouRatherEngine(
    private val players: List<Player>,
    private val settings: PartySettings,
    prompts: List<Prompt>,
    private val random: Random = Random.Default,
) : BaseGameEngine<WouldYouRatherState>(WouldYouRatherState(), WouldYouRatherState.serializer()) {

    override val gameId = GameId.WOULD_YOU_RATHER
    private val byId = prompts.associateBy { it.id }

    override fun coreOf(s: WouldYouRatherState) = s.core
    override fun withCore(s: WouldYouRatherState, core: EngineCore) = s.copy(core = core)

    override fun initializeGame() {
        require(players.isNotEmpty())
        set(
            WouldYouRatherState(
                core = EngineCore(
                    phase = GamePhase.SETUP, players = players, totalRounds = settings.rounds,
                    skipLimit = settings.skipLimit, scores = players.associate { it.id to 0 },
                ),
                deck = Deck.of(byId.keys.toList(), random), votingMode = settings.votingMode,
            )
        )
    }

    override fun startGame() {
        if (core.phase == GamePhase.SETUP || core.phase == GamePhase.READY) load(1)
    }

    private fun load(round: Int) = update { s ->
        val (id, deck) = s.deck.draw(random)
        s.copy(
            core = s.core.copy(phase = GamePhase.WAITING_FOR_INPUT, round = round, turn = 0),
            deck = deck, question = id?.let(byId::get), voterIndex = 0,
            handoff = s.votingMode == VotingMode.PASS_PHONE, votes = emptyMap(), groupA = 0, groupB = 0, result = null,
        )
    }

    override fun getCurrentPlayer() =
        if (current.votingMode == VotingMode.PASS_PHONE && core.phase == GamePhase.WAITING_FOR_INPUT) current.currentVoter else null

    fun acknowledgeHandoff() = update { it.copy(handoff = false) }

    /** [answer] is "A" or "B". */
    override fun submitAnswer(playerId: Long, answer: String): Boolean {
        val s = current
        if (answer != "A" && answer != "B") return false
        if (!accepting || s.core.phase != GamePhase.WAITING_FOR_INPUT || s.votingMode != VotingMode.PASS_PHONE) return false
        if (s.handoff || s.currentVoter?.id != playerId || playerId in s.votes) return false
        val votes = s.votes + (playerId to answer)
        set(s.copy(votes = votes, voterIndex = s.voterIndex + 1, handoff = true))
        if (votes.size == s.core.players.size) reveal()
        return true
    }

    fun adjustGroup(option: String, delta: Int): Boolean {
        val s = current
        if (!accepting || s.votingMode != VotingMode.GROUP || s.core.phase != GamePhase.WAITING_FOR_INPUT) return false
        val total = s.groupA + s.groupB
        if (delta > 0 && total >= s.core.players.size) return false
        val next = if (option == "A") s.copy(groupA = s.groupA + delta) else s.copy(groupB = s.groupB + delta)
        if (next.groupA < 0 || next.groupB < 0) return false
        set(next); return true
    }

    fun finishGroupVote(): Boolean {
        val s = current
        if (s.votingMode != VotingMode.GROUP || s.core.phase != GamePhase.WAITING_FOR_INPUT || s.groupA + s.groupB == 0) return false
        reveal(); return true
    }

    private fun reveal() {
        val s = current
        val split = if (s.votingMode == VotingMode.PASS_PHONE)
            SplitResult(s.votes.values.count { it == "A" }, s.votes.values.count { it == "B" })
        else SplitResult(s.groupA, s.groupB)
        val popular = split.popular
        val points = s.votes.mapValues { (_, v) -> if (popular != null && v == popular) 1 else 0 }
        val answers = s.votes.mapValues { (_, v) -> "choice:$v" }
        set(s.copy(core = s.core.copy(phase = GamePhase.REVEAL), result = split))
        awardOnce(points, answers, "${s.question?.text} (${split.percentA}%) vs ${s.question?.alt} (${split.percentB}%)")
    }

    override fun skipTurn(): Boolean {
        if (!accepting || core.phase != GamePhase.WAITING_FOR_INPUT) return false
        if (!consumeSkip(GROUP_SKIP_KEY)) return false
        load(core.round); return true
    }

    override fun nextRound() {
        if (core.phase != GamePhase.REVEAL) return
        if (core.round >= core.totalRounds) endGame() else load(core.round + 1)
    }

    override fun resetGame() { initializeGame(); startGame() }
}
