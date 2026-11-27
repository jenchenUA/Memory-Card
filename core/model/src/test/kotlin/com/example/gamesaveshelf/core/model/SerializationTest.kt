package com.example.gamesaveshelf.core.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SerializationTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `profile round-trips through json`() {
        val profile = EmulatorProfile(
            id = "ppsspp",
            displayName = "PPSSPP",
            packages = listOf("org.ppsspp.ppsspp"),
            consoles = listOf(ConsoleId.PSP),
            saveCandidates = listOf(
                SaveCandidate(path = "PSP/SAVEDATA", kind = SaveKind.FOLDER, verification = VerificationStatus.VERIFIED),
                SaveCandidate(
                    path = "Android/data/org.ppsspp.ppsspp/files/PSP/SAVEDATA",
                    root = StorageRoot.APP_SPECIFIC_EXTERNAL,
                    kind = SaveKind.FOLDER,
                    needs = AccessRequirement.SHIZUKU,
                ),
            ),
            gameId = GameIdStrategy("folderNamePrefix", "^[A-Z]{4}\\d{5}"),
        )
        val text = json.encodeToString(EmulatorProfile.serializer(), profile)
        assertEquals(profile, json.decodeFromString(EmulatorProfile.serializer(), text))
    }

    @Test
    fun `enums use camelCase wire names`() {
        val text = json.encodeToString(SaveCandidate.serializer(), SaveCandidate(
            path = "x", root = StorageRoot.APP_SPECIFIC_EXTERNAL, kind = SaveKind.MEMORY_CARD, needs = AccessRequirement.ALL_FILES,
        ))
        assertTrue(text, text.contains("\"appSpecificExternal\""))
        assertTrue(text, text.contains("\"memoryCard\""))
        assertTrue(text, text.contains("\"allFiles\""))
    }

    @Test
    fun `probe result round-trips`() {
        val result = ProbeResult(
            emulatorId = "retroarch",
            candidate = SaveCandidate(path = "RetroArch/saves", kind = SaveKind.BATTERY),
            method = AccessMethod.SAF,
            outcome = ProbeOutcome.OK,
            filesMatched = 3,
            totalBytes = 1024,
            sampleNames = listOf("Zelda.srm"),
        )
        val text = json.encodeToString(ProbeResult.serializer(), result)
        assertEquals(result, json.decodeFromString(ProbeResult.serializer(), text))
    }

    @Test
    fun `known extensions classify kinds`() {
        assertEquals(SaveKind.BATTERY, KnownSaveExtensions.kindOf("SRM"))
        assertEquals(SaveKind.MEMORY_CARD, KnownSaveExtensions.kindOf("mcd"))
        assertEquals(SaveKind.STATE, KnownSaveExtensions.kindOf("state12"))
        assertEquals(null, KnownSaveExtensions.kindOf("iso"))
    }
}
