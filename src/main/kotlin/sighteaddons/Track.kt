package sighteaddons

import com.google.gson.JsonArray

/**
 * Where one player went, as points in time. Standing still costs nothing: a point is only added after
 * [MIN_MOVE] blocks, together with one that says how long the player had been waiting before.
 */
class Track {
    private var data = IntArray(3 * 128)
    var size = 0
        private set

    private var seenAt = 0

    fun tick(i: Int) = data[i * 3]
    fun x(i: Int) = data[i * 3 + 1] / PRECISION
    fun z(i: Int) = data[i * 3 + 2] / PRECISION

    fun add(at: Int, x: Double, z: Double) {
        if (size > 0) {
            val dx = x - x(size - 1)
            val dz = z - z(size - 1)
            if (dx * dx + dz * dz < MIN_MOVE * MIN_MOVE) {
                seenAt = at
                return
            }
            rest()
        }
        push(at, Math.round(x * PRECISION).toInt(), Math.round(z * PRECISION).toInt())
        seenAt = at
    }

    /** Notes that the player was still at the last point when last seen. */
    fun rest() {
        if (size > 0 && seenAt > tick(size - 1)) push(seenAt, data[size * 3 - 2], data[size * 3 - 1])
    }

    /** A copy the tracker no longer writes to. */
    fun snapshot() = Track().also {
        it.data = data.copyOf()
        it.size = size
        it.seenAt = seenAt
        it.rest()
    }

    private fun push(at: Int, x: Int, z: Int) {
        if (size * 3 == data.size) data = data.copyOf(data.size * 2)
        data[size * 3] = at
        data[size * 3 + 1] = x
        data[size * 3 + 2] = z
        size++
    }

    /** Whether nobody knows how the player got from point [i] to the next: dead, teleported or unseen. */
    fun broken(i: Int): Boolean {
        val dx = x(i + 1) - x(i)
        val dz = z(i + 1) - z(i)
        val distance = dx * dx + dz * dz
        return distance > 0 && (tick(i + 1) - tick(i) > MAX_GAP || distance > MAX_JUMP * MAX_JUMP)
    }

    /** The last point at or before [tick], or -1. */
    fun indexAt(tick: Int): Int {
        var low = 0
        var high = size - 1
        while (low <= high) {
            val middle = (low + high) ushr 1
            if (tick(middle) <= tick) low = middle + 1 else high = middle - 1
        }
        return high
    }

    /** The position at [tick], or null when it is not known. */
    fun at(tick: Float): Pair<Float, Float>? {
        val i = indexAt(tick.toInt())
        if (i < 0) return null
        if (i == size - 1) return if (tick - tick(i) <= MAX_GAP) x(i).toFloat() to z(i).toFloat() else null
        if (broken(i)) return null
        val part = (tick - tick(i)) / (tick(i + 1) - tick(i)).coerceAtLeast(1)
        return (x(i) + (x(i + 1) - x(i)) * part).toFloat() to (z(i) + (z(i + 1) - z(i)) * part).toFloat()
    }

    fun toJson() = JsonArray().also { for (i in 0 until size * 3) it.add(data[i]) }

    companion object {
        /** Stored to half a block. */
        private const val PRECISION = 2.0
        private const val MIN_MOVE = 2.0

        /** A second and a bit: longer and the way in between is a guess. */
        private const val MAX_GAP = 24

        /** Further than anybody gets between two samples without a teleport. */
        private const val MAX_JUMP = 40.0

        fun fromJson(array: JsonArray) = Track().also { track ->
            for (i in 0 until array.size() / 3) track.push(array[i * 3].asInt, array[i * 3 + 1].asInt, array[i * 3 + 2].asInt)
        }
    }
}
