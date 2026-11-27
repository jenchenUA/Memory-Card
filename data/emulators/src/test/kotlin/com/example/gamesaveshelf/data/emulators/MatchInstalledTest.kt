package com.example.gamesaveshelf.data.emulators

import com.example.gamesaveshelf.core.model.ConsoleId
import com.example.gamesaveshelf.core.model.EmulatorProfile
import com.example.gamesaveshelf.core.model.SaveCandidate
import com.example.gamesaveshelf.core.model.SaveKind
import org.junit.Assert.assertEquals
import org.junit.Test

class MatchInstalledTest {
    @Test
    fun `returns one entry per installed package`() {
        val ra = EmulatorProfile("retroarch", "RetroArch", listOf("com.retroarch", "com.retroarch.aarch64"), listOf(ConsoleId.SNES),
            listOf(SaveCandidate("RetroArch/saves", kind = SaveKind.BATTERY)))
        val pp = EmulatorProfile("ppsspp", "PPSSPP", listOf("org.ppsspp.ppsspp"), listOf(ConsoleId.PSP),
            listOf(SaveCandidate("PSP/SAVEDATA", kind = SaveKind.FOLDER)))
        val installed = setOf("com.retroarch.aarch64")
        val lookup = object : PackageLookup {
            override fun find(packageName: String) = if (packageName in installed) PackageMeta(packageName, "1.0", 10) else null
        }
        val result = matchInstalled(listOf(ra, pp), lookup)
        assertEquals(listOf("com.retroarch.aarch64"), result.map { it.packageName })
        assertEquals("retroarch", result.single().profile.id)
    }
}
