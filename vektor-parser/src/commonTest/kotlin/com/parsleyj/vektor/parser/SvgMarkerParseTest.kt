package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.MarkerOrient
import com.parsleyj.vektor.core.model.MarkerUnits
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgMarker
import com.parsleyj.vektor.parse
import kotlinx.coroutines.test.runTest
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Parser RED tests for `<marker>` element attributes (PAI-9 #185), Increment 1.
 *
 * All tests in this file fail because [parseMarker] is a TODO stub: it ignores
 * every attribute except id/style/transform and always produces default values
 * (`markerWidth=3`, `markerHeight=3`, `orient=Angle(0f)`, `markerUnits=STROKE_WIDTH`,
 * `viewBox=null`, `refX=0`, `refY=0`). The coercion helpers [parseSvgMarkerUnits]
 * and [parseSvgOrient] throw TODO. Once GREEN implements all three, every test
 * here passes.
 *
 * Tests P1–P5 exercise the full set of marker attributes; P6 is the default-
 * attribute guard. P7 pins percent-unit preservation.
 */
class SvgMarkerParseTest {
    // =========================================================================
    // P1 — all attributes populated: units, orient, viewBox, ref, size
    // RED: parseMarker stub ignores every attr; parseSvgMarkerUnits/parseSvgOrient
    //      throw NotImplementedError, so the whole parse crashes or falls back
    //      to defaults everywhere.
    // =========================================================================

    @Test
    fun `marker with all attrs produces correct markerUnits orient viewBox ref and size`() =
        runTest {
            val result =
                parse(
                    """
                    <svg>
                      <marker id="m" refX="2" refY="3" markerWidth="6" markerHeight="4"
                              orient="auto" markerUnits="userSpaceOnUse" viewBox="0 0 10 10">
                        <circle cx="0" cy="0" r="1"/>
                      </marker>
                    </svg>
                    """.trimIndent(),
                )
            val marker =
                assertIs<SvgMarker>(
                    result.doc.root.children
                        .single(),
                    "root child must be the <marker>; issues: ${result.issues}",
                )
            assertEquals("m", marker.id, "id must be 'm'")
            assertEquals(
                MarkerUnits.USER_SPACE_ON_USE,
                marker.markerUnits,
                "markerUnits='userSpaceOnUse' must parse to USER_SPACE_ON_USE; got ${marker.markerUnits}",
            )
            assertIs<MarkerOrient.Auto>(
                marker.orient,
                "orient='auto' must parse to MarkerOrient.Auto; got ${marker.orient}",
            )
            val vb = marker.viewBox.let(::assertNotNull)
            assertEquals(0f, vb.x, "viewBox x must be 0")
            assertEquals(0f, vb.y, "viewBox y must be 0")
            assertEquals(10f, vb.width, "viewBox width must be 10")
            assertEquals(10f, vb.height, "viewBox height must be 10")
            assertEquals(Length(2f, LengthUnit.USER), marker.refX, "refX must be 2 user units")
            assertEquals(Length(3f, LengthUnit.USER), marker.refY, "refY must be 3 user units")
            assertEquals(Length(6f, LengthUnit.USER), marker.markerWidth, "markerWidth must be 6")
            assertEquals(Length(4f, LengthUnit.USER), marker.markerHeight, "markerHeight must be 4")
            assertIs<SvgCircle>(
                marker.children.single(),
                "child circle must survive into the marker's children",
            )
        }

    // =========================================================================
    // P2 — orient="45" → Angle(45f); orient="auto-start-reverse" → AutoStartReverse
    // RED: parseSvgOrient throws NotImplementedError.
    // =========================================================================

    @Test
    fun `orient as bare degree number parses to Angle`() =
        runTest {
            val result =
                parse("""<svg><marker id="a" orient="45"/></svg>""")
            val marker =
                assertIs<SvgMarker>(
                    result.doc.root.children
                        .single(),
                    "root child must be the <marker>; issues: ${result.issues}",
                )
            val angle =
                assertIs<MarkerOrient.Angle>(
                    marker.orient,
                    "orient='45' must parse to MarkerOrient.Angle; got ${marker.orient}",
                )
            assertEquals(
                45f,
                angle.degrees,
                absoluteTolerance = 0.01f,
                message = "Angle must be 45 degrees; got ${angle.degrees}",
            )
        }

    @Test
    fun `orient auto-start-reverse parses to AutoStartReverse`() =
        runTest {
            val result =
                parse("""<svg><marker id="b" orient="auto-start-reverse"/></svg>""")
            val marker =
                assertIs<SvgMarker>(
                    result.doc.root.children
                        .single(),
                    "root child must be the <marker>; issues: ${result.issues}",
                )
            assertIs<MarkerOrient.AutoStartReverse>(
                marker.orient,
                "orient='auto-start-reverse' must parse to MarkerOrient.AutoStartReverse; got ${marker.orient}",
            )
        }

    // =========================================================================
    // P3 — markerUnits="strokeWidth" (default keyword) and "bogus" (invalid) → STROKE_WIDTH
    // RED: parseSvgMarkerUnits throws NotImplementedError.
    // =========================================================================

    @Test
    fun `markerUnits strokeWidth keyword parses to STROKE_WIDTH`() =
        runTest {
            val result =
                parse("""<svg><marker id="c" markerUnits="strokeWidth"/></svg>""")
            val marker =
                assertIs<SvgMarker>(
                    result.doc.root.children
                        .single(),
                    "root child must be the <marker>; issues: ${result.issues}",
                )
            assertEquals(
                MarkerUnits.STROKE_WIDTH,
                marker.markerUnits,
                "markerUnits='strokeWidth' must parse to STROKE_WIDTH; got ${marker.markerUnits}",
            )
        }

    @Test
    fun `invalid markerUnits falls back to STROKE_WIDTH default`() =
        runTest {
            val result =
                parse("""<svg><marker id="d" markerUnits="bogus"/></svg>""")
            val marker =
                assertIs<SvgMarker>(
                    result.doc.root.children
                        .single(),
                    "root child must be the <marker>; issues: ${result.issues}",
                )
            assertEquals(
                MarkerUnits.STROKE_WIDTH,
                marker.markerUnits,
                "invalid markerUnits must fall back to STROKE_WIDTH; got ${marker.markerUnits}",
            )
        }

    // =========================================================================
    // P4 — default marker (no attrs): width=3, height=3, orient=Angle(0), units=STROKE_WIDTH,
    //       refX=0, refY=0, viewBox=null.
    // This test PASSES at scaffold because the stub already returns all defaults.
    // Kept as a regression guard — must remain GREEN after GREEN phase.
    // =========================================================================

    @Test
    fun `marker with no attrs has all default values`() =
        runTest {
            val result =
                parse("""<svg><marker id="e"/></svg>""")
            val marker =
                assertIs<SvgMarker>(
                    result.doc.root.children
                        .single(),
                    "root child must be the <marker>; issues: ${result.issues}",
                )
            assertEquals(
                MarkerUnits.STROKE_WIDTH,
                marker.markerUnits,
                "default markerUnits must be STROKE_WIDTH; got ${marker.markerUnits}",
            )
            val angle =
                assertIs<MarkerOrient.Angle>(
                    marker.orient,
                    "default orient must be MarkerOrient.Angle; got ${marker.orient}",
                )
            assertEquals(
                0f,
                angle.degrees,
                absoluteTolerance = 0.001f,
                message = "default orient degrees must be 0; got ${angle.degrees}",
            )
            assertEquals(
                Length(3f, LengthUnit.USER),
                marker.markerWidth,
                "default markerWidth must be 3 USER; got ${marker.markerWidth}",
            )
            assertEquals(
                Length(3f, LengthUnit.USER),
                marker.markerHeight,
                "default markerHeight must be 3 USER; got ${marker.markerHeight}",
            )
            assertEquals(
                Length(0f, LengthUnit.USER),
                marker.refX,
                "default refX must be 0 USER; got ${marker.refX}",
            )
            assertEquals(
                Length(0f, LengthUnit.USER),
                marker.refY,
                "default refY must be 0 USER; got ${marker.refY}",
            )
            assertNull(marker.viewBox, "default viewBox must be null; got ${marker.viewBox}")
        }

    // =========================================================================
    // P5 — markerWidth="50%" preserves PERCENT unit (no resolved value)
    // RED: parseMarker stub always returns default 3 USER for markerWidth.
    // =========================================================================

    @Test
    fun `markerWidth as percentage preserves PERCENT length unit`() =
        runTest {
            val result =
                parse("""<svg><marker id="f" markerWidth="50%"/></svg>""")
            val marker =
                assertIs<SvgMarker>(
                    result.doc.root.children
                        .single(),
                    "root child must be the <marker>; issues: ${result.issues}",
                )
            assertEquals(
                LengthUnit.PERCENT,
                marker.markerWidth.unit,
                "markerWidth='50%' must carry LengthUnit.PERCENT; got ${marker.markerWidth}",
            )
            assertEquals(
                50f,
                marker.markerWidth.value,
                absoluteTolerance = 0.001f,
                message = "markerWidth percent value must be 50; got ${marker.markerWidth.value}",
            )
        }
}
