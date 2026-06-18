package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.Paint
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.Style
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.core.circle
import com.parsleyj.vektor.core.document
import com.parsleyj.vektor.rasterize
import com.parsleyj.vektor.rasterizeToPng
import com.parsleyj.vektor.render.ssim.ssim
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Exercises the round trip from `rasterize` → `rasterizeToPng` → decode
 * → SSIM-compare. The expected score is ~100 (the same image goes through
 * a lossless PNG round-trip), with a small tolerance for any premultiply
 * / colorspace bookkeeping the encoder/decoder do.
 *
 * Lives alongside [HeadlessJvmRasterizeTest] because both gate the
 * library's headless-tier public surface from `:vektor-render` jvmTest.
 */
class RasterizeToPngTest {
    @Test
    fun `rasterizeToPng emits a valid PNG of the rasterized bitmap`() {
        val doc = greenCircleDocForPng()
        val (bitmap, pngBytes) =
            runBlocking {
                val bmp = rasterize(doc, IntSize(100, 100), background = Color.White)
                val bytes = rasterizeToPng(doc, IntSize(100, 100), background = Color.White)
                bmp to bytes
            }

        assertTrue(pngBytes.size > PNG_HEADER.size, "PNG output too short: ${pngBytes.size} bytes")
        for (i in PNG_HEADER.indices) {
            assertTrue(
                pngBytes[i] == PNG_HEADER[i],
                "PNG magic byte mismatch at index $i: expected ${PNG_HEADER[i]}, got ${pngBytes[i]}",
            )
        }

        val decoded = decodePng(pngBytes)
        val score = ssim(bitmap, decoded)
        assertTrue(score >= 99f, "PNG round-trip SSIM too low: $score")
    }

    /**
     * Transposition guard: `rasterizeToPng` must route `background` to
     * `rasterize`'s `background` parameter — not to some other slot.
     *
     * Issue #44 re-spells the positional forwarding call inside
     * `rasterizeToPng` as named arguments. A correct conversion is a
     * no-op; a buggy one (e.g. `background` accidentally bound to
     * `padding`, or a parameter reorder that shifts everything by one)
     * would compile but silently send the requested background color to
     * the wrong slot. This pin makes that failure observable.
     *
     * The doc is a green circle (cx=50, cy=50, r=30) on a 100×100 canvas,
     * so the corners are pure background. We request an OPAQUE BLUE
     * background — distinct from the default (transparent), from white
     * (the existing pin's background), and from the green circle — and
     * assert a corner pixel of the decoded PNG is that blue. If
     * `background` were transposed away, the corner would be transparent
     * (the default) or some other color, and this assertion would fail.
     */
    @Test
    fun `rasterizeToPng forwards the requested background color to rasterize`() {
        val doc = greenCircleDocForPng()
        val pngBytes =
            runBlocking {
                rasterizeToPng(doc, IntSize(100, 100), background = OPAQUE_BLUE)
            }

        val pixels = decodePng(pngBytes).toPixelMap()
        // (5, 5) is a corner well outside the centered r=30 circle, so it
        // shows the background fill only.
        val corner = pixels[5, 5]
        assertTrue(
            corner.blue > 0.9f && corner.red < 0.1f && corner.green < 0.1f && corner.alpha > 0.9f,
            "background corner should be opaque blue (the forwarded `background`), got $corner",
        )
    }

    /**
     * Transposition guard for the geometry params: `rasterizeToPng` must
     * route `size` to `rasterize`'s `size` parameter. A non-default
     * 200×80 size must flow through to the decoded PNG's dimensions; a
     * transposition that diverted `size` elsewhere would yield the wrong
     * (or default-derived) bitmap shape.
     */
    @Test
    fun `rasterizeToPng forwards a non-default size to rasterize`() {
        val doc = greenCircleDocForPng()
        val pngBytes =
            runBlocking {
                rasterizeToPng(doc, IntSize(200, 80), background = OPAQUE_BLUE)
            }

        val pixels = decodePng(pngBytes).toPixelMap()
        assertTrue(
            pixels.width == 200 && pixels.height == 80,
            "decoded PNG should be 200×80 (the forwarded `size`), got ${pixels.width}×${pixels.height}",
        )
    }

    companion object {
        private val OPAQUE_BLUE: Color = Color(red = 0f, green = 0f, blue = 1f, alpha = 1f)

        private val PNG_HEADER: ByteArray =
            byteArrayOf(
                0x89.toByte(),
                0x50,
                0x4E,
                0x47,
                0x0D,
                0x0A,
                0x1A,
                0x0A,
            )
    }
}

private fun greenCircleDocForPng(): SvgDocument =
    Build.document {
        svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
            add(
                Build.circle(
                    cx = 50f,
                    cy = 50f,
                    r = 30f,
                    style = Style(fill = Paint.Solid(TestColors.GREEN)),
                ),
            )
        }
    }

private fun decodePng(bytes: ByteArray): ImageBitmap {
    val image =
        ImageIO.read(ByteArrayInputStream(bytes))
            ?: error("ImageIO could not decode PNG bytes (${bytes.size} B)")
    return image.toComposeImageBitmap()
}
