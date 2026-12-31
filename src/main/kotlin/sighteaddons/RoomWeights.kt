package sighteaddons

import com.google.gson.JsonParser
import kotlin.math.sqrt

/** How long a room takes on average, and over how many clears that was measured. */
data class RoomSample(val n: Int, val avgTicks: Double)

/**
 * What clearing a room is worth: `0.75 * sqrt(time / median time)`. The room in the middle is worth 0.75,
 * and four times the time is twice the worth.
 *
 * The times are the average clears of 2,105 runs, up to September 2026 (`roomtimes.json`). They come with
 * the mod, so a room is worth the same for everybody; nothing is fetched and nothing is learned.
 *
 * | Room | Worth without a time |
 * |---|---|
 * | ordinary | `0.75 * sqrt(segments)` |
 * | puzzle | 1.0, Water Board 1.5, Ice Fill 2.0 |
 * | miniboss | 0.63, what the four measured ones come to |
 * | rare, trap | 1.0 |
 *
 * A room timed only a few times is in between the two. Blood, entrance and fairy are worth nothing (blood is
 * [BloodCamp]'s).
 */
object RoomWeights {
    const val ORDINARY = 0.75
    const val PUZZLE = 1.0
    const val MINIBOSS = 0.63
    const val SPECIAL = 1.0

    /** `rooms.json` spelling; a typo here silently falls back to [PUZZLE]. */
    private val PUZZLES = mapOf("Ice Fill" to 2.0, "Water Board" to 1.5, "Quiz" to 1.0)

    private val UNPAID = setOf("BLOOD", "ENTRANCE", "FAIRY")

    private const val MIN = 0.25
    private const val MAX = 2.5

    /** From this many clears on, only the measurement counts. */
    private const val ENOUGH = 20

    /** Below that, the number of clears at which measurement and starting value count the same. */
    private const val CONFIDENCE = 10.0

    private val samples: Map<String, RoomSample> by lazy(::load)
    private val median: Double? by lazy { median(samples) }

    /** Reads the times now, at start-up, rather than on the first clear of a run. */
    fun warmUp() {
        SighteAddons.LOGGER.info("Room times: {} measured rooms", samples.size)
        median
    }

    fun of(name: String?, kind: String, segments: Int): Double =
        weigh(name, kind, segments, name?.let { samples[it] }, median)

    internal fun weigh(name: String?, kind: String, segments: Int, sample: RoomSample?, median: Double?): Double {
        if (kind in UNPAID) return 0.0
        val start = when (kind) {
            "PUZZLE" -> PUZZLES[name] ?: PUZZLE
            "CHAMPION", "MINIBOSS" -> MINIBOSS
            "RARE", "TRAP" -> SPECIAL
            else -> ORDINARY * sqrt(segments.coerceIn(1, 4).toDouble())
        }
        if (sample == null || median == null) return start
        // Square root: times span a factor of ~50 between rooms, and on a linear scale a single Ice Fill
        // would decide the run.
        val measured = (ORDINARY * sqrt(sample.avgTicks / median)).coerceIn(MIN, MAX)
        if (sample.n >= ENOUGH) return measured
        return start + sample.n / (sample.n + CONFIDENCE) * (measured - start)
    }

    internal fun median(samples: Map<String, RoomSample>): Double? {
        val sorted = samples.values.map { it.avgTicks }.sorted()
        if (sorted.isEmpty()) return null
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2.0
    }

    internal fun load(): Map<String, RoomSample> = try {
        val stream = checkNotNull(RoomWeights::class.java.getResourceAsStream("/assets/sighteaddons/roomtimes.json")) { "roomtimes.json is missing" }
        parse(stream.use { it.readBytes().decodeToString() })
    } catch (e: Exception) {
        SighteAddons.LOGGER.error("Could not read the room times; using the starting values", e)
        emptyMap()
    }

    internal fun parse(json: String): Map<String, RoomSample> =
        JsonParser.parseString(json).asJsonObject.entrySet().associate { (name, time) ->
            name to RoomSample(time.asJsonObject["n"].asInt, time.asJsonObject["avgTicks"].asDouble)
        }
}
