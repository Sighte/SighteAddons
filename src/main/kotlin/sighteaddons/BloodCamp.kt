package sighteaddons

import kotlin.math.pow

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
    /** About the best a camp can be since the October 2026 speed-up. Faster is worth no more. */
    const val BEST_SECONDS = 44.0
    const val BEST_POINTS = 12.0

    /** The slow end of an ordinary camp. */
    const val SLOW_SECONDS = 60.0
    const val SLOW_POINTS = 6.0

    private const val DEADLINE_SECONDS = 600.0

    private var openedServerTick = 0L
    private var openedMs = 0L

    var opened = false
        private set
    var seconds: Double? = null
        private set

    fun open(serverTick: Long, nowMs: Long) {
        if (opened) return
        opened = true
        openedServerTick = serverTick
        openedMs = nowMs
        RunLog.event("blood_open")
    }

    fun done(serverTick: Long, nowMs: Long) {
        if (!opened || seconds != null) return
        val measured = duration(serverTick - openedServerTick, nowMs - openedMs)
        RunLog.event("blood_done", "seconds" to measured, "serverTicks" to serverTick - openedServerTick, "ms" to nowMs - openedMs)
        if (measured in 1.0..DEADLINE_SECONDS) seconds = measured
    }

    fun reset() {
        opened = false
        seconds = null
    }

    /** Server ticks, unless they plainly did not arrive: fewer than half of what the wall clock implies. */
    internal fun duration(serverTicks: Long, ms: Long): Double {
        val wall = ms / 1000.0
        val server = serverTicks / 20.0
        return if (server >= wall / 2) server else wall
    }

    /** 12 points up to 44 s, straight down to 6 at 60 s, then halved every further 16 s. */
    fun points(seconds: Double): Double = when {
        seconds <= BEST_SECONDS -> BEST_POINTS
        seconds <= SLOW_SECONDS ->
            BEST_POINTS - (seconds - BEST_SECONDS) / (SLOW_SECONDS - BEST_SECONDS) * (BEST_POINTS - SLOW_POINTS)
        else -> SLOW_POINTS * 0.5.pow((seconds - SLOW_SECONDS) / (SLOW_SECONDS - BEST_SECONDS))
    }
}
