package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.StrokeLineCap
import com.parsleyj.vektor.core.style.StrokeLineJoin
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.FontSizes
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.PaintParse
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseLengthInUserUnits
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgDashArray
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFillRule
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgLineCap
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgLineJoin
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgOpacity
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgPaint
import com.parsleyj.vektor.parser.internal.inbound.svg.css.StyleDeclaration
import com.parsleyj.vektor.parser.internal.inbound.svg.css.parseStyleDeclarations
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Unit tests for the pure coercion functions in StyleParser.kt and
 * AttributeCoercion.kt: [parseStyleDeclarations], [parseLengthInUserUnits],
 * [parseSvgOpacity], [parseSvgDashArray], [parseSvgLineCap],
 * [parseSvgLineJoin], [parseSvgFillRule], and [parseSvgPaint].
 *
 * None of these tests touch the full parser pipeline; failures are
 * pinpointed to the individual coercion function under test.
 */
class StyleParserTest {
    // =========================================================================
    // parseStyleDeclarations
    // =========================================================================

    /** @covers SVG11.6.12.01 */
    @Test
    fun `two declarations are returned in source order with trimmed names and values`() {
        val decls = parseStyleDeclarations("fill: red; stroke: blue")
        assertEquals(2, decls.size)
        assertEquals(StyleDeclaration("fill", "red", followsDataUri = false), decls[0])
        assertEquals(StyleDeclaration("stroke", "blue", followsDataUri = false), decls[1])
    }

    @Test
    fun `trailing semicolon produces no extra empty declaration`() {
        val decls = parseStyleDeclarations("fill: red;")
        assertEquals(1, decls.size)
        assertEquals(StyleDeclaration("fill", "red", followsDataUri = false), decls[0])
    }

    @Test
    fun `consecutive semicolons produce no empty declarations`() {
        val decls = parseStyleDeclarations("color:red;;;")
        assertEquals(1, decls.size)
        assertEquals(StyleDeclaration("color", "red", followsDataUri = false), decls[0])
    }

    @Test
    fun `empty string returns empty list`() {
        val decls = parseStyleDeclarations("")
        assertEquals(0, decls.size)
    }

    @Test
    fun `whitespace-only string returns empty list`() {
        val decls = parseStyleDeclarations("   ")
        assertEquals(0, decls.size)
    }

    @Test
    fun `value containing a colon is split on first colon only`() {
        // "background: url(a:b)" — only the first ':' is the property separator;
        // the second ':' inside the url() is part of the value.
        val decls = parseStyleDeclarations("background: url(a:b)")
        assertEquals(1, decls.size)
        assertEquals(StyleDeclaration("background", "url(a:b)", followsDataUri = false), decls[0])
    }

    @Test
    fun `declaration without a colon is dropped silently`() {
        // A declaration with no ':' is malformed — drop it.
        val decls = parseStyleDeclarations("fill: red; garbage; stroke: blue")
        assertEquals(2, decls.size)
        assertEquals(StyleDeclaration("fill", "red", followsDataUri = false), decls[0])
        assertEquals(StyleDeclaration("stroke", "blue", followsDataUri = false), decls[1])
    }

    @Test
    fun `duplicate property names are both kept in order — no deduplication here`() {
        // Last-one-wins is the consumer's responsibility; this function returns all.
        val decls = parseStyleDeclarations("fill: red; fill: blue")
        assertEquals(2, decls.size)
        assertEquals(StyleDeclaration("fill", "red", followsDataUri = false), decls[0])
        assertEquals(StyleDeclaration("fill", "blue", followsDataUri = false), decls[1])
    }

    @Test
    fun `surrounding whitespace on name and value is trimmed`() {
        val decls = parseStyleDeclarations("  fill  :  red  ")
        assertEquals(1, decls.size)
        assertEquals(StyleDeclaration("fill", "red", followsDataUri = false), decls[0])
    }

    // =========================================================================
    // parseLengthInUserUnits
    // =========================================================================

    @Test
    fun `bare integer is parsed to float`() {
        val v = parseLengthInUserUnits("3")
        assertNotNull(v)
        assertEquals(3f, v)
    }

    @Test
    fun `negative decimal is parsed correctly`() {
        val v = parseLengthInUserUnits("-1.5")
        assertNotNull(v)
        assertEquals(-1.5f, v)
    }

    @Test
    fun `px suffix is stripped and the numeric part is returned`() {
        val v = parseLengthInUserUnits("3px")
        assertNotNull(v)
        assertEquals(3f, v)
    }

    @Test
    fun `leading and trailing whitespace is tolerated`() {
        val v = parseLengthInUserUnits(" 2 ")
        assertNotNull(v)
        assertEquals(2f, v)
    }

    @Test
    fun `em suffix takes the font size`() {
        assertEquals(60f, parseLengthInUserUnits("3em", FontSizes(ofElement = { 20f })))
    }

    @Test
    fun `percent suffix returns null`() {
        assertNull(parseLengthInUserUnits("50%"))
    }

    @Test
    fun `non-numeric string returns null`() {
        assertNull(parseLengthInUserUnits("abc"))
    }

    // =========================================================================
    // parseSvgOpacity
    // =========================================================================

    @Test
    fun `plain decimal is returned as-is within range`() {
        val v = parseSvgOpacity("0.5")
        assertNotNull(v)
        assertEquals(0.5f, v)
    }

    @Test
    fun `opacity of 1 is returned unchanged`() {
        val v = parseSvgOpacity("1")
        assertNotNull(v)
        assertEquals(1f, v)
    }

    /** @covers SVG11.11.3.04 */
    @Test
    fun `value greater than 1 is clamped to 1`() {
        val v = parseSvgOpacity("2")
        assertNotNull(v)
        assertEquals(1f, v)
    }

    /** @covers SVG11.11.4.11 */
    @Test
    fun `negative value is clamped to 0`() {
        val v = parseSvgOpacity("-1")
        assertNotNull(v)
        assertEquals(0f, v)
    }

    @Test
    fun `percentage form is divided by 100 and clamped`() {
        val v = parseSvgOpacity("50%")
        assertNotNull(v)
        assertEquals(0.5f, v)
    }

    @Test
    fun `px suffix is not accepted for opacity`() {
        assertNull(parseSvgOpacity("0.5px"))
    }

    @Test
    fun `non-numeric opacity string returns null`() {
        assertNull(parseSvgOpacity("x"))
    }

    // =========================================================================
    // parseSvgDashArray
    // =========================================================================

    @Test
    fun `whitespace-separated dash values are parsed in order`() {
        val da = parseSvgDashArray("4 2")
        assertNotNull(da)
        assertEquals(persistentListOf(4f, 2f), da)
    }

    @Test
    fun `comma-separated dash values are parsed in order`() {
        val da = parseSvgDashArray("4,2")
        assertNotNull(da)
        assertEquals(persistentListOf(4f, 2f), da)
    }

    @Test
    fun `comma-plus-space separated values are parsed in order`() {
        val da = parseSvgDashArray("4, 2")
        assertNotNull(da)
        assertEquals(persistentListOf(4f, 2f), da)
    }

    @Test
    fun `three-value odd count is kept as authored`() {
        // SVG spec: odd lists are doubled at resolve time, not here.
        val da = parseSvgDashArray("5 3 2")
        assertNotNull(da)
        assertEquals(persistentListOf(5f, 3f, 2f), da)
    }

    @Test
    fun `keyword none returns empty list`() {
        val da = parseSvgDashArray("none")
        assertNotNull(da)
        assertEquals(persistentListOf<Float>(), da)
    }

    @Test
    fun `NONE in uppercase is also accepted as solid stroke`() {
        // Case-insensitive per the decided ambiguity pinned in this issue.
        val da = parseSvgDashArray("NONE")
        assertNotNull(da)
        assertEquals(persistentListOf<Float>(), da)
    }

    /** @covers SVG11.11.4.07 */
    @Test
    fun `any negative value invalidates the whole list`() {
        assertNull(parseSvgDashArray("4 -1"))
    }

    @Test
    fun `non-numeric token invalidates the whole list`() {
        assertNull(parseSvgDashArray("4 x"))
    }

    @Test
    fun `all-zero list is valid and preserved`() {
        val da = parseSvgDashArray("0 0")
        assertNotNull(da)
        assertEquals(persistentListOf(0f, 0f), da)
    }

    @Test
    fun `px suffixes on dash lengths are accepted`() {
        val da = parseSvgDashArray("4px 2px")
        assertNotNull(da)
        assertEquals(persistentListOf(4f, 2f), da)
    }

    // =========================================================================
    // parseSvgLineCap
    // =========================================================================

    @Test
    fun `butt is parsed to StrokeLineCap Butt`() {
        assertEquals(StrokeLineCap.Butt, parseSvgLineCap("butt"))
    }

    /** @covers SVG11.11.4.04 */
    @Test
    fun `round is parsed to StrokeLineCap Round`() {
        assertEquals(StrokeLineCap.Round, parseSvgLineCap("round"))
    }

    @Test
    fun `square is parsed to StrokeLineCap Square`() {
        assertEquals(StrokeLineCap.Square, parseSvgLineCap("square"))
    }

    @Test
    fun `capitalized Round is rejected — linecap keywords are case-sensitive`() {
        assertNull(parseSvgLineCap("Round"))
    }

    @Test
    fun `all-uppercase BUTT is rejected`() {
        assertNull(parseSvgLineCap("BUTT"))
    }

    @Test
    fun `garbage linecap string returns null`() {
        assertNull(parseSvgLineCap("flatcap"))
    }

    // =========================================================================
    // parseSvgLineJoin
    // =========================================================================

    @Test
    fun `miter is parsed to StrokeLineJoin Miter`() {
        assertEquals(StrokeLineJoin.Miter, parseSvgLineJoin("miter"))
    }

    @Test
    fun `round is parsed to StrokeLineJoin Round`() {
        assertEquals(StrokeLineJoin.Round, parseSvgLineJoin("round"))
    }

    /** @covers SVG11.11.4.05 */
    @Test
    fun `bevel is parsed to StrokeLineJoin Bevel`() {
        assertEquals(StrokeLineJoin.Bevel, parseSvgLineJoin("bevel"))
    }

    @Test
    fun `capitalized Miter is rejected — linejoin keywords are case-sensitive`() {
        assertNull(parseSvgLineJoin("Miter"))
    }

    @Test
    fun `all-uppercase BEVEL is rejected`() {
        assertNull(parseSvgLineJoin("BEVEL"))
    }

    @Test
    fun `garbage linejoin string returns null`() {
        assertNull(parseSvgLineJoin("curve"))
    }

    // =========================================================================
    // parseSvgFillRule
    // =========================================================================

    @Test
    fun `nonzero is parsed to FillRule NonZero`() {
        assertEquals(FillRule.NonZero, parseSvgFillRule("nonzero"))
    }

    @Test
    fun `evenodd is parsed to FillRule EvenOdd`() {
        assertEquals(FillRule.EvenOdd, parseSvgFillRule("evenodd"))
    }

    @Test
    fun `capitalized NonZero is rejected — fill-rule keywords are case-sensitive`() {
        assertNull(parseSvgFillRule("NonZero"))
    }

    @Test
    fun `all-uppercase EVENODD is rejected`() {
        assertNull(parseSvgFillRule("EVENODD"))
    }

    @Test
    fun `garbage fill-rule string returns null`() {
        assertNull(parseSvgFillRule("winding"))
    }

    // =========================================================================
    // parseSvgPaint
    // =========================================================================

    @Test
    fun `none keyword returns Paint None`() {
        val result = parseSvgPaint("none")
        assertEquals(PaintParse(Paint.None), result)
    }

    @Test
    fun `none keyword is case-insensitive — NoNe is also accepted`() {
        val result = parseSvgPaint("NoNe")
        assertEquals(PaintParse(Paint.None), result)
    }

    @Test
    fun `currentColor keyword returns Paint CurrentColor`() {
        val result = parseSvgPaint("currentColor")
        assertEquals(PaintParse(Paint.CurrentColor), result)
    }

    @Test
    fun `hex color returns Paint Solid with the parsed Color`() {
        val result = parseSvgPaint("#f00")
        val paint = result.paint.let(::assertNotNull)
        solidColorOf(paint) // asserts it's Solid; no assertion on channel values needed here
    }

    @Test
    fun `named color red returns a Paint Solid`() {
        val result = parseSvgPaint("red")
        assertIs<Paint.Solid>(result.paint)
    }

    @Test
    fun `rgb function form returns Paint Solid`() {
        val result = parseSvgPaint("rgb(255,0,0)")
        assertIs<Paint.Solid>(result.paint)
    }

    @Test
    fun `url with hash-prefixed id returns Paint Ref with bare id and no fallback`() {
        val result = parseSvgPaint("url(#g1)")
        val paint = result.paint.let(::assertNotNull)
        assertIs<Paint.Ref>(paint)
        assertEquals("g1", paint.id)
        assertNull(paint.fallback)
    }

    @Test
    fun `url with hash id plus trailing fallback paint captures the fallback`() {
        val result = parseSvgPaint("url(#g1) red")
        val paint = result.paint.let(::assertNotNull)
        assertIs<Paint.Ref>(paint)
        assertEquals("g1", paint.id)
        assertIs<Paint.Solid>(paint.fallback)
    }

    @Test
    fun `url with trailing none fallback captures Paint None`() {
        // "url(#g1)none" — the trailing content after url() is non-blank,
        // so the `none` fallback is captured even without a space separator.
        val result = parseSvgPaint("url(#g1)none")
        val paint = result.paint.let(::assertNotNull)
        assertIs<Paint.Ref>(paint)
        assertEquals("g1", paint.id)
        assertEquals(Paint.None, paint.fallback)
    }

    @Test
    fun `url without hash prefix returns null paint — bare ids not resolvable`() {
        // Only url(#id) is supported; url(id) without '#' cannot reference.
        val result = parseSvgPaint("url(g1)")
        assertNull(result.paint)
    }

    @Test
    fun `garbage string returns null paint`() {
        val result = parseSvgPaint("not-a-paint")
        assertNull(result.paint)
    }

    // Helper: unwrap a Paint.Solid without !!
    private fun solidColorOf(paint: Paint): Color {
        assertIs<Paint.Solid>(paint)
        return paint.color
    }
}
