package ua.jenchen.saveshelf.data.sync

import androidx.room.withTransaction
import ua.jenchen.saveshelf.core.database.GameDao
import ua.jenchen.saveshelf.core.database.HiddenSaveDao
import ua.jenchen.saveshelf.core.database.HiddenSaveEntity
import ua.jenchen.saveshelf.core.database.SaveShelfDatabase
import ua.jenchen.saveshelf.core.database.SaveSourceDao
import ua.jenchen.saveshelf.core.database.SaveUnitDao
import ua.jenchen.saveshelf.core.database.SaveVersionDao
import ua.jenchen.saveshelf.core.database.SaveVersionEntity
import ua.jenchen.saveshelf.core.model.CardContents
import ua.jenchen.saveshelf.core.model.Game
import ua.jenchen.saveshelf.core.model.SaveSource
import ua.jenchen.saveshelf.core.model.SaveUnit
import ua.jenchen.saveshelf.core.model.SyncStatus
import ua.jenchen.saveshelf.core.sync.VersionMeta
import ua.jenchen.saveshelf.data.saves.toEntity
import ua.jenchen.saveshelf.data.saves.toModel
import javax.inject.Inject

class RoomSyncIndex @Inject constructor(
    private val db: SaveShelfDatabase,
    private val sources: SaveSourceDao,
    private val units: SaveUnitDao,
    private val games: GameDao,
    private val versions: SaveVersionDao,
    private val hidden: HiddenSaveDao,
) : SyncIndex {
    override suspend fun enabledSources(): List<SaveSource> = sources.enabled().map { it.toModel() }
    override suspend fun units(): List<SaveUnit> = units.enabledUnits().map { it.toModel() }
    override suspend fun game(gameKey: String): Game? = games.get(gameKey)?.toModel()
    override suspend fun version(versionId: String): VersionMeta? = versions.get(versionId)?.toModel()
    override suspend fun recordVersions(versions: List<VersionMeta>) = this.versions.insertAll(versions.map { it.toEntity() })
    override suspend fun updateSync(saveId: String, lastSyncedVersionId: String?, status: SyncStatus, localHash: String?) =
        units.updateSync(saveId, lastSyncedVersionId, status, localHash)

    override suspend fun reassignSaveId(oldId: String, newId: String) = db.withTransaction {
        units.reassign(oldId, newId)
        versions.reassign(oldId, newId)
    }

    override suspend fun insertUnit(unit: SaveUnit, game: Game) = db.withTransaction {
        if (games.get(game.gameKey) == null) games.upsert(game.toEntity(artPath = null))
        units.upsert(unit.toEntity())
    }

    override suspend fun renameGame(gameKey: String, title: String) {
        val game = games.get(gameKey) ?: return
        if (game.title != title) games.upsert(game.copy(title = title, artPath = null))
    }

    override suspend fun updateCard(unit: SaveUnit, card: CardContents) =
        units.updateCard(unit.saveId, unit.copy(card = card).toEntity().cardJson)

    override suspend fun removeUnit(saveId: String) = units.delete(saveId)
    override suspend fun hiddenSaveIds(): Set<String> = hidden.ids().toSet()
    override suspend fun hide(saveId: String, at: Long) = hidden.hide(HiddenSaveEntity(saveId, at))
    override suspend fun unhide(saveId: String) = hidden.unhide(saveId)
    override suspend fun unhideAll() = hidden.unhideAll()
}

fun VersionMeta.toEntity() = SaveVersionEntity(
    versionId, saveId, parentVersionIds.joinToString(","), contentHash, blobSha256, sizeBytes, deviceId, createdAt,
)

fun SaveVersionEntity.toModel() = VersionMeta(
    versionId, saveId, parentVersionIds.split(',').filter { it.isNotEmpty() }, contentHash, blobSha256, sizeBytes, deviceId, createdAt,
)
