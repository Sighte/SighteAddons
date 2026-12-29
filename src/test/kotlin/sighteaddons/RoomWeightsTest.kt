package sighteaddons

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class RoomWeightsTest {
    @Test
    fun `bigger rooms start higher`() {
        assertEquals(0.75, RoomWeights.weigh("X", "NORMAL", 1, null, null), 1e-9)
        assertEquals(1.5, RoomWeights.weigh("X", "NORMAL", 4, null, null), 1e-9)
    }

    @Test
    fun `special rooms are flat, whatever was measured`() {
        for (kind in listOf("CHAMPION", "MINIBOSS", "RARE", "TRAP")) {
            assertEquals(1.0, RoomWeights.weigh("X", kind, 1, RoomSample(500, 4000.0), 200.0), kind)
        }
    }

    @Test
    fun `blood, entrance and fairy pay nothing`() {
        for (kind in listOf("BLOOD", "ENTRANCE", "FAIRY")) assertEquals(0.0, RoomWeights.weigh("X", kind, 1, RoomSample(500, 900.0), 200.0))
    }

    @Test
    fun `measurements take over as they pile up`() {
        fun at(n: Int) = RoomWeights.weigh("X", "NORMAL", 1, RoomSample(n, 800.0), 200.0)
        assertEquals((0.75 + 1.5) / 2, at(10), 1e-9)
        assertTrue(at(1) < at(10) && at(10) < at(1000))
        assertEquals(1.5, at(1_000_000), 1e-3)
    }

    @Test
    fun `one absurd average cannot run away`() {
        assertEquals(2.5, RoomWeights.weigh("X", "NORMAL", 1, RoomSample(1_000_000, 1e9), 200.0), 1e-3)
        assertEquals(0.25, RoomWeights.weigh("X", "NORMAL", 1, RoomSample(1_000_000, 0.01), 200.0), 1e-3)
    }

    @Test
    fun `reads the file 1_x cached`(@TempDir dir: Path) {
        val file = dir.resolve("roomstats.json")
        assertEquals(emptyMap<String, RoomSample>(), RoomWeights.read(file))
        Files.writeString(
            file,
            """{"v":1,"rooms":[{"name":"Mossy","clearStay":{"n":12,"avgTicks":340.5}},{"name":"Bad","clearStay":{"n":0,"avgTicks":3}},{"name":"None"},{"clearStay":{}}]}""",
        )
        assertEquals(mapOf("Mossy" to RoomSample(12, 340.5)), RoomWeights.read(file))
        Files.writeString(file, "<html>")
        assertEquals(emptyMap<String, RoomSample>(), RoomWeights.read(file))
    }

    @Test
    fun `the median`() {
        fun of(vararg ticks: Double) = RoomWeights.median(ticks.withIndex().associate { "${it.index}" to RoomSample(1, it.value) })
        assertEquals(null, of())
        assertEquals(3.0, of(9.0, 1.0, 3.0))
        assertEquals(2.0, of(9.0, 1.0, 3.0, 1.0))
    }
}
