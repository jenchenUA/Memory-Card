package com.example.gamesaveshelf.data.emulators

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** `<queries>` in the manifest is maintained by hand; this keeps it in sync with the catalog. */
class QueriesMatchCatalogTest {
    @Test
    fun `every catalog package is declared in queries and vice versa`() {
        val catalogPackages = EmulatorCatalogParser.parse(File("src/main/assets/emulator_profiles.json").readText())
            .profiles.flatMap { it.packages }.toSortedSet()
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val queries = manifest.substringAfter("<queries>").substringBefore("</queries>")
        val declared = Regex("""<package\s+android:name="([^"]+)"""").findAll(queries).map { it.groupValues[1] }.toSortedSet()
        assertEquals("Синхронізуйте <queries> у data/emulators AndroidManifest.xml з каталогом", catalogPackages, declared)
    }
}
