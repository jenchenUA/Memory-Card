package ua.jenchen.saveshelf.data.art

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ua.jenchen.saveshelf.core.database.GameDao
import ua.jenchen.saveshelf.core.database.SaveUnitDao
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Finds box art for games that have none yet and stores its URL in games.artPath (design §9).
 * Misses are remembered as "none:<epoch day>" and retried after [retryDays]. Images themselves are
 * only cached locally by the image loader — never uploaded anywhere (design §9, copyright).
 */
@Singleton
class ArtResolver @Inject constructor(
    private val games: GameDao,
    private val units: SaveUnitDao,
    private val index: BoxartIndex,
    private val clock: Clock,
) {
    private val mutex = Mutex()
    private val retryDays = 30L

    /** Returns how many games got art. Network errors just leave games for the next run. */
    suspend fun resolveMissing(): Int = mutex.withLock {
        val today = clock.millis() / DAY_MS
        val pending = games.all().filter { g ->
            val art = g.artPath
            art == null || (art.startsWith(NONE) && today - (art.removePrefix(NONE).toLongOrNull() ?: 0) >= retryDays)
        }
        if (pending.isEmpty()) return@withLock 0
        val unitsByGame = units.enabledUnits().groupBy { it.gameKey }
        val lists = HashMap<String, Set<String>?>() // one fetch attempt per console per run
        var found = 0
        for (game in pending) {
            val repo = game.console.libretroRepo()
            if (repo == null) {
                games.setArt(game.gameKey, "$NONE$today")
                continue
            }
            // RetroArch names saves after the ROM, which is exactly the thumbnail name.
            val stem = unitsByGame[game.gameKey].orEmpty()
                .firstOrNull { it.emulatorId == "retroarch" }
                ?.relativePath?.substringAfterLast('/')?.substringBeforeLast('.')
            val names = if (repo in lists) lists[repo] else index.names(repo).also { lists[repo] = it }
            if (names != null) {
                val name = BoxartMatcher.match(names, game.title, game.region, stem)
                games.setArt(game.gameKey, name?.let { BoxartMatcher.url(repo, it) } ?: "$NONE$today")
                if (name != null) found++
            } else {
                // No list (offline or rate-limited): try likely names directly; a miss is not
                // remembered, so the list-based search runs next time.
                val name = BoxartMatcher.directCandidates(game.title, game.region, stem).firstOrNull { index.exists(repo, it) }
                if (name != null) {
                    games.setArt(game.gameKey, BoxartMatcher.url(repo, name))
                    found++
                }
            }
        }
        found
    }

    companion object {
        const val NONE = "none:"
        private const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
