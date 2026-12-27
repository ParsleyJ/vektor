package com.parsleyj.vektor.core.paint

import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.internal.inbound.CssNamedColors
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
            Color.Resolved(0xAA / 255f, 0xBB / 255f, 0xCC / 255f, 1f),
            Color.parse("#abc"),
        )
    }

    @Test
    fun `parse - short hex with alpha`() {
        assertResolvedClose(
            Color.Resolved(0xAA / 255f, 0xBB / 255f, 0xCC / 255f, 0xDD / 255f),
            Color.parse("#abcd"),
        )
    }

    /** @covers SVG11.12.2.07 */
    @Test
    fun `parse - long hex`() {
        assertResolvedClose(
            Color.Resolved(0x11 / 255f, 0x22 / 255f, 0x33 / 255f, 1f),
            Color.parse("#112233"),
        )
    }

    @Test
    fun `parse - long hex with alpha`() {
        assertResolvedClose(
            Color.Resolved(0x11 / 255f, 0x22 / 255f, 0x33 / 255f, 0x44 / 255f),
            Color.parse("#11223344"),
        )
    }

    @Test
    fun `parse - hex is case-insensitive`() {
        assertResolvedClose(
            Color.Resolved(0xAB / 255f, 0xCD / 255f, 0xEF / 255f, 1f),
            Color.parse("#ABCDEF"),
        )
        assertResolvedClose(
            Color.Resolved(0xAB / 255f, 0xCD / 255f, 0xEF / 255f, 1f),
            Color.parse("#abcdef"),
        )
    }

    /** @covers SVG11.12.2.09 */
    @Test
    fun `parse - rgb with int channels`() {
        assertResolvedClose(
            Color.Resolved(255f / 255f, 0f, 128f / 255f, 1f),
            Color.parse("rgb(255, 0, 128)"),
        )
    }

    /** @covers SVG11.12.2.10 */
    @Test
    fun `parse - rgb with percent channels`() {
        assertResolvedClose(
            Color.Resolved(0.5f, 0f, 0.5f, 1f),
            Color.parse("rgb(50%, 0%, 50%)"),
        )
    }

    @Test
    fun `parse - rgba with float alpha`() {
        assertResolvedClose(
            Color.Resolved(0f, 0f, 0f, 0.5f),
            Color.parse("rgba(0, 0, 0, 0.5)"),
        )
    }

    @Test
    fun `parse - hsl comma syntax - pure red`() {
        assertResolvedClose(
            Color.Resolved(1f, 0f, 0f, 1f),
            Color.parse("hsl(0, 100%, 50%)"),
        )
    }

    @Test
    fun `parse - hsl space syntax - pure red`() {
        assertResolvedClose(
            Color.Resolved(1f, 0f, 0f, 1f),
            Color.parse("hsl(0 100% 50%)"),
        )
    }

    @Test
    fun `parse - hsl pure green`() {
        assertResolvedClose(
            Color.Resolved(0f, 1f, 0f, 1f),
            Color.parse("hsl(120, 100%, 50%)"),
        )
    }

    @Test
    fun `parse - hsla with alpha`() {
        assertResolvedClose(
            Color.Resolved(1f, 0f, 0f, 0.5f),
            Color.parse("hsla(0, 100%, 50%, 0.5)"),
        )
    }

    @Test
    fun `parse - hue units rad and turn`() {
        // `rad` and `turn` hue units convert to 180deg (cyan).
        val cyan = Color.Resolved(0f, 1f, 1f, 1f)
        assertResolvedClose(cyan, Color.parse("hsl(3.1416rad, 100%, 50%)"))
        assertResolvedClose(cyan, Color.parse("hsl(0.5turn, 100%, 50%)"))
    }

    @Test
    fun `parse - hue unit grad`() {
        assertResolvedClose(Color.Resolved(0f, 1f, 1f, 1f), Color.parse("hsl(200grad, 100%, 50%)"))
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
            assertResolvedClose(Color.Resolved(0f, 128f / 255f, 0f, 1f), Color.parse(color), color)
        }
        for (color in half) {
            assertResolvedClose(Color.Resolved(0f, 128f / 255f, 0f, 0.5f), Color.parse(color), color)
        }
    }

    @Test
    fun `parse - mixed separators, a missing slash and mixed channels between commas are unreadable`() {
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
            assertNull(Color.parse(color), color)
        }
    }

    @Test
    fun `parse - hsl percentages outside of 0 to 100 count as the nearest`() {
        assertResolvedClose(Color.Resolved(0f, 0.5f, 0f, 1f), Color.parse("hsl(120, 200%, 25%)"))
        assertResolvedClose(Color.Resolved(0.25f, 0.25f, 0.25f, 1f), Color.parse("hsl(120, -50%, 25%)"))
        assertResolvedClose(Color.Resolved(1f, 1f, 1f, 1f), Color.parse("hsl(120, 100%, 125%)"))
    }

    @Test
    fun `parse - forms that are not CSS numbers leave the color unreadable`() {
        for (value in listOf("NaN", "Infinity", "-Infinity", "1e999", "1e39", "1f", "1d", "0x10", "0x1.8p2")) {
            for (color in listOf("rgb($value,0,0)", "rgb(0%,$value%,0%)", "rgba(0,0,0,$value)", "rgba(0,0,0,$value%)")) {
                assertNull(Color.parse(color), color)
            }
            for (hue in listOf(value, "${value}deg", "${value}rad", "${value}turn")) {
                assertNull(Color.parse("hsl($hue,100%,50%)"), hue)
            }
            assertNull(Color.parse("hsl(0,$value%,50%)"), value)
            assertNull(Color.parse("hsl(0,100%,$value%)"), value)
        }
        assertNull(Color.parse("hsl(1e38turn,100%,50%)"))
        assertNull(Color.parse("hsl(3e38rad,100%,50%)"))
        assertResolvedClose(Color.Resolved(1f, 0f, 0f, 0.5f), Color.parse("rgba(+2.55E2, 0, -0, .5)"))
    }

    @Test
    fun `parse - named red`() {
        assertResolvedClose(Color.Resolved(1f, 0f, 0f, 1f), Color.parse("red"))
    }

    @Test
    fun `parse - named tomato`() {
        // tomato = #FF6347
        assertResolvedClose(
            Color.Resolved(0xFF / 255f, 0x63 / 255f, 0x47 / 255f, 1f),
            Color.parse("tomato"),
        )
    }

    @Test
    fun `parse - named transparent`() {
        assertResolvedClose(Color.Resolved(0f, 0f, 0f, 0f), Color.parse("transparent"))
    }

    @Test
    fun `parse - named is case-insensitive`() {
        assertResolvedClose(Color.Resolved(1f, 0f, 0f, 1f), Color.parse("Red"))
        assertResolvedClose(Color.Resolved(1f, 0f, 0f, 1f), Color.parse("RED"))
    }

    /** @covers SVG11.12.2.06 */
    @Test
    fun `every named color parses`() {
        for (name in CssNamedColors.all.keys) {
            val parsed = Color.parse(name)
            assertTrue(parsed is Color.Resolved, "named color $name failed to parse: $parsed")
        }
    }

    @Test
    fun `parse - currentColor returns sentinel`() {
        assertEquals(Color.CurrentColor, Color.parse("currentColor"))
    }

    @Test
    fun `parse - currentColor is case-insensitive`() {
        assertEquals(Color.CurrentColor, Color.parse("CurrentColor"))
        assertEquals(Color.CurrentColor, Color.parse("CURRENTCOLOR"))
    }

    @Test
    fun `parse - tolerates surrounding whitespace`() {
        assertResolvedClose(Color.Resolved(1f, 0f, 0f, 1f), Color.parse("   red   "))
    }

    @Test
    fun `parse - malformed returns null`() {
        assertNull(Color.parse("gibberish"))
        assertNull(Color.parse(""))
        assertNull(Color.parse("#xyz"))
        assertNull(Color.parse("rgb(1,2)"))
    }

    @Test
    fun `parse - inherit keyword is not a color`() {
        // `inherit` is a cascade concern, not a color literal: parse falls back to null.
        assertNull(Color.parse("inherit"))
    }

    private fun assertResolvedClose(
        expected: Color.Resolved,
        actual: Color?,
        label: String = "",
    ) {
        val resolved = actual as? Color.Resolved ?: fail("$label: expected Resolved, got $actual")
        assertCloseTo(expected.r, resolved.r, message = "$label r channel")
        assertCloseTo(expected.g, resolved.g, message = "$label g channel")
        assertCloseTo(expected.b, resolved.b, message = "$label b channel")
        assertCloseTo(expected.a, resolved.a, message = "$label a channel")
    }
}
