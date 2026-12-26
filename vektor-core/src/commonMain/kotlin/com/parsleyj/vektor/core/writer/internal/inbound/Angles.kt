package com.parsleyj.vektor.core.writer.internal.inbound

import kotlin.math.PI

private const val HALF_TURN_DEG = 180f
private const val SEARCH_STEPS = 4

/**
 * The model holds the arc rotation in radians; the attribute is degrees. Picks
 * the float nearest `rad * 180 / PI` that the parser's `deg / 180 * PI` maps
 * back to exactly [rad], so the round trip is bit-exact when one exists.
 */
internal fun degrees(rad: Float): Float = nearestThat(rad / PI.toFloat() * HALF_TURN_DEG) { it / HALF_TURN_DEG * PI.toFloat() == rad }

/** The float nearest [guess], a few steps away at most, that [readsBack]; [guess] itself when there is none. */
internal fun nearestThat(
    guess: Float,
    readsBack: (Float) -> Boolean,
): Float {
    var down = guess
    var up = guess
    repeat(SEARCH_STEPS) {
        if (readsBack(down)) {
            return down
        }
        if (readsBack(up)) {
            return up
        }
        down = step(down, -1)
        up = step(up, 1)
    }
    return guess
}

/** The adjacent float in direction [dir] (`Float.nextUp` is JVM-only). */
private fun step(
    f: Float,
    dir: Int,
): Float =
    Float.fromBits(
        f.toRawBits() +
            if (f >= 0f) {
                dir
            } else {
                -dir
            },
    )
