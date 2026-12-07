package com.parsleyj.vektor.build

import com.parsleyj.vektor.core.paint.Color
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.fail

private const val CHANNEL_TOLERANCE = 1e-4f
private const val ANGLE_TOLERANCE = 1e-4f

private val RED = Color.Resolved(1f, 0f, 0f, 1f)

private fun assertResolvedEquals(
    expected: Color.Resolved,
    actual: Color,
) {
    when (actual) {
        is Color.Resolved -> {
            assertEquals(expected.r, actual.r, CHANNEL_TOLERANCE)
            assertEquals(expected.g, actual.g, CHANNEL_TOLERANCE)
            assertEquals(expected.b, actual.b, CHANNEL_TOLERANCE)
            assertEquals(expected.a, actual.a, CHANNEL_TOLERANCE)
        }

        is Color.CurrentColor -> {
            fail("expected a resolved color but got CurrentColor")
        }
    }
}

class ColorAndAngleHelpersTest {
    @Test
    fun `rgb maps 0 to 255 channels onto the unit interval`() {
        assertResolvedEquals(RED, rgb(255, 0, 0))

        val mixed = rgb(0, 128, 255)
        assertEquals(0f, mixed.r, CHANNEL_TOLERANCE)
        assertEquals(128f / 255f, mixed.g, CHANNEL_TOLERANCE)
        assertEquals(1f, mixed.b, CHANNEL_TOLERANCE)
        assertEquals(1f, mixed.a, CHANNEL_TOLERANCE)
    }

    @Test
    fun `rgba carries the given alpha through`() {
        assertResolvedEquals(Color.Resolved(1f, 0f, 0f, 0.5f), rgba(255, 0, 0, 0.5f))
    }

    @Test
    fun `hex parses a full six digit color`() {
        assertResolvedEquals(RED, hex("#ff0000"))
    }

    @Test
    fun `hex tolerates a missing leading hash`() {
        assertResolvedEquals(RED, hex("ff0000"))
    }

    @Test
    fun `hex parses the three digit shorthand`() {
        assertResolvedEquals(RED, hex("#f00"))
    }

    @Test
    fun `color parses a CSS named color`() {
        assertResolvedEquals(RED, color("red"))
    }

    @Test
    fun `color parses an rgb function`() {
        assertResolvedEquals(RED, color("rgb(255, 0, 0)"))
    }

    @Test
    fun `color preserves the currentColor sentinel`() {
        assertEquals(Color.CurrentColor, color("currentColor"))
    }

    @Test
    fun `color throws on unparseable input`() {
        assertFailsWith<IllegalArgumentException> { color("definitely-not-a-color") }
    }

    @Test
    fun `hex throws on unparseable input`() {
        assertFailsWith<IllegalArgumentException> { hex("zzz") }
    }

    @Test
    fun `deg converts degrees to radians`() {
        assertEquals(PI.toFloat(), deg(180f), ANGLE_TOLERANCE)
        assertEquals(PI.toFloat() / 2f, deg(90f), ANGLE_TOLERANCE)
    }

    @Test
    fun `rad passes radians through unchanged`() {
        assertEquals(1.23f, rad(1.23f), ANGLE_TOLERANCE)
    }
}
