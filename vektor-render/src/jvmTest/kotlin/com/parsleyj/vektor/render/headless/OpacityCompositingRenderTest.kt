package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Pixel evidence for opacity compositing: a translucent group
 * (or a translucent filled+stroked leaf) must composite as ONE layer —
 * overlapping children may not double-darken, and a stroke band may not
 * blend against its own element's fill.
 *
 * All tests rasterize a 64×64 viewBox doc at 64×64 over a white
 * background and sample pixels (origin top-left).
 */
class OpacityCompositingRenderTest {
    /**
     * Two overlapping opaque green circles under `<g opacity="0.5">`:
     * c1 at (22,32), c2 at (42,32), both r=16 — overlap spans x≈26..38.
     * Spec compositing renders the union once, then applies 0.5 over
     * white: every covered pixel is (0.5, 1.0, 0.5). The pre-compositing
     * baked approximation gave the overlap (0.25, 1.0, 0.25).
     * @covers SVG11.14.5.02
     */
    @Test
    fun `overlapping siblings under a translucent group do not double-darken`() {
        val green = Paint.Solid(color = TestColors.GREEN)
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    g(style = Style(opacity = 0.5f)) {
                        circle(cx = 22f, cy = 32f, r = 16f, style = Style(fill = green))
                        circle(cx = 42f, cy = 32f, r = 16f, style = Style(fill = green))
                    }
                }
            }
        val pixels = RenderTestSupport.rasterizeToPixels(doc = doc)

        val overlap = pixels[32, 32]
        val single = pixels[14, 32]
        RenderTestSupport.assertChannelClose(
            expected = 0.5f,
            actual = overlap.red,
            message = "red in the overlap region (single 0.5 composite)",
        )
        RenderTestSupport.assertChannelClose(
            expected = 1.0f,
            actual = overlap.green,
            message = "green in the overlap region",
        )
        RenderTestSupport.assertChannelClose(
            expected = 0.5f,
            actual = single.red,
            message = "red under one circle only",
        )
        RenderTestSupport.assertChannelClose(
            expected = single.red,
            actual = overlap.red,
            eps = 0.02f,
            message = "overlap must match single coverage — double-darkening means the group was not layered",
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
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    rect(
                        x = 16f,
                        y = 16f,
                        width = 32f,
                        height = 32f,
                        style =
                            Style(
                                fill = Paint.Solid(color = TestColors.BLUE),
                                stroke = Paint.Solid(color = TestColors.RED),
                                strokeWidth = 8f,
                                opacity = 0.5f,
                            ),
                    )
                }
            }
        val pixels = RenderTestSupport.rasterizeToPixels(doc = doc)

        // Stroke band over the fill edge: pure red in-layer, then ×0.5 over white.
        val band = pixels[32, 18]
        RenderTestSupport.assertChannelClose(
            expected = 1.0f,
            actual = band.red,
            message = "red channel in the stroke band",
        )
        RenderTestSupport.assertChannelClose(
            expected = 0.5f,
            actual = band.green,
            message = "green channel in the stroke band (white bleed only)",
        )
        RenderTestSupport.assertChannelClose(
            expected = 0.5f,
            actual = band.blue,
            message = "blue channel in the stroke band — fill must NOT bleed through the stroke",
        )

        // Interior: fill only — same result under either compositing model.
        val interior = pixels[32, 32]
        RenderTestSupport.assertChannelClose(
            expected = 0.5f,
            actual = interior.red,
            message = "red channel in the interior",
        )
        RenderTestSupport.assertChannelClose(
            expected = 0.5f,
            actual = interior.green,
            message = "green channel in the interior",
        )
        RenderTestSupport.assertChannelClose(
            expected = 1.0f,
            actual = interior.blue,
            message = "blue channel in the interior",
        )
    }

    /**
     * Opacity 0 renders nothing: the group's children must leave the
     * white background untouched.
     */
    @Test
    fun `zero-opacity group renders nothing`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    g(style = Style(opacity = 0f)) {
                        circle(
                            cx = 32f,
                            cy = 32f,
                            r = 16f,
                            style = Style(fill = Paint.Solid(color = TestColors.GREEN)),
                        )
                    }
                }
            }
        val pixels = RenderTestSupport.rasterizeToPixels(doc = doc)
        val px = pixels[32, 32]
        assertTrue(
            actual = px.red > 0.95f && px.green > 0.95f && px.blue > 0.95f,
            message = "expected untouched white background under a zero-opacity group, got $px",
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
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    g(style = Style(opacity = 0.5f)) {
                        g(style = Style(opacity = 0.5f)) {
                            circle(
                                cx = 32f,
                                cy = 32f,
                                r = 16f,
                                style = Style(fill = Paint.Solid(color = TestColors.GREEN)),
                            )
                        }
                    }
                }
            }
        val pixels = RenderTestSupport.rasterizeToPixels(doc = doc)
        val px = pixels[32, 32]
        // green at effective 0.25 over white: (0.75, 1.0, 0.75).
        RenderTestSupport.assertChannelClose(
            expected = 0.75f,
            actual = px.red,
            message = "red channel under nested 0.5 × 0.5 layers",
        )
        RenderTestSupport.assertChannelClose(
            expected = 1.0f,
            actual = px.green,
            message = "green channel under nested layers",
        )
        RenderTestSupport.assertChannelClose(
            expected = 0.75f,
            actual = px.blue,
            message = "blue channel under nested layers",
        )
    }
}
