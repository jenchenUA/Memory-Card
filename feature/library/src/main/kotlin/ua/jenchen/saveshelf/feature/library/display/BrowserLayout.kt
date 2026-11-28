package ua.jenchen.saveshelf.feature.library.display

/** How the library arranges the save grid, the details of the selected save and the sync buttons. */
enum class BrowserLayout {
    /** Details above the grid, sync buttons at the bottom (phones, near-square screens). */
    STACKED,

    /** Details and sync buttons in a column on the left, grid on the right (wide screens). */
    SIDE,

    /** Only the grid: details and sync buttons live on the second screen (AYN Thor and similar). */
    GRID_ONLY,
    ;

    companion object {
        /**
         * Picks the layout from the window size in dp. The side column needs a clearly wide window:
         * a 1920×1080 screen gets it, the near-square 1240×1080 bottom screen of the AYN Thor does not.
         */
        fun of(widthDp: Int, heightDp: Int, companion: Boolean): BrowserLayout = when {
            companion -> GRID_ONLY
            widthDp >= 600 && widthDp >= heightDp * 1.3f -> SIDE
            else -> STACKED
        }
    }
}
