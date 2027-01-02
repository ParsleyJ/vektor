package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.style.ClipEdge
import com.parsleyj.vektor.document.style.ClipValue
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgClip
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Parser tests for the deprecated `clip` presentation property.
 *
 * Covers:
 * - Pure coercion via [parseSvgClip] (unit level): rect with comma/space
 *   separation, auto edges, auto/none keywords, malformed inputs.
 * - End-to-end round-trip through [parse]: verifies that `clip` on a
 *   presentation attribute is wired onto [SvgImage.style.clip].
 */
class ClipPropertyParseTest {
    // =========================================================================
    // parseSvgClip — pure coercion unit tests
    // =========================================================================

    @Test
    fun `rect with comma-separated offsets parses four edges`() {
        val result = parseSvgClip(raw = "rect(10,20,30,40)")
        val rect =
            assertIs<ClipValue.Rect>(
                value = result,
                message = "rect(...) with four comma-separated values must parse to ClipValue.Rect",
            )
        val top = assertIs<ClipEdge.Offset>(value = rect.top, message = "top edge must be Offset")
        assertEquals(
            expected = Length(value = 10f, unit = LengthUnit.USER),
            actual = top.length,
            message = "top length must be 10 user units",
        )
        val right = assertIs<ClipEdge.Offset>(value = rect.right, message = "right edge must be Offset")
        assertEquals(
            expected = Length(value = 20f, unit = LengthUnit.USER),
            actual = right.length,
            message = "right length must be 20 user units",
        )
        val bottom = assertIs<ClipEdge.Offset>(value = rect.bottom, message = "bottom edge must be Offset")
        assertEquals(
            expected = Length(value = 30f, unit = LengthUnit.USER),
            actual = bottom.length,
            message = "bottom length must be 30 user units",
        )
        val left = assertIs<ClipEdge.Offset>(value = rect.left, message = "left edge must be Offset")
        assertEquals(
            expected = Length(value = 40f, unit = LengthUnit.USER),
            actual = left.length,
            message = "left length must be 40 user units",
        )
    }

    @Test
    fun `rect with space-separated offsets parses`() {
        val result = parseSvgClip(raw = "rect(0px 50px 50px 0px)")
        val rect =
            assertIs<ClipValue.Rect>(
                value = result,
                message = "rect(...) with four space-separated px values must parse to ClipValue.Rect",
            )
        val top = assertIs<ClipEdge.Offset>(value = rect.top, message = "top edge must be Offset")
        assertEquals(
            expected = Length(value = 0f, unit = LengthUnit.PX),
            actual = top.length,
            message = "top must be 0px",
        )
        val right = assertIs<ClipEdge.Offset>(value = rect.right, message = "right edge must be Offset")
        assertEquals(
            expected = Length(value = 50f, unit = LengthUnit.PX),
            actual = right.length,
            message = "right must be 50px",
        )
        val bottom = assertIs<ClipEdge.Offset>(value = rect.bottom, message = "bottom edge must be Offset")
        assertEquals(
            expected = Length(value = 50f, unit = LengthUnit.PX),
            actual = bottom.length,
            message = "bottom must be 50px",
        )
        val left = assertIs<ClipEdge.Offset>(value = rect.left, message = "left edge must be Offset")
        assertEquals(
            expected = Length(value = 0f, unit = LengthUnit.PX),
            actual = left.length,
            message = "left must be 0px",
        )
    }

    @Test
    fun `rect with auto edges resolves to ClipEdge Auto`() {
        val result = parseSvgClip(raw = "rect(auto, 50px, auto, 0px)")
        val rect =
            assertIs<ClipValue.Rect>(value = result, message = "rect with auto values must parse to ClipValue.Rect")
        assertIs<ClipEdge.Auto>(value = rect.top, message = "top=auto must be ClipEdge.Auto")
        val right = assertIs<ClipEdge.Offset>(value = rect.right, message = "right=50px must be ClipEdge.Offset")
        assertEquals(expected = Length(value = 50f, unit = LengthUnit.PX), actual = right.length)
        assertIs<ClipEdge.Auto>(value = rect.bottom, message = "bottom=auto must be ClipEdge.Auto")
        val left = assertIs<ClipEdge.Offset>(value = rect.left, message = "left=0px must be ClipEdge.Offset")
        assertEquals(expected = Length(value = 0f, unit = LengthUnit.PX), actual = left.length)
    }

    @Test
    fun `clip auto keyword parses to ClipValue Auto`() {
        val result = parseSvgClip(raw = "auto")
        assertIs<ClipValue.Auto>(value = result, message = "\"auto\" keyword must parse to ClipValue.Auto; got $result")
    }

    @Test
    fun `clip none keyword parses to ClipValue Auto`() {
        val result = parseSvgClip(raw = "none")
        assertIs<ClipValue.Auto>(value = result, message = "\"none\" keyword must parse to ClipValue.Auto; got $result")
    }

    @Test
    fun `malformed rect with three args is unset`() {
        val result = parseSvgClip(raw = "rect(10,20,30)")
        assertNull(actual = result, message = "rect(...) with only 3 values must return null (unset); got $result")
    }

    @Test
    fun `non-rect garbage is unset`() {
        val result = parseSvgClip(raw = "circle(50%)")
        assertNull(actual = result, message = "a non-rect value must return null (unset); got $result")
    }

    // =========================================================================
    // End-to-end: presentation attribute wired onto SvgImage.style.clip
    // =========================================================================

    @Test
    fun `clip in a presentation attribute is wired to style`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><image href="data:x" width="10" height="10" clip="rect(0,10,10,0)"/></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child image; issues: ${result.issues}",
            )
            val image = assertIs<SvgImage>(value = result.doc.root.children[0])
            val clip = image.style.clip.let(block = ::assertNotNull)
            val rect =
                assertIs<ClipValue.Rect>(
                    value = clip,
                    message = "clip=\"rect(0,10,10,0)\" must parse to ClipValue.Rect on Style.clip",
                )
            val top = assertIs<ClipEdge.Offset>(value = rect.top)
            assertEquals(
                expected = Length(value = 0f, unit = LengthUnit.USER),
                actual = top.length,
                message = "top offset must be 0",
            )
            val right = assertIs<ClipEdge.Offset>(value = rect.right)
            assertEquals(
                expected = Length(value = 10f, unit = LengthUnit.USER),
                actual = right.length,
                message = "right offset must be 10",
            )
            val bottom = assertIs<ClipEdge.Offset>(value = rect.bottom)
            assertEquals(
                expected = Length(value = 10f, unit = LengthUnit.USER),
                actual = bottom.length,
                message = "bottom offset must be 10",
            )
            val left = assertIs<ClipEdge.Offset>(value = rect.left)
            assertEquals(
                expected = Length(value = 0f, unit = LengthUnit.USER),
                actual = left.length,
                message = "left offset must be 0",
            )
        }
}
