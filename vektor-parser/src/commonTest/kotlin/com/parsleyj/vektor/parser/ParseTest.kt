package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * End-to-end tests of the public top-level [parse] function.
 *
 * Internal parser components are also covered in dedicated tests
 * elsewhere; these tests exercise the public surface that consumers
 * will use.
 */
class ParseTest {
    @Test
    fun `empty svg produces a document with no children`() =
        runTest {
            val result = VektorParser.parse("<svg/>")
            assertEquals(0, result.doc.root.children.size)
            assertNull(result.doc.root.viewBox)
            assertTrue(result.issues.isEmpty())
        }

    @Test
    fun `svg with viewBox stores the viewBox on the root`() =
        runTest {
            val result = VektorParser.parse("""<svg viewBox="0 0 100 200"/>""")
            assertEquals(Rect(0f, 0f, 100f, 200f), result.doc.root.viewBox)
        }

    @Test
    fun `parses a single circle child with cx cy r fill`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg viewBox="0 0 200 200"><circle cx="100" cy="100" r="80" fill="#00ff00"/></svg>""",
                )
            assertEquals(1, result.doc.root.children.size)
            val circle = result.doc.root.children[0] as? SvgCircle ?: fail("expected SvgCircle")
            assertEquals(100f, circle.cx)
            assertEquals(100f, circle.cy)
            assertEquals(80f, circle.r)
            assertEquals<Paint?>(Paint.Solid(Color.Resolved(0f, 1f, 0f, 1f)), circle.style.fill)
        }

    @Test
    fun `missing fill attribute parses as unset`() =
        runTest {
            // Unset (null) — not defaulted to black at parse time — so the
            // cascade (or, today, projection's initial-value fallback) owns
            // the effective value.
            val result =
                VektorParser.parse(
                    """<svg><circle cx="0" cy="0" r="1"/></svg>""",
                )
            val circle = result.doc.root.children[0] as SvgCircle
            assertNull(circle.style.fill)
        }

    @Test
    fun `missing cx and cy default to zero`() =
        runTest {
            val result = VektorParser.parse("""<svg><circle r="10"/></svg>""")
            val circle = result.doc.root.children[0] as SvgCircle
            assertEquals(0f, circle.cx)
            assertEquals(0f, circle.cy)
        }

    @Test
    fun `multiple circles preserved in document order`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg viewBox="0 0 100 100">
                <circle cx="10" cy="10" r="5"/>
                <circle cx="50" cy="50" r="5"/>
                <circle cx="90" cy="90" r="5"/>
            </svg>""",
                )
            val cxs =
                result.doc.root.children
                    .map { (it as SvgCircle).cx }
            assertEquals(listOf(10f, 50f, 90f), cxs)
        }

    @Test
    fun `unknown elements are dropped with an Info issue by default`() =
        runTest {
            // SEMANTIC MIGRATION (issues 07, 13, #185): <path>, <text>, then
            // <marker> each graduated to supported elements; <foreignObject>
            // (a real SVG element, unsupported here) is the canonical unknown now.
            val result =
                VektorParser.parse(
                    """<svg><foreignObject id="m"><circle cx="9" cy="9" r="1"/></foreignObject><circle cx="0" cy="0" r="1"/></svg>""",
                )
            assertEquals(1, result.doc.root.children.size)
            assertTrue(result.doc.root.children[0] is SvgCircle)
            val info = result.issues.firstOrNull { it.severity == Severity.Info && "foreignObject" in it.message }
            assertTrue(info != null, "expected an Info issue mentioning <foreignObject>; got ${result.issues}")
        }

    // SEMANTIC MIGRATION: these two tests originally wrapped the
    // circle in <g>, then in <switch>, each the then-canonical unknown
    // element. Both are supported now, so <foreignObject> (a real SVG
    // element, unsupported here) plays the unknown wrapper; the policy
    // semantics under test are unchanged.
    @Test
    fun `unknown wrapper with recurse policy emits the inner children as siblings`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><foreignObject><circle cx="1" cy="2" r="3"/></foreignObject></svg>""",
                    unknown = UnknownPolicy.RecurseChildren,
                )
            // <foreignObject> is unknown but its child <circle> rises up to become
            // a direct child of <svg>.
            assertEquals(1, result.doc.root.children.size)
            assertTrue(result.doc.root.children[0] is SvgCircle)
        }

    @Test
    fun `unknown wrapper with drop policy drops the whole subtree`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><foreignObject><circle cx="1" cy="2" r="3"/></foreignObject></svg>""",
                    unknown = UnknownPolicy.Drop,
                )
            // <foreignObject> is unknown — Drop removes it AND its <circle> descendant.
            assertEquals(0, result.doc.root.children.size)
        }

    @Test
    fun `entity decoding works on attribute values`() =
        runTest {
            // SVG color parser still has to handle the decoded value;
            // the entity passes through unchanged so the fill ends up
            // as red.
            val result =
                VektorParser.parse(
                    """<svg><circle cx="0" cy="0" r="1" fill="#ff0000"/></svg>""",
                )
            val circle = result.doc.root.children[0] as SvgCircle
            assertEquals<Paint?>(Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f)), circle.style.fill)
        }

    @Test
    fun `self-close fix - circle followed by sibling does not pop the wrong context`() =
        runTest {
            // Without the self-close fix, the synthetic END for <circle/>
            // would pop <svg> off the stack and the second circle would
            // end up at the wrong depth.
            val result =
                VektorParser.parse(
                    """<svg><circle cx="1" cy="1" r="1"/><circle cx="2" cy="2" r="2"/></svg>""",
                )
            assertEquals(2, result.doc.root.children.size)
            assertEquals(1f, (result.doc.root.children[0] as SvgCircle).cx)
            assertEquals(2f, (result.doc.root.children[1] as SvgCircle).cx)
        }

    @Test
    fun `comments are skipped`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><!-- a comment --><circle cx="0" cy="0" r="1"/></svg>""",
                )
            assertEquals(1, result.doc.root.children.size)
        }

    @Test
    fun `processing instruction is skipped`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<?xml version="1.0"?><svg><circle cx="0" cy="0" r="1"/></svg>""",
                )
            assertEquals(1, result.doc.root.children.size)
        }

    @Test
    fun `strict mode throws on root mismatch`() =
        runTest {
            assertFailsWith<IllegalArgumentException> {
                VektorParser.parse("""<notsvg/>""", strict = true)
            }
        }

    @Test
    fun `non-strict mode collects root-mismatch as an Error issue`() =
        runTest {
            val result = VektorParser.parse("""<notsvg/>""", strict = false)
            assertTrue(
                result.issues.any { it.severity == Severity.Error },
                "expected an Error issue, got ${result.issues}",
            )
        }

    @Test
    fun `viewBox with bogus value records a Warning and falls back to null`() =
        runTest {
            val result = VektorParser.parse("""<svg viewBox="not a viewbox"/>""")
            assertNull(result.doc.root.viewBox)
            assertTrue(result.issues.any { it.severity == Severity.Warning && "viewBox" in it.message })
        }

    @Test
    fun `SvgIssue carries a 1-indexed source location`() =
        runTest {
            val result = VektorParser.parse("""<notsvg/>""")
            val err = result.issues.first { it.severity == Severity.Error }
            assertEquals(1, err.source?.line)
            // The error is recorded at the eventOffset of the start tag
            // (offset 0 → column 1).
            assertEquals(1, err.source?.column)
        }
}
