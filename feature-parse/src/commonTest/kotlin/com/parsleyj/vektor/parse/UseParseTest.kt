package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.parse.VektorParser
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
                    xml = """<svg><use href="#star" x="10" y="5" width="20" height="30" fill="red"/></svg>""",
                )
            val use =
                assertIs<SvgUse>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = "star", actual = use.href)
            assertEquals(expected = 10f, actual = use.x)
            assertEquals(expected = 5f, actual = use.y)
            assertEquals(expected = 20f, actual = use.width)
            assertEquals(expected = 30f, actual = use.height)
            assertIs<Paint.Solid>(value = use.style.fill)
            assertTrue(actual = result.issues.isEmpty(), message = "got ${result.issues}")
        }

    @Test
    fun `legacy xlink href is accepted`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><use xlink:href="#star"/></svg>""")
            assertEquals(
                expected = "star",
                actual =
                    assertIs<SvgUse>(
                        value =
                            result.doc.root.children
                                .single(),
                    ).href,
            )
            assertTrue(actual = result.issues.isEmpty(), message = "got ${result.issues}")
        }

    /** @covers SVG11.5.6.02 */
    @Test
    fun `use defaults x y to zero and width height to unset`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><use href="#star"/></svg>""")
            val use =
                assertIs<SvgUse>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = 0f, actual = use.x)
            assertEquals(expected = 0f, actual = use.y)
            assertNull(actual = use.width)
            assertNull(actual = use.height)
        }

    // ---- float-attr funnel on <use> (readFloatAttr → readAttr) ----
    // The `x` read on <use> goes through the folded float funnel; it must keep
    // its 0f fallback and one warning (Pin set A) and honour `inherit` (Pin set C).

    @Test
    fun `malformed use x falls back to zero and records exactly one warning naming x`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><use href="#star" x="abc"/></svg>""")
            val use =
                assertIs<SvgUse>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = 0f, actual = use.x, message = "a malformed x must fall back to the 0f default")
            assertEquals(
                expected = 1,
                actual = result.issues.count { it.severity == Severity.Warning && "x" in it.message },
                message = "exactly one x warning expected; got ${result.issues}",
            )
        }

    @Test
    fun `use x inherit falls back to zero without warning`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><use href="#star" x="inherit"/></svg>""")
            val use =
                assertIs<SvgUse>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(
                expected = 0f,
                actual = use.x,
                message = "inherit unsets the read, so the caller-side 0f default applies",
            )
            assertTrue(
                actual = result.issues.none { it.severity == Severity.Warning },
                message = "inherit is legal and must not warn; got ${result.issues}",
            )
        }

    @Test
    fun `symbol parses id viewBox and children`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><symbol id="sym" viewBox="0 0 10 10"><circle r="5"/></symbol></svg>""",
                )
            val symbol =
                assertIs<SvgSymbol>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = "sym", actual = symbol.id)
            assertEquals(expected = Rect(x = 0f, y = 0f, width = 10f, height = 10f), actual = symbol.viewBox)
            assertIs<SvgCircle>(value = symbol.children.single())
            assertTrue(actual = result.issues.isEmpty(), message = "got ${result.issues}")
        }
}
