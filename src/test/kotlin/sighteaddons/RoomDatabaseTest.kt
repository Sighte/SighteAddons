package sighteaddons

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RoomDatabaseTest {
    @Test
    fun `resolves a room by name`() {
        assertEquals("PUZZLE", RoomDatabase.infoByName("Ice Fill")?.type)
        assertEquals("TRAP", RoomDatabase.infoByName("New Trap")?.type)
        assertEquals("RARE", RoomDatabase.infoByName("Trinity")?.type)
        assertEquals("NORMAL", RoomDatabase.infoByName("Mossy")?.type)
        assertEquals(10, RoomDatabase.infoByName("Mines")?.secrets)
        assertNull(RoomDatabase.infoByName("Not A Room"))
    }

    /** A core per variant; the second kind arrived with Hypixel's rework of the room. */
    @Test
    fun `knows Ice Fill before and after its rework`() {
        for (core in listOf(1140917779, -1936614296, 1408903757, 1631109472)) {
            assertTrue(RoomDatabase.lookup(core).any { it.name == "Ice Fill" })
        }
        assertTrue(RoomDatabase.lookup("0".repeat(129).hashCode()).isEmpty())
    }

    @Test
    fun `the map settles which of two lookalikes it is`() {
        fun name(type: RoomType) = TrackedRoom(type, emptySet(), emptySet()).also { it.identify(RoomDatabase.lookup(1140917779)) }.info?.name
        assertEquals("Ice Fill", name(RoomType.PUZZLE))
        assertEquals("Withermancer", name(RoomType.ROOM))
    }

    /** [RoomWeights] names three puzzles by hand; a typo there would go unnoticed. */
    @Test
    fun `starting values for the rooms in the database`() {
        fun worth(name: String): Double {
            val info = RoomDatabase.infoByName(name)!!
            return RoomWeights.weigh(name, info.type, 1, null, null)
        }
        assertEquals(2.0, worth("Ice Fill"))
        assertEquals(1.5, worth("Water Board"))
        assertEquals(1.0, worth("Quiz"))
        assertEquals(1.0, worth("Boulder"))
        assertEquals(1.0, worth("New Trap"))
        assertEquals(1.0, worth("Trinity"))
        assertEquals(0.75, worth("Admin"))
    }
}
