package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.style.OriginComponent
import com.parsleyj.vektor.core.style.TransformOrigin
import com.parsleyj.vektor.parse
import com.parsleyj.vektor.parser.internal.parseSvgTransformOrigin
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Parser tests for `transform-origin` attribute coercion (STR-5 #182).
 *
 * Covers:
 * - Pure coercion via [parseSvgTransformOrigin] (unit level): 1/2/3-component
 *   forms, lengths, percentages, keywords, keyword-order independence, error
 *   cases.
 * - End-to-end round-trip through [parse] for presentation attribute and
 *   `style=""` override.
 *
 * ALL pure-coercion tests RED: [parseSvgTransformOrigin] is a stub that
 * returns `null`. The end-to-end tests are also RED because the stub makes
 * the parser produce `null` for every `transform-origin` input.
 */
class TransformOriginParserTest {
    // =========================================================================
    // Helper: unwrap OriginComponent variants without !!
    // =========================================================================

    private fun assertLen(
        component: OriginComponent,
        expectedValue: Float,
        expectedUnit: LengthUnit,
        message: String,
    ) {
        assertIs<OriginComponent.Len>(component, message)
        assertEquals(Length(expectedValue, expectedUnit), component.length, message)
    }

    private fun assertPercent(
        component: OriginComponent,
        expectedFraction: Float,
        message: String,
    ) {
        assertIs<OriginComponent.Percent>(component, message)
        assertEquals(expectedFraction, component.fraction, message)
    }

    // =========================================================================
    // parseSvgTransformOrigin — pure coercion unit tests
    // =========================================================================

    @Test
    fun `single length px parses to Len x and center y`() {
        // "100px" → one-value form: x = Len(100px), y = Percent(0.5) (center default)
        val result = parseSvgTransformOrigin("100px")
        val to = result.let(::assertNotNull)
        assertLen(to.x, 100f, LengthUnit.PX, "x must be Len(100px); got ${to.x}")
        assertPercent(to.y, 0.5f, "y must default to Percent(0.5) for a single-value x form; got ${to.y}")
    }

    @Test
    fun `two lengths parse to x then y`() {
        // "30px 40px" → x = Len(30px), y = Len(40px)
        val result = parseSvgTransformOrigin("30px 40px")
        val to = result.let(::assertNotNull)
        assertLen(to.x, 30f, LengthUnit.PX, "x must be Len(30px); got ${to.x}")
        assertLen(to.y, 40f, LengthUnit.PX, "y must be Len(40px); got ${to.y}")
    }

    @Test
    fun `percentage parses to fraction`() {
        // "50%" → one-value form: x = Percent(0.5), y = Percent(0.5) (center default)
        val result = parseSvgTransformOrigin("50%")
        val to = result.let(::assertNotNull)
        assertPercent(to.x, 0.5f, "x must be Percent(0.5); got ${to.x}")
        assertPercent(to.y, 0.5f, "y must default to Percent(0.5) for a single-percentage x; got ${to.y}")
    }

    @Test
    fun `keyword center parses to half on both axes`() {
        // "center" → one-value form: x = Percent(0.5), y = Percent(0.5)
        val result = parseSvgTransformOrigin("center")
        val to = result.let(::assertNotNull)
        assertPercent(to.x, 0.5f, "center → x must be Percent(0.5); got ${to.x}")
        assertPercent(to.y, 0.5f, "center → y must be Percent(0.5); got ${to.y}")
    }

    @Test
    fun `keyword left top parses left to x and top to y`() {
        // "left top" → x = Percent(0), y = Percent(0)
        val result = parseSvgTransformOrigin("left top")
        val to = result.let(::assertNotNull)
        assertPercent(to.x, 0f, "left → x must be Percent(0); got ${to.x}")
        assertPercent(to.y, 0f, "top → y must be Percent(0); got ${to.y}")
    }

    @Test
    fun `keyword top left order independent maps top to y`() {
        // "top left" — reversed order is valid: x = Percent(0), y = Percent(0)
        val result = parseSvgTransformOrigin("top left")
        val to = result.let(::assertNotNull)
        assertPercent(to.x, 0f, "left → x must be Percent(0) regardless of keyword order; got ${to.x}")
        assertPercent(to.y, 0f, "top → y must be Percent(0) regardless of keyword order; got ${to.y}")
    }

    @Test
    fun `keyword right bottom parses to full extent`() {
        // "right bottom" → x = Percent(1), y = Percent(1)
        val result = parseSvgTransformOrigin("right bottom")
        val to = result.let(::assertNotNull)
        assertPercent(to.x, 1f, "right → x must be Percent(1); got ${to.x}")
        assertPercent(to.y, 1f, "bottom → y must be Percent(1); got ${to.y}")
    }

    @Test
    fun `keyword length mixed form parses`() {
        // "25% top" → x = Percent(0.25), y = Percent(0) (top is the y keyword)
        val result = parseSvgTransformOrigin("25% top")
        val to = result.let(::assertNotNull)
        assertPercent(to.x, 0.25f, "25% → x must be Percent(0.25); got ${to.x}")
        assertPercent(to.y, 0f, "top → y must be Percent(0); got ${to.y}")
    }

    @Test
    fun `three components ignores z and parses x y`() {
        // "10px 20px 0" → x = Len(10px), y = Len(20px); z component ignored
        val result = parseSvgTransformOrigin("10px 20px 0")
        val to = result.let(::assertNotNull)
        assertLen(to.x, 10f, LengthUnit.PX, "x must be Len(10px); got ${to.x}")
        assertLen(to.y, 20f, LengthUnit.PX, "y must be Len(20px); got ${to.y}")
    }

    @Test
    fun `invalid two x keywords returns null`() {
        // "left right" — both are x-axis keywords, so the value is invalid → null
        val result = parseSvgTransformOrigin("left right")
        assertNull(result, "two x-axis keywords must invalidate the whole value; got $result")
    }

    @Test
    fun `empty input returns null`() {
        val result = parseSvgTransformOrigin("")
        assertNull(result, "empty input must return null; got $result")
    }

    @Test
    fun `garbage token returns null`() {
        val result = parseSvgTransformOrigin("banana")
        assertNull(result, "unrecognised token must return null; got $result")
    }

    // =========================================================================
    // Style-read parity — end-to-end via parse()
    // =========================================================================

    @Test
    fun `transform-origin presentation attribute populates Style`() =
        runTest {
            // "center" parses to TransformOrigin(Percent(0.5), Percent(0.5))
            val result =
                parse(
                    """<svg><rect width="80" height="80" transform-origin="center"/></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child rect; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(result.doc.root.children[0]).style
            val to =
                style.transformOrigin.let(::assertNotNull)
            assertPercent(to.x, 0.5f, "transform-origin=\"center\" presentation attribute must set x=Percent(0.5); got ${to.x}")
            assertPercent(to.y, 0.5f, "transform-origin=\"center\" presentation attribute must set y=Percent(0.5); got ${to.y}")
        }

    @Test
    fun `transform-origin in style attribute is read`() =
        runTest {
            // style="transform-origin:50% 50%" — same semantics as presentation attribute
            val result =
                parse(
                    """<svg><rect width="80" height="80" style="transform-origin:50% 50%"/></svg>""",
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "expected one child rect; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(result.doc.root.children[0]).style
            val to =
                style.transformOrigin.let(::assertNotNull)
            assertPercent(to.x, 0.5f, "style=\"transform-origin:50% 50%\" must set x=Percent(0.5); got ${to.x}")
            assertPercent(to.y, 0.5f, "style=\"transform-origin:50% 50%\" must set y=Percent(0.5); got ${to.y}")
        }
}
