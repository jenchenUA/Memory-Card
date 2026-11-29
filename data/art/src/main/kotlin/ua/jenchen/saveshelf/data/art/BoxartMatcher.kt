package ua.jenchen.saveshelf.data.art

import ua.jenchen.saveshelf.core.model.ConsoleId
import java.net.URLEncoder
import java.util.Locale

/**
 * The shape of cover that fills the label a console's medium is drawn with. [SQUARE_WIDE] is for a
 * label a little wider than square (SNES, 5:4): a square cover cropped to it keeps the logo, while a
 * 920×430 banner would only be letterboxed; banners are still the fallback there.
 */
enum class ArtShape { PORTRAIT, LANDSCAPE, SQUARE, SQUARE_WIDE }

/**
 * Cartridge labels are wide, so a landscape cover (with the logo) reads better than a cropped
 * portrait box; the DS/3DS card label is close to square, where a banner would only be letterboxed.
 */
fun ConsoleId.artShape(): ArtShape = when (this) {
    ConsoleId.NES, ConsoleId.GENESIS, ConsoleId.GB, ConsoleId.GBC, ConsoleId.GBA,
    ConsoleId.N64, ConsoleId.SWITCH -> ArtShape.LANDSCAPE
    ConsoleId.SNES -> ArtShape.SQUARE_WIDE
    ConsoleId.NDS, ConsoleId.N3DS -> ArtShape.SQUARE
    else -> ArtShape.PORTRAIT
}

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
    ConsoleId.WIIU -> "Nintendo - Wii U"
    ConsoleId.SWITCH -> null
    ConsoleId.PS1 -> "Sony - PlayStation"
    ConsoleId.PS2 -> "Sony - PlayStation 2"
    ConsoleId.PSP -> "Sony - PlayStation Portable"
    ConsoleId.DREAMCAST -> "Sega - Dreamcast"
    ConsoleId.UNKNOWN -> null
}?.replace(' ', '_')

/** Libretro thumbnail naming (No-Intro / Redump names, characters not allowed in file names → "_"). */
object BoxartMatcher {

    /** Thumbnail names to try for a ROM-named save: as is, without [hacks], without "(patched)". */
    fun romNameCandidates(fileStem: String): List<String> =
        listOf(fileStem, stripBrackets(fileStem), stripBrackets(fileStem).replace(Regex("""\s*\((patched|\d+)\)"""), ""))
            .map { safe(it.trim()) }
            .distinct()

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

    private fun stripBrackets(s: String) = s.replace(Regex("""\s*\[[^]]*]"""), "")

    /** libretro's file-name substitution for characters not allowed in file names. */
    private fun safe(s: String) = s.replace(Regex("""[&*/:`<>?\\|]"""), "_")
}
