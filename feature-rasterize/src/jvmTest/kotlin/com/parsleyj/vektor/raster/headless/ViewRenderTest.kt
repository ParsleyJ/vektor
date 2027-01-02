package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.raster.headless.RenderTestSupport.DEFAULT_CANVAS
import com.parsleyj.vektor.raster.headless.RenderTestSupport.assertChannelClose
import com.parsleyj.vektor.raster.toRasterPixelMap
import kotlinx.coroutines.runBlocking
import kotlin.test.Test

/**
 * Render-by-view-id integration test for `<view>`.
 *
 * Proves that passing [viewId] to [VektorRasterizer.rasterize] applies the named [SvgView]'s
 * `viewBox` and `preserveAspectRatio` instead of the root's, effectively
 * panning/zooming the canvas to that named viewport.
 *
 * Fixture: a 64×64 SVG (viewBox="0 0 64 64") with a red rect covering the LEFT
 * half (`x=0..32, y=0..64`) and a `<view id="v" viewBox="0 0 32 32"/>`. The view
 * is square (same ratio as the 64×64 canvas), so `xMidYMid meet` scales it 2×
 * with no letterboxing — canvas maps exactly to the top-left 32×32 quadrant,
 * which is solid red.
 *
 *  - Default render (no viewId): canvas x=0..31 is red, x=32..63 is white background.
 *  - Named-view render (viewId="v"): the view's `viewBox="0 0 32 32"` into a 64×64
 *    canvas scales 2× (meet, no letterboxing). The entire canvas maps to the
 *    0..32 × 0..32 region of the SVG, which is fully inside the red rect.
 */
class ViewRenderTest {
    // Left-half red rect; view zooms to the top-left 32×32 square (same AR as canvas)
    private val svgSource =
        """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">""" +
            """<view id="v" viewBox="0 0 32 32"/>""" +
            """<rect x="0" y="0" width="32" height="64" fill="red"/>""" +
            """</svg>"""

    /** @covers SVG11.17.3.2.04 */
    @Test
    fun `rasterize without viewId places red rect in left half of canvas`() {
        val doc = runBlocking { VektorParser.parse(xml = svgSource).doc }
        val pixels = RenderTestSupport.rasterizeToPixels(doc = doc, size = DEFAULT_CANVAS)

        // Centre-left pixel (x=16, y=32): should be red (inside the left-half rect)
        val leftPx = pixels[16, 32]
        assertChannelClose(expected = 1f, actual = leftPx.red, message = "left half: red channel must be 1")
        assertChannelClose(expected = 0f, actual = leftPx.green, message = "left half: green channel must be 0")
        assertChannelClose(expected = 0f, actual = leftPx.blue, message = "left half: blue channel must be 0")

        // Centre-right pixel (x=48, y=32): should be white background (rect ends at x=32)
        val rightPx = pixels[48, 32]
        assertChannelClose(expected = 1f, actual = rightPx.red, message = "right half: red channel must be 1")
        assertChannelClose(expected = 1f, actual = rightPx.green, message = "right half: green channel must be 1")
        assertChannelClose(expected = 1f, actual = rightPx.blue, message = "right half: blue channel must be 1")
    }

    @Test
    fun `rasterize with viewId applies named view viewport so entire canvas is red`() {
        val doc = runBlocking { VektorParser.parse(xml = svgSource).doc }
        val pixels =
            runBlocking {
                VektorRasterizer.rasterize(
                    document = doc,
                    size = PixelSize(width = 64, height = 64),
                    background = ArgbColor.WHITE,
                    viewId = "v",
                )
            }.bitmap.toRasterPixelMap()

        // viewBox="0 0 32 32" into 64×64 canvas → scale 2×, no letterboxing (square ratio).
        // Canvas x=0 → SVG x=0, canvas x=64 → SVG x=32; same for y.
        // The red rect covers SVG x=0..32, y=0..64, so the entire canvas is inside it.
        val centerPx = pixels[32, 32]
        assertChannelClose(expected = 1f, actual = centerPx.red, message = "center: red channel must be 1")
        assertChannelClose(expected = 0f, actual = centerPx.green, message = "center: green channel must be 0")
        assertChannelClose(expected = 0f, actual = centerPx.blue, message = "center: blue channel must be 0")

        val topLeftPx = pixels[4, 4]
        assertChannelClose(expected = 1f, actual = topLeftPx.red, message = "top-left: red channel must be 1")
        assertChannelClose(expected = 0f, actual = topLeftPx.green, message = "top-left: green channel must be 0")
        assertChannelClose(expected = 0f, actual = topLeftPx.blue, message = "top-left: blue channel must be 0")
    }
}
