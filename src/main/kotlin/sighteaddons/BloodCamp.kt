package sighteaddons

/**
 * The blood room's clock, and the Mage's score that hangs off it.
 *
 * Runs from the blood door opening, or The Watcher's first line if that comes first, to `You have proven
 * yourself. You may pass.` - the same span Odin's blood split measures. The Watcher himself cannot be
 * killed; that line is sent when his last summon dies.
 *
 * Counted in Hypixel's own ticks, so a lagging server does not cost the Mage points. Wall-clock time is
 * the fallback where those ticks are missing.
 */
object BloodCamp {
    /** One camp in 50 to 100. Below it is server lag more than skill, so faster is worth no more. */
    const val BEST_SECONDS = 45.0
    const val BEST_POINTS = 12.0

    /** Past this a camp has failed. */
    const val BAD_SECONDS = 55.0
    const val BAD_POINTS = 3.0

    /** Past this it is worth nothing at all. */
    const val KICK_SECONDS = 60.0

    /** A grade and the slowest camp that still earns it. */
    class Grade(val label: String, val until: Double)

    val GRADES = listOf(
        Grade("S+", BEST_SECONDS), Grade("S", 47.0), Grade("A", 49.0), Grade("B", 51.0),
        Grade("C", 53.0), Grade("D", BAD_SECONDS), Grade("F", KICK_SECONDS),
    )
    const val KICK = "Kick"

    private const val DEADLINE_SECONDS = 600.0

    private var openedServerTick = 0L
    private var openedMs = 0L

    /** When the run saw both ends, in its own ticks. */
    var openedAt: Int? = null
        private set
    var doneAt: Int? = null
        private set

    val opened get() = openedAt != null

    var seconds: Double? = null
        private set

    /** [greeting] is one of The Watcher's lines, which he also says long after the door is open. */
    fun open(serverTick: Long, nowMs: Long, greeting: Boolean = false) {
        if (opened || (greeting && (DungeonSession.late || !DungeonSession.calibrated))) return
        openedAt = DungeonSession.runTicks
        openedServerTick = serverTick
        openedMs = nowMs
        RunLog.event("blood_open")
    }

    fun done(serverTick: Long, nowMs: Long) {
        if (!opened || seconds != null) return
        val measured = duration(serverTick - openedServerTick, nowMs - openedMs)
        RunLog.event("blood_done", "seconds" to measured, "serverTicks" to serverTick - openedServerTick, "ms" to nowMs - openedMs)
        if (measured !in 1.0..DEADLINE_SECONDS) return
        seconds = measured
        doneAt = DungeonSession.runTicks
    }

    fun reset() {
        openedAt = null
        doneAt = null
        seconds = null
    }

    /** Every line of The Watcher's, for the debug file: they are the camp's milestones. */
    fun said(line: String, serverTick: Long) =
        RunLog.event("watcher", "line" to line, "sinceOpen" to if (opened) (serverTick - openedServerTick) / 20.0 else null)

    /** Server ticks, unless they plainly did not arrive: fewer than half of what the wall clock implies. */
    internal fun duration(serverTicks: Long, ms: Long): Double {
        val wall = ms / 1000.0
        val server = serverTicks / 20.0
        return if (server >= wall / 2) server else wall
    }

    /** 12 points at 45 s, 7.5 at 50 s, 3 at 55 s, nothing from 60 s on. */
    fun points(seconds: Double): Double = when {
        seconds <= BEST_SECONDS -> BEST_POINTS
        seconds <= BAD_SECONDS -> BEST_POINTS - (seconds - BEST_SECONDS) / (BAD_SECONDS - BEST_SECONDS) * (BEST_POINTS - BAD_POINTS)
        seconds < KICK_SECONDS -> BAD_POINTS * (KICK_SECONDS - seconds) / (KICK_SECONDS - BAD_SECONDS)
        else -> 0.0
    }

    fun grade(seconds: Double): String = GRADES.firstOrNull { seconds <= it.until }?.label ?: KICK
}
