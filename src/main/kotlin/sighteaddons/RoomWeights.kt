package sighteaddons

import com.google.gson.JsonParser
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.pow
import kotlin.math.sqrt

/** How long a room takes on average, and over how many clears that was measured. */
data class RoomSample(val n: Int, val avgTicks: Double)

/**
 * What clearing a room is worth.
 *
 * | Room | Worth |
 * |---|---|
 * | ordinary | `0.75 * sqrt(segments)`, moved towards its measured clear time |
 * | puzzle | 1.0, Water Board 1.5, Ice Fill 2.0, moved towards the measurement |
 * | special: miniboss, rare, trap | 1.0 flat, a hard 1x1 |
 * | blood, entrance, fairy | 0 (blood is [BloodCamp]'s) |
 *
 * The measurements are the ones 1.x learned. They are read once from the copy that version cached
 * locally (`roomstats.json`); nothing is fetched and nothing new is learned.
 */
object RoomWeights {
    const val ORDINARY = 0.75
    const val PUZZLE = 1.0
    const val SPECIAL = 1.0

    /** `rooms.json` spelling; a typo here silently falls back to [PUZZLE]. */
    private val PUZZLES = mapOf("Ice Fill" to 2.0, "Water Board" to 1.5, "Quiz" to 1.0)

    private val SPECIALS = setOf("CHAMPION", "MINIBOSS", "RARE", "TRAP")
    private val UNPAID = setOf("BLOOD", "ENTRANCE", "FAIRY")

    private const val MIN = 0.25
    private const val MAX = 2.5

    /** The number of clears at which measurement and starting value count the same. */
    private const val CONFIDENCE = 10.0

    private val samples: Map<String, RoomSample> by lazy { read(Config.DIR.resolve("roomstats.json")) }
    private val median: Double? by lazy { median(samples) }

    /** Reads the measurements now, at start-up, rather than on the first clear of a run. */
    fun load() {
        SighteAddons.LOGGER.info("Room times: {} measured rooms", samples.size)
        median
    }

    fun of(name: String?, kind: String, segments: Int): Double =
        weigh(name, kind, segments, name?.let { samples[it] }, median)

    internal fun weigh(name: String?, kind: String, segments: Int, sample: RoomSample?, median: Double?): Double {
        if (kind in UNPAID) return 0.0
        if (kind in SPECIALS) return SPECIAL
        val start = if (kind == "PUZZLE") PUZZLES[name] ?: PUZZLE else ORDINARY * sqrt(segments.coerceIn(1, 4).toDouble())
        if (sample == null || median == null) return start
        // Square root: four times the time is twice the worth. Times span a factor of ~50 between rooms
        // and a linear scale would leave the clamp deciding most of them.
        val measured = (ORDINARY * (sample.avgTicks / median).pow(0.5)).coerceIn(MIN, MAX)
        return start + sample.n / (sample.n + CONFIDENCE) * (measured - start)
    }

    internal fun median(samples: Map<String, RoomSample>): Double? {
        val sorted = samples.values.map { it.avgTicks }.sorted()
        if (sorted.isEmpty()) return null
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2.0
    }

    internal fun read(file: Path): Map<String, RoomSample> = try {
        if (Files.isRegularFile(file)) parse(Files.readString(file)) else emptyMap()
    } catch (e: Exception) {
        SighteAddons.LOGGER.warn("Could not read the learned room times in {}; using the starting values", file, e)
        emptyMap()
    }

    internal fun parse(json: String): Map<String, RoomSample> {
        val out = HashMap<String, RoomSample>()
        for (element in JsonParser.parseString(json).asJsonObject.getAsJsonArray("rooms")) {
            val room = element.asJsonObject
            val name = room["name"]?.takeIf { it.isJsonPrimitive }?.asString ?: continue
            val time = room["clearStay"]?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val n = time["n"]?.takeIf { it.isJsonPrimitive }?.asInt ?: continue
            val average = time["avgTicks"]?.takeIf { it.isJsonPrimitive }?.asDouble ?: continue
            if (n >= 1 && average > 0.0) out[name] = RoomSample(n, average)
        }
        return out
    }
}
