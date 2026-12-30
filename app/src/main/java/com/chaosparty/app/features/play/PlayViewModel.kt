package com.chaosparty.app.features.play

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.chaosparty.app.R
import com.chaosparty.app.core.locale.LocaleStore
import com.chaosparty.app.data.prefs.SettingsRepository
import com.chaosparty.app.data.repository.*
import com.chaosparty.app.domain.engine.*
import com.chaosparty.app.domain.engine.games.*
import com.chaosparty.app.domain.model.*
import com.chaosparty.app.domain.rules.ContentModerator
import com.chaosparty.app.monetization.EntitlementRepository
import com.chaosparty.app.navigation.PlayRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface PlayUi {
    data object Loading : PlayUi
    data class PickMode(val players: List<Player>) : PlayUi
    data class Ready(val engine: BaseGameEngine<*>, val session: PartySession, val promptCount: Int) : PlayUi
    /** [message] is a R.string id, or a R.plurals id (args: game title, count) when [minPlayers] > 0. */
    data class Error(val message: Int, val minPlayers: Int = 0) : PlayUi
}

@HiltViewModel
class PlayViewModel @Inject constructor(
    private val handle: SavedStateHandle,
    private val parties: PartyRepository,
    private val content: ContentRepository,
    private val settings: SettingsRepository,
    private val achievements: AchievementRepository,
    private val entitlements: EntitlementRepository,
    private val locale: LocaleStore,
) : ViewModel() {
    private val route = handle.toRoute<PlayRoute>()
    val gameId = GameId.from(route.gameId)
    val sessionId = route.sessionId
    val playId = route.playId

    private val _ui = MutableStateFlow<PlayUi>(PlayUi.Loading)
    val ui: StateFlow<PlayUi> = _ui
    private val _finished = MutableStateFlow(false)
    /** True once the game is over and persisted; the screen then moves to results. */
    val finished: StateFlow<Boolean> = _finished

    private var observeJob: Job? = null
    private var persistedSeq: Int
        get() = handle[KEY_SEQ] ?: 0
        set(v) { handle[KEY_SEQ] = v }

    init { viewModelScope.launch { load() } }

    private suspend fun load() {
        val session = parties.session(sessionId) ?: return fail(R.string.play_err_party_gone)
        val players = parties.players(sessionId)
        val info = GameCatalog.get(gameId)
        if (players.size < info.minPlayers) { _ui.value = PlayUi.Error(R.plurals.play_err_needs_players, info.minPlayers); return }
        parties.startPlay(sessionId, gameId, playId)

        val snapshot: String? = handle[KEY_SNAPSHOT]
        if (gameId == GameId.FASTEST_FINGER && snapshot == null) { _ui.value = PlayUi.PickMode(players); return }
        build(session, players, fixedMode = null, snapshot = snapshot)
    }

    fun pickMode(mode: FingerMode?) = viewModelScope.launch {
        val session = parties.session(sessionId) ?: return@launch
        build(session, parties.players(sessionId), mode, null)
    }

    private suspend fun build(session: PartySession, players: List<Player>, fixedMode: FingerMode?, snapshot: String?) {
        val prompts = if (gameId == GameId.FASTEST_FINGER) emptyList()
        else content.promptsFor(gameId, session.settings, session.type, entitlements.isPremium.value, locale.contentLanguage())
        if (gameId != GameId.FASTEST_FINGER && prompts.isEmpty()) return fail(R.string.play_err_no_questions)
        val st = session.settings
        val engine: BaseGameEngine<*> = when (gameId) {
            GameId.MOST_LIKELY -> MostLikelyEngine(players, st, prompts)
            GameId.TRUTH_OR_DARE -> TruthOrDareEngine(players, st, prompts)
            GameId.GUESS_PERSON -> GuessPersonEngine(players, st, prompts)
            GameId.FASTEST_FINGER -> FastestFingerEngine(players, st, fixedMode)
            GameId.WOULD_YOU_RATHER -> WouldYouRatherEngine(players, st, prompts)
            GameId.BLUFF_TRIVIA -> BluffTriviaEngine(players, st, prompts)
        }
        val restored = snapshot != null && engine.restore(snapshot)
        if (!restored) { engine.initializeGame(); engine.startGame() }
        _ui.value = PlayUi.Ready(engine, session, prompts.size)
        observe(engine, session)
    }

    private fun observe(engine: BaseGameEngine<*>, session: PartySession) {
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            engine.state.collect {
                handle[KEY_SNAPSHOT] = engine.snapshot()
                val core = engine.core
                core.log.filter { it.seq > persistedSeq }.forEach { rec ->
                    parties.recordRound(sessionId, playId, gameId, rec, session.settings.scoreTracking)
                    recordStats(rec)
                    persistedSeq = rec.seq
                }
                if (core.isOver && !_finished.value) finish(engine)
            }
        }
    }

    private suspend fun recordStats(rec: RoundRecord) {
        val values = rec.answers.values
        val questions = if (gameId == GameId.MOST_LIKELY || gameId == GameId.WOULD_YOU_RATHER || gameId == GameId.BLUFF_TRIVIA) 1 else 0
        val best = values.filter { it.startsWith("reaction:") }.mapNotNull { it.removePrefix("reaction:").toLongOrNull() }.minOrNull()
        settings.recordAnswers(values.count { it == "truth:done" }, values.count { it == "dare:done" }, questions, best)
        achievements.check()
    }

    private suspend fun finish(engine: BaseGameEngine<*>) {
        val result = parties.completePlay(sessionId, playId, engine.calculateScore())
        if (result.firstCompletion) {
            settings.recordGame(result.winners.isNotEmpty(), result.topScore)
            achievements.check()
        }
        _finished.value = true
    }

    fun pause() { (ui.value as? PlayUi.Ready)?.engine?.pauseGame() }
    fun resume() { (ui.value as? PlayUi.Ready)?.engine?.resumeGame() }
    fun endEarly() { (ui.value as? PlayUi.Ready)?.engine?.endGame() }

    /** Moderated custom clue for Guess the Person. Returns the rejection (localized in the UI) or null. */
    fun moderate(text: String): ContentModerator.Result.Rejected? = ContentModerator.check(text) as? ContentModerator.Result.Rejected

    private fun fail(@StringRes msg: Int) { _ui.value = PlayUi.Error(msg) }

    companion object {
        const val KEY_SNAPSHOT = "engine_snapshot"
        const val KEY_SEQ = "persisted_seq"
    }
}
