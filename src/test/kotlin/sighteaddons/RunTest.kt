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
    fun `a counter is kept from its zero on, and other mods can only add to it`() {
        val room = room("Mines", Pos(-40, -40))
        RoomTracker.onActionBar("0/10 Secrets", Pos(-40, -40))
        RoomTracker.onActionBar("0/10 Secrets", Pos(-40, -40))
        RoomTracker.onActionBar("2/10 Secrets", Pos(-40, -40))
        RoomTracker.onSynced(mapOf("Mines" to 0))
        RoomTracker.onSynced(mapOf("Mines" to 1, "Elsewhere" to 3))
        RoomTracker.onSynced(mapOf("Mines" to 5))
        RoomTracker.onSynced(mapOf("Mines" to 11))
        assertEquals(listOf(0, 2, 5), room.secretsAt.map { it.found })
        assertEquals(5, room.toScore().secrets)
    }

    @Test
    fun `a room that gets its name after it was finished still knows its count`() {
        val room = TrackedRoom(RoomType.ROOM, setOf(Pos(1, 1)), setOf(Pos(-40, -40)))
        RoomTracker.mark(room, green = true)
        assertTrue(room.secretsAt.isEmpty())
        room.identify(listOf(RoomDatabase.infoByName("Mines")!!))
        assertEquals(listOf(10), room.secretsAt.map { it.found })
    }

    @Test
    fun `secrets of a room that was green before anybody came are nobody's`() {
        val room = TrackedRoom(RoomType.ROOM, setOf(Pos(1, 1)), setOf(Pos(-40, -40))).also { it.info = RoomDatabase.infoByName("Mines") }
        RoomTracker.admit(room, done = true, green = true)
        assertEquals(0, room.toScore().secrets)
        assertEquals(10, room.secretsAt.last().found)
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
        assertEquals(listOf(4, 10), room.secretsAt.map { it.found })
    }

    @Test
    fun `only the first five crypts of a run count`() {
        val room = room("Mines", Pos(-40, -40))
        val here = Member("A").apply { cell = Pos(-40, -40) }
        RoomTracker.onCrypts(3, listOf(here))
        RoomTracker.onCrypts(3, listOf(here))
        RoomTracker.onCrypts(9, listOf(here))
        assertEquals(5.0, room.crypts, 1e-9)
        assertEquals(mapOf("A" to 5.0), room.toScore().crypts)
    }

    @Test
    fun `crypts from before joining are nobody's, an unnamed room may have some`() {
        val unnamed = TrackedRoom(RoomType.ROOM, setOf(Pos(1, 1)), setOf(Pos(-72, -40))).also(RoomTracker::add)
        room("Mines", Pos(-40, -40))
        RoomTracker.skipCrypts(2)
        RoomTracker.onCrypts(3, listOf(Member("A").apply { cell = Pos(-40, -40) }, Member("B").apply { cell = Pos(-72, -40) }))
        assertEquals(mapOf("B" to 0.5), unnamed.cryptsBy)
    }

    @Test
    fun `after joining late only the door starts the camp`() {
        DungeonSession.late = true
        BloodCamp.open(100, 0, greeting = true)
        assertFalse(BloodCamp.opened)
        BloodCamp.open(100, 0)
        assertTrue(BloodCamp.opened)
    }

    private fun row(cls: String, score: Double?, camper: Boolean = false, blood: Double? = null, rooms: Int = 2) = ClearScore.Row(
        "Sighte", cls, score, List(rooms) { ClearScore.RoomShare("Room $it", 1.0, 0.75) }, 13.6, false, 1, camper, camper && cls == "Mage", blood,
    )

    @Test
    fun `the summary's lines`() {
        assertEquals("2 rooms · ~14 secrets", RunSummary.detail(row("Archer", 5.0)))
        assertEquals("47.3s camp", RunSummary.detail(row("Mage", 9.9, true, 47.3)))
        assertEquals("camp not finished", RunSummary.detail(row("Mage", null, true)))
        assertEquals("1 room · ~14 secrets · 47.3s camp", RunSummary.detail(row("Healer", 12.0, true, 47.3, rooms = 1)))
    }

    private fun lines(blood: Double?, self: String = "Arc"): List<String> {
        val rooms = listOf(
            ClearScore.Room("Mines", 5.0, true, mapOf("Arc" to 100)),
            ClearScore.Room("Blood", 0.0, true, mapOf("Mag" to 900), blood = true),
        )
        return RunSummary.lines(
            RunRecord(
                0, "M7", true, false, 6 * 1200 + 90, self, listOf(ClearScore.Player("Mag", "Mage", 1), ClearScore.Player("Arc", "Archer")),
                rooms.map { RunRecord.Room(if (it.blood) "BLOOD" else "NORMAL", emptyList(), 100, it) },
                blood, 1, 2, null, emptyMap(), emptyMap(), emptyList(),
            ),
        ).map { it.string }
    }

    @Test
    fun `the Mage has a line of their own`() {
        val text = lines(50.0)
        assertEquals("Clear Score  M7  6:04 · 2 rooms", text[0])
        assertEquals(" 05.0 " + "|".repeat(20) + " Arc 1 room · ~0 secrets", text[1])
        assertEquals(" Blood camp Mag 50.0s  B  7.5 points ☠1", text[2])
        assertEquals(" Blood camp Mag not finished ☠1", lines(null)[2])
    }

    @Test
    fun `the kick is only offered past a minute, and never against oneself`() {
        assertFalse(lines(59.0)[2].contains("/p kick"))
        assertEquals(" Blood camp Mag 61.0s  Kick  0.0 points ☠1  [/p kick]", lines(61.0)[2])
        assertFalse(lines(61.0, self = "Mag")[2].contains("/p kick"))
    }

    @Test
    fun `a room cleared before the map showed it belongs to whoever walked in`() {
        fun spikes() = TrackedRoom(RoomType.ROOM, setOf(Pos(1, 1)), setOf(Pos(-104, -168)))
        RoomTracker.early(Pos(-104, -168), "A", 12)
        val seen = spikes().also { RoomTracker.admit(it, done = true, green = false) }
        assertEquals(mapOf("A" to 12), seen.toScore().clearTicks)
        assertTrue(seen.toScore().cleared)
        val unseen = spikes().also { RoomTracker.admit(it, done = true, green = false) }
        assertFalse(unseen.toScore().cleared)
    }

    @Test
    fun `the debug file has no names in it`() {
        val line = RunLog.line("cleared", 80, arrayOf("room" to "Mines", "ticks" to RunLog.aliased(mapOf("Sighte" to 40)), "n" to null))
        assertEquals("""{"t":80,"e":"cleared","room":"Mines","ticks":"P1=40","n":null}""", line)
        RunLog.finish(null, keep = false)
    }
}
