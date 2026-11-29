package ua.jenchen.saveshelf.autosync

/**
 * Decides when an emulator has really been left: the emulator itself paused (another app came to
 * the front, or the screen turned off) and did not resume within [settleMs]. The pause gives the
 * emulator time to flush its save, and ignores quick trips to the launcher.
 *
 * Only the emulator's own events count. On a dual-screen device (AYN Thor) the app on the second
 * screen — the launcher, say — resumes whenever it is touched while the game keeps running on the
 * main screen; "another app resumed" would mean syncing in the middle of play.
 * Pure logic fed with usage events, so it is unit-tested without Android.
 */
class EmulatorExitTracker(private val isEmulator: (String) -> Boolean, private val settleMs: Long = 15_000) {
    private var leaving: String? = null
    private var leftAt = 0L

    fun onResumed(pkg: String, at: Long) {
        if (isEmulator(pkg) && leaving == pkg) leaving = null // came back: not an exit
    }

    fun onPaused(pkg: String, at: Long) {
        if (isEmulator(pkg)) {
            leaving = pkg
            leftAt = at
        }
    }

    /** The emulator that was left at least [settleMs] ago, once; null if none. */
    fun due(now: Long): String? {
        val pkg = leaving ?: return null
        if (now - leftAt < settleMs) return null
        leaving = null
        return pkg
    }
}
