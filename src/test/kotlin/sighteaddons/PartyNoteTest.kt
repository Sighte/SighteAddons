package sighteaddons

import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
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
    fun `says the whole run in one message`() {
        val run = run()
        assertEquals("M7 clear 2:23 [Map: ${run.mapScore!!.grade.label} 3.0] #1 Arc 2.0 #2 Ber 1.0 [Blood: Mag 46.2s S]", PartyNote.text(run))
        assertTrue(PartyNote.text(run(seconds = null)).startsWith("M7 6:40 [Map: "))
        assertFalse("Blood" in PartyNote.text(run(blood = null)))
    }

    @Test
    fun `tells nobody to kick anybody`() {
        assertTrue(PartyNote.text(run(blood = 61.3)).endsWith("[Blood: Mag 61.3s]"))
    }

    @Test
    fun `the longest names fit`() {
        val text = PartyNote.text(run(names = List(5) { "ABCDEFGHIJKLMNO$it" }, worth = 38.0, seconds = 1439))
        assertTrue(text.length < 250 && text.endsWith("46.2s S]"), text)
    }

    @Test
    fun `is not taken for another mod's words when it comes back`() {
        OtherMods.begin()
        assertFalse(OtherMods.onLine(PartyNote.text(run()), setOf("Mag", "Arc", "Ber"), 30, own = true, self = "Arc"))
        assertTrue(OtherMods.counts().isEmpty())
        assertEquals(null, ScoreTime.parse(PartyNote.text(run())))
    }

    private val sender = Component.literal("Party > ").withStyle(ChatFormatting.BLUE).append(Component.literal("[MVP+] Arc").withStyle(ChatFormatting.AQUA))

    private fun said(text: String): Component = sender.copy().append(Component.literal(": $text").withStyle(ChatFormatting.WHITE))

    @Test
    fun `comes back in colours and lines`() {
        for (run in listOf(run(), run(blood = null), run(blood = 61.3), run(seconds = null), run(names = listOf("Mag", "A", "B", "C", "D")))) {
            val text = PartyNote.text(run)
            val shown = PartyNote.arrived(said(text)) { 0x123456 }
            fun words(line: String) = line.replace("[", "").replace("]", "").replace("Blood:", "Blood").split(Regex("""\s+"""))
            assertEquals(words("Party > MVP+ Arc: $text"), words(shown.string))
            assertEquals(1 + (run.clearers.size + 1) / 2 + (if (run.bloodSeconds == null) 0 else 1), shown.string.lines().size)
            val styles = shown.toFlatList()
            assertEquals(sender.style.color, styles.first().style.color)
            assertEquals(run.players.size - (if (run.bloodSeconds == null) 1 else 0), styles.count { it.style.color?.value == 0x123456 })
        }
    }

    @Test
    fun `leaves everything else in chat alone`() {
        val text = PartyNote.text(run())
        for (other in listOf(said("M7 clear 2:23"), said("gg"), said("$text lol"), Component.literal("Guild > Arc: $text"), Component.literal(text))) assertSame(other, PartyNote.arrived(other) { 0 })
    }

    @Test
    fun `everybody has a turn of their own`() {
        assertEquals(listOf(0, 1, 2), listOf("Arc", "Ber", "Mag").map { PartyNote.turn(run(self = it)) })
    }
}
