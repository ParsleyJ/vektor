package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.document.style.Overflow
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgOverflow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parser tests for `overflow` coercion.
 *
 * Covers:
 * - Pure coercion via [parseSvgOverflow] for all four keywords.
 * - Case-insensitivity.
 * - Rejection of blank / inherit / garbage (returns null).
 * - End-to-end round-trip: bare presentation attribute `overflow="visible"` on
 *   a `<symbol>` parses to `style.overflow == Overflow.VISIBLE`; inline
 *   `style="overflow:hidden"` on a `<g>` also parses correctly.
 */
class OverflowParseTest {
    // =========================================================================
    // parseSvgOverflow — all four keywords
    // =========================================================================

    @Test
    fun `visible maps to VISIBLE`() {
        val result = parseSvgOverflow(raw = "visible")
        assertEquals(
            expected = Overflow.VISIBLE,
            actual = result,
            message = "\"visible\" must coerce to Overflow.VISIBLE; got $result",
        )
    }

    @Test
    fun `hidden maps to HIDDEN`() {
        val result = parseSvgOverflow(raw = "hidden")
        assertEquals(
            expected = Overflow.HIDDEN,
            actual = result,
            message = "\"hidden\" must coerce to Overflow.HIDDEN; got $result",
        )
    }

    @Test
    fun `scroll maps to SCROLL`() {
        val result = parseSvgOverflow(raw = "scroll")
        assertEquals(
            expected = Overflow.SCROLL,
            actual = result,
            message = "\"scroll\" must coerce to Overflow.SCROLL; got $result",
        )
    }

    @Test
    fun `auto maps to AUTO`() {
        val result = parseSvgOverflow(raw = "auto")
        assertEquals(
            expected = Overflow.AUTO,
            actual = result,
            message = "\"auto\" must coerce to Overflow.AUTO; got $result",
        )
    }

    // =========================================================================
    // Case-insensitivity
    // =========================================================================

    @Test
    fun `VISIBLE uppercase is case insensitive`() {
        val result = parseSvgOverflow(raw = "VISIBLE")
        assertEquals(
            expected = Overflow.VISIBLE,
            actual = result,
            message = "\"VISIBLE\" must be treated case-insensitively; got $result",
        )
    }

    // =========================================================================
    // Rejection / null cases
    // =========================================================================

    @Test
    fun `blank yields null`() {
        val result = parseSvgOverflow(raw = "")
        assertNull(
            actual = result,
            message = "blank input must return null (unset handled by cascade initial value); got $result",
        )
    }

    @Test
    fun `inherit yields null`() {
        val result = parseSvgOverflow(raw = "inherit")
        assertNull(
            actual = result,
            message = "\"inherit\" must return null (non-inherited; caller leaves field unset); got $result",
        )
    }

    @Test
    fun `garbage yields null`() {
        val result = parseSvgOverflow(raw = "bogus-overflow")
        assertNull(
            actual = result,
            message = "\"bogus-overflow\" is not a valid keyword and must return null; got $result",
        )
    }

    // =========================================================================
    // End-to-end: bare presentation attribute path (overflow is NOT cssOnly)
    // =========================================================================

    /**
     * A bare `overflow="visible"` attribute on a `<symbol>` IS a valid SVG
     * presentation attribute. The handler table wires it with `cssOnly = false`,
     * so it must be honoured in the presentation-attribute loop.
     */
    @Test
    fun `symbol with overflow visible presentation attribute parses to Overflow VISIBLE`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><symbol id="s" viewBox="0 0 10 10" overflow="visible"><rect/></symbol></svg>""",
                )
            assertTrue(actual = result.issues.isEmpty(), message = "expected no issues; got ${result.issues}")
            val symbol =
                assertIs<SvgSymbol>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(
                expected = Overflow.VISIBLE,
                actual = symbol.style.overflow,
                message =
                    "symbol overflow=\"visible\" must parse to Overflow.VISIBLE; " +
                        "got ${symbol.style.overflow}",
            )
        }

    /**
     * `style="overflow:hidden"` on a `<g>` uses the CSS declaration path
     * rather than the bare presentation-attribute path. Both paths funnel into
     * the same [parseSvgOverflow] coercer; this test exercises the style="" route.
     */
    @Test
    fun `g with style overflow hidden in style attribute parses to Overflow HIDDEN`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><g style="overflow:hidden"><rect/></g></svg>""",
                )
            val g =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(
                expected = Overflow.HIDDEN,
                actual = g.style.overflow,
                message =
                    "style=\"overflow:hidden\" must parse to Overflow.HIDDEN; " +
                        "got ${g.style.overflow}",
            )
        }

    /**
     * `overflow="auto"` as a bare presentation attribute on a `<rect>` is a
     * normal (non-cssOnly) attribute — it lands on any element's style.
     */
    @Test
    fun `rect with overflow auto presentation attribute parses to Overflow AUTO`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="10" height="10" overflow="auto"/></svg>""",
                )
            val style =
                assertIs<SvgRect>(
                    value =
                        result.doc.root.children
                            .single(),
                ).style
            assertEquals(
                expected = Overflow.AUTO,
                actual = style.overflow,
                message = "overflow=\"auto\" must parse to Overflow.AUTO; got ${style.overflow}",
            )
        }
}
