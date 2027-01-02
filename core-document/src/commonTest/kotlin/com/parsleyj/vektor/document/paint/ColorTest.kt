package com.parsleyj.vektor.document.paint

import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.internal.inbound.CssNamedColors
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

class ColorTest {
    /** @covers SVG11.12.2.08 */
    @Test
    fun `parse - short hex expands each nibble`() {
        assertResolvedClose(
            expected = Color.Resolved(r = 0xAA / 255f, g = 0xBB / 255f, b = 0xCC / 255f, a = 1f),
            actual = Color.parse(input = "#abc"),
        )
    }

    @Test
    fun `parse - short hex with alpha`() {
        assertResolvedClose(
            expected = Color.Resolved(r = 0xAA / 255f, g = 0xBB / 255f, b = 0xCC / 255f, a = 0xDD / 255f),
            actual = Color.parse(input = "#abcd"),
        )
    }

    /** @covers SVG11.12.2.07 */
    @Test
    fun `parse - long hex`() {
        assertResolvedClose(
            expected = Color.Resolved(r = 0x11 / 255f, g = 0x22 / 255f, b = 0x33 / 255f, a = 1f),
            actual = Color.parse(input = "#112233"),
        )
    }

    @Test
    fun `parse - long hex with alpha`() {
        assertResolvedClose(
            expected = Color.Resolved(r = 0x11 / 255f, g = 0x22 / 255f, b = 0x33 / 255f, a = 0x44 / 255f),
            actual = Color.parse(input = "#11223344"),
        )
    }

    @Test
    fun `parse - hex is case-insensitive`() {
        assertResolvedClose(
            expected = Color.Resolved(r = 0xAB / 255f, g = 0xCD / 255f, b = 0xEF / 255f, a = 1f),
            actual = Color.parse(input = "#ABCDEF"),
        )
        assertResolvedClose(
            expected = Color.Resolved(r = 0xAB / 255f, g = 0xCD / 255f, b = 0xEF / 255f, a = 1f),
            actual = Color.parse(input = "#abcdef"),
        )
    }

    /** @covers SVG11.12.2.09 */
    @Test
    fun `parse - rgb with int channels`() {
        assertResolvedClose(
            expected = Color.Resolved(r = 255f / 255f, g = 0f, b = 128f / 255f, a = 1f),
            actual = Color.parse(input = "rgb(255, 0, 128)"),
        )
    }

    /** @covers SVG11.12.2.10 */
    @Test
    fun `parse - rgb with percent channels`() {
        assertResolvedClose(
            expected = Color.Resolved(r = 0.5f, g = 0f, b = 0.5f, a = 1f),
            actual = Color.parse(input = "rgb(50%, 0%, 50%)"),
        )
    }

    @Test
    fun `parse - rgba with float alpha`() {
        assertResolvedClose(
            expected = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 0.5f),
            actual = Color.parse(input = "rgba(0, 0, 0, 0.5)"),
        )
    }

    @Test
    fun `parse - hsl comma syntax - pure red`() {
        assertResolvedClose(
            expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f),
            actual = Color.parse(input = "hsl(0, 100%, 50%)"),
        )
    }

    @Test
    fun `parse - hsl space syntax - pure red`() {
        assertResolvedClose(
            expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f),
            actual = Color.parse(input = "hsl(0 100% 50%)"),
        )
    }

    @Test
    fun `parse - hsl pure green`() {
        assertResolvedClose(
            expected = Color.Resolved(r = 0f, g = 1f, b = 0f, a = 1f),
            actual = Color.parse(input = "hsl(120, 100%, 50%)"),
        )
    }

    @Test
    fun `parse - hsla with alpha`() {
        assertResolvedClose(
            expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 0.5f),
            actual = Color.parse(input = "hsla(0, 100%, 50%, 0.5)"),
        )
    }

    @Test
    fun `parse - hue units rad and turn`() {
        // `rad` and `turn` hue units convert to 180deg (cyan).
        val cyan = Color.Resolved(r = 0f, g = 1f, b = 1f, a = 1f)
        assertResolvedClose(expected = cyan, actual = Color.parse(input = "hsl(3.1416rad, 100%, 50%)"))
        assertResolvedClose(expected = cyan, actual = Color.parse(input = "hsl(0.5turn, 100%, 50%)"))
    }

    @Test
    fun `parse - hue unit grad`() {
        assertResolvedClose(
            expected = Color.Resolved(r = 0f, g = 1f, b = 1f, a = 1f),
            actual = Color.parse(input = "hsl(200grad, 100%, 50%)"),
        )
    }

    @Test
    fun `parse - the alpha is optional and spaces can separate the channels`() {
        val opaque =
            listOf(
                "rgb(0 128 0)",
                "rgba(0,128,0)",
                "rgba(0 128 0)",
                "rgb( 0  128\n0 )",
                "rgb(0 128 0 / 100%)",
                "rgb(0 50.2% 0)",
                "hsl(120 100% 25.1%)",
                "hsla(120,100%,25.1%)",
                "hsl(120deg 100% 25.1%)",
            )
        val half =
            listOf(
                "rgb(0 128 0 / 50%)",
                "rgb(0 128 0/0.5)",
                "rgb(0,128,0,.5)",
                "rgba(0 128 0 / .5)",
                "rgb(0%,50.2%,0%,.5)",
                "hsl(120 100% 25.1% / .5)",
                "hsl(120,100%,25.1%,.5)",
            )
        for (color in opaque) {
            assertResolvedClose(
                expected = Color.Resolved(r = 0f, g = 128f / 255f, b = 0f, a = 1f),
                actual = Color.parse(input = color),
                label = color,
            )
        }
        for (color in half) {
            assertResolvedClose(
                expected = Color.Resolved(r = 0f, g = 128f / 255f, b = 0f, a = 0.5f),
                actual = Color.parse(input = color),
                label = color,
            )
        }
    }

    @Test
    fun `parse - mixed separators or channels and a missing slash are unreadable`() {
        val unreadable =
            listOf(
                "rgb(0 128 0 0.5)",
                "rgb(0, 128 0)",
                "rgb(0,128,0/.5)",
                "rgb(0 128 0 /)",
                "rgb(/ 0 128 0)",
                "rgb(0 128 0 / .5 / .5)",
                "rgb(0,50%,0)",
                "rgba(0, 50%, 0, 0.5)",
                "rgb(0,128,0,)",
                "rgb(0,,0)",
                "rgb(0 128)",
                "rgb(0,128,0,1,1)",
                "rgb()",
                "hsl(120 100% 25% .5)",
                "hsla(120 100% 25% .5)",
                "hsl(120,100,25)",
            )
        for (color in unreadable) {
            assertNull(actual = Color.parse(input = color), message = color)
        }
    }

    @Test
    fun `parse - hsl percentages outside of 0 to 100 count as the nearest`() {
        assertResolvedClose(
            expected = Color.Resolved(r = 0f, g = 0.5f, b = 0f, a = 1f),
            actual = Color.parse(input = "hsl(120, 200%, 25%)"),
        )
        assertResolvedClose(
            expected = Color.Resolved(r = 0.25f, g = 0.25f, b = 0.25f, a = 1f),
            actual = Color.parse(input = "hsl(120, -50%, 25%)"),
        )
        assertResolvedClose(
            expected = Color.Resolved(r = 1f, g = 1f, b = 1f, a = 1f),
            actual = Color.parse(input = "hsl(120, 100%, 125%)"),
        )
    }

    @Test
    fun `parse - forms that are not CSS numbers leave the color unreadable`() {
        for (value in listOf("NaN", "Infinity", "-Infinity", "1e999", "1e39", "1f", "1d", "0x10", "0x1.8p2")) {
            for (color in listOf(
                "rgb($value,0,0)",
                "rgb(0%,$value%,0%)",
                "rgba(0,0,0,$value)",
                "rgba(0,0,0,$value%)",
            )) {
                assertNull(actual = Color.parse(input = color), message = color)
            }
            for (hue in listOf(value, "${value}deg", "${value}rad", "${value}turn")) {
                assertNull(actual = Color.parse(input = "hsl($hue,100%,50%)"), message = hue)
            }
            assertNull(actual = Color.parse(input = "hsl(0,$value%,50%)"), message = value)
            assertNull(actual = Color.parse(input = "hsl(0,100%,$value%)"), message = value)
        }
        assertNull(actual = Color.parse(input = "hsl(1e38turn,100%,50%)"))
        assertNull(actual = Color.parse(input = "hsl(3e38rad,100%,50%)"))
        assertResolvedClose(
            expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 0.5f),
            actual = Color.parse(input = "rgba(+2.55E2, 0, -0, .5)"),
        )
    }

    @Test
    fun `parse - named red`() {
        assertResolvedClose(
            expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f),
            actual = Color.parse(input = "red"),
        )
    }

    @Test
    fun `parse - named tomato`() {
        // tomato = #FF6347
        assertResolvedClose(
            expected = Color.Resolved(r = 0xFF / 255f, g = 0x63 / 255f, b = 0x47 / 255f, a = 1f),
            actual = Color.parse(input = "tomato"),
        )
    }

    @Test
    fun `parse - named transparent`() {
        assertResolvedClose(
            expected = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 0f),
            actual = Color.parse(input = "transparent"),
        )
    }

    @Test
    fun `parse - named is case-insensitive`() {
        assertResolvedClose(
            expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f),
            actual = Color.parse(input = "Red"),
        )
        assertResolvedClose(
            expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f),
            actual = Color.parse(input = "RED"),
        )
    }

    /** @covers SVG11.12.2.06 */
    @Test
    fun `every named color parses`() {
        for (name in CssNamedColors.all.keys) {
            val parsed = Color.parse(input = name)
            assertTrue(actual = parsed is Color.Resolved, message = "named color $name failed to parse: $parsed")
        }
    }

    @Test
    fun `parse - currentColor returns sentinel`() {
        assertEquals(expected = Color.CurrentColor, actual = Color.parse(input = "currentColor"))
    }

    @Test
    fun `parse - currentColor is case-insensitive`() {
        assertEquals(expected = Color.CurrentColor, actual = Color.parse(input = "CurrentColor"))
        assertEquals(expected = Color.CurrentColor, actual = Color.parse(input = "CURRENTCOLOR"))
    }

    @Test
    fun `parse - tolerates surrounding whitespace`() {
        assertResolvedClose(
            expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f),
            actual = Color.parse(input = "   red   "),
        )
    }

    @Test
    fun `parse - malformed returns null`() {
        assertNull(actual = Color.parse(input = "gibberish"))
        assertNull(actual = Color.parse(input = ""))
        assertNull(actual = Color.parse(input = "#xyz"))
        assertNull(actual = Color.parse(input = "rgb(1,2)"))
    }

    @Test
    fun `parse - inherit keyword is not a color`() {
        // `inherit` is a cascade concern, not a color literal: parse falls back to null.
        assertNull(actual = Color.parse(input = "inherit"))
    }

    private fun assertResolvedClose(
        expected: Color.Resolved,
        actual: Color?,
        label: String = "",
    ) {
        val resolved = actual as? Color.Resolved ?: fail(message = "$label: expected Resolved, got $actual")
        assertCloseTo(expected = expected.r, actual = resolved.r, message = "$label r channel")
        assertCloseTo(expected = expected.g, actual = resolved.g, message = "$label g channel")
        assertCloseTo(expected = expected.b, actual = resolved.b, message = "$label b channel")
        assertCloseTo(expected = expected.a, actual = resolved.a, message = "$label a channel")
    }
}
