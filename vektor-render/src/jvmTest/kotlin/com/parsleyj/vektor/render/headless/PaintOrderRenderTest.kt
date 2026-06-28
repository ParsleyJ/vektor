package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.PaintOrderSlot
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Pixel evidence for `paint-order` (PAI-6).
 *
 * Geometry: 64×64 viewBox; rect at (16, 16) size 32×32; strokeWidth=8 (centered,
 * so ±4 px from the rect boundary); fill=blue, stroke=red, white background.
 *
 * The stroke band on the top edge spans y=12..20. The fill rect spans y=16..48.
 * The INNER half of the top stroke band (y=16..20) is covered by BOTH the fill
 * region and the stroke band — this is the discriminating zone.
 *
 * Probe pixel: (32, 18) — horizontally centred, 2 px below the rect's top edge
 * (y=16), well inside the inner stroke band.
 *
 * - `paint-order: fill stroke` (normal/canonical): fill is drawn first (blue
 *   covers the probe), then stroke is drawn over it (red covers the probe).
 *   Final pixel at (32, 18): RED-dominant.
 * - `paint-order: stroke fill`: stroke is drawn first (red covers the probe),
 *   then fill is drawn over it (blue covers the probe, because the fill rect
 *   extends to y=16 which includes y=18).
 *   Final pixel at (32, 18): BLUE-dominant.
 *
 * At scaffold, [drawShape] is hardcoded fill-then-stroke regardless of
 * [Style.paintOrder]. Both orderings therefore render identically (fill first,
 * stroke over), so BOTH probes at (32, 18) are red.  The `stroke fill` test
 * asserts BLUE-dominant at (32, 18) — this FAILS at scaffold for the right
 * reason (still red). The `fill stroke` test asserts RED-dominant — this
 * PASSES at scaffold (regression guard).
 */
class PaintOrderRenderTest {
    /**
     * `paint-order: fill stroke` (the canonical initial order) — stroke is
     * painted OVER fill, so the inner stroke band at the probe is stroke-coloured
     * (red).
     *
     * PASSES at scaffold (hardcoded fill-then-stroke matches this ordering).
     * Regression guard: must remain green after the GREEN implementation.
     *
     * Probe pixel: (32, 18) — inner top stroke band, 2 px below the rect's top edge.
     */
    @Test
    fun `paint-order normal paints stroke over fill so the overlap band is stroke colored`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    rect(
                        x = 16f,
                        y = 16f,
                        width = 32f,
                        height = 32f,
                        style =
                            Style(
                                fill = Paint.Solid(TestColors.BLUE),
                                stroke = Paint.Solid(TestColors.RED),
                                strokeWidth = 8f,
                                // Canonical order: FILL first, STROKE over it.
                                paintOrder =
                                    persistentListOf(
                                        PaintOrderSlot.FILL,
                                        PaintOrderSlot.STROKE,
                                        PaintOrderSlot.MARKERS,
                                    ),
                            ),
                    )
                }
            }
        val pixels = RenderTestSupport.rasterizeToPixels(doc)

        // Probe at (32, 18): inner top stroke band, inside the fill region.
        // With fill-then-stroke, stroke covers the probe → red.
        val probe = pixels[32, 18]
        assertTrue(
            probe.red > 0.75f,
            "paint-order fill→stroke: probe (32,18) in inner stroke band must be RED-dominant " +
                "(stroke painted over fill); got red=${probe.red} blue=${probe.blue}",
        )
        assertTrue(
            probe.blue < 0.25f,
            "paint-order fill→stroke: probe (32,18) must have LOW blue " +
                "(stroke, not fill, on top); got red=${probe.red} blue=${probe.blue}",
        )
    }

    /**
     * `paint-order: stroke fill` — fill is painted OVER stroke, so the INNER side
     * of the stroke band (within the fill rect) is fill-coloured (blue).
     *
     * FAILS at scaffold: [drawShape] is hardcoded fill-then-stroke, so the probe
     * remains red instead of blue. This is the discriminating RED test.
     *
     * Probe pixel: (32, 18) — inner top stroke band (2 px inside the top rect edge).
     * With stroke-first / fill-second, the fill rect (y=16..48) covers this probe,
     * painting blue over the stroke.
     */
    @Test
    fun `paint-order stroke fill paints fill over stroke so the inner band flips to fill colored`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    rect(
                        x = 16f,
                        y = 16f,
                        width = 32f,
                        height = 32f,
                        style =
                            Style(
                                fill = Paint.Solid(TestColors.BLUE),
                                stroke = Paint.Solid(TestColors.RED),
                                strokeWidth = 8f,
                                // Reversed order: STROKE first, FILL over it.
                                paintOrder =
                                    persistentListOf(
                                        PaintOrderSlot.STROKE,
                                        PaintOrderSlot.FILL,
                                        PaintOrderSlot.MARKERS,
                                    ),
                            ),
                    )
                }
            }
        val pixels = RenderTestSupport.rasterizeToPixels(doc)

        // Probe at (32, 18): inner top stroke band, inside the fill region.
        // With stroke-then-fill, the fill is painted last → blue covers the probe.
        // At scaffold (hardcoded fill-then-stroke), this probe is still RED — test FAILS.
        val probe = pixels[32, 18]
        assertTrue(
            probe.blue > 0.75f,
            "paint-order stroke→fill: probe (32,18) in inner stroke band must be BLUE-dominant " +
                "(fill painted over stroke); got red=${probe.red} blue=${probe.blue}",
        )
        assertTrue(
            probe.red < 0.25f,
            "paint-order stroke→fill: probe (32,18) must have LOW red " +
                "(fill, not stroke, on top); got red=${probe.red} blue=${probe.blue}",
        )
    }
}
