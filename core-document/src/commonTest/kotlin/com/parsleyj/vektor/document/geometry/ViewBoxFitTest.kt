package com.parsleyj.vektor.document.geometry

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.MeetOrSlice
import com.parsleyj.vektor.document.geometry.ParAlignment
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.geometry.viewBoxFit
import com.parsleyj.vektor.testsupport.assertAffine
import kotlin.test.Test

/**
 * Pins the [viewBoxFit] math — SVG §7.10 — for all 9 anchor alignments ×
 * {MEET, SLICE}, plus [ParAlignment.NONE], and a non-zero-origin viewBox.
 *
 * Fixture: viewBox = Rect(0, 0, 100, 50), canvas = Size(200, 200).
 *   scaleX = 200/100 = 2.0
 *   scaleY = 200/50  = 4.0
 *
 *   MEET  → uniformScale = min(2, 4) = 2
 *     viewBox content scaled to 200×100 inside a 200×200 canvas.
 *     Horizontal excess = 0  → X anchors are all 0.
 *     Vertical  excess = 100 → YMIN→ty=0, YMID→ty=50, YMAX→ty=100.
 *     Resulting Affine(a=2, b=0, c=0, d=2, e=0, f=ty).
 *
 *   SLICE → uniformScale = max(2, 4) = 4
 *     viewBox content scaled to 400×200, clipping outside the 200×200 canvas.
 *     Horizontal excess = −200 → XMIN→tx=0, XMID→tx=−100, XMAX→tx=−200.
 *     Vertical  excess  = 0   → Y anchors are all 0.
 *     Resulting Affine(a=4, b=0, c=0, d=4, e=tx, f=0).
 *
 *   NONE  → sx = scaleX = 2, sy = scaleY = 4; no shift.
 *     Resulting Affine(a=2, b=0, c=0, d=4, e=0, f=0).
 *
 * Note the cross-pinning: with this fixture, MEET rows cannot distinguish
 * X anchors (horizontal excess is 0) and SLICE rows cannot distinguish Y
 * anchors (vertical excess is 0) — but each alignment's X anchor IS pinned
 * by its SLICE row and its Y anchor by its MEET row. Do not delete rows
 * that look redundant in isolation; the table is only complete as a whole.
 */
class ViewBoxFitTest {
    // ---- shared fixture --------------------------------------------------------

    private val viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 50f)
    private val canvas = Size(width = 200f, height = 200f)

    // ---- NONE ------------------------------------------------------------------

    /** @covers SVG11.7.8.02 */
    @Test
    fun `NONE alignment applies independent X and Y scale factors with no translation`() {
        val fit =
            viewBoxFit(
                viewBox = viewBox,
                canvas = canvas,
                par = PreserveAspectRatio(align = ParAlignment.NONE, meetOrSlice = MeetOrSlice.MEET),
            )
        // sx = 200/100 = 2, sy = 200/50 = 4; no shift.
        assertAffine(a = 2f, b = 0f, c = 0f, d = 4f, e = 0f, f = 0f, actual = fit, label = "NONE")
    }

    // ---- MEET (uniform = 2) — all 9 anchor positions ---------------------------

    /** @covers SVG11.7.8.05 */
    @Test
    fun `XMIN_YMIN MEET anchors at top-left with no translation`() {
        val fit =
            viewBoxFit(
                viewBox = viewBox,
                canvas = canvas,
                par = PreserveAspectRatio(align = ParAlignment.XMIN_YMIN, meetOrSlice = MeetOrSlice.MEET),
            )
        assertAffine(a = 2f, b = 0f, c = 0f, d = 2f, e = 0f, f = 0f, actual = fit, label = "XMIN_YMIN MEET")
    }

    @Test
    fun `XMID_YMIN MEET centers horizontally and anchors at top`() {
        // tx = (200 - 100*2)/2 = 0; ty = 0
        val fit =
            viewBoxFit(
                viewBox = viewBox,
                canvas = canvas,
                par = PreserveAspectRatio(align = ParAlignment.XMID_YMIN, meetOrSlice = MeetOrSlice.MEET),
            )
        assertAffine(a = 2f, b = 0f, c = 0f, d = 2f, e = 0f, f = 0f, actual = fit, label = "XMID_YMIN MEET")
    }

    @Test
    fun `XMAX_YMIN MEET anchors at right edge and top`() {
        // tx = 200 - 100*2 = 0; ty = 0
        val fit =
            viewBoxFit(
                viewBox = viewBox,
                canvas = canvas,
                par = PreserveAspectRatio(align = ParAlignment.XMAX_YMIN, meetOrSlice = MeetOrSlice.MEET),
            )
        assertAffine(a = 2f, b = 0f, c = 0f, d = 2f, e = 0f, f = 0f, actual = fit, label = "XMAX_YMIN MEET")
    }

    @Test
    fun `XMIN_YMID MEET anchors at left and centers vertically`() {
        // tx = 0; ty = (200 - 50*2)/2 = 50
        val fit =
            viewBoxFit(
                viewBox = viewBox,
                canvas = canvas,
                par = PreserveAspectRatio(align = ParAlignment.XMIN_YMID, meetOrSlice = MeetOrSlice.MEET),
            )
        assertAffine(a = 2f, b = 0f, c = 0f, d = 2f, e = 0f, f = 50f, actual = fit, label = "XMIN_YMID MEET")
    }

    /** @covers SVG11.7.8.03 */
    @Test
    fun `XMID_YMID MEET centers in both axes — the default letterbox`() {
        // tx = 0; ty = 50
        val fit =
            viewBoxFit(
                viewBox = viewBox,
                canvas = canvas,
                par = PreserveAspectRatio(align = ParAlignment.XMID_YMID, meetOrSlice = MeetOrSlice.MEET),
            )
        assertAffine(a = 2f, b = 0f, c = 0f, d = 2f, e = 0f, f = 50f, actual = fit, label = "XMID_YMID MEET")
    }

    @Test
    fun `XMAX_YMID MEET anchors at right edge and centers vertically`() {
        // tx = 0; ty = 50
        val fit =
            viewBoxFit(
                viewBox = viewBox,
                canvas = canvas,
                par = PreserveAspectRatio(align = ParAlignment.XMAX_YMID, meetOrSlice = MeetOrSlice.MEET),
            )
        assertAffine(a = 2f, b = 0f, c = 0f, d = 2f, e = 0f, f = 50f, actual = fit, label = "XMAX_YMID MEET")
    }

    @Test
    fun `XMIN_YMAX MEET anchors at left and bottom`() {
        // tx = 0; ty = 200 - 50*2 = 100
        val fit =
            viewBoxFit(
                viewBox = viewBox,
                canvas = canvas,
                par = PreserveAspectRatio(align = ParAlignment.XMIN_YMAX, meetOrSlice = MeetOrSlice.MEET),
            )
        assertAffine(a = 2f, b = 0f, c = 0f, d = 2f, e = 0f, f = 100f, actual = fit, label = "XMIN_YMAX MEET")
    }

    @Test
    fun `XMID_YMAX MEET centers horizontally and anchors at bottom`() {
        // tx = 0; ty = 100
        val fit =
            viewBoxFit(
                viewBox = viewBox,
                canvas = canvas,
                par = PreserveAspectRatio(align = ParAlignment.XMID_YMAX, meetOrSlice = MeetOrSlice.MEET),
            )
        assertAffine(a = 2f, b = 0f, c = 0f, d = 2f, e = 0f, f = 100f, actual = fit, label = "XMID_YMAX MEET")
    }

    @Test
    fun `XMAX_YMAX MEET anchors at bottom-right`() {
        // tx = 0; ty = 100
        val fit =
            viewBoxFit(
                viewBox = viewBox,
                canvas = canvas,
                par = PreserveAspectRatio(align = ParAlignment.XMAX_YMAX, meetOrSlice = MeetOrSlice.MEET),
            )
        assertAffine(a = 2f, b = 0f, c = 0f, d = 2f, e = 0f, f = 100f, actual = fit, label = "XMAX_YMAX MEET")
    }

    // ---- SLICE (uniform = 4) — all 9 anchor positions --------------------------

    @Test
    fun `XMIN_YMIN SLICE clips at right and bottom without shifting`() {
        // tx = 0; ty = 0
        val fit =
            viewBoxFit(
                viewBox = viewBox,
                canvas = canvas,
                par = PreserveAspectRatio(align = ParAlignment.XMIN_YMIN, meetOrSlice = MeetOrSlice.SLICE),
            )
        assertAffine(a = 4f, b = 0f, c = 0f, d = 4f, e = 0f, f = 0f, actual = fit, label = "XMIN_YMIN SLICE")
    }

    @Test
    fun `XMID_YMIN SLICE centers the crop horizontally and clips at top`() {
        // tx = (200 - 100*4)/2 = -100; ty = 0
        val fit =
            viewBoxFit(
                viewBox = viewBox,
                canvas = canvas,
                par = PreserveAspectRatio(align = ParAlignment.XMID_YMIN, meetOrSlice = MeetOrSlice.SLICE),
            )
        assertAffine(a = 4f, b = 0f, c = 0f, d = 4f, e = -100f, f = 0f, actual = fit, label = "XMID_YMIN SLICE")
    }

    @Test
    fun `XMAX_YMIN SLICE shows the right edge and clips at top`() {
        // tx = 200 - 100*4 = -200; ty = 0
        val fit =
            viewBoxFit(
                viewBox = viewBox,
                canvas = canvas,
                par = PreserveAspectRatio(align = ParAlignment.XMAX_YMIN, meetOrSlice = MeetOrSlice.SLICE),
            )
        assertAffine(a = 4f, b = 0f, c = 0f, d = 4f, e = -200f, f = 0f, actual = fit, label = "XMAX_YMIN SLICE")
    }

    @Test
    fun `XMIN_YMID SLICE clips at right and centers vertically`() {
        // tx = 0; ty = (200 - 50*4)/2 = 0
        val fit =
            viewBoxFit(
                viewBox = viewBox,
                canvas = canvas,
                par = PreserveAspectRatio(align = ParAlignment.XMIN_YMID, meetOrSlice = MeetOrSlice.SLICE),
            )
        assertAffine(a = 4f, b = 0f, c = 0f, d = 4f, e = 0f, f = 0f, actual = fit, label = "XMIN_YMID SLICE")
    }

    /** @covers SVG11.7.8.04 */
    @Test
    fun `XMID_YMID SLICE crops symmetrically on both axes`() {
        // tx = -100; ty = 0
        val fit =
            viewBoxFit(
                viewBox = viewBox,
                canvas = canvas,
                par = PreserveAspectRatio(align = ParAlignment.XMID_YMID, meetOrSlice = MeetOrSlice.SLICE),
            )
        assertAffine(a = 4f, b = 0f, c = 0f, d = 4f, e = -100f, f = 0f, actual = fit, label = "XMID_YMID SLICE")
    }

    @Test
    fun `XMAX_YMID SLICE shows right edge and centers vertically`() {
        // tx = -200; ty = 0
        val fit =
            viewBoxFit(
                viewBox = viewBox,
                canvas = canvas,
                par = PreserveAspectRatio(align = ParAlignment.XMAX_YMID, meetOrSlice = MeetOrSlice.SLICE),
            )
        assertAffine(a = 4f, b = 0f, c = 0f, d = 4f, e = -200f, f = 0f, actual = fit, label = "XMAX_YMID SLICE")
    }

    @Test
    fun `XMIN_YMAX SLICE clips right side with no vertical shift`() {
        // tx = 0; ty = 0 (vertical excess is zero under SLICE)
        val fit =
            viewBoxFit(
                viewBox = viewBox,
                canvas = canvas,
                par = PreserveAspectRatio(align = ParAlignment.XMIN_YMAX, meetOrSlice = MeetOrSlice.SLICE),
            )
        assertAffine(a = 4f, b = 0f, c = 0f, d = 4f, e = 0f, f = 0f, actual = fit, label = "XMIN_YMAX SLICE")
    }

    @Test
    fun `XMID_YMAX SLICE centers horizontally and shows bottom edge`() {
        // tx = -100; ty = 0
        val fit =
            viewBoxFit(
                viewBox = viewBox,
                canvas = canvas,
                par = PreserveAspectRatio(align = ParAlignment.XMID_YMAX, meetOrSlice = MeetOrSlice.SLICE),
            )
        assertAffine(a = 4f, b = 0f, c = 0f, d = 4f, e = -100f, f = 0f, actual = fit, label = "XMID_YMAX SLICE")
    }

    @Test
    fun `XMAX_YMAX SLICE shows bottom-right region of content`() {
        // tx = -200; ty = 0
        val fit =
            viewBoxFit(
                viewBox = viewBox,
                canvas = canvas,
                par = PreserveAspectRatio(align = ParAlignment.XMAX_YMAX, meetOrSlice = MeetOrSlice.SLICE),
            )
        assertAffine(a = 4f, b = 0f, c = 0f, d = 4f, e = -200f, f = 0f, actual = fit, label = "XMAX_YMAX SLICE")
    }

    // ---- Non-zero viewBox origin -----------------------------------------------

    @Test
    fun `non-zero viewBox minX and minY are pre-translated before scaling`() {
        // viewBox = Rect(10, 20, 100, 50), canvas = Size(200, 200)
        // scaleX = 2, scaleY = 4; MEET → uniform = 2
        // tx = 0, ty = 50 (XMID_YMID MEET, same excess as base fixture)
        // fit = translate(0, 50) * scale(2, 2) * translate(-10, -20)
        // Affine(2, 0, 0, 2, 0-2*10=−20, 50-2*20=10)
        val vb = Rect(x = 10f, y = 20f, width = 100f, height = 50f)
        val fit =
            viewBoxFit(
                viewBox = vb,
                canvas = canvas,
                par = PreserveAspectRatio(align = ParAlignment.XMID_YMID, meetOrSlice = MeetOrSlice.MEET),
            )
        assertAffine(a = 2f, b = 0f, c = 0f, d = 2f, e = -20f, f = 10f, actual = fit, label = "non-zero origin")
    }

    // ---- resvg canonical case --------------------------------------------------

    /** @covers SVG11.7.7.01 */
    @Test
    fun `200x200 viewBox into 500x500 canvas with DEFAULT par gives uniform 2-5x scale`() {
        // resvg test-suite baseline: every fixture is 500×500 with viewBox 200×200.
        // scaleX = scaleY = 500/200 = 2.5; DEFAULT = XMID_YMID MEET.
        // tx = (500 - 200*2.5)/2 = 0; ty = 0.
        val fit =
            viewBoxFit(
                viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 200f),
                canvas = Size(width = 500f, height = 500f),
                par = PreserveAspectRatio.DEFAULT,
            )
        assertAffine(a = 2.5f, b = 0f, c = 0f, d = 2.5f, e = 0f, f = 0f, actual = fit, label = "resvg 200→500")
    }
}
