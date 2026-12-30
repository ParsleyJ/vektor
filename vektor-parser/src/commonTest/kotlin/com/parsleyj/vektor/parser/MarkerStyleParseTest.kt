package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.SvgRect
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
            val result = roundTrip("""<svg><g marker="url(#m)"><rect width="10" height="10" marker="none"/></g></svg>""")
            for (name in listOf("marker-start", "marker-mid", "marker-end")) {
                assertTrue("""$name="none"""" in result.written, result.written)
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
                        """<svg><style>.target { marker: none } #winner { marker-start: url(#m) }</style><rect width="10" height="10" $attributes/></svg>""",
                    )
                val rect =
                    result.doc.root.children
                        .filterIsInstance<SvgRect>()
                        .single()
                assertEquals(expected, listOf(rect.style.markerStart, rect.style.markerMid, rect.style.markerEnd), attributes)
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
                    """<svg><rect width="10" height="10" marker-start="url(#m)"/></svg>""",
                )
            val rect =
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                    "root child must be the rect; issues: ${result.issues}",
                )
            assertEquals(
                "m",
                rect.style.markerStart,
                "marker-start url(#m) must store bare id 'm'; got ${rect.style.markerStart}",
            )
            assertNull(
                rect.style.markerMid,
                "markerMid must be null when only marker-start is set; got ${rect.style.markerMid}",
            )
            assertNull(
                rect.style.markerEnd,
                "markerEnd must be null when only marker-start is set; got ${rect.style.markerEnd}",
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
                    """<svg><rect width="10" height="10" marker="url(#m)"/></svg>""",
                )
            val rect =
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                    "root child must be the rect; issues: ${result.issues}",
                )
            assertEquals(
                "m",
                rect.style.markerStart,
                "shorthand url(#m) must set markerStart to 'm'; got ${rect.style.markerStart}",
            )
            assertEquals(
                "m",
                rect.style.markerMid,
                "shorthand url(#m) must set markerMid to 'm'; got ${rect.style.markerMid}",
            )
            assertEquals(
                "m",
                rect.style.markerEnd,
                "shorthand url(#m) must set markerEnd to 'm'; got ${rect.style.markerEnd}",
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
                    """<svg><rect width="10" height="10" marker-end="none"/></svg>""",
                )
            val rect =
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                    "root child must be the rect; issues: ${result.issues}",
                )
            assertEquals(
                "",
                rect.style.markerEnd,
                "marker-end='none' must override an inherited marker",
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
                    """<svg><rect width="10" height="10" style="marker-start:url(#m)"/></svg>""",
                )
            val rect =
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                    "root child must be the rect; issues: ${result.issues}",
                )
            assertEquals(
                "m",
                rect.style.markerStart,
                "style=\"marker-start:url(#m)\" must store bare id 'm'; got ${rect.style.markerStart}",
            )
            assertTrue(result.issues.isEmpty(), "no issues expected on a clean parse; got ${result.issues}")
        }
}
