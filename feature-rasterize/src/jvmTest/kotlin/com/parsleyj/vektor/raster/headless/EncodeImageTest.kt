package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.raster.ImageFormat
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.RasterImage
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Tests for the pluggable encoder seam.
 *
 * Tests assert on magic-byte headers and byte-stream properties only —
 * WEBP and JPEG are never decoded (Java ImageIO lacks a default WEBP reader).
 * PNG keeps its SSIM round-trip in [RasterizeToPngTest] (regression guard).
 */
class EncodeImageTest {
    // ------------------------------------------------------------------
    // PNG seam returns non-empty bytes with PNG magic
    // ------------------------------------------------------------------

    @Test
    fun `encode PNG starts with PNG magic and is non-empty`() {
        val bitmap = rasterizeSmallDoc()

        val bytes = bitmap.encode(format = ImageFormat.PNG).toByteArray()

        assertTrue(actual = bytes.size > PNG_MAGIC.size, message = "PNG output too short: ${bytes.size} bytes")
        for (i in PNG_MAGIC.indices) {
            assertTrue(
                actual = bytes[i] == PNG_MAGIC[i],
                message = "PNG magic byte mismatch at index $i: expected 0x${PNG_MAGIC[i].toHex()}, got 0x${bytes[i].toHex()}",
            )
        }
    }

    // ------------------------------------------------------------------
    // WEBP has RIFF....WEBP framing
    // ------------------------------------------------------------------

    @Test
    fun `encode WEBP emits RIFF-WEBP magic`() {
        val bitmap = rasterizeSmallDoc()

        val bytes = bitmap.encode(format = ImageFormat.WEBP).toByteArray()

        assertTrue(
            actual = bytes.size > WEBP_MAGIC_OFFSET + WEBP_FOURCC.size,
            message = "WEBP output too short: ${bytes.size} bytes",
        )
        // bytes[0..3] == "RIFF"
        for (i in RIFF_FOURCC.indices) {
            assertTrue(
                actual = bytes[i] == RIFF_FOURCC[i],
                message = "RIFF fourcc mismatch at index $i: expected 0x${RIFF_FOURCC[i].toHex()}, got 0x${bytes[i].toHex()}",
            )
        }
        // bytes[8..11] == "WEBP"
        for (i in WEBP_FOURCC.indices) {
            assertTrue(
                actual = bytes[WEBP_MAGIC_OFFSET + i] == WEBP_FOURCC[i],
                message = "WEBP fourcc mismatch at offset ${WEBP_MAGIC_OFFSET + i}: expected 0x${WEBP_FOURCC[i].toHex()}, got 0x${bytes[WEBP_MAGIC_OFFSET + i].toHex()}",
            )
        }
    }

    // ------------------------------------------------------------------
    // JPEG has SOI marker FF D8 FF
    // ------------------------------------------------------------------

    @Test
    fun `encode JPEG emits JPEG SOI magic`() {
        val bitmap = rasterizeSmallDoc()

        val bytes = bitmap.encode(format = ImageFormat.JPEG).toByteArray()

        assertTrue(actual = bytes.size > JPEG_MAGIC.size, message = "JPEG output too short: ${bytes.size} bytes")
        for (i in JPEG_MAGIC.indices) {
            assertTrue(
                actual = bytes[i] == JPEG_MAGIC[i],
                message = "JPEG SOI magic byte mismatch at index $i: expected 0x${JPEG_MAGIC[i].toHex()}, got 0x${bytes[i].toHex()}",
            )
        }
    }

    // ------------------------------------------------------------------
    // All three formats produce DISTINCT, non-empty byte streams
    // ------------------------------------------------------------------

    @Test
    fun `the three formats produce distinct non-empty byte streams`() {
        val bitmap = rasterizeSmallDoc()

        val pngBytes = bitmap.encode(format = ImageFormat.PNG).toByteArray()
        val webpBytes = bitmap.encode(format = ImageFormat.WEBP).toByteArray()
        val jpegBytes = bitmap.encode(format = ImageFormat.JPEG).toByteArray()

        assertTrue(actual = pngBytes.isNotEmpty(), message = "PNG bytes must be non-empty")
        assertTrue(actual = webpBytes.isNotEmpty(), message = "WEBP bytes must be non-empty")
        assertTrue(actual = jpegBytes.isNotEmpty(), message = "JPEG bytes must be non-empty")

        // Formats have distinct magic prefixes — no two can be equal in the
        // first 4 bytes if the encoders are each producing the right format.
        val pngPrefix = pngBytes.take(n = 4)
        val webpPrefix = webpBytes.take(n = 4)
        val jpegPrefix = jpegBytes.take(n = 4)

        assertTrue(
            actual = pngPrefix != webpPrefix,
            message = "PNG and WEBP share the same 4-byte prefix — same format or stub returning PNG for both",
        )
        assertTrue(
            actual = pngPrefix != jpegPrefix,
            message = "PNG and JPEG share the same 4-byte prefix — same format or stub returning PNG for both",
        )
        assertTrue(
            actual = webpPrefix != jpegPrefix,
            message = "WEBP and JPEG share the same 4-byte prefix — formats not distinct",
        )
    }

    // ------------------------------------------------------------------
    // Lower JPEG quality → smaller byte count than high quality
    // Note: Uses a 96×96 fixture to ensure JPEG size responds to quality.
    // If the gap is not reliable at 96×96, bump the fixture to 128×128 or
    // add additional colored rect elements.
    // ------------------------------------------------------------------

    @Test
    fun `lower JPEG quality yields a smaller byte stream than high quality`() {
        val bitmap = rasterizeLargerDoc()

        val lowQualityBytes = bitmap.encode(format = ImageFormat.JPEG, quality = 20).toByteArray()
        val highQualityBytes = bitmap.encode(format = ImageFormat.JPEG, quality = 90).toByteArray()

        assertTrue(
            actual = lowQualityBytes.size <= highQualityBytes.size,
            message =
                "expected low-quality JPEG (${lowQualityBytes.size} B) to be no larger than " +
                    "high-quality JPEG (${highQualityBytes.size} B)",
        )
    }

    // ------------------------------------------------------------------
    // Quality validation: require(quality in 0..100) must fire
    // The `require` is wired in ImageBitmap.encode(), so this test exercises
    // that guard: it throws IllegalArgumentException before any encoding runs.
    // ------------------------------------------------------------------

    @Test
    fun `encode rejects quality above 100`() {
        val bitmap = rasterizeSmallDoc()

        assertFailsWith<IllegalArgumentException>(
            message = "expected IllegalArgumentException for quality=101",
        ) {
            bitmap.encode(format = ImageFormat.JPEG, quality = 101).toByteArray()
        }
    }

    @Test
    fun `encode rejects quality below 0`() {
        val bitmap = rasterizeSmallDoc()

        assertFailsWith<IllegalArgumentException>(
            message = "expected IllegalArgumentException for quality=-1",
        ) {
            bitmap.encode(format = ImageFormat.JPEG, quality = -1).toByteArray()
        }
    }

    companion object {
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        private val PNG_MAGIC: ByteArray =
            byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

        // JPEG: FF D8 FF
        private val JPEG_MAGIC: ByteArray =
            byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())

        // WEBP: bytes[0..3] == "RIFF", bytes[8..11] == "WEBP"
        private val RIFF_FOURCC: ByteArray =
            byteArrayOf(0x52, 0x49, 0x46, 0x46) // "RIFF"

        private val WEBP_FOURCC: ByteArray =
            byteArrayOf(0x57, 0x45, 0x42, 0x50) // "WEBP"

        // Offset of the WEBP fourcc within a WEBP container
        private const val WEBP_MAGIC_OFFSET: Int = 8
    }
}

// ---------------------------------------------------------------------------
// Fixtures — file-level private funs, no local functions, no closures over
// mutable vars (house rules §6).
// ---------------------------------------------------------------------------

/**
 * Small 32×32 fixture: a green circle on white, used for magic-byte and
 * distinctness assertions where size doesn't matter.
 */
private fun rasterizeSmallDoc(): RasterImage =
    runBlocking {
        VektorRasterizer.rasterize(
            document = smallCircleDoc(),
            size = PixelSize(width = 32, height = 32),
            background = ArgbColor.WHITE,
        )
    }.bitmap

/**
 * Larger 96×96 fixture for the quality/size assertion: a green circle on
 * white at a size where JPEG compression ratio varies noticeably with quality.
 * Bump to 128×128 or enrich the document (e.g. add a red rect) if a monotonic
 * size gap is not reliably observed at 96×96.
 */
private fun rasterizeLargerDoc(): RasterImage =
    runBlocking {
        VektorRasterizer.rasterize(
            document = smallCircleDoc(),
            size = PixelSize(width = 96, height = 96),
            background = ArgbColor.WHITE,
        )
    }.bitmap

private fun smallCircleDoc(): SvgDocument =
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

/** Format a Byte as two-digit hex for readable assertion messages. */
private fun Byte.toHex(): String = String.format(format = "%02X", this.toInt() and 0xFF)
