package ua.jenchen.saveshelf.data.saves

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ua.jenchen.saveshelf.core.model.AccessMethod
import ua.jenchen.saveshelf.core.model.ConsoleId
import ua.jenchen.saveshelf.core.model.GameIdStrategy
import ua.jenchen.saveshelf.core.model.SaveCandidate
import ua.jenchen.saveshelf.core.model.SaveKind
import ua.jenchen.saveshelf.core.model.SaveSource
import ua.jenchen.saveshelf.core.model.StorageRoot
import ua.jenchen.saveshelf.core.testing.FakeFileAccess
import ua.jenchen.saveshelf.data.saves.identify.NintendoSaveMeta

class CemuTest {
    @Test
    fun `the active account travels as user-account, other accounts stay out`() {
        val view = CemuAccountView("80000002")
        assertEquals("user/account/cking.sav", view.toCloud("user/80000002/cking.sav"))
        assertEquals("user/common/common.bin", view.toCloud("user/common/common.bin"))
        assertEquals("meta/meta.xml", view.toCloud("meta/meta.xml"))
        assertNull(view.toCloud("user/80000001/cking.sav"))
        assertEquals("user/80000001/cking.sav", CemuAccountView("80000001").toLocal("user/account/cking.sav"))
    }

    @Test
    fun `the active account comes from settings xml`() {
        // Real values: the AYN Thor's Cemu (2147483650) and the Odin3's (2147483649).
        assertEquals("80000002", CemuAccountView.accountFromSettings("<Account>\n  <PersistentId>2147483650</PersistentId>\n</Account>"))
        assertEquals("80000001", CemuAccountView.accountFromSettings("<PersistentId>2147483649</PersistentId>"))
        assertNull(CemuAccountView.accountFromSettings("<content/>"))
    }

    @Test
    fun `game names come from cemu's title list and from a save's meta xml`() {
        val list = """
            <title_list>
             <title titleId="0005000010143500" version="0">
              <name>THE LEGEND OF ZELDA The Wind Waker HD</name>
              <path>content://com.android.externalstorage.documents/tree/primary%3AGames%2FWiiU/document/primary%3AGames/WiiU/The%20Legend%20of%20Zelda%20-%20The%20Wind%20Waker%20HD%20(USA).wua</path>
             </title>
             <title titleId="0005000E10143500" version="16"><path>/storage/emulated/0/Games/WiiU/update.wua</path></title>
            </title_list>
        """.trimIndent()
        assertEquals(mapOf("10143500" to "The Legend of Zelda - The Wind Waker HD (USA)"), NintendoSaveMeta.wiiuTitleList(list))
        val meta = "<menu><longname_en type=\"string\" length=\"512\">THE LEGEND OF ZELDA\nThe Wind Waker HD</longname_en><shortname_en>The Wind Waker HD</shortname_en></menu>"
        assertEquals("THE LEGEND OF ZELDA The Wind Waker HD", NintendoSaveMeta.wiiuMetaTitle(meta.toByteArray()))
    }

    @Test
    fun `one save under different accounts on two devices has one hash and its rom name`() = runTest {
        val base = "Android/data/info.cemu.cemu/files"
        val saves = "$base/mlc01/usr/save/00050000"
        fun device(account: Long, accountDir: String, extra: Boolean): FakeFileAccess = FakeFileAccess(AccessMethod.ALL_FILES)
            .addFile("$base/settings.xml", "<Account><PersistentId>$account</PersistentId></Account>")
            .addFile("$base/title_list_cache.xml", "<title_list><title titleId=\"0005000010143500\"><path>/x/Wind Waker HD (USA).wua</path></title></title_list>")
            .addFile("$saves/10143500/meta/meta.xml", "<longname_en>THE LEGEND OF ZELDA</longname_en>")
            .addFile("$saves/10143500/user/$accountDir/cking.sav", "progress")
            .also { if (extra) it.addFile("$saves/10143500/user/80000003/cking.sav", "someone else") }
        val source = SaveSource(
            1, "cemu",
            SaveCandidate(saves, StorageRoot.APP_SPECIFIC_EXTERNAL, SaveKind.FOLDER, console = ConsoleId.WIIU, gameId = GameIdStrategy("titleIdFolder", "^[0-9a-fA-F]{8}$")),
            AccessMethod.ALL_FILES,
        )
        val hashes = listOf(device(2147483650, "80000002", extra = false), device(2147483649, "80000001", extra = true)).map { fs ->
            val index = SaveScannerTest.FakeIndex(mutableListOf(source))
            SaveScanner(index, emptyCatalog, listOf(fs), java.time.Clock.systemUTC(), { "id" }, ScanLimits()).scan()
            val unit = index.units.values.single()
            assertEquals("Wind Waker HD", index.games.getValue(unit.gameKey).title)
            assertEquals("wiiu:10143500", unit.gameKey)
            unit.localHash
        }
        assertEquals(hashes[0], hashes[1])
    }

    private val emptyCatalog = object : ua.jenchen.saveshelf.data.emulators.EmulatorCatalog {
        override suspend fun profiles() = emptyList<ua.jenchen.saveshelf.core.model.EmulatorProfile>()
    }
}
