package sighteaddons

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class DoorsTest {
    @BeforeEach
    @AfterEach
    fun reset() = DoorTracker.reset()

    /** A dungeon map as Hypixel draws it, with rooms of [size] and the first one at [corner]. */
    private class Map(val corner: Int, val size: Int) {
        val pixels = ByteArray(128 * 128)
        val step = size + 4

        fun fill(x: Int, z: Int, w: Int, h: Int, colour: Int) {
            for (dz in 0 until h) for (dx in 0 until w) pixels[(z + dz) * 128 + x + dx] = colour.toByte()
        }

        fun room(column: Int, row: Int, colour: Int, wide: Int = 1) = fill(corner + column * step, corner + row * step, size + (wide - 1) * step, size, colour)

        fun door(column: Int, row: Int, east: Boolean, colour: Int) {
            val x = corner + column * step
            val z = corner + row * step
            if (east) fill(x + size, z + size / 2 - 2, 4, 5, colour) else fill(x + size / 2 - 2, z + size, 5, 4, colour)
        }

        fun sample(at: Int, entrance: Pos = Pos(corner, corner)) = DoorTracker.sample(entrance, size, at) { x, z -> pixels[z * 128 + x] }
    }

    private val world = Pos(-200, -200)

    @Test
    fun `doors are told from seams, and remember what they were`() {
        for ((corner, size) in listOf(5 to 16, 11 to 18)) {
            DoorTracker.reset()
            val map = Map(corner, size)
            map.room(0, 0, 30)
            map.room(1, 0, 63, wide = 2)
            map.door(0, 0, true, 63)
            map.room(1, 1, 85)
            map.door(1, 0, false, 85)
            map.room(3, 0, 85)
            map.door(2, 0, true, 119)
            map.door(2, 0, false, 18)
            map.room(2, 1, 18)
            map.sample(4)
            val entrance = Pos(corner, corner)
            fun doors() = DoorTracker.doors(entrance, size, world, 700).associateBy { it.cell to it.east }
            assertEquals(4, doors().size, "the seam of the long room is not a door")
            assertEquals(Door(Pos(-200, -200), true, Door.Kind.NORMAL, 4), doors()[Pos(-200, -200) to true])
            assertEquals(Door(Pos(-168, -200), false, Door.Kind.NORMAL, null), doors()[Pos(-168, -200) to false])
            assertEquals(Door(Pos(-136, -200), true, Door.Kind.WITHER, null), doors()[Pos(-136, -200) to true])
            assertEquals(Door(Pos(-136, -200), false, Door.Kind.BLOOD, 700), doors()[Pos(-136, -200) to false])
            assertEquals(listOf(Pos(-104, -200), Pos(-168, -168)), DoorTracker.unopened(entrance, size, world))

            map.room(3, 0, 66)
            map.door(2, 0, true, 66)
            map.sample(300)
            map.sample(304)
            assertEquals(Door(Pos(-136, -200), true, Door.Kind.WITHER, 300), doors()[Pos(-136, -200) to true])
            assertEquals(listOf(Pos(-168, -168)), DoorTracker.unopened(entrance, size, world))
        }
    }

    @Test
    fun `the entrance may be anywhere`() {
        val map = Map(5, 16)
        map.room(2, 3, 30)
        map.room(2, 2, 63)
        map.door(2, 2, false, 63)
        val entrance = Pos(5 + 40, 5 + 60)
        map.sample(8, entrance)
        assertEquals(listOf(Door(Pos(-136, -136), false, Door.Kind.NORMAL, 8)), DoorTracker.doors(entrance, 16, Pos(-136, -104), null))
    }

    private fun room(kind: String, vararg cells: Pos) = RunRecord.Room(kind, cells.toList(), 1, ClearScore.Room(kind, 1.0, true, emptyMap()))

    private fun track(vararg points: Triple<Int, Double, Double>) = Track().also { t -> points.forEach { (at, x, z) -> t.add(at, x, z) } }

    @Test
    fun `an older run has the doors that somebody walked through`() {
        val rooms = listOf(room("NORMAL", Pos(-200, -200), Pos(-168, -200)), room("PUZZLE", Pos(-136, -200)), room("BLOOD", Pos(-136, -168)))
        val walk = track(
            Triple(0, -185.0, -185.0), Triple(4, -160.0, -185.0), // within the long room
            Triple(8, -141.0, -184.0), Triple(12, -130.0, -186.0), // through a door
            Triple(16, -121.0, -174.0), Triple(20, -121.0, -160.0), // and through the next
        )
        val again = track(Triple(2, -130.0, -186.0), Triple(6, -141.0, -184.0))
        assertEquals(
            listOf(Door(Pos(-168, -200), true, Door.Kind.NORMAL, 6), Door(Pos(-136, -200), false, Door.Kind.BLOOD, 20)),
            Door.walked(rooms, listOf(walk, again)),
        )
        val wall = track(Triple(0, -141.0, -197.0), Triple(4, -130.0, -197.0))
        assertTrue(Door.walked(rooms, listOf(wall)).isEmpty(), "that is a wall, so the position was wrong")
    }

    @Test
    fun `doors come back from disk, and older runs can still be read`() {
        val doors = listOf(Door(Pos(-200, -200), true, Door.Kind.WITHER, 40), Door(Pos(-200, -200), false, Door.Kind.NORMAL, null))
        val run = RunRecord(
            0, "F7", true, false, 100, null, emptyList(), listOf(room("NORMAL", Pos(-200, -200))), null, null, null, null, emptyMap(), emptyMap(), emptyList(),
            doors, listOf(Pos(-168, -200)),
        )
        val read = RunStore.decode(RunStore.encode(run.withSecrets(emptyMap())))
        assertEquals(doors, read.doors)
        assertEquals(listOf(Pos(-168, -200)), read.unopened)
        val json = run.toJson().also { it.remove("doors"); it.remove("unopened") }
        assertTrue(RunRecord.fromJson(json).doors.isEmpty())
        assertTrue(RunRecord.fromJson(json).unopened.isEmpty())
        assertTrue(doors[0].openBy(40f))
        assertFalse(doors[0].openBy(39f))
        assertFalse(doors[1].openBy(9999f))
    }
}
