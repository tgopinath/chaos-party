package com.chaosparty.app.domain.engine.games

import com.chaosparty.app.domain.engine.*
import com.chaosparty.app.domain.model.GameId
import com.chaosparty.app.domain.model.PartySettings
import com.chaosparty.app.domain.model.Player
import com.chaosparty.app.domain.rules.ContentModerator
import kotlinx.serialization.Serializable
import java.text.Normalizer
import kotlin.random.Random

/** One answer on the voting screen: the truth, or a fake written by one or more players. */
@Serializable
data class BluffOption(val id: Int, val text: String, val authors: List<Long> = emptyList(), val isTruth: Boolean = false)

@Serializable
enum class BluffStep { WRITE, VOTE }

/** Why a fake answer was not accepted. */
enum class FakeCheck { OK, BLANK, TOO_LONG, MATCHES_TRUTH, BLOCKED }

/** Pure rules for Bluff Trivia: answer matching, option building and scoring. */
object BluffRules {
    const val TRUTH_POINTS = 2
    const val FOOL_POINTS = 1
    const val MAX_FAKE_LENGTH = 40
    /** Leading articles in the shipped Latin-script languages (English, Spanish, Portuguese, French, German). */
    private val articles = Regex("^(the|a|an|el|la|los|las|un|una|unos|unas|o|os|as|um|uma|le|les|l|une|des|der|die|das|ein|eine) ")

    /**
     * Case, accent, punctuation, spacing and leading-article insensitive form of an answer.
     * Accents are dropped only from Latin letters: in Indic scripts the vowel signs are combining marks that carry
     * meaning, so they are kept.
     */
    fun normalize(text: String): String {
        val noMarks = Normalizer.normalize(
            Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("(?<=\\p{IsLatin})\\p{Mn}+"), ""),
            Normalizer.Form.NFC,
        )
        val words = noMarks.lowercase().replace(Regex("[^\\p{L}\\p{M}\\p{N}]+"), " ").trim()
        return words.replace(articles, "")
    }

    /** Spacing doesn't matter either: "Shah Jahan" and "shahjahan" are the same answer. */
    fun key(text: String) = normalize(text).replace(" ", "")

    /** Prompt.alt holds "Answer|alternate|alternate". */
    fun truthOf(alt: String?): String = alt.orEmpty().split('|').first().trim()
    fun acceptedKeys(alt: String?): Set<String> = alt.orEmpty().split('|').map(::key).filter { it.isNotEmpty() }.toSet()

    fun checkFake(fake: String, accepted: Set<String>): FakeCheck {
        val t = fake.trim()
        return when {
            key(t).isEmpty() -> FakeCheck.BLANK
            t.length > MAX_FAKE_LENGTH -> FakeCheck.TOO_LONG
            key(t) in accepted -> FakeCheck.MATCHES_TRUTH
            ContentModerator.blockedWord(t) != null -> FakeCheck.BLOCKED
            else -> FakeCheck.OK
        }
    }

    /**
     * Merges identical fakes into one option credited to every author (so a duplicate doesn't give itself away),
     * adds the truth and shuffles. [fakes] is in writing order; the first writer's spelling is shown.
     */
    fun buildOptions(truth: String, fakes: List<Pair<Long, String>>, random: Random): List<BluffOption> {
        val grouped = LinkedHashMap<String, Pair<String, MutableList<Long>>>()
        fakes.forEach { (pid, text) -> grouped.getOrPut(key(text)) { text.trim() to mutableListOf() }.second += pid }
        val all = grouped.values.map { (text, authors) -> BluffOption(0, text, authors.toList()) } + BluffOption(0, truth, isTruth = true)
        return all.shuffled(random).mapIndexed { i, o -> o.copy(id = i) }
    }

    /** Picking the truth scores [TRUTH_POINTS]; every vote a fake attracts scores [FOOL_POINTS] for each of its authors. */
    fun score(players: List<Long>, options: List<BluffOption>, votes: Map<Long, Int>): Map<Long, Int> {
        val byId = options.associateBy { it.id }
        val points = players.associateWith { 0 }.toMutableMap()
        votes.forEach { (voter, optionId) ->
            val o = byId[optionId] ?: return@forEach
            if (o.isTruth) points[voter] = (points[voter] ?: 0) + TRUTH_POINTS
            else o.authors.filter { it != voter }.forEach { a -> points[a] = (points[a] ?: 0) + FOOL_POINTS }
        }
        return points
    }

    /** How many players picked each option. */
    fun tally(votes: Map<Long, Int>): Map<Int, Int> = votes.values.groupingBy { it }.eachCount()
}

@Serializable
data class BluffState(
    val core: EngineCore = EngineCore(),
    val deck: Deck = Deck(),
    val question: Prompt? = null,
    val step: BluffStep = BluffStep.WRITE,
    /** Player ids in this round's turn order (rotates each round so a different player writes first). */
    val order: List<Long> = emptyList(),
    val index: Int = 0,
    val handoff: Boolean = true,
    val fakes: Map<Long, String> = emptyMap(),
    val options: List<BluffOption> = emptyList(),
    val votes: Map<Long, Int> = emptyMap(),
) {
    val currentPlayer: Player? get() = core.player(order.getOrNull(index))
    val truth: String get() = BluffRules.truthOf(question?.alt)
    /** Options [playerId] may vote for: everything except answers they wrote. */
    fun choicesFor(playerId: Long) = options.filter { playerId !in it.authors }
}

class BluffTriviaEngine(
    private val players: List<Player>,
    private val settings: PartySettings,
    prompts: List<Prompt>,
    private val random: Random = Random.Default,
) : BaseGameEngine<BluffState>(BluffState(), BluffState.serializer()) {

    override val gameId = GameId.BLUFF_TRIVIA
    private val byId = prompts.filter { BluffRules.truthOf(it.alt).isNotBlank() }.associateBy { it.id }

    override fun coreOf(s: BluffState) = s.core
    override fun withCore(s: BluffState, core: EngineCore) = s.copy(core = core)

    override fun initializeGame() {
        require(players.size >= 2)
        set(
            BluffState(
                core = EngineCore(
                    phase = GamePhase.SETUP, players = players, totalRounds = settings.rounds,
                    skipLimit = settings.skipLimit, scores = players.associate { it.id to 0 },
                ),
                deck = Deck.of(byId.keys.toList(), random),
            )
        )
    }

    override fun startGame() {
        if (core.phase == GamePhase.SETUP || core.phase == GamePhase.READY) load(1)
    }

    private fun load(round: Int) = update { s ->
        val (id, deck) = s.deck.draw(random)
        val ids = s.core.players.map { it.id }
        val shift = if (ids.isEmpty()) 0 else (round - 1) % ids.size
        s.copy(
            core = s.core.copy(phase = GamePhase.WAITING_FOR_INPUT, round = round, turn = 0),
            deck = deck, question = id?.let(byId::get), step = BluffStep.WRITE,
            order = ids.drop(shift) + ids.take(shift), index = 0, handoff = true,
            fakes = emptyMap(), options = emptyList(), votes = emptyMap(),
        )
    }

    override fun getCurrentPlayer() = if (core.phase == GamePhase.WAITING_FOR_INPUT) current.currentPlayer else null

    fun acknowledgeHandoff() = update { it.copy(handoff = false) }

    private fun canAct(playerId: Long, step: BluffStep): Boolean {
        val s = current
        return accepting && s.core.phase == GamePhase.WAITING_FOR_INPUT && s.step == step && !s.handoff &&
            s.currentPlayer?.id == playerId
    }

    /** The current writer's fake answer. Anything but [FakeCheck.OK] leaves the turn open for another try. */
    fun submitFake(playerId: Long, text: String): FakeCheck {
        if (!canAct(playerId, BluffStep.WRITE)) return FakeCheck.BLANK
        val s = current
        val check = BluffRules.checkFake(text, BluffRules.acceptedKeys(s.question?.alt))
        if (check != FakeCheck.OK) return check
        val fakes = s.fakes + (playerId to text.trim())
        if (fakes.size < s.order.size) {
            set(s.copy(fakes = fakes, index = s.index + 1, handoff = true))
        } else {
            val written = s.order.mapNotNull { id -> fakes[id]?.let { id to it } }
            set(s.copy(fakes = fakes, step = BluffStep.VOTE, options = BluffRules.buildOptions(s.truth, written, random), index = 0, handoff = true))
        }
        return FakeCheck.OK
    }

    /** A vote: [answer] is the chosen option id. Players can't vote for an answer they wrote. */
    override fun submitAnswer(playerId: Long, answer: String): Boolean {
        if (!canAct(playerId, BluffStep.VOTE)) return false
        val s = current
        val option = answer.toIntOrNull()?.let { id -> s.options.firstOrNull { it.id == id } } ?: return false
        if (playerId in option.authors || playerId in s.votes) return false
        val votes = s.votes + (playerId to option.id)
        set(s.copy(votes = votes, index = s.index + 1, handoff = true))
        if (votes.size == s.order.size) reveal()
        return true
    }

    private fun reveal() {
        val s = current
        val points = BluffRules.score(s.order, s.options, s.votes)
        val byId = s.options.associateBy { it.id }
        val answers = s.order.associateWith { pid ->
            val picked = byId[s.votes[pid]]
            "bluff:" + (if (picked?.isTruth == true) "truth" else "fooled") + ":" + s.fakes[pid].orEmpty()
        }
        set(s.copy(core = s.core.copy(phase = GamePhase.REVEAL)))
        awardOnce(points, answers, "${s.question?.text} → ${s.truth}")
    }

    /** Skip a question everyone already knows — only before anyone has written a fake. */
    override fun skipTurn(): Boolean {
        val s = current
        if (!accepting || s.core.phase != GamePhase.WAITING_FOR_INPUT || s.step != BluffStep.WRITE || s.fakes.isNotEmpty()) return false
        if (!consumeSkip(GROUP_SKIP_KEY)) return false
        load(s.core.round); return true
    }

    override fun nextRound() {
        if (core.phase != GamePhase.REVEAL) return
        if (core.round >= core.totalRounds) endGame() else load(core.round + 1)
    }

    override fun resetGame() { initializeGame(); startGame() }
}
