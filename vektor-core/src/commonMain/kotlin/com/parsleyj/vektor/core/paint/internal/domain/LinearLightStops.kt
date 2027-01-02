package com.parsleyj.vektor.core.paint.internal.domain

import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.paint.ResolvedStop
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
    stops.take(n = 1) +
        stops
            .zipWithNext { from, to ->
                if (from.color == to.color || from.offset == to.offset) {
                    listOf(element = to)
                } else {
                    (1..<SEGMENTS_PER_SPAN).map {
                        val fraction = (1.0 - cos(x = PI * it / SEGMENTS_PER_SPAN)) / 2.0
                        mixedStop(from = from, to = to, fraction = fraction.toFloat())
                    } + to
                }
            }.flatten()

private fun mixedStop(
    from: ResolvedStop,
    to: ResolvedStop,
    fraction: Float,
): ResolvedStop =
    ResolvedStop(
        offset = mixed(from = from.offset, to = to.offset, fraction = fraction),
        color =
            Color.Resolved(
                r = mixedLight(from = from.color.r, to = to.color.r, fraction = fraction),
                g = mixedLight(from = from.color.g, to = to.color.g, fraction = fraction),
                b = mixedLight(from = from.color.b, to = to.color.b, fraction = fraction),
                a = mixed(from = from.color.a, to = to.color.a, fraction = fraction),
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
): Float = encoded(light = mixed(from = light(channel = from), to = light(channel = to), fraction = fraction))

private fun light(channel: Float): Float =
    if (channel <= DARK_CHANNEL) {
        channel / DARK_SLOPE
    } else {
        ((channel + OFFSET) / (1f + OFFSET)).pow(x = GAMMA)
    }

private fun encoded(light: Float): Float =
    if (light <= DARK_CHANNEL / DARK_SLOPE) {
        light * DARK_SLOPE
    } else {
        (1f + OFFSET) * light.pow(x = 1f / GAMMA) - OFFSET
    }

private const val SEGMENTS_PER_SPAN: Int = 64

// The transfer curve of sRGB (IEC 61966-2-1): a straight part near black, then a power.
private const val DARK_CHANNEL: Float = 0.04045f
private const val DARK_SLOPE: Float = 12.92f
private const val OFFSET: Float = 0.055f
private const val GAMMA: Float = 2.4f
