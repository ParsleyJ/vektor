package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.parse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parser coverage for `<a>` as a transparent wrapper (issue #178).
 *
 * Container `<a>` must parse identically to `<g>`: it yields an [SvgG]
 * carrying the element's `transform` and presentation attributes while
 * silently discarding `href`/`xlink:href` (fully supported — not a
 * warning).
 *
 * Inline `<a>` inside `<text>`/`<tspan>` must parse as a transparent
 * [SvgTextRun.Tspan] with no pen controls (x/y/dx/dy all default),
 * whose `style` receives the element's presentation attributes and
 * whose `runs` are the recursively-parsed children.
 *
 * RED phase: every test below fails because `<a>` is not yet in the
 * dispatch table — it hits the unknown-element drop policy, which
 * discards the wrapper AND all its children.
 */
class AnchorParseTest {
    // ========================================================
    // Container <a> cases
    // ========================================================

    @Test
    fun `a parses as a group with children in order`() =
        runTest {
            val result = parse("""<svg><a><rect width="1" height="1"/><circle r="1"/></a></svg>""")
            val a =
                assertIs<SvgG>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(2, a.children.size, "anchor wrapper must preserve both child nodes in document order")
            assertIs<SvgRect>(a.children[0])
            assertIs<SvgCircle>(a.children[1])
        }

    @Test
    fun `a with transform and presentation attrs produces a styled group`() =
        runTest {
            val result =
                parse("""<svg><a transform="translate(10,0)" fill="#ff0000"><rect width="1" height="1"/></a></svg>""")
            val a =
                assertIs<SvgG>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(
                Affine.translate(10f, 0f),
                a.transform,
                "anchor must carry the translate transform onto the SvgG",
            )
            assertEquals<Paint?>(
                Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f)),
                a.style.fill,
                "anchor must carry the red fill presentation attr onto the SvgG",
            )
        }

    @Test
    fun `a with href is parsed and the href is dropped`() =
        runTest {
            val result =
                parse("""<svg><a href="https://example.com"><rect width="1" height="1"/></a></svg>""")
            // The child node must survive — href silently dropped.
            val a =
                assertIs<SvgG>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(1, a.children.size, "child of anchor-with-href must be retained")
            // No issue (error or warning) must be recorded for the href attribute.
            val hrefIssues =
                result.issues.filter { "href" in it.message.lowercase() }
            assertTrue(
                hrefIssues.isEmpty(),
                "href on <a> must be silently dropped — no issue recorded; got: $hrefIssues",
            )
        }

    @Test
    fun `a with xlink href namespace variant parses`() =
        runTest {
            val result =
                parse(
                    """<svg xmlns:xlink="http://www.w3.org/1999/xlink">""" +
                        """<a xlink:href="https://example.com"><circle r="5"/></a></svg>""",
                )
            val a =
                assertIs<SvgG>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(1, a.children.size, "child of xlink:href anchor must be retained")
            val hrefIssues =
                result.issues.filter { "href" in it.message.lowercase() }
            assertTrue(
                hrefIssues.isEmpty(),
                "xlink:href on <a> must be silently dropped — no issue recorded; got: $hrefIssues",
            )
        }

    @Test
    fun `self-closing and empty a parse with no children`() =
        runTest {
            val result = parse("""<svg><a/><a></a></svg>""")
            assertEquals(2, result.doc.root.children.size)
            assertEquals(0, assertIs<SvgG>(result.doc.root.children[0]).children.size)
            assertEquals(0, assertIs<SvgG>(result.doc.root.children[1]).children.size)
        }

    // ========================================================
    // Inline <a> inside <text>
    // ========================================================

    @Test
    fun `a inside text parses as a transparent run preserving content`() =
        runTest {
            val result = parse("""<svg><text x="0" y="0"><a>Text</a></text></svg>""")
            val text =
                assertIs<SvgText>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(1, text.runs.size, "inline <a> must produce exactly one Tspan run")
            val tspan = assertIs<SvgTextRun.Tspan>(text.runs[0])
            // Transparent: no pen controls.
            assertNull(tspan.x, "inline-a Tspan must have no absolute x")
            assertNull(tspan.y, "inline-a Tspan must have no absolute y")
            assertEquals(0f, tspan.dx, "inline-a Tspan must have zero dx")
            assertEquals(0f, tspan.dy, "inline-a Tspan must have zero dy")
            // Content survives.
            assertEquals(
                "Text",
                assertIs<SvgTextRun.Text>(tspan.runs.single()).content,
                "the text content inside inline <a> must be retained",
            )
        }

    @Test
    fun `a inside text with fill folds style onto inline content`() =
        runTest {
            val result =
                parse("""<svg><text x="0" y="0"><a fill="#0000ff"><tspan>x</tspan></a></text></svg>""")
            val text =
                assertIs<SvgText>(
                    result.doc.root.children
                        .single(),
                )
            val aTspan = assertIs<SvgTextRun.Tspan>(text.runs.single())
            assertEquals<Paint?>(
                Paint.Solid(Color.Resolved(0f, 0f, 1f, 1f)),
                aTspan.style.fill,
                "inline <a> fill presentation attr must fold onto the Tspan's style",
            )
            // The nested <tspan> must be retained inside the <a>'s Tspan.
            assertEquals(
                1,
                aTspan.runs.size,
                "the nested tspan inside inline <a> must be retained as a child run",
            )
            assertIs<SvgTextRun.Tspan>(aTspan.runs[0])
        }

    @Test
    fun `a wrapping a tspan inside text nests transparently`() =
        runTest {
            // Proves recursion: the <a> Tspan wraps a <tspan> Tspan.
            val result =
                parse("""<svg><text x="0" y="0"><a><tspan dx="5">nested</tspan></a></text></svg>""")
            val text =
                assertIs<SvgText>(
                    result.doc.root.children
                        .single(),
                )
            val aTspan = assertIs<SvgTextRun.Tspan>(text.runs.single())
            // Transparent pen controls on the <a> wrapper.
            assertNull(aTspan.x)
            assertNull(aTspan.y)
            assertEquals(0f, aTspan.dx)
            assertEquals(0f, aTspan.dy)
            // The inner tspan is preserved with its own dx.
            val inner = assertIs<SvgTextRun.Tspan>(aTspan.runs.single())
            assertEquals(5f, inner.dx, "inner tspan dx must be preserved after nesting under inline <a>")
            assertEquals(
                "nested",
                assertIs<SvgTextRun.Text>(inner.runs.single()).content,
            )
        }
}
