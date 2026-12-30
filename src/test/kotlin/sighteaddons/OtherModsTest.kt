package sighteaddons

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Lines rendered from the formats in each mod's source; none was captured in game. */
class OtherModsTest {
    @AfterEach
    fun reset() {
        OtherMods.begin()
        OtherMods.end(emptySet())
    }

    private fun read(text: String) = OtherMods.parse(text)?.let { Triple(it.mod, it.player, it.secrets) }

    @Test
    fun `reads each mod's line`() {
        assertEquals(Triple("NoammAddons", "Sighte", 14), read("[NA] Sighte: 6-8 Rooms | 14 Secrets | 1 Death"))
        assertEquals(Triple("Stella", "Sighte", 14), read("| Sighte cleared 6-8 rooms | 14 secrets | 0 deaths"))
        assertEquals(Triple("BetterMap", "Sighte", 14), read("[BM] Sighte cleared 6-8 rooms | 14 secrets | 0 deaths"))
        assertEquals(Triple("Odin", "Sighte", 14), read("Odin » Sighte -> 14 Secrets"))
        assertEquals(Triple("Devonian", "Sighte", 14), read("[Devonian] Sighte 14 Secrets"))
        assertEquals(Triple("Frost", "Sighte", 14), read("[Frost] Sighte (M): 7 rooms, 14 secrets"))
        assertEquals("Skyblocker", read("[Skyblocker] Sighte (Mage) found 14 secrets. They have 20,000 total.")?.first)
    }

    @Test
    fun `a zero that may be a failed lookup is not a count`() {
        assertEquals(Triple("NoammAddons", "Sighte", null), read("[NA] Sighte: 6-8 Rooms | 0 Secrets"))
        assertEquals(Triple("NoammAddons", "Sighte", null), read("[Noamm] Sighte: 6 Rooms | ? Secrets | 2 Deaths"))
        assertEquals(Triple("Odin", "Sighte", null), read("Odin » Sighte -> Failed to get secrets"))
        assertEquals(0, read("Odin » Sighte -> 0 Secrets")?.third)
    }

    @Test
    fun `people talking are not mods`() {
        assertNull(read("Party > [MVP+] Sighte: Odin » Troll -> 99 Secrets"))
        assertNull(read("Sighte: 14 Secrets"))
    }

    @Test
    fun `only the party, and never more than the floor had`() {
        val party = setOf("Sighte", "Other")
        assertFalse(OtherMods.onLine("Odin » Stranger -> 5 Secrets", party, 40))
        assertFalse(OtherMods.onLine("Odin » Sighte -> 21345 Secrets", party, 40))
        assertEquals(emptyMap<String, Int>(), OtherMods.counts())
        assertTrue(OtherMods.onLine("Odin » Sighte -> 12 Secrets", party, 40))
        assertFalse(OtherMods.onLine("Odin » Sighte -> 12 Secrets", party, 40))
        // A second mod that asked before Hypixel had caught up.
        assertFalse(OtherMods.onLine("Odin » Sighte -> 0 Secrets", party, 40))
        assertEquals(mapOf("Sighte" to 12), OtherMods.counts())
    }

    @Test
    fun `the summary waits for a mod that has yet to speak, but not twice for one that never does`() {
        val both = setOf("Odin", "NoammAddons")
        assertFalse(OtherMods.waiting(emptySet()))
        repeat(100) { assertTrue(OtherMods.waiting(both)) }
        OtherMods.onLine("Odin » Sighte -> 12 Secrets", setOf("Sighte"), 40)
        repeat(100) { assertTrue(OtherMods.waiting(both)) }
        OtherMods.end(both)
        OtherMods.begin()
        assertTrue(OtherMods.waiting(both))
        OtherMods.onLine("Odin » Sighte -> Failed to get secrets", setOf("Sighte"), 40)
        repeat(10) { assertTrue(OtherMods.waiting(both)) }
        assertFalse(OtherMods.waiting(both))
    }

    @Test
    fun `counts that cannot be true are not believed`() {
        assertEquals(mapOf("A" to 10), OtherMods.plausible(mapOf("A" to 10, "B" to 0), 30, 5))
        assertEquals(emptyMap<String, Int>(), OtherMods.plausible(mapOf("A" to 25, "B" to 10), 30, 5))
        assertEquals(emptyMap<String, Int>(), OtherMods.plausible(mapOf("A" to 5, "B" to 4), 30, 2))
        assertEquals(mapOf("A" to 15, "B" to 14), OtherMods.plausible(mapOf("A" to 15, "B" to 14), 30, 2))
    }

    @Test
    fun `Odin leaves out the local player, whose count is the rest`() {
        val names = listOf("Me", "A", "B")
        val run = ClearScore.Run(names.map { ClearScore.Player(it, "Archer", 0) }, emptyList(), null, 40, mapOf("A" to 12, "B" to 9))
        val me = ClearScore.rows(run).first { it.name == "Me" }
        assertEquals(19.0, me.secrets, 1e-9)
        assertFalse(me.secretsExact)
    }
}
