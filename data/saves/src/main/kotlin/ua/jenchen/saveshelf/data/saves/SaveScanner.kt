package ua.jenchen.saveshelf.data.saves

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import ua.jenchen.saveshelf.core.files.FileAccess
import ua.jenchen.saveshelf.core.files.FileEntry
import ua.jenchen.saveshelf.core.files.FileRef
import ua.jenchen.saveshelf.core.files.Resolution
import kotlinx.coroutines.flow.collect
import ua.jenchen.saveshelf.data.saves.identify.ThreeDsRom
import ua.jenchen.saveshelf.data.saves.identify.Ps2Iso
import ua.jenchen.saveshelf.core.model.StorageRoot
import ua.jenchen.saveshelf.core.model.SaveCandidate
import ua.jenchen.saveshelf.core.model.ConsoleId
import ua.jenchen.saveshelf.core.model.EmulatorProfile
import ua.jenchen.saveshelf.core.model.Game
import ua.jenchen.saveshelf.core.model.GameIdStrategy
import ua.jenchen.saveshelf.core.model.KnownSaveExtensions
import ua.jenchen.saveshelf.core.model.SaveKind
import ua.jenchen.saveshelf.core.model.SaveSource
import ua.jenchen.saveshelf.core.model.SaveUnit
import ua.jenchen.saveshelf.data.emulators.EmulatorCatalog
import ua.jenchen.saveshelf.data.saves.hash.ContentHasher
import ua.jenchen.saveshelf.data.saves.identify.GameIdentifier
import ua.jenchen.saveshelf.data.saves.identify.NintendoSaveMeta
import ua.jenchen.saveshelf.data.saves.identify.MemoryCards
import ua.jenchen.saveshelf.data.saves.identify.MemoryCards.namedAfter
import ua.jenchen.saveshelf.data.saves.identify.readUpTo
import ua.jenchen.saveshelf.data.saves.identify.ParamSfo
import java.time.Clock
import javax.inject.Inject

data class SourceScanResult(
    val sourceId: Long,
    val emulatorId: String,
    val path: String,
    val found: Int = 0,
    val added: Int = 0,
    val changed: Int = 0,
    val missing: Int = 0,
    /** Files listed in the folder that Android would not let us open (another app's private files). */
    val unreadable: Int = 0,
    val error: String? = null,
    /** The emulator's name for messages ("DuckStation"). */
    val emulatorName: String = emulatorId,
)

data class ScanReport(val sources: List<SourceScanResult>, val durationMs: Long) {
    val found get() = sources.sumOf { it.found }
    val added get() = sources.sumOf { it.added }
    val changed get() = sources.sumOf { it.changed }
    val missing get() = sources.sumOf { it.missing }
    val errors get() = sources.filter { it.error != null }
    val unreadable get() = sources.filter { it.unreadable > 0 }
}

data class ScanLimits(val fileDepth: Int = 3, val folderDepth: Int = 8, val maxUnitsPerSource: Int = 5_000)

/**
 * Turns tracked source folders into [SaveUnit]s (design §4.4, §5). Read-only on emulator folders.
 * Hashes are recomputed only when size/mtime/file count changed — that is a cache key, not a sync
 * decision (design §7 forbids mtime for sync).
 */
class SaveScanner(
    private val index: SaveIndex,
    private val catalog: EmulatorCatalog,
    private val accesses: List<FileAccess>,
    private val clock: Clock,
    private val ids: IdGenerator,
    private val limits: ScanLimits,
) {
    @Inject constructor(
        index: SaveIndex,
        catalog: EmulatorCatalog,
        accesses: List<@JvmSuppressWildcards FileAccess>,
        clock: Clock,
        ids: IdGenerator,
    ) : this(index, catalog, accesses, clock, ids, ScanLimits())

    suspend fun scan(): ScanReport {
        val start = clock.millis()
        val profiles = catalog.profiles().associateBy { it.id }
        // A folder added before its emulator was hidden in this build stays in the database, unscanned.
        // One folder is read by one source only (the oldest): melonDS and WatermelonDS can both point
        // at the ROM folder, and the same file must not become two saves.
        val folders = mutableSetOf<String>()
        val results = index.enabledSources()
            .filter { it.emulatorId !in catalog.hidden }
            .sortedBy { it.id }
            .filter { folders.add(SaveLibrary.locationKey(it.candidate)) }
            .map { source ->
            try {
                scanSource(source, profiles[source.emulatorId])
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SourceScanResult(source.id, source.emulatorId, source.candidate.path, error = "${e::class.simpleName}: ${e.message}")
            }
        }
        return ScanReport(results, clock.millis() - start)
    }

    private suspend fun scanSource(source: SaveSource, profile: EmulatorProfile?): SourceScanResult {
        val c = source.candidate
        val base = SourceScanResult(source.id, source.emulatorId, c.path, emulatorName = profile?.displayName ?: source.emulatorId)
        val access = accesses.firstOrNull { it.method == source.method }
            ?: return base.copy(error = "Access method ${source.method} is not available")
        val root = when (val r = access.resolve(c.root, c.path, c.volume)) {
            is Resolution.Found -> if (r.isDirectory) r.ref else return base.copy(error = "Expected a folder")
            Resolution.NotFound -> return base.copy(error = "Folder not found")
            is Resolution.NoPermission -> return base.copy(error = r.reason)
            is Resolution.Unsupported -> return base.copy(error = r.reason)
        }
        val strategy = c.gameId ?: profile?.gameId ?: GameIdStrategy("fileNameStem")
        val console = c.console ?: profile?.consoles?.singleOrNull() ?: ConsoleId.UNKNOWN
        val existing = index.unitsOf(source.id).associateBy { it.relativePath }
        val now = clock.millis()

        val scanned = if (c.kind == SaveKind.FOLDER) {
            val pattern = strategy.pattern?.let(::Regex)
            access.list(root)
                .filter { it.isDirectory && (pattern == null || pattern.containsMatchIn(it.name)) }
                .take(limits.maxUnitsPerSource)
                .let { dirs ->
                    val romTitles = when (console) {
                        ConsoleId.N3DS -> threeDsRomTitles(access, c)
                        ConsoleId.WIIU -> wiiuRomTitles(access, c)
                        else -> emptyMap()
                    }
                    val view = FolderViews.forSource(access, source.emulatorId, c)
                    dirs.map { dir -> dir.relativePath to readable { scanFolder(access, source, dir, strategy, console, existing[dir.relativePath], now, romTitles, view) } }
                }
        } else {
            val extensions = c.extensions.map { it.lowercase() }.toSet().ifEmpty { KnownSaveExtensions.all }
            val excluded = c.excludeFiles.map { it.lowercase() }.toSet()
            access.walk(root, limits.fileDepth)
                .filter { !it.isDirectory && it.name.substringAfterLast('.', "").lowercase() in extensions && it.name.lowercase() !in excluded }
                .take(limits.maxUnitsPerSource)
                .toList()
                .let { files ->
                    // PS2 card games are named after the disc images on this device, looked up once per scan.
                    val discTitles = if (console == ConsoleId.PS2) ps2DiscTitles(access, c) else emptyMap()
                    files.map { file ->
                        file.relativePath to readable {
                            scanFile(access, source, file, strategy, console, existing[file.relativePath], now) { discTitles }
                        }
                    }
                }
        }
        val listed = scanned.map { it.first }.toSet()
        val unreadable = scanned.count { it.second == null }
        val scannedOk = scanned.mapNotNull { it.second }

        var added = 0
        var changed = 0
        scannedOk.forEach { (unit, game, status) ->
            mergeGame(game)
            unit.card?.saves?.forEach { mergeGame(it.game()) } // so covers are looked up per game
            index.upsertUnit(unit)
            when (status) {
                Change.ADDED -> added++
                Change.CHANGED -> changed++
                Change.SAME -> Unit
            }
        }
        // A file we could not open this time is still there: it is not "missing".
        val missing = existing.values.filter { it.presentLocally && it.relativePath !in listed }.map { it.saveId }
        if (missing.isNotEmpty()) index.markMissing(missing)
        return base.copy(found = scannedOk.size, added = added, changed = changed, missing = missing.size, unreadable = unreadable)
    }

    /**
     * Runs one file's scan; null when Android refuses to open it. DuckStation, for one, creates its
     * files readable by itself only, so "All files access" lists them but cannot read them.
     */
    private suspend fun <T> readable(block: suspend () -> T): T? = try {
        block()
    } catch (e: java.io.FileNotFoundException) {
        if (e.message?.contains("EACCES") == true || e.message?.contains("ermission denied") == true) null else throw e
    } catch (e: SecurityException) {
        null
    }

    private enum class Change { ADDED, CHANGED, SAME }

    private data class Scanned(val unit: SaveUnit, val game: Game, val change: Change)

    private suspend fun scanFile(
        access: FileAccess, source: SaveSource, file: FileEntry, strategy: GameIdStrategy, console: ConsoleId,
        previous: SaveUnit?, now: Long, discTitles: () -> Map<String, String> = { emptyMap() },
    ): Scanned {
        // A .gci is a GameCube save whatever rule the source carries: a folder added by hand, or a source
        // snapshot from an older catalog, would otherwise name it after the file ("gc4sword").
        val isGci = file.name.endsWith(".gci", ignoreCase = true)
        val effective = if (isGci) GameIdStrategy("gciFile") else strategy
        val metaTitle = if (isGci) NintendoSaveMeta.gciTitle(access.openRead(file.ref)) else null
        val id = GameIdentifier.identify(effective, if (isGci) ConsoleId.GAMECUBE else console, file.relativePath, isFolder = false, metadataTitle = metaTitle)
        val sameFingerprint = previous != null && previous.sizeBytes == file.sizeBytes && previous.lastModified == file.lastModified
        val hash = if (sameFingerprint) previous!!.localHash else ContentHasher.sha256(access.openRead(file.ref))
        // A memory card image (PS2, PS1): list the games on it (re-read only when the file changed).
        val card = if (MemoryCards.mightBeCard(file.name, file.sizeBytes)) {
            if (sameFingerprint && previous!!.card != null) previous.card
            else runCatching { access.openRead(file.ref).use { MemoryCards.read(it.readBytes()) } }.getOrNull()?.namedAfter(file.name)
        } else {
            null
        }?.let { c ->
            // A PS2 save's own label names the save ("SILENT HILL 3 File"); the disc image with the same
            // serial names the game ("Silent Hill 3 (USA)…"). Applied on every scan, also to a cached card.
            // Without the disc here, a disc name the card had before (shared by another device) stays.
            val titles = if (c.saves.any { it.console == ConsoleId.PS2 && it.gameCode != null }) discTitles() else emptyMap()
            val before = previous?.card?.saves.orEmpty().filter { it.titleFromDisc }.associateBy { it.folder }
            c.copy(
                saves = c.saves.map { s ->
                    val disc = s.gameCode?.let { titles[it] }
                    val kept = before[s.folder]?.takeIf { it.gameCode == s.gameCode }
                    when {
                        disc != null -> s.copy(title = GameIdentifier.cleanTitle(disc), titleFromDisc = true)
                        s.titleFromDisc -> s
                        kept != null -> s.copy(title = kept.title, titleFromDisc = true)
                        else -> s
                    }
                },
            )
        }
        val scanned = build(source, id.game, id.slotLabel, file.relativePath, isFolder = false, file.sizeBytes, file.lastModified, 1, hash, previous, now)
        return scanned.copy(unit = scanned.unit.copy(card = card))
    }

    private suspend fun scanFolder(
        access: FileAccess, source: SaveSource, dir: FileEntry, strategy: GameIdStrategy, console: ConsoleId,
        previous: SaveUnit?, now: Long, romTitles: Map<String, String> = emptyMap(), view: FolderView = FolderView.Identity,
    ): Scanned {
        // Only the files of the cloud view count (Cemu: not other accounts' folders), under their cloud paths.
        val inView = access.walk(dir.ref, limits.folderDepth).filter { !it.isDirectory }.toList()
            .mapNotNull { f -> view.toCloud(f.relativePath)?.let { f to it } }
        val files = inView.map { it.first }
        val size = files.sumOf { it.sizeBytes }
        val mtime = files.maxOfOrNull { it.lastModified } ?: dir.lastModified
        val sameFingerprint = previous != null && previous.sizeBytes == size && previous.lastModified == mtime && previous.fileCount == files.size
        val hash = if (sameFingerprint) {
            previous!!.localHash
        } else {
            ContentHasher.treeHash(inView.map { (f, cloudPath) -> ContentHasher.TreeFile(cloudPath, f.sizeBytes, ContentHasher.sha256(access.openRead(f.ref))) })
        }
        val sfoTitle = files.firstOrNull { it.relativePath.equals("PARAM.SFO", ignoreCase = true) }
            ?.let { sfo -> runCatching { access.openRead(sfo.ref).use { it.readUpTo(64 * 1024) } }.getOrNull() }
            ?.let(ParamSfo::title)
        val bannerTitle = files.firstOrNull { it.relativePath.equals("data/banner.bin", ignoreCase = true) }
            ?.let { banner -> runCatching { access.openRead(banner.ref).use { it.readUpTo(0x60) } }.getOrNull() }
            ?.let(NintendoSaveMeta::wiiBannerTitle)
        // 3DS: the ROM's file name ("Fire Emblem - Awakening (Europe)") reads best and finds covers;
        // the SMDH name from the game's extra data is next; else the title ID.
        val romTitle = romTitles[dir.name.lowercase()]?.let { GameIdentifier.displayTitle(it, console) }
        val smdhTitle = if (console == ConsoleId.N3DS && romTitle == null) threeDsTitle(access, source.candidate, dir.name) else null
        // Wii U: the save's own meta/meta.xml names the game ("THE LEGEND OF ZELDA The Wind Waker HD").
        val wiiuTitle = if (console == ConsoleId.WIIU && romTitle == null) {
            files.firstOrNull { it.relativePath.equals("meta/meta.xml", ignoreCase = true) }
                ?.let { m -> runCatching { access.openRead(m.ref).use { it.readUpTo(64 * 1024) } }.getOrNull() }
                ?.let(NintendoSaveMeta::wiiuMetaTitle)
        } else {
            null
        }
        val id = GameIdentifier.identify(strategy, console, dir.relativePath, isFolder = true, metadataTitle = sfoTitle ?: bannerTitle ?: romTitle ?: smdhTitle ?: wiiuTitle)
        return build(source, id.game, id.slotLabel, dir.relativePath, isFolder = true, size, mtime, files.size, hash, previous, now)
    }

    /**
     * Wii U save folder ("10143500") → the game file's name, from Cemu's title_list_cache.xml next to
     * mlc01: each title's titleId and the path of its .wua/.wux/.rpx ("…/The Legend of Zelda - The Wind
     * Waker HD (USA).wua"). File names read and find covers better than the save's all-caps meta name.
     */
    private suspend fun wiiuRomTitles(access: FileAccess, c: SaveCandidate): Map<String, String> = runCatching {
        val base = c.path.trim('/').substringBefore("/mlc01", missingDelimiterValue = "").ifEmpty { return@runCatching emptyMap() }
        val found = (access.resolve(c.root, "$base/title_list_cache.xml", c.volume) as? Resolution.Found)?.takeIf { !it.isDirectory }
            ?: return@runCatching emptyMap()
        val xml = access.openRead(found.ref).use { it.readUpTo(1 shl 20) }.toString(Charsets.UTF_8)
        NintendoSaveMeta.wiiuTitleList(xml)
    }.getOrDefault(emptyMap())

    /**
     * PS2 serial ("SLUS-20622") → disc image name without extension, for the .iso images this device
     * has. ARMSX2/NetherSX2 keep their game folders in a private settings file, so the usual places
     * are searched on every storage volume — a "PS2" folder at the top or inside Games/ROMs — plus a
     * "PS2" folder next to the parent of any tracked folder. Folder names are compared without case and
     * stray spaces (an SD card's "Games /PS2"). Only the first few sectors of each image are read;
     * results are kept per file.
     */
    private suspend fun ps2DiscTitles(access: FileAccess, c: SaveCandidate): Map<String, String> = runCatching {
        val sources = index.enabledSources()
        val volumes = (listOf<String?>(null, c.volume) + runCatching { access.volumes() }.getOrDefault(emptyList()) + sources.map { it.candidate.volume }).distinct()
        val dirs = linkedSetOf<Pair<String, String?>>()
        suspend fun listDirs(path: String, volume: String?): List<String> =
            (access.resolve(StorageRoot.SHARED_STORAGE, path, volume) as? Resolution.Found)?.takeIf { it.isDirectory }
                ?.let { found -> runCatching { access.list(found.ref) }.getOrDefault(emptyList()) }
                .orEmpty().filter { it.isDirectory }.map { it.name }
        fun join(parent: String, name: String) = if (parent.isEmpty()) name else "$parent/$name"
        for (v in volumes) {
            for (top in listDirs("", v)) {
                val name = top.trim().lowercase()
                if (name in PS2_FOLDERS) dirs += top to v
                if (name in ROM_FOLDERS) listDirs(top, v).filter { it.trim().lowercase() in PS2_FOLDERS }.forEach { dirs += "$top/$it" to v }
            }
        }
        for (s in sources.filter { it.candidate.root == StorageRoot.SHARED_STORAGE }) {
            val parent = s.candidate.path.trim('/').substringBeforeLast('/', "").ifEmpty { continue }
            listDirs(parent, s.candidate.volume).filter { it.trim().lowercase() in PS2_FOLDERS }.forEach { dirs += join(parent, it) to s.candidate.volume }
        }
        val titles = HashMap<String, String>()
        for ((dir, volume) in dirs) {
            val ref = (access.resolve(StorageRoot.SHARED_STORAGE, dir, volume) as? Resolution.Found)?.takeIf { it.isDirectory }?.ref ?: continue
            access.walk(ref, 2)
                .filter { !it.isDirectory && it.name.endsWith(".iso", ignoreCase = true) }
                .take(1000)
                .collect { iso ->
                    val key = "${iso.ref.id}|${iso.sizeBytes}|${iso.lastModified}"
                    val serial = discSerials.getOrPut(key) { Ps2Iso.serial { access.openRead(iso.ref) } ?: "" }
                    if (serial.isNotEmpty()) titles.putIfAbsent(serial, iso.name.substringBeforeLast('.'))
                }
        }
        titles
    }.getOrDefault(emptyMap())

    private companion object {
        val PS2_FOLDERS = setOf("ps2", "playstation 2", "sony - playstation 2")
        val ROM_FOLDERS = setOf("games", "roms", "isos")
    }

    /** Disc image → serial ("" when it has none), kept for the life of the app: images don't change. */
    private val discSerials = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * Save folder name ("0009f100") → ROM file name without extension, for the 3DS ROMs this device
     * has: in the emulator's user folder (Azahar users often keep them there, e.g. Games/3DS/Apps) and
     * in the folders Citra lists in its gamelist.bin. Only the first 0x200 bytes of a ROM are read.
     */
    private suspend fun threeDsRomTitles(access: FileAccess, c: SaveCandidate): Map<String, String> = runCatching {
        val userRoot = c.path.trim('/').substringBefore("/sdmc/", missingDelimiterValue = "").ifEmpty { return@runCatching emptyMap() }
        val dirs = linkedMapOf<String, Int>(userRoot to 2)
        (access.resolve(c.root, "$userRoot/gamelist.bin", c.volume) as? Resolution.Found)?.takeIf { !it.isDirectory }?.let { found ->
            val listed = access.openRead(found.ref).use { java.util.zip.GZIPInputStream(it).readUpTo(1 shl 20) }.toString(Charsets.UTF_8)
            listed.split(';').map { it.trim().substringBeforeLast('/') }
                .mapNotNull { it.removePrefix("/storage/emulated/0/").takeIf { p -> p != it && p.isNotEmpty() } }
                .distinct().forEach { dirs.putIfAbsent(it, 1) }
        }
        val titles = HashMap<String, String>()
        for ((dir, depth) in dirs) {
            val ref = (access.resolve(if (dir == userRoot) c.root else StorageRoot.SHARED_STORAGE, dir, c.volume) as? Resolution.Found)
                ?.takeIf { it.isDirectory }?.ref ?: continue
            access.walk(ref, depth)
                .filter { !it.isDirectory && it.name.substringAfterLast('.', "").lowercase() in ThreeDsRom.EXTENSIONS }
                .take(500)
                .collect { rom ->
                    val folder = runCatching { access.openRead(rom.ref).use { it.readUpTo(ThreeDsRom.HEADER_BYTES) } }.getOrNull()
                        ?.let(ThreeDsRom::titleFolder) ?: return@collect
                    titles.putIfAbsent(folder, rom.name.substringBeforeLast('.'))
                }
        }
        titles
    }.getOrDefault(emptyMap())

    /**
     * A 3DS save folder (…/title/00040000/<titleId>) holds no name; the game's extra data next to it
     * usually does: …/extdata/00000000/<titleId / 0x100>/icon is an SMDH header ("0007af00" → "000007AF").
     * Null for a game without extra data: it is then shown by its title ID.
     */
    private suspend fun threeDsTitle(access: FileAccess, c: SaveCandidate, titleDir: String): String? = runCatching {
        val suffix = "title/00040000"
        val path = c.path.trim('/')
        if (!path.endsWith(suffix, ignoreCase = true)) return@runCatching null
        val extdataId = (titleDir.toLongOrNull(16) ?: return@runCatching null) shr 8
        val base = path.dropLast(suffix.length) + "extdata/00000000/"
        listOf("%08X".format(extdataId), "%08x".format(extdataId)).firstNotNullOfOrNull { id ->
            (access.resolve(c.root, "$base$id/icon", c.volume) as? Resolution.Found)?.takeIf { !it.isDirectory }
        }?.let { found -> access.openRead(found.ref).use { it.readUpTo(0x2000) } }?.let(NintendoSaveMeta::smdhTitle)
    }.getOrNull()

    private fun build(
        source: SaveSource, game: Game, slot: String?, relativePath: String, isFolder: Boolean,
        size: Long, mtime: Long, count: Int, hash: String, previous: SaveUnit?, now: Long,
    ): Scanned {
        val unit = SaveUnit(
            saveId = previous?.saveId ?: ids.newId(),
            gameKey = game.gameKey,
            emulatorId = source.emulatorId,
            sourceId = source.id,
            kind = source.candidate.kind,
            slotLabel = slot,
            relativePath = relativePath,
            isFolder = isFolder,
            sizeBytes = size,
            lastModified = mtime,
            fileCount = count,
            localHash = hash,
            presentLocally = true,
            lastSyncedVersionId = previous?.lastSyncedVersionId,
            status = previous?.status ?: ua.jenchen.saveshelf.core.model.SyncStatus.LOCAL_ONLY,
            scannedAt = now,
        )
        val change = when {
            previous == null -> Change.ADDED
            previous.localHash != hash || !previous.presentLocally -> Change.CHANGED
            else -> Change.SAME
        }
        return Scanned(unit, game, change)
    }

    /** Keeps a better title we already know (e.g. from PARAM.SFO) over a bare title ID. */
    private suspend fun mergeGame(game: Game) {
        val old = index.game(game.gameKey)
        var merged = if (old != null && game.title == game.titleId && old.title != old.titleId) {
            game.copy(title = old.title)
        } else {
            game
        }
        // Saves of one game from different releases (USA + Europe): the game has no single region.
        // An unknown region on either side (e.g. a game first created from cloud metadata) is not a conflict.
        merged = when {
            old?.region != null && merged.region != null && old.region != merged.region -> merged.copy(region = null)
            merged.region == null -> merged.copy(region = old?.region)
            else -> merged
        }
        if (merged != old) index.upsertGame(merged)
    }
}
