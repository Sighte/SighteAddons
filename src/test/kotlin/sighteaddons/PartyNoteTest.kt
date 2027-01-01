package sighteaddons

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PartyNoteTest {
    private fun run(blood: Double? = 46.2, names: List<String> = listOf("Mag", "Arc", "Ber"), worth: Double = 2.0, self: String = "Arc", seconds: Int? = 143) = RunRecord(
        startedAt = 0, floor = "M7", finished = true, late = false, ticks = 8000, self = self,
        players = names.mapIndexed { i, name -> ClearScore.Player(name, if (i == 0) "Mage" else "Archer") },
        rooms = names.drop(1).mapIndexed { i, name -> RunRecord.Room("NORMAL", listOf(Pos(i * 32, 0)), 300, ClearScore.Room("Room $i", worth / (i + 1), true, mapOf(name to 200))) } +
            RunRecord.Room("BLOOD", listOf(Pos(0, 32)), null, ClearScore.Room("Blood", 0.0, true, mapOf(names[0] to 900), blood = true)),
        bloodSeconds = blood, bloodOpenAt = 100, bloodDoneAt = 1000, floorSecrets = null, knownSecrets = emptyMap(), tracks = emptyMap(), deaths = emptyList(),
        reached = seconds?.let { ScoreTime.Reached(it * 20, it) },
    )

    @Test
    fun `says the whole run in short lines`() {
        val run = run()
        assertEquals(listOf("M7 clear 2:23 - Map: ${run.mapScore!!.grade.label} 3.0", "#1 Arc 2.0  #2 Ber 1.0", "Blood: Mag 46.2s (S)"), PartyNote.lines(run))
        assertTrue(PartyNote.lines(run(seconds = null)).first().startsWith("M7 6:40 - Map: "))
        assertFalse(PartyNote.lines(run(blood = null)).any { "Blood" in it })
        assertEquals(4, PartyNote.lines(run(names = listOf("Mag", "A", "B", "C", "D"))).size)
    }

    @Test
    fun `tells nobody to kick anybody`() {
        assertEquals("Blood: Mag 61.3s", PartyNote.lines(run(blood = 61.3)).last())
    }

    @Test
    fun `no line is long, with the longest names either`() {
        for (line in PartyNote.lines(run(names = List(5) { "ABCDEFGHIJKLMNO$it" }, worth = 38.0, seconds = 1439))) assertTrue(line.length <= 50, line)
    }

    @Test
    fun `is not taken for another mod's words when it comes back`() {
        val names = setOf("Mag", "Arc", "Ber")
        OtherMods.begin()
        for (line in PartyNote.lines(run())) {
            assertFalse(OtherMods.onLine(line, names, 30, own = true, self = "Arc"))
            assertEquals(null, ScoreTime.parse(line))
        }
        assertTrue(OtherMods.counts().isEmpty())
    }

    @Test
    fun `everybody has a turn of their own`() {
        assertEquals(listOf(0, 1, 2), listOf("Arc", "Ber", "Mag").map { PartyNote.turn(run(self = it)) })
    }
}
