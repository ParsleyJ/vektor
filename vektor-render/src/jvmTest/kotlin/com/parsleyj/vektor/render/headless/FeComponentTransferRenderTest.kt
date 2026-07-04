package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.TransferFunction
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Pixel evidence for `feComponentTransfer` rendering (issue #198, FLT-3).
 *
 * All documents use a 64×64 viewBox rasterized 1:1 (via
 * [RenderTestSupport.rasterizeToPixels]). Fixtures mirror [FeColorMatrixRenderTest]:
 * [Build.document] DSL, [TestColors] palette, coarse channel-dominance assertions.
 *
 * **Why most tests fail now:** the stub in `lutFor` returns the identity ramp
 * for every non-Identity [TransferFunction], so the colour channels pass through
 * unchanged and the filter has no visible effect. Documents are built directly
 * via [Build.document] (bypassing the parser stub), so failures are entirely in
 * the projection `lutFor` stub returning identity.
 *
 * **Forward lock:** the identity-on-all-channels test (T5) passes against the
 * stub — the stub is already identity.
 *
 * **Threshold guidance:** thresholds are COARSE (pass margin ~0.25) because
 * the stub returns the wrong colour channel. GREEN implementors should MEASURE
 * actual values during the green phase; the tests flip RED→GREEN without
 * threshold changes.
 */
class FeComponentTransferRenderTest {
    // ---- T1: linear transfer darkens the blue channel -----------------------

    /**
     * A blue fill ([TestColors.BLUE] = R=0, G=0, B=1) through a
     * [TransferFunction.Linear] on feFuncB with slope=0.5, intercept=0.
     *
     * Expected: blue channel at centre ≈ 0.5 (half of original 1.0).
     * Stub: identity → blue ≈ 1.0 → FAILS on the `blue < 0.65` assertion.
     */
    @Test
    fun `linear transfer darkens the blue channel`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    filter(
                        id = "darken-blue",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.ComponentTransfer(
                                    r = TransferFunction.Identity,
                                    g = TransferFunction.Identity,
                                    b = TransferFunction.Linear(slope = 0.5f, intercept = 0f),
                                    a = TransferFunction.Identity,
                                ),
                            ),
                        // Pin the transfer math itself, not the working space:
                        // under the linearRGB default (issue #196 F5) slope 0.5
                        // halves the LINEAR value, which encodes back to ~0.74
                        // and would defeat the darkening assertion.
                        colorInterpolationLinear = false,
                    )
                    rect(
                        x = 16f,
                        y = 16f,
                        width = 32f,
                        height = 32f,
                        style =
                            Style(
                                fill = Paint.Solid(TestColors.BLUE),
                                filter = FilterValue.Ref("darken-blue"),
                            ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        val centre = px[32, 32]
        // slope=0.5 halves the blue channel; stub leaves it at 1.0.
        assertTrue(
            centre.blue < 0.65f,
            "linear slope=0.5 on blue must darken it; got blue=${centre.blue} at $centre",
        )
        // Red and green remain at their input values (identity on those channels).
        assertTrue(
            centre.red < 0.2f,
            "linear: red channel must stay low (identity); got red=${centre.red} at $centre",
        )
    }

    // ---- T2: table transfer inverts the blue channel ------------------------

    /**
     * A blue fill through [TransferFunction.Table] on feFuncB with values=[1, 0].
     *
     * type=table, n=2 entries: piecewise-linear over [0,1].
     * C=1 (full blue) → pinned to last value v[1]=0 → output blue ≈ 0.
     *
     * Stub (identity): blue stays ≈1.0 → FAILS.
     */
    @Test
    fun `table transfer inverts the blue channel`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    filter(
                        id = "invert-blue",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.ComponentTransfer(
                                    r = TransferFunction.Identity,
                                    g = TransferFunction.Identity,
                                    b = TransferFunction.Table(persistentListOf(1f, 0f)),
                                    a = TransferFunction.Identity,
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
                                fill = Paint.Solid(TestColors.BLUE),
                                filter = FilterValue.Ref("invert-blue"),
                            ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        val centre = px[32, 32]
        // table=[1,0]: C=1 → v[1]=0 → blue should be near 0; composites over white.
        // The fill becomes white (R=1,G=1,B=0 mapped+alpha) — blue channel low.
        assertTrue(
            centre.blue < 0.3f,
            "table [1,0] on full-blue input must drive blue toward 0; " +
                "got blue=${centre.blue} at $centre",
        )
    }

    // ---- T3: gamma transfer brightens via offset ----------------------------

    /**
     * A blue fill through [TransferFunction.Gamma] on feFuncB with
     * amplitude=1, exponent=1, offset=0.5.
     *
     * C' = 1·C^1 + 0.5 = C + 0.5, clamped to 1.
     * For full blue (C=1): C' = min(1+0.5, 1) = 1 (clamped, stays fully blue).
     * For a low blue (hard to distinguish on a pure blue).
     *
     * We instead test on a RED fill through feFuncR gamma(amplitude=1, exponent=1, offset=0.4):
     * C=1 (full red) → 1+0.4=1.4 → clamped 1 (stays red — not a useful discriminator).
     *
     * Better: use a DARK RED fill (C≈0.3): gamma(1, 1, 0.4) → 0.3+0.4=0.7 → brighter red.
     * We composite over white background; checking centre red > red without filter.
     *
     * We compare against a control with the same dark fill but no filter (red≈0.3).
     * With offset=0.4, red rises to ≈0.7; we assert red > 0.55.
     * Stub (identity): red stays ≈0.3 → FAILS.
     */
    @Test
    fun `gamma transfer brightens via offset`() {
        val darkRed =
            com.parsleyj.vektor.core.paint.Color
                .Resolved(0.3f, 0f, 0f, 1f)
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    filter(
                        id = "brighten-red",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.ComponentTransfer(
                                    r = TransferFunction.Gamma(amplitude = 1f, exponent = 1f, offset = 0.4f),
                                    g = TransferFunction.Identity,
                                    b = TransferFunction.Identity,
                                    a = TransferFunction.Identity,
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
                                fill = Paint.Solid(darkRed),
                                filter = FilterValue.Ref("brighten-red"),
                            ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        val centre = px[32, 32]
        // gamma(1,1,0.4) on R=0.3 → 0.3+0.4=0.7 → red ≈ 0.7 (above stub's 0.3).
        assertTrue(
            centre.red > 0.55f,
            "gamma(1,1,offset=0.4) on dark red must brighten the red channel; " +
                "got red=${centre.red} at $centre",
        )
    }

    // ---- T4: discrete transfer steps a channel ------------------------------

    /**
     * A blue fill through [TransferFunction.Discrete] on feFuncB with values=[1, 0].
     *
     * n=2 bins: C in [0, 0.5) → v[0]=1; C in [0.5, 1] → v[1]=0.
     * C=1 (full blue) → bin 1 → v[1]=0 → blue output ≈ 0.
     *
     * Stub (identity): blue stays ≈1.0 → FAILS.
     */
    @Test
    fun `discrete transfer steps a channel`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    filter(
                        id = "discrete-blue",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.ComponentTransfer(
                                    r = TransferFunction.Identity,
                                    g = TransferFunction.Identity,
                                    b = TransferFunction.Discrete(persistentListOf(1f, 0f)),
                                    a = TransferFunction.Identity,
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
                                fill = Paint.Solid(TestColors.BLUE),
                                filter = FilterValue.Ref("discrete-blue"),
                            ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        val centre = px[32, 32]
        // discrete[1,0]: full blue → bin 1 → 0 → blue output near 0.
        assertTrue(
            centre.blue < 0.3f,
            "discrete [1,0] on full-blue input must step blue to 0; " +
                "got blue=${centre.blue} at $centre",
        )
    }

    // ---- T5: identity on all channels leaves fill unchanged (FORWARD LOCK) --

    /**
     * A red fill through all-identity ComponentTransfer must not change colour.
     *
     * FORWARD LOCK — the stub is identity, so this passes now. Acts as a
     * regression guard that the identity path (no-op filter) never regresses.
     */
    @Test
    fun `identity on all channels leaves the fill unchanged`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    filter(
                        id = "identity-ct",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.ComponentTransfer(
                                    r = TransferFunction.Identity,
                                    g = TransferFunction.Identity,
                                    b = TransferFunction.Identity,
                                    a = TransferFunction.Identity,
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
                                filter = FilterValue.Ref("identity-ct"),
                            ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        val centre = px[32, 32]
        // Identity filter → red fill stays red.
        assertTrue(
            centre.red > 0.8f,
            "identity filter: centre must stay red-dominant; got $centre",
        )
        assertTrue(
            centre.green < 0.2f,
            "identity filter: centre must have low green; got $centre",
        )
        assertTrue(
            centre.blue < 0.2f,
            "identity filter: centre must have low blue; got $centre",
        )
    }

    // ---- T6: feFuncA table drives fill toward transparency ------------------

    /**
     * A red fill through [TransferFunction.Table] on feFuncA with values=[1, 0].
     *
     * type=table on alpha, n=2 entries: C in [0,1], C=1 → v[1]=0 → alpha=0.
     * A fully-opaque red fill (alpha=1.0) → output alpha ≈ 0 → fully transparent.
     * Composited over white background → centre becomes white (high R, G, B).
     *
     * Stub (identity on alpha): alpha stays 1.0 → fill stays red → R≈1, G≈0 → FAILS.
     */
    @Test
    fun `feFuncA table drives a fill toward transparency`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    filter(
                        id = "transparent-alpha",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.ComponentTransfer(
                                    r = TransferFunction.Identity,
                                    g = TransferFunction.Identity,
                                    b = TransferFunction.Identity,
                                    a = TransferFunction.Table(persistentListOf(1f, 0f)),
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
                                filter = FilterValue.Ref("transparent-alpha"),
                            ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        val centre = px[32, 32]
        // alpha→0 means the fill is transparent; composited over white background →
        // centre should be near-white (high green and blue from background bleed-through).
        // Stub (alpha identity): fill stays opaque red → green≈0, blue≈0 → FAILs.
        assertTrue(
            centre.green > 0.7f,
            "feFuncA table [1,0]: fully-opaque red fill must become transparent " +
                "(background white bleeds through); got green=${centre.green} at $centre",
        )
        assertTrue(
            centre.blue > 0.7f,
            "feFuncA table [1,0]: background must show through; " +
                "got blue=${centre.blue} at $centre",
        )
    }

    // ---- T7: element opacity applies AFTER the filter (issue #198) ----------

    /**
     * The `type=table-on-alpha.svg` scenario: a red fill with element
     * `opacity=0.5` through a [TransferFunction.Table] `[1, 0, 0, 1]` on feFuncA.
     *
     * SVG rendering model (resvg-verified): the filter reads the element's
     * INTRINSIC alpha (1.0 → table end value 1.0 → still opaque), and group
     * opacity multiplies the FILTERED result → half-transparent red over
     * white → centre ≈ (1.0, 0.5, 0.5).
     *
     * Ordering defect (pre-fix): opacity folded into the filter input →
     * table reads α=0.5 → k=1.5 → lerp(v1=0, v2=0)=0 → fully transparent →
     * centre white (green=1.0) → FAILS the closeness assert.
     */
    @Test
    fun `element opacity multiplies the filtered result not the filter input`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    filter(
                        id = "alpha-table",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.ComponentTransfer(
                                    r = TransferFunction.Identity,
                                    g = TransferFunction.Identity,
                                    b = TransferFunction.Identity,
                                    a = TransferFunction.Table(persistentListOf(1f, 0f, 0f, 1f)),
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
                                opacity = 0.5f,
                                filter = FilterValue.Ref("alpha-table"),
                            ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        val centre = px[32, 32]
        RenderTestSupport.assertChannelClose(
            0.5f,
            centre.green,
            message =
                "feFuncA [1,0,0,1] + opacity=0.5: filter must read intrinsic α=1 " +
                    "(stays opaque), THEN opacity halves the result; got $centre",
        )
        RenderTestSupport.assertChannelClose(
            0.5f,
            centre.blue,
            message = "expected half-red over white at centre; got $centre",
        )
        assertTrue(centre.red > 0.8f, "red fill over white must keep red high; got $centre")
    }

    // ---- T8: seam contract — opacity neither dropped nor double-applied -----

    /**
     * An all-[TransferFunction.Identity] feComponentTransfer (lowers to a REAL
     * filter node, so the filtered layer path runs) with element `opacity=0.5`.
     *
     * Expected: exactly a plain half-opacity red over white → (1.0, 0.5, 0.5).
     * Catches both failure modes of the group-alpha layer: opacity dropped
     * (green ≈ 0.0) and opacity applied twice (green ≈ 0.75) — both outside
     * the ±0.15 closeness epsilon.
     */
    @Test
    fun `identity filter composites element opacity like an unfiltered group`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    filter(
                        id = "identity",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.ComponentTransfer(
                                    r = TransferFunction.Identity,
                                    g = TransferFunction.Identity,
                                    b = TransferFunction.Identity,
                                    a = TransferFunction.Identity,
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
                                opacity = 0.5f,
                                filter = FilterValue.Ref("identity"),
                            ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        val centre = px[32, 32]
        RenderTestSupport.assertChannelClose(
            0.5f,
            centre.green,
            message =
                "identity filter + opacity=0.5 must equal a plain 0.5-alpha red " +
                    "(dropped → 0.0, double-applied → 0.75); got $centre",
        )
        RenderTestSupport.assertChannelClose(
            0.5f,
            centre.blue,
            message = "expected half-red over white at centre; got $centre",
        )
        assertTrue(centre.red > 0.8f, "red fill over white must keep red high; got $centre")
    }
}
