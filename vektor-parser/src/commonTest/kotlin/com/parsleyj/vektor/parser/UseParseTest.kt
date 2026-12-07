package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.paint.Paint
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parser coverage for `<use>` and `<symbol>`.
 */
class UseParseTest {
    @Test
    fun `use parses href x y width height and style`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><use href="#star" x="10" y="5" width="20" height="30" fill="red"/></svg>""",
                )
            val use =
                assertIs<SvgUse>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals("star", use.href)
            assertEquals(10f, use.x)
            assertEquals(5f, use.y)
            assertEquals(20f, use.width)
            assertEquals(30f, use.height)
            assertIs<Paint.Solid>(use.style.fill)
            assertTrue(result.issues.isEmpty(), "got ${result.issues}")
        }

    @Test
    fun `legacy xlink href is accepted`() =
        runTest {
            val result = VektorParser.parse("""<svg><use xlink:href="#star"/></svg>""")
            assertEquals(
                "star",
                assertIs<SvgUse>(
                    result.doc.root.children
                        .single(),
                ).href,
            )
            assertTrue(result.issues.isEmpty(), "got ${result.issues}")
        }

    /** @covers SVG11.5.6.02 */
    @Test
    fun `use defaults x y to zero and width height to unset`() =
        runTest {
            val result = VektorParser.parse("""<svg><use href="#star"/></svg>""")
            val use =
                assertIs<SvgUse>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(0f, use.x)
            assertEquals(0f, use.y)
            assertNull(use.width)
            assertNull(use.height)
        }

    // ---- float-attr funnel on <use> (readFloatAttr → readAttr), issue #34 ----
    // The `x` read on <use> goes through the folded float funnel; it must keep
    // its 0f fallback and one warning (Pin set A) and honour `inherit` (Pin set C).

    @Test
    fun `malformed use x falls back to zero and records exactly one warning naming x`() =
        runTest {
            val result = VektorParser.parse("""<svg><use href="#star" x="abc"/></svg>""")
            val use =
                assertIs<SvgUse>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(0f, use.x, "a malformed x must fall back to the 0f default")
            assertEquals(
                1,
                result.issues.count { it.severity == Severity.Warning && "x" in it.message },
                "exactly one x warning expected; got ${result.issues}",
            )
        }

    @Test
    fun `use x inherit falls back to zero without warning`() =
        runTest {
            val result = VektorParser.parse("""<svg><use href="#star" x="inherit"/></svg>""")
            val use =
                assertIs<SvgUse>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(0f, use.x, "inherit unsets the read, so the caller-side 0f default applies")
            assertTrue(
                result.issues.none { it.severity == Severity.Warning },
                "inherit is legal and must not warn; got ${result.issues}",
            )
        }

    @Test
    fun `symbol parses id viewBox and children`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><symbol id="sym" viewBox="0 0 10 10"><circle r="5"/></symbol></svg>""",
                )
            val symbol =
                assertIs<SvgSymbol>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals("sym", symbol.id)
            assertEquals(Rect(0f, 0f, 10f, 10f), symbol.viewBox)
            assertIs<SvgCircle>(symbol.children.single())
            assertTrue(result.issues.isEmpty(), "got ${result.issues}")
        }
}
