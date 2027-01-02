package sighteaddons

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sighteaddons.ClearScore.Player
import sighteaddons.ClearScore.Room
import sighteaddons.ClearScore.Run
import kotlin.math.abs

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
        // Clearing next to the Mage costs nothing: the room is the Archer's. Secrets are estimated for both.
        assertEquals(2.0 + 4 * 0.25, rows["Arc"]!!.score!!, 1e-9)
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

    private val pair = listOf(Room("A", 1.0, true, mapOf("Arc" to 300, "Hea" to 300), secrets = 6, maxSecrets = 8))

    @Test
    fun `without a count it is an estimate, and only for those without one`() {
        val rows = rows(listOf(archer, healer), pair, floorSecrets = 20)
        assertEquals(10.0, rows["Arc"]!!.secrets!!, 1e-9)
        assertTrue(rows["Arc"]!!.secretsGuessed && !rows["Arc"]!!.secretsExact)
        assertEquals(0.5 + 10 * 0.25, rows["Arc"]!!.score!!, 1e-9)
        assertNull(rows(listOf(archer, healer), emptyList(), floorSecrets = 20)["Arc"]!!.secrets)
        val three = rows(listOf(archer, healer, mage), pair, floorSecrets = 20, known = mapOf("Arc" to 13))
        assertEquals(13.0, three["Arc"]!!.secrets)
        assertTrue(three["Arc"]!!.secretsExact && !three["Arc"]!!.secretsGuessed)
        assertEquals(7.0, three["Hea"]!!.secrets!!, 1e-9)
        assertEquals(0.0, three["Mag"]!!.secrets!!, 1e-9)
    }

    /** `secrets;ticks before the clear;ticks after it` for the rooms of a run on Hypixel, players as numbers. */
    private fun logged(total: Int, rooms: String, known: Map<String, Int> = emptyMap()): Run {
        fun ticks(text: String) = text.split(',').filter { it.isNotEmpty() }.associate { "P" + it.substringBefore('=') to it.substringAfter('=').toInt() }
        return Run(List(5) { Player("P${it + 1}", "Archer") }, rooms.trim().split(Regex("\\s+")).map { room ->
            val (secrets, before, after) = room.split(';')
            val all = HashMap(ticks(before))
            ticks(after).forEach { (name, ticks) -> all.merge(name, ticks, Int::plus) }
            Room("A", 1.0, true, ticks(before), all, secrets.toInt())
        }, null, total, known)
    }

    private val threeCounted = """
            6;2=12,5=40,4=36,1=24,3=32;2=24,5=32,1=28,4=24,3=544 2;1=32;1=120,3=28 2;2=16,5=8,4=16;2=148,5=32,4=20
            5;2=104,5=96,4=108;2=468,5=24,4=24,3=176 5;1=208;1=356,3=148 7;2=12,5=28,4=28;2=448,5=168,4=24
            2;2=4,5=8,4=12;2=88,5=44,4=24 2;1=44;1=160 2;2=108,5=108,4=108;2=72,5=116,1=32,4=460
            1;1=56;1=152 4;1=64;1=316 3;5=116;5=348
            1;5=284;5=28 3;3=168;3=52
    """
    private val zeroWrong = """
            5;2=228,3=228,4=228,1=20,5=56;2=356,3=116,1=20,4=20,5=56 2;1=56;1=168 1;1=52;1=72
            5;1=168;1=512 2;2=64,3=68,4=76;2=420,3=56,1=20,4=16,5=32 4;2=44,3=60,4=60;2=300,3=20,4=20
            4;2=28,3=36,4=28;2=32,3=252,4=36 1;2=20,3=20;2=48,3=68,4=20 2;2=24,3=32,4=32;2=28,3=20,4=448
            3;1=40;1=284 5;5=64;2=44,3=84,1=96,5=452 5;3=104;3=468
            1;5=276;5=156 3;2=92,3=68,5=4;2=24,5=24
    """

    @Test
    fun `the estimate comes close to what ADM counted`() {
        fun off(total: Int, rooms: String, vararg adm: Int?): Double {
            val guess = ClearScore.secrets(logged(total, rooms))
            assertEquals(total.toDouble(), guess.values.sum(), 1e-9)
            return adm.withIndex().filter { it.value != null }.map { (i, count) -> abs(guess.getValue("P${i + 1}") - count!!) }.average()
        }
        val off = listOf(
            off(46, """
            1;4=40,1=48,2=44,3=36,5=40;4=20,1=56,2=76,3=28,5=28 4;4=36,3=28,5=28;4=44,1=68,2=488,3=44,5=44 2;1=52;1=184
            3;4=12,3=172,5=172;4=148,1=72,3=24,5=24 3;1=32;1=296 6;1=72;1=336
            1;4=68,3=64,5=68;4=188,3=32,5=32 4;4=80,3=80,5=80;4=392,3=184,5=32 5;4=120,3=92,5=112;4=52,3=40,5=452
            6;3=248;3=468 2;4=276;4=64 2;1=20;1=4,2=144,3=44
            6;1=120,2=24;1=412,2=48,3=92 1;2=320;
            """, 16, 7, 8, 9, 5),
            // ADM had no answer for the third, who found the seven the others left.
            off(43, """
            4;5=64,2=28,4=60,3=60;5=28,1=40,2=288,4=20,3=32 6;1=160,2=40;1=508,2=272 4;2=100;2=372
            1;1=40;1=88 5;1=48;1=460 3;5=60,4=56,3=56;5=64,4=40,3=188
            3;1=112;1=88 3;5=16,4=24,3=16;5=40,4=36,3=268 1;5=32,4=40,3=32;5=36,4=52,3=140
            2;5=1048,4=44;5=120,4=32 6;4=112;5=88,4=620 1;4=32;4=72
            1;1=276; 2;2=232;2=228
            """, 15, 11, 7, 7, 3),
            off(46, threeCounted, null, 16, 9, 2, null),
        )
        assertTrue(off.all { it < 1.2 }, "$off secrets a player")
    }

    @Test
    fun `two without a count share what is left by the estimate`() {
        val rows = ClearScore.rows(logged(46, threeCounted, mapOf("P2" to 16, "P3" to 9, "P4" to 2))).associateBy { it.name }
        assertEquals(listOf(16.0, 9.0, 2.0), listOf("P2", "P3", "P4").map { rows[it]!!.secrets })
        assertEquals(19.0, rows["P1"]!!.secrets!! + rows["P5"]!!.secrets!!, 1e-9)
        assertTrue(rows["P1"]!!.secrets!! in 12.0..15.0 && rows["P1"]!!.secretsGuessed)
    }

    /**
     * ADM's counts came to 47 of 43, with a zero for somebody who was alone with a room's five secrets. The
     * party had given up a run with 36 secrets just before, so some of those were in the other counts.
     */
    @Test
    fun `counts that are too many together are brought down to what the party found`() {
        val adm = mapOf("P1" to 17, "P2" to 13, "P3" to 0, "P4" to 4, "P5" to 13)
        val known = OtherMods.settled(adm, 43, ClearScore.guess(logged(43, zeroWrong)))
        assertEquals(mapOf("P2" to 13), known)
        val rows = ClearScore.rows(logged(43, zeroWrong, known)).associateBy { it.name }
        assertEquals(43.0, rows.values.sumOf { it.secrets!! }, 1e-9)
        assertTrue(rows["P3"]!!.secrets!! in 8.0..12.0 && rows["P3"]!!.secretsGuessed)
        assertTrue(rows["P5"]!!.secrets!! in 5.0..8.0 && rows["P5"]!!.secretsGuessed)
        // Where the total fits, a zero is a zero.
        assertEquals(mapOf("P1" to 43, "P3" to 0), OtherMods.settled(mapOf("P1" to 43, "P3" to 0), 43, mapOf("P3" to 9.0)))
    }

    private val zeroRight = """
            7;1=44,3=76,4=56,2=76;3=28,2=492,5=24 8;1=104,3=228,4=40,2=228,5=200;1=48,3=28,4=96,2=56,5=820 4;1=108,4=80;1=36,4=100,2=440
            2;1=152,4=32;1=140,4=144 4;2=12,5=12;1=32,3=32,2=372,5=44 1;3=76,2=92,5=80;3=20,4=52,2=56,5=208
            3;1=188;1=100 2;3=52,4=32,2=56,5=48;3=24,2=56,5=232 2;3=84,2=88,5=68;3=408,2=36,5=48
            2;1=16,2=32;1=8,2=132 6;1=56;1=72,4=100,5=584 7;4=320;4=104,2=328
    """

    /** ADM knew four of the five: the zero was right, and the 18 that were missing are the fifth's. */
    @Test
    fun `a zero stands while somebody else has no count`() {
        val adm = mapOf("P1" to 5, "P2" to 24, "P3" to 2, "P4" to 0)
        val guess = ClearScore.guess(logged(49, zeroRight))
        assertTrue(guess.getValue("P4") > 3.0)
        val known = OtherMods.settled(adm, 49, guess, everybody = false)
        assertEquals(adm, known)
        val rows = ClearScore.rows(logged(49, zeroRight, known)).associateBy { it.name }
        assertEquals(0.0, rows["P4"]!!.secrets)
        assertEquals(18.0, rows["P5"]!!.secrets)
        // Unless they must have found some: P3 was alone in the rooms where they were.
        assertEquals(mapOf("P2" to 7), OtherMods.settled(mapOf("P2" to 7, "P3" to 0), 46, mapOf("P3" to 9.5), everybody = false))
    }

    @Test
    fun `known secrets stand and the only one left out gets the rest`() {
        val rows = rows(listOf(archer, healer), pair, floorSecrets = 20, known = mapOf("Arc" to 13))
        assertEquals(13.0, rows["Arc"]!!.secrets)
        assertTrue(rows["Arc"]!!.secretsExact)
        assertEquals(7.0, rows["Hea"]!!.secrets)
        assertFalse(rows["Hea"]!!.secretsExact)
        assertEquals(0.5 + 13 * 0.25, rows["Arc"]!!.score!!, 1e-9)
    }

    @Test
    fun `a puzzle pays its solver, not whoever waited in it`() {
        val quiz = Room("Quiz", 1.0, true, mapOf("Arc" to 80, "Hea" to 400), solvedBy = mapOf("Arc" to 1.0))
        val rows = rows(listOf(archer, healer), listOf(quiz))
        assertEquals(1.0, rows["Arc"]!!.score!!, 1e-9)
        assertEquals(0.0, rows["Hea"]!!.score!!, 1e-9)
        assertEquals(mapOf("Hea" to 1.0), ClearScore.shares(quiz, "Arc"))
    }

    @Test
    fun `crypts are paid by presence and the best score comes first`() {
        val run = Run(listOf(archer, healer), listOf(Room("A", 1.0, true, mapOf("Hea" to 300), crypts = mapOf("Hea" to 2.0))), null, null, emptyMap())
        val rows = ClearScore.rows(run)
        assertEquals("Hea", rows.first().name)
        assertEquals(1.5, rows.first().score!!, 1e-9)
    }
}
