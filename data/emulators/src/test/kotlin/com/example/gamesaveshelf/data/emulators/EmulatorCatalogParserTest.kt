package com.example.gamesaveshelf.data.emulators

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class EmulatorCatalogParserTest {

    private val assetText = File("src/main/assets/emulator_profiles.json").readText()

    @Test
    fun `bundled catalog parses and is valid`() {
        val file = EmulatorCatalogParser.parse(assetText)
        assertEquals(1, file.schemaVersion)
        val ids = file.profiles.map { it.id }
        assertTrue(ids.containsAll(listOf("retroarch", "ppsspp", "duckstation", "dolphin", "nethersx2", "citra", "melonds")))
    }

    @Test
    fun `duplicate ids are rejected`() {
        val text = """{"schemaVersion":1,"profiles":[
            {"id":"a","displayName":"A","packages":["p.a"],"consoles":["psp"],"saveCandidates":[{"path":"x","kind":"folder"}]},
            {"id":"a","displayName":"B","packages":["p.b"],"consoles":["psp"],"saveCandidates":[{"path":"y","kind":"folder"}]}
        ]}"""
        expectInvalid(text, "дубль id")
    }

    @Test
    fun `absolute paths and missing packages are rejected`() {
        val text = """{"schemaVersion":1,"profiles":[
            {"id":"a","displayName":"A","packages":[],"consoles":["psp"],"saveCandidates":[{"path":"/sdcard/x","kind":"folder"}]}
        ]}"""
        expectInvalid(text, "немає packages")
        expectInvalid(text, "відносним")
    }

    @Test
    fun `broken json gives readable error`() {
        expectInvalid("{ not json", "пошкоджено")
    }

    @Test
    fun `unknown fields are ignored for forward compatibility`() {
        val text = """{"schemaVersion":1,"future":true,"profiles":[
            {"id":"a","displayName":"A","packages":["p.a"],"consoles":["psp"],"newField":1,
             "saveCandidates":[{"path":"x","kind":"folder","extra":"y"}]}
        ]}"""
        assertEquals("a", EmulatorCatalogParser.parse(text).profiles.single().id)
    }

    private fun expectInvalid(text: String, fragment: String) {
        try {
            EmulatorCatalogParser.parse(text)
            fail("expected InvalidCatalogException")
        } catch (e: InvalidCatalogException) {
            assertTrue("'${e.message}' should contain '$fragment'", e.message!!.contains(fragment))
        }
    }
}
