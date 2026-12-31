package com.chaosparty.app.navigation

import kotlinx.serialization.Serializable

@Serializable object SplashRoute
@Serializable object OnboardingRoute
@Serializable object HomeRoute
@Serializable data class GamesRoute(val category: String? = null)
@Serializable object PartyRoute
@Serializable object ProfileRoute
@Serializable object SettingsRoute
@Serializable data class GameDetailRoute(val gameId: String)
@Serializable data class PartySetupRoute(val gameId: String? = null, val mode: String? = null, val step: Int = 0)
@Serializable data class PlayRoute(val sessionId: Long, val gameId: String, val playId: String)
@Serializable data class ResultsRoute(val sessionId: Long, val playId: String, val gameId: String)
@Serializable data class ChampionRoute(val sessionId: Long)
@Serializable data class WheelRoute(val playerName: String? = null)
@Serializable object BottleRoute
@Serializable object CharadesRoute
@Serializable object AchievementsRoute
@Serializable object CustomContentRoute
@Serializable object PremiumRoute
@Serializable data class EditPlayersRoute(val sessionId: Long)
@Serializable data class ChooseGameRoute(val sessionId: Long)
/** Online rooms: create or join ([code] prefilled from a chaosparty://join/CODE link or QR code). */
@Serializable data class OnlineRoute(val code: String? = null)
@Serializable data class OnlineRoomRoute(val code: String)
