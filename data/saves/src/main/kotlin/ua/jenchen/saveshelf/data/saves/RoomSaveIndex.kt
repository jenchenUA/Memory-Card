package ua.jenchen.saveshelf.data.saves

import ua.jenchen.saveshelf.core.database.GameDao
import ua.jenchen.saveshelf.core.database.SaveSourceDao
import ua.jenchen.saveshelf.core.database.SaveUnitDao
import ua.jenchen.saveshelf.core.model.Game
import ua.jenchen.saveshelf.core.model.SaveSource
import ua.jenchen.saveshelf.core.model.SaveUnit
import javax.inject.Inject

class RoomSaveIndex @Inject constructor(
    private val sources: SaveSourceDao,
    private val units: SaveUnitDao,
    private val games: GameDao,
) : SaveIndex {
    override suspend fun enabledSources(): List<SaveSource> = sources.enabled().map { it.toModel() }
    override suspend fun unitsOf(sourceId: Long): List<SaveUnit> = units.bySource(sourceId).map { it.toModel() }
    override suspend fun game(gameKey: String): Game? = games.get(gameKey)?.toModel()
    override suspend fun upsertGame(game: Game) {
        // Keep the art path written by the art module (stage 5).
        games.upsert(game.toEntity(artPath = games.get(game.gameKey)?.artPath))
    }
    override suspend fun upsertUnit(unit: SaveUnit) = units.upsert(unit.toEntity())
    override suspend fun markMissing(saveIds: List<String>) = units.markMissing(saveIds)
}
