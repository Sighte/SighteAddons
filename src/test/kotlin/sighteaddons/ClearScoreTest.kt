package sighteaddons

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sighteaddons.ClearScore.Player
import sighteaddons.ClearScore.Room
import sighteaddons.ClearScore.Run

class ClearScoreTest {
    private val mage = Player("Mag", "Mage")
    private val archer = Player("Arc", "Archer")
    private val healer = Player("Hea", "Healer")

    private fun blood(vararg ticks: Pair<String, Int>) = Room("Blood", 0.0, true, mapOf(*ticks), blood = true)

    private fun rows(
        players: List<Player>, rooms: List<Room>, bloodSeconds: Double? = 44.0,
        floorSecrets: Int? = null, known: Map<String, Int> = emptyMap(),
    ) = ClearScore.rows(Run(players, rooms, bloodSeconds, floorSecrets, known)).associateBy { it.name }

    @Test
    fun `a room is split by the time spent before it was cleared`() {
        val rows = rows(listOf(archer, healer), listOf(Room("A", 2.0, true, mapOf("Arc" to 300, "Hea" to 100))))
        assertEquals(1.5, rows["Arc"]!!.score!!, 1e-9)
        assertEquals(0.5, rows["Hea"]!!.score!!, 1e-9)
    }

    @Test
    fun `walking through is not helping`() {
        assertEquals(mapOf("A" to 1.0), ClearScore.shares(mapOf("A" to 400, "B" to 40)))
        assertEquals(mapOf("A" to 1.0), ClearScore.shares(mapOf("A" to 30, "B" to 16)))
    }

    @Test
    fun `a room that clears as you step in still counts`() {
        assertEquals(mapOf("A" to 1.0), ClearScore.shares(mapOf("A" to 4)))
        assertEquals(emptyMap<String, Double>(), ClearScore.shares(emptyMap()))
        assertEquals(emptyMap<String, Double>(), ClearScore.shares(mapOf("A" to 0)))
    }

    @Test
    fun `an uncleared room pays nobody`() {
        assertEquals(0.0, rows(listOf(archer), listOf(Room("A", 1.0, false, mapOf("Arc" to 300))))["Arc"]!!.score)
    }

    @Test
    fun `the mage is scored on the camp and nothing else`() {
        val rooms = listOf(blood("Mag" to 880), Room("A", 2.0, true, mapOf("Mag" to 200, "Arc" to 200), secrets = 8))
        val rows = rows(listOf(mage, archer), rooms, bloodSeconds = 52.0, floorSecrets = 8)
        assertEquals(5.7, rows["Mag"]!!.score!!, 1e-9)
        assertTrue(rows["Mag"]!!.camper)
        // Clearing next to the Mage costs nothing: the room and its secrets are the Archer's.
        assertEquals(2.0 + 8 * 0.25, rows["Arc"]!!.score!!, 1e-9)
    }

    @Test
    fun `a mage without a finished blood room has no score`() {
        val row = rows(listOf(mage, archer), listOf(blood("Mag" to 600)), bloodSeconds = null)["Mag"]!!
        assertNull(row.score)
        assertTrue(row.camper)
    }

    @Test
    fun `a mage whose camp was over before we joined is scored on their rooms`() {
        val run = Run(listOf(mage, archer), listOf(Room("A", 1.0, true, mapOf("Mag" to 300))), null, null, emptyMap(), late = true)
        assertEquals(1.0, ClearScore.rows(run).first { it.name == "Mag" }.score!!, 1e-9)
    }

    @Test
    fun `of two mages the one in the blood room is the camper`() {
        val other = Player("Mg2", "Mage")
        val rows = rows(listOf(other, mage), listOf(blood("Mag" to 800, "Mg2" to 90), Room("A", 1.0, true, mapOf("Mg2" to 300))))
        assertTrue(rows["Mag"]!!.camper)
        assertFalse(rows["Mg2"]!!.camper)
        assertEquals(1.0, rows["Mg2"]!!.score!!, 1e-9)
    }

    @Test
    fun `whoever camps instead of the mage is paid for it on top`() {
        val rooms = listOf(blood("Hea" to 800), Room("A", 1.0, true, mapOf("Mag" to 300)), Room("B", 0.5, true, mapOf("Hea" to 300)))
        val rows = rows(listOf(mage, healer), rooms)
        assertEquals(1.0, rows["Mag"]!!.score!!, 1e-9)
        assertEquals(12.5, rows["Hea"]!!.score!!, 1e-9)
    }

    @Test
    fun `a short camp by somebody else does not land on a mage who cleared`() {
        val rows = rows(listOf(mage, healer), listOf(blood("Hea" to 300), Room("A", 1.0, true, mapOf("Mag" to 300))), bloodSeconds = 50.0)
        assertEquals(1.0, rows["Mag"]!!.score!!, 1e-9)
        assertEquals(7.5, rows["Hea"]!!.score!!, 1e-9)
        // A look inside is not a camp, though.
        val passing = rows(listOf(mage, healer), listOf(blood("Hea" to 80), Room("A", 1.0, true, mapOf("Mag" to 300))), bloodSeconds = 50.0)
        assertTrue(passing["Mag"]!!.campOnly)
    }

    @Test
    fun `the mage's part of a crypt goes to whoever stood there too`() {
        val rooms = listOf(blood("Mag" to 880), Room("A", 1.0, true, mapOf("Arc" to 100), crypts = mapOf("Mag" to 1.0, "Arc" to 1.0)))
        assertEquals(1.5, rows(listOf(mage, archer), rooms)["Arc"]!!.score!!, 1e-9)
    }

    @Test
    fun `estimated secrets add up to the floor's total`() {
        val run = Run(
            listOf(archer, healer),
            listOf(Room("A", 1.0, true, mapOf("Arc" to 300), secrets = 3), Room("B", 1.0, true, mapOf("Hea" to 300), secrets = 1)),
            null, 20, emptyMap(),
        )
        assertEquals(mapOf("Arc" to 15.0, "Hea" to 5.0), ClearScore.secrets(run))
    }

    @Test
    fun `secrets without a counter go to rooms that had some to give`() {
        val run = Run(
            listOf(archer, healer),
            listOf(
                Room("Seen", 1.0, true, mapOf("Arc" to 300), secrets = 4, maxSecrets = 4),
                Room("Unseen", 1.0, true, mapOf("Hea" to 300), secrets = 0, maxSecrets = 8),
                Room("Empty", 1.0, true, mapOf("Hea" to 300)),
            ),
            null, 10, emptyMap(),
        )
        assertEquals(mapOf("Arc" to 4.0, "Hea" to 6.0), ClearScore.secrets(run))
    }

    @Test
    fun `known secrets stand and the rest is shared`() {
        val rooms = listOf(Room("A", 1.0, true, mapOf("Arc" to 300, "Hea" to 300), secrets = 6))
        val rows = rows(listOf(archer, healer), rooms, floorSecrets = 20, known = mapOf("Arc" to 13))
        assertEquals(13.0, rows["Arc"]!!.secrets)
        assertTrue(rows["Arc"]!!.secretsExact)
        assertEquals(7.0, rows["Hea"]!!.secrets, 1e-9)
        assertFalse(rows["Hea"]!!.secretsExact)
        assertEquals(0.5 + 13 * 0.25, rows["Arc"]!!.score!!, 1e-9)
    }

    @Test
    fun `secrets collected after the clear count where they were collected`() {
        val room = Room("A", 1.0, true, mapOf("Arc" to 300), allTicks = mapOf("Arc" to 300, "Hea" to 300), secrets = 4)
        val rows = rows(listOf(archer, healer), listOf(room))
        assertEquals(1.0 + 0.5, rows["Arc"]!!.score!!, 1e-9)
        assertEquals(0.5, rows["Hea"]!!.score!!, 1e-9)
    }

    @Test
    fun `crypts are paid by presence and the best score comes first`() {
        val run = Run(listOf(archer, healer), listOf(Room("A", 1.0, true, mapOf("Hea" to 300), crypts = mapOf("Hea" to 2.0))), null, null, emptyMap())
        val rows = ClearScore.rows(run)
        assertEquals("Hea", rows.first().name)
        assertEquals(1.5, rows.first().score!!, 1e-9)
    }
}
