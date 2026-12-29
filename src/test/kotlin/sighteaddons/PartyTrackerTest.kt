package sighteaddons

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import sighteaddons.PartyTracker.Point

class PartyTrackerTest {
    @BeforeEach
    @AfterEach
    fun reset() = PartyTracker.reset()

    private fun tab(vararg players: String, extra: List<String> = emptyList()): List<String?> {
        val rows = MutableList<String?>(20) { null }
        players.forEachIndexed { i, row -> rows[1 + i * 4] = row }
        return rows + extra
    }

    @Test
    fun `reads names and classes with any rank`() {
        PartyTracker.readRows(tab("[42] Sighte (Mage XX)", "[300] [MVP+] Arc_1 ♲ (Archer L)", "[7] [YOUTUBE] Tank (Tank 0)"), 0)
        assertEquals(listOf("Sighte" to "Mage", "Arc_1" to "Archer", "Tank" to "Tank"), PartyTracker.members().map { it.name to it.dungeonClass })
    }

    @Test
    fun `a death keeps the class and counts once from chat and tab`() {
        PartyTracker.readRows(tab("[42] A (Mage XX)"), 0)
        PartyTracker.onDeath("A", 100)
        PartyTracker.readRows(tab("[42] A (Mage XX)"), 110) // the tab is still behind
        assertFalse(PartyTracker.member("A")!!.alive)
        PartyTracker.readRows(tab("[42] A (DEAD)"), 130)
        PartyTracker.readRows(tab("[42] A (DEAD)"), 400)
        assertEquals(1, PartyTracker.member("A")!!.deaths)
        assertEquals("Mage", PartyTracker.member("A")!!.dungeonClass)

        PartyTracker.onRevive("A", 500)
        PartyTracker.readRows(tab("[42] A (DEAD)"), 510)
        assertTrue(PartyTracker.member("A")!!.alive)
        PartyTracker.readRows(tab("[42] A (Mage XX)"), 600)
        PartyTracker.readRows(tab("[42] A (DEAD)"), 900)
        assertEquals(2, PartyTracker.member("A")!!.deaths)
    }

    @Test
    fun `reads the party's totals`() {
        PartyTracker.readRows(tab("[42] A (Mage XX)", extra = listOf("Secrets Found: 31", "Crypts: 4", "Secrets Found: 71.4%")), 0)
        assertEquals(31, PartyTracker.floorSecrets)
        assertEquals(4, PartyTracker.crypts)
    }

    private val room = 32.0

    @Test
    fun `markers go to hidden players in order`() {
        val markers = listOf(Point(0.0, 0.0), Point(room, 0.0), Point(0.0, room))
        assertEquals(listOf(0, 1, 2), PartyTracker.match(emptyList(), 3, markers))
    }

    @Test
    fun `a player who is seen takes their own marker out`() {
        val markers = listOf(Point(0.0, 0.0), Point(room * 2, 0.0), Point(0.0, room * 2))
        assertEquals(listOf(0, 2), PartyTracker.match(listOf(Point(room * 2 + 3, 1.0)), 2, markers))
    }

    @Test
    fun `counts that disagree place nobody`() {
        assertNull(PartyTracker.match(emptyList(), 2, listOf(Point(0.0, 0.0))))
        assertNull(PartyTracker.match(listOf(Point(500.0, 0.0)), 1, listOf(Point(0.0, 0.0), Point(room, 0.0))))
    }

    @Test
    fun `two seen players side by side each take one marker`() {
        val markers = listOf(Point(0.0, 0.0), Point(2.0, 0.0), Point(100.0, 0.0))
        assertEquals(listOf(2), PartyTracker.match(listOf(Point(1.9, 0.0), Point(1.0, 0.0)), 1, markers))
    }
}
