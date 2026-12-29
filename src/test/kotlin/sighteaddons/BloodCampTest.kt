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
    fun `44 seconds is the most and 60 is half of it`() {
        assertEquals(12.0, BloodCamp.points(30.0))
        assertEquals(12.0, BloodCamp.points(44.0))
        assertEquals(9.0, BloodCamp.points(52.0), 1e-9)
        assertEquals(6.0, BloodCamp.points(60.0), 1e-9)
        assertEquals(3.0, BloodCamp.points(76.0), 1e-9)
    }

    @Test
    fun `slower is never worth more`() {
        var last = Double.MAX_VALUE
        for (tenth in 300..3000) {
            val points = BloodCamp.points(tenth / 10.0)
            assertTrue(points <= last && points > 0)
            last = points
        }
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
