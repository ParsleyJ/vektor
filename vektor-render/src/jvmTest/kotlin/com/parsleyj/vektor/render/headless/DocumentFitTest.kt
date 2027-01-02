package com.parsleyj.vektor.render.headless

import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.MeetOrSlice
import com.parsleyj.vektor.document.geometry.ParAlignment
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.geometry.viewBoxFit
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail
import com.parsleyj.vektor.build.document

/**
 * Pins [viewBoxFit] over a document's own root, through the private [documentFit], and the
 * end-to-end scaling behaviour of [VektorRasterizer.rasterize] for documents that declare a
 * `viewBox`.
 *
 * All numeric expectations are hand-derived and annotated inline.
 *
 * Affine components for `translate(tx,ty) * scale(sx,sy) * translate(-vx,-vy)`:
 *   a=sx, b=0, c=0, d=sy, e=tx − vx*sx, f=ty − vy*sy
 */
class DocumentFitTest {
    // ---- private assertion helpers -----------------------------------------------

    private val epsilon = 1e-4f

    // No viewBox: the fit is the density scale alone, which is identity at
    // density 1 and zero padding. A 10×10 red rect in a 20×20 canvas must
    // therefore cover only the top-left quarter, not be scaled up to fill it.
    @Test
    fun `a document without a viewBox draws its user coordinates one to one`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 10f,
                        height = 10f,
                        style = Style(fill = Paint.Solid(color = TestColors.RED)),
                    )
                }
            }
        val pixels = RenderTestSupport.rasterizeToPixels(doc = doc, size = IntSize(width = 20, height = 20))

        val insidePx = pixels[5, 5]
        assertTrue(
            actual = insidePx.red > 0.5f && insidePx.green < 0.2f && insidePx.blue < 0.2f,
            message = "expected red fill at (5,5) inside the unscaled rect, got $insidePx",
        )
        val outsidePx = pixels[15, 15]
        assertTrue(
            actual = outsidePx.red > 0.95f && outsidePx.green > 0.95f && outsidePx.blue > 0.95f,
            message = "expected white background at (15,15) outside the unscaled rect, got $outsidePx",
        )
    }

    // viewBox = 0 0 200 200, target = 500×500, default PAR
    //   scaleX = scaleY = 500/200 = 2.5
    //   XMID_YMID MEET → uniform = 2.5; tx = (500 - 200*2.5)/2 = 0; ty = 0
    //   Affine(2.5, 0, 0, 2.5, 0, 0)  — the resvg canonical case
    @Test
    fun `viewBoxFit with default PAR scales uniformly — resvg canonical 200-into-500 case`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 200f))
            }
        val fit = documentFit(document = doc, width = 500, height = 500)
        assertAffine(a = 2.5f, b = 0f, c = 0f, d = 2.5f, e = 0f, f = 0f, actual = fit, label = "default-PAR")
    }

    // viewBox = 0 0 100 50, target = 200×200, preserveAspectRatio="xMinYMin slice"
    //   scaleX = 200/100 = 2, scaleY = 200/50 = 4
    //   SLICE → uniform = max(2, 4) = 4
    //   XMIN → tx = 0; YMIN → ty = 0
    //   Affine(4, 0, 0, 4, 0, 0)
    @Test
    fun `viewBoxFit honours the document own preserveAspectRatio xMinYMin slice`() {
        val doc =
            Build.document {
                svg(
                    viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 50f),
                    preserveAspectRatio =
                        PreserveAspectRatio(
                            align = ParAlignment.XMIN_YMIN,
                            meetOrSlice = MeetOrSlice.SLICE,
                        ),
                )
            }
        val fit = documentFit(document = doc, width = 200, height = 200)
        assertAffine(a = 4f, b = 0f, c = 0f, d = 4f, e = 0f, f = 0f, actual = fit, label = "xMinYMin-slice")
    }

    // ---- documentFit: default PAR (xMidYMid meet) ----------------------------------

    // Document: viewBox 0 0 64 64; filled rect covering x=0..32, y=0..64 (left half).
    // Rasterized at 128×128: the viewBox fit gives scale (2,2), so:
    //   - viewBox x=0..32 maps to canvas x=0..64 (left half of bitmap).
    //   - viewBox x=32..64 maps to canvas x=64..128 (right half of bitmap).
    //
    // Sample inside the scaled rect: pixel (40, 64) → should be fill colour (red).
    // Sample outside (right half):   pixel (90, 64) → should be background (white).
    @Test
    fun `rasterize scales viewBox content to the requested output size`() {
        val fillColor = TestColors.RED // opaque red
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 32f,
                        height = 64f,
                        style = Style(fill = Paint.Solid(color = fillColor)),
                    )
                }
            }
        val pixels = RenderTestSupport.rasterizeToPixels(doc = doc, size = IntSize(width = 128, height = 128))

        // Pixel inside the scaled rect (x=40, y=64 in the 128×128 output):
        //   canvas x=40 corresponds to viewBox x=20 (inside the 0..32 rect). Fill expected.
        val insidePx = pixels[40, 64]
        assertTrue(
            actual = insidePx.red > 0.5f && insidePx.green < 0.2f && insidePx.blue < 0.2f,
            message = "expected red fill at (40,64) inside the scaled rect, got $insidePx",
        )

        // Pixel outside the rect (x=90, y=64):
        //   canvas x=90 corresponds to viewBox x=45 (outside the 0..32 rect). Background expected.
        val outsidePx = pixels[90, 64]
        assertTrue(
            actual = outsidePx.red > 0.95f && outsidePx.green > 0.95f && outsidePx.blue > 0.95f,
            message = "expected white background at (90,64) outside the scaled rect, got $outsidePx",
        )
    }

    // ---- documentFit: explicit PAR (xMinYMin slice) --------------------------------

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
        val pfx =
            if (label.isEmpty()) {
                ""
            } else {
                "[$label] "
            }
        assertClose(expected = a, actual = actual.a, message = "${pfx}a")
        assertClose(expected = b, actual = actual.b, message = "${pfx}b")
        assertClose(expected = c, actual = actual.c, message = "${pfx}c")
        assertClose(expected = d, actual = actual.d, message = "${pfx}d")
        assertClose(expected = e, actual = actual.e, message = "${pfx}e")
        assertClose(expected = f, actual = actual.f, message = "${pfx}f")
    }

    // ---- end-to-end: rasterize obeys viewBox scaling --------------------------------

    private fun assertClose(
        expected: Float,
        actual: Float,
        message: String,
    ) {
        if (abs(x = expected - actual) > epsilon) {
            fail(
                message =
                    "$message: expected <$expected> close to <$actual> within <$epsilon>" +
                        " (diff=${abs(x = expected - actual)})",
            )
        }
    }
}

/** [viewBoxFit] with the root `viewBox` and `preserveAspectRatio` of [document]. */
private fun documentFit(
    document: SvgDocument,
    width: Int,
    height: Int,
): Affine {
    val viewBox = requireNotNull(value = document.root.viewBox) { "the test document declares a viewBox" }
    return viewBoxFit(
        viewBox = viewBox,
        canvas = Size(width = width.toFloat(), height = height.toFloat()),
        par = document.root.preserveAspectRatio,
    )
}
