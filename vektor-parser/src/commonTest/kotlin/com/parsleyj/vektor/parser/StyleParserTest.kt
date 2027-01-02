package com.parsleyj.vektor.parser

import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.StrokeLineCap
import com.parsleyj.vektor.document.style.StrokeLineJoin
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
        val decls = parseStyleDeclarations(raw = "fill: red; stroke: blue")
        assertEquals(expected = 2, actual = decls.size)
        assertEquals(
            expected = StyleDeclaration(property = "fill", value = "red", followsDataUri = false),
            actual = decls[0],
        )
        assertEquals(
            expected = StyleDeclaration(property = "stroke", value = "blue", followsDataUri = false),
            actual = decls[1],
        )
    }

    @Test
    fun `trailing semicolon produces no extra empty declaration`() {
        val decls = parseStyleDeclarations(raw = "fill: red;")
        assertEquals(expected = 1, actual = decls.size)
        assertEquals(
            expected = StyleDeclaration(property = "fill", value = "red", followsDataUri = false),
            actual = decls[0],
        )
    }

    @Test
    fun `consecutive semicolons produce no empty declarations`() {
        val decls = parseStyleDeclarations(raw = "color:red;;;")
        assertEquals(expected = 1, actual = decls.size)
        assertEquals(
            expected = StyleDeclaration(property = "color", value = "red", followsDataUri = false),
            actual = decls[0],
        )
    }

    @Test
    fun `empty string returns empty list`() {
        val decls = parseStyleDeclarations(raw = "")
        assertEquals(expected = 0, actual = decls.size)
    }

    @Test
    fun `whitespace-only string returns empty list`() {
        val decls = parseStyleDeclarations(raw = "   ")
        assertEquals(expected = 0, actual = decls.size)
    }

    @Test
    fun `value containing a colon is split on first colon only`() {
        // "background: url(a:b)" — only the first ':' is the property separator;
        // the second ':' inside the url() is part of the value.
        val decls = parseStyleDeclarations(raw = "background: url(a:b)")
        assertEquals(expected = 1, actual = decls.size)
        assertEquals(
            expected = StyleDeclaration(property = "background", value = "url(a:b)", followsDataUri = false),
            actual = decls[0],
        )
    }

    @Test
    fun `declaration without a colon is dropped silently`() {
        // A declaration with no ':' is malformed — drop it.
        val decls = parseStyleDeclarations(raw = "fill: red; garbage; stroke: blue")
        assertEquals(expected = 2, actual = decls.size)
        assertEquals(
            expected = StyleDeclaration(property = "fill", value = "red", followsDataUri = false),
            actual = decls[0],
        )
        assertEquals(
            expected = StyleDeclaration(property = "stroke", value = "blue", followsDataUri = false),
            actual = decls[1],
        )
    }

    @Test
    fun `duplicate property names are both kept in order — no deduplication here`() {
        // Last-one-wins is the consumer's responsibility; this function returns all.
        val decls = parseStyleDeclarations(raw = "fill: red; fill: blue")
        assertEquals(expected = 2, actual = decls.size)
        assertEquals(
            expected = StyleDeclaration(property = "fill", value = "red", followsDataUri = false),
            actual = decls[0],
        )
        assertEquals(
            expected = StyleDeclaration(property = "fill", value = "blue", followsDataUri = false),
            actual = decls[1],
        )
    }

    @Test
    fun `surrounding whitespace on name and value is trimmed`() {
        val decls = parseStyleDeclarations(raw = "  fill  :  red  ")
        assertEquals(expected = 1, actual = decls.size)
        assertEquals(
            expected = StyleDeclaration(property = "fill", value = "red", followsDataUri = false),
            actual = decls[0],
        )
    }

    // =========================================================================
    // parseLengthInUserUnits
    // =========================================================================

    @Test
    fun `bare integer is parsed to float`() {
        val v = parseLengthInUserUnits(raw = "3")
        assertNotNull(actual = v)
        assertEquals(expected = 3f, actual = v)
    }

    @Test
    fun `negative decimal is parsed correctly`() {
        val v = parseLengthInUserUnits(raw = "-1.5")
        assertNotNull(actual = v)
        assertEquals(expected = -1.5f, actual = v)
    }

    @Test
    fun `px suffix is stripped and the numeric part is returned`() {
        val v = parseLengthInUserUnits(raw = "3px")
        assertNotNull(actual = v)
        assertEquals(expected = 3f, actual = v)
    }

    @Test
    fun `leading and trailing whitespace is tolerated`() {
        val v = parseLengthInUserUnits(raw = " 2 ")
        assertNotNull(actual = v)
        assertEquals(expected = 2f, actual = v)
    }

    @Test
    fun `em suffix takes the font size`() {
        assertEquals(
            expected = 60f,
            actual = parseLengthInUserUnits(raw = "3em", sizes = FontSizes(ofElement = { 20f })),
        )
    }

    @Test
    fun `percent suffix returns null`() {
        assertNull(actual = parseLengthInUserUnits(raw = "50%"))
    }

    @Test
    fun `non-numeric string returns null`() {
        assertNull(actual = parseLengthInUserUnits(raw = "abc"))
    }

    // =========================================================================
    // parseSvgOpacity
    // =========================================================================

    @Test
    fun `plain decimal is returned as-is within range`() {
        val v = parseSvgOpacity(raw = "0.5")
        assertNotNull(actual = v)
        assertEquals(expected = 0.5f, actual = v)
    }

    @Test
    fun `opacity of 1 is returned unchanged`() {
        val v = parseSvgOpacity(raw = "1")
        assertNotNull(actual = v)
        assertEquals(expected = 1f, actual = v)
    }

    /** @covers SVG11.11.3.04 */
    @Test
    fun `value greater than 1 is clamped to 1`() {
        val v = parseSvgOpacity(raw = "2")
        assertNotNull(actual = v)
        assertEquals(expected = 1f, actual = v)
    }

    /** @covers SVG11.11.4.11 */
    @Test
    fun `negative value is clamped to 0`() {
        val v = parseSvgOpacity(raw = "-1")
        assertNotNull(actual = v)
        assertEquals(expected = 0f, actual = v)
    }

    @Test
    fun `percentage form is divided by 100 and clamped`() {
        val v = parseSvgOpacity(raw = "50%")
        assertNotNull(actual = v)
        assertEquals(expected = 0.5f, actual = v)
    }

    @Test
    fun `px suffix is not accepted for opacity`() {
        assertNull(actual = parseSvgOpacity(raw = "0.5px"))
    }

    @Test
    fun `non-numeric opacity string returns null`() {
        assertNull(actual = parseSvgOpacity(raw = "x"))
    }

    // =========================================================================
    // parseSvgDashArray
    // =========================================================================

    @Test
    fun `whitespace-separated dash values are parsed in order`() {
        val da = parseSvgDashArray(raw = "4 2")
        assertNotNull(actual = da)
        assertEquals(expected = persistentListOf(4f, 2f), actual = da)
    }

    @Test
    fun `comma-separated dash values are parsed in order`() {
        val da = parseSvgDashArray(raw = "4,2")
        assertNotNull(actual = da)
        assertEquals(expected = persistentListOf(4f, 2f), actual = da)
    }

    @Test
    fun `comma-plus-space separated values are parsed in order`() {
        val da = parseSvgDashArray(raw = "4, 2")
        assertNotNull(actual = da)
        assertEquals(expected = persistentListOf(4f, 2f), actual = da)
    }

    @Test
    fun `three-value odd count is kept as authored`() {
        // SVG spec: odd lists are doubled at resolve time, not here.
        val da = parseSvgDashArray(raw = "5 3 2")
        assertNotNull(actual = da)
        assertEquals(expected = persistentListOf(5f, 3f, 2f), actual = da)
    }

    @Test
    fun `keyword none returns empty list`() {
        val da = parseSvgDashArray(raw = "none")
        assertNotNull(actual = da)
        assertEquals(expected = persistentListOf<Float>(), actual = da)
    }

    @Test
    fun `NONE in uppercase is also accepted as solid stroke`() {
        // Case-insensitive per the decided ambiguity pinned in this issue.
        val da = parseSvgDashArray(raw = "NONE")
        assertNotNull(actual = da)
        assertEquals(expected = persistentListOf<Float>(), actual = da)
    }

    /** @covers SVG11.11.4.07 */
    @Test
    fun `any negative value invalidates the whole list`() {
        assertNull(actual = parseSvgDashArray(raw = "4 -1"))
    }

    @Test
    fun `non-numeric token invalidates the whole list`() {
        assertNull(actual = parseSvgDashArray(raw = "4 x"))
    }

    @Test
    fun `all-zero list is valid and preserved`() {
        val da = parseSvgDashArray(raw = "0 0")
        assertNotNull(actual = da)
        assertEquals(expected = persistentListOf(0f, 0f), actual = da)
    }

    @Test
    fun `px suffixes on dash lengths are accepted`() {
        val da = parseSvgDashArray(raw = "4px 2px")
        assertNotNull(actual = da)
        assertEquals(expected = persistentListOf(4f, 2f), actual = da)
    }

    // =========================================================================
    // parseSvgLineCap
    // =========================================================================

    @Test
    fun `butt is parsed to StrokeLineCap Butt`() {
        assertEquals(expected = StrokeLineCap.Butt, actual = parseSvgLineCap(raw = "butt"))
    }

    /** @covers SVG11.11.4.04 */
    @Test
    fun `round is parsed to StrokeLineCap Round`() {
        assertEquals(expected = StrokeLineCap.Round, actual = parseSvgLineCap(raw = "round"))
    }

    @Test
    fun `capitalized Round is parsed to StrokeLineCap Round`() {
        assertEquals(expected = StrokeLineCap.Round, actual = parseSvgLineCap(raw = "Round"))
    }

    @Test
    fun `square is parsed to StrokeLineCap Square`() {
        assertEquals(expected = StrokeLineCap.Square, actual = parseSvgLineCap(raw = "square"))
    }

    @Test
    fun `garbage linecap string returns null`() {
        assertNull(actual = parseSvgLineCap(raw = "flatcap"))
    }

    // =========================================================================
    // parseSvgLineJoin
    // =========================================================================

    @Test
    fun `miter is parsed to StrokeLineJoin Miter`() {
        assertEquals(expected = StrokeLineJoin.Miter, actual = parseSvgLineJoin(raw = "miter"))
    }

    @Test
    fun `capitalized Miter is parsed to StrokeLineJoin Miter`() {
        assertEquals(expected = StrokeLineJoin.Miter, actual = parseSvgLineJoin(raw = "Miter"))
    }

    @Test
    fun `round is parsed to StrokeLineJoin Round`() {
        assertEquals(expected = StrokeLineJoin.Round, actual = parseSvgLineJoin(raw = "round"))
    }

    /** @covers SVG11.11.4.05 */
    @Test
    fun `bevel is parsed to StrokeLineJoin Bevel`() {
        assertEquals(expected = StrokeLineJoin.Bevel, actual = parseSvgLineJoin(raw = "bevel"))
    }

    @Test
    fun `garbage linejoin string returns null`() {
        assertNull(actual = parseSvgLineJoin(raw = "curve"))
    }

    // =========================================================================
    // parseSvgFillRule
    // =========================================================================

    @Test
    fun `nonzero is parsed to FillRule NonZero`() {
        assertEquals(expected = FillRule.NonZero, actual = parseSvgFillRule(raw = "nonzero"))
    }

    @Test
    fun `capitalized NonZero is parsed to FillRule NonZero`() {
        assertEquals(expected = FillRule.NonZero, actual = parseSvgFillRule(raw = "NonZero"))
    }

    @Test
    fun `evenodd is parsed to FillRule EvenOdd`() {
        assertEquals(expected = FillRule.EvenOdd, actual = parseSvgFillRule(raw = "evenodd"))
    }

    @Test
    fun `garbage fill-rule string returns null`() {
        assertNull(actual = parseSvgFillRule(raw = "winding"))
    }

    // =========================================================================
    // parseSvgPaint
    // =========================================================================

    @Test
    fun `none keyword returns Paint None`() {
        val result = parseSvgPaint(raw = "none")
        assertEquals(expected = PaintParse(paint = Paint.None), actual = result)
    }

    @Test
    fun `none keyword is case-insensitive — NoNe is also accepted`() {
        val result = parseSvgPaint(raw = "NoNe")
        assertEquals(expected = PaintParse(paint = Paint.None), actual = result)
    }

    @Test
    fun `currentColor keyword returns Paint CurrentColor`() {
        val result = parseSvgPaint(raw = "currentColor")
        assertEquals(expected = PaintParse(paint = Paint.CurrentColor), actual = result)
    }

    @Test
    fun `hex color returns Paint Solid with the parsed Color`() {
        val result = parseSvgPaint(raw = "#f00")
        val paint = result.paint.let(block = ::assertNotNull)
        solidColorOf(paint = paint) // asserts it's Solid; no assertion on channel values needed here
    }

    @Test
    fun `named color red returns a Paint Solid`() {
        val result = parseSvgPaint(raw = "red")
        assertIs<Paint.Solid>(value = result.paint)
    }

    @Test
    fun `rgb function form returns Paint Solid`() {
        val result = parseSvgPaint(raw = "rgb(255,0,0)")
        assertIs<Paint.Solid>(value = result.paint)
    }

    @Test
    fun `url with hash-prefixed id returns Paint Ref with bare id and no fallback`() {
        val result = parseSvgPaint(raw = "url(#g1)")
        val paint = result.paint.let(block = ::assertNotNull)
        assertIs<Paint.Ref>(value = paint)
        assertEquals(expected = "g1", actual = paint.id)
        assertNull(actual = paint.fallback)
    }

    @Test
    fun `url with hash id plus trailing fallback paint captures the fallback`() {
        val result = parseSvgPaint(raw = "url(#g1) red")
        val paint = result.paint.let(block = ::assertNotNull)
        assertIs<Paint.Ref>(value = paint)
        assertEquals(expected = "g1", actual = paint.id)
        assertIs<Paint.Solid>(value = paint.fallback)
    }

    @Test
    fun `url with trailing none fallback captures Paint None`() {
        // "url(#g1)none" — the trailing content after url() is non-blank,
        // so the `none` fallback is captured even without a space separator.
        val result = parseSvgPaint(raw = "url(#g1)none")
        val paint = result.paint.let(block = ::assertNotNull)
        assertIs<Paint.Ref>(value = paint)
        assertEquals(expected = "g1", actual = paint.id)
        assertEquals(expected = Paint.None, actual = paint.fallback)
    }

    @Test
    fun `url without hash prefix returns null paint — bare ids not resolvable`() {
        // Only url(#id) is supported; url(id) without '#' cannot reference.
        val result = parseSvgPaint(raw = "url(g1)")
        assertNull(actual = result.paint)
    }

    @Test
    fun `garbage string returns null paint`() {
        val result = parseSvgPaint(raw = "not-a-paint")
        assertNull(actual = result.paint)
    }

    // Helper: unwrap a Paint.Solid without !!
    private fun solidColorOf(paint: Paint): Color {
        assertIs<Paint.Solid>(value = paint)
        return paint.color
    }
}
