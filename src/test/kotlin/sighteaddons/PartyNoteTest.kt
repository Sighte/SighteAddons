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
    fun `says the whole run in one line`() {
        val run = run()
        assertEquals("[SA] M7 clear 2:23 | Map: ${run.mapScore!!.grade.label} 3.0 | Arc 2.0, Ber 1.0 | Blood: Mag 46.2s S", PartyNote.text(run))
        assertTrue(PartyNote.text(run(seconds = null)).startsWith("[SA] M7 6:40 | "))
        assertFalse("Blood" in PartyNote.text(run(blood = null)))
    }

    @Test
    fun `tells nobody to kick anybody`() {
        assertTrue(PartyNote.text(run(blood = 61.3)).endsWith("Blood: Mag 61.3s"))
    }

    @Test
    fun `the longest names fit`() {
        val text = PartyNote.text(run(names = List(5) { "ABCDEFGHIJKLMNO$it" }, worth = 38.0, seconds = 1439))
        assertTrue(text.length < 250 && text.endsWith("46.2s S"), text)
    }

    @Test
    fun `is not taken for another mod's counts when it comes back`() {
        val names = setOf("Mag", "Arc", "Ber")
        OtherMods.begin()
        assertFalse(OtherMods.onLine(PartyNote.text(run()), names, 30, own = true, self = "Arc"))
        assertTrue(OtherMods.counts().isEmpty())
    }

    @Test
    fun `everybody has a turn of their own`() {
        assertEquals(listOf(0, 1, 2), listOf("Arc", "Ber", "Mag").map { PartyNote.turn(run(self = it)) })
    }
}
