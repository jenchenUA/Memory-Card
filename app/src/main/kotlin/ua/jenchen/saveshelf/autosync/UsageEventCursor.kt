package ua.jenchen.saveshelf.autosync

/**
 * Which usage events are new on each poll. Android can record an event a moment after its own
 * timestamp, so asking "from my last poll until now" loses an event stamped just before that poll
 * — an emulator exit, and with it the sync. Each poll therefore looks [lookbackMs] back and skips
 * the events it has already handled. Events from before the watcher started are ignored.
 */
class UsageEventCursor(private val startedAt: Long, private val lookbackMs: Long = 60_000) {
    private val seen = HashMap<String, Long>()

    /** Where the next query starts. */
    fun from(now: Long): Long = maxOf(startedAt, now - lookbackMs)

    /** True the first time an event is offered, false for one already handled or too old. */
    fun isNew(timestamp: Long, type: Int, packageName: String, className: String?, now: Long): Boolean {
        if (timestamp < startedAt) return false
        seen.entries.removeAll { it.value < now - 2 * lookbackMs }
        return seen.put("$timestamp|$type|$packageName|$className", timestamp) == null
    }
}
