package ua.jenchen.saveshelf.data.saves

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import ua.jenchen.saveshelf.core.model.CardSave
import ua.jenchen.saveshelf.core.model.CardContents
import kotlinx.coroutines.flow.combine
import ua.jenchen.saveshelf.core.database.GameEntity
import ua.jenchen.saveshelf.core.database.SaveSourceDao
import ua.jenchen.saveshelf.core.database.SaveSourceEntity
import ua.jenchen.saveshelf.core.database.SaveUnitDao
import ua.jenchen.saveshelf.core.database.SaveUnitEntity
import ua.jenchen.saveshelf.core.model.AccessMethod
import ua.jenchen.saveshelf.core.model.ConsoleId
import ua.jenchen.saveshelf.core.model.Game
import ua.jenchen.saveshelf.core.model.LibraryEntry
import ua.jenchen.saveshelf.core.model.SaveCandidate
import ua.jenchen.saveshelf.core.model.SaveSource
import ua.jenchen.saveshelf.core.model.SaveUnit
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** A location ticked in the setup wizard. */
data class SourceSelection(val emulatorId: String, val candidate: SaveCandidate, val method: AccessMethod)

/** Public entry point of the local library for UI modules. */
@Singleton
class SaveLibrary @Inject constructor(
    private val sourceDao: SaveSourceDao,
    private val unitDao: SaveUnitDao,
    private val gameDao: ua.jenchen.saveshelf.core.database.GameDao,
    private val scanner: SaveScanner,
    private val clock: Clock,
) {
    private val scanMutex = Mutex()
    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _lastReport = MutableStateFlow<ScanReport?>(null)
    val lastReport: StateFlow<ScanReport?> = _lastReport.asStateFlow()

    val sources: Flow<List<SaveSource>> = sourceDao.observeAll().map { list -> list.map { it.toModel() } }

    val hasSources: Flow<Boolean> = sourceDao.observeEnabledCount().map { it > 0 }

    /**
     * One entry per save; a memory card image becomes one entry per game on it (they share the card's
     * unit), and a card with nothing on it — unformatted or empty — is not shown at all.
     */
    val library: Flow<List<LibraryEntry>> = combine(unitDao.observeLibrary(), gameDao.observeAll()) { rows, gameRows ->
        val games = gameRows.associateBy({ it.gameKey }, { it.toModel() })
        rows.flatMap { row ->
            val unit = row.unit.toModel()
            val card = unit.card
            when {
                card == null -> listOf(LibraryEntry(unit, row.game?.toModel() ?: Game(unit.gameKey, ConsoleId.UNKNOWN, unit.gameKey)))
                !card.formatted || card.saves.isEmpty() -> emptyList()
                else -> card.saves.map { save -> LibraryEntry(unit, games[save.game().gameKey] ?: save.game(), save) }
            }
        }
    }

    /**
     * Applies the wizard's choice: new locations are added, known ones re-enabled with the chosen
     * method, unticked ones disabled (kept, so their save IDs survive re-enabling).
     */
    suspend fun applySelection(selected: List<SourceSelection>) {
        // One folder, one emulator; one emulator per save family (the first selected keeps it).
        val familyOwner = mutableMapOf<String, String>()
        val selected = selected.distinctBy { locationKey(it.candidate) }
            .filter { familyOwner.getOrPut(ua.jenchen.saveshelf.core.model.SaveFamily.of(it.emulatorId)) { it.emulatorId } == it.emulatorId }
        val existing = sourceDao.all().map { it to it.toModel() }
        val selectedByKey = selected.associateBy { sourceKey(it.emulatorId, it.candidate) }
        existing.forEach { (entity, model) ->
            val pick = selectedByKey[sourceKey(model.emulatorId, model.candidate)]
            sourceDao.update(entity.id, enabled = pick != null, method = pick?.method ?: entity.method)
        }
        val known = existing.map { (_, m) -> sourceKey(m.emulatorId, m.candidate) }.toSet()
        selected.filter { sourceKey(it.emulatorId, it.candidate) !in known }.forEach {
            sourceDao.insert(
                SaveSourceEntity(
                    emulatorId = it.emulatorId,
                    candidateJson = json.encodeToString(SaveCandidate.serializer(), it.candidate),
                    method = it.method,
                    enabled = true,
                    createdAt = clock.millis(),
                ),
            )
        }
    }

    suspend fun scan(): ScanReport = scanMutex.withLock {
        _isScanning.value = true
        try {
            scanner.scan().also { _lastReport.value = it }
        } finally {
            _isScanning.value = false
        }
    }

    companion object {
        internal val json = Json { ignoreUnknownKeys = true }

        fun sourceKey(emulatorId: String, c: SaveCandidate) = "$emulatorId|${locationKey(c)}"

        /** The folder itself, whoever reads it: two emulators with the same key share one folder. */
        fun locationKey(c: SaveCandidate) = "${c.root}|${c.volume?.let { "$it:" } ?: ""}${c.path.trim('/').lowercase()}"
    }
}

fun SaveSourceEntity.toModel() = SaveSource(
    id = id,
    emulatorId = emulatorId,
    candidate = SaveLibrary.json.decodeFromString(SaveCandidate.serializer(), candidateJson),
    method = method,
    enabled = enabled,
)

fun SaveUnitEntity.toModel() = SaveUnit(
    saveId, gameKey, emulatorId, sourceId, kind, slotLabel, relativePath, isFolder, sizeBytes, lastModified,
    fileCount, localHash, presentLocally, lastSyncedVersionId, status, scannedAt,
    card = cardJson?.let { runCatching { SaveLibrary.json.decodeFromString(CardContents.serializer(), it) }.getOrNull() },
)

fun SaveUnit.toEntity() = SaveUnitEntity(
    saveId, gameKey, emulatorId, sourceId, kind, slotLabel, relativePath, isFolder, sizeBytes, lastModified,
    fileCount, localHash, presentLocally, lastSyncedVersionId, status, scannedAt,
    cardJson = card?.let { SaveLibrary.json.encodeToString(CardContents.serializer(), it) },
)

/** The game a save inside a memory card belongs to: by serial when the save has one ("ps2:SLUS-20685"). */
fun CardSave.game(): Game = Game(
    gameKey = (if (console == ConsoleId.PS1) "ps1:" else "ps2:") + (gameCode ?: folder),
    console = console,
    title = title ?: folder,
    titleId = gameCode,
)

fun GameEntity.toModel() = Game(gameKey, console, title, region, titleId, artPath?.takeUnless { it.startsWith("none:") })

fun Game.toEntity(artPath: String? = null) = GameEntity(gameKey, console, title, region, titleId, artPath)
