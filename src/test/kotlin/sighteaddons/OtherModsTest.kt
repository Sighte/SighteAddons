package sighteaddons

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Lines rendered from the formats in each mod's source; none was captured in game. */
class OtherModsTest {
    @AfterEach
    fun reset() {
        OtherMods.reset()
        PartyTracker.reset()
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
        assertNull(read("[NA] Sighte: 6-8 Rooms | 0 Secrets"))
        assertEquals(0, read("Odin » Sighte -> 0 Secrets")?.third)
    }

    @Test
    fun `people talking are not mods`() {
        assertNull(read("Party > [MVP+] Sighte: Odin » Troll -> 99 Secrets"))
        assertNull(read("Sighte: 14 Secrets"))
    }

    @Test
    fun `only the party, and never more than the floor had`() {
        PartyTracker.readRows(listOf(null, "[42] Sighte (Mage XX)", "Secrets Found: 40"), 0)
        OtherMods.onLine("Odin » Stranger -> 5 Secrets")
        OtherMods.onLine("Odin » Sighte -> 21345 Secrets")
        assertEquals(emptyMap<String, Int>(), OtherMods.counts())
        OtherMods.onLine("Odin » Sighte -> 12 Secrets")
        assertEquals(mapOf("Sighte" to 12), OtherMods.counts())
    }
}
