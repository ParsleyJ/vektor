package com.parsleyj.vektor.raster.headless

import com.parsleyj.vektor.raster.rasterizeSvg

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.raster.headless.RenderTestSupport.DEFAULT_EPS
import com.parsleyj.vektor.raster.toRasterPixelMap
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Pixel evidence for `viewport-fill` render behavior.
 *
 * A root `<svg viewport-fill="blue" ...>` must paint a blue background over the
 * entire viewport before any content is drawn.
 *
 * The discriminating pixel is a corner far from any content shape. The SVG has a
 * tiny red circle in the centre so the corner (5, 5) on a 64×64 canvas is content-free
 * and must reflect the viewport fill color (blue), not the host background (white).
 * With no viewport background emitted the corner would stay white (r≈1, g≈1, b≈1).
 *
 * **FLAG FOR GREEN:** the blue channel threshold (0.5) and red/green exclusion threshold
 * (0.2) are conservative. Measure the actual corner pixel during GREEN and tighten if Skia
 * premultiplied rounding lands well above 0.5. The white background used by [VektorRasterizer.rasterizeSvg]
 * blends through the viewport fill's opacity=1.0, so a fully opaque blue fill should
 * produce b≈1.0 at the corner.
 */
class ViewportFillRenderTest {
    /**
     * A root `<svg viewport-fill="blue">` renders a blue background; a corner pixel
     * far from any content shape must be predominantly blue, not white.
     *
     * The SVG content is a small red circle at the centre (32, 32) with r=8,
     * so pixel (5, 5) is entirely outside the content and reflects only the
     * viewport fill.
     */
    @Test
    fun `viewport-fill blue paints a blue background at a content-free corner pixel`() {
        val pixels =
            runBlocking {
                VektorRasterizer.rasterizeSvg(
                    xml =
                        """<svg viewBox="0 0 64 64" viewport-fill="blue">""" +
                            """<circle cx="32" cy="32" r="8" fill="red"/>""" +
                            """</svg>""",
                    size = PixelSize(width = 64, height = 64),
                )
            }.bitmap.toRasterPixelMap()
        val corner = pixels[5, 5]
        assertTrue(
            actual = corner.blue > 0.5f,
            message = "viewport-fill=blue: corner pixel (5,5) must have high blue channel, got $corner",
        )
        assertTrue(
            actual = corner.red < 0.2f,
            message = "viewport-fill=blue: corner pixel (5,5) must have low red channel, got $corner",
        )
        assertTrue(
            actual = corner.green < 0.2f,
            message = "viewport-fill=blue: corner pixel (5,5) must have low green channel, got $corner",
        )
    }
}
