package ua.jenchen.saveshelf.feature.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.jenchen.saveshelf.core.model.AccessMethod
import ua.jenchen.saveshelf.core.model.ProbeOutcome
import ua.jenchen.saveshelf.core.model.ProbeResult
import ua.jenchen.saveshelf.core.model.SaveCandidate
import ua.jenchen.saveshelf.core.model.SaveKind

class SetupRowTest {
    private val c = SaveCandidate("RetroArch/saves", kind = SaveKind.BATTERY)
    private fun r(m: AccessMethod, o: ProbeOutcome, n: Int = 0) = m to ProbeResult("ra", c, m, o, filesMatched = n)

    @Test
    fun `prefers SAF when both methods work`() {
        val row = SetupRow(c, mapOf(r(AccessMethod.SAF, ProbeOutcome.OK, 19), r(AccessMethod.ALL_FILES, ProbeOutcome.OK, 19)))
        assertEquals(AccessMethod.SAF, row.method)
        assertEquals(19, row.savesFound)
    }

    @Test
    fun `falls back to all files (Dolphin in Android-data)`() {
        val row = SetupRow(c, mapOf(r(AccessMethod.SAF, ProbeOutcome.UNSUPPORTED), r(AccessMethod.ALL_FILES, ProbeOutcome.OK, 6)))
        assertEquals(AccessMethod.ALL_FILES, row.method)
    }

    @Test
    fun `no working method means not trackable, and SAF denial offers a grant`() {
        val row = SetupRow(c, mapOf(r(AccessMethod.SAF, ProbeOutcome.PERMISSION_DENIED), r(AccessMethod.ALL_FILES, ProbeOutcome.PERMISSION_DENIED)))
        assertNull(row.method)
        assertTrue(row.needsSafGrant)
    }

    @Test
    fun `no grant offered when all files saw that the folder is missing`() {
        val row = SetupRow(c, mapOf(r(AccessMethod.SAF, ProbeOutcome.PERMISSION_DENIED), r(AccessMethod.ALL_FILES, ProbeOutcome.NOT_FOUND)))
        assertNull(row.method)
        assertFalse(row.needsSafGrant)
    }
}
