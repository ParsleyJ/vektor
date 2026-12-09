package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.StrokeLineCap
import com.parsleyj.vektor.core.style.StrokeLineJoin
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
                    """<rect width="1" height="1"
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
            assertIs<Paint.Solid>(style.fill)
            // stroke
            assertIs<Paint.Solid>(style.stroke)
            // stroke-width
            assertEquals(3f, style.strokeWidth)
            // stroke-linecap
            assertEquals(StrokeLineCap.Round, style.strokeLineCap)
            // stroke-linejoin
            assertEquals(StrokeLineJoin.Bevel, style.strokeLineJoin)
            // stroke-miterlimit
            assertEquals(2f, style.strokeMiterLimit)
            // stroke-dasharray
            assertEquals(persistentListOf(4f, 2f), style.strokeDashArray)
            // stroke-dashoffset
            assertEquals(1f, style.strokeDashOffset)
            // fill-opacity
            assertEquals(0.5f, style.fillOpacity)
            // stroke-opacity
            assertEquals(0.6f, style.strokeOpacity)
            // opacity
            assertEquals(0.7f, style.opacity)
            // fill-rule
            assertEquals(FillRule.EvenOdd, style.fillRule)
            // color
            assertNotNull(style.color)
        }

    /** @covers SVG11.6.4.05 */
    @Test
    fun `style attribute fill overrides presentation attribute fill`() =
        runTest {
            // The CSS cascade: a style-attribute declaration outranks a
            // presentation attribute on the same property.
            val style = parseCircleStyle("""<circle r="1" fill="red" style="fill: blue"/>""")
            val fill = style.fill.let(::assertNotNull)
            assertIs<Paint.Solid>(fill)
            // The color must be blue (0, 0, 1) not red (1, 0, 0).
            assertEquals(Color.Resolved(0f, 0f, 1f, 1f), fill.color)
        }

    // =========================================================================
    // Full presentation-attribute round-trip
    // =========================================================================

    @Test
    fun `last declaration in a style attribute wins for duplicate properties`() =
        runTest {
            val style = parseCircleStyle("""<circle r="1" style="fill: red; fill: blue"/>""")
            val fill = style.fill.let(::assertNotNull)
            assertIs<Paint.Solid>(fill)
            assertEquals(Color.Resolved(0f, 0f, 1f, 1f), fill.color)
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
                    """<circle r="1" style="fill: red; stroke-width: 5; opacity: 0.8"/>""",
                )
            assertIs<Paint.Solid>(style.fill)
            assertEquals(5f, style.strokeWidth)
            assertEquals(0.8f, style.opacity)
        }

    @Test
    fun `unknown property in style attribute records a warning and leaves other props intact`() =
        runTest {
            val result = VektorParser.parse("""<svg><circle r="1" style="foo: bar; fill: blue"/></svg>""")
            val circle = result.doc.root.children[0] as SvgCircle
            // Unknown "foo" must warn.
            assertTrue(
                result.issues.any { it.severity == Severity.Warning },
                "expected a warning for unknown property 'foo'; issues: ${result.issues}",
            )
            // Known "fill: blue" must still be applied.
            val fill = circle.style.fill.let(::assertNotNull)
            assertIs<Paint.Solid>(fill)
            assertEquals(Color.Resolved(0f, 0f, 1f, 1f), fill.color)
        }

    @Test
    fun `fill inherit as presentation attribute leaves fill unset`() =
        runTest {
            val style = parseCircleStyle("""<circle r="1" fill="inherit"/>""")
            // 'inherit' is the lowercase keyword; it maps to null so the cascade applies.
            assertNull(style.fill)
        }

    // =========================================================================
    // Unknown property in style attribute
    // =========================================================================

    @Test
    fun `stroke inherit in style declaration leaves stroke unset`() =
        runTest {
            val style = parseCircleStyle("""<circle r="1" style="stroke: inherit"/>""")
            assertNull(style.stroke)
        }

    // =========================================================================
    // inherit keyword
    // =========================================================================

    @Test
    fun `Inherit with capital I is not the inherit keyword and warns`() =
        runTest {
            // 'inherit' is case-sensitive; 'Inherit' is an unknown paint value.
            val result = VektorParser.parse("""<svg><circle r="1" fill="Inherit"/></svg>""")
            assertTrue(
                result.issues.any { it.severity == Severity.Warning },
                "expected a warning for unrecognised value 'Inherit'; issues: ${result.issues}",
            )
            val circle = result.doc.root.children[0] as SvgCircle
            // Not null because 'Inherit' is not the inherit keyword; instead it
            // fails to parse as a paint, so fill stays unset (null via warning path).
            assertNull(circle.style.fill)
        }

    @Test
    fun `url with fallback in fill attribute captures the fallback paint`() =
        runTest {
            val result = VektorParser.parse("""<svg><rect width="1" height="1" fill="url(#g) red"/></svg>""")
            val rect = result.doc.root.children[0] as SvgRect
            val fill = rect.style.fill.let(::assertNotNull)
            assertIs<Paint.Ref>(fill)
            assertEquals("g", fill.id)
            // The trailing fallback color is captured (honored at paint resolution
            // when the server paints nothing), not dropped with a warning.
            assertIs<Paint.Solid>(fill.fallback)
            assertTrue(
                result.issues.none { it.severity == Severity.Warning },
                "no fallback warning expected now that fallbacks are honored; issues: ${result.issues}",
            )
        }

    @Test
    fun `stroke-width with em unit records a warning and leaves strokeWidth unset`() =
        runTest {
            val result = VektorParser.parse("""<svg><circle r="1" stroke-width="2em"/></svg>""")
            assertTrue(
                result.issues.any { it.severity == Severity.Warning },
                "expected a warning for unsupported unit 'em'; issues: ${result.issues}",
            )
            val circle = result.doc.root.children[0] as SvgCircle
            assertNull(circle.style.strokeWidth)
        }

    // =========================================================================
    // url() paint-server fallback
    // =========================================================================

    @Test
    fun `stroke-dasharray with negative element records a warning and leaves it unset`() =
        runTest {
            val result = VektorParser.parse("""<svg><circle r="1" stroke-dasharray="4 -2"/></svg>""")
            assertTrue(
                result.issues.any { it.severity == Severity.Warning },
                "expected a warning for negative dash value; issues: ${result.issues}",
            )
            val circle = result.doc.root.children[0] as SvgCircle
            assertNull(circle.style.strokeDashArray)
        }

    // =========================================================================
    // Bad-unit / bad-value warnings
    // =========================================================================

    @Test
    fun `absent presentation attributes leave all Style fields null`() =
        runTest {
            // A bare circle with no style attributes at all must have all fields null.
            val style = parseCircleStyle("""<circle cx="0" cy="0" r="1"/>""")
            assertNull(style.fill)
            assertNull(style.stroke)
            assertNull(style.strokeWidth)
            assertNull(style.strokeLineCap)
            assertNull(style.strokeLineJoin)
            assertNull(style.strokeMiterLimit)
            assertNull(style.strokeDashArray)
            assertNull(style.strokeDashOffset)
            assertNull(style.fillOpacity)
            assertNull(style.strokeOpacity)
            assertNull(style.opacity)
            assertNull(style.fillRule)
            assertNull(style.color)
        }

    @Test
    fun `fill red named color still parses correctly`() =
        runTest {
            val style = parseCircleStyle("""<circle r="1" fill="red"/>""")
            val fill = style.fill.let(::assertNotNull)
            assertIs<Paint.Solid>(fill)
            assertEquals(Color.Resolved(1f, 0f, 0f, 1f), fill.color)
        }

    // =========================================================================
    // Absent attributes stay unset — regression guard
    // =========================================================================

    @Test
    fun `fill none still parses to Paint None`() =
        runTest {
            val style = parseCircleStyle("""<circle r="1" fill="none"/>""")
            assertEquals(Paint.None, style.fill)
        }

    // =========================================================================
    // Smoke: pre-existing fill forms still work after wiring the new readers
    // =========================================================================

    @Test
    fun `fill currentColor still parses to Paint CurrentColor`() =
        runTest {
            val style = parseCircleStyle("""<circle r="1" fill="currentColor"/>""")
            assertEquals(Paint.CurrentColor, style.fill)
        }

    @Test
    fun `absent fill still leaves fill as null`() =
        runTest {
            val style = parseCircleStyle("""<circle r="1"/>""")
            assertNull(style.fill)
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
                    """<svg fill="red" color="#0000ff" stroke-width="2"><circle r="1"/></svg>""",
                )
            val rootStyle = result.doc.root.style
            assertEquals(Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f)), rootStyle.fill)
            assertEquals(Color.Resolved(0f, 0f, 1f, 1f), rootStyle.color)
            assertEquals(2f, rootStyle.strokeWidth)
        }

    private suspend fun parseCircleStyle(svgBody: String): com.parsleyj.vektor.core.style.Style {
        val result = VektorParser.parse("<svg>$svgBody</svg>")
        assertEquals(
            1,
            result.doc.root.children.size,
            "expected one child; issues: ${result.issues}",
        )
        return (result.doc.root.children[0] as SvgCircle).style
    }

    private suspend fun parseRectStyle(svgBody: String): com.parsleyj.vektor.core.style.Style {
        val result = VektorParser.parse("<svg>$svgBody</svg>")
        assertEquals(
            1,
            result.doc.root.children.size,
            "expected one child; issues: ${result.issues}",
        )
        return (result.doc.root.children[0] as SvgRect).style
    }
}
