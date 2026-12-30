package sighteaddons

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BloodCampTest {
    @AfterEach
    fun reset() = BloodCamp.reset()

    @Test
    fun `45 seconds is the most, 55 has failed, 60 is nothing`() {
        assertEquals(12.0, BloodCamp.points(38.0))
        assertEquals(12.0, BloodCamp.points(45.0))
        assertEquals(7.5, BloodCamp.points(50.0), 1e-9)
        assertEquals(3.0, BloodCamp.points(55.0), 1e-9)
        assertEquals(1.5, BloodCamp.points(57.5), 1e-9)
        assertEquals(0.0, BloodCamp.points(60.0))
        assertEquals(0.0, BloodCamp.points(140.0))
    }

    @Test
    fun `slower is never worth more`() {
        var last = Double.MAX_VALUE
        for (tenth in 300..3000) {
            val points = BloodCamp.points(tenth / 10.0)
            assertTrue(points in 0.0..last)
            last = points
        }
    }

    @Test
    fun `grades`() {
        assertEquals("S+", BloodCamp.grade(44.0))
        assertEquals("S", BloodCamp.grade(46.0))
        assertEquals("A", BloodCamp.grade(47.45))
        assertEquals("B", BloodCamp.grade(50.45))
        assertEquals("D", BloodCamp.grade(55.0))
        assertEquals("F", BloodCamp.grade(55.05))
        assertEquals("F", BloodCamp.grade(60.0))
        assertEquals("Kick", BloodCamp.grade(60.05))
    }

    @Test
    fun `runs from the first opening line to the end`() {
        BloodCamp.done(5, 5)
        assertNull(BloodCamp.seconds)
        BloodCamp.open(100, 10_000)
        BloodCamp.open(200, 15_000)
        BloodCamp.done(100 + 47 * 20, 60_000)
        assertEquals(47.0, BloodCamp.seconds)
        BloodCamp.done(5_000, 500_000)
        assertEquals(47.0, BloodCamp.seconds)
    }

    @Test
    fun `server lag is not the mage's fault, missing ticks fall back to the clock`() {
        assertEquals(45.0, BloodCamp.duration(900, 52_000))
        assertEquals(52.0, BloodCamp.duration(0, 52_000))
    }
}
