package com.example.gamesaveshelf.data.emulators

/**
 * Minimal parser for retroarch.cfg (`key = "value"` lines). Pure Kotlin, no Android.
 */
object RetroArchConfigParser {

    private val line = Regex("""^\s*([A-Za-z0-9_]+)\s*=\s*(.*?)\s*$""")

    fun parse(text: String): Map<String, String> = text.lineSequence()
        .filterNot { it.trimStart().startsWith("#") }
        .mapNotNull { line.matchEntire(it) }
        .associate { m -> m.groupValues[1] to m.groupValues[2].trim().removeSurrounding("\"") }

    /**
     * Converts a directory value to a path relative to the primary shared storage, or null when it
     * can't be resolved statically:
     *  - "default"/"" → saves live next to the content (ROM), unknown to us;
     *  - ":/…" → relative to RetroArch's own base dir, which we don't know reliably;
     *  - "~/…" → home dir, also unknown on Android.
     */
    fun toRelativeStoragePath(value: String): String? {
        val v = value.trim().removeSurrounding("\"").replace('\\', '/')
        if (v.isEmpty() || v.equals("default", ignoreCase = true)) return null
        if (v.startsWith(":") || v.startsWith("~")) return null
        val prefixes = listOf("/storage/emulated/0/", "/sdcard/", "/storage/self/primary/", "/mnt/sdcard/")
        val match = prefixes.firstOrNull { v.startsWith(it) } ?: return null
        return v.removePrefix(match).trim('/').takeIf { it.isNotEmpty() }
    }
}
