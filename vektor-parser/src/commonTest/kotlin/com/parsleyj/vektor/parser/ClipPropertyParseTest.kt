package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.style.ClipEdge
import com.parsleyj.vektor.core.style.ClipValue
import com.parsleyj.vektor.parse
import com.parsleyj.vektor.parser.internal.parseSvgClip
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Parser tests for the deprecated `clip` presentation property (MSK-3 #169).
 *
 * Covers:
 * - Pure coercion via [parseSvgClip] (unit level): rect with comma/space
 *   separation, auto edges, auto/none keywords, malformed inputs.
 * - End-to-end round-trip through [parse]: verifies that `clip` on a
 *   presentation attribute is wired onto [SvgImage.style.clip].
 *
 * All pure-coercion tests FAIL because [parseSvgClip] throws TODO.
 * The end-to-end test also FAILS because there is no `styleProp("clip",…)`
 * entry in [StyleAttributeReader.styleHandlers] yet.
 */
class ClipPropertyParseTest {
    // =========================================================================
    // parseSvgClip — pure coercion unit tests
    // (ALL RED: parseSvgClip throws TODO)
    // =========================================================================

    @Test
    fun `rect with comma-separated offsets parses four edges`() {
        val result = parseSvgClip("rect(10,20,30,40)")
        val rect = assertIs<ClipValue.Rect>(result, "rect(...) with four comma-separated values must parse to ClipValue.Rect")
        val top = assertIs<ClipEdge.Offset>(rect.top, "top edge must be Offset")
        assertEquals(Length(10f, LengthUnit.USER), top.length, "top length must be 10 user units")
        val right = assertIs<ClipEdge.Offset>(rect.right, "right edge must be Offset")
        assertEquals(Length(20f, LengthUnit.USER), right.length, "right length must be 20 user units")
        val bottom = assertIs<ClipEdge.Offset>(rect.bottom, "bottom edge must be Offset")
        assertEquals(Length(30f, LengthUnit.USER), bottom.length, "bottom length must be 30 user units")
        val left = assertIs<ClipEdge.Offset>(rect.left, "left edge must be Offset")
        assertEquals(Length(40f, LengthUnit.USER), left.length, "left length must be 40 user units")
    }

    @Test
    fun `rect with space-separated offsets parses`() {
        val result = parseSvgClip("rect(0px 50px 50px 0px)")
        val rect = assertIs<ClipValue.Rect>(result, "rect(...) with four space-separated px values must parse to ClipValue.Rect")
        val top = assertIs<ClipEdge.Offset>(rect.top, "top edge must be Offset")
        assertEquals(Length(0f, LengthUnit.PX), top.length, "top must be 0px")
        val right = assertIs<ClipEdge.Offset>(rect.right, "right edge must be Offset")
        assertEquals(Length(50f, LengthUnit.PX), right.length, "right must be 50px")
        val bottom = assertIs<ClipEdge.Offset>(rect.bottom, "bottom edge must be Offset")
        assertEquals(Length(50f, LengthUnit.PX), bottom.length, "bottom must be 50px")
        val left = assertIs<ClipEdge.Offset>(rect.left, "left edge must be Offset")
        assertEquals(Length(0f, LengthUnit.PX), left.length, "left must be 0px")
    }

    @Test
    fun `rect with auto edges resolves to ClipEdge Auto`() {
        val result = parseSvgClip("rect(auto, 50px, auto, 0px)")
        val rect = assertIs<ClipValue.Rect>(result, "rect with auto values must parse to ClipValue.Rect")
        assertIs<ClipEdge.Auto>(rect.top, "top=auto must be ClipEdge.Auto")
        val right = assertIs<ClipEdge.Offset>(rect.right, "right=50px must be ClipEdge.Offset")
        assertEquals(Length(50f, LengthUnit.PX), right.length)
        assertIs<ClipEdge.Auto>(rect.bottom, "bottom=auto must be ClipEdge.Auto")
        val left = assertIs<ClipEdge.Offset>(rect.left, "left=0px must be ClipEdge.Offset")
        assertEquals(Length(0f, LengthUnit.PX), left.length)
    }

    @Test
    fun `clip auto keyword parses to ClipValue Auto`() {
        val result = parseSvgClip("auto")
        assertIs<ClipValue.Auto>(result, "\"auto\" keyword must parse to ClipValue.Auto; got $result")
    }

    @Test
    fun `clip none keyword parses to ClipValue Auto`() {
        val result = parseSvgClip("none")
        assertIs<ClipValue.Auto>(result, "\"none\" keyword must parse to ClipValue.Auto; got $result")
    }

    @Test
    fun `malformed rect with three args is unset`() {
        val result = parseSvgClip("rect(10,20,30)")
        assertNull(result, "rect(...) with only 3 values must return null (unset); got $result")
    }

    @Test
    fun `non-rect garbage is unset`() {
        val result = parseSvgClip("circle(50%)")
        assertNull(result, "a non-rect value must return null (unset); got $result")
    }

    // =========================================================================
    // End-to-end: presentation attribute wired onto SvgImage.style.clip
    // (RED: no styleProp("clip",…) in StyleAttributeReader.styleHandlers yet)
    // =========================================================================

    @Test
    fun `clip in a presentation attribute is wired to style`() =
        runTest {
            val result = parse("""<svg><image href="data:x" width="10" height="10" clip="rect(0,10,10,0)"/></svg>""")
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child image; issues: ${result.issues}",
            )
            val image = assertIs<SvgImage>(result.doc.root.children[0])
            val clip = image.style.clip.let(::assertNotNull)
            val rect = assertIs<ClipValue.Rect>(clip, "clip=\"rect(0,10,10,0)\" must parse to ClipValue.Rect on Style.clip")
            val top = assertIs<ClipEdge.Offset>(rect.top)
            assertEquals(Length(0f, LengthUnit.USER), top.length, "top offset must be 0")
            val right = assertIs<ClipEdge.Offset>(rect.right)
            assertEquals(Length(10f, LengthUnit.USER), right.length, "right offset must be 10")
            val bottom = assertIs<ClipEdge.Offset>(rect.bottom)
            assertEquals(Length(10f, LengthUnit.USER), bottom.length, "bottom offset must be 10")
            val left = assertIs<ClipEdge.Offset>(rect.left)
            assertEquals(Length(0f, LengthUnit.USER), left.length, "left offset must be 0")
        }
}
