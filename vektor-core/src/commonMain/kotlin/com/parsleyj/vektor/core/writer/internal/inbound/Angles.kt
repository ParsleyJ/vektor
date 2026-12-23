package com.parsleyj.vektor.core.writer.internal.inbound

import kotlin.math.PI

private const val HALF_TURN_DEG = 180f
private const val DEGREE_SEARCH_STEPS = 4

/**
 * The model holds the arc rotation in radians; the attribute is degrees. Picks
 * the float nearest `rad * 180 / PI` that the parser's `deg / 180 * PI` maps
 * back to exactly [rad], so the round trip is bit-exact when one exists.
 */
internal fun degrees(rad: Float): Float {
    val guess = rad / PI.toFloat() * HALF_TURN_DEG
    var down = guess
    var up = guess
    repeat(DEGREE_SEARCH_STEPS) {
        if (down / HALF_TURN_DEG * PI.toFloat() == rad) {
            return down
        }
        if (up / HALF_TURN_DEG * PI.toFloat() == rad) {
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
