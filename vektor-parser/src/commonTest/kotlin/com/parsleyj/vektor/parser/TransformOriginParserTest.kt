package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.style.OriginComponent
import com.parsleyj.vektor.document.style.TransformOrigin
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgTransformOrigin
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Parser tests for `transform-origin` attribute coercion.
 *
 * Covers:
 * - Pure coercion via [parseSvgTransformOrigin] (unit level): 1/2/3-component
 *   forms, lengths, percentages, keywords, keyword-order independence, error
 *   cases.
 * - End-to-end round-trip through [parse] for presentation attribute and
 *   `style=""` override.
 */
class TransformOriginParserTest {
    // =========================================================================
    // Helper: unwrap OriginComponent variants without !!
    // =========================================================================

    @Test
    fun `single length px parses to Len x and center y`() {
        // "100px" → one-value form: x = Len(100px), y = Percent(0.5) (center default)
        val result = parseSvgTransformOrigin(raw = "100px")
        val to = result.let(block = ::assertNotNull)
        assertLen(
            component = to.x,
            expectedValue = 100f,
            expectedUnit = LengthUnit.PX,
            message = "x must be Len(100px); got ${to.x}",
        )
        assertPercent(
            component = to.y,
            expectedFraction = 0.5f,
            message = "y must default to Percent(0.5) for a single-value x form; got ${to.y}",
        )
    }

    @Test
    fun `two lengths parse to x then y`() {
        // "30px 40px" → x = Len(30px), y = Len(40px)
        val result = parseSvgTransformOrigin(raw = "30px 40px")
        val to = result.let(block = ::assertNotNull)
        assertLen(
            component = to.x,
            expectedValue = 30f,
            expectedUnit = LengthUnit.PX,
            message = "x must be Len(30px); got ${to.x}",
        )
        assertLen(
            component = to.y,
            expectedValue = 40f,
            expectedUnit = LengthUnit.PX,
            message = "y must be Len(40px); got ${to.y}",
        )
    }

    // =========================================================================
    // parseSvgTransformOrigin — pure coercion unit tests
    // =========================================================================

    @Test
    fun `percentage parses to fraction`() {
        // "50%" → one-value form: x = Percent(0.5), y = Percent(0.5) (center default)
        val result = parseSvgTransformOrigin(raw = "50%")
        val to = result.let(block = ::assertNotNull)
        assertPercent(component = to.x, expectedFraction = 0.5f, message = "x must be Percent(0.5); got ${to.x}")
        assertPercent(
            component = to.y,
            expectedFraction = 0.5f,
            message = "y must default to Percent(0.5) for a single-percentage x; got ${to.y}",
        )
    }

    @Test
    fun `keyword center parses to half on both axes`() {
        // "center" → one-value form: x = Percent(0.5), y = Percent(0.5)
        val result = parseSvgTransformOrigin(raw = "center")
        val to = result.let(block = ::assertNotNull)
        assertPercent(
            component = to.x,
            expectedFraction = 0.5f,
            message = "center → x must be Percent(0.5); got ${to.x}",
        )
        assertPercent(
            component = to.y,
            expectedFraction = 0.5f,
            message = "center → y must be Percent(0.5); got ${to.y}",
        )
    }

    @Test
    fun `keyword left top parses left to x and top to y`() {
        // "left top" → x = Percent(0), y = Percent(0)
        val result = parseSvgTransformOrigin(raw = "left top")
        val to = result.let(block = ::assertNotNull)
        assertPercent(component = to.x, expectedFraction = 0f, message = "left → x must be Percent(0); got ${to.x}")
        assertPercent(component = to.y, expectedFraction = 0f, message = "top → y must be Percent(0); got ${to.y}")
    }

    @Test
    fun `keyword top left order independent maps top to y`() {
        // "top left" — reversed order is valid: x = Percent(0), y = Percent(0)
        val result = parseSvgTransformOrigin(raw = "top left")
        val to = result.let(block = ::assertNotNull)
        assertPercent(
            component = to.x,
            expectedFraction = 0f,
            message = "left → x must be Percent(0) regardless of keyword order; got ${to.x}",
        )
        assertPercent(
            component = to.y,
            expectedFraction = 0f,
            message = "top → y must be Percent(0) regardless of keyword order; got ${to.y}",
        )
    }

    @Test
    fun `keyword right bottom parses to full extent`() {
        // "right bottom" → x = Percent(1), y = Percent(1)
        val result = parseSvgTransformOrigin(raw = "right bottom")
        val to = result.let(block = ::assertNotNull)
        assertPercent(component = to.x, expectedFraction = 1f, message = "right → x must be Percent(1); got ${to.x}")
        assertPercent(component = to.y, expectedFraction = 1f, message = "bottom → y must be Percent(1); got ${to.y}")
    }

    @Test
    fun `keyword length mixed form parses`() {
        // "25% top" → x = Percent(0.25), y = Percent(0) (top is the y keyword)
        val result = parseSvgTransformOrigin(raw = "25% top")
        val to = result.let(block = ::assertNotNull)
        assertPercent(
            component = to.x,
            expectedFraction = 0.25f,
            message = "25% → x must be Percent(0.25); got ${to.x}",
        )
        assertPercent(component = to.y, expectedFraction = 0f, message = "top → y must be Percent(0); got ${to.y}")
    }

    @Test
    fun `three components ignores z and parses x y`() {
        // "10px 20px 0" → x = Len(10px), y = Len(20px); z component ignored
        val result = parseSvgTransformOrigin(raw = "10px 20px 0")
        val to = result.let(block = ::assertNotNull)
        assertLen(
            component = to.x,
            expectedValue = 10f,
            expectedUnit = LengthUnit.PX,
            message = "x must be Len(10px); got ${to.x}",
        )
        assertLen(
            component = to.y,
            expectedValue = 20f,
            expectedUnit = LengthUnit.PX,
            message = "y must be Len(20px); got ${to.y}",
        )
    }

    @Test
    fun `invalid two x keywords returns null`() {
        // "left right" — both are x-axis keywords, so the value is invalid → null
        val result = parseSvgTransformOrigin(raw = "left right")
        assertNull(actual = result, message = "two x-axis keywords must invalidate the whole value; got $result")
    }

    @Test
    fun `empty input returns null`() {
        val result = parseSvgTransformOrigin(raw = "")
        assertNull(actual = result, message = "empty input must return null; got $result")
    }

    @Test
    fun `garbage token returns null`() {
        val result = parseSvgTransformOrigin(raw = "banana")
        assertNull(actual = result, message = "unrecognised token must return null; got $result")
    }

    @Test
    fun `transform-origin presentation attribute populates Style`() =
        runTest {
            // "center" parses to TransformOrigin(Percent(0.5), Percent(0.5))
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="80" height="80" transform-origin="center"/></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child rect; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(value = result.doc.root.children[0]).style
            val to =
                style.transformOrigin.let(block = ::assertNotNull)
            assertPercent(
                component = to.x,
                expectedFraction = 0.5f,
                message = "transform-origin=\"center\" presentation attribute must set x=Percent(0.5); got ${to.x}",
            )
            assertPercent(
                component = to.y,
                expectedFraction = 0.5f,
                message = "transform-origin=\"center\" presentation attribute must set y=Percent(0.5); got ${to.y}",
            )
        }

    @Test
    fun `transform-origin in style attribute is read`() =
        runTest {
            // style="transform-origin:50% 50%" — same semantics as presentation attribute
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="80" height="80" style="transform-origin:50% 50%"/></svg>""",
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "expected one child rect; issues: ${result.issues}",
            )
            val style = assertIs<SvgRect>(value = result.doc.root.children[0]).style
            val to =
                style.transformOrigin.let(block = ::assertNotNull)
            assertPercent(
                component = to.x,
                expectedFraction = 0.5f,
                message = "style=\"transform-origin:50% 50%\" must set x=Percent(0.5); got ${to.x}",
            )
            assertPercent(
                component = to.y,
                expectedFraction = 0.5f,
                message = "style=\"transform-origin:50% 50%\" must set y=Percent(0.5); got ${to.y}",
            )
        }

    // =========================================================================
    // Style-read parity — end-to-end via VektorParser.parse()
    // =========================================================================

    private fun assertLen(
        component: OriginComponent,
        expectedValue: Float,
        expectedUnit: LengthUnit,
        message: String,
    ) {
        assertIs<OriginComponent.Len>(value = component, message = message)
        assertEquals(
            expected = Length(value = expectedValue, unit = expectedUnit),
            actual = component.length,
            message = message,
        )
    }

    private fun assertPercent(
        component: OriginComponent,
        expectedFraction: Float,
        message: String,
    ) {
        assertIs<OriginComponent.Percent>(value = component, message = message)
        assertEquals(expected = expectedFraction, actual = component.fraction, message = message)
    }
}
