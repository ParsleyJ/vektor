package com.parsleyj.vektor.core.paint.internal.domain

import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ResolvedStop
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow

/**
 * [stops] with stops added between them, so that a renderer that mixes encoded sRGB colours follows the ramp
 * of `color-interpolation="linearRGB"`. No shader API of the platforms lets a gradient choose this ramp.
 *
 * The [SEGMENTS_PER_SPAN] parts are denser near both endpoints, where a channel may be darkest.
 * For channels in 0..1, midpoint errors stay within one 8-bit level. Opacity remains linear in offset.
 */
internal fun linearLightStops(stops: List<ResolvedStop>): List<ResolvedStop> =
    stops.take(1) +
        stops
            .zipWithNext { from, to ->
                if (from.color == to.color || from.offset == to.offset) {
                    listOf(to)
                } else {
                    (1..<SEGMENTS_PER_SPAN).map {
                        val fraction = (1.0 - cos(PI * it / SEGMENTS_PER_SPAN)) / 2.0
                        mixedStop(from, to, fraction.toFloat())
                    } + to
                }
            }.flatten()

private fun mixedStop(
    from: ResolvedStop,
    to: ResolvedStop,
    fraction: Float,
): ResolvedStop =
    ResolvedStop(
        offset = mixed(from.offset, to.offset, fraction),
        color =
            Color.Resolved(
                r = mixedLight(from.color.r, to.color.r, fraction),
                g = mixedLight(from.color.g, to.color.g, fraction),
                b = mixedLight(from.color.b, to.color.b, fraction),
                a = mixed(from.color.a, to.color.a, fraction),
            ),
    )

private fun mixed(
    from: Float,
    to: Float,
    fraction: Float,
): Float = from + (to - from) * fraction

private fun mixedLight(
    from: Float,
    to: Float,
    fraction: Float,
): Float = encoded(mixed(light(from), light(to), fraction))

private fun light(channel: Float): Float =
    if (channel <= DARK_CHANNEL) {
        channel / DARK_SLOPE
    } else {
        ((channel + OFFSET) / (1f + OFFSET)).pow(GAMMA)
    }

private fun encoded(light: Float): Float =
    if (light <= DARK_CHANNEL / DARK_SLOPE) {
        light * DARK_SLOPE
    } else {
        (1f + OFFSET) * light.pow(1f / GAMMA) - OFFSET
    }

private const val SEGMENTS_PER_SPAN: Int = 64

// The transfer curve of sRGB (IEC 61966-2-1): a straight part near black, then a power.
private const val DARK_CHANNEL: Float = 0.04045f
private const val DARK_SLOPE: Float = 12.92f
private const val OFFSET: Float = 0.055f
private const val GAMMA: Float = 2.4f
