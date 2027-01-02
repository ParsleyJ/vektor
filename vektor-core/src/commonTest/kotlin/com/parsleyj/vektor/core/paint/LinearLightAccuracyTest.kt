package com.parsleyj.vektor.core.paint

import com.parsleyj.vektor.core.paint.internal.domain.linearLightStops
import com.parsleyj.vektor.scene.paint.ResolvedStop
import kotlin.math.abs
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.parsleyj.vektor.document.paint.Color

class LinearLightAccuracyTest {
    @Test
    fun `linear light ramp stays within one channel level near black`() {
        val stops =
            linearLightStops(
                stops =
                    listOf(
                        ResolvedStop(offset = 0f, color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)),
                        ResolvedStop(offset = 1f, color = Color.Resolved(r = 1f, g = 1f, b = 1f, a = 1f)),
                    ),
            )
        val actual = (stops[0].color.r + stops[1].color.r) / 2f
        val expected = encode(light = stops[1].offset / 2f)
        assertTrue(actual = abs(x = expected - actual) <= 1f / 255f, message = "expected $expected but got $actual")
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
                        stops =
                            listOf(
                                ResolvedStop(offset = 0f, color = Color.Resolved(r = from, g = to, b = from, a = 1f)),
                                ResolvedStop(offset = 1f, color = Color.Resolved(r = to, g = from, b = to, a = 1f)),
                            ),
                    )
                for (index in 0 until stops.lastIndex) {
                    val left = stops[index]
                    val right = stops[index + 1]
                    val fraction = (left.offset + right.offset) / 2f
                    val expected =
                        encode(
                            light =
                                decode(channel = from) + (decode(channel = to) - decode(channel = from)) * fraction,
                        )
                    val actual = (left.color.r + right.color.r) / 2f
                    assertTrue(
                        actual = abs(x = expected - actual) <= 1f / 255f,
                        message = "channels $start to $end at $fraction: expected $expected but got $actual",
                    )
                }
            }
        }
    }

    @Test
    fun `single coincident and partial spans preserve endpoints and opacity`() {
        val first = ResolvedStop(offset = 0.2f, color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 0.2f))
        val second = ResolvedStop(offset = 0.8f, color = Color.Resolved(r = 1f, g = 1f, b = 1f, a = 0.8f))
        assertEquals(expected = listOf(element = first), actual = linearLightStops(stops = listOf(element = first)))
        assertEquals(
            expected = listOf(first, second.copy(offset = first.offset)),
            actual = linearLightStops(stops = listOf(first, second.copy(offset = first.offset))),
        )
        assertEquals(
            expected = listOf(first, first.copy(offset = second.offset)),
            actual = linearLightStops(stops = listOf(first, first.copy(offset = second.offset))),
        )
        val stops = linearLightStops(stops = listOf(first, second))
        assertEquals(expected = 65, actual = stops.size)
        assertEquals(expected = first, actual = stops.first())
        assertEquals(expected = second, actual = stops.last())
        assertEquals(expected = 0.5f, actual = stops[32].offset, absoluteTolerance = 0.00001f)
        assertEquals(expected = 0.5f, actual = stops[32].color.a, absoluteTolerance = 0.00001f)
        for (stop in stops) {
            assertEquals(expected = stop.offset, actual = stop.color.a, absoluteTolerance = 0.00001f)
        }
    }
}

private fun decode(channel: Float): Float =
    if (channel <= 0.04045f) {
        channel / 12.92f
    } else {
        ((channel + 0.055f) / 1.055f).pow(x = 2.4f)
    }

private fun encode(light: Float): Float =
    if (light <= 0.04045f / 12.92f) {
        light * 12.92f
    } else {
        1.055f * light.pow(x = 1f / 2.4f) - 0.055f
    }
