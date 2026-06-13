package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.core.Affine
import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.MeetOrSlice
import com.parsleyj.vektor.core.Paint
import com.parsleyj.vektor.core.ParAlignment
import com.parsleyj.vektor.core.PreserveAspectRatio
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.Style
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.documentFit
import com.parsleyj.vektor.rasterize
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail
import com.parsleyj.vektor.core.Color as VektorColor

/**
 * Pins [documentFit] and the end-to-end scaling behaviour of [rasterize]
 * for documents that declare a `viewBox`.
 *
 * All numeric expectations are hand-derived and annotated inline.
 *
 * Affine components for `translate(tx,ty) * scale(sx,sy) * translate(-vx,-vy)`:
 *   a=sx, b=0, c=0, d=sy, e=tx − vx*sx, f=ty − vy*sy
 */
class DocumentFitTest {
    // ---- private assertion helpers -----------------------------------------------

    private val epsilon = 1e-4f

    private fun assertAffine(
        a: Float,
        b: Float,
        c: Float,
        d: Float,
        e: Float,
        f: Float,
        actual: Affine,
        label: String = "",
    ) {
        val pfx = if (label.isEmpty()) "" else "[$label] "
        assertClose(a, actual.a, "${pfx}a")
        assertClose(b, actual.b, "${pfx}b")
        assertClose(c, actual.c, "${pfx}c")
        assertClose(d, actual.d, "${pfx}d")
        assertClose(e, actual.e, "${pfx}e")
        assertClose(f, actual.f, "${pfx}f")
    }

    private fun assertClose(
        expected: Float,
        actual: Float,
        message: String,
    ) {
        if (abs(expected - actual) > epsilon) {
            fail(
                "$message: expected <$expected> close to <$actual> within <$epsilon>" +
                    " (diff=${abs(expected - actual)})",
            )
        }
    }

    // ---- documentFit: null viewBox -------------------------------------------------

    @Test
    fun `documentFit returns identity when document has no viewBox`() {
        val doc = SvgDocument.placeholder() // placeholder has viewBox = null
        val fit = documentFit(doc, 200, 200)
        assertAffine(a = 1f, b = 0f, c = 0f, d = 1f, e = 0f, f = 0f, actual = fit, label = "null-viewBox")
    }

    // ---- documentFit: default PAR (xMidYMid meet) ----------------------------------

    // viewBox = 0 0 200 200, target = 500×500, default PAR
    //   scaleX = scaleY = 500/200 = 2.5
    //   XMID_YMID MEET → uniform = 2.5; tx = (500 - 200*2.5)/2 = 0; ty = 0
    //   Affine(2.5, 0, 0, 2.5, 0, 0)  — the resvg canonical case
    @Test
    fun `documentFit with default PAR scales uniformly — resvg canonical 200-into-500 case`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 200f))
            }
        val fit = documentFit(doc, 500, 500)
        assertAffine(a = 2.5f, b = 0f, c = 0f, d = 2.5f, e = 0f, f = 0f, actual = fit, label = "default-PAR")
    }

    // ---- documentFit: explicit PAR (xMinYMin slice) --------------------------------

    // viewBox = 0 0 100 50, target = 200×200, preserveAspectRatio="xMinYMin slice"
    //   scaleX = 200/100 = 2, scaleY = 200/50 = 4
    //   SLICE → uniform = max(2, 4) = 4
    //   XMIN → tx = 0; YMIN → ty = 0
    //   Affine(4, 0, 0, 4, 0, 0)
    @Test
    fun `documentFit honours the document own preserveAspectRatio xMinYMin slice`() {
        val doc =
            Build.document {
                svg(
                    viewBox = Rect(0f, 0f, 100f, 50f),
                    preserveAspectRatio = PreserveAspectRatio(ParAlignment.XMIN_YMIN, MeetOrSlice.SLICE),
                )
            }
        val fit = documentFit(doc, 200, 200)
        assertAffine(a = 4f, b = 0f, c = 0f, d = 4f, e = 0f, f = 0f, actual = fit, label = "xMinYMin-slice")
    }

    // ---- end-to-end: rasterize obeys viewBox scaling --------------------------------

    // Document: viewBox 0 0 64 64; filled rect covering x=0..32, y=0..64 (left half).
    // Rasterized at 128×128: documentFit gives scale (2,2), so:
    //   - viewBox x=0..32 maps to canvas x=0..64 (left half of bitmap).
    //   - viewBox x=32..64 maps to canvas x=64..128 (right half of bitmap).
    //
    // Sample inside the scaled rect: pixel (40, 64) → should be fill colour (red).
    // Sample outside (right half):   pixel (90, 64) → should be background (white).
    @Test
    fun `rasterize scales viewBox content to the requested output size`() {
        val fillColor = VektorColor.Resolved(1f, 0f, 0f, 1f) // opaque red
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 32f,
                        height = 64f,
                        style = Style(fill = Paint.Solid(fillColor)),
                    )
                }
            }
        val bitmap =
            runBlocking {
                rasterize(doc, IntSize(128, 128), background = Color.White)
            }
        val pixels = bitmap.toPixelMap()

        // Pixel inside the scaled rect (x=40, y=64 in the 128×128 output):
        //   canvas x=40 corresponds to viewBox x=20 (inside the 0..32 rect). Fill expected.
        val insidePx = pixels[40, 64]
        assertTrue(
            insidePx.red > 0.5f && insidePx.green < 0.2f && insidePx.blue < 0.2f,
            "expected red fill at (40,64) inside the scaled rect, got $insidePx",
        )

        // Pixel outside the rect (x=90, y=64):
        //   canvas x=90 corresponds to viewBox x=45 (outside the 0..32 rect). Background expected.
        val outsidePx = pixels[90, 64]
        assertTrue(
            outsidePx.red > 0.95f && outsidePx.green > 0.95f && outsidePx.blue > 0.95f,
            "expected white background at (90,64) outside the scaled rect, got $outsidePx",
        )
    }
}
