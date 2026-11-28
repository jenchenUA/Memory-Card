package ua.jenchen.saveshelf.data.art

import ua.jenchen.saveshelf.core.model.ConsoleId
import java.net.URLEncoder
import java.util.Locale

/** libretro-thumbnails repository per console ("Nintendo_-_Game_Boy_Advance"); null = no set. */
fun ConsoleId.libretroRepo(): String? = when (this) {
    ConsoleId.NES -> "Nintendo - Nintendo Entertainment System"
    ConsoleId.SNES -> "Nintendo - Super Nintendo Entertainment System"
    ConsoleId.GENESIS -> "Sega - Mega Drive - Genesis"
    ConsoleId.GB -> "Nintendo - Game Boy"
    ConsoleId.GBC -> "Nintendo - Game Boy Color"
    ConsoleId.GBA -> "Nintendo - Game Boy Advance"
    ConsoleId.N64 -> "Nintendo - Nintendo 64"
    ConsoleId.NDS -> "Nintendo - Nintendo DS"
    ConsoleId.N3DS -> "Nintendo - Nintendo 3DS"
    ConsoleId.GAMECUBE -> "Nintendo - GameCube"
    ConsoleId.WII -> "Nintendo - Wii"
    ConsoleId.SWITCH -> null
    ConsoleId.PS1 -> "Sony - PlayStation"
    ConsoleId.PS2 -> "Sony - PlayStation 2"
    ConsoleId.PSP -> "Sony - PlayStation Portable"
    ConsoleId.DREAMCAST -> "Sega - Dreamcast"
    ConsoleId.UNKNOWN -> null
}?.replace(' ', '_')

/**
 * Picks the libretro boxart name for a game (pure, unit-tested). Thumbnail names follow
 * No-Intro / Redump: "Legend of Zelda, The - The Minish Cap (USA)", with characters not allowed in file names replaced by "_".
 */
object BoxartMatcher {

    /**
     * @param names boxart file names of the console's set, without ".png".
     * @param fileStem the save's file name without extension, when it is a ROM name (RetroArch).
     */
    fun match(names: Collection<String>, title: String, region: String?, fileStem: String? = null): String? {
        if (names.isEmpty()) return null
        // 1. The save file is named after the ROM: try it as is, then without [hacks/translations].
        fileStem?.let { stem ->
            listOf(stem, stripBrackets(stem), stripBrackets(stem).replace(Regex("""\s*\((patched|\d+)\)"""), ""))
                .map { safe(it.trim()) }
                .firstOrNull { it in names }
                ?.let { return it }
        }
        // 2. Same base title, region preferred.
        val wanted = base(title)
        if (wanted.isEmpty()) return null
        val byBase = names.groupBy { base(it) }
        byBase[wanted]?.let { return pickRegion(it, region) }
        // 3. Fallback: one title starts or ends with the other — "LittleBigPlanet Portable", or a save
        //    that names only the subtitle ("Four Swords Adventures" for "The Legend of Zelda - …").
        if (wanted.length >= 6) {
            val loose = byBase.filterKeys {
                it.startsWith(wanted) || (it.length >= 6 && wanted.startsWith(it)) || (wanted.length >= 10 && it.endsWith(wanted))
            }
                .minByOrNull { (k, _) -> kotlin.math.abs(k.length - wanted.length) }
            loose?.let { return pickRegion(it.value, region) }
        }
        return null
    }

    /**
     * Names to try one by one when the set's list is unavailable (GitHub API rate limit):
     * the ROM-named file stem first, then "Title (Region)".
     */
    fun directCandidates(title: String, region: String?, fileStem: String?): List<String> = buildList {
        fileStem?.let { stem ->
            add(stem)
            add(stripBrackets(stem))
            add(stripBrackets(stem).replace(Regex("""\s*\((patched|\d+)\)"""), ""))
        }
        val clean = title.replace("™", "").replace("®", "").trim()
        val noIntro = Regex("""^(The|A|An) (.+?)( - .*)?$""").matchEntire(clean)
            ?.let { m -> "${m.groupValues[2]}, ${m.groupValues[1]}${m.groupValues[3]}" } ?: clean
        listOfNotNull(region, "USA", "Europe", "Japan").distinct().forEach { add("$noIntro ($it)") }
    }.map { safe(it.trim()) }.distinct()

    fun url(repo: String, name: String): String =
        "https://raw.githubusercontent.com/libretro-thumbnails/$repo/master/Named_Boxarts/" +
            URLEncoder.encode(name, "UTF-8").replace("+", "%20").replace("%28", "(").replace("%29", ")").replace("%2C", ",") + ".png"

    /** Title without tags and articles, lowercase alphanumerics: "Legend of Zelda, The - X (USA)" → "thelegendofzeldax". */
    internal fun base(name: String): String {
        var t = name.replace(Regex("""\s*(\([^)]*\)|\[[^]]*])"""), "").trim()
        val article = Regex("""^(.*?), (The|A|An)(\s+-\s+.*|$)""").matchEntire(t)
        if (article != null) t = "${article.groupValues[2]} ${article.groupValues[1]}${article.groupValues[3]}"
        return t.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
    }

    private fun pickRegion(candidates: List<String>, region: String?): String {
        val order = listOfNotNull(region, "USA", "World", "Europe", "Japan")
        for (r in order) candidates.firstOrNull { tags(it).any { t -> t.split(',', '/').any { it.trim().equals(r, ignoreCase = true) } } }?.let { return it }
        return candidates.minBy { it.length }
    }

    private fun tags(name: String) = Regex("""\(([^)]*)\)""").findAll(name).map { it.groupValues[1] }.toList()

    private fun stripBrackets(s: String) = s.replace(Regex("""\s*\[[^]]*]"""), "")

    /** libretro's file-name substitution for characters not allowed in file names. */
    private fun safe(s: String) = s.replace(Regex("""[&*/:`<>?\\|]"""), "_")
}
