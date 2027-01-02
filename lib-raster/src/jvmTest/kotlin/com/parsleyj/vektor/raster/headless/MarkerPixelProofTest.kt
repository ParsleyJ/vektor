package com.parsleyj.vektor.raster.headless

import com.parsleyj.vektor.raster.rasterizeSvg

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.raster.toRasterPixelMap
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Pixel proof that `<marker>` renderables actually paint after the C11 wiring.
 *
 * The fixture is `with-a-large-stroke.svg` adapted with an explicit
 * `overflow="visible"` on the marker: a star-shaped `<path>` whose
 * `marker-start` / `marker-mid` / `marker-end` all reference a marker that
 * contains an enormous blue `<rect>` (100×100 in marker space, centred on the
 * reference point).  With `markerUnits="strokeWidth"` (the default) and
 * `stroke-width="10"`, each marker unit maps to 5 SVG pixels — so the blue
 * rect spans ≈ ±250 SVG pixels around every vertex, covering the entire 200×200
 * canvas.
 *
 * `overflow="visible"` is REQUIRED for this whole-canvas coverage: the SVG UA
 * stylesheet sets `overflow: hidden` on `<marker>` by default, which would clip
 * each instance to its 2×2-unit viewport box around the vertex and leave
 * pixel (10, 10) on the background. The explicit `visible` disables that clip so
 * the oversized rect can prove the marker renders at all — this is a wiring
 * proof, not the default-clip behaviour (which the resvg suite's
 * `default-clip.svg` / markerUnits fixtures pin).
 *
 * With markers correctly wired:
 *   - Pixel (10, 10) is dominated by BLUE (B ≈ 1, R ≈ 0, G ≈ 0).
 *
 * Before the wiring fix `maybeExpandMarkers` was dead code, so the canvas
 * showed only the green-filled path on a white background:
 *   - Pixel (10, 10) was WHITE (R ≈ 1, G ≈ 1, B ≈ 1).
 *
 * This single assertion is the proof.  It is intentionally coarse — the exact
 * Skia-premultiplied values vary, but the channel dominance (blue vs white) is
 * stable across all platforms that have Skiko available.
 */
class MarkerPixelProofTest {
    private val svgXml: String =
        """
        <svg id="svg1" viewBox="0 0 200 200" xmlns="http://www.w3.org/2000/svg">
            <marker id="marker1" refX="1" refY="1" markerWidth="2" markerHeight="2" overflow="visible">
                <rect id="rect1" x="-50" y="-50" width="100" height="100" fill="blue"/>
            </marker>
            <path id="path1" d="M 100 15 l 50 160 l -130 -100 l 160 0 l -130 100"
                  fill="green" stroke-width="10"
                  marker-start="url(#marker1)" marker-mid="url(#marker1)" marker-end="url(#marker1)"/>
        </svg>
        """.trimIndent()

    /**
     * Pixel (10, 10) must be predominantly BLUE when markers render.
     *
     * The marker rect spans the entire 200×200 canvas (see class KDoc for
     * the calculation). Without the C11 wiring fix this pixel is WHITE
     * (R≈1, G≈1, B≈1); with the fix it is BLUE (B > 0.5, R < 0.5, G < 0.5).
     */
    @Test
    fun `marker-start renders — pixel away from path is blue not white`() {
        val pixels =
            runBlocking {
                VektorRasterizer.rasterizeSvg(
                    xml = svgXml,
                    size = PixelSize(width = 200, height = 200),
                    background = ArgbColor.WHITE,
                )
            }.bitmap.toRasterPixelMap()

        val px = pixels[10, 10]
        // BLUE channel must dominate — the marker painted here.
        assertTrue(
            actual = px.blue > 0.5f,
            message = "expected blue pixel at (10,10) but got R=${px.red} G=${px.green} B=${px.blue}",
        )
        // RED and GREEN must be near zero — this is definitely not white.
        assertTrue(actual = px.red < 0.5f, message = "expected blue pixel at (10,10) but red=${px.red} is too high")
        assertTrue(
            actual = px.green < 0.5f,
            message = "expected blue pixel at (10,10) but green=${px.green} is too high",
        )
    }
}
