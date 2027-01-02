package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.MarkerOrient
import com.parsleyj.vektor.document.model.MarkerUnits
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgMarker
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Parser tests for `<marker>` element attributes.
 *
 * Tests P1–P5 exercise the full set of marker attributes; P4 is the default-
 * attribute regression guard. P5 pins percent-unit preservation.
 */
class SvgMarkerParseTest {
    // =========================================================================
    // P1 — all attributes populated: units, orient, viewBox, ref, size
    // =========================================================================

    @Test
    fun `marker with all attrs produces correct markerUnits orient viewBox ref and size`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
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
                    value =
                        result.doc.root.children
                            .single(),
                    message = "root child must be the <marker>; issues: ${result.issues}",
                )
            assertEquals(expected = "m", actual = marker.id, message = "id must be 'm'")
            assertEquals(
                expected = MarkerUnits.USER_SPACE_ON_USE,
                actual = marker.markerUnits,
                message = "markerUnits='userSpaceOnUse' must parse to USER_SPACE_ON_USE; got ${marker.markerUnits}",
            )
            assertIs<MarkerOrient.Auto>(
                value = marker.orient,
                message = "orient='auto' must parse to MarkerOrient.Auto; got ${marker.orient}",
            )
            val vb = marker.viewBox.let(block = ::assertNotNull)
            assertEquals(expected = 0f, actual = vb.x, message = "viewBox x must be 0")
            assertEquals(expected = 0f, actual = vb.y, message = "viewBox y must be 0")
            assertEquals(expected = 10f, actual = vb.width, message = "viewBox width must be 10")
            assertEquals(expected = 10f, actual = vb.height, message = "viewBox height must be 10")
            assertEquals(
                expected = Length(value = 2f, unit = LengthUnit.USER),
                actual = marker.refX,
                message = "refX must be 2 user units",
            )
            assertEquals(
                expected = Length(value = 3f, unit = LengthUnit.USER),
                actual = marker.refY,
                message = "refY must be 3 user units",
            )
            assertEquals(
                expected = Length(value = 6f, unit = LengthUnit.USER),
                actual = marker.markerWidth,
                message = "markerWidth must be 6",
            )
            assertEquals(
                expected = Length(value = 4f, unit = LengthUnit.USER),
                actual = marker.markerHeight,
                message = "markerHeight must be 4",
            )
            assertIs<SvgCircle>(
                value = marker.children.single(),
                message = "child circle must survive into the marker's children",
            )
        }

    // =========================================================================
    // P2 — orient="45" → Angle(45f); orient="auto-start-reverse" → AutoStartReverse
    // =========================================================================

    @Test
    fun `orient as bare degree number parses to Angle`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><marker id="a" orient="45"/></svg>""")
            val marker =
                assertIs<SvgMarker>(
                    value =
                        result.doc.root.children
                            .single(),
                    message = "root child must be the <marker>; issues: ${result.issues}",
                )
            val angle =
                assertIs<MarkerOrient.Angle>(
                    value = marker.orient,
                    message = "orient='45' must parse to MarkerOrient.Angle; got ${marker.orient}",
                )
            assertEquals(
                expected = 45f,
                actual = angle.degrees,
                absoluteTolerance = 0.01f,
                message = "Angle must be 45 degrees; got ${angle.degrees}",
            )
        }

    @Test
    fun `orient auto-start-reverse parses to AutoStartReverse`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><marker id="b" orient="auto-start-reverse"/></svg>""")
            val marker =
                assertIs<SvgMarker>(
                    value =
                        result.doc.root.children
                            .single(),
                    message = "root child must be the <marker>; issues: ${result.issues}",
                )
            assertIs<MarkerOrient.AutoStartReverse>(
                value = marker.orient,
                message = "orient='auto-start-reverse' must parse to MarkerOrient.AutoStartReverse; got ${marker.orient}",
            )
        }

    // =========================================================================
    // P3 — markerUnits="strokeWidth" (default keyword) and "bogus" (invalid) → STROKE_WIDTH
    // =========================================================================

    @Test
    fun `markerUnits strokeWidth keyword parses to STROKE_WIDTH`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><marker id="c" markerUnits="strokeWidth"/></svg>""")
            val marker =
                assertIs<SvgMarker>(
                    value =
                        result.doc.root.children
                            .single(),
                    message = "root child must be the <marker>; issues: ${result.issues}",
                )
            assertEquals(
                expected = MarkerUnits.STROKE_WIDTH,
                actual = marker.markerUnits,
                message = "markerUnits='strokeWidth' must parse to STROKE_WIDTH; got ${marker.markerUnits}",
            )
        }

    @Test
    fun `invalid markerUnits falls back to STROKE_WIDTH default`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><marker id="d" markerUnits="bogus"/></svg>""")
            val marker =
                assertIs<SvgMarker>(
                    value =
                        result.doc.root.children
                            .single(),
                    message = "root child must be the <marker>; issues: ${result.issues}",
                )
            assertEquals(
                expected = MarkerUnits.STROKE_WIDTH,
                actual = marker.markerUnits,
                message = "invalid markerUnits must fall back to STROKE_WIDTH; got ${marker.markerUnits}",
            )
        }

    // =========================================================================
    // P4 — default marker (no attrs): width=3, height=3, orient=Angle(0), units=STROKE_WIDTH,
    //       refX=0, refY=0, viewBox=null.
    // Regression guard: all defaults must hold regardless of other attribute changes.
    // =========================================================================

    /** @covers SVG11.11.6.2.02, SVG11.11.6.2.03, SVG11.11.6.2.06, SVG11.11.6.2.07 */
    @Test
    fun `marker with no attrs has all default values`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><marker id="e"/></svg>""")
            val marker =
                assertIs<SvgMarker>(
                    value =
                        result.doc.root.children
                            .single(),
                    message = "root child must be the <marker>; issues: ${result.issues}",
                )
            assertEquals(
                expected = MarkerUnits.STROKE_WIDTH,
                actual = marker.markerUnits,
                message = "default markerUnits must be STROKE_WIDTH; got ${marker.markerUnits}",
            )
            val angle =
                assertIs<MarkerOrient.Angle>(
                    value = marker.orient,
                    message = "default orient must be MarkerOrient.Angle; got ${marker.orient}",
                )
            assertEquals(
                expected = 0f,
                actual = angle.degrees,
                absoluteTolerance = 0.001f,
                message = "default orient degrees must be 0; got ${angle.degrees}",
            )
            assertEquals(
                expected = Length(value = 3f, unit = LengthUnit.USER),
                actual = marker.markerWidth,
                message = "default markerWidth must be 3 USER; got ${marker.markerWidth}",
            )
            assertEquals(
                expected = Length(value = 3f, unit = LengthUnit.USER),
                actual = marker.markerHeight,
                message = "default markerHeight must be 3 USER; got ${marker.markerHeight}",
            )
            assertEquals(
                expected = Length(value = 0f, unit = LengthUnit.USER),
                actual = marker.refX,
                message = "default refX must be 0 USER; got ${marker.refX}",
            )
            assertEquals(
                expected = Length(value = 0f, unit = LengthUnit.USER),
                actual = marker.refY,
                message = "default refY must be 0 USER; got ${marker.refY}",
            )
            assertNull(actual = marker.viewBox, message = "default viewBox must be null; got ${marker.viewBox}")
        }

    // =========================================================================
    // P5 — markerWidth="50%" preserves PERCENT unit (no resolved value)
    // =========================================================================

    @Test
    fun `markerWidth as percentage preserves PERCENT length unit`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><marker id="f" markerWidth="50%"/></svg>""")
            val marker =
                assertIs<SvgMarker>(
                    value =
                        result.doc.root.children
                            .single(),
                    message = "root child must be the <marker>; issues: ${result.issues}",
                )
            assertEquals(
                expected = LengthUnit.PERCENT,
                actual = marker.markerWidth.unit,
                message = "markerWidth='50%' must carry LengthUnit.PERCENT; got ${marker.markerWidth}",
            )
            assertEquals(
                expected = 50f,
                actual = marker.markerWidth.value,
                absoluteTolerance = 0.001f,
                message = "markerWidth percent value must be 50; got ${marker.markerWidth.value}",
            )
        }
}
