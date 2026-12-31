package sighteaddons

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RoomWeightsTest {
    @Test
    fun `bigger rooms start higher`() {
        assertEquals(0.75, RoomWeights.weigh("X", "NORMAL", 1, null, null), 1e-9)
        assertEquals(1.5, RoomWeights.weigh("X", "NORMAL", 4, null, null), 1e-9)
    }

    @Test
    fun `special rooms are measured like any other`() {
        for (kind in listOf("CHAMPION", "MINIBOSS", "RARE", "TRAP")) {
            assertEquals(1.5, RoomWeights.weigh("X", kind, 1, RoomSample(500, 800.0), 200.0), 1e-9, kind)
        }
        assertEquals(0.63, RoomWeights.weigh(null, "CHAMPION", 1, null, 200.0), 1e-9)
        assertEquals(1.0, RoomWeights.weigh(null, "TRAP", 1, null, 200.0), 1e-9)
    }

    /** Rooms that pay the same must not take twice as long: how the flat minibosses were found out. */
    @Test
    fun `the worth follows the time`() {
        val times = RoomWeights.load()
        val timed = times.filterValues { it.n >= 20 }.mapNotNull { (name, time) ->
            val info = RoomDatabase.infoByName(name) ?: error("$name is not in rooms.json")
            val worth = RoomWeights.of(name, info.type, 1)
            if (worth > 0.0) Triple(name, time.avgTicks, worth) else null
        }
        assertTrue(timed.size > 100)
        for ((a, short, less) in timed) for ((b, long, more) in timed) {
            if (long >= 2 * short && short > 20) assertTrue(more > less * 1.2, "$b takes twice as long as $a and pays $more against $less")
        }
    }

    @Test
    fun `what the rooms are worth`() {
        fun of(name: String) = RoomWeights.of(name, RoomDatabase.infoByName(name)!!.type, 1)
        val expected = mapOf(
            "Shadow Assassin" to 0.60, "Old Trap" to 0.61, "King Midas" to 0.63, "Default" to 0.64, "Dragon" to 0.66,
            "Skull" to 0.97, "New Trap" to 1.05, "Slime" to 1.45, "Ice Fill" to 2.06,
        )
        for ((name, worth) in expected) assertEquals(worth, of(name), 0.0051, name)
    }

    @Test
    fun `blood, entrance and fairy pay nothing`() {
        for (kind in listOf("BLOOD", "ENTRANCE", "FAIRY")) assertEquals(0.0, RoomWeights.weigh("X", kind, 1, RoomSample(500, 900.0), 200.0))
    }

    @Test
    fun `a handful of clears moves the worth, twenty decide it`() {
        fun at(n: Int) = RoomWeights.weigh("X", "NORMAL", 1, RoomSample(n, 800.0), 200.0)
        assertEquals((0.75 + 1.5) / 2, at(10), 1e-9)
        assertTrue(at(1) < at(10) && at(10) < at(19))
        assertEquals(1.5, at(20), 1e-9)
    }

    @Test
    fun `one absurd average cannot run away`() {
        assertEquals(2.5, RoomWeights.weigh("X", "NORMAL", 1, RoomSample(1_000_000, 1e9), 200.0), 1e-3)
        assertEquals(0.25, RoomWeights.weigh("X", "NORMAL", 1, RoomSample(1_000_000, 0.01), 200.0), 1e-3)
    }

    @Test
    fun `the median`() {
        fun of(vararg ticks: Double) = RoomWeights.median(ticks.withIndex().associate { "${it.index}" to RoomSample(1, it.value) })
        assertEquals(null, of())
        assertEquals(3.0, of(9.0, 1.0, 3.0))
        assertEquals(2.0, of(9.0, 1.0, 3.0, 1.0))
    }
}
