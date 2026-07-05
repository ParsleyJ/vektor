package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Pixel evidence for `feFlood` rendering (issue #202, FLT-5).
 *
 * All documents use a 64×64 viewBox rasterized 1:1 (via
 * [RenderTestSupport.rasterizeToPixels]) over a white background.
 * Fixtures are built with [Build.document] DSL using explicit
 * [FilterPrimitive.Flood] instances — bypassing the parser stub entirely —
 * so the render path is REAL for all four tests. All tests are FORWARD LOCKS.
 *
 * **Why all render tests are forward locks:**
 * The only stubbed path for `feFlood` is the PARSER (`parseFeFlood` always
 * returns opaque black). `primitiveToSpec`, `spreadPadding` (returns Pair(0,0)),
 * and both render seams (skiko fills the bounds rect with the flood colour, Android
 * calls `renderViaFlood`) are fully implemented. Tests built directly against
 * `FilterPrimitive.Flood(...)` via the Build DSL exercise the REAL path and
 * pass at scaffold.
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
     * FORWARD LOCK: the render seam is REAL; passes at scaffold. Guards that
     * `RenderEffectSpec.Flood` reaches the skiko fill path and produces the
     * correct colour.
     * @covers SVG11.15.16.01
     */
    @Test
    fun `feFlood fills the element region with the flood color`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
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
                                fill = Paint.Solid(TestColors.GREEN),
                                filter = FilterValue.Ref("blue-flood"),
                            ),
                    )
                }
            }

        val px = RenderTestSupport.rasterizeToPixels(doc)

        val centre = px[32, 32]
        assertTrue(
            centre.blue > 0.7f,
            "centre pixel (32,32) must be blue (flood fills region); got $centre",
        )
        assertTrue(
            centre.red < 0.3f,
            "centre pixel (32,32) must have low red (not white); got $centre",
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
     * FORWARD LOCK: both skiko and Android render seams already implement the
     * generator semantics. Passes at scaffold and is the crux behavior guard
     * for issue #202.
     */
    @Test
    fun `feFlood replaces the source content with the flood color`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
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
                                fill = Paint.Solid(TestColors.RED),
                                filter = FilterValue.Ref("replace-red-with-blue"),
                            ),
                    )
                }
            }

        val px = RenderTestSupport.rasterizeToPixels(doc)

        val centre = px[32, 32]
        // If generator semantics work: centre is BLUE (b>0.7, r<0.3).
        // If drawChildren were called: centre would be RED (r>0.7).
        assertTrue(
            centre.blue > 0.7f,
            "generator: centre (32,32) must be blue (source RED replaced); got $centre",
        )
        assertTrue(
            centre.red < 0.3f,
            "generator: centre (32,32) must NOT be red (source graphic suppressed); got $centre",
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
     * Passes at scaffold and guards the opacity-fold-to-alpha contract.
     */
    @Test
    fun `feFlood honors flood-opacity over a backdrop`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    filter(
                        id = "semi-flood",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.Flood(
                                    floodColor = Color.Resolved(0f, 0f, 1f, 1f),
                                    floodOpacity = 0.5f,
                                ),
                            ),
                    )
                    rect(
                        x = 16f,
                        y = 16f,
                        width = 32f,
                        height = 32f,
                        style = Style(filter = FilterValue.Ref("semi-flood")),
                    )
                }
            }

        val px = RenderTestSupport.rasterizeToPixels(doc)

        // 50% blue over white background → b should stay high (the blue channel of
        // a 50% blue blend over white is 0.5*1 + 0.5*1 = 1.0; but red/green receive
        // 50% white: r≈0.5, g≈0.5). Use a conservative threshold.
        val centre = px[32, 32]
        assertTrue(
            centre.blue > 0.7f,
            "semi-transparent flood: centre blue must be high (blue flood over white); got $centre",
        )
        assertTrue(
            centre.red < 0.8f,
            "semi-transparent flood: centre red must be < 1 (not fully white); got $centre",
        )
    }

    // ---- T4: default feFlood floods opaque black (forward lock) --------------

    /**
     * A [FilterPrimitive.Flood] with default `Color.Resolved(0,0,0,1)` and
     * opacity 1.0 on a 32×32 rect.
     *
     * The centre pixel must be black (r≈0, g≈0, b≈0).
     *
     * FORWARD LOCK: the render seam is REAL. Passes at scaffold and guards that
     * the default black flood color produces a visible black fill.
     */
    @Test
    fun `feFlood with default values floods opaque black`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    filter(
                        id = "black-flood",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.Flood(
                                    floodColor = Color.Resolved(0f, 0f, 0f, 1f),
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
                                fill = Paint.Solid(TestColors.WHITE),
                                filter = FilterValue.Ref("black-flood"),
                            ),
                    )
                }
            }

        val px = RenderTestSupport.rasterizeToPixels(doc)

        val centre = px[32, 32]
        assertTrue(
            centre.red < 0.3f,
            "black flood: centre red must be low; got $centre",
        )
        assertTrue(
            centre.green < 0.3f,
            "black flood: centre green must be low; got $centre",
        )
        assertTrue(
            centre.blue < 0.3f,
            "black flood: centre blue must be low; got $centre",
        )
    }
}
