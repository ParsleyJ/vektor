package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.GradientUnits
import com.parsleyj.vektor.core.Length
import com.parsleyj.vektor.core.LengthUnit
import com.parsleyj.vektor.core.Paint
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.SpreadMethod
import com.parsleyj.vektor.core.Style
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.core.document
import com.parsleyj.vektor.core.rect
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Pixel evidence for gradient painting: linear endpoint
 * colors, radial center/edge, spreadMethod beyond the vector, the
 * gradientTransform local matrix, focal radials (exact two-point
 * conical on the Skiko-backed JVM), and gradient strokes. 64×64
 * viewBox at 64×64 px over white; samples stay ≥3px from edges.
 */
class GradientRenderTest {
    private fun user(value: Float) = Length(value, LengthUnit.USER)

    @Test
    fun `linear gradient interpolates between endpoint colors`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    defs {
                        linearGradient(id = "g") {
                            stop(0f, TestColors.RED)
                            stop(1f, TestColors.BLUE)
                        }
                    }
                    add(Build.rect(x = 0f, y = 0f, width = 64f, height = 64f, style = Style(fill = Paint.Ref("g"))))
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        // Ramps interpolate in LINEAR light (resvg-pinned): near an
        // endpoint the minority channel is already sRGB_encode(t) —
        // ≈ 0.26 at t = 3.5/64 — so assert channel DOMINANCE rather
        // than near-zero minority values.
        assertTrue(
            px[3, 32].red > 0.85f && px[3, 32].red - px[3, 32].blue > 0.6f,
            "left edge ≈ red; got ${px[3, 32]}",
        )
        assertTrue(
            px[60, 32].blue > 0.85f && px[60, 32].blue - px[60, 32].red > 0.6f,
            "right edge ≈ blue; got ${px[60, 32]}",
        )
        val mid = px[32, 32]
        assertTrue(
            mid.red in 0.2f..0.8f && mid.blue in 0.2f..0.8f,
            "midpoint blends both channels; got $mid",
        )
    }

    @Test
    fun `gradient at half fill opacity blends toward the white background`() {
        // Characterization pin (issue #41): `fill-opacity = 0.5` lands a
        // sub-1 `Gradient.alpha`, which the renderer applies as the
        // gradient draw's layer alpha — the deliberate solid-vs-gradient
        // fork that #41 keeps and documents (it is NOT routed through
        // `withGroupAlpha`). This pins that fork's output so the
        // "document, don't change" decision is guarded: the gradient
        // draw is untouched, so these values must be identical before
        // and after the refactor. Over white at half alpha, each end
        // blends halfway toward the background — the green channel
        // (absent from both stops) is the white bleed at ≈0.5, while red
        // stays dominant on the left and blue on the right.
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    defs {
                        linearGradient(id = "g") {
                            stop(0f, TestColors.RED)
                            stop(1f, TestColors.BLUE)
                        }
                    }
                    add(
                        Build.rect(
                            x = 0f,
                            y = 0f,
                            width = 64f,
                            height = 64f,
                            style = Style(fill = Paint.Ref("g"), fillOpacity = 0.5f),
                        ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        val left = px[3, 32]
        assertTrue(
            left.green in 0.4f..0.6f,
            "left edge: green is the half-strength white bleed ≈0.5; got $left",
        )
        assertTrue(
            left.red > 0.85f && left.red - left.blue > 0.25f,
            "left edge: red dominant after half-alpha blend; got $left",
        )
        val right = px[60, 32]
        assertTrue(
            right.green in 0.4f..0.6f,
            "right edge: green is the half-strength white bleed ≈0.5; got $right",
        )
        assertTrue(
            right.blue > 0.85f && right.blue - right.red > 0.25f,
            "right edge: blue dominant after half-alpha blend; got $right",
        )
    }

    @Test
    fun `radial gradient is white at center and black at the rim`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    defs {
                        radialGradient(id = "g") {
                            stop(0f, TestColors.WHITE)
                            stop(1f, TestColors.BLACK)
                        }
                    }
                    add(Build.rect(x = 0f, y = 0f, width = 64f, height = 64f, style = Style(fill = Paint.Ref("g"))))
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        assertTrue(px[32, 32].red > 0.9f, "center ≈ white; got ${px[32, 32]}")
        // Linear-light ramp: at 4px from the rim t = 28/32, leaving
        // sRGB_encode(0.125) ≈ 0.42 of brightness — assert a strong
        // center→rim falloff instead of near-black.
        assertTrue(
            px[32, 4].red < 0.5f && px[32, 32].red - px[32, 4].red > 0.45f,
            "top rim falls off toward black; got ${px[32, 4]}",
        )
    }

    private fun spreadDoc(spread: SpreadMethod): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                defs {
                    linearGradient(
                        id = "g",
                        x1 = user(24f),
                        y1 = user(0f),
                        x2 = user(40f),
                        y2 = user(0f),
                        gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                        spreadMethod = spread,
                    ) {
                        stop(0f, TestColors.RED)
                        stop(1f, TestColors.BLUE)
                    }
                }
                add(Build.rect(x = 0f, y = 0f, width = 64f, height = 64f, style = Style(fill = Paint.Ref("g"))))
            }
        }

    @Test
    fun `pad and repeat spreads diverge beyond the gradient vector`() {
        val pad = RenderTestSupport.rasterizeToPixels(spreadDoc(SpreadMethod.PAD))
        assertTrue(pad[60, 32].blue > 0.85f, "PAD clamps to the last stop; got ${pad[60, 32]}")
        assertTrue(pad[4, 32].red > 0.85f, "PAD clamps to the first stop; got ${pad[4, 32]}")
        val repeat = RenderTestSupport.rasterizeToPixels(spreadDoc(SpreadMethod.REPEAT))
        // One vector-length past x2 the cycle restarts: x=41..56 maps red→blue again.
        assertTrue(repeat[42, 32].red > 0.7f, "REPEAT restarts at red past x2; got ${repeat[42, 32]}")
    }

    @Test
    fun `gradientTransform rotates the gradient vector`() {
        // Unit-x OBB gradient rotated 90°: the blend runs top→bottom.
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    defs {
                        linearGradient(
                            id = "g",
                            gradientTransform =
                                com.parsleyj.vektor.core.Affine
                                    .rotate((kotlin.math.PI / 2).toFloat()),
                        ) {
                            stop(0f, TestColors.RED)
                            stop(1f, TestColors.BLUE)
                        }
                    }
                    add(Build.rect(x = 0f, y = 0f, width = 64f, height = 64f, style = Style(fill = Paint.Ref("g"))))
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        assertTrue(px[32, 3].red > 0.8f, "top ≈ red; got ${px[32, 3]}")
        assertTrue(px[32, 60].blue > 0.8f, "bottom ≈ blue; got ${px[32, 60]}")
    }

    @Test
    fun `focal radial concentrates the first stop at the focal point`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    defs {
                        radialGradient(
                            id = "g",
                            cx = user(32f),
                            cy = user(32f),
                            r = user(28f),
                            fx = user(12f),
                            fy = user(32f),
                            gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                        ) {
                            stop(0f, TestColors.WHITE)
                            stop(1f, TestColors.BLACK)
                        }
                    }
                    add(Build.rect(x = 0f, y = 0f, width = 64f, height = 64f, style = Style(fill = Paint.Ref("g"))))
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        // Exact two-point conical on Skiko: the focal point is the
        // brightest spot, far from the geometric center.
        assertTrue(px[12, 32].red > 0.9f, "focal point ≈ white; got ${px[12, 32]}")
        assertTrue(
            px[12, 32].red > px[52, 32].red + 0.3f,
            "focal side much brighter than the far side; got ${px[12, 32]} vs ${px[52, 32]}",
        )
    }

    @Test
    fun `strokes paint with gradients too`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    defs {
                        linearGradient(id = "g") {
                            stop(0f, TestColors.RED)
                            stop(1f, TestColors.BLUE)
                        }
                    }
                    add(
                        Build.rect(
                            x = 8f,
                            y = 8f,
                            width = 48f,
                            height = 48f,
                            style =
                                Style(
                                    fill = Paint.None,
                                    stroke = Paint.Ref("g"),
                                    strokeWidth = 8f,
                                ),
                        ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        assertTrue(px[8, 32].red > 0.7f, "left border stroke ≈ red end; got ${px[8, 32]}")
        assertTrue(px[56, 32].blue > 0.7f, "right border stroke ≈ blue end; got ${px[56, 32]}")
        assertTrue(px[32, 32].red > 0.95f && px[32, 32].green > 0.95f, "center unfilled; got ${px[32, 32]}")
    }
}
