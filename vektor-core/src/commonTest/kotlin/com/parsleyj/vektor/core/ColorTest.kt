package com.parsleyj.vektor.core

import com.parsleyj.vektor.core.internal.CssNamedColors
import com.parsleyj.vektor.core.testutil.assertCloseTo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

class ColorTest {
    private fun assertResolvedClose(expected: Color.Resolved, actual: Color?) {
        val resolved = actual as? Color.Resolved ?: fail("expected Resolved, got $actual")
        assertCloseTo(expected.r, resolved.r, message = "r channel")
        assertCloseTo(expected.g, resolved.g, message = "g channel")
        assertCloseTo(expected.b, resolved.b, message = "b channel")
        assertCloseTo(expected.a, resolved.a, message = "a channel")
    }

    @Test
    fun parse_short_hex_expands_each_nibble() {
        assertResolvedClose(
            Color.Resolved(0xAA / 255f, 0xBB / 255f, 0xCC / 255f, 1f),
            Color.parse("#abc"),
        )
    }

    @Test
    fun parse_short_hex_with_alpha() {
        assertResolvedClose(
            Color.Resolved(0xAA / 255f, 0xBB / 255f, 0xCC / 255f, 0xDD / 255f),
            Color.parse("#abcd"),
        )
    }

    @Test
    fun parse_long_hex() {
        assertResolvedClose(
            Color.Resolved(0x11 / 255f, 0x22 / 255f, 0x33 / 255f, 1f),
            Color.parse("#112233"),
        )
    }

    @Test
    fun parse_long_hex_with_alpha() {
        assertResolvedClose(
            Color.Resolved(0x11 / 255f, 0x22 / 255f, 0x33 / 255f, 0x44 / 255f),
            Color.parse("#11223344"),
        )
    }

    @Test
    fun parse_hex_is_case_insensitive() {
        assertResolvedClose(
            Color.Resolved(0xAB / 255f, 0xCD / 255f, 0xEF / 255f, 1f),
            Color.parse("#ABCDEF"),
        )
        assertResolvedClose(
            Color.Resolved(0xAB / 255f, 0xCD / 255f, 0xEF / 255f, 1f),
            Color.parse("#abcdef"),
        )
    }

    @Test
    fun parse_rgb_int_channels() {
        assertResolvedClose(
            Color.Resolved(255f / 255f, 0f, 128f / 255f, 1f),
            Color.parse("rgb(255, 0, 128)"),
        )
    }

    @Test
    fun parse_rgb_percent_channels() {
        assertResolvedClose(
            Color.Resolved(0.5f, 0f, 0.5f, 1f),
            Color.parse("rgb(50%, 0%, 50%)"),
        )
    }

    @Test
    fun parse_rgba_with_float_alpha() {
        assertResolvedClose(
            Color.Resolved(0f, 0f, 0f, 0.5f),
            Color.parse("rgba(0, 0, 0, 0.5)"),
        )
    }

    @Test
    fun parse_hsl_comma_syntax_pure_red() {
        assertResolvedClose(
            Color.Resolved(1f, 0f, 0f, 1f),
            Color.parse("hsl(0, 100%, 50%)"),
        )
    }

    @Test
    fun parse_hsl_space_syntax_pure_red() {
        assertResolvedClose(
            Color.Resolved(1f, 0f, 0f, 1f),
            Color.parse("hsl(0 100% 50%)"),
        )
    }

    @Test
    fun parse_hsl_pure_green() {
        assertResolvedClose(
            Color.Resolved(0f, 1f, 0f, 1f),
            Color.parse("hsl(120, 100%, 50%)"),
        )
    }

    @Test
    fun parse_named_red() {
        assertResolvedClose(Color.Resolved(1f, 0f, 0f, 1f), Color.parse("red"))
    }

    @Test
    fun parse_named_tomato() {
        // tomato = #FF6347
        assertResolvedClose(
            Color.Resolved(0xFF / 255f, 0x63 / 255f, 0x47 / 255f, 1f),
            Color.parse("tomato"),
        )
    }

    @Test
    fun parse_named_transparent() {
        assertResolvedClose(Color.Resolved(0f, 0f, 0f, 0f), Color.parse("transparent"))
    }

    @Test
    fun parse_named_is_case_insensitive() {
        assertResolvedClose(Color.Resolved(1f, 0f, 0f, 1f), Color.parse("Red"))
        assertResolvedClose(Color.Resolved(1f, 0f, 0f, 1f), Color.parse("RED"))
    }

    @Test
    fun every_named_color_parses() {
        for ((name, _) in CssNamedColors.all) {
            val parsed = Color.parse(name)
            assertTrue(parsed is Color.Resolved, "named color $name failed to parse: $parsed")
        }
    }

    @Test
    fun parse_currentColor_returns_sentinel() {
        assertEquals(Color.CurrentColor, Color.parse("currentColor"))
    }

    @Test
    fun parse_currentColor_is_case_insensitive() {
        assertEquals(Color.CurrentColor, Color.parse("CurrentColor"))
        assertEquals(Color.CurrentColor, Color.parse("CURRENTCOLOR"))
    }

    @Test
    fun parse_tolerates_surrounding_whitespace() {
        assertResolvedClose(Color.Resolved(1f, 0f, 0f, 1f), Color.parse("   red   "))
    }

    @Test
    fun parse_malformed_returns_null() {
        assertNull(Color.parse("gibberish"))
        assertNull(Color.parse(""))
        assertNull(Color.parse("#xyz"))
        assertNull(Color.parse("rgb(1,2)"))
    }
}
