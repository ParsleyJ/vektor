package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.style.PaintOrderSlot
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgPaintOrder
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `paint-order` coercion.
 *
 * Covers:
 * - Pure coercion via [parseSvgPaintOrder] (unit level).
 * - End-to-end round-trip through [parse] for presentation attribute
 *   and `style=""` override.
 */
class PaintOrderCoercionTest {
    // =========================================================================
    // parseSvgPaintOrder — keyword coercion unit tests
    // =========================================================================

    @Test
    fun `normal returns canonical fill stroke markers order`() {
        val result = parseSvgPaintOrder(raw = "normal")
        assertEquals(
            expected = persistentListOf(PaintOrderSlot.FILL, PaintOrderSlot.STROKE, PaintOrderSlot.MARKERS),
            actual = result,
            message = "\"normal\" must coerce to [FILL, STROKE, MARKERS]; got $result",
        )
    }

    @Test
    fun `stroke fill completes omitted markers canonically`() {
        val result = parseSvgPaintOrder(raw = "stroke fill")
        assertEquals(
            expected = persistentListOf(PaintOrderSlot.STROKE, PaintOrderSlot.FILL, PaintOrderSlot.MARKERS),
            actual = result,
            message = "\"stroke fill\" must complete to [STROKE, FILL, MARKERS] (MARKERS appended); got $result",
        )
    }

    @Test
    fun `stroke alone appends fill then markers canonically`() {
        val result = parseSvgPaintOrder(raw = "stroke")
        assertEquals(
            expected = persistentListOf(PaintOrderSlot.STROKE, PaintOrderSlot.FILL, PaintOrderSlot.MARKERS),
            actual = result,
            message = "\"stroke\" alone must expand to [STROKE, FILL, MARKERS]; got $result",
        )
    }

    @Test
    fun `fill markers stroke explicit three tokens preserved`() {
        val result = parseSvgPaintOrder(raw = "fill markers stroke")
        assertEquals(
            expected = persistentListOf(PaintOrderSlot.FILL, PaintOrderSlot.MARKERS, PaintOrderSlot.STROKE),
            actual = result,
            message = "\"fill markers stroke\" must map to [FILL, MARKERS, STROKE]; got $result",
        )
    }

    @Test
    fun `markers alone appends fill then stroke`() {
        val result = parseSvgPaintOrder(raw = "markers")
        assertEquals(
            expected = persistentListOf(PaintOrderSlot.MARKERS, PaintOrderSlot.FILL, PaintOrderSlot.STROKE),
            actual = result,
            message = "\"markers\" alone must expand to [MARKERS, FILL, STROKE]; got $result",
        )
    }

    // =========================================================================
    // parseSvgPaintOrder — reject / invalid cases
    // =========================================================================

    @Test
    fun `duplicate stroke stroke yields null`() {
        val result = parseSvgPaintOrder(raw = "stroke stroke")
        assertNull(
            actual = result,
            message = "\"stroke stroke\" contains a duplicate slot and must return null (CSS invalid); got $result",
        )
    }

    @Test
    fun `garbage keyword yields null`() {
        val result = parseSvgPaintOrder(raw = "bogus")
        assertNull(
            actual = result,
            message = "\"bogus\" is not a valid paint-order keyword and must return null; got $result",
        )
    }

    @Test
    fun `stroke then trailing garbage yields null`() {
        val result = parseSvgPaintOrder(raw = "stroke bogus")
        assertNull(
            actual = result,
            message = "\"stroke bogus\" contains an unknown keyword and must return null; got $result",
        )
    }

    @Test
    fun `uppercase STROKE FILL is case insensitive`() {
        val result = parseSvgPaintOrder(raw = "STROKE FILL")
        assertEquals(
            expected = persistentListOf(PaintOrderSlot.STROKE, PaintOrderSlot.FILL, PaintOrderSlot.MARKERS),
            actual = result,
            message = "\"STROKE FILL\" must be treated case-insensitively; got $result",
        )
    }

    @Test
    fun `blank yields null`() {
        val result = parseSvgPaintOrder(raw = "")
        assertNull(
            actual = result,
            message = "empty string must return null (unset/inherit handled by cascade); got $result",
        )
    }

    // =========================================================================
    // End-to-end: presentation attribute path
    // =========================================================================

    @Test
    fun `rect paint-order presentation attribute stroke parses to stroke fill markers order`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="10" height="10" paint-order="stroke"/></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(value = result.doc.root.children[0]).style
            assertEquals(
                expected = persistentListOf(PaintOrderSlot.STROKE, PaintOrderSlot.FILL, PaintOrderSlot.MARKERS),
                actual = style.paintOrder,
                message =
                    "presentation attribute paint-order=\"stroke\" must parse to [STROKE, FILL, MARKERS]; " +
                        "got ${style.paintOrder}",
            )
        }

    // =========================================================================
    // End-to-end: style="" attribute path
    // =========================================================================

    @Test
    fun `rect paint-order in style attribute stroke parses to stroke fill markers order`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="10" height="10" style="paint-order:stroke"/></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(value = result.doc.root.children[0]).style
            assertEquals(
                expected = persistentListOf(PaintOrderSlot.STROKE, PaintOrderSlot.FILL, PaintOrderSlot.MARKERS),
                actual = style.paintOrder,
                message =
                    "style=\"paint-order:stroke\" must parse to [STROKE, FILL, MARKERS]; " +
                        "got ${style.paintOrder}",
            )
        }
}
