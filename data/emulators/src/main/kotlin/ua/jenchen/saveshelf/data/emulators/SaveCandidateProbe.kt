package ua.jenchen.saveshelf.data.emulators

import ua.jenchen.saveshelf.core.files.FileAccess
import ua.jenchen.saveshelf.core.files.FileEntry
import ua.jenchen.saveshelf.core.files.FileRef
import ua.jenchen.saveshelf.core.files.Resolution
import ua.jenchen.saveshelf.core.model.GameIdStrategy
import ua.jenchen.saveshelf.core.model.KnownSaveExtensions
import ua.jenchen.saveshelf.core.model.ProbeOutcome
import ua.jenchen.saveshelf.core.model.ProbeResult
import ua.jenchen.saveshelf.core.model.SaveCandidate
import ua.jenchen.saveshelf.core.model.SaveKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.withTimeout
import javax.inject.Inject

data class ProbeLimits(
    val maxDepth: Int = 5,
    val maxEntries: Int = 10_000,
    val timeoutMs: Long = 30_000,
    val sampleSize: Int = 5,
)

/**
 * Checks whether a save candidate is reachable with a given access method and how many saves it
 * holds (design §4.4 step 5). Read-only.
 */
class SaveCandidateProbe(private val limits: ProbeLimits) {

    @Inject constructor() : this(ProbeLimits())

    suspend fun probe(
        emulatorId: String,
        candidate: SaveCandidate,
        gameId: GameIdStrategy,
        access: FileAccess,
        clock: () -> Long = System::currentTimeMillis,
    ): ProbeResult {
        val start = clock()
        fun result(outcome: ProbeOutcome, error: String? = null) = ProbeResult(
            emulatorId = emulatorId, candidate = candidate, method = access.method,
            outcome = outcome, error = error, durationMs = clock() - start,
        )
        return try {
            when (val r = access.resolve(candidate.root, candidate.path, candidate.volume)) {
                Resolution.NotFound -> result(ProbeOutcome.NOT_FOUND)
                is Resolution.NoPermission -> result(ProbeOutcome.PERMISSION_DENIED, r.reason)
                is Resolution.Unsupported -> result(ProbeOutcome.UNSUPPORTED, r.reason)
                is Resolution.Found -> {
                    if (!r.isDirectory) return result(ProbeOutcome.ERROR, "Очікувалась тека, а знайдено файл")
                    val count = withTimeout(limits.timeoutMs) { count(access, r.ref, candidate, gameId) }
                    ProbeResult(
                        emulatorId = emulatorId, candidate = candidate, method = access.method,
                        outcome = if (count.matched > 0) ProbeOutcome.OK else ProbeOutcome.EMPTY,
                        filesMatched = count.matched, totalBytes = count.bytes, sampleNames = count.samples,
                        truncated = count.truncated, durationMs = clock() - start,
                    )
                }
            }
        } catch (e: TimeoutCancellationException) {
            result(ProbeOutcome.ERROR, "Таймаут ${limits.timeoutMs} мс")
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            result(ProbeOutcome.PERMISSION_DENIED, e.message)
        } catch (e: Exception) {
            result(ProbeOutcome.ERROR, "${e::class.simpleName}: ${e.message}")
        }
    }

    private class Count(var matched: Int = 0, var bytes: Long = 0, val samples: MutableList<String> = mutableListOf(), var truncated: Boolean = false)

    private suspend fun count(access: FileAccess, dir: FileRef, candidate: SaveCandidate, gameId: GameIdStrategy): Count {
        val c = Count()
        if (candidate.kind == SaveKind.FOLDER) {
            // One save unit per game folder directly below the candidate (PPSSPP SAVEDATA, Wii/title…).
            val pattern = gameId.pattern?.let(::Regex)
            val dirs = access.list(dir).filter { it.isDirectory && (pattern == null || pattern.containsMatchIn(it.name)) }
            dirs.forEach { c.add(it, includeSize = false) }
            return c
        }
        val extensions = candidate.extensions.map { it.lowercase() }.toSet().ifEmpty { KnownSaveExtensions.all }
        val excluded = candidate.excludeFiles.map { it.lowercase() }.toSet()
        var seen = 0
        access.walk(dir, limits.maxDepth)
            .takeWhile { seen < limits.maxEntries }
            .collect { entry ->
                seen++
                val ext = entry.name.substringAfterLast('.', "").lowercase()
                if (!entry.isDirectory && ext in extensions && entry.name.lowercase() !in excluded) c.add(entry)
            }
        c.truncated = seen >= limits.maxEntries
        return c
    }

    private fun Count.add(entry: FileEntry, includeSize: Boolean = true) {
        matched++
        if (includeSize) bytes += entry.sizeBytes
        if (samples.size < limits.sampleSize) samples += entry.name
    }
}
