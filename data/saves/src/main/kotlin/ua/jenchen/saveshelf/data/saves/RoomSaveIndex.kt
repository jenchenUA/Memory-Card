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
        // Keep the art found by the art module — unless the title changed (e.g. a real name read
        // from the save replaced a file name): then look for art again.
        val existing = games.get(game.gameKey)
        games.upsert(game.toEntity(artPath = existing?.artPath?.takeIf { existing.title == game.title }))
    }
    override suspend fun upsertUnit(unit: SaveUnit) = units.upsert(unit.toEntity())
    override suspend fun markMissing(saveIds: List<String>) = units.markMissing(saveIds)
}
