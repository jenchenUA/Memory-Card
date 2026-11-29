package ua.jenchen.saveshelf.data.art

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ua.jenchen.saveshelf.core.database.GameDao
import ua.jenchen.saveshelf.core.database.SaveUnitDao
import java.io.IOException
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Finds covers for games that have none and stores the URL in games.artPath (design §9):
 * 1. SteamGridDB by title (needs the user's API key), 2. libretro thumbnail named like the ROM.
 * A definite miss is remembered as "none:<epoch day>" and retried after [retryDays]; network
 * errors are not remembered. Images are cached locally by the image loader only — never uploaded.
 */
@Singleton
class ArtResolver @Inject constructor(
    private val games: GameDao,
    private val units: SaveUnitDao,
    private val sgdb: SteamGridDb,
    private val libretro: LibretroThumbnails,
    private val settings: ArtSettings,
    private val clock: Clock,
) {
    private val mutex = Mutex()
    private val retryDays = 30L

    /** Returns how many games got a cover. A rejected SteamGridDB key aborts with [SteamGridDbAuthException]. */
    suspend fun resolveMissing(): Int = mutex.withLock {
        if (settings.artVersion() < ART_VERSION) {
            // Cover choice changed (v4: landscape covers for cartridges; v5: square ones for DS/3DS
            // cards; v6: square ones for SNES): search everything again once.
            games.clearArt()
            settings.setArtVersion(ART_VERSION)
        }
        val today = clock.millis() / DAY_MS
        val pending = games.all().filter { g ->
            val art = g.artPath
            art == null || (art.startsWith(NONE) && today - (art.removePrefix(NONE).toLongOrNull() ?: 0) >= retryDays)
        }
        if (pending.isEmpty()) return@withLock 0
        val key = settings.steamGridDbKey()
        val unitsByGame = units.enabledUnits().groupBy { it.gameKey }
        var found = 0
        for (game in pending) {
            var definite = true
            var url: String? = null
            if (key != null) {
                url = try {
                    sgdb.cover(key, game.title, game.console.artShape())?.imageUrl
                } catch (e: SteamGridDbAuthException) {
                    throw e
                } catch (e: IOException) {
                    definite = false
                    null
                }
            }
            if (url == null) {
                val repo = game.console.libretroRepo()
                val stem = unitsByGame[game.gameKey].orEmpty()
                    .firstOrNull { it.emulatorId == "retroarch" }
                    ?.relativePath?.substringAfterLast('/')?.substringBeforeLast('.')
                if (repo != null && stem != null) {
                    url = BoxartMatcher.romNameCandidates(stem).firstOrNull { libretro.exists(repo, it) }?.let { BoxartMatcher.url(repo, it) }
                }
            }
            when {
                url != null -> { games.setArt(game.gameKey, url); found++ }
                definite -> games.setArt(game.gameKey, "$NONE$today")
            }
        }
        found
    }

    /** Forget all covers and misses, e.g. after a SteamGridDB key was added: search again. */
    suspend fun forgetAll() = mutex.withLock { games.clearArt() }

    companion object {
        const val NONE = "none:"
        private const val ART_VERSION = 6
        private const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
