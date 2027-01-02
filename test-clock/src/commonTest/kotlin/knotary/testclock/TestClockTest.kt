package knotary.testclock

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class TestClockTest {
    @Test
    fun `speedTest passes a block under its limit`() = speedTest(limit = 1.seconds) { work(units = UNITS_PER_MILLI) }

    @Test
    fun `speedTest fails a block that is never under its limit`() {
        assertFailsWith<AssertionError> {
            speedTest(limit = 5.milliseconds, tries = 3) { work(units = 40 * UNITS_PER_MILLI) }
        }
    }

    @Test
    fun `speedTest passes what grows linearly`() =
        speedTest(n = 10, k = 8, floor = Duration.ZERO) { size -> work(units = size * LINEAR_UNITS_PER_SIZE) }

    @Test
    fun `speedTest fails what grows with the square`() {
        assertFailsWith<AssertionError> {
            speedTest(n = 10, k = 8, floor = Duration.ZERO, tries = 3) { size ->
                work(units = size * size * SQUARE_UNITS_PER_SIZE)
            }
        }
    }

    @Test
    fun `speedTest fails quadratic growth whose first run is slow`() {
        var cold = true
        assertFailsWith<AssertionError> {
            speedTest(n = 10, k = 8, floor = Duration.ZERO, tries = 3) { size ->
                if (cold) {
                    cold = false
                    work(units = 100 * UNITS_PER_MILLI)
                }
                work(units = size * size * SQUARE_UNITS_PER_SIZE)
            }
        }
    }

    @Test
    fun `speedTest refuses a k that can't tell`() {
        assertFailsWith<IllegalArgumentException> { speedTest(n = 10, k = 2) { } }
    }

    @Test
    fun `measured gives the time of each try`() {
        val times = measured(tries = 3) { work(units = 10 * UNITS_PER_MILLI) }
        assertEquals(expected = 3, actual = times.size)
        assertTrue(actual = times.all { it >= 1.milliseconds }, message = "$times")
    }

    @Test
    fun `giveUpAfter passes once the step is done`() {
        var calls = 0
        giveUpAfter(duration = 10.seconds) {
            calls += 1
            calls == 3
        }
        assertEquals(expected = 3, actual = calls)
    }

    @Test
    fun `giveUpAfter never fails a step that is done at once even with no time`() =
        giveUpAfter(duration = Duration.ZERO) { true }

    @Test
    fun `giveUpAfter ends a hung wait with a failure that says what it waited for`() {
        val failure =
            assertFailsWith<AssertionError> {
                giveUpAfter(duration = 20.milliseconds, message = { "still no page" }) { false }
            }
        assertEquals(expected = "gave up after 20ms: still no page", actual = failure.message)
    }

    @Test
    fun `giveUpAfter asks once more after a slow step`() {
        var calls = 0
        giveUpAfter(duration = 20.milliseconds) {
            calls += 1
            work(units = 100 * UNITS_PER_MILLI)
            calls == 2
        }
    }
}

// Counted CPU work, calibrated to roughly 1 ms per UNITS_PER_MILLI on a JVM host. Unlike a busy wait until a deadline,
// a scheduling pause costs its own length wherever it falls, so it does not bias the short runs of speedTest.
private const val UNITS_PER_MILLI = 400_000
private const val LINEAR_UNITS_PER_SIZE = UNITS_PER_MILLI * 3 / 5
private const val SQUARE_UNITS_PER_SIZE = LINEAR_UNITS_PER_SIZE / 10
private const val MODULUS = 1_000_003L

private fun work(units: Int) {
    var acc = 0L
    for (i in 1..units) {
        acc = (acc + i.toLong() * i) % MODULUS
    }
    check(value = acc >= 0L) { "work overflowed" }
}
