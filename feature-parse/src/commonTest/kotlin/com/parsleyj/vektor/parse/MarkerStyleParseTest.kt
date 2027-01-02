package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parser tests for `marker-start` / `marker-mid` / `marker-end` style
 * properties and the `marker` shorthand.
 *
 * The presentation-attribute and `style=""` surfaces are registered in
 * [StyleAttributeReader.styleHandlers] via `urlRefProp` and
 * `markerShorthandProp`. The `url(#id)` value is already parsed via the shared
 * [parseSvgClipRef] grammar, so these tests exercise the wiring into
 * [Style.markerStart] / [Style.markerMid] / [Style.markerEnd].
 *
 * Note: these tests operate on shapes (rect) that reference markers by id,
 * NOT on the marker element itself. They test that the referencing shape's
 * style fields are populated correctly.
 */
class MarkerStyleParseTest {
    @Test
    fun `explicit none survives writing and reparsing`() =
        runTest {
            val result =
                roundTrip(xml = """<svg><g marker="url(#m)"><rect width="10" height="10" marker="none"/></g></svg>""")
            for (name in listOf("marker-start", "marker-mid", "marker-end")) {
                assertTrue(actual = """$name="none"""" in result.written, message = result.written)
            }
        }

    @Test
    fun `none is retained across marker declarations and css priority`() =
        runTest {
            val cases =
                listOf(
                    """marker-start="none" marker-mid="none" marker-end="none"""" to listOf("", "", ""),
                    """marker="none"""" to listOf("", "", ""),
                    """style="marker:none"""" to listOf("", "", ""),
                    """class="target"""" to listOf("", "", ""),
                    """id="winner" class="target"""" to listOf("m", "", ""),
                    """id="winner" class="target" style="marker-start:none !important"""" to listOf("", "", ""),
                )
            for (case in cases) {
                val attributes = case.first
                val expected = case.second
                val result =
                    VektorParser.parse(
                        xml = """<svg><style>.target { marker: none } #winner { marker-start: url(#m) }</style><rect width="10" height="10" $attributes/></svg>""",
                    )
                val rect =
                    result.doc.root.children
                        .filterIsInstance<SvgRect>()
                        .single()
                assertEquals(
                    expected = expected,
                    actual = listOf(rect.style.markerStart, rect.style.markerMid, rect.style.markerEnd),
                    message = attributes,
                )
            }
        }

    // =========================================================================
    // S1 — marker-start presentation attribute: bare id stored, others null
    // =========================================================================

    @Test
    fun `marker-start presentation attribute stores bare id and leaves mid and end null`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="10" height="10" marker-start="url(#m)"/></svg>""",
                )
            val rect =
                assertIs<SvgRect>(
                    value =
                        result.doc.root.children
                            .single(),
                    message = "root child must be the rect; issues: ${result.issues}",
                )
            assertEquals(
                expected = "m",
                actual = rect.style.markerStart,
                message = "marker-start url(#m) must store bare id 'm'; got ${rect.style.markerStart}",
            )
            assertNull(
                actual = rect.style.markerMid,
                message = "markerMid must be null when only marker-start is set; got ${rect.style.markerMid}",
            )
            assertNull(
                actual = rect.style.markerEnd,
                message = "markerEnd must be null when only marker-start is set; got ${rect.style.markerEnd}",
            )
        }

    // =========================================================================
    // S2 — marker shorthand: fans out to all three longhands
    // =========================================================================

    @Test
    fun `marker shorthand fans out url to all three marker properties`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="10" height="10" marker="url(#m)"/></svg>""",
                )
            val rect =
                assertIs<SvgRect>(
                    value =
                        result.doc.root.children
                            .single(),
                    message = "root child must be the rect; issues: ${result.issues}",
                )
            assertEquals(
                expected = "m",
                actual = rect.style.markerStart,
                message = "shorthand url(#m) must set markerStart to 'm'; got ${rect.style.markerStart}",
            )
            assertEquals(
                expected = "m",
                actual = rect.style.markerMid,
                message = "shorthand url(#m) must set markerMid to 'm'; got ${rect.style.markerMid}",
            )
            assertEquals(
                expected = "m",
                actual = rect.style.markerEnd,
                message = "shorthand url(#m) must set markerEnd to 'm'; got ${rect.style.markerEnd}",
            )
        }

    // =========================================================================
    // S3 — marker-end="none" is distinct from an unset property
    // =========================================================================

    @Test
    fun `marker-end none stores an explicit override`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="10" height="10" marker-end="none"/></svg>""",
                )
            val rect =
                assertIs<SvgRect>(
                    value =
                        result.doc.root.children
                            .single(),
                    message = "root child must be the rect; issues: ${result.issues}",
                )
            assertEquals(
                expected = "",
                actual = rect.style.markerEnd,
                message = "marker-end='none' must override an inherited marker",
            )
        }

    // =========================================================================
    // S4 — same via style="" CSS property surface
    // =========================================================================

    @Test
    fun `marker-start in style attribute stores bare id equivalent to presentation attribute`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="10" height="10" style="marker-start:url(#m)"/></svg>""",
                )
            val rect =
                assertIs<SvgRect>(
                    value =
                        result.doc.root.children
                            .single(),
                    message = "root child must be the rect; issues: ${result.issues}",
                )
            assertEquals(
                expected = "m",
                actual = rect.style.markerStart,
                message = "style=\"marker-start:url(#m)\" must store bare id 'm'; got ${rect.style.markerStart}",
            )
            assertTrue(
                actual = result.issues.isEmpty(),
                message = "no issues expected on a clean parse; got ${result.issues}",
            )
        }
}
