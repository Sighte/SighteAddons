package sighteaddons

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Built like the two NoammAddons classes that are read. */
class NoammMapTest {
    class UniqueRoom(var foundSecrets: Int)

    object DungeonScanner {
        val uniqueRooms = mutableMapOf("Mines" to UniqueRoom(3), "Blood" to UniqueRoom(0))
    }

    object Rebuilt

    @Test
    fun `reads the counters`() = assertEquals(mapOf("Mines" to 3, "Blood" to 0), NoammMap.read(DungeonScanner))

    @Test
    fun `another build of the mod is simply not read`() = assertNull(NoammMap.read(Rebuilt))
}
