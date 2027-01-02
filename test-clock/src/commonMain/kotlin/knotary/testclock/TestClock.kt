package knotary.testclock

import kotlin.test.fail
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlin.time.measureTime

// The only place where a test reads the clock (TS-01).

private const val TRIES = 16
private const val SLACK = 2

/** Fast enough in any case, and too short to tell anything from. */
private val FLOOR: Duration = 20.milliseconds

/**
 * Fails unless one of [tries] runs of [block] takes less than [limit]. Make the limit wide, many times what the block
 * needs: a busy machine slows a try down, never speeds it up.
 */
public fun speedTest(
    limit: Duration,
    tries: Int = TRIES,
    block: () -> Unit,
) {
    var best = Duration.INFINITE
    repeat(times = tries) {
        best = minOf(a = best, b = TimeSource.Monotonic.measureTime(block = block))
        if (best < limit) {
            return
        }
    }
    fail(message = "the best of $tries tries took $best, not less than $limit")
}

/**
 * Fails unless [block] grows at most linearly with its size: in one of [tries] tries, a run at size [k]·[n] takes less
 * than twice as long as [k] runs at size [n]. Both take as long when all is well, so a busy machine slows both alike.
 * Under [floor] all passes, being too short to tell. A first run at size [n] goes untimed, so that cold code doesn't
 * make the short runs look slow. [k] is more than 2: at 2, a block that grows with the square takes just twice as long.
 */
public fun speedTest(
    n: Int,
    k: Int,
    floor: Duration = FLOOR,
    tries: Int = TRIES,
    block: (size: Int) -> Unit,
) {
    require(value = k > SLACK) { "k is $k, but only a k over $SLACK tells linear growth from the square" }
    block(n)
    var shorts = Duration.INFINITE
    var long = Duration.INFINITE
    repeat(times = tries) {
        shorts = minOf(a = shorts, b = TimeSource.Monotonic.measureTime { repeat(times = k) { block(n) } })
        long = minOf(a = long, b = TimeSource.Monotonic.measureTime { block(k * n) })
        if (long < maxOf(a = shorts * SLACK, b = floor)) {
            return
        }
    }
    fail(message = "$long at size ${k * n}, and $shorts for $k runs at size $n")
}

/**
 * Runs [step] until it returns true, and fails once [duration] has gone by without that, saying [message]. The clock
 * only ends a hung wait: it is read before each step, so a step always runs once the time is up, and [step] alone
 * decides a pass. [step] must not block, because nothing can end a step that hangs.
 */
public fun giveUpAfter(
    duration: Duration,
    message: () -> String = { "" },
    step: () -> Boolean,
) {
    val end = TimeSource.Monotonic.markNow() + duration
    var late = false
    while (!step()) {
        if (late) {
            fail(
                message =
                    listOf(
                        "gave up after $duration",
                        message(),
                    ).filter { it.isNotEmpty() }.joinToString(separator = ": "),
            )
        }
        late = end.hasPassedNow()
    }
}

/**
 * The times of [tries] runs of [block], for a test on a device to report. They decide nothing, so TS-01 allows this
 * only in device test source sets, which no lane of the gate runs; anywhere else, [speedTest] decides.
 */
public fun measured(
    tries: Int,
    block: () -> Unit,
): List<Duration> = List(size = tries) { measureTime(block = block) }
