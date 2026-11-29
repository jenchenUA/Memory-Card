package ua.jenchen.saveshelf.data.saves.identify

import ua.jenchen.saveshelf.core.model.ConsoleId
import ua.jenchen.saveshelf.core.model.Game
import ua.jenchen.saveshelf.core.model.GameIdStrategy
import java.util.Locale

/** Result of identifying one save unit. */
data class Identified(val game: Game, val slotLabel: String?)

/**
 * Turns a save file/folder name into a game identity (design §5 "Ідентифікація гри").
 * Pure Kotlin. Priority inside each strategy: serial/title ID → metadata title → cleaned file name.
 */
object GameIdentifier {

    /**
     * @param relativePath path inside the source folder ('/'-separated), used for RetroArch core subfolders
     * @param metadataTitle a title read from inside the save (PARAM.SFO), if any
     */
    fun identify(
        strategy: GameIdStrategy,
        console: ConsoleId,
        relativePath: String,
        isFolder: Boolean,
        metadataTitle: String? = null,
    ): Identified {
        val name = relativePath.substringAfterLast('/')
        return when (strategy.strategy) {
            "gciFile" -> gci(name, console, metadataTitle) ?: byFileStem(name, relativePath, console, metadataTitle)
            "titleIdFolder" -> titleIdFolder(name, console, metadataTitle)
            "folderNamePrefix" -> folderPrefix(name, strategy.pattern, console, metadataTitle)
            else -> byFileStem(if (isFolder) "$name." else name, relativePath, console, metadataTitle)
        }
    }

    // ---- fileNameStem (RetroArch, melonDS, DuckStation…) ----

    private fun byFileStem(name: String, relativePath: String, console: ConsoleId, metadataTitle: String?): Identified {
        val stem = name.substringBeforeLast('.', name)
        val resolvedConsole = if (console == ConsoleId.UNKNOWN) consoleFromParentDir(relativePath) else console
        val tags = tags(stem)
        val title = metadataTitle ?: displayTitle(stem, resolvedConsole)
        // The key stays as it always was (it matches saves across devices and versions); only the
        // shown title is tidied. The save file itself is never renamed.
        val key = normalize(cleanTitle(stem)).ifEmpty { normalize(stem) }
        return Identified(
            Game(
                gameKey = "${resolvedConsole.key}:$key",
                console = resolvedConsole,
                title = title,
                region = tags.firstNotNullOfOrNull(::regionFromTag),
            ),
            slotLabel = null,
        )
    }

    /** RetroArch "sort saves by core" puts files into saves/<core name>/. */
    private fun consoleFromParentDir(relativePath: String): ConsoleId {
        val parent = relativePath.substringBeforeLast('/', "").substringAfterLast('/').lowercase(Locale.ROOT)
        if (parent.isEmpty()) return ConsoleId.UNKNOWN
        return CORE_CONSOLES.entries.firstOrNull { (prefix, _) -> parent.startsWith(prefix) }?.value ?: ConsoleId.UNKNOWN
    }

    // ---- Dolphin GameCube: 01-GMSE-super_mario_sunshine.gci ----

    private val GCI = Regex("""^([0-9A-Za-z]{2})-([0-9A-Z]{4})-(.+)\.gci$""", RegexOption.IGNORE_CASE)
    private val RAW_CARD = Regex("""^MemoryCard([AB])\.(USA|EUR|JAP)\.raw$""", RegexOption.IGNORE_CASE)

    private fun gci(name: String, console: ConsoleId, metadataTitle: String?): Identified? {
        RAW_CARD.matchEntire(name)?.let { m ->
            val slot = m.groupValues[1].uppercase()
            val region = m.groupValues[2].uppercase()
            return Identified(
                Game("${console.key}:memorycard-$region", console, "Memory Card ($region)", regionName(region)),
                slotLabel = "Slot $slot",
            )
        }
        val m = GCI.matchEntire(name) ?: return null
        val titleId = m.groupValues[2].uppercase()
        val raw = m.groupValues[3].replace('_', ' ').trim()
        return Identified(
            Game(
                gameKey = "${console.key}:$titleId",
                console = console,
                title = metadataTitle ?: raw.ifEmpty { titleId },
                region = nintendoRegion(titleId[3]),
                titleId = titleId,
            ),
            // One game may own several .gci files (e.g. multiple save files) — keep them apart.
            slotLabel = raw.takeIf { it.isNotEmpty() },
        )
    }

    // ---- Dolphin Wii (hex-encoded game ID) / 3DS title folders ----

    private fun titleIdFolder(name: String, console: ConsoleId, metadataTitle: String?): Identified {
        val ascii = hexToPrintableAscii(name)
        val titleId = ascii ?: name.uppercase(Locale.ROOT)
        return Identified(
            Game(
                gameKey = "${console.key}:$titleId",
                console = console,
                title = metadataTitle ?: titleId,
                region = ascii?.getOrNull(3)?.let(::nintendoRegion),
                titleId = titleId,
            ),
            slotLabel = null,
        )
    }

    /** "52334d45" → "R3ME"; null when the bytes aren't an alphanumeric game ID. */
    fun hexToPrintableAscii(hex: String): String? {
        if (hex.length != 8 || !hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
        val s = hex.chunked(2).map { it.toInt(16).toChar() }.joinToString("")
        return s.takeIf { it.all { c -> c in 'A'..'Z' || c in '0'..'9' } }
    }

    // ---- PPSSPP: ULUS10041DATA00 ----

    private fun folderPrefix(name: String, pattern: String?, console: ConsoleId, metadataTitle: String?): Identified {
        val match = pattern?.let { Regex(it).find(name) }?.takeIf { it.range.first == 0 }
        val titleId = match?.value ?: name
        val slot = match?.let { name.substring(it.range.last + 1) }?.takeIf { it.isNotEmpty() }
        return Identified(
            Game(
                gameKey = "${console.key}:$titleId",
                console = console,
                title = metadataTitle ?: titleId,
                region = if (console == ConsoleId.PSP) pspRegion(titleId) else null,
                titleId = titleId,
            ),
            slotLabel = slot,
        )
    }

    // ---- helpers ----

    /** Innermost (…) or […] group; applied repeatedly so nested tags like "[T+Rus (2018)]" go away. */
    private val INNER_TAG = Regex("""\s*(\([^()\[\]]*\)|\[[^()\[\]]*\])""")

    private fun stripTags(s: String): String {
        var cur = s
        while (true) {
            val next = cur.replace(INNER_TAG, "")
            if (next == cur) return cur
            cur = next
        }
    }

    private fun tags(s: String): List<String> {
        val out = mutableListOf<String>()
        var cur = s
        while (true) {
            val found = INNER_TAG.findAll(cur).map { it.value.trim().drop(1).dropLast(1) }.toList()
            if (found.isEmpty()) return out
            out += found
            cur = cur.replace(INNER_TAG, "")
        }
    }

    /** "Legend of Zelda, The - Oracle of Ages (E) [T+Rus]" → "The Legend of Zelda - Oracle of Ages". */
    fun cleanTitle(stem: String): String {
        // Filesystems without ':' get "_" instead: "Legend of Zelda, The_ Oracle of Ages" → " - ".
        var t = stripTags(stem).replace(Regex("_\\s+"), " - ").replace('_', ' ').trim()
        // No-Intro moves articles to the end of the main title: "Legend of Zelda, The - …".
        val article = Regex("""^(.*?), (The|A|An)(\s+-\s+.*|$)""").matchEntire(t)
        if (article != null) t = "${article.groupValues[2]} ${article.groupValues[1]}${article.groupValues[3]}"
        return t.replace(Regex("\\s+"), " ").trim()
    }

    /** Scene release numbers lead handheld ROM names: "4225 - Kingdom Hearts - 358-2 Days (US)(M2)". */
    private val RELEASE_NUMBER = Regex("""^\d{4}\s+-\s+(?=\S)""")
    private val NUMBERED_SETS = setOf(ConsoleId.NDS, ConsoleId.GBA, ConsoleId.N3DS)

    /**
     * The title shown for a save named after its ROM: [cleanTitle], plus what scene and web names add —
     * a leading release number on handheld sets ("4225 - …") and "+" for spaces ("Bubble+Bobble").
     * Display only: the game key and the file keep the original name.
     */
    fun displayTitle(stem: String, console: ConsoleId): String {
        var t = stem
        if (' ' !in t && '+' in t) t = t.replace('+', ' ')
        if (console in NUMBERED_SETS) t = t.replace(RELEASE_NUMBER, "")
        return cleanTitle(t).ifEmpty { cleanTitle(stem) }
    }

    /** Lowercase alphanumerics only: the stable part of a game key. */
    fun normalize(s: String): String = s.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    private fun regionFromTag(tag: String): String? {
        val parts = tag.split(',').map { it.trim().lowercase(Locale.ROOT) }
        return parts.firstNotNullOfOrNull {
            when (it) {
                "usa", "u" -> "USA"
                "europe", "e", "eur" -> "Europe"
                "japan", "j", "jpn" -> "Japan"
                "world", "w" -> "World"
                "korea", "k" -> "Korea"
                "germany", "g" -> "Germany"
                "france", "f" -> "France"
                "spain", "s" -> "Spain"
                "italy", "i" -> "Italy"
                "australia", "a" -> "Australia"
                else -> null
            }
        }
    }

    private fun regionName(code: String) = when (code) { "USA" -> "USA"; "EUR" -> "Europe"; "JAP" -> "Japan"; else -> null }

    /** 4th char of GameCube/Wii IDs. */
    fun nintendoRegion(c: Char): String? = when (c.uppercaseChar()) {
        'E' -> "USA"
        'P', 'X', 'Y', 'Z' -> "Europe"
        'J' -> "Japan"
        'K' -> "Korea"
        'D' -> "Germany"
        'F' -> "France"
        'S' -> "Spain"
        'I' -> "Italy"
        'U' -> "Australia"
        'W' -> "Taiwan"
        else -> null
    }

    /** 3rd char of PSP serials: ULUS/NPUH → USA, ULES/NPEH → Europe, ULJM/NPJH → Japan. */
    fun pspRegion(serial: String): String? = when (serial.getOrNull(2)?.uppercaseChar()) {
        'U' -> "USA"
        'E' -> "Europe"
        'J' -> "Japan"
        'A', 'H' -> "Asia"
        'K' -> "Korea"
        else -> null
    }

    /** Lowercase prefixes of RetroArch core folder names → console. */
    private val CORE_CONSOLES = linkedMapOf(
        "mgba" to ConsoleId.GBA, "vba" to ConsoleId.GBA, "gpsp" to ConsoleId.GBA, "meteor" to ConsoleId.GBA,
        "gambatte" to ConsoleId.GBC, "sameboy" to ConsoleId.GBC, "gearboy" to ConsoleId.GBC, "tgb dual" to ConsoleId.GBC,
        "snes9x" to ConsoleId.SNES, "bsnes" to ConsoleId.SNES, "mesen-s" to ConsoleId.SNES,
        "nestopia" to ConsoleId.NES, "fceumm" to ConsoleId.NES, "mesen" to ConsoleId.NES, "quicknes" to ConsoleId.NES,
        "genesis plus gx" to ConsoleId.GENESIS, "picodrive" to ConsoleId.GENESIS,
        "mupen64plus" to ConsoleId.N64, "paralleln64" to ConsoleId.N64,
        "melonds" to ConsoleId.NDS, "desmume" to ConsoleId.NDS,
        "beetle psx" to ConsoleId.PS1, "swanstation" to ConsoleId.PS1, "pcsx" to ConsoleId.PS1,
        "ppsspp" to ConsoleId.PSP, "flycast" to ConsoleId.DREAMCAST,
    )
}

/** Wire name used inside game keys ("gba:mother3"). */
val ConsoleId.key: String get() = name.lowercase(Locale.ROOT)
