package sighteaddons

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class RunRecordTest {
    private fun track(vararg points: Triple<Int, Double, Double>) = Track().also { t -> points.forEach { (at, x, z) -> t.add(at, x, z) } }

    private fun run(startedAt: Long = 1_760_000_000_000, kills: Map<BonusKill, Map<String, Double>> = emptyMap()) = RunRecord(
        startedAt = startedAt, floor = "M7", finished = true, late = false, ticks = 5000, self = "Arc",
        players = listOf(ClearScore.Player("Mag", "Mage", 1), ClearScore.Player("Arc", "Archer")),
        rooms = listOf(
            RunRecord.Room("NORMAL", listOf(Pos(-200, -200), Pos(-168, -200)), 300, ClearScore.Room("Melon", 1.5, true, mapOf("Arc" to 200), mapOf("Arc" to 260), 2, 7, mapOf("Arc" to 1.0)), secretsAt = listOf(RunRecord.Count(40, 0), RunRecord.Count(120, 1), RunRecord.Count(200, 2))),
            RunRecord.Room("BLOOD", listOf(Pos(-40, -40)), null, ClearScore.Room("Blood", 0.0, true, mapOf("Mag" to 800), blood = true), preCleared = true),
            RunRecord.Room("PUZZLE", listOf(Pos(-72, -40)), 400, ClearScore.Room("Quiz", 0.0, true, mapOf("Mag" to 400, "Arc" to 80), solvedBy = mapOf("Arc" to 1.0))),
        ),
        bloodSeconds = 50.0, bloodOpenAt = 260, bloodDoneAt = 1260, floorSecrets = 8, knownSecrets = mapOf("Arc" to 8),
        tracks = mapOf("Arc" to track(Triple(0, -185.0, -185.0), Triple(4, -181.0, -185.0))),
        deaths = listOf(PartyTracker.Death(249, "Mag")), kills = kills,
    )

    @Test
    fun `comes back from disk with the same scores`() {
        val run = run()
        val read = RunStore.decode(RunStore.encode(run))
        assertEquals(run.toJson(), read.toJson())
        assertEquals(run.rows.map { it.name to it.score }, read.rows.map { it.name to it.score })
        assertEquals(1.5 + 0.25 + 2.0, read.rows.first().score!!, 1e-9)
        assertEquals(1260, read.clearTicks)
        assertEquals(mapOf("Arc" to 1.0), read.rooms[2].score.solvedBy)
        assertNull(read.rooms[1].clearedAt)
        assertTrue(read.rooms[1].preCleared)
    }

    @Test
    fun `a room's counter is known for every moment of the run`() {
        val room = RunStore.decode(RunStore.encode(run())).rooms[0]
        assertNull(room.secretsBy(39))
        assertEquals(listOf(0, 0, 1, 2), listOf(40, 119, 120, 5000).map { room.secretsBy(it)!!.found })
    }

    @Test
    fun `runs from before the counters were kept can still be read`() {
        val json = run().toJson()
        json.getAsJsonArray("rooms").forEach { it.asJsonObject.remove("secretsAt") }
        assertTrue(RunRecord.fromJson(json).rooms[0].secretsAt.isEmpty())
    }

    @Test
    fun `remembers who killed the Mimic`() {
        val run = run(kills = mapOf(BonusKill.MIMIC to mapOf("Arc" to 1.0)))
        val read = RunStore.decode(RunStore.encode(run))
        assertEquals(run.kills, read.kills)
        assertEquals(run().best + 0.5, read.best, 1e-9)
        assertEquals(run.best, run.withSecrets(run.knownSecrets).best, 1e-9)
    }

    @Test
    fun `the Mage stands apart from the clearers`() {
        val run = run()
        assertEquals(listOf("Arc"), run.clearers.map { it.name })
        assertEquals("Mag", run.camp!!.name)
        assertEquals(7.5, run.camp!!.score!!, 1e-9)
        assertEquals(3.75, run.best, 1e-9)
    }

    @Test
    fun `keeps the newest fifty and touches no other file`(@TempDir dir: Path) {
        val foreign = Files.writeString(dir.resolve("notes.json.gz"), "mine")
        repeat(52) { RunStore.write(dir, run(1_760_000_000_000 + it * 60_000L)) }
        assertEquals(50, RunStore.files(dir).size)
        assertTrue(Files.exists(foreign))
        assertEquals(1_760_000_000_000 + 51 * 60_000L, RunStore.decode(Files.readAllBytes(RunStore.files(dir).first())).startedAt)
    }

    @Test
    fun `a track is small when standing and knows where it has a hole`() {
        val track = Track()
        for (at in 0..400 step 4) track.add(at, 10.0, 10.0)
        track.add(404, 14.0, 10.0)
        track.add(900, 20.0, 10.0)
        track.add(904, 90.0, 10.0)
        assertEquals(listOf(0, 400, 404, 900, 904), List(track.size, track::tick))
        assertEquals(listOf(false, false, true, true), List(4, track::broken))
        assertEquals(12f to 10f, track.at(402f))
        assertEquals(10f to 10f, track.at(200f))
        assertNull(track.at(600f))
        assertEquals(-1, track.indexAt(-1))
        assertEquals(90f to 10f, track.at(910f))
        assertNull(track.at(1200f))
    }
}
