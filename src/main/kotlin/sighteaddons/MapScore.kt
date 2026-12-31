package sighteaddons

import java.util.Locale

/**
 * How much there was to clear: the worth of all the map's rooms together, whether they were cleared or not.
 * Secrets are left out, because every map has about as many, and more of them did not make a clear longer.
 *
 * [grade] compares it with a usual map of the same size. That line goes through the averages of M4 to M7 in
 * the runs [RoomWeights] has its times from: 28 cells came to 13.5, and 38 to 16.7.
 */
class MapScore(val points: Double, val grade: Grade) {
    /** [upTo] is the most a map may have for it, next to a usual one. About one map in ten is one of the two at the ends. */
    enum class Grade(val label: String, val colour: Int, val upTo: Double) {
        SUPER_EASY("Super Easy", 0x8DF5BE, 0.87),
        EASY("Easy", 0x5BD08A, 0.95),
        NORMAL("Normal", 0xF2C14E, 1.05),
        HARD("Hard", 0xF08A4B, 1.09),
        SUPER_HARD("Super Hard", RunSummary.RED, Double.MAX_VALUE),
    }

    val figures get() = "%.1f".format(Locale.ROOT, points)

    companion object {
        private const val BASE = 4.3
        private const val PER_CELL = 0.327

        /** Null for a run that was left before its clear was done: nobody knows the rest of its map. */
        fun of(run: RunRecord): MapScore? {
            if (!run.finished && run.reached == null) return null
            val rooms = run.rooms.sumOf { it.score.worth }
            if (rooms <= 0.0) return null
            // What is behind a door that nobody opened is taken as usual.
            val points = rooms + run.unopened.size * PER_CELL
            val usual = BASE + PER_CELL * (run.rooms.sumOf { it.cells.size } + run.unopened.size)
            return MapScore(points, Grade.entries.first { points <= usual * it.upTo })
        }
    }
}
