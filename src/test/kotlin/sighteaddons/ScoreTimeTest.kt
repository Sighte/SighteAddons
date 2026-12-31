package sighteaddons

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sighteaddons.ScoreTime.Source.CHAT
import sighteaddons.ScoreTime.Source.PARTY
import sighteaddons.ScoreTime.Source.TITLE
import java.nio.file.Path

class ScoreTimeTest {
    @BeforeEach
    @AfterEach
    fun reset() = ScoreTime.reset()

    private fun time(line: String) = assertNotNull(ScoreTime.parse(line), line).let { ScoreTime.parse(line)!!.seconds }

    @Test
    fun `reads how every mod says it`() {
        assertEquals(312, time("Odin » 300 score reached in 05m 12s || M7."))
        assertEquals(312, time("Odin » 304 score reached in 05m 12s || F7."))
        assertEquals(312, time("[NA] 300 score reached in 5m 12s || M7."))
        assertEquals(300, time("[Noamm] 300 score reached in 5m || M7."))
        assertEquals(3723, time("[NA] 300 score reached in 1h 2m 3s || M7."))
        assertEquals(312, time("[Devonian] S+ reached at 05m 12s (M7)"))
        assertEquals(312, time("[Map] 300 Score Reached! (05m 12s)"))
        assertEquals(312, time("300 Score: 5m 12s"))
        assertEquals(312, time("300 score 5:12"))
        for (line in listOf("300 Score!", "300 Score Reached!", "[Skyblocker] 300 Score Reached!", "300 score!", "Skyblocker > 300 Score Reached!")) assertNull(time(line), line)
    }

    @Test
    fun `is not fooled by anything else about the score`() {
        for (line in listOf(
            "[NA] 270 score reached in 3m 1s || M7.", "270 Score Reached!", "[Devonian] S reached at 03m 01s (M7)", "[Devonian] MinSecrets reached at 03m 01s (M7)",
            "300 score?", "until 300 score", "12 secrets until 300 score", "Score: 300", "Team Score: 300 (S+)", "no 300 score", "1300 score", "",
        )) assertNull(ScoreTime.parse(line), line)
    }

    @Test
    fun `the first mod gives the moment, and the time comes from whoever has one`() {
        ScoreTime.hear("300 Score!", TITLE, 6000)
        ScoreTime.hear("Odin » 300 score reached in 04m 59s || M7.", CHAT, 6001)
        ScoreTime.hear("[NA] 300 score reached in 5m 20s || M7.", CHAT, 6400)
        assertEquals(6000 to 299, ScoreTime.reached!!.let { it.at to it.seconds })
    }

    @Test
    fun `a teammate's word counts until a mod here speaks`() {
        ScoreTime.hear("300 Score Reached!", PARTY, 100)
        ScoreTime.hear("Guild > Someone: 300 Score Reached!", PARTY, 100)
        assertNull(ScoreTime.reached)
        ScoreTime.hear("Party > [MVP+] Someone: [Skyblocker] 300 Score Reached!", PARTY, 5000)
        assertEquals(5000, ScoreTime.reached!!.at)
        ScoreTime.hear("[NA] 300 score reached in 5m 20s || M7.", CHAT, 6400)
        assertEquals(6400 to 320, ScoreTime.reached!!.let { it.at to it.seconds })
        ScoreTime.hear("Party > Someone: 300 score", PARTY, 6500)
        assertEquals(6400, ScoreTime.reached!!.at)
    }

    @Test
    fun `nothing counts once the run is over`() {
        ScoreTime.close()
        ScoreTime.hear("300 Score!", TITLE, 6000)
        assertNull(ScoreTime.reached)
    }

    private fun run(at: Int, seconds: Int?, floor: String = "F7", players: Int = 1, late: Boolean = false, finished: Boolean = false, startedAt: Long = 1_760_000_000_000, reached: Boolean = true) = RunRecord(
        startedAt = startedAt, floor = floor, finished = finished, late = late, ticks = 9000, self = "Me",
        players = listOf("Me", "Other").take(players).map { ClearScore.Player(it, "Mage") },
        rooms = listOf(RunRecord.Room("NORMAL", listOf(Pos(-200, -200)), 300, ClearScore.Room("Melon", 1.5, true, mapOf("Me" to 200)))),
        bloodSeconds = null, bloodOpenAt = null, bloodDoneAt = null, floorSecrets = 40, knownSecrets = emptyMap(), tracks = emptyMap(), deaths = emptyList(),
        reached = if (reached) ScoreTime.Reached(at, seconds) else null,
    )

    @Test
    fun `solo is alone from the start up to 300`() {
        assertTrue(run(6000, 299).solo)
        assertFalse(run(6000, 299, players = 2).solo)
        assertFalse(run(6000, 299, late = true).solo)
        assertFalse(run(6000, 299, finished = true, reached = false).solo)
    }

    @Test
    fun `the clear takes as long as the other mod says`() {
        assertEquals(5980, run(6000, 299).clearTime)
        assertEquals(6000, run(6000, null).clearTime)
        assertNull(run(6000, null, late = true).clearTime)
        assertEquals("clear 4:59", RunSummary.time(run(6000, 299)))
        assertEquals("7:30", RunSummary.time(run(0, null, reached = false)))
    }

    @Test
    fun `comes back from disk, and older runs without it as well`() {
        val read = RunStore.decode(RunStore.encode(run(6000, 299)))
        assertEquals(6000 to 299, read.reached!!.let { it.at to it.seconds })
        assertNull(RunStore.decode(RunStore.encode(run(6000, null))).reached!!.seconds)
        assertNull(RunStore.decode(RunStore.encode(run(0, null, reached = false))).reached)
        assertEquals(read.reached!!.at, read.withSecrets(mapOf("Me" to 40)).reached!!.at)
    }

    @Test
    fun `a Mage alone is a clearer, and all secrets are theirs`() {
        val row = run(6000, 299).clearers.single()
        assertEquals(1.5 + 40 * ClearScore.SECRET, row.score!!, 1e-9)
        assertTrue(row.secretsExact)
    }

    @Test
    fun `says how a solo clear compares`() {
        assertEquals("Solo clear F7 in 4:59, your first on this floor", RunSummary.solo(run(6000, 299), null))
        assertEquals("Solo clear F7 in 4:59, new best, 0:18 faster", RunSummary.solo(run(6000, 299), run(6400, 317)))
        assertEquals("Solo clear F7 in 4:59, as fast as your best", RunSummary.solo(run(6000, 299), run(5990, 299)))
        assertEquals("Solo clear F7 in 4:59, your best is 4:00", RunSummary.solo(run(6000, 299), run(4800, 240)))
    }

    @Test
    fun `the oldest make room, but no floor loses its fastest`(@TempDir dir: Path) {
        val solos = listOf(run(0, 300), run(0, 250), run(0, 400, "M7"), run(0, 200), run(0, 350))
        assertEquals(emptySet<RunRecord>(), RunStore.tooMany(solos, 6))
        assertEquals(setOf(solos[4]), RunStore.tooMany(solos, 5))
        assertEquals(setOf(solos[1], solos[4]), RunStore.tooMany(solos, 4))
        assertEquals(setOf(solos[0], solos[1], solos[4]), RunStore.tooMany(solos, 1))
        repeat(60) { RunStore.write(dir, run(0, 300, startedAt = 1_760_000_000_000 + it * 60_000L), Int.MAX_VALUE) }
        assertEquals(60, RunStore.files(dir).size)
    }
}
