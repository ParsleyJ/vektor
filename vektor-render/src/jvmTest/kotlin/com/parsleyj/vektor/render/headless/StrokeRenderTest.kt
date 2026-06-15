package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.Paint
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.Style
import com.parsleyj.vektor.rasterize
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue
import com.parsleyj.vektor.core.Color as VektorColor

/**
 * Pixel-evidence tests for stroke rendering in [ComposeCanvasRenderer].
 *
 * All tests rasterize a 64x64 viewBox doc onto a 64x64 white-background
 * canvas and sample individual pixels to verify stroke placement and
 * fill-none behaviour. Pixel coordinates are in the output bitmap space
 * (origin top-left, x right, y down).
 *
 * Geometry: a rect with x=16, y=16, width=32, height=32.
 * Stroke width = 8, centered on the path edge:
 *   - Top edge at viewBox y=16 → stroke spans y=12..20.
 *   - Bottom edge at viewBox y=48 → stroke spans y=44..52.
 *   - Left edge at viewBox x=16 → stroke spans x=12..20.
 *   - Right edge at viewBox x=48 → stroke spans x=44..52.
 *   - Interior of the rect (e.g. centre 32,32) has no fill (Paint.None)
 *     and no stroke → white background shines through.
 *
 */
class StrokeRenderTest {
    // ---- fixtures ------------------------------------------------------

    /**
     * Solid red stroke, fill=none, strokeWidth=8, default cap/join.
     * viewBox 0 0 64 64; rect x=16 y=16 w=32 h=32.
     */
    private fun redStrokeNoFillDoc() =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                rect(
                    x = 16f,
                    y = 16f,
                    width = 32f,
                    height = 32f,
                    style =
                        Style(
                            fill = Paint.None,
                            stroke = Paint.Solid(VektorColor.Resolved(1f, 0f, 0f, 1f)),
                            strokeWidth = 8f,
                        ),
                )
            }
        }

    /**
     * Solid red stroke at 50% opacity, fill=none, strokeWidth=8.
     * Over a white background, alpha-blending yields
     * composited red ≈ 1.0, green ≈ 0.5, blue ≈ 0.5.
     */
    private fun redStrokeHalfOpacityDoc() =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                rect(
                    x = 16f,
                    y = 16f,
                    width = 32f,
                    height = 32f,
                    style =
                        Style(
                            fill = Paint.None,
                            stroke = Paint.Solid(VektorColor.Resolved(1f, 0f, 0f, 1f)),
                            strokeWidth = 8f,
                            strokeOpacity = 0.5f,
                        ),
                )
            }
        }

    // ---- tests ---------------------------------------------------------

    /**
     * The top-edge midpoint (32, 16) sits at the geometric center of the
     * stroke band (y 12..20). Fill is [Paint.None], so the rendered color
     * must come entirely from the stroke.
     */
    @Test
    fun `stroke edge midpoint pixel is red for solid red stroke`() {
        val bitmap =
            runBlocking {
                rasterize(redStrokeNoFillDoc(), IntSize(64, 64), background = Color.White)
            }
        val pixels = bitmap.toPixelMap()
        val px = pixels[32, 16]
        assertTrue(px.red > 0.5f, "expected red channel > 0.5 at stroke midpoint (32,16), got $px")
        assertTrue(px.green < 0.2f, "expected green channel < 0.2 at stroke midpoint (32,16), got $px")
        assertTrue(px.blue < 0.2f, "expected blue channel < 0.2 at stroke midpoint (32,16), got $px")
    }

    /**
     * The interior center (32, 32) is inside the rect boundary and away
     * from all stroke bands. Fill is [Paint.None]. The background (white)
     * must be visible here — no stroke and no fill overlap this pixel.
     */
    @Test
    fun `rect interior center pixel is white when fill is none`() {
        val bitmap =
            runBlocking {
                rasterize(redStrokeNoFillDoc(), IntSize(64, 64), background = Color.White)
            }
        val pixels = bitmap.toPixelMap()
        val px = pixels[32, 32]
        assertTrue(
            px.red > 0.95f && px.green > 0.95f && px.blue > 0.95f,
            "expected white background at interior center (32,32) with fill=none, got $px",
        )
    }

    /**
     * The pixel at (32, 8) is well outside the rect and outside the
     * stroke band (top stroke band covers y 12..20). Nothing should be
     * drawn there — the white background must show through.
     */
    @Test
    fun `pixel outside stroke band is white`() {
        val bitmap =
            runBlocking {
                rasterize(redStrokeNoFillDoc(), IntSize(64, 64), background = Color.White)
            }
        val pixels = bitmap.toPixelMap()
        val px = pixels[32, 8]
        assertTrue(
            px.red > 0.95f && px.green > 0.95f && px.blue > 0.95f,
            "expected white background at (32,8) outside stroke band, got $px",
        )
    }

    /**
     * With `stroke-opacity = 0.5` and a red stroke composited over a white
     * background the Porter-Duff "over" blend gives:
     *   R_out = 1.0 * 0.5 + 1.0 * (1 - 0.5) = 1.0
     *   G_out = 0.0 * 0.5 + 1.0 * (1 - 0.5) = 0.5
     *   B_out = 0.0 * 0.5 + 1.0 * (1 - 0.5) = 0.5
     *
     * The test uses a tolerant band (±0.15) because Skia may pre-multiply
     * alpha before writing to the bitmap.
     */
    @Test
    fun `stroke at 50 percent opacity composites correctly over white background`() {
        // Consumes the shared jvmTest home (RenderTestSupport) as the #52
        // proof-of-wiring: pixels() (real) + assertClose() (TODO until #52
        // green) instead of this file's former local copies.
        val pixels = RenderTestSupport.pixels(redStrokeHalfOpacityDoc())
        // Sample the top-edge midpoint — same center of the stroke band.
        val px = pixels[32, 16]
        // Red channel: near 1.0 (full red contribution).
        RenderTestSupport.assertClose(
            1.0f,
            px.red,
            tolerance = 0.15f,
            message = "red channel at half-opacity stroke midpoint (32,16)",
        )
        // Green channel: near 0.5 (white background bleeds through).
        RenderTestSupport.assertClose(
            0.5f,
            px.green,
            tolerance = 0.15f,
            message = "green channel at half-opacity stroke midpoint (32,16)",
        )
        // Blue channel: near 0.5 (white background bleeds through).
        RenderTestSupport.assertClose(
            0.5f,
            px.blue,
            tolerance = 0.15f,
            message = "blue channel at half-opacity stroke midpoint (32,16)",
        )
    }
}
