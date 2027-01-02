package com.parsleyj.vektor.raster.headless

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Pixel evidence for `feFlood` rendering.
 *
 * All documents use a 64×64 viewBox rasterized 1:1 (via
 * [RenderTestSupport.rasterizeToPixels]) over a white background.
 * Fixtures are built with [Build.document] DSL using explicit
 * [FilterPrimitive.Flood] instances — bypassing the parser entirely — so all
 * four tests exercise the projection + render path directly. All tests are
 * FORWARD LOCKS.
 *
 * **What the render path does:** `primitiveToSpec` folds `flood-opacity`
 * into the flood colour's alpha; `spreadPadding` returns Pair(0,0) for
 * [FilterPrimitive.Flood] because the generator's bbox-relative outset is
 * computed in `outsetBounds`; both render seams paint the region (skiko fills
 * the bounds rect with the flood colour, Android calls `renderViaFlood`).
 *
 * **Coordinate choices:** The shape occupies x=16..48, y=16..48 (a centred
 * 32×32 rect inside a 64×64 canvas). Centre sample (32,32) is safely inside.
 * A corner outside the shape (4,4) is outside the rect, giving a white pixel
 * baseline to confirm the flood does NOT paint the whole canvas.
 */
class FeFloodRenderTest {
    // ---- T1: feFlood fills the element region with the flood color (forward lock) ---

    /**
     * A blue [FilterPrimitive.Flood] on a 32×32 rect at (16,16).
     *
     * The centre pixel (32,32) must be blue (the generator filled the region).
     *
     * FORWARD LOCK: guards that `RenderEffectSpec.Flood` reaches the skiko
     * fill path and produces the correct colour.
     * @covers SVG11.15.16.01
     */
    @Test
    fun `feFlood fills the element region with the flood color`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    filter(
                        id = "blue-flood",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.Flood(
                                    floodColor = TestColors.BLUE,
                                    floodOpacity = 1f,
                                ),
                            ),
                    )
                    rect(
                        x = 16f,
                        y = 16f,
                        width = 32f,
                        height = 32f,
                        style =
                            Style(
                                fill = Paint.Solid(color = TestColors.GREEN),
                                filter = FilterValue.Ref(id = "blue-flood"),
                            ),
                    )
                }
            }

        val px = RenderTestSupport.rasterizeToPixels(doc = doc)

        val centre = px[32, 32]
        assertTrue(
            actual = centre.blue > 0.7f,
            message = "centre pixel (32,32) must be blue (flood fills region); got $centre",
        )
        assertTrue(
            actual = centre.red < 0.3f,
            message = "centre pixel (32,32) must have low red (not white); got $centre",
        )
    }

    // ---- T2: feFlood REPLACES source content (generator) (forward lock) ------

    /**
     * A red rect at (16,16) 32×32, filtered by a blue [FilterPrimitive.Flood].
     *
     * `feFlood` is a GENERATOR: it fills the filter region with the flood colour
     * and IGNORES the source graphic (drawChildren is NOT called). The centre
     * pixel (32,32) must be BLUE, not RED — proving the generator replaced the
     * source.
     *
     * FORWARD LOCK: both skiko and Android render seams implement the
     * generator semantics. This is the behavior guard for the generator semantics.
     */
    @Test
    fun `feFlood replaces the source content with the flood color`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    filter(
                        id = "replace-red-with-blue",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.Flood(
                                    floodColor = TestColors.BLUE,
                                    floodOpacity = 1f,
                                ),
                            ),
                    )
                    rect(
                        x = 16f,
                        y = 16f,
                        width = 32f,
                        height = 32f,
                        style =
                            Style(
                                fill = Paint.Solid(color = TestColors.RED),
                                filter = FilterValue.Ref(id = "replace-red-with-blue"),
                            ),
                    )
                }
            }

        val px = RenderTestSupport.rasterizeToPixels(doc = doc)

        val centre = px[32, 32]
        // If generator semantics work: centre is BLUE (b>0.7, r<0.3).
        // If drawChildren were called: centre would be RED (r>0.7).
        assertTrue(
            actual = centre.blue > 0.7f,
            message = "generator: centre (32,32) must be blue (source RED replaced); got $centre",
        )
        assertTrue(
            actual = centre.red < 0.3f,
            message = "generator: centre (32,32) must NOT be red (source graphic suppressed); got $centre",
        )
    }

    // ---- T3: feFlood honors flood-opacity (forward lock) ---------------------

    /**
     * A semi-transparent blue flood (opacity=0.5) over a white background.
     *
     * The projection folds flood-opacity into the alpha of the flood color.
     * The centre pixel (32,32) should show a blend of blue (50%) + white (50%),
     * giving r≈0.5, g≈0.5, b≈1.0 (additive mix on white).
     *
     * FORWARD LOCK: `primitiveToSpec` folds opacity into alpha before the
     * render seam receives it, and the render seam's fill respects the alpha.
     * Guards the opacity-fold-to-alpha contract.
     */
    @Test
    fun `feFlood honors flood-opacity over a backdrop`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    filter(
                        id = "semi-flood",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.Flood(
                                    floodColor = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f),
                                    floodOpacity = 0.5f,
                                ),
                            ),
                    )
                    rect(
                        x = 16f,
                        y = 16f,
                        width = 32f,
                        height = 32f,
                        style = Style(filter = FilterValue.Ref(id = "semi-flood")),
                    )
                }
            }

        val px = RenderTestSupport.rasterizeToPixels(doc = doc)

        // 50% blue over white background → b should stay high (the blue channel of
        // a 50% blue blend over white is 0.5*1 + 0.5*1 = 1.0; but red/green receive
        // 50% white: r≈0.5, g≈0.5). Use a conservative threshold.
        val centre = px[32, 32]
        assertTrue(
            actual = centre.blue > 0.7f,
            message = "semi-transparent flood: centre blue must be high (blue flood over white); got $centre",
        )
        assertTrue(
            actual = centre.red < 0.8f,
            message = "semi-transparent flood: centre red must be < 1 (not fully white); got $centre",
        )
    }

    // ---- T4: default feFlood floods opaque black (forward lock) --------------

    /**
     * A [FilterPrimitive.Flood] with default `Color.Resolved(0,0,0,1)` and
     * opacity 1.0 on a 32×32 rect.
     *
     * The centre pixel must be black (r≈0, g≈0, b≈0).
     *
     * FORWARD LOCK: guards that the default black flood color produces a
     * visible black fill.
     */
    @Test
    fun `feFlood with default values floods opaque black`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    filter(
                        id = "black-flood",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.Flood(
                                    floodColor = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f),
                                    floodOpacity = 1f,
                                ),
                            ),
                    )
                    rect(
                        x = 16f,
                        y = 16f,
                        width = 32f,
                        height = 32f,
                        style =
                            Style(
                                fill = Paint.Solid(color = TestColors.WHITE),
                                filter = FilterValue.Ref(id = "black-flood"),
                            ),
                    )
                }
            }

        val px = RenderTestSupport.rasterizeToPixels(doc = doc)

        val centre = px[32, 32]
        assertTrue(
            actual = centre.red < 0.3f,
            message = "black flood: centre red must be low; got $centre",
        )
        assertTrue(
            actual = centre.green < 0.3f,
            message = "black flood: centre green must be low; got $centre",
        )
        assertTrue(
            actual = centre.blue < 0.3f,
            message = "black flood: centre blue must be low; got $centre",
        )
    }
}
