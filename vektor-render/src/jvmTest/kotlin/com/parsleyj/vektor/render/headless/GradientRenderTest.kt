package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.radialGradient
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.GradientUnits
import com.parsleyj.vektor.document.model.SpreadMethod
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Pixel evidence for gradient painting: linear endpoint
 * colors, radial center/edge, spreadMethod beyond the vector, the
 * gradientTransform local matrix, focal radials (exact two-point
 * conical on the Skiko-backed JVM), and gradient strokes. 64×64
 * viewBox at 64×64 px over white; samples stay ≥3px from edges.
 */
class GradientRenderTest {
    @Test
    fun `linear gradient interpolates between endpoint colors`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    defs {
                        linearGradient(id = "g") {
                            stop(offset = 0f, color = TestColors.RED)
                            stop(offset = 1f, color = TestColors.BLUE)
                        }
                    }
                    rect(x = 0f, y = 0f, width = 64f, height = 64f, style = Style(fill = Paint.Ref(id = "g")))
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        assertTrue(
            actual = px[3, 32].red > 0.85f && px[3, 32].red - px[3, 32].blue > 0.6f,
            message = "left edge ≈ red; got ${px[3, 32]}",
        )
        assertTrue(
            actual = px[60, 32].blue > 0.85f && px[60, 32].blue - px[60, 32].red > 0.6f,
            message = "right edge ≈ blue; got ${px[60, 32]}",
        )
        val mid = px[32, 32]
        assertTrue(
            actual = mid.red in 0.2f..0.8f && mid.blue in 0.2f..0.8f,
            message = "midpoint blends both channels; got $mid",
        )
    }

    @Test
    fun `gradient at half fill opacity blends toward the white background`() {
        // Characterization pin: `fill-opacity = 0.5` lands a
        // sub-1 `Gradient.alpha`, which the renderer applies as the
        // gradient draw's layer alpha — the deliberate solid-vs-gradient
        // fork that is kept and documented (it is NOT routed through
        // `withGroupAlpha`). This pins that fork's output so the
        // "document, don't change" decision is guarded: the gradient
        // draw is untouched, so these values must be identical before
        // and after the refactor. Over white at half alpha, each end
        // blends halfway toward the background — the green channel
        // (absent from both stops) is the white bleed at ≈0.5, while red
        // stays dominant on the left and blue on the right.
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    defs {
                        linearGradient(id = "g") {
                            stop(offset = 0f, color = TestColors.RED)
                            stop(offset = 1f, color = TestColors.BLUE)
                        }
                    }
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 64f,
                        height = 64f,
                        style = Style(fill = Paint.Ref(id = "g"), fillOpacity = 0.5f),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        val left = px[3, 32]
        assertTrue(
            actual = left.green in 0.4f..0.6f,
            message = "left edge: green is the half-strength white bleed ≈0.5; got $left",
        )
        assertTrue(
            actual = left.red > 0.85f && left.red - left.blue > 0.25f,
            message = "left edge: red dominant after half-alpha blend; got $left",
        )
        val right = px[60, 32]
        assertTrue(
            actual = right.green in 0.4f..0.6f,
            message = "right edge: green is the half-strength white bleed ≈0.5; got $right",
        )
        assertTrue(
            actual = right.blue > 0.85f && right.blue - right.red > 0.25f,
            message = "right edge: blue dominant after half-alpha blend; got $right",
        )
    }

    @Test
    fun `radial gradient is white at center and black at the rim`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    defs {
                        radialGradient(id = "g") {
                            stop(offset = 0f, color = TestColors.WHITE)
                            stop(offset = 1f, color = TestColors.BLACK)
                        }
                    }
                    rect(x = 0f, y = 0f, width = 64f, height = 64f, style = Style(fill = Paint.Ref(id = "g")))
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        assertTrue(actual = px[32, 32].red > 0.9f, message = "center ≈ white; got ${px[32, 32]}")
        assertTrue(
            actual = px[32, 4].red < 0.2f,
            message = "top rim falls off toward black; got ${px[32, 4]}",
        )
    }

    @Test
    fun `pad and repeat spreads diverge beyond the gradient vector`() {
        val pad = RenderTestSupport.rasterizeToPixels(doc = spreadDoc(spread = SpreadMethod.PAD))
        assertTrue(actual = pad[60, 32].blue > 0.85f, message = "PAD clamps to the last stop; got ${pad[60, 32]}")
        assertTrue(actual = pad[4, 32].red > 0.85f, message = "PAD clamps to the first stop; got ${pad[4, 32]}")
        val repeat = RenderTestSupport.rasterizeToPixels(doc = spreadDoc(spread = SpreadMethod.REPEAT))
        // One vector-length past x2 the cycle restarts: x=41..56 maps red→blue again.
        assertTrue(
            actual = repeat[42, 32].red > 0.7f,
            message = "REPEAT restarts at red past x2; got ${repeat[42, 32]}",
        )
    }

    @Test
    fun `gradientTransform rotates the gradient vector`() {
        // Unit-x OBB gradient rotated 90°: the blend runs top→bottom.
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    defs {
                        linearGradient(
                            id = "g",
                            gradientTransform =
                                com.parsleyj.vektor.document.geometry.Affine
                                    .rotate(radians = (kotlin.math.PI / 2).toFloat()),
                        ) {
                            stop(offset = 0f, color = TestColors.RED)
                            stop(offset = 1f, color = TestColors.BLUE)
                        }
                    }
                    rect(x = 0f, y = 0f, width = 64f, height = 64f, style = Style(fill = Paint.Ref(id = "g")))
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        assertTrue(actual = px[32, 3].red > 0.8f, message = "top ≈ red; got ${px[32, 3]}")
        assertTrue(actual = px[32, 60].blue > 0.8f, message = "bottom ≈ blue; got ${px[32, 60]}")
    }

    @Test
    fun `focal radial concentrates the first stop at the focal point`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    defs {
                        radialGradient(
                            id = "g",
                            cx = user(value = 32f),
                            cy = user(value = 32f),
                            r = user(value = 28f),
                            fx = user(value = 12f),
                            fy = user(value = 32f),
                            gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                        ) {
                            stop(offset = 0f, color = TestColors.WHITE)
                            stop(offset = 1f, color = TestColors.BLACK)
                        }
                    }
                    rect(x = 0f, y = 0f, width = 64f, height = 64f, style = Style(fill = Paint.Ref(id = "g")))
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        // Exact two-point conical on Skiko: the focal point is the
        // brightest spot, far from the geometric center.
        assertTrue(actual = px[12, 32].red > 0.9f, message = "focal point ≈ white; got ${px[12, 32]}")
        assertTrue(
            actual = px[12, 32].red > px[52, 32].red + 0.3f,
            message = "focal side much brighter than the far side; got ${px[12, 32]} vs ${px[52, 32]}",
        )
    }

    @Test
    fun `strokes paint with gradients too`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    defs {
                        linearGradient(id = "g") {
                            stop(offset = 0f, color = TestColors.RED)
                            stop(offset = 1f, color = TestColors.BLUE)
                        }
                    }
                    rect(
                        x = 8f,
                        y = 8f,
                        width = 48f,
                        height = 48f,
                        style =
                            Style(
                                fill = Paint.None,
                                stroke = Paint.Ref(id = "g"),
                                strokeWidth = 8f,
                            ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        assertTrue(actual = px[8, 32].red > 0.7f, message = "left border stroke ≈ red end; got ${px[8, 32]}")
        assertTrue(actual = px[56, 32].blue > 0.7f, message = "right border stroke ≈ blue end; got ${px[56, 32]}")
        assertTrue(
            actual = px[32, 32].red > 0.95f && px[32, 32].green > 0.95f,
            message = "center unfilled; got ${px[32, 32]}",
        )
    }

    private fun user(value: Float) = Length(value = value, unit = LengthUnit.USER)

    private fun spreadDoc(spread: SpreadMethod): SvgDocument =
        Build.document {
            svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                defs {
                    linearGradient(
                        id = "g",
                        x1 = user(value = 24f),
                        y1 = user(value = 0f),
                        x2 = user(value = 40f),
                        y2 = user(value = 0f),
                        gradientUnits = GradientUnits.USER_SPACE_ON_USE,
                        spreadMethod = spread,
                    ) {
                        stop(offset = 0f, color = TestColors.RED)
                        stop(offset = 1f, color = TestColors.BLUE)
                    }
                }
                rect(x = 0f, y = 0f, width = 64f, height = 64f, style = Style(fill = Paint.Ref(id = "g")))
            }
        }
}
