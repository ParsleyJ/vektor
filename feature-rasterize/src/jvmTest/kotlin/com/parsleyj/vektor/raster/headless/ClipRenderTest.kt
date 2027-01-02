package com.parsleyj.vektor.raster.headless

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.close
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.lineTo
import com.parsleyj.vektor.build.moveTo
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.ClipPathUnits
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Pixel evidence for `<clipPath>` rendering. Every doc is a
 * 64×64 viewBox rasterized at 64×64 over white; assertions sample
 * pixels well inside / outside the expected clip region (≥3px from
 * any edge, away from antialiasing).
 */
class ClipRenderTest {
    private val blue = Style(fill = Paint.Solid(color = TestColors.BLUE))

    @Test
    fun `rect clipped by a circle keeps only the disc`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    clipPath(id = "c") { circle(cx = 32f, cy = 32f, r = 16f) }
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 64f,
                        height = 64f,
                        style = blue.copy(clipPath = ClipPathValue.Ref(id = "c")),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        assertBlue(px = px[32, 32], where = "disc center")
        assertWhite(px = px[8, 32], where = "left of the disc, inside the rect")
        assertWhite(px = px[32, 8], where = "above the disc, inside the rect")
    }

    @Test
    fun `objectBoundingBox clip maps fractions onto the target box`() {
        // Unit-box circle at (.5,.5) r=.5 over a 32×32 rect at (16,16):
        // the clip disc is centered (32,32) with r=16.
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    clipPath(id = "c", units = ClipPathUnits.OBJECT_BOUNDING_BOX) {
                        circle(cx = 0.5f, cy = 0.5f, r = 0.5f)
                    }
                    rect(
                        x = 16f,
                        y = 16f,
                        width = 32f,
                        height = 32f,
                        style = blue.copy(clipPath = ClipPathValue.Ref(id = "c")),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        assertBlue(px = px[32, 32], where = "disc center")
        assertWhite(px = px[19, 19], where = "rect corner outside the inscribed disc")
        assertWhite(px = px[8, 32], where = "outside the rect entirely")
    }

    /** @covers SVG11.14.3.14 */
    @Test
    fun `two clip children union`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    clipPath(id = "c") {
                        rect(x = 0f, y = 0f, width = 16f, height = 64f)
                        rect(x = 48f, y = 0f, width = 16f, height = 64f)
                    }
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 64f,
                        height = 64f,
                        style = blue.copy(clipPath = ClipPathValue.Ref(id = "c")),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        assertBlue(px = px[8, 32], where = "left band")
        assertBlue(px = px[56, 32], where = "right band")
        assertWhite(px = px[32, 32], where = "gap between the bands")
    }

    @Test
    fun `chained clipPath intersects`() {
        // c's children = full disc; c itself is clipped to a horizontal
        // band → visible = disc ∩ band.
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    clipPath(id = "band") { rect(x = 0f, y = 24f, width = 64f, height = 16f) }
                    clipPath(id = "c", style = Style(clipPath = ClipPathValue.Ref(id = "band"))) {
                        circle(cx = 32f, cy = 32f, r = 16f)
                    }
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 64f,
                        height = 64f,
                        style = blue.copy(clipPath = ClipPathValue.Ref(id = "c")),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        assertBlue(px = px[32, 32], where = "disc ∩ band center")
        assertWhite(px = px[32, 20], where = "inside the disc, above the band")
        assertWhite(px = px[8, 32], where = "inside the band, outside the disc")
    }

    @Test
    fun `clipped group clips all children`() {
        val red = Style(fill = Paint.Solid(color = TestColors.RED))
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    clipPath(id = "c") { circle(cx = 32f, cy = 32f, r = 16f) }
                    g(style = Style(clipPath = ClipPathValue.Ref(id = "c"))) {
                        rect(x = 0f, y = 0f, width = 32f, height = 64f, style = blue)
                        rect(x = 32f, y = 0f, width = 32f, height = 64f, style = red)
                    }
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        assertBlue(px = px[26, 32], where = "left half of the disc (blue child)")
        assertTrue(
            actual = px[38, 32].red > 0.8f,
            message = "right half of the disc must be the red child; got ${px[38, 32]}",
        )
        assertWhite(px = px[8, 32], where = "left rect outside the disc")
        assertWhite(px = px[56, 32], where = "right rect outside the disc")
    }

    @Test
    fun `evenodd clip-rule cuts a hole`() {
        // One path, two nested rect rings (8..56 and 24..40): even-odd
        // keeps the ring, drops the hole.
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    clipPath(id = "ring") {
                        path(style = Style(clipRule = FillRule.EvenOdd)) {
                            moveTo(x = 8f, y = 8f)
                            lineTo(x = 56f, y = 8f)
                            lineTo(x = 56f, y = 56f)
                            lineTo(x = 8f, y = 56f)
                            close()
                            moveTo(x = 24f, y = 24f)
                            lineTo(x = 40f, y = 24f)
                            lineTo(x = 40f, y = 40f)
                            lineTo(x = 24f, y = 40f)
                            close()
                        }
                    }
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 64f,
                        height = 64f,
                        style = blue.copy(clipPath = ClipPathValue.Ref(id = "ring")),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        assertBlue(px = px[16, 32], where = "ring band")
        assertWhite(px = px[32, 32], where = "even-odd hole")
        assertWhite(px = px[4, 32], where = "outside the outer ring")
    }

    @Test
    fun `clip child chained clip is mapped through the child transform`() {
        // Clip child: rect [0,32]^2 translated by (16,16) lands on [16,48]^2.
        // Its own clip-path is a [0,16]^2 square in the child's local space,
        // so the visible part is [16,32]^2 on the page.
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    clipPath(id = "corner") { rect(x = 0f, y = 0f, width = 16f, height = 16f) }
                    clipPath(id = "c") {
                        rect(
                            x = 0f,
                            y = 0f,
                            width = 32f,
                            height = 32f,
                            style = Style(clipPath = ClipPathValue.Ref(id = "corner")),
                            transform = Affine.translate(tx = 16f, ty = 16f),
                        )
                    }
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 64f,
                        height = 64f,
                        style = blue.copy(clipPath = ClipPathValue.Ref(id = "c")),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        assertBlue(px = px[24, 24], where = "inside the child's chained square, under its translate")
        assertWhite(px = px[40, 40], where = "inside the translated child, outside its chained square")
    }

    private fun assertBlue(
        px: androidx.compose.ui.graphics.Color,
        where: String,
    ) {
        assertTrue(actual = px.blue > 0.8f && px.red < 0.2f, message = "$where: expected blue, got $px")
    }

    private fun assertWhite(
        px: androidx.compose.ui.graphics.Color,
        where: String,
    ) {
        assertTrue(
            actual = px.red > 0.95f && px.green > 0.95f && px.blue > 0.95f,
            message = "$where: expected untouched white, got $px",
        )
    }
}
