package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.style.Overflow
import com.parsleyj.vektor.parse
import com.parsleyj.vektor.parser.internal.parseSvgOverflow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parser tests for `overflow` coercion (PAI-8 #183).
 *
 * Covers:
 * - Pure coercion via [parseSvgOverflow] for all four keywords.
 * - Case-insensitivity.
 * - Rejection of blank / inherit / garbage (returns null).
 * - End-to-end round-trip: bare presentation attribute `overflow="visible"` on
 *   a `<symbol>` parses to `style.overflow == Overflow.VISIBLE`; inline
 *   `style="overflow:hidden"` on a `<g>` also parses correctly.
 *
 * **Why tests fail at scaffold:**
 * [parseSvgOverflow] is stubbed to return `null` unconditionally. Every test
 * that asserts a non-null [Overflow] fails with "expected X but got null".
 * The blank / inherit / garbage null-guard tests PASS at scaffold (null == null).
 * The end-to-end tests fail because `style.overflow` stays `null` instead of
 * the expected [Overflow] constant.
 */
class OverflowParseTest {
    // =========================================================================
    // parseSvgOverflow — all four keywords
    // =========================================================================

    @Test
    fun `visible maps to VISIBLE`() {
        val result = parseSvgOverflow("visible")
        assertEquals(
            Overflow.VISIBLE,
            result,
            "\"visible\" must coerce to Overflow.VISIBLE; got $result",
        )
    }

    @Test
    fun `hidden maps to HIDDEN`() {
        val result = parseSvgOverflow("hidden")
        assertEquals(
            Overflow.HIDDEN,
            result,
            "\"hidden\" must coerce to Overflow.HIDDEN; got $result",
        )
    }

    @Test
    fun `scroll maps to SCROLL`() {
        val result = parseSvgOverflow("scroll")
        assertEquals(
            Overflow.SCROLL,
            result,
            "\"scroll\" must coerce to Overflow.SCROLL; got $result",
        )
    }

    @Test
    fun `auto maps to AUTO`() {
        val result = parseSvgOverflow("auto")
        assertEquals(
            Overflow.AUTO,
            result,
            "\"auto\" must coerce to Overflow.AUTO; got $result",
        )
    }

    // =========================================================================
    // Case-insensitivity
    // =========================================================================

    @Test
    fun `VISIBLE uppercase is case insensitive`() {
        val result = parseSvgOverflow("VISIBLE")
        assertEquals(
            Overflow.VISIBLE,
            result,
            "\"VISIBLE\" must be treated case-insensitively; got $result",
        )
    }

    // =========================================================================
    // Rejection / null cases
    // =========================================================================

    @Test
    fun `blank yields null`() {
        val result = parseSvgOverflow("")
        assertNull(
            result,
            "blank input must return null (unset handled by cascade initial value); got $result",
        )
    }

    @Test
    fun `inherit yields null`() {
        val result = parseSvgOverflow("inherit")
        assertNull(
            result,
            "\"inherit\" must return null (non-inherited; caller leaves field unset); got $result",
        )
    }

    @Test
    fun `garbage yields null`() {
        val result = parseSvgOverflow("bogus-overflow")
        assertNull(
            result,
            "\"bogus-overflow\" is not a valid keyword and must return null; got $result",
        )
    }

    // =========================================================================
    // End-to-end: bare presentation attribute path (overflow is NOT cssOnly)
    // =========================================================================

    /**
     * A bare `overflow="visible"` attribute on a `<symbol>` IS a valid SVG
     * presentation attribute. The handler table wires it with `cssOnly = false`,
     * so it must be honoured in the presentation-attribute loop.
     *
     * RED at scaffold: [parseSvgOverflow] returns null so `style.overflow` stays
     * null instead of [Overflow.VISIBLE].
     */
    @Test
    fun `symbol with overflow visible presentation attribute parses to Overflow VISIBLE`() =
        runTest {
            val result =
                parse(
                    """<svg><symbol id="s" viewBox="0 0 10 10" overflow="visible"><rect/></symbol></svg>""",
                )
            assertTrue(result.issues.isEmpty(), "expected no issues; got ${result.issues}")
            val symbol =
                assertIs<SvgSymbol>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(
                Overflow.VISIBLE,
                symbol.style.overflow,
                "symbol overflow=\"visible\" must parse to Overflow.VISIBLE; " +
                    "got ${symbol.style.overflow}",
            )
        }

    /**
     * `style="overflow:hidden"` on a `<g>` uses the CSS declaration path
     * rather than the bare presentation-attribute path. Both paths funnel into
     * the same [parseSvgOverflow] coercer; this test exercises the style="" route.
     *
     * RED at scaffold: [parseSvgOverflow] returns null so `style.overflow` stays null.
     */
    @Test
    fun `g with style overflow hidden in style attribute parses to Overflow HIDDEN`() =
        runTest {
            val result =
                parse(
                    """<svg><g style="overflow:hidden"><rect/></g></svg>""",
                )
            val g =
                assertIs<SvgG>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(
                Overflow.HIDDEN,
                g.style.overflow,
                "style=\"overflow:hidden\" must parse to Overflow.HIDDEN; " +
                    "got ${g.style.overflow}",
            )
        }

    /**
     * `overflow="auto"` as a bare presentation attribute on a `<rect>` is a
     * normal (non-cssOnly) attribute — it lands on any element's style.
     *
     * RED at scaffold: stub returns null.
     */
    @Test
    fun `rect with overflow auto presentation attribute parses to Overflow AUTO`() =
        runTest {
            val result =
                parse(
                    """<svg><rect width="10" height="10" overflow="auto"/></svg>""",
                )
            val style =
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                ).style
            assertEquals(
                Overflow.AUTO,
                style.overflow,
                "overflow=\"auto\" must parse to Overflow.AUTO; got ${style.overflow}",
            )
        }
}
