package com.chaosparty.app.data.repository

import com.chaosparty.app.data.db.ChaosDatabase
import com.chaosparty.app.data.db.FavoriteGameEntity
import com.chaosparty.app.domain.model.GameId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GameRepository @Inject constructor(private val db: ChaosDatabase) {
    fun observeFavorites(): Flow<Set<GameId>> = db.games().observeFavorites().map { l -> l.mapNotNull(GameId::fromOrNull).toSet() }
    suspend fun setFavorite(id: GameId, favorite: Boolean) =
        if (favorite) db.games().addFavorite(FavoriteGameEntity(gameId = id.id)) else db.games().removeFavorite(id.id)
}
