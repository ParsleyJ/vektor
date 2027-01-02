package com.parsleyj.vektor.build

import com.parsleyj.vektor.document.paint.Color
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.fail

private const val CHANNEL_TOLERANCE = 1e-4f
private const val ANGLE_TOLERANCE = 1e-4f

private val RED = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)

private fun assertResolvedEquals(
    expected: Color.Resolved,
    actual: Color,
) {
    when (actual) {
        is Color.Resolved -> {
            assertEquals(expected = expected.r, actual = actual.r, absoluteTolerance = CHANNEL_TOLERANCE)
            assertEquals(expected = expected.g, actual = actual.g, absoluteTolerance = CHANNEL_TOLERANCE)
            assertEquals(expected = expected.b, actual = actual.b, absoluteTolerance = CHANNEL_TOLERANCE)
            assertEquals(expected = expected.a, actual = actual.a, absoluteTolerance = CHANNEL_TOLERANCE)
        }

        is Color.CurrentColor -> {
            fail(message = "expected a resolved color but got CurrentColor")
        }
    }
}

class ColorAndAngleHelpersTest {
    @Test
    fun `rgb maps 0 to 255 channels onto the unit interval`() {
        assertResolvedEquals(expected = RED, actual = rgb(r = 255, g = 0, b = 0))

        val mixed = rgb(r = 0, g = 128, b = 255)
        assertEquals(expected = 0f, actual = mixed.r, absoluteTolerance = CHANNEL_TOLERANCE)
        assertEquals(expected = 128f / 255f, actual = mixed.g, absoluteTolerance = CHANNEL_TOLERANCE)
        assertEquals(expected = 1f, actual = mixed.b, absoluteTolerance = CHANNEL_TOLERANCE)
        assertEquals(expected = 1f, actual = mixed.a, absoluteTolerance = CHANNEL_TOLERANCE)
    }

    @Test
    fun `rgba carries the given alpha through`() {
        assertResolvedEquals(
            expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 0.5f),
            actual = rgba(r = 255, g = 0, b = 0, a = 0.5f),
        )
    }

    @Test
    fun `hex parses a full six digit color`() {
        assertResolvedEquals(expected = RED, actual = hex(value = "#ff0000"))
    }

    @Test
    fun `hex tolerates a missing leading hash`() {
        assertResolvedEquals(expected = RED, actual = hex(value = "ff0000"))
    }

    @Test
    fun `hex parses the three digit shorthand`() {
        assertResolvedEquals(expected = RED, actual = hex(value = "#f00"))
    }

    @Test
    fun `color parses a CSS named color`() {
        assertResolvedEquals(expected = RED, actual = color(css = "red"))
    }

    @Test
    fun `color parses an rgb function`() {
        assertResolvedEquals(expected = RED, actual = color(css = "rgb(255, 0, 0)"))
    }

    @Test
    fun `color preserves the currentColor sentinel`() {
        assertEquals(expected = Color.CurrentColor, actual = color(css = "currentColor"))
    }

    @Test
    fun `color throws on unparseable input`() {
        assertFailsWith<IllegalArgumentException> { color(css = "definitely-not-a-color") }
    }

    @Test
    fun `hex throws on unparseable input`() {
        assertFailsWith<IllegalArgumentException> { hex(value = "zzz") }
    }

    @Test
    fun `deg converts degrees to radians`() {
        assertEquals(expected = PI.toFloat(), actual = deg(degrees = 180f), absoluteTolerance = ANGLE_TOLERANCE)
        assertEquals(expected = PI.toFloat() / 2f, actual = deg(degrees = 90f), absoluteTolerance = ANGLE_TOLERANCE)
    }

    @Test
    fun `rad passes radians through unchanged`() {
        assertEquals(expected = 1.23f, actual = rad(radians = 1.23f), absoluteTolerance = ANGLE_TOLERANCE)
    }
}
