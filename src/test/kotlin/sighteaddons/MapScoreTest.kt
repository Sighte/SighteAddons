package sighteaddons

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class MapScoreTest {
    /** 36 cells: [rooms] of one cell each, and the rest in a room worth nothing. */
    private fun run(worth: Double, finished: Boolean = true, rooms: Int = 30, unopened: Int = 0, cleared: Boolean = true) = RunRecord(
        0, "M7", finished, false, 5000, null, emptyList(),
        List(rooms) { RunRecord.Room("NORMAL", listOf(Pos(it, 0)), null, ClearScore.Room("Room $it", worth / rooms, cleared, emptyMap())) } +
            RunRecord.Room("FAIRY", List(36 - rooms - unopened) { Pos(it, 1) }, null, ClearScore.Room("Fairy", 0.0, true, emptyMap())),
        null, null, null, null, emptyMap(), emptyMap(), emptyList(), unopened = List(unopened) { Pos(it, 2) },
    )

    private fun grade(worth: Double) = MapScore.of(run(worth))!!.grade

    @Test
    fun `is the worth of all rooms, cleared or not`() {
        assertEquals("17.7", MapScore.of(run(17.7))!!.figures)
        assertEquals("17.7", MapScore.of(run(17.7, cleared = false))!!.figures)
    }

    @Test
    fun `the grade compares it with a usual map of 36 cells, about 16`() {
        val worths = listOf(13.9, 14.1, 15.2, 15.4, 16.8, 17.0, 17.4, 17.6)
        val grades = with(MapScore.Grade.entries) { listOf(this[0], this[1], this[1], this[2], this[2], this[3], this[3], this[4]) }
        assertEquals(grades, worths.map(::grade))
    }

    @Test
    fun `a room nobody opened counts as a usual one`() {
        val map = MapScore.of(run(16.0, rooms = 28, unopened = 3))!!
        assertEquals(16.0 + 3 * 0.327, map.points, 1e-9)
        assertEquals(MapScore.Grade.HARD, map.grade)
    }

    @Test
    fun `there is none for a run left early or without rooms`() {
        assertNull(MapScore.of(run(16.0, finished = false)))
        assertNull(MapScore.of(run(0.0)))
    }
}
