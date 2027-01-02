package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.raster.ssim.ssim
import com.parsleyj.vektor.raster.toComposeBitmap
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Exercises the round trip from `rasterize` → `rasterizeToPng` → decode
 * → SSIM-compare. The expected score is ~100 (the same image goes through
 * a lossless PNG round-trip), with a small tolerance for any premultiply
 * / colorspace bookkeeping the encoder/decoder do.
 *
 * Lives alongside [HeadlessJvmRasterizeTest] because both gate the
 * library's headless-tier public surface from `:feature-rasterize` jvmTest.
 */
class RasterizeToPngTest {
    @Test
    fun `rasterizeToPng emits a valid PNG of the rasterized bitmap`() {
        val doc = greenCircleDocForPng()
        val raster =
            runBlocking {
                val bmp =
                    VektorRasterizer
                        .rasterize(
                            document = doc,
                            size = PixelSize(width = 100, height = 100),
                            background = ArgbColor.WHITE,
                        ).bitmap
                val bytes =
                    VektorRasterizer.rasterizeToPng(
                        document = doc,
                        size = PixelSize(width = 100, height = 100),
                        background = ArgbColor.WHITE,
                    )
                bmp to bytes
            }
        val bitmap = raster.first
        val pngBytes = raster.second

        assertTrue(actual = pngBytes.size > PNG_HEADER.size, message = "PNG output too short: ${pngBytes.size} bytes")
        for (i in PNG_HEADER.indices) {
            assertTrue(
                actual = pngBytes[i] == PNG_HEADER[i],
                message = "PNG magic byte mismatch at index $i: expected ${PNG_HEADER[i]}, got ${pngBytes[i]}",
            )
        }

        val decoded = decodePng(bytes = pngBytes)
        val score = ssim(a = bitmap.toComposeBitmap(), b = decoded)
        assertTrue(actual = score >= 99f, message = "PNG round-trip SSIM too low: $score")
    }

    /**
     * Transposition guard: `rasterizeToPng` must route `background` to
     * `rasterize`'s `background` parameter — not to some other slot.
     *
     * The named-argument conversion re-spells the positional forwarding call inside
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
                VektorRasterizer.rasterizeToPng(
                    document = doc,
                    size = PixelSize(width = 100, height = 100),
                    background = ArgbColor(argb = (OPAQUE_BLUE).toArgb()),
                )
            }

        val pixels = decodePng(bytes = pngBytes).toPixelMap()
        // (5, 5) is a corner well outside the centered r=30 circle, so it
        // shows the background fill only.
        val corner = pixels[5, 5]
        assertTrue(
            actual = corner.blue > 0.9f && corner.red < 0.1f && corner.green < 0.1f && corner.alpha > 0.9f,
            message = "background corner should be opaque blue (the forwarded `background`), got $corner",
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
                VektorRasterizer.rasterizeToPng(
                    document = doc,
                    size = PixelSize(width = 200, height = 80),
                    background = ArgbColor(argb = (OPAQUE_BLUE).toArgb()),
                )
            }

        val pixels = decodePng(bytes = pngBytes).toPixelMap()
        assertTrue(
            actual = pixels.width == 200 && pixels.height == 80,
            message = "decoded PNG should be 200×80 (the forwarded `size`), got ${pixels.width}×${pixels.height}",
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
        svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
            circle(
                cx = 50f,
                cy = 50f,
                r = 30f,
                style = Style(fill = Paint.Solid(color = TestColors.GREEN)),
            )
        }
    }

private fun decodePng(bytes: ByteArray): ImageBitmap {
    val image =
        ImageIO.read(ByteArrayInputStream(bytes))
            ?: error(message = "ImageIO could not decode PNG bytes (${bytes.size} B)")
    return image.toComposeImageBitmap()
}
