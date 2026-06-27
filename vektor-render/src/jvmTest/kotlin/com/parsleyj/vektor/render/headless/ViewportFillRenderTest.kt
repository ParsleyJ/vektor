package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.rasterizeSvg
import com.parsleyj.vektor.render.headless.RenderTestSupport.DEFAULT_EPS
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * RED pixel test for issue #227 — `viewport-fill` render behavior.
 *
 * A root `<svg viewport-fill="blue" ...>` must paint a blue background over the
 * entire viewport before any content is drawn. In the scaffold the attribute is
 * parsed but no renderer action emits the background, so the corner pixel is white
 * (the default [rasterizeSvg] background) rather than blue.
 *
 * The discriminating pixel is a corner far from any content shape. The SVG has a
 * tiny red circle in the centre so the corner (5, 5) on a 64×64 canvas is content-free
 * and must reflect the viewport fill color (blue), not the host background (white).
 *
 * **RED at scaffold:** no viewport-fill rendering exists → corner pixel is white
 * (r≈1, g≈1, b≈1) → `blue > 0.5` assertion fails.
 *
 * **FLAG FOR GREEN:** the blue channel threshold (0.5) and red/green exclusion threshold
 * (0.2) are conservative. Measure the actual corner pixel during GREEN and tighten if Skia
 * premultiplied rounding lands well above 0.5. The white background used by [rasterizeSvg]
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
     *
     * RED at scaffold: no viewport background is emitted → corner is white.
     */
    @Test
    fun `viewport-fill blue paints a blue background at a content-free corner pixel`() {
        val pixels =
            runBlocking {
                rasterizeSvg(
                    xml =
                        """<svg viewBox="0 0 64 64" viewport-fill="blue">""" +
                            """<circle cx="32" cy="32" r="8" fill="red"/>""" +
                            """</svg>""",
                    size = IntSize(64, 64),
                )
            }.bitmap.toPixelMap()
        val corner = pixels[5, 5]
        assertTrue(
            corner.blue > 0.5f,
            "viewport-fill=blue: corner pixel (5,5) must have high blue channel, got $corner",
        )
        assertTrue(
            corner.red < 0.2f,
            "viewport-fill=blue: corner pixel (5,5) must have low red channel, got $corner",
        )
        assertTrue(
            corner.green < 0.2f,
            "viewport-fill=blue: corner pixel (5,5) must have low green channel, got $corner",
        )
    }
}
