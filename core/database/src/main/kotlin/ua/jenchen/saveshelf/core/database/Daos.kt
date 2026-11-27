package ua.jenchen.saveshelf.core.database

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface SaveSourceDao {
    @Query("SELECT * FROM save_sources ORDER BY id")
    fun observeAll(): Flow<List<SaveSourceEntity>>

    @Query("SELECT * FROM save_sources WHERE enabled = 1 ORDER BY id")
    suspend fun enabled(): List<SaveSourceEntity>

    @Query("SELECT * FROM save_sources ORDER BY id")
    suspend fun all(): List<SaveSourceEntity>

    @Insert
    suspend fun insert(source: SaveSourceEntity): Long

    @Query("UPDATE save_sources SET enabled = :enabled, method = :method WHERE id = :id")
    suspend fun update(id: Long, enabled: Boolean, method: ua.jenchen.saveshelf.core.model.AccessMethod)

    @Query("SELECT COUNT(*) FROM save_sources WHERE enabled = 1")
    fun observeEnabledCount(): Flow<Int>
}

@Dao
interface GameDao {
    @Upsert
    suspend fun upsert(game: GameEntity)

    @Query("SELECT * FROM games WHERE gameKey = :gameKey")
    suspend fun get(gameKey: String): GameEntity?
}

data class LibraryRow(
    @Embedded val unit: SaveUnitEntity,
    @Relation(parentColumn = "gameKey", entityColumn = "gameKey") val game: GameEntity?,
)

@Dao
interface SaveUnitDao {
    @Query("SELECT * FROM save_units WHERE sourceId = :sourceId")
    suspend fun bySource(sourceId: Long): List<SaveUnitEntity>

    @Upsert
    suspend fun upsert(unit: SaveUnitEntity)

    @Query("UPDATE save_units SET presentLocally = 0 WHERE saveId IN (:saveIds)")
    suspend fun markMissing(saveIds: List<String>)

    /** Units of enabled sources only; disabled sources stay in the DB but out of the library. */
    @Transaction
    @Query(
        """
        SELECT save_units.* FROM save_units
        JOIN save_sources ON save_sources.id = save_units.sourceId
        WHERE save_sources.enabled = 1
        ORDER BY gameKey, slotLabel
        """,
    )
    fun observeLibrary(): Flow<List<LibraryRow>>
}

@Dao
interface SaveVersionDao {
    @Insert
    suspend fun insert(version: SaveVersionEntity)
}
