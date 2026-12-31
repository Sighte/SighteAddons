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
    enum class Grade(val label: String, val colour: Int) { EASY("Easy", 0x5BD08A), NORMAL("Normal", 0xF2C14E), HARD("Hard", 0xF08A4B) }

    val figures get() = "%.1f".format(Locale.ROOT, points)

    companion object {
        private const val BASE = 4.3
        private const val PER_CELL = 0.327
        private const val EASY = 0.95
        private const val HARD = 1.05

        /** Null for a run that was left early: nobody knows the rest of its map. */
        fun of(run: RunRecord): MapScore? {
            if (!run.finished) return null
            val rooms = run.rooms.sumOf { it.score.worth }
            if (rooms <= 0.0) return null
            // What is behind a door that nobody opened is taken as usual.
            val points = rooms + run.unopened.size * PER_CELL
            val usual = BASE + PER_CELL * (run.rooms.sumOf { it.cells.size } + run.unopened.size)
            return MapScore(points, if (points < usual * EASY) Grade.EASY else if (points > usual * HARD) Grade.HARD else Grade.NORMAL)
        }
    }
}
