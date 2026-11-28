package ua.jenchen.saveshelf.data.sync

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import ua.jenchen.saveshelf.core.model.SyncStatus
import ua.jenchen.saveshelf.core.sync.VersionGraph
import ua.jenchen.saveshelf.core.testing.FakeCloudProvider
import ua.jenchen.saveshelf.data.saves.hash.ContentHasher
import kotlin.random.Random

/**
 * Design §13: random sequences of edits and syncs on 2–3 devices must never lose a save.
 *
 * Invariants checked after every step:
 * - a sync action (push, pull, resolve) never destroys content: everything the device had right
 *   before it is afterwards on the device, in its backups, or in the cloud;
 * - the cloud only grows: a content hash once uploaded never disappears.
 * Edits and deletions are the user's (or emulator's) own actions and may of course drop content.
 */
class SyncPropertyTest {

    private val paths = listOf("RetroArch/saves/Metroid.srm", "RetroArch/saves/mGBA/Zelda.srm")

    @Test
    fun `no save is ever lost and devices converge`() {
        repeat(150) { seed -> runScenario(seed) }
        // Guard against a vacuous run: the random walks must actually hit the interesting paths.
        assertTrue("conflicts resolved: $resolved", resolved > 50)
        assertTrue("downloads over a local file: $overwrites", overwrites > 30)
    }

    private var resolved = 0
    private var overwrites = 0

    private fun runScenario(seed: Int) = runTest {
        val rnd = Random(seed)
        val cloud = FakeCloudProvider()
        val clock = TestClock()
        val devices = List(2 + rnd.nextInt(2)) { Device("D$it", cloud, clock) }
        var counter = 0
        val log = mutableListOf<String>()
        var cloudSoFar = emptySet<String>()

        fun contents(d: Device) = paths.mapNotNull { d.fs.read(it) }.map(ContentHasher::sha256).toSet()

        fun recoverable(d: Device) = contents(d) + d.backups.all.map { it.first.contentHash } + cloud.allContentHashes()

        suspend fun syncStep(d: Device, what: String, action: suspend () -> Unit) {
            val before = contents(d)
            action()
            log += what
            val lost = before - recoverable(d)
            if (lost.isNotEmpty()) fail("seed=$seed ${d.name} lost ${lost.size} save(s) in: $what\n${log.joinToString("\n")}")
            val cloudNow = cloud.allContentHashes()
            if (!cloudNow.containsAll(cloudSoFar)) fail("seed=$seed cloud lost a version in: $what\n${log.joinToString("\n")}")
            cloudSoFar = cloudNow
        }

        repeat(30) { step ->
            val d = devices[rnd.nextInt(devices.size)]
            when (rnd.nextInt(10)) {
                in 0..3 -> {
                    val path = paths[rnd.nextInt(paths.size)]
                    d.write(path, "${d.name}-${++counter}")
                    log += "$step ${d.name} write $path"
                }
                in 4..5 -> syncStep(d, "$step ${d.name} push") { d.push() }
                in 6..7 -> syncStep(d, "$step ${d.name} pull") {
                    val backupsBefore = d.backups.all.size
                    d.pull()
                    if (d.backups.all.size > backupsBefore) overwrites++
                }
                8 -> syncStep(d, "$step ${d.name} resolve") {
                    d.scan()
                    val conflict = d.index.units.values.firstOrNull { it.status == SyncStatus.CONFLICT } ?: return@syncStep
                    val heads = VersionGraph(cloud.saves().first { it.meta.saveId == conflict.saveId }.versions).heads
                    val choice = if (rnd.nextBoolean()) ConflictChoice.KeepLocal else ConflictChoice.KeepCloud(heads.random(rnd).versionId)
                    if (d.engine.resolve(conflict.saveId, choice).outcome == Outcome.RESOLVED) resolved++
                    log += "   -> $choice"
                }
                else -> {
                    val path = paths[rnd.nextInt(paths.size)]
                    d.fs.remove(path)
                    log += "$step ${d.name} delete $path"
                }
            }
        }

        // Quiesce: everyone pushes, conflicts are resolved by keeping local, everyone pulls.
        repeat(4) { round ->
            for (d in devices) {
                syncStep(d, "quiesce $round ${d.name} push+resolve") {
                    d.push()
                    d.index.units.values.filter { it.status == SyncStatus.CONFLICT }.forEach { d.engine.resolve(it.saveId, ConflictChoice.KeepLocal) }
                }
            }
            for (d in devices) syncStep(d, "quiesce $round ${d.name} pull") {
                val backupsBefore = d.backups.all.size
                d.pull()
                if (d.backups.all.size > backupsBefore) overwrites++
            }
        }

        for (save in cloud.saves()) {
            val head = VersionGraph(save.versions).heads.singleOrNull() ?: fail("seed=$seed ${save.meta.relativePath} has several heads").let { return@runTest }
            for (d in devices) {
                val path = "RetroArch/saves/${save.meta.relativePath}"
                val local = d.fs.read(path)
                // A device where the file was deleted keeps it deleted (deletion is never synced, design §11).
                if (local != null) assertEquals("seed=$seed ${d.name} $path", head.contentHash, ContentHasher.sha256(local))
            }
        }
    }
}
