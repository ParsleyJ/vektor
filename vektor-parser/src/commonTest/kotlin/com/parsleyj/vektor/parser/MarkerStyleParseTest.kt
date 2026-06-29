package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.parse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parser RED tests for `marker-start` / `marker-mid` / `marker-end` style
 * properties and the `marker` shorthand (PAI-9 #185), Increment 1.
 *
 * The presentation-attribute and `style=""` surfaces are registered in
 * [StyleAttributeReader.styleHandlers] via `urlRefProp` and
 * `markerShorthandProp`. The `url(#id)` value is already parsed via the shared
 * [parseSvgClipRef] grammar, so these tests exercise the wiring into
 * [Style.markerStart] / [Style.markerMid] / [Style.markerEnd].
 *
 * All tests here are RED: the style handlers are registered, but their
 * correct url→bare-id mapping must be exercised through a full parse round-trip,
 * which now routes through the TODO-stubbed parseMarker path for the marker
 * element. The rect/path shapes that carry the marker properties are stubbed in
 * the style reader — the urlRefProp entries are registered but haven't been
 * confirmed in an actual parse result yet.
 *
 * Note: these tests operate on shapes (rect) that reference markers by id,
 * NOT on the marker element itself. They test that the referencing shape's
 * style fields are populated correctly.
 */
class MarkerStyleParseTest {
    // =========================================================================
    // S1 — marker-start presentation attribute: bare id stored, others null
    // RED: wiring exists but untested; asserting markerStart=="m" will fail
    //      if the urlRefProp handler is missing or the url-strip is wrong.
    // =========================================================================

    @Test
    fun `marker-start presentation attribute stores bare id and leaves mid and end null`() =
        runTest {
            val result =
                parse(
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
    // RED: markerShorthandProp registered but not yet confirmed via parse.
    // =========================================================================

    @Test
    fun `marker shorthand fans out url to all three marker properties`() =
        runTest {
            val result =
                parse(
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
    // S3 — marker-end="none" → markerEnd is null (none unsets the property)
    // RED: urlRefProp None branch sets null; not yet confirmed end-to-end.
    // =========================================================================

    @Test
    fun `marker-end none unsets the property to null`() =
        runTest {
            val result =
                parse(
                    """<svg><rect width="10" height="10" marker-end="none"/></svg>""",
                )
            val rect =
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                    "root child must be the rect; issues: ${result.issues}",
                )
            assertNull(
                rect.style.markerEnd,
                "marker-end='none' must leave markerEnd null; got ${rect.style.markerEnd}",
            )
        }

    // =========================================================================
    // S4 — same via style="" CSS property surface
    // RED: style attribute CSS-property path also wired but untested end-to-end.
    // =========================================================================

    @Test
    fun `marker-start in style attribute stores bare id equivalent to presentation attribute`() =
        runTest {
            val result =
                parse(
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
