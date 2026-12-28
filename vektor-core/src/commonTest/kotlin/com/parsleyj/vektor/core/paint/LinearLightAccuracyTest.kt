package com.parsleyj.vektor.core.paint

import com.parsleyj.vektor.core.paint.internal.domain.linearLightStops
import kotlin.math.abs
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LinearLightAccuracyTest {
    @Test
    fun `linear light ramp stays within one channel level near black`() {
        val stops =
            linearLightStops(
                listOf(
                    ResolvedStop(0f, Color.Resolved(0f, 0f, 0f, 1f)),
                    ResolvedStop(1f, Color.Resolved(1f, 1f, 1f, 1f)),
                ),
            )
        val actual = (stops[0].color.r + stops[1].color.r) / 2f
        val expected = encode(stops[1].offset / 2f)
        assertTrue(abs(expected - actual) <= 1f / 255f, "expected $expected but got $actual")
    }

    @Test
    fun `channel pairs stay accurate at every generated midpoint`() {
        val channels = ((0..255 step 15) + listOf(1, 254, 255)).distinct()
        for (start in channels) {
            for (end in channels) {
                val from = start / 255f
                val to = end / 255f
                val stops =
                    linearLightStops(
                        listOf(
                            ResolvedStop(0f, Color.Resolved(from, to, from, 1f)),
                            ResolvedStop(1f, Color.Resolved(to, from, to, 1f)),
                        ),
                    )
                for (index in 0 until stops.lastIndex) {
                    val left = stops[index]
                    val right = stops[index + 1]
                    val fraction = (left.offset + right.offset) / 2f
                    val expected = encode(decode(from) + (decode(to) - decode(from)) * fraction)
                    val actual = (left.color.r + right.color.r) / 2f
                    assertTrue(
                        abs(expected - actual) <= 1f / 255f,
                        "channels $start to $end at $fraction: expected $expected but got $actual",
                    )
                }
            }
        }
    }

    @Test
    fun `single coincident and partial spans preserve endpoints and opacity`() {
        val first = ResolvedStop(0.2f, Color.Resolved(0f, 0f, 0f, 0.2f))
        val second = ResolvedStop(0.8f, Color.Resolved(1f, 1f, 1f, 0.8f))
        assertEquals(listOf(first), linearLightStops(listOf(first)))
        assertEquals(listOf(first, second.copy(offset = first.offset)), linearLightStops(listOf(first, second.copy(offset = first.offset))))
        assertEquals(listOf(first, first.copy(offset = second.offset)), linearLightStops(listOf(first, first.copy(offset = second.offset))))
        val stops = linearLightStops(listOf(first, second))
        assertEquals(65, stops.size)
        assertEquals(first, stops.first())
        assertEquals(second, stops.last())
        assertEquals(0.5f, stops[32].offset, 0.00001f)
        assertEquals(0.5f, stops[32].color.a, 0.00001f)
        for (stop in stops) {
            assertEquals(stop.offset, stop.color.a, 0.00001f)
        }
    }
}

private fun decode(channel: Float): Float =
    if (channel <= 0.04045f) {
        channel / 12.92f
    } else {
        ((channel + 0.055f) / 1.055f).pow(2.4f)
    }

private fun encode(light: Float): Float =
    if (light <= 0.04045f / 12.92f) {
        light * 12.92f
    } else {
        1.055f * light.pow(1f / 2.4f) - 0.055f
    }
