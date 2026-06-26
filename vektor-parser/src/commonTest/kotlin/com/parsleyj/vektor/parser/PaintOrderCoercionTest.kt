package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.style.PaintOrderSlot
import com.parsleyj.vektor.parse
import com.parsleyj.vektor.parser.internal.parseSvgPaintOrder
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Parser tests for `paint-order` coercion (PAI-6).
 *
 * Covers:
 * - Pure coercion via [parseSvgPaintOrder] (unit level).
 * - End-to-end round-trip through [parse] for presentation attribute
 *   and `style=""` override.
 *
 * RED until issue #180 GREEN implements the real [parseSvgPaintOrder].
 * The stub always returns `null`, so every test that asserts a non-null
 * value will fail for the right reason ("expected [..] but got null").
 * The end-to-end tests fail because the parsed `SvgRect.style.paintOrder`
 * stays `null` instead of the expected permutation.
 */
class PaintOrderCoercionTest {
    // =========================================================================
    // parseSvgPaintOrder — keyword coercion unit tests
    // =========================================================================

    @Test
    fun `normal returns canonical fill stroke markers order`() {
        val result = parseSvgPaintOrder("normal")
        assertEquals(
            persistentListOf(PaintOrderSlot.FILL, PaintOrderSlot.STROKE, PaintOrderSlot.MARKERS),
            result,
            "\"normal\" must coerce to [FILL, STROKE, MARKERS]; got $result",
        )
    }

    @Test
    fun `stroke fill completes omitted markers canonically`() {
        val result = parseSvgPaintOrder("stroke fill")
        assertEquals(
            persistentListOf(PaintOrderSlot.STROKE, PaintOrderSlot.FILL, PaintOrderSlot.MARKERS),
            result,
            "\"stroke fill\" must complete to [STROKE, FILL, MARKERS] (MARKERS appended); got $result",
        )
    }

    @Test
    fun `stroke alone appends fill then markers canonically`() {
        val result = parseSvgPaintOrder("stroke")
        assertEquals(
            persistentListOf(PaintOrderSlot.STROKE, PaintOrderSlot.FILL, PaintOrderSlot.MARKERS),
            result,
            "\"stroke\" alone must expand to [STROKE, FILL, MARKERS]; got $result",
        )
    }

    @Test
    fun `fill markers stroke explicit three tokens preserved`() {
        val result = parseSvgPaintOrder("fill markers stroke")
        assertEquals(
            persistentListOf(PaintOrderSlot.FILL, PaintOrderSlot.MARKERS, PaintOrderSlot.STROKE),
            result,
            "\"fill markers stroke\" must map to [FILL, MARKERS, STROKE]; got $result",
        )
    }

    @Test
    fun `markers alone appends fill then stroke`() {
        val result = parseSvgPaintOrder("markers")
        assertEquals(
            persistentListOf(PaintOrderSlot.MARKERS, PaintOrderSlot.FILL, PaintOrderSlot.STROKE),
            result,
            "\"markers\" alone must expand to [MARKERS, FILL, STROKE]; got $result",
        )
    }

    // =========================================================================
    // parseSvgPaintOrder — reject / invalid cases
    // =========================================================================

    @Test
    fun `duplicate stroke stroke yields null`() {
        val result = parseSvgPaintOrder("stroke stroke")
        assertNull(
            result,
            "\"stroke stroke\" contains a duplicate slot and must return null (CSS invalid); got $result",
        )
    }

    @Test
    fun `garbage keyword yields null`() {
        val result = parseSvgPaintOrder("bogus")
        assertNull(
            result,
            "\"bogus\" is not a valid paint-order keyword and must return null; got $result",
        )
    }

    @Test
    fun `stroke then trailing garbage yields null`() {
        val result = parseSvgPaintOrder("stroke bogus")
        assertNull(
            result,
            "\"stroke bogus\" contains an unknown keyword and must return null; got $result",
        )
    }

    @Test
    fun `uppercase STROKE FILL is case insensitive`() {
        val result = parseSvgPaintOrder("STROKE FILL")
        assertEquals(
            persistentListOf(PaintOrderSlot.STROKE, PaintOrderSlot.FILL, PaintOrderSlot.MARKERS),
            result,
            "\"STROKE FILL\" must be treated case-insensitively; got $result",
        )
    }

    @Test
    fun `blank yields null`() {
        val result = parseSvgPaintOrder("")
        assertNull(
            result,
            "empty string must return null (unset/inherit handled by cascade); got $result",
        )
    }

    // =========================================================================
    // End-to-end: presentation attribute path
    // =========================================================================

    @Test
    fun `rect paint-order presentation attribute stroke parses to stroke fill markers order`() =
        runTest {
            val result =
                parse(
                    """<svg><rect width="10" height="10" paint-order="stroke"/></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(result.doc.root.children[0]).style
            assertEquals(
                persistentListOf(PaintOrderSlot.STROKE, PaintOrderSlot.FILL, PaintOrderSlot.MARKERS),
                style.paintOrder,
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
                parse(
                    """<svg><rect width="10" height="10" style="paint-order:stroke"/></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(result.doc.root.children[0]).style
            assertEquals(
                persistentListOf(PaintOrderSlot.STROKE, PaintOrderSlot.FILL, PaintOrderSlot.MARKERS),
                style.paintOrder,
                "style=\"paint-order:stroke\" must parse to [STROKE, FILL, MARKERS]; " +
                    "got ${style.paintOrder}",
            )
        }
}
