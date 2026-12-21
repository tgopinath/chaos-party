package com.chaosparty.app.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import com.chaosparty.app.domain.model.AgeTier
import com.chaosparty.app.domain.rules.Stats
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

enum class ThemeMode(val label: String) { DARK("Dark"), LIGHT("Light"), SYSTEM("System") }

data class AppSettings(
    val soundEffects: Boolean = true,
    val music: Boolean = false,
    val haptics: Boolean = true,
    val theme: ThemeMode = ThemeMode.DARK,
    val defaultPlayerCount: Int = 4,
    /** Kids / Teens / Adults. Kids-safe until someone changes it. */
    val ageTier: AgeTier = AgeTier.DEFAULT,
    val disabledCategories: Set<String> = emptySet(),
    val privacyCountdown: Int = 3,
    val onboardingDone: Boolean = false,
    val interests: Set<String> = emptySet(),
    val wheelTheme: String = "neon",
)


@Singleton
class SettingsRepository @Inject constructor(private val store: DataStore<Preferences>) {

    private object K {
        val sound = booleanPreferencesKey("sound")
        val music = booleanPreferencesKey("music")
        val haptics = booleanPreferencesKey("haptics")
        val theme = stringPreferencesKey("theme")
        val defaultPlayers = intPreferencesKey("default_players")
        val teen = booleanPreferencesKey("teen") // v1 toggle, read once to pick the initial tier
        val ageTier = stringPreferencesKey("age_tier")
        val disabledCats = stringSetPreferencesKey("disabled_categories")
        val privacyCountdown = intPreferencesKey("privacy_countdown")
        val onboarding = booleanPreferencesKey("onboarding_done")
        val interests = stringSetPreferencesKey("interests")
        val wheelTheme = stringPreferencesKey("wheel_theme")
        val wheelOptions = stringPreferencesKey("wheel_options")
        val premium = booleanPreferencesKey("premium_cached")
        val seededVersion = intPreferencesKey("content_seed_version")
        // stats
        val parties = intPreferencesKey("stat_parties")
        val games = intPreferencesKey("stat_games")
        val wins = intPreferencesKey("stat_wins")
        val bestReaction = longPreferencesKey("stat_best_reaction")
        val highScore = intPreferencesKey("stat_high_score")
        val truths = intPreferencesKey("stat_truths")
        val dares = intPreferencesKey("stat_dares")
        val questions = intPreferencesKey("stat_questions")
        val marathons = intPreferencesKey("stat_marathons")
    }

    private val prefs: Flow<Preferences> = store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }

    val settings: Flow<AppSettings> = prefs.map { p ->
        AppSettings(
            soundEffects = p[K.sound] ?: true,
            music = p[K.music] ?: false,
            haptics = p[K.haptics] ?: true,
            theme = p[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.DARK,
            defaultPlayerCount = p[K.defaultPlayers] ?: 4,
            ageTier = p[K.ageTier]?.let(AgeTier::fromName) ?: if (p[K.teen] == true) AgeTier.TEENS else AgeTier.DEFAULT,
            disabledCategories = p[K.disabledCats] ?: emptySet(),
            privacyCountdown = p[K.privacyCountdown] ?: 3,
            onboardingDone = p[K.onboarding] ?: false,
            interests = p[K.interests] ?: emptySet(),
            wheelTheme = p[K.wheelTheme] ?: "neon",
        )
    }.distinctUntilChanged()

    val stats: Flow<Stats> = prefs.map { p ->
        Stats(
            totalParties = p[K.parties] ?: 0, gamesPlayed = p[K.games] ?: 0, totalWins = p[K.wins] ?: 0,
            bestReactionMs = p[K.bestReaction], highestScore = p[K.highScore] ?: 0,
            truthsDone = p[K.truths] ?: 0, daresDone = p[K.dares] ?: 0,
            questionsAnswered = p[K.questions] ?: 0, marathonsCompleted = p[K.marathons] ?: 0,
        )
    }.distinctUntilChanged()

    val premiumCached: Flow<Boolean> = prefs.map { it[K.premium] ?: false }.distinctUntilChanged()

    val wheelOptions: Flow<List<String>> = prefs.map { p ->
        p[K.wheelOptions]?.let { runCatching { Json.decodeFromString(ListSerializer(String.serializer()), it) }.getOrNull() }
            ?: DEFAULT_WHEEL
    }

    suspend fun current() = settings.first()
    suspend fun currentStats() = stats.first()

    suspend fun setSound(v: Boolean) = store.edit { it[K.sound] = v }
    suspend fun setMusic(v: Boolean) = store.edit { it[K.music] = v }
    suspend fun setHaptics(v: Boolean) = store.edit { it[K.haptics] = v }
    suspend fun setTheme(v: ThemeMode) = store.edit { it[K.theme] = v.name }
    suspend fun setDefaultPlayers(v: Int) = store.edit { it[K.defaultPlayers] = v.coerceIn(2, 20) }
    suspend fun setAgeTier(v: AgeTier) = store.edit { it[K.ageTier] = v.name }
    suspend fun setPrivacyCountdown(v: Int) = store.edit { it[K.privacyCountdown] = v.coerceIn(0, 5) }
    suspend fun toggleCategory(cat: String) = store.edit {
        val cur = it[K.disabledCats] ?: emptySet()
        it[K.disabledCats] = if (cat in cur) cur - cat else cur + cat
    }
    suspend fun finishOnboarding(interests: Set<String>) = store.edit { it[K.onboarding] = true; it[K.interests] = interests }
    suspend fun setInterests(v: Set<String>) = store.edit { it[K.interests] = v }
    suspend fun setWheelTheme(v: String) = store.edit { it[K.wheelTheme] = v }
    suspend fun setWheelOptions(list: List<String>) = store.edit {
        it[K.wheelOptions] = Json.encodeToString(ListSerializer(String.serializer()), list)
    }
    suspend fun setPremiumCached(v: Boolean) = store.edit { it[K.premium] = v }
    suspend fun seededVersion() = prefs.first()[K.seededVersion] ?: 0
    suspend fun setSeededVersion(v: Int) = store.edit { it[K.seededVersion] = v }

    // ---- stats ----
    suspend fun addParty() = store.edit { it[K.parties] = (it[K.parties] ?: 0) + 1 }
    suspend fun addMarathon() = store.edit { it[K.marathons] = (it[K.marathons] ?: 0) + 1 }
    suspend fun recordGame(hadWinner: Boolean, topScore: Int) = store.edit {
        it[K.games] = (it[K.games] ?: 0) + 1
        if (hadWinner) it[K.wins] = (it[K.wins] ?: 0) + 1
        if (topScore > (it[K.highScore] ?: 0)) it[K.highScore] = topScore
    }
    suspend fun recordAnswers(truths: Int, dares: Int, questions: Int, bestReaction: Long?) = store.edit {
        if (truths > 0) it[K.truths] = (it[K.truths] ?: 0) + truths
        if (dares > 0) it[K.dares] = (it[K.dares] ?: 0) + dares
        if (questions > 0) it[K.questions] = (it[K.questions] ?: 0) + questions
        if (bestReaction != null && bestReaction < (it[K.bestReaction] ?: Long.MAX_VALUE)) it[K.bestReaction] = bestReaction
    }
    suspend fun resetStats() = store.edit { p ->
        listOf(K.parties, K.games, K.wins, K.highScore, K.truths, K.dares, K.questions, K.marathons).forEach { p.remove(it) }
        p.remove(K.bestReaction)
    }

    companion object {
        val DEFAULT_WHEEL = listOf(
            "Sing a song", "Dance for 20 seconds", "Tell a joke", "Do 10 jumping jacks", "Speak in a funny accent",
            "Imitate a celebrity", "Tell a funny story", "Choose the next player", "Skip your turn", "Make a funny face",
        )
    }
}
