package ua.jenchen.saveshelf.feature.library.browser

/**
 * D-pad movement over saves laid out shelf by shelf: every shelf starts a new line and wraps after
 * [columns] items, exactly like the grid. Indexes are positions in the flat list of all saves.
 * A move off the edge returns null, so focus can leave the grid (to the toolbar or side panel).
 */
internal class GridNav(shelfSizes: List<Int>, private val columns: Int) {
    /** Rows as (first index, size). */
    private val rows: List<Pair<Int, Int>> = buildList {
        var start = 0
        shelfSizes.forEach { size ->
            var offset = 0
            while (offset < size) {
                val n = minOf(columns, size - offset)
                add(start + offset to n)
                offset += n
            }
            start += size
        }
    }

    enum class Dir { LEFT, RIGHT, UP, DOWN }

    fun move(index: Int, dir: Dir): Int? {
        val row = rows.indexOfFirst { (first, n) -> index in first until first + n }
        if (row < 0) return null
        val (first, n) = rows[row]
        val col = index - first
        return when (dir) {
            Dir.LEFT -> if (col > 0) index - 1 else null
            Dir.RIGHT -> if (col < n - 1) index + 1 else null
            Dir.UP -> rows.getOrNull(row - 1)?.let { (f, size) -> f + minOf(col, size - 1) }
            Dir.DOWN -> rows.getOrNull(row + 1)?.let { (f, size) -> f + minOf(col, size - 1) }
        }
    }
}
