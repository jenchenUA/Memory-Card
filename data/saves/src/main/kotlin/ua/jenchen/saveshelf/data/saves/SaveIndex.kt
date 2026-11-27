package ua.jenchen.saveshelf.data.saves

import ua.jenchen.saveshelf.core.model.Game
import ua.jenchen.saveshelf.core.model.SaveSource
import ua.jenchen.saveshelf.core.model.SaveUnit

/** Persistence the scanner needs. Room in production ([RoomSaveIndex]), in-memory in tests. */
interface SaveIndex {
    suspend fun enabledSources(): List<SaveSource>
    suspend fun unitsOf(sourceId: Long): List<SaveUnit>
    suspend fun game(gameKey: String): Game?
    suspend fun upsertGame(game: Game)
    suspend fun upsertUnit(unit: SaveUnit)
    suspend fun markMissing(saveIds: List<String>)
}

fun interface IdGenerator {
    fun newId(): String
}
