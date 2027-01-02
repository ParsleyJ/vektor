package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.geometry.MeetOrSlice
import com.parsleyj.vektor.document.geometry.ParAlignment
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * End-to-end parser tests for the `preserveAspectRatio` attribute on the
 * `<svg>` root element, exercised through the public [parse] function.
 *
 * Covered scenarios:
 * - Explicit `xMaxYMax slice` → field set on parsed root.
 * - Attribute absent → [PreserveAspectRatio.DEFAULT] (`xMidYMid meet`).
 * - Invalid/unrecognised value → DEFAULT + a [Severity.Warning] recorded.
 *
 * Warning assertion style mirrors [BasicShapesParseTest] and [ParseTest].
 */
class PreserveAspectRatioParseTest {
    @Test
    fun `svg preserveAspectRatio attribute is parsed and stored on the root`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg preserveAspectRatio="xMaxYMax slice"/>""")
            assertEquals(
                expected = PreserveAspectRatio(align = ParAlignment.XMAX_YMAX, meetOrSlice = MeetOrSlice.SLICE),
                actual = result.doc.root.preserveAspectRatio,
                message = "parsed value must be xMaxYMax SLICE",
            )
            assertTrue(actual = result.issues.isEmpty(), message = "no issues expected for a valid attribute value")
        }

    /** @covers SVG11.7.8.01 */
    @Test
    fun `svg without preserveAspectRatio attribute defaults to xMidYMid meet`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg viewBox="0 0 100 100"/>""")
            assertEquals(
                expected = PreserveAspectRatio.DEFAULT,
                actual = result.doc.root.preserveAspectRatio,
                message = "absent attribute must produce the SVG spec default",
            )
        }

    @Test
    fun `svg with invalid preserveAspectRatio value falls back to DEFAULT and records a warning`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg preserveAspectRatio="not-a-value"/>""")
            assertEquals(
                expected = PreserveAspectRatio.DEFAULT,
                actual = result.doc.root.preserveAspectRatio,
                message = "invalid value must fall back to DEFAULT",
            )
            assertTrue(
                actual = result.issues.any { it.severity == Severity.Warning && "preserveAspectRatio" in it.message },
                message = "expected a Warning mentioning preserveAspectRatio; got ${result.issues}",
            )
        }

    @Test
    fun `xMidYMid with no meet-or-slice token parses as MEET`() =
        runTest {
            // SVG spec: the meetOrSlice token is optional; omitting it defaults to meet.
            val result = VektorParser.parse(xml = """<svg preserveAspectRatio="xMidYMid"/>""")
            assertEquals(
                expected = PreserveAspectRatio(align = ParAlignment.XMID_YMID, meetOrSlice = MeetOrSlice.MEET),
                actual = result.doc.root.preserveAspectRatio,
            )
        }

    @Test
    fun `xMinYMin meet is parsed correctly in a document with children`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg viewBox="0 0 100 100" preserveAspectRatio="xMinYMin meet">
               <circle cx="50" cy="50" r="10"/>
            </svg>""",
                )
            assertEquals(
                expected = PreserveAspectRatio(align = ParAlignment.XMIN_YMIN, meetOrSlice = MeetOrSlice.MEET),
                actual = result.doc.root.preserveAspectRatio,
            )
            // Child parsing must be unaffected.
            assertEquals(expected = 1, actual = result.doc.root.children.size, message = "one child must be parsed")
        }

    @Test
    fun `none preserveAspectRatio parses to NONE alignment`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg preserveAspectRatio="none"/>""")
            assertEquals(expected = ParAlignment.NONE, actual = result.doc.root.preserveAspectRatio.align)
        }

    // ---- Pin set A: each of the three copies (svg / symbol / image) still warns ----
    // The reader is shared by parseSvg, parseSymbol, and parseImage; after they
    // funnel through one readAttr it must still warn for each element.

    @Test
    fun `invalid preserveAspectRatio on symbol falls back to DEFAULT and warns`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><symbol id="s" preserveAspectRatio="bogus"/></svg>""")
            val symbol =
                assertIs<SvgSymbol>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(
                expected = PreserveAspectRatio.DEFAULT,
                actual = symbol.preserveAspectRatio,
                message = "invalid value on <symbol> must fall back to DEFAULT",
            )
            assertEquals(
                expected = 1,
                actual = result.issues.count { it.severity == Severity.Warning && "preserveAspectRatio" in it.message },
                message = "exactly one preserveAspectRatio warning expected; got ${result.issues}",
            )
        }

    @Test
    fun `invalid preserveAspectRatio on image falls back to DEFAULT and warns`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><image href="icon.png" preserveAspectRatio="bogus"/></svg>""")
            val img =
                assertIs<SvgImage>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(
                expected = PreserveAspectRatio.DEFAULT,
                actual = img.preserveAspectRatio,
                message = "invalid value on <image> must fall back to DEFAULT",
            )
            assertEquals(
                expected = 1,
                actual = result.issues.count { it.severity == Severity.Warning && "preserveAspectRatio" in it.message },
                message = "exactly one preserveAspectRatio warning expected; got ${result.issues}",
            )
        }

    // ---- Pin set B: the canonical phrasing, funneled through readAttr ----

    @Test
    fun `invalid preserveAspectRatio warning uses the canonical treating-as-unset phrasing`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg preserveAspectRatio="bogus"/>""")
            assertTrue(
                actual =
                    result.issues.any {
                        it.severity == Severity.Warning &&
                            it.message == """could not parse preserveAspectRatio="bogus"; treating as unset"""
                    },
                message = "expected the canonical readAttr phrasing for preserveAspectRatio; got ${result.issues}",
            )
        }

    // ---- Pin set C: inherit short-circuits to DEFAULT with no warning ----

    @Test
    fun `preserveAspectRatio inherit falls back to DEFAULT without warning`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg preserveAspectRatio="inherit"/>""")
            assertEquals(
                expected = PreserveAspectRatio.DEFAULT,
                actual = result.doc.root.preserveAspectRatio,
                message = "inherit unsets the read, so the caller-side DEFAULT applies",
            )
            assertTrue(
                actual = result.issues.none { it.severity == Severity.Warning },
                message = "inherit is legal and must not warn; got ${result.issues}",
            )
        }
}
