package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Tests for CSS `<style>` block support.
 *
 * All tests drive the public [parse] entry point. Tests exercising
 * inline CSS processing pass `css = CssPolicy.Inline`; the opt-out
 * regression (T10) uses the default `CssPolicy.None`.
 *
 * Helper [parseSvgInlineRect] and [parseSvgInlineRectPair] are
 * file-level private functions (house rule: no local functions).
 */
class CssStyleBlockParseTest {
    // -------------------------------------------------------------------------
    // T1 — tag selector: <style>rect{fill:red}</style> → rect fill red
    // -------------------------------------------------------------------------

    /** @covers SVG11.6.6.02 */
    @Test
    fun `tag selector applies fill to matching rect`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><style>rect{fill:red}</style><rect width="1" height="1"/></svg>""",
                    css = CssPolicy.Inline,
                )
            val rect = parsedRect(result = result, childIndex = 0)
            val fill = rect.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f), actual = fill.color)
        }

    // -------------------------------------------------------------------------
    // T2 — class selector: .a matches classed rect, second rect unaffected
    // -------------------------------------------------------------------------

    @Test
    fun `class selector applies fill to classed rect only`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg><style>.a{fill:red}</style>""" +
                            """<rect class="a" width="1" height="1"/>""" +
                            """<rect width="1" height="1"/>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            val first = result.doc.root.children[0] as SvgRect
            val second = result.doc.root.children[1] as SvgRect
            val fill = first.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f), actual = fill.color)
            assertNull(actual = second.style.fill)
        }

    // -------------------------------------------------------------------------
    // T3 — #id selector: #x matches the rect with id="x"
    // -------------------------------------------------------------------------

    @Test
    fun `id selector applies fill to element with matching id`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><style>#x{fill:red}</style><rect id="x" width="1" height="1"/></svg>""",
                    css = CssPolicy.Inline,
                )
            val rect = parsedRect(result = result, childIndex = 0)
            val fill = rect.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f), actual = fill.color)
        }

    // -------------------------------------------------------------------------
    // T4 — specificity: id beats type regardless of declaration order
    //      #x{fill:green} declared BEFORE rect{fill:red}
    //      → the id rule (higher specificity) wins → fill green
    // -------------------------------------------------------------------------

    @Test
    fun `id selector beats type selector regardless of source order`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>#x{fill:green} rect{fill:red}</style>""" +
                            """<rect id="x" width="1" height="1"/>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            val rect = parsedRect(result = result, childIndex = 0)
            val fill = rect.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = Color.Resolved(r = 0f, g = 128f / 255f, b = 0f, a = 1f), actual = fill.color)
        }

    // -------------------------------------------------------------------------
    // T5 — source-order tiebreak at equal specificity
    //      .a{fill:red} BEFORE .b{fill:green}, rect has both classes
    //      → later rule (.b) wins → fill green
    // -------------------------------------------------------------------------

    /** @covers SVG11.6.11.01 */
    @Test
    fun `later class rule wins at equal specificity`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>.a{fill:red} .b{fill:green}</style>""" +
                            """<rect class="a b" width="1" height="1"/>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            val rect = parsedRect(result = result, childIndex = 0)
            val fill = rect.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            // green wins — later rule at equal class specificity
            assertEquals(expected = Color.Resolved(r = 0f, g = 128f / 255f, b = 0f, a = 1f), actual = fill.color)
        }

    // -------------------------------------------------------------------------
    // T6 — !important overrides higher specificity AND inline style
    //      rect{fill:red !important}  vs  #x{fill:orange}  vs  style="fill:blue"
    //      vs  fill="green" (presentation)  → !important red wins
    // -------------------------------------------------------------------------

    @Test
    fun `important CSS rule overrides id specificity and inline style and presentation`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>rect{fill:red !important} #x{fill:orange}</style>""" +
                            """<rect id="x" style="fill:blue" fill="green" width="1" height="1"/>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            val rect = parsedRect(result = result, childIndex = 0)
            val fill = rect.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f), actual = fill.color)
        }

    // -------------------------------------------------------------------------
    // T7 — inline style="fill:blue" beats non-!important CSS .a{fill:red}
    // -------------------------------------------------------------------------

    @Test
    fun `inline style attribute beats non-important CSS class rule`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>.a{fill:red}</style>""" +
                            """<rect class="a" style="fill:blue" width="1" height="1"/>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            val rect = parsedRect(result = result, childIndex = 0)
            val fill = rect.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f), actual = fill.color)
        }

    // -------------------------------------------------------------------------
    // T8 — presentation attribute fill="green" loses to CSS .a{fill:red}
    // -------------------------------------------------------------------------

    /** @covers SVG11.6.4.03, SVG11.6.4.04 */
    @Test
    fun `CSS class rule overrides presentation attribute fill`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>.a{fill:red}</style>""" +
                            """<rect class="a" fill="green" width="1" height="1"/>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            val rect = parsedRect(result = result, childIndex = 0)
            val fill = rect.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f), actual = fill.color)
        }

    // -------------------------------------------------------------------------
    // T9 — selector list (comma): rect,.a{fill:red}
    //      both a bare rect AND a circle with class="a" get fill red
    // -------------------------------------------------------------------------

    @Test
    fun `comma selector list matches both type and class targets`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>rect,.a{fill:red}</style>""" +
                            """<rect width="1" height="1"/>""" +
                            """<circle class="a" r="1"/>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            val rect = result.doc.root.children[0] as SvgRect
            val circle = result.doc.root.children[1] as SvgCircle
            val rectFill = rect.style.fill.let(block = ::assertNotNull)
            val circleFill = circle.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = rectFill)
            assertIs<Paint.Solid>(value = circleFill)
            assertEquals(expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f), actual = rectFill.color)
            assertEquals(expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f), actual = circleFill.color)
        }

    // -------------------------------------------------------------------------
    // T10 — opt-out: default CssPolicy.None must NOT apply CSS
    //       and must record an Info issue for the skipped <style> block
    // -------------------------------------------------------------------------

    @Test
    fun `CssPolicy None leaves CSS unapplied and records Info issue for style element`() =
        runTest {
            // Same SVG as T1, but explicitly opt-out with CssPolicy.None (the
            // default was flipped to Inline).
            val result =
                VektorParser.parse(
                    xml = """<svg><style>rect{fill:red}</style><rect width="1" height="1"/></svg>""",
                    css = CssPolicy.None,
                )
            // The <style> block must be treated as unknown and skipped.
            assertTrue(
                actual = result.issues.any { it.severity == Severity.Info && "style" in it.message },
                message =
                    "expected an Info issue mentioning the skipped <style> element; " +
                        "issues: ${result.issues}",
            )
            // The rect must not have had CSS applied.
            val rect =
                result.doc.root.children
                    .firstOrNull { it is SvgRect } as? SvgRect
            assertNotNull(actual = rect, message = "expected a SvgRect child in the tree")
            assertNull(
                actual = rect.style.fill,
                message = "fill must be unset when CssPolicy.None is active; got ${rect.style.fill}",
            )
        }

    // -------------------------------------------------------------------------
    // T11 — malformed CSS is tolerated: no exception; valid rule still applied
    //        rect{fill:red} .b { ; broken } @media screen {}
    // -------------------------------------------------------------------------

    @Test
    fun `malformed CSS rules are silently ignored and valid rules still apply`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>rect{fill:red} .b { ; broken } @media screen {}</style>""" +
                            """<rect width="1" height="1"/>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            // Must not throw — we simply assert here; an exception would fail the test.
            val rect = parsedRect(result = result, childIndex = 0)
            val fill = rect.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f), actual = fill.color)
        }

    // -------------------------------------------------------------------------
    // T12 — CDATA-wrapped style block: <style><![CDATA[rect{fill:red}]]></style>
    // -------------------------------------------------------------------------

    /** @covers SVG11.6.6.04 */
    @Test
    fun `CDATA-wrapped style block is parsed and applied`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = "<svg><style><![CDATA[rect{fill:red}]]></style><rect width=\"1\" height=\"1\"/></svg>",
                    css = CssPolicy.Inline,
                )
            val rect = parsedRect(result = result, childIndex = 0)
            val fill = rect.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f), actual = fill.color)
        }

    // -------------------------------------------------------------------------
    // T13 — forward reference: <style> appears AFTER the element it targets
    //        Proves that the implementation does a two-pass approach.
    // -------------------------------------------------------------------------

    @Test
    fun `style block after the element it targets still applies two-pass`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<rect class="a" width="1" height="1"/>""" +
                            """<style>.a{fill:red}</style>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            val rect =
                result.doc.root.children
                    .firstOrNull { it is SvgRect } as? SvgRect
            assertNotNull(actual = rect, message = "expected a SvgRect child in the tree")
            val fill = rect.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f), actual = fill.color)
        }

    // -------------------------------------------------------------------------
    // T14 — multi-property: stroke, stroke-width, fill-rule all coerced
    //        rect{stroke:blue;stroke-width:3;fill-rule:evenodd}
    // -------------------------------------------------------------------------

    @Test
    fun `multiple CSS properties coerced via shared table stroke strokeWidth fillRule`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>rect{stroke:blue;stroke-width:3;fill-rule:evenodd}</style>""" +
                            """<rect width="1" height="1"/>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            val rect = parsedRect(result = result, childIndex = 0)
            val stroke = rect.style.stroke.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = stroke)
            assertEquals(expected = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f), actual = stroke.color)
            assertEquals(expected = 3f, actual = rect.style.strokeWidth)
            assertEquals(expected = FillRule.EvenOdd, actual = rect.style.fillRule)
        }

    // -------------------------------------------------------------------------
    // T15 — unknown CSS property warns + valid property still applied
    //        rect{frobnicate:7;fill:red} → fill red + Warning issue
    // -------------------------------------------------------------------------

    @Test
    fun `unknown CSS property emits Warning and known property is still applied`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>rect{frobnicate:7;fill:red}</style>""" +
                            """<rect width="1" height="1"/>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            assertTrue(
                actual = result.issues.any { it.severity == Severity.Warning },
                message =
                    "expected a Warning issue for unknown CSS property 'frobnicate'; " +
                        "issues: ${result.issues}",
            )
            val rect = parsedRect(result = result, childIndex = 0)
            val fill = rect.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f), actual = fill.color)
        }
}

// =============================================================================
// File-level private helpers (house rule: no local functions inside @Test bodies)
// =============================================================================

/**
 * Pull the [SvgRect] at [childIndex] from [result], failing with a clear
 * message if the tree has a different child count.
 */
private fun parsedRect(
    result: com.parsleyj.vektor.parse.ParseResult,
    childIndex: Int,
): SvgRect {
    val children = result.doc.root.children
    assertTrue(
        actual = children.size > childIndex,
        message =
            "expected at least ${childIndex + 1} child(ren); got ${children.size}; " +
                "issues: ${result.issues}",
    )
    return children[childIndex] as SvgRect
}
