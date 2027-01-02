package sighteaddons

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import sighteaddons.BonusKill.MIMIC
import sighteaddons.BonusKill.PRINCE

class BonusKillsTest {
    private val party = setOf("Mag", "Arc", "Ber")

    @BeforeEach
    fun clean() = BonusKills.reset()

    private fun say(text: String, at: Int = 100) = BonusKills.onChat(text, "Arc", party, at)

    private fun shares(kill: BonusKill) = BonusKills.shares()[kill]

    @Test
    fun `the Prince is whose chat names it`() {
        say("A Prince falls. +1 Bonus Score")
        // One's own mod tells the party, and that comes back.
        say("Party > [MVP+] Arc: Prince Killed!", 105)
        assertEquals(mapOf("Arc" to 1.0), shares(PRINCE))
        say("Party > Ber: Prince Killed", 400)
        assertEquals(mapOf("Arc" to 1.0), shares(PRINCE))
    }

    @Test
    fun `others are heard through the party`() {
        for (line in listOf("Prince Killed!", "Prince Killed", "prince dead", "\$SKYTILS-DUNGEON-SCORE-PRINCE\$")) {
            BonusKills.reset()
            say("Party > [MVP++] Ber: $line")
            assertEquals(mapOf("Ber" to 1.0), shares(PRINCE), line)
        }
    }

    @Test
    fun `only the party, and only that line`() {
        for (line in listOf("Party > Ber: who has prince killed", "Party > Stranger: Prince Killed!", "Guild > Ber: Mimic Killed!", "Ber: Mimic Killed!", "Mimic Killed!")) say(line)
        assertTrue(BonusKills.shares().isEmpty())
    }

    @Test
    fun `the Mimic is the room's, whoever says it`() {
        say("Party > Ber: Mimic Killed!", 100)
        BonusKills.onMimicSeen(listOf("Arc", "Mag"), 101)
        say("Party > Ber: Mimic Killed!", 102)
        assertEquals(mapOf("Arc" to 0.5, "Mag" to 0.5), shares(MIMIC))
    }

    @Test
    fun `two who say it at once share it`() {
        say("Party > Ber: Mimic Killed!", 100)
        say("Party > Mag: Mimic dead!", 110)
        say("Party > Arc: Mimic dead", 300)
        assertEquals(mapOf("Ber" to 0.5, "Mag" to 0.5), shares(MIMIC))
        // Another baby zombie, long after.
        BonusKills.onMimicSeen(listOf("Arc"), 500)
        assertEquals(mapOf("Ber" to 0.5, "Mag" to 0.5), shares(MIMIC))
    }

    @Test
    fun `a charmed one counts, and one that nobody was near does not`() {
        BonusKills.onMimicSeen(emptyList(), 100)
        assertTrue(BonusKills.shares().isEmpty())
        say("CHARM You charmed a Mimic and captured its Shard.")
        assertEquals(mapOf("Arc" to 1.0), shares(MIMIC))
    }

    private fun run(kills: Map<BonusKill, Map<String, Double>>, vararg classes: Pair<String, String>) = ClearScore.Run(
        classes.map { ClearScore.Player(it.first, it.second) },
        listOf(
            ClearScore.Room("A", 1.0, true, mapOf("Arc" to 300)),
            ClearScore.Room("Blood", 0.0, true, mapOf("Mag" to 900), blood = true),
        ),
        46.0, null, emptyMap(), kills = kills,
    )

    @Test
    fun `is paid like two crypts and like one`() {
        val rows = ClearScore.rows(run(mapOf(MIMIC to mapOf("Ber" to 1.0), PRINCE to mapOf("Arc" to 1.0)), "Mag" to "Mage", "Arc" to "Archer", "Ber" to "Berserk")).associateBy { it.name }
        assertEquals(1.25, rows["Arc"]!!.score!!, 1e-9)
        assertEquals(0.5, rows["Ber"]!!.score!!, 1e-9)
        assertEquals(0.5, rows["Ber"]!!.bonus, 1e-9)
    }

    @Test
    fun `the camping Mage takes nothing from the others`() {
        val rows = ClearScore.rows(run(mapOf(MIMIC to mapOf("Ber" to 0.5, "Mag" to 0.5)), "Mag" to "Mage", "Arc" to "Archer", "Ber" to "Berserk")).associateBy { it.name }
        assertEquals(0.5, rows["Ber"]!!.score!!, 1e-9)
        assertEquals(BloodCamp.points(46.0), rows["Mag"]!!.score!!, 1e-9)
    }
}
