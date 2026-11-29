package ua.jenchen.saveshelf.core.database

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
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

    @Query("SELECT * FROM games")
    suspend fun all(): List<GameEntity>

    @Query("SELECT * FROM games")
    fun observeAll(): kotlinx.coroutines.flow.Flow<List<GameEntity>>

    /** Box art URL, or "none:<epoch day>" after a miss (see ArtResolver). */
    @Query("UPDATE games SET artPath = :artPath WHERE gameKey = :gameKey")
    suspend fun setArt(gameKey: String, artPath: String?)

    @Query("UPDATE games SET artPath = NULL")
    suspend fun clearArt()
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

    @Query(
        """
        SELECT save_units.* FROM save_units
        JOIN save_sources ON save_sources.id = save_units.sourceId
        WHERE save_sources.enabled = 1
        """,
    )
    suspend fun enabledUnits(): List<SaveUnitEntity>

    @Query("UPDATE save_units SET lastSyncedVersionId = :versionId, status = :status, localHash = COALESCE(:localHash, localHash) WHERE saveId = :saveId")
    suspend fun updateSync(saveId: String, versionId: String?, status: ua.jenchen.saveshelf.core.model.SyncStatus, localHash: String?)

    @Query("UPDATE save_units SET cardJson = :cardJson WHERE saveId = :saveId")
    suspend fun updateCard(saveId: String, cardJson: String?)

    @Query("UPDATE save_units SET saveId = :newId WHERE saveId = :oldId")
    suspend fun reassign(oldId: String, newId: String)

    @Query("DELETE FROM save_units WHERE saveId = :saveId")
    suspend fun delete(saveId: String)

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
    @Query("SELECT * FROM save_versions WHERE versionId = :versionId")
    suspend fun get(versionId: String): SaveVersionEntity?

    /** Versions are immutable: a version seen again is ignored. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(versions: List<SaveVersionEntity>)

    @Query("UPDATE save_versions SET saveId = :newId WHERE saveId = :oldId")
    suspend fun reassign(oldId: String, newId: String)
}

@Dao
interface HiddenSaveDao {
    @Query("SELECT saveId FROM hidden_saves")
    suspend fun ids(): List<String>

    @Query("SELECT COUNT(*) FROM hidden_saves")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun hide(entity: HiddenSaveEntity)

    @Query("DELETE FROM hidden_saves WHERE saveId = :saveId")
    suspend fun unhide(saveId: String)

    @Query("DELETE FROM hidden_saves")
    suspend fun unhideAll()
}
