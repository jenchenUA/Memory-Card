package ua.jenchen.saveshelf.autosync

/**
 * Decides when an emulator has really been left: it went off screen (another app came to the
 * front, or it was paused by the screen turning off) and did not come back within [settleMs].
 * The pause gives the emulator time to flush its save, and ignores quick trips to the launcher.
 * Pure logic fed with usage events, so it is unit-tested without Android.
 */
class EmulatorExitTracker(private val isEmulator: (String) -> Boolean, private val settleMs: Long = 15_000) {
    private var front: String? = null
    private var leaving: String? = null
    private var leftAt = 0L

    fun onResumed(pkg: String, at: Long) {
        if (isEmulator(pkg)) {
            if (leaving == pkg) leaving = null // came back: not an exit
            front = pkg
        } else {
            front?.let { startLeaving(it, at) }
            front = null
        }
    }

    fun onPaused(pkg: String, at: Long) {
        if (pkg == front) {
            startLeaving(pkg, at)
            front = null
        }
    }

    /** The emulator that was left at least [settleMs] ago, once; null if none. */
    fun due(now: Long): String? {
        val pkg = leaving ?: return null
        if (now - leftAt < settleMs) return null
        leaving = null
        return pkg
    }

    private fun startLeaving(pkg: String, at: Long) {
        leaving = pkg
        leftAt = at
    }
}
