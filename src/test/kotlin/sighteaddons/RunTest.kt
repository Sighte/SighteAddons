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
    fun `the blood room is cleared when The Watcher says so`() {
        val other = room("Mines", Pos(-40, -40))
        val blood = TrackedRoom(RoomType.BLOOD, setOf(Pos(1, 1)), setOf(Pos(-8, -8))).also(RoomTracker::add)
        blood.present("Mage", 100)
        RoomTracker.onBloodDone()
        blood.present("Mage", 40)
        RoomTracker.onBloodDone()
        assertTrue(blood.cleared)
        assertFalse(other.cleared)
        assertEquals(100, blood.before["Mage"])
        assertEquals(40, blood.after["Mage"])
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

    private val spot = Pos(-40, -40)

    private fun puzzle(name: String) = TrackedRoom(RoomType.PUZZLE, setOf(spot), setOf(spot)).also {
        it.info = RoomDatabase.infoByName(name)
        RoomTracker.add(it)
    }

    /** [who] are in the puzzle together for [ticks]. */
    private fun TrackedRoom.stay(ticks: Int, vararg who: String) = repeat(ticks / 4) {
        who.forEach { present(it, 4) }
        solving(who.toList(), DungeonSession.runTicks, 4)
    }

    private fun paid(room: TrackedRoom) = ClearScore.shares(room.toScore(), null)

    @Test
    fun `whoever leaves a finished puzzle is paid in full, not who looks in afterwards`() {
        for (name in listOf("Higher Blaze", "Lower Blaze", "Quiz", "Creeper Beams", "Tic Tac Toe")) {
            RoomTracker.reset()
            val room = puzzle(name)
            room.stay(200, "A")
            room.stay(120, "B")
            RoomTracker.mark(room, green = false)
            room.present("B", 400)
            assertEquals(mapOf("A" to 1.0), paid(room), name)
        }
    }

    @Test
    fun `two who solve it together share it`() {
        val room = puzzle("Creeper Beams")
        room.stay(200, "A", "B")
        room.stay(100, "C")
        RoomTracker.mark(room, green = false)
        assertEquals(mapOf("A" to 0.5, "B" to 0.5), paid(room))
    }

    @Test
    fun `dying in a puzzle is not solving it`() {
        PartyTracker.readRows(listOf(null, "[42] A (Archer X)"), 0)
        val room = puzzle("Higher Blaze")
        room.stay(200, "A")
        PartyTracker.onDeath("A", 0)
        room.stay(200, "B")
        RoomTracker.mark(room, green = false)
        assertEquals(mapOf("A" to 0.5, "B" to 0.5), paid(room))
    }

    @Test
    fun `chat knows the solver better than the clock`() {
        val room = puzzle("Quiz")
        room.stay(40, "A")
        room.stay(400, "B")
        for (line in listOf("A answered Question #1 correctly!", "A answered Question #2 correctly!", "A answered the final question correctly!")) {
            assertFalse(room.cleared)
            val event = ChatEvents.parse("[STATUE] Oruo the Omniscient: $line") as ChatEvents.Event.Solved
            RoomTracker.onSolved(event.puzzle, event.player, event.done)
        }
        assertTrue(room.cleared)
        assertEquals(mapOf("A" to 1.0), paid(room))
    }

    @Test
    fun `the tab list clears a puzzle the map no longer shows`() {
        val room = puzzle("Lower Blaze")
        room.stay(200, "A")
        PartyTracker.readRows(listOf("Higher Or Lower: [✦]", "Quiz: [✔]"), 0)
        assertFalse(room.cleared)
        PartyTracker.readRows(listOf("Higher Or Lower: [✔] (A)"), 0)
        assertTrue(room.cleared)
        assertEquals(mapOf("A" to 1.0), paid(room))
    }

    @Test
    fun `other rooms are still split by time`() {
        val room = room("Mines", spot)
        room.stay(100, "A")
        room.stay(100, "B")
        RoomTracker.mark(room, green = false)
        assertEquals(mapOf("A" to 0.5, "B" to 0.5), paid(room))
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
        "Sighte", cls, score, List(rooms) { ClearScore.RoomShare("Room $it", 1.0, 0.75) }, 13.6, false, true, 1, camper, camper && cls == "Mage", blood,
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
        assertEquals(" Map: Super Hard 5.0", text[1])
        assertEquals(" 05.0 " + "|".repeat(20) + " Arc 1 room · ? secrets", text[2])
        assertEquals(" Blood camp Mag 50.0s  B  7.5 points ☠1", text[3])
        assertEquals(" Blood camp Mag not finished ☠1", lines(null)[3])
    }

    @Test
    fun `the kick is only offered past a minute, and never against oneself`() {
        assertFalse(lines(59.0)[3].contains("/p kick"))
        assertEquals(" Blood camp Mag 61.0s  Kick  0.0 points ☠1  [/p kick]", lines(61.0)[3])
        assertFalse(lines(61.0, self = "Mag")[3].contains("/p kick"))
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
        // Other tests mention players too.
        RunLog.finish(null, keep = false)
        val line = RunLog.line("cleared", 80, arrayOf("room" to "Mines", "ticks" to RunLog.aliased(mapOf("Sighte" to 40)), "n" to null))
        assertEquals("""{"t":80,"e":"cleared","room":"Mines","ticks":"P1=40","n":null}""", line)
        RunLog.finish(null, keep = false)
    }
}
