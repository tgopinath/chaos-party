package com.chaosparty.app.data.repository

import android.content.Context
import com.chaosparty.app.R
import com.chaosparty.app.core.locale.AppLocale
import com.chaosparty.app.domain.model.*
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

data class Launch(val sessionId: Long, val gameId: GameId, val playId: String)

/** Shared "what do we play next" logic for Home, Party, Results and Marathon. */
@Singleton
class PartyLauncher @Inject constructor(
    private val parties: PartyRepository,
    @ApplicationContext private val context: Context,
) {

    fun newPlayId(): String = UUID.randomUUID().toString()

    fun launch(sessionId: Long, game: GameId) = Launch(sessionId, game, newPlayId())

    /** Random playable game for the party, avoiding an immediate repeat when possible. */
    suspend fun random(sessionId: Long, avoid: GameId? = null, random: Random = Random.Default): Launch? {
        val count = parties.players(sessionId).size
        val pool = GameCatalog.playableWith(count).map { it.id }
        val choice = (pool.filter { it != avoid }.ifEmpty { pool }).randomOrNull(random) ?: return null
        return launch(sessionId, choice)
    }

    /** Solo run: one player, Fastest Finger. [name] defaults to the localized "You". */
    suspend fun startSolo(name: String? = null): Launch {
        val res = AppLocale.wrap(context) // app context ignores the in-app language; wrap it like MainActivity does
        val id = parties.createParty(
            name = res.getString(R.string.party_name_solo), type = PartyType.CUSTOM,
            players = listOf(PlayerDraft(name ?: res.getString(R.string.party_solo_player), Avatars.all[12], AvatarColors.all[4])),
            settings = PartySettings(rounds = 5), marathon = null,
        )
        return launch(id, GameId.FASTEST_FINGER)
    }

    companion object {
        /** Marathon line-up: cycles through every playable game in random order, no back-to-back repeats. */
        fun marathonPlan(players: Int, length: Int, random: Random = Random.Default): MarathonPlan {
            val pool = GameCatalog.playableWith(players).map { it.id.id }
            val out = mutableListOf<String>()
            while (out.size < length && pool.isNotEmpty()) {
                var batch = pool.shuffled(random)
                if (batch.size > 1 && batch.first() == out.lastOrNull()) batch = batch.drop(1) + batch.first()
                out += batch
            }
            return MarathonPlan(out.take(length))
        }
    }
}
