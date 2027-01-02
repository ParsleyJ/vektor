package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parser coverage for `<a>` as a transparent wrapper.
 *
 * Container `<a>` must parse identically to `<g>`: it yields an [SvgG]
 * carrying the element's `transform` and presentation attributes. A present
 * or absent `href`/`xlink:href` records no issue (href retention itself is
 * pinned by [AnchorHrefRetentionTest]).
 *
 * Inline `<a>` inside `<text>`/`<tspan>` must parse as a transparent
 * [SvgTextRun.Tspan] with no pen controls (x/y/dx/dy all default),
 * whose `style` receives the element's presentation attributes and
 * whose `runs` are the recursively-parsed children.
 */
class AnchorParseTest {
    // ========================================================
    // Container <a> cases
    // ========================================================

    @Test
    fun `a parses as a group with children in order`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><a><rect width="1" height="1"/><circle r="1"/></a></svg>""")
            val a =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(
                expected = 2,
                actual = a.children.size,
                message = "anchor wrapper must preserve both child nodes in document order",
            )
            assertIs<SvgRect>(value = a.children[0])
            assertIs<SvgCircle>(value = a.children[1])
        }

    @Test
    fun `a with transform and presentation attrs produces a styled group`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><a transform="translate(10,0)" fill="#ff0000"><rect width="1" height="1"/></a></svg>""",
                )
            val a =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(
                expected = Affine.translate(tx = 10f, ty = 0f),
                actual = a.transform,
                message = "anchor must carry the translate transform onto the SvgG",
            )
            assertEquals<Paint?>(
                expected = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)),
                actual = a.style.fill,
                message = "anchor must carry the red fill presentation attr onto the SvgG",
            )
        }

    @Test
    fun `a with href parses without recording any issue`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><a href="https://example.com"><rect width="1" height="1"/></a></svg>""",
                )
            val a =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = 1, actual = a.children.size, message = "child of anchor-with-href must be retained")
            // No issue (error or warning) must be recorded for the href attribute.
            val hrefIssues =
                result.issues.filter { "href" in it.message.lowercase() }
            assertTrue(
                actual = hrefIssues.isEmpty(),
                message = "a present href on <a> must record no issue; got: $hrefIssues",
            )
        }

    @Test
    fun `a with xlink href namespace variant parses`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg xmlns:xlink="http://www.w3.org/1999/xlink">""" +
                            """<a xlink:href="https://example.com"><circle r="5"/></a></svg>""",
                )
            val a =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(
                expected = 1,
                actual = a.children.size,
                message = "child of xlink:href anchor must be retained",
            )
            val hrefIssues =
                result.issues.filter { "href" in it.message.lowercase() }
            assertTrue(
                actual = hrefIssues.isEmpty(),
                message = "an xlink:href on <a> must record no issue; got: $hrefIssues",
            )
        }

    @Test
    fun `self-closing and empty a parse with no children`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><a/><a></a></svg>""")
            assertEquals(expected = 2, actual = result.doc.root.children.size)
            assertEquals(expected = 0, actual = assertIs<SvgG>(value = result.doc.root.children[0]).children.size)
            assertEquals(expected = 0, actual = assertIs<SvgG>(value = result.doc.root.children[1]).children.size)
        }

    // ========================================================
    // Inline <a> inside <text>
    // ========================================================

    @Test
    fun `a inside text parses as a transparent run preserving content`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><text x="0" y="0"><a>Text</a></text></svg>""")
            val text =
                assertIs<SvgText>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(
                expected = 1,
                actual = text.runs.size,
                message = "inline <a> must produce exactly one Tspan run",
            )
            val tspan = assertIs<SvgTextRun.Tspan>(value = text.runs[0])
            // Transparent: no pen controls.
            assertNull(actual = tspan.x, message = "inline-a Tspan must have no absolute x")
            assertNull(actual = tspan.y, message = "inline-a Tspan must have no absolute y")
            assertEquals(expected = 0f, actual = tspan.dx, message = "inline-a Tspan must have zero dx")
            assertEquals(expected = 0f, actual = tspan.dy, message = "inline-a Tspan must have zero dy")
            // Content survives.
            assertEquals(
                expected = "Text",
                actual = assertIs<SvgTextRun.Text>(value = tspan.runs.single()).content,
                message = "the text content inside inline <a> must be retained",
            )
        }

    @Test
    fun `a inside text with fill folds style onto inline content`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><text x="0" y="0"><a fill="#0000ff"><tspan>x</tspan></a></text></svg>""",
                )
            val text =
                assertIs<SvgText>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val aTspan = assertIs<SvgTextRun.Tspan>(value = text.runs.single())
            assertEquals<Paint?>(
                expected = Paint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f)),
                actual = aTspan.style.fill,
                message = "inline <a> fill presentation attr must fold onto the Tspan's style",
            )
            // The nested <tspan> must be retained inside the <a>'s Tspan.
            assertEquals(
                expected = 1,
                actual = aTspan.runs.size,
                message = "the nested tspan inside inline <a> must be retained as a child run",
            )
            assertIs<SvgTextRun.Tspan>(value = aTspan.runs[0])
        }

    @Test
    fun `a wrapping a tspan inside text nests transparently`() =
        runTest {
            // Proves recursion: the <a> Tspan wraps a <tspan> Tspan.
            val result =
                VektorParser.parse(xml = """<svg><text x="0" y="0"><a><tspan dx="5">nested</tspan></a></text></svg>""")
            val text =
                assertIs<SvgText>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val aTspan = assertIs<SvgTextRun.Tspan>(value = text.runs.single())
            // Transparent pen controls on the <a> wrapper.
            assertNull(actual = aTspan.x)
            assertNull(actual = aTspan.y)
            assertEquals(expected = 0f, actual = aTspan.dx)
            assertEquals(expected = 0f, actual = aTspan.dy)
            // The inner tspan is preserved with its own dx.
            val inner = assertIs<SvgTextRun.Tspan>(value = aTspan.runs.single())
            assertEquals(
                expected = 5f,
                actual = inner.dx,
                message = "inner tspan dx must be preserved after nesting under inline <a>",
            )
            assertEquals(
                expected = "nested",
                actual = assertIs<SvgTextRun.Text>(value = inner.runs.single()).content,
            )
        }
}
