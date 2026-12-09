package com.chaosparty.app.domain.engine.games

import com.chaosparty.app.domain.engine.*
import com.chaosparty.app.domain.model.GameId
import com.chaosparty.app.domain.model.PartySettings
import com.chaosparty.app.domain.model.Player
import com.chaosparty.app.domain.model.VotingMode
import kotlinx.serialization.Serializable
import kotlin.random.Random

@Serializable
data class VoteResult(val counts: Map<Long, Int>, val winners: List<Long>, val totalVotes: Int)

@Serializable
data class MostLikelyState(
    val core: EngineCore = EngineCore(),
    val deck: Deck = Deck(),
    val question: Prompt? = null,
    val votingMode: VotingMode = VotingMode.PASS_PHONE,
    val voterIndex: Int = 0,
    val handoff: Boolean = true,
    val votes: Map<Long, Long> = emptyMap(),
    val groupVotes: Map<Long, Int> = emptyMap(),
    val result: VoteResult? = null,
) {
    val currentVoter get() = core.players.getOrNull(voterIndex)
    val groupTotal get() = groupVotes.values.sum()
}

class MostLikelyEngine(
    private val players: List<Player>,
    private val settings: PartySettings,
    prompts: List<Prompt>,
    private val random: Random = Random.Default,
) : BaseGameEngine<MostLikelyState>(MostLikelyState(), MostLikelyState.serializer()) {

    override val gameId = GameId.MOST_LIKELY
    private val byId = prompts.associateBy { it.id }

    override fun coreOf(s: MostLikelyState) = s.core
    override fun withCore(s: MostLikelyState, core: EngineCore) = s.copy(core = core)

    override fun initializeGame() {
        require(players.size >= 2) { "Need at least 2 players" }
        set(
            MostLikelyState(
                core = EngineCore(
                    phase = GamePhase.SETUP, players = players,
                    totalRounds = settings.rounds, skipLimit = settings.skipLimit,
                    scores = players.associate { it.id to 0 },
                ),
                deck = Deck.of(byId.keys.toList(), random),
                votingMode = settings.votingMode,
            )
        )
    }

    override fun startGame() {
        if (core.phase != GamePhase.SETUP && core.phase != GamePhase.READY) return
        loadQuestion(round = 1)
    }

    private fun loadQuestion(round: Int) {
        update { s ->
            val (id, deck) = s.deck.draw(random)
            s.copy(
                core = s.core.copy(phase = GamePhase.WAITING_FOR_INPUT, round = round, turn = 0),
                deck = deck, question = id?.let(byId::get),
                voterIndex = 0, handoff = s.votingMode == VotingMode.PASS_PHONE,
                votes = emptyMap(), groupVotes = emptyMap(), result = null,
            )
        }
    }

    override fun getCurrentPlayer(): Player? =
        if (current.votingMode == VotingMode.PASS_PHONE && core.phase == GamePhase.WAITING_FOR_INPUT) current.currentVoter else null

    /** The named voter confirmed they hold the phone. */
    fun acknowledgeHandoff() = update { it.copy(handoff = false) }

    /** Pass-the-phone vote: [answer] is the voted player's id. */
    override fun submitAnswer(playerId: Long, answer: String): Boolean {
        val target = answer.toLongOrNull() ?: return false
        val s = current
        if (!accepting || s.core.phase != GamePhase.WAITING_FOR_INPUT || s.votingMode != VotingMode.PASS_PHONE) return false
        if (s.handoff || s.currentVoter?.id != playerId || playerId in s.votes) return false
        if (s.core.player(target) == null) return false
        val votes = s.votes + (playerId to target)
        val nextIndex = s.voterIndex + 1
        set(s.copy(votes = votes, voterIndex = nextIndex, handoff = true))
        if (votes.size == s.core.players.size) reveal()
        return true
    }

    /** Group vote: the manager adds/removes one vote for [targetId]. */
    fun adjustGroupVote(targetId: Long, delta: Int): Boolean {
        val s = current
        if (!accepting || s.core.phase != GamePhase.WAITING_FOR_INPUT || s.votingMode != VotingMode.GROUP) return false
        val now = s.groupVotes[targetId] ?: 0
        val next = now + delta
        if (next < 0 || (delta > 0 && s.groupTotal >= s.core.players.size)) return false
        set(s.copy(groupVotes = s.groupVotes + (targetId to next)))
        return true
    }

    fun finishGroupVote(): Boolean {
        val s = current
        if (s.votingMode != VotingMode.GROUP || s.core.phase != GamePhase.WAITING_FOR_INPUT || s.groupTotal == 0) return false
        reveal(); return true
    }

    private fun reveal() {
        val s = current
        val counts = if (s.votingMode == VotingMode.PASS_PHONE) VoteTally.count(s.votes.values) else s.groupVotes.filterValues { it > 0 }
        val winners = VoteTally.top(counts)
        val result = VoteResult(counts, winners, counts.values.sum())
        val points: Map<Long, Int>
        val answers: Map<Long, String>
        if (s.votingMode == VotingMode.PASS_PHONE) {
            // Reading the room: voters who picked a top-voted player score.
            points = s.votes.mapValues { (_, t) -> if (t in winners) 1 else 0 }
            answers = s.votes.mapValues { (_, t) -> "vote:$t" }
        } else {
            points = winners.associateWith { 1 }
            answers = counts.mapValues { (_, c) -> "votes:$c" }
        }
        val summary = (s.question?.text ?: "") + " → " + winners.joinToString { s.core.player(it)?.name ?: "?" }
        set(s.copy(core = s.core.copy(phase = GamePhase.REVEAL), result = result))
        awardOnce(points, answers, summary)
    }

    /** Skip the current question (uses a group skip). */
    override fun skipTurn(): Boolean {
        if (!accepting || core.phase != GamePhase.WAITING_FOR_INPUT) return false
        if (!consumeSkip(GROUP_SKIP_KEY)) return false
        loadQuestion(core.round)
        return true
    }

    override fun nextRound() {
        if (core.phase != GamePhase.REVEAL) return
        if (core.round >= core.totalRounds) endGame() else loadQuestion(core.round + 1)
    }

    override fun resetGame() { initializeGame(); startGame() }
}
