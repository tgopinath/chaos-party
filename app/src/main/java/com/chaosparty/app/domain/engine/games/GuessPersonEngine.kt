package com.chaosparty.app.domain.engine.games

import com.chaosparty.app.domain.engine.*
import com.chaosparty.app.domain.model.Difficulty
import com.chaosparty.app.domain.model.GameId
import com.chaosparty.app.domain.model.PartySettings
import com.chaosparty.app.domain.model.Player
import com.chaosparty.app.domain.model.VotingMode
import kotlinx.serialization.Serializable
import kotlin.random.Random

@Serializable
enum class GuessStage { HANDOFF_SECRET, PICK_CLUES, HANDOFF_GROUP, CLUES, GUESS_HANDOFF, GUESSING, REVEAL }

@Serializable
data class GuessPersonState(
    val core: EngineCore = EngineCore(),
    val stage: GuessStage = GuessStage.HANDOFF_SECRET,
    val secretBag: Deck = Deck(),
    val clueDeck: Deck = Deck(),
    val secretId: Long? = null,
    val clueOptions: List<Prompt> = emptyList(),
    val chosenClues: List<String> = emptyList(),
    val cluesNeeded: Int = 3,
    val revealedCount: Int = 0,
    val guessers: List<Long> = emptyList(),
    val guesserIndex: Int = 0,
    val guesses: Map<Long, Long> = emptyMap(),
    val votingMode: VotingMode = VotingMode.PASS_PHONE,
    /** Everyone takes a private turn so nobody can tell who the secret player is. */
    val pickerIndex: Int = 0,
) {
    val currentPicker get() = core.players.getOrNull(pickerIndex)
    val isSecretTurn get() = currentPicker?.id == secretId
    val currentGuesserId get() = guessers.getOrNull(guesserIndex)
    val correctGuessers get() = guesses.filterValues { it == secretId }.keys
}

class GuessPersonEngine(
    private val players: List<Player>,
    private val settings: PartySettings,
    prompts: List<Prompt>,
    private val random: Random = Random.Default,
) : BaseGameEngine<GuessPersonState>(GuessPersonState(), GuessPersonState.serializer()) {

    override val gameId = GameId.GUESS_PERSON
    private val byId = prompts.associateBy { it.id }

    override fun coreOf(s: GuessPersonState) = s.core
    override fun withCore(s: GuessPersonState, core: EngineCore) = s.copy(core = core)

    private val cluesForDifficulty = when (settings.difficulty) { Difficulty.EASY -> 4; Difficulty.MEDIUM -> 3; Difficulty.HARD -> 2 }

    override fun initializeGame() {
        require(players.size >= 3) { "Need at least 3 players" }
        set(
            GuessPersonState(
                core = EngineCore(
                    phase = GamePhase.SETUP, players = players, totalRounds = settings.rounds,
                    skipLimit = settings.skipLimit, scores = players.associate { it.id to 0 },
                ),
                secretBag = Deck.of(players.map(Player::id), random),
                clueDeck = Deck.of(byId.keys.toList(), random),
                cluesNeeded = cluesForDifficulty, votingMode = settings.votingMode,
            )
        )
    }

    override fun startGame() {
        if (core.phase == GamePhase.SETUP && core.round == 0) newRound(1)
    }

    private fun drawClues(s: GuessPersonState, n: Int): Pair<List<Prompt>, Deck> {
        var deck = s.clueDeck
        val out = mutableListOf<Prompt>()
        repeat(n * 2) {
            if (out.size >= n) return@repeat
            val (id, d) = deck.draw(random); deck = d
            id?.let(byId::get)?.takeIf { p -> out.none { it.id == p.id } }?.let(out::add)
        }
        return out to deck
    }

    private fun newRound(round: Int) = update { s ->
        val (secret, bag) = s.secretBag.draw(random)
        val (options, deck) = drawClues(s, OPTIONS)
        s.copy(
            core = s.core.copy(phase = GamePhase.SETUP, round = round, turn = 0),
            stage = GuessStage.HANDOFF_SECRET, secretBag = bag, clueDeck = deck, secretId = secret,
            clueOptions = options, chosenClues = emptyList(), revealedCount = 0,
            guessers = emptyList(), guesserIndex = 0, guesses = emptyMap(), pickerIndex = 0,
        )
    }

    override fun getCurrentPlayer(): Player? = when (current.stage) {
        GuessStage.HANDOFF_SECRET, GuessStage.PICK_CLUES -> current.currentPicker
        GuessStage.GUESS_HANDOFF, GuessStage.GUESSING -> core.player(current.currentGuesserId)
        else -> null
    }

    fun acknowledgeHandoff() = update {
        when (it.stage) {
            GuessStage.HANDOFF_SECRET -> it.copy(stage = GuessStage.PICK_CLUES)
            GuessStage.HANDOFF_GROUP -> it.copy(stage = GuessStage.CLUES, core = it.core.copy(phase = GamePhase.PLAYING))
            GuessStage.GUESS_HANDOFF -> it.copy(stage = GuessStage.GUESSING)
            else -> it
        }
    }

    fun toggleClue(text: String): Boolean {
        val s = current
        if (s.stage != GuessStage.PICK_CLUES || !s.isSecretTurn) return false
        val next = if (text in s.chosenClues) s.chosenClues - text
        else if (s.chosenClues.size < s.cluesNeeded) s.chosenClues + text else return false
        set(s.copy(chosenClues = next)); return true
    }

    /** Custom clue written by the secret player (already moderated by the caller). */
    fun addCustomClue(text: String): Boolean {
        val clean = text.trim()
        val s = current
        if (s.stage != GuessStage.PICK_CLUES || !s.isSecretTurn || clean.length < 3 || s.chosenClues.size >= s.cluesNeeded || clean in s.chosenClues) return false
        set(s.copy(chosenClues = s.chosenClues + clean)); return true
    }

    fun shuffleClueOptions() = update { s ->
        if (s.stage != GuessStage.PICK_CLUES) s else {
            val (options, deck) = drawClues(s, OPTIONS)
            s.copy(clueOptions = options, clueDeck = deck)
        }
    }

    /**
     * Ends the current private turn. The secret player must have chosen exactly [GuessPersonState.cluesNeeded]
     * clues; decoy players' picks are cover only and are not stored.
     */
    fun confirmClues(): Boolean {
        val s = current
        if (s.stage != GuessStage.PICK_CLUES) return false
        if (s.isSecretTurn && s.chosenClues.size != s.cluesNeeded) return false
        val next = s.pickerIndex + 1
        set(
            if (next >= s.core.players.size) s.copy(stage = GuessStage.HANDOFF_GROUP, chosenClues = s.chosenClues.shuffled(random), revealedCount = 1, pickerIndex = next)
            else s.copy(stage = GuessStage.HANDOFF_SECRET, pickerIndex = next)
        )
        return true
    }

    fun revealNextClue(): Boolean {
        val s = current
        if (!accepting || s.stage != GuessStage.CLUES || s.revealedCount >= s.chosenClues.size) return false
        set(s.copy(revealedCount = s.revealedCount + 1)); return true
    }

    fun startGuessing(): Boolean {
        val s = current
        if (s.stage != GuessStage.CLUES) return false
        val guessers = s.core.players.map(Player::id).filter { it != s.secretId }
        set(
            s.copy(
                stage = if (s.votingMode == VotingMode.PASS_PHONE) GuessStage.GUESS_HANDOFF else GuessStage.GUESSING,
                core = s.core.copy(phase = GamePhase.WAITING_FOR_INPUT),
                revealedCount = s.chosenClues.size, guessers = guessers, guesserIndex = 0,
            )
        )
        return true
    }

    /** [playerId] guesses that [answer] (a player id) is the secret person. */
    override fun submitAnswer(playerId: Long, answer: String): Boolean {
        val target = answer.toLongOrNull() ?: return false
        val s = current
        if (!accepting || s.stage != GuessStage.GUESSING || s.currentGuesserId != playerId || playerId in s.guesses) return false
        if (target == playerId || s.core.player(target) == null) return false
        val guesses = s.guesses + (playerId to target)
        val nextIndex = s.guesserIndex + 1
        val done = nextIndex >= s.guessers.size
        set(
            s.copy(
                guesses = guesses, guesserIndex = nextIndex,
                stage = when {
                    done -> GuessStage.GUESSING
                    s.votingMode == VotingMode.PASS_PHONE -> GuessStage.GUESS_HANDOFF
                    else -> GuessStage.GUESSING
                },
            )
        )
        if (done) reveal()
        return true
    }

    private fun reveal() {
        val s = current
        val secret = s.secretId ?: return
        val correct = s.correctGuessers
        val points = mutableMapOf<Long, Int>()
        s.guessers.forEach { points[it] = if (it in correct) CORRECT_POINTS else 0 }
        val everyone = correct.size == s.guessers.size
        points[secret] = if (everyone) 0 else correct.size
        val answers = s.guesses.mapValues { (_, t) -> if (t == secret) "guess:correct" else "guess:wrong" } + (secret to "secret:${correct.size}")
        set(s.copy(stage = GuessStage.REVEAL, core = s.core.copy(phase = GamePhase.REVEAL)))
        awardOnce(points, answers, "Secret: ${s.core.player(secret)?.name} — ${correct.size}/${s.guessers.size} guessed right")
    }

    /** Skip this secret player (e.g. they can't think of clues). */
    override fun skipTurn(): Boolean {
        val s = current
        if (!accepting || (s.stage != GuessStage.PICK_CLUES && s.stage != GuessStage.HANDOFF_SECRET)) return false
        if (!consumeSkip(GROUP_SKIP_KEY)) return false
        newRound(s.core.round); return true
    }

    override fun nextRound() {
        if (current.stage != GuessStage.REVEAL) return
        if (core.round >= core.totalRounds) endGame() else newRound(core.round + 1)
    }

    override fun resetGame() { initializeGame(); startGame() }

    companion object {
        const val OPTIONS = 8
        const val CORRECT_POINTS = 2
    }
}
