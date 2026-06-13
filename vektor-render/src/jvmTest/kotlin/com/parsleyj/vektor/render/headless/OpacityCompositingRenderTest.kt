package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.Paint
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.Style
import com.parsleyj.vektor.rasterize
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue
import com.parsleyj.vektor.core.Color as VektorColor

/**
 * Pixel evidence for issue-08 opacity compositing: a translucent group
 * (or a translucent filled+stroked leaf) must composite as ONE layer —
 * overlapping children may not double-darken, and a stroke band may not
 * blend against its own element's fill.
 *
 * All tests rasterize a 64×64 viewBox doc at 64×64 over a white
 * background and sample pixels (origin top-left).
 */
class OpacityCompositingRenderTest {
    private fun assertClose(
        expected: Float,
        actual: Float,
        message: String,
        epsilon: Float = 0.1f,
    ) {
        assertTrue(
            abs(expected - actual) <= epsilon,
            "$message: expected $expected ± $epsilon but got $actual",
        )
    }

    /**
     * Two overlapping opaque green circles under `<g opacity="0.5">`:
     * c1 at (22,32), c2 at (42,32), both r=16 — overlap spans x≈26..38.
     * Spec compositing renders the union once, then applies 0.5 over
     * white: every covered pixel is (0.5, 1.0, 0.5). The pre-issue-08
     * baked approximation gave the overlap (0.25, 1.0, 0.25).
     */
    @Test
    fun `overlapping siblings under a translucent group do not double-darken`() {
        val green = Paint.Solid(VektorColor.Resolved(0f, 1f, 0f, 1f))
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    g(style = Style(opacity = 0.5f)) {
                        circle(cx = 22f, cy = 32f, r = 16f, style = Style(fill = green))
                        circle(cx = 42f, cy = 32f, r = 16f, style = Style(fill = green))
                    }
                }
            }
        val pixels =
            runBlocking {
                rasterize(doc, IntSize(64, 64), background = Color.White)
            }.toPixelMap()

        val overlap = pixels[32, 32]
        val single = pixels[14, 32]
        assertClose(0.5f, overlap.red, "red in the overlap region (single 0.5 composite)")
        assertClose(1.0f, overlap.green, "green in the overlap region")
        assertClose(0.5f, single.red, "red under one circle only")
        assertClose(
            single.red,
            overlap.red,
            "overlap must match single coverage — double-darkening means the group was not layered",
            epsilon = 0.02f,
        )
    }

    /**
     * A blue-filled, red-stroked rect (strokeWidth 8) at `opacity=0.5`:
     * within the layer the opaque stroke covers the fill edge, so the
     * stroke band over the fill (e.g. (32,18)) composites to
     * (1.0, 0.5, 0.5) over white. The baked approximation instead
     * blended the half-alpha stroke against the half-alpha fill,
     * giving (0.75, 0.25, 0.5).
     */
    @Test
    fun `filled and stroked leaf at half opacity composites as one group`() {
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
                                fill = Paint.Solid(VektorColor.Resolved(0f, 0f, 1f, 1f)),
                                stroke = Paint.Solid(VektorColor.Resolved(1f, 0f, 0f, 1f)),
                                strokeWidth = 8f,
                                opacity = 0.5f,
                            ),
                    )
                }
            }
        val pixels =
            runBlocking {
                rasterize(doc, IntSize(64, 64), background = Color.White)
            }.toPixelMap()

        // Stroke band over the fill edge: pure red in-layer, then ×0.5 over white.
        val band = pixels[32, 18]
        assertClose(1.0f, band.red, "red channel in the stroke band")
        assertClose(0.5f, band.green, "green channel in the stroke band (white bleed only)")
        assertClose(0.5f, band.blue, "blue channel in the stroke band — fill must NOT bleed through the stroke")

        // Interior: fill only — same result under either compositing model.
        val interior = pixels[32, 32]
        assertClose(0.5f, interior.red, "red channel in the interior")
        assertClose(0.5f, interior.green, "green channel in the interior")
        assertClose(1.0f, interior.blue, "blue channel in the interior")
    }

    /**
     * Opacity 0 renders nothing: the group's children must leave the
     * white background untouched.
     */
    @Test
    fun `zero-opacity group renders nothing`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    g(style = Style(opacity = 0f)) {
                        circle(
                            cx = 32f,
                            cy = 32f,
                            r = 16f,
                            style = Style(fill = Paint.Solid(VektorColor.Resolved(0f, 1f, 0f, 1f))),
                        )
                    }
                }
            }
        val pixels =
            runBlocking {
                rasterize(doc, IntSize(64, 64), background = Color.White)
            }.toPixelMap()
        val px = pixels[32, 32]
        assertTrue(
            px.red > 0.95f && px.green > 0.95f && px.blue > 0.95f,
            "expected untouched white background under a zero-opacity group, got $px",
        )
    }

    /**
     * A translucent group nested inside another translucent group:
     * layers compose multiplicatively (0.5 × 0.5 = 0.25 effective)
     * without any cascade-side baking.
     */
    @Test
    fun `nested translucent groups stack layer alphas`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    g(style = Style(opacity = 0.5f)) {
                        g(style = Style(opacity = 0.5f)) {
                            circle(
                                cx = 32f,
                                cy = 32f,
                                r = 16f,
                                style = Style(fill = Paint.Solid(VektorColor.Resolved(0f, 1f, 0f, 1f))),
                            )
                        }
                    }
                }
            }
        val pixels =
            runBlocking {
                rasterize(doc, IntSize(64, 64), background = Color.White)
            }.toPixelMap()
        val px = pixels[32, 32]
        // green at effective 0.25 over white: (0.75, 1.0, 0.75).
        assertClose(0.75f, px.red, "red channel under nested 0.5 × 0.5 layers")
        assertClose(1.0f, px.green, "green channel under nested layers")
        assertClose(0.75f, px.blue, "blue channel under nested layers")
    }
}
