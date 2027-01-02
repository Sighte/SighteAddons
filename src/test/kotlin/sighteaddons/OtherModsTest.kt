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
    fun `a failed lookup is not a count`() {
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
    fun `counts stand as they came, but a zero needs the total to be there`() {
        assertEquals(mapOf("A" to 10), OtherMods.settled(mapOf("A" to 10, "B" to 0), 30))
        assertEquals(mapOf("A" to 29, "B" to 0), OtherMods.settled(mapOf("A" to 29, "B" to 0), 30))
        assertEquals(mapOf("A" to 25, "B" to 10), OtherMods.settled(mapOf("A" to 25, "B" to 10), 30))
        assertEquals(mapOf("A" to 5, "B" to 4), OtherMods.settled(mapOf("A" to 5, "B" to 4), 30))
    }

    /**
     * A logged run started right after one that was given up with 17 secrets: NoammAddons counted those in,
     * and its five counts came to 60 in a dungeon where the party had found 43.
     */
    @Test
    fun `counts with the run before in them are not believed`() {
        val counts = mapOf("Tank" to 20, "Bers" to 9, "Heal" to 15, "Arch" to 2, "Mage" to 14)
        val guess = mapOf("Tank" to 13.43, "Bers" to 8.73, "Heal" to 12.14, "Arch" to 3.03, "Mage" to 5.67)
        assertEquals(mapOf("Bers" to 9, "Arch" to 2), OtherMods.settled(counts, 43, guess))
        // Two over may just be the tab list trailing.
        assertEquals(counts, OtherMods.settled(counts, 58, guess))
        // Only as many fall as it takes, and the one furthest off goes first.
        assertEquals(mapOf("B" to 12), OtherMods.settled(mapOf("A" to 20, "B" to 12), 25, mapOf("A" to 14.0, "B" to 11.0)))
    }

    /** From ADM's own source, `ClearBreakdown.kt`: both of its modes, and Hypixel not answering. */
    @Test
    fun `reads what ADM prints`() {
        fun read(text: String) = OtherMods.parse(text, own = true)?.let { Triple(it.mod, it.player, it.secrets) }
        assertEquals(Triple("ADM", "Sighte", 12), read("Sighte: 3-5 12 secrets 1 death"))
        assertEquals(Triple("ADM", "Sighte", 1), read("Sighte: 0-0 1 secrets"))
        assertEquals(Triple("ADM", "Sighte", 12), read("Sighte: 12 secrets"))
        assertEquals(Triple("ADM", "Sighte", null), read("Sighte: 3-5 ? secrets 2 deaths"))
        assertEquals(Triple("ADM", "Sighte", null), read("Sighte: ?"))
        // The same words from the server are somebody talking.
        assertNull(OtherMods.parse("Sighte: 3-5 12 secrets 1 death"))
        assertFalse(OtherMods.onLine("Sighte: 12 secrets", party, 40))
        for (line in listOf("[EC] Clear Breakdown", "Sighte: 3-5 12 secrets 1 death", "Other_1: 2-4 ? secrets 1 death", "Mage99: 0-1 3 secrets")) OtherMods.onLine(line, party, 40, own = true)
        assertEquals(mapOf("Sighte" to 12, "Mage99" to 3), OtherMods.counts())
        repeat(20) { OtherMods.waiting(setOf("ADM")) }
        assertFalse(OtherMods.waiting(setOf("ADM")))
    }

    /** Two runs as they were logged on Hypixel, with the names replaced. */
    @Test
    fun `takes ADM's counts of real runs`() {
        val five = setOf("P1", "P2", "P3", "P4", "P5")
        fun play(total: Int, vararg lines: String): Map<String, Int> {
            OtherMods.begin()
            for (line in lines) assertEquals("ADM", OtherMods.parse(line, own = true)?.mod)
            for (line in lines) OtherMods.onLine(line, five, total, own = true)
            repeat(20) { OtherMods.waiting(setOf("ADM")) }
            assertFalse(OtherMods.waiting(setOf("ADM")), "ADM has spoken, nothing is left to wait for")
            return OtherMods.settled(OtherMods.counts(), total)
        }
        assertEquals(
            mapOf("P1" to 16, "P2" to 7, "P3" to 8, "P4" to 9, "P5" to 5),
            play(46, "[ADM] P1: 6-7 16 secrets", "[ADM] P2: 3-4 7 secrets", "[ADM] P3: 2-8 8 secrets", "[ADM] P4: 1-6 9 secrets", "[ADM] P5: 0-6 5 secrets"),
        )
        // Seven of the party's 43 are missing, and P3 was alone in the rooms that had them: that zero is none.
        val known = play(43, "[ADM] P1: 5-5 15 secrets", "[ADM] P2: 3-3 11 secrets", "[ADM] P3: 1-6 0 secrets", "[ADM] P4: 4-10 7 secrets", "[ADM] P5: 0-6 3 secrets")
        assertEquals(mapOf("P1" to 15, "P2" to 11, "P4" to 7, "P5" to 3), known)
        val rows = ClearScore.rows(ClearScore.Run(five.map { ClearScore.Player(it, "Archer") }, emptyList(), null, 43, known)).associateBy { it.name }
        assertEquals(7.0, rows.getValue("P3").secrets)
        assertFalse(rows.getValue("P3").secretsExact)
        assertEquals(15.0, rows.getValue("P1").secrets)
    }

    private val party = setOf("Sighte", "Other_1", "Mage99")
    private fun any(line: String, heading: Boolean = false) = OtherMods.anyCounts(line, party, "Sighte", heading)

    @Test
    fun `any wording with a name and secrets`() {
        val one = mapOf("Sighte" to 12)
        for (line in listOf(
            "ADM » Sighte: 12 secrets", "[ADM] Sighte found 12 secrets", "ADM > Sighte | Rooms: 5 | Secrets: 12 | Deaths: 1", "Sighte (Archer) - 5 rooms, 12 secrets, 1 death",
            "[ADM] Sighte -> 12/50 Secrets", "Sighte Secrets Found: 12", "Secrets » Sighte 12", "Secrets: Sighte (Archer): 12", "You found 12 secrets", "12 secrets by Sighte",
            "Sighte found 12 secrets (23,456 total)", "Sighte 5 rooms 12 secrets 3.4 secrets/min",
        )) assertEquals(one, any(line), line)
        assertEquals(mapOf("Sighte" to 12, "Other_1" to 9, "Mage99" to 0), any("Secrets: Sighte 12, Other_1 9, Mage99 0"))
        assertEquals(mapOf("Sighte" to 12, "Other_1" to 9), any("Sighte: 12 secrets | Other_1: 9 secrets"))
        assertEquals(one, any(" Sighte: 12", heading = true))
    }

    @Test
    fun `a name and a number are not enough`() {
        for (line in listOf("Sighte: 12", "Sighte died 3 times", "Failed to get secrets for Sighte. Error: HTTP 429", "Stranger: 12 secrets", "Sighte 3 rooms, ? secrets 1 death", "Sighte 5 rooms 3.4 secrets/min", "Sighte5: 12 secrets")) {
            assertEquals(emptyMap<String, Int>(), any(line), line)
        }
    }

    @Test
    fun `any wording counts only from this client, and a known format beats it`() {
        val line = "Secrets this run:\n Sighte: 12\n Other_1: 9\nScore\n Mage99: 30"
        assertFalse(OtherMods.onLine(line, party, 40))
        assertTrue(OtherMods.onLine(line, party, 40, own = true))
        assertEquals(mapOf("Sighte" to 12, "Other_1" to 9), OtherMods.counts())
        assertTrue(OtherMods.onLine("Odin » Sighte -> 10 Secrets", party, 40))
        assertFalse(OtherMods.onLine("Sighte found 14 secrets", party, 40, own = true))
        assertEquals(mapOf("Sighte" to 10, "Other_1" to 9), OtherMods.counts())
    }

    @Test
    fun `Odin leaves out the local player, whose count is the rest`() {
        val names = listOf("Me", "A", "B")
        val run = ClearScore.Run(names.map { ClearScore.Player(it, "Archer", 0) }, emptyList(), null, 40, mapOf("A" to 12, "B" to 9))
        val me = ClearScore.rows(run).first { it.name == "Me" }
        assertEquals(19.0, me.secrets)
        assertFalse(me.secretsExact)
    }
}
