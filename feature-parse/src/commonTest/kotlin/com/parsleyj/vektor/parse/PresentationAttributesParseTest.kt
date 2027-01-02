package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.StrokeLineCap
import com.parsleyj.vektor.document.style.StrokeLineJoin
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * End-to-end tests for the full 13-property presentation-attribute surface
 * and the `style=""` override cascade, exercised through the public [parse]
 * function.
 *
 * All tests parse a minimal `<svg>` wrapper around a single shape so
 * the assertion machinery can stay focused on the Style fields.
 */
class PresentationAttributesParseTest {
    /** @covers SVG11.6.3.01, SVG11.6.4.01, SVG11.6.4.02 */
    @Test
    fun `all 13 presentation attributes on a rect are parsed into correct Style fields`() =
        runTest {
            val style =
                parseRectStyle(
                    svgBody = """<rect width="1" height="1"
               stroke="blue"
               stroke-width="3"
               stroke-linecap="round"
               stroke-linejoin="bevel"
               stroke-miterlimit="2"
               stroke-dasharray="4 2"
               stroke-dashoffset="1"
               fill-opacity="0.5"
               stroke-opacity="0.6"
               opacity="0.7"
               fill-rule="evenodd"
               color="green"
               fill="red"
            />""",
                )

            // fill
            assertIs<Paint.Solid>(value = style.fill)
            // stroke
            assertIs<Paint.Solid>(value = style.stroke)
            // stroke-width
            assertEquals(expected = 3f, actual = style.strokeWidth)
            // stroke-linecap
            assertEquals(expected = StrokeLineCap.Round, actual = style.strokeLineCap)
            // stroke-linejoin
            assertEquals(expected = StrokeLineJoin.Bevel, actual = style.strokeLineJoin)
            // stroke-miterlimit
            assertEquals(expected = 2f, actual = style.strokeMiterLimit)
            // stroke-dasharray
            assertEquals(expected = persistentListOf(4f, 2f), actual = style.strokeDashArray)
            // stroke-dashoffset
            assertEquals(expected = 1f, actual = style.strokeDashOffset)
            // fill-opacity
            assertEquals(expected = 0.5f, actual = style.fillOpacity)
            // stroke-opacity
            assertEquals(expected = 0.6f, actual = style.strokeOpacity)
            // opacity
            assertEquals(expected = 0.7f, actual = style.opacity)
            // fill-rule
            assertEquals(expected = FillRule.EvenOdd, actual = style.fillRule)
            // color
            assertNotNull(actual = style.color)
        }

    /** @covers SVG11.6.4.05 */
    @Test
    fun `style attribute fill overrides presentation attribute fill`() =
        runTest {
            // The CSS cascade: a style-attribute declaration outranks a
            // presentation attribute on the same property.
            val style = parseCircleStyle(svgBody = """<circle r="1" fill="red" style="fill: blue"/>""")
            val fill = style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            // The color must be blue (0, 0, 1) not red (1, 0, 0).
            assertEquals(expected = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f), actual = fill.color)
        }

    // =========================================================================
    // Full presentation-attribute round-trip
    // =========================================================================

    @Test
    fun `last declaration in a style attribute wins for duplicate properties`() =
        runTest {
            val style = parseCircleStyle(svgBody = """<circle r="1" style="fill: red; fill: blue"/>""")
            val fill = style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f), actual = fill.color)
        }

    // =========================================================================
    // style="" attribute overrides presentation attributes
    // =========================================================================

    /** @covers SVG11.6.6.03 */
    @Test
    fun `multiple distinct declarations in style attribute are all applied`() =
        runTest {
            val style =
                parseCircleStyle(
                    svgBody = """<circle r="1" style="fill: red; stroke-width: 5; opacity: 0.8"/>""",
                )
            assertIs<Paint.Solid>(value = style.fill)
            assertEquals(expected = 5f, actual = style.strokeWidth)
            assertEquals(expected = 0.8f, actual = style.opacity)
        }

    @Test
    fun `unknown property in style attribute records a warning and leaves other props intact`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><circle r="1" style="foo: bar; fill: blue"/></svg>""")
            val circle = result.doc.root.children[0] as SvgCircle
            // Unknown "foo" must warn.
            assertTrue(
                actual = result.issues.any { it.severity == Severity.Warning },
                message = "expected a warning for unknown property 'foo'; issues: ${result.issues}",
            )
            // Known "fill: blue" must still be applied.
            val fill = circle.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f), actual = fill.color)
        }

    @Test
    fun `fill inherit as presentation attribute leaves fill unset`() =
        runTest {
            val style = parseCircleStyle(svgBody = """<circle r="1" fill="inherit"/>""")
            // 'inherit' is the lowercase keyword; it maps to null so the cascade applies.
            assertNull(actual = style.fill)
        }

    // =========================================================================
    // Unknown property in style attribute
    // =========================================================================

    @Test
    fun `stroke inherit in style declaration leaves stroke unset`() =
        runTest {
            val style = parseCircleStyle(svgBody = """<circle r="1" style="stroke: inherit"/>""")
            assertNull(actual = style.stroke)
        }

    // =========================================================================
    // inherit keyword
    // =========================================================================

    @Test
    fun `Inherit with capital I is the inherit keyword`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><circle r="1" fill="Inherit"/></svg>""")
            assertEquals(expected = emptyList(), actual = result.issues)
            assertNull(actual = assertIs<SvgCircle>(value = result.doc.root.children[0]).style.fill)
        }

    @Test
    fun `url with fallback in fill attribute captures the fallback paint`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><rect width="1" height="1" fill="url(#g) red"/></svg>""")
            val rect = result.doc.root.children[0] as SvgRect
            val fill = rect.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Ref>(value = fill)
            assertEquals(expected = "g", actual = fill.id)
            // The trailing fallback color is captured (honored at paint resolution
            // when the server paints nothing), not dropped with a warning.
            assertIs<Paint.Solid>(value = fill.fallback)
            assertTrue(
                actual = result.issues.none { it.severity == Severity.Warning },
                message = "no fallback warning expected now that fallbacks are honored; issues: ${result.issues}",
            )
        }

    @Test
    fun `stroke-width in percent records a warning and leaves strokeWidth unset`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><circle r="1" stroke-width="2%"/></svg>""")
            assertTrue(
                actual = result.issues.any { it.severity == Severity.Warning },
                message = "expected a warning for unsupported unit '%'; issues: ${result.issues}",
            )
            val circle = result.doc.root.children[0] as SvgCircle
            assertNull(actual = circle.style.strokeWidth)
        }

    // =========================================================================
    // url() paint-server fallback
    // =========================================================================

    @Test
    fun `stroke-dasharray with negative element records a warning and leaves it unset`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><circle r="1" stroke-dasharray="4 -2"/></svg>""")
            assertTrue(
                actual = result.issues.any { it.severity == Severity.Warning },
                message = "expected a warning for negative dash value; issues: ${result.issues}",
            )
            val circle = result.doc.root.children[0] as SvgCircle
            assertNull(actual = circle.style.strokeDashArray)
        }

    // =========================================================================
    // Bad-unit / bad-value warnings
    // =========================================================================

    @Test
    fun `absent presentation attributes leave all Style fields null`() =
        runTest {
            // A bare circle with no style attributes at all must have all fields null.
            val style = parseCircleStyle(svgBody = """<circle cx="0" cy="0" r="1"/>""")
            assertNull(actual = style.fill)
            assertNull(actual = style.stroke)
            assertNull(actual = style.strokeWidth)
            assertNull(actual = style.strokeLineCap)
            assertNull(actual = style.strokeLineJoin)
            assertNull(actual = style.strokeMiterLimit)
            assertNull(actual = style.strokeDashArray)
            assertNull(actual = style.strokeDashOffset)
            assertNull(actual = style.fillOpacity)
            assertNull(actual = style.strokeOpacity)
            assertNull(actual = style.opacity)
            assertNull(actual = style.fillRule)
            assertNull(actual = style.color)
        }

    @Test
    fun `fill red named color still parses correctly`() =
        runTest {
            val style = parseCircleStyle(svgBody = """<circle r="1" fill="red"/>""")
            val fill = style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f), actual = fill.color)
        }

    // =========================================================================
    // Absent attributes stay unset — regression guard
    // =========================================================================

    @Test
    fun `fill none still parses to Paint None`() =
        runTest {
            val style = parseCircleStyle(svgBody = """<circle r="1" fill="none"/>""")
            assertEquals(expected = Paint.None, actual = style.fill)
        }

    // =========================================================================
    // Smoke: pre-existing fill forms still work after wiring the new readers
    // =========================================================================

    @Test
    fun `fill currentColor still parses to Paint CurrentColor`() =
        runTest {
            val style = parseCircleStyle(svgBody = """<circle r="1" fill="currentColor"/>""")
            assertEquals(expected = Paint.CurrentColor, actual = style.fill)
        }

    @Test
    fun `absent fill still leaves fill as null`() =
        runTest {
            val style = parseCircleStyle(svgBody = """<circle r="1"/>""")
            assertNull(actual = style.fill)
        }

    @Test
    fun `root svg presentation attributes are parsed onto the root style`() =
        runTest {
            // Pins the parseSvg ordering fix: root attributes must be read
            // while the START event is still current (before children advance
            // the pull cursor) or they are silently dropped — the cascade's
            // inheritance source would vanish.
            val result =
                VektorParser.parse(
                    xml = """<svg fill="red" color="#0000ff" stroke-width="2"><circle r="1"/></svg>""",
                )
            val rootStyle = result.doc.root.style
            assertEquals(
                expected = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)),
                actual = rootStyle.fill,
            )
            assertEquals(expected = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f), actual = rootStyle.color)
            assertEquals(expected = 2f, actual = rootStyle.strokeWidth)
        }

    private suspend fun parseCircleStyle(svgBody: String): com.parsleyj.vektor.document.style.Style {
        val result = VektorParser.parse(xml = "<svg>$svgBody</svg>")
        assertEquals(
            expected = 1,
            actual = result.doc.root.children.size,
            message = "expected one child; issues: ${result.issues}",
        )
        return (result.doc.root.children[0] as SvgCircle).style
    }

    private suspend fun parseRectStyle(svgBody: String): com.parsleyj.vektor.document.style.Style {
        val result = VektorParser.parse(xml = "<svg>$svgBody</svg>")
        assertEquals(
            expected = 1,
            actual = result.doc.root.children.size,
            message = "expected one child; issues: ${result.issues}",
        )
        return (result.doc.root.children[0] as SvgRect).style
    }
}
