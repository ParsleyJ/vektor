package com.parsleyj.vektor.samples

import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.paint.Color
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

internal const val TAU: Float = 6.2831855f
internal const val OPAQUE_ALPHA: Float = 1f
private const val PI_FLOAT: Float = 3.1415927f

/** Linear interpolation from [from] to [to] at [progress] (not clamped). */
internal fun lerpFloat(
    from: Float,
    to: Float,
    progress: Float,
): Float = from + (to - from) * progress

/** Component-wise linear interpolation between two resolved colours. */
internal fun lerpColor(
    from: Color.Resolved,
    to: Color.Resolved,
    progress: Float,
): Color.Resolved =
    Color.Resolved(
        r = lerpFloat(from = from.r, to = to.r, progress = progress),
        g = lerpFloat(from = from.g, to = to.g, progress = progress),
        b = lerpFloat(from = from.b, to = to.b, progress = progress),
        a = lerpFloat(from = from.a, to = to.a, progress = progress),
    )

/**
 * Fractional position of [phase] within repeating cycles of [period], in
 * `[0, 1)`. Negative phases wrap as well.
 */
internal fun periodicProgress(
    phase: Float,
    period: Float,
): Float {
    val cycles = phase / period
    return cycles - floor(x = cycles)
}

/** Rises from 0 at `progress = 0` to 1 at `0.5` and falls back to 0 at `1`. */
internal fun triangleWave(progress: Float): Float = 1f - abs(x = 2f * progress - 1f)

/** Smooth ease-in-out on `[0, 1]` (half a cosine period); endpoints map to themselves. */
internal fun easeInOutSine(progress: Float): Float = 0.5f - 0.5f * cos(x = progress * PI_FLOAT)

/** Point on a circle of [radius] around [centre] at [angle] radians, measured from +x. */
internal fun orbitPoint(
    centre: Point,
    radius: Float,
    angle: Float,
): Point = Point(x = centre.x + radius * cos(x = angle), y = centre.y + radius * sin(x = angle))

/** Orbit angle in radians after [phase] seconds on an orbit of [periodSeconds]. */
internal fun orbitAngleRadians(
    phase: Float,
    periodSeconds: Float,
): Float = periodicProgress(phase = phase, period = periodSeconds) * TAU
