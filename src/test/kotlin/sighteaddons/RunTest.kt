package sighteaddons

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** The pieces between the observation and the score, and what comes out at the end. */
class RunTest {
    @BeforeEach
    @AfterEach
    fun reset() {
        DungeonSession.reset()
        PartyTracker.reset()
        RoomTracker.reset()
        BloodCamp.reset()
    }

    @Test
    fun `the floor comes from the sidebar`() {
        assertFalse(DungeonSession.findFloor(sequenceOf("Purse: 1", " ⏣ Hub")))
        assertTrue(DungeonSession.findFloor(sequenceOf("Purse: 1", " ⏣ The Catacombs (M7)")))
        assertEquals("M7", DungeonSession.floor)
    }

    @Test
    fun `the boss area depends on the floor`() {
        assertTrue(DungeonSession.atBoss("M7", 50.0, 50.0))
        assertFalse(DungeonSession.atBoss("F7", -100.0, 50.0))
        assertFalse(DungeonSession.atBoss(null, 50.0, 50.0))
    }

    @Test
    fun `the action bar's counter`() {
        assertEquals(1 to 5, RoomTracker.parseSecrets("§c1500/1500❤     §b1/5 Secrets     §b3000/3000✎ Mana"))
        assertNull(RoomTracker.parseSecrets("§c1500/1500❤     §b3000/3000✎ Mana"))
    }

    private fun room(name: String, cell: Pos) = TrackedRoom(RoomType.ROOM, setOf(cell), setOf(cell)).also {
        it.info = RoomDatabase.infoByName(name)
        RoomTracker.add(it)
    }

    @Test
    fun `time after the clear is kept apart`() {
        val room = room("Mines", Pos(-40, -40))
        room.present("A", 100)
        RoomTracker.mark(room, green = false)
        room.present("B", 60)
        RoomTracker.onActionBar("4/10 Secrets", Pos(-40, -40))
        RoomTracker.onActionBar("5/7 Secrets", Pos(-40, -40)) // still the last room's counter
        val scored = room.toScore()
        assertEquals(mapOf("A" to 100), scored.clearTicks)
        assertEquals(mapOf("A" to 100, "B" to 60), scored.allTicks)
        assertEquals(4, scored.secrets)
        RoomTracker.mark(room, green = true)
        assertEquals(10, room.toScore().secrets)
    }

    @Test
    fun `only the first five crypts of a run count`() {
        val room = room("Mines", Pos(-40, -40))
        val here = Member("A").apply { cell = Pos(-40, -40) }
        RoomTracker.onCrypts(3, listOf(here))
        RoomTracker.onCrypts(3, listOf(here))
        RoomTracker.onCrypts(9, listOf(here))
        assertEquals(5.0, room.crypts, 1e-9)
    }

    @Test
    fun `a lookup is after minus before`() {
        assertEquals(1234, SecretApi.parse("""{"secrets":1234}"""))
        assertNull(SecretApi.parse("<html>"))
        assertNull(SecretApi.parse("""{"secrets":null}"""))
        assertEquals(mapOf("A" to 14), SecretApi.delta(mapOf("A" to 100, "B" to 9), mapOf("A" to 114, "B" to 3, "C" to 7)))
    }

    private fun row(cls: String, score: Double?, camper: Boolean = false, blood: Double? = null, rooms: Int = 2) = ClearScore.Row(
        "Sighte", cls, score, List(rooms) { ClearScore.RoomShare("Room $it", 1.0, 0.75) }, 13.6, false, 1, camper, blood,
    )

    @Test
    fun `the summary's lines`() {
        assertEquals("2 rooms · ~14 secrets", RunSummary.detail(row("Archer", 5.0)))
        assertEquals("blood 47.3s", RunSummary.detail(row("Mage", 10.8, true, 47.3)))
        assertEquals("blood not finished", RunSummary.detail(row("Mage", null, true)))
        assertEquals("blood 47.3s · 1 room · ~14 secrets", RunSummary.detail(row("Healer", 12.0, true, 47.3, rooms = 1)))

        val text = RunSummary.lines(RunResult("M7", 6 * 1200 + 90, 21, 40, listOf(row("Archer", 5.0), row("Mage", null, true)))).map { it.string }
        assertEquals("Clear Score  M7  6:04 · 21 rooms · 40 secrets", text[0])
        assertEquals(" 05.0 " + "|".repeat(20) + " Sighte 2 rooms · ~14 secrets ☠1", text[1])
        assertEquals(3, text.size)
    }

    @Test
    fun `the debug file has no names in it`() {
        val line = RunLog.line("cleared", 80, arrayOf("room" to "Mines", "ticks" to RunLog.aliased(mapOf("Sighte" to 40)), "n" to null))
        assertEquals("""{"t":80,"e":"cleared","room":"Mines","ticks":"P1=40","n":null}""", line)
        RunLog.finish(null, keep = false)
    }
}
