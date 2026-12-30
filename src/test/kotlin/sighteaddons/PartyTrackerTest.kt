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
        assertEquals(listOf(0, 1, 2), PartyTracker.free(emptyList(), markers))
    }

    @Test
    fun `a player who is seen takes their own marker out`() {
        val markers = listOf(Point(0.0, 0.0), Point(room * 2, 0.0), Point(0.0, room * 2))
        assertEquals(listOf(0, 2), PartyTracker.free(listOf(Point(room * 2 + 3, 1.0)), markers))
    }

    @Test
    fun `with a marker missing, those who can be followed still are`() {
        assertEquals(listOf(0, 1), PartyTracker.free(listOf(Point(500.0, 0.0)), listOf(Point(0.0, 0.0), Point(room, 0.0))))
        val markers = listOf(Point(100.0, 0.0), Point(3.0, 0.0))
        assertEquals(mapOf(0 to 1, 2 to 0), PartyTracker.nearest(listOf(Point(0.0, 0.0), null, Point(95.0, 0.0)), markers))
        assertEquals(emptyMap<Int, Int>(), PartyTracker.nearest(listOf(Point(50.0, 0.0)), markers))
    }

    @Test
    fun `two seen players side by side each take one marker`() {
        val markers = listOf(Point(0.0, 0.0), Point(2.0, 0.0), Point(100.0, 0.0))
        assertEquals(listOf(2), PartyTracker.free(listOf(Point(1.9, 0.0), Point(1.0, 0.0)), markers))
    }

    @Test
    fun `markers that trade places for a moment move nobody, a leap does`() {
        val member = Member("A")
        fun sample(x: Double, at: Int) = PartyTracker.believable(member, Point(x, 0.0), at).also { if (it) PartyTracker.place(member, x, 0.0, at) }
        assertTrue(sample(0.0, 0))
        assertTrue(sample(10.0, 4))
        assertFalse(sample(70.0, 8))
        assertTrue(sample(12.0, 12))
        assertFalse(sample(100.0, 16))
        assertTrue(sample(104.0, 20))
        // Long unseen: there is nothing to doubt it by.
        assertTrue(sample(0.0, 200))
    }

    @Test
    fun `one player without a marker does not cost the others theirs, even when they leap`() {
        val (ahead, clearing) = listOf(Member("Ahead"), Member("Clearing"))
        fun sample(at: Int, vararg x: Double) = PartyTracker.follow(listOf(ahead, clearing), x.map { Point(it, 0.0) }, at)
        sample(0, 0.0, 100.0)
        sample(4, 104.0)
        assertEquals(104.0, clearing.last!!.x)
        assertEquals(0.0, ahead.last!!.x)
        for (i in 0..9) sample(8 + i * 4, 200.0)
        assertEquals(200.0, clearing.last!!.x)
        assertEquals(0.0, ahead.last!!.x)
        // Back again, and the order counts once more.
        for (i in 0..2) sample(100 + i * 4, 3.0, 204.0)
        assertEquals(listOf(3.0, 204.0), listOf(ahead.last!!.x, clearing.last!!.x))
    }
}
