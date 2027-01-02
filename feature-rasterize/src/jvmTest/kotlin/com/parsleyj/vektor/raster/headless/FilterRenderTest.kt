package com.parsleyj.vektor.raster.headless

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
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
 * Pixel evidence for `<filter>` rendering — subset:
 * `feGaussianBlur` and `feDropShadow`.
 *
 * All docs use a 64×64 viewBox rasterized 1:1 over a white background
 * via [RenderTestSupport.rasterizeToPixels]. Fixtures mirror
 * [GradientRenderTest]: `Build.document { }`, [TestColors],
 * channel-dominance assertions. Bloom / blur is rendered by the Skiko
 * JVM path; the Android path is a documented approximation and is NOT
 * graded here.
 *
 * **Threshold guidance for the GREEN implementor:** the exact channel
 * values depend on the Skia sigma↔stdDeviation mapping and the outset
 * layer size. Run once to read the actual halo falloff; choose a pixel
 * well outside the sharp edge but close enough to have meaningful
 * coverage. Comments below mark each threshold as
 * "MEASURE DURING GREEN" — do not tighten them before verifying.
 */
class FilterRenderTest {
    // ---- Blur spreads colour beyond the sharp edge ----------------------

    /**
     * A red filled circle at (32,32) r=12 on a white 64×64 canvas,
     * blurred with stdDeviation=3.
     *
     * Sharp edge is at x = 32+12 = 44.  We sample:
     *   - px[32,32]: circle centre — must stay predominantly red.
     *   - px[46,32]: 2px OUTSIDE the sharp edge. The shape is RED (r=1)
     *     on a WHITE background (r=1), so the RED channel is 1.0
     *     everywhere and cannot evidence blur. Blur shows up on the
     *     GREEN/BLUE channels instead: a pixel just outside the sharp
     *     edge is pure white (g=b=1.0) without a filter, but with the
     *     blur it picks up red bleed, dropping its green/blue below 1.0.
     *   - Control (`no filter leaves pixel just outside sharp edge as
     *     pure white`): the baseline that makes the green drop meaningful.
     *
     * MEASURED DURING GREEN: with stdDeviation=3 the halo pixel reads
     * green=blue≈0.816 (vs 1.0 white in the control). The 0.9 threshold
     * below is set from that 0.816 reading with ~0.08 margin.
     */
    @Test
    fun `blur spreads colour beyond the sharp edge`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    circle(
                        cx = 32f,
                        cy = 32f,
                        r = 12f,
                        style =
                            Style(
                                fill = Paint.Solid(color = TestColors.RED),
                                filter =
                                    FilterValue.Inline(
                                        primitives = persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 3f)),
                                    ),
                            ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)

        // Centre must be predominantly red (still well within the disc).
        assertTrue(
            actual = px[32, 32].red > 0.85f,
            message = "blur: centre must stay red; got ${px[32, 32]}",
        )

        // A pixel 2px outside the original sharp edge must carry halo coverage.
        // RED is 1.0 everywhere (red shape on white bg), so blur is proven on the
        // GREEN/BLUE channels: the control test shows this pixel is pure white
        // (g=b=1.0) WITHOUT a filter; WITH the blur it picks up red bleed and the
        // green drops well below white.
        // MEASURED green at px[46,32] ≈ 0.816; threshold 0.9 set from that with margin.
        assertTrue(
            actual = px[46, 32].green < 0.9f,
            message =
                "blur: halo must spread red into a pixel that is pure white without the " +
                    "filter, dropping its green below white; got green=${px[46, 32].green} at ${px[46, 32]}",
        )
        // Blue corroborates the spread (red shape bleeds equally into g and b).
        assertTrue(
            actual = px[46, 32].blue < 0.9f,
            message = "blur: halo pixel's blue must also drop below white; got ${px[46, 32]}",
        )
    }

    /**
     * Control test: the SAME circle WITHOUT a filter must leave the pixel
     * at px[46,32] pure white, proving the halo in the blur test is the
     * filter's effect and not an artefact of antialiasing.
     */
    @Test
    fun `no filter leaves pixel just outside sharp edge as pure white`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    circle(
                        cx = 32f,
                        cy = 32f,
                        r = 12f,
                        style = Style(fill = Paint.Solid(color = TestColors.RED)),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        // px[44,32] is ON the sharp edge (antialiasing); px[46,32] is 2px outside.
        // A white background pixel has red=1.0, green=1.0, blue=1.0.
        assertTrue(
            actual = px[46, 32].red > 0.85f && px[46, 32].green > 0.85f && px[46, 32].blue > 0.85f,
            message = "no filter: pixel well outside the circle must be near-white; got ${px[46, 32]}",
        )
    }

    // ---- Drop-shadow adds dark pixels at the offset --------------------

    /**
     * A red square (20×20 at (12,12)) with feDropShadow dx=8 dy=8
     * stdDeviation=2 flood-color=black.
     *
     * Shape occupies x=[12,32], y=[12,32].  Shadow offset +(8,8) places
     * the shadow core rect at x=[20,40], y=[20,40].
     *
     * We sample:
     *   - px[22,22]: inside the shape — must be predominantly red.
     *   - px[36,36]: SOLIDLY inside the shadow core rect ([20,40]×[20,40])
     *     yet OUTSIDE the source rect ([12,32]×[12,32]), so it is pure
     *     shadow ink where the shape itself does not reach. The earlier
     *     sample px[40,40] was the shadow rect's exact corner — only ~16%
     *     Gaussian coverage, luminance ≈ 0.83 (barely darker than white),
     *     so it was a poor witness; (36,36) sits well within the core.
     *
     * MEASURED DURING GREEN: px[36,36] luminance ≈ 0.098 (near-black).
     * The 0.5 threshold below is set from that with a wide margin.
     */
    @Test
    fun `drop-shadow adds dark pixels at the offset`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    rect(
                        x = 12f,
                        y = 12f,
                        width = 20f,
                        height = 20f,
                        style =
                            Style(
                                fill = Paint.Solid(color = TestColors.RED),
                                filter =
                                    FilterValue.Inline(
                                        primitives =
                                            persistentListOf(
                                                FilterPrimitive.DropShadow(
                                                    dx = 8f,
                                                    dy = 8f,
                                                    stdDeviation = 2f,
                                                    floodColor = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f),
                                                    floodOpacity = 1f,
                                                ),
                                            ),
                                    ),
                            ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)

        // Shape interior must still be red.
        assertTrue(
            actual = px[22, 22].red > 0.8f,
            message = "drop-shadow: shape interior must remain red; got ${px[22, 22]}",
        )

        // Shadow core: px at (36,36) is solidly inside the shadow rect [20,40]×[20,40]
        // yet outside the source rect [12,32]×[12,32] — pure shadow ink, must be dark.
        // MEASURED luminance ≈ 0.098; threshold 0.5 set from that with a wide margin.
        val shadow = px[36, 36]
        val luminanceShadow = 0.2126f * shadow.red + 0.7152f * shadow.green + 0.0722f * shadow.blue
        assertTrue(
            actual = luminanceShadow < 0.5f,
            message =
                "drop-shadow: pixel inside the shadow core must be clearly dark; " +
                    "luminance=$luminanceShadow at $shadow",
        )

        // That pixel must NOT be red (it's in shadow, not the fill area).
        assertTrue(
            actual = shadow.red < 0.5f || shadow.green < px[22, 22].red - 0.3f,
            message = "drop-shadow: shadow pixel must not look like the fill colour; got $shadow",
        )
    }

    /**
     * Control: the SAME rect WITHOUT a filter must leave px[40,40] white,
     * confirming the darkness in the drop-shadow test is caused by the filter.
     */
    @Test
    fun `no filter leaves shadow-band pixel as pure white`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    rect(
                        x = 12f,
                        y = 12f,
                        width = 20f,
                        height = 20f,
                        style = Style(fill = Paint.Solid(color = TestColors.RED)),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        // A white background pixel has red=1.0, green=1.0, blue=1.0.
        assertTrue(
            actual = px[40, 40].red > 0.9f && px[40, 40].green > 0.9f && px[40, 40].blue > 0.9f,
            message = "no filter: pixel at (40,40) must be white (shape ends at x=32); got ${px[40, 40]}",
        )
    }

    // ---- opacity ordering on the disabled pass-through path ----

    /**
     * A blur with stdDeviation=0 lowers to a whole-graph PASS-THROUGH (the
     * composed `ImageFilter` is null), taking the unfiltered early-out in the
     * render seam. Element `opacity=0.5` must still apply — the seam owns the
     * group alpha even when the filter chain collapses.
     *
     * Expected: a plain half-opacity red over white → centre ≈ (1.0, 0.5, 0.5).
     * Defect mode: the early-out dropped opacity entirely →
     * fully-opaque red (green ≈ 0.0) → FAILS the closeness assert.
     */
    @Test
    fun `disabled blur pass-through still applies element opacity`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    filter(
                        id = "noop-blur",
                        primitives =
                            persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 0f)),
                    )
                    rect(
                        x = 16f,
                        y = 16f,
                        width = 32f,
                        height = 32f,
                        style =
                            Style(
                                fill = Paint.Solid(color = TestColors.RED),
                                opacity = 0.5f,
                                filter = FilterValue.Ref(id = "noop-blur"),
                            ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        val centre = px[32, 32]
        RenderTestSupport.assertChannelClose(
            expected = 0.5f,
            actual = centre.green,
            message =
                "σ=0 pass-through + opacity=0.5 must equal a plain 0.5-alpha red " +
                    "(dropped opacity → 0.0); got $centre",
        )
        RenderTestSupport.assertChannelClose(
            expected = 0.5f,
            actual = centre.blue,
            message = "expected half-red over white at centre; got $centre",
        )
        assertTrue(actual = centre.red > 0.8f, message = "red fill over white must keep red high; got $centre")
    }
}
