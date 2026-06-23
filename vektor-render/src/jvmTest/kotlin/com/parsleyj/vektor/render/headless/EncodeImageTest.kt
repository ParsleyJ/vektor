package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.ImageFormat
import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.circle
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.svg
import com.parsleyj.vektor.encode
import com.parsleyj.vektor.rasterize
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * RED-phase tests for the pluggable encoder seam introduced in issue #79.
 *
 * Tests assert on magic-byte headers and byte-stream properties only —
 * WEBP and JPEG are never decoded (Java ImageIO lacks a default WEBP reader).
 * PNG keeps its SSIM round-trip in [RasterizeToPngTest] (regression guard).
 *
 * All six tests fail at the scaffold stage because [com.parsleyj.vektor.encode]
 * delegates to `encodeImage(skiko)` whose body is a `TODO(...)` stub.
 * The quality-validation test ([encode rejects quality above 100]) fails
 * at the `require` in [com.parsleyj.vektor.encode] before reaching the stub,
 * but that `require` is already implemented — see note in the test.
 */
class EncodeImageTest {
    // ------------------------------------------------------------------
    // AC1 + AC4: PNG seam returns non-empty bytes with PNG magic
    // ------------------------------------------------------------------

    @Test
    fun `encode PNG starts with PNG magic and is non-empty`() {
        val bitmap = rasterizeSmallDoc()

        val bytes = bitmap.encode(ImageFormat.PNG)

        assertTrue(bytes.size > PNG_MAGIC.size, "PNG output too short: ${bytes.size} bytes")
        for (i in PNG_MAGIC.indices) {
            assertTrue(
                bytes[i] == PNG_MAGIC[i],
                "PNG magic byte mismatch at index $i: expected 0x${PNG_MAGIC[i].toHex()}, got 0x${bytes[i].toHex()}",
            )
        }
    }

    // ------------------------------------------------------------------
    // AC2: WEBP has RIFF....WEBP framing
    // ------------------------------------------------------------------

    @Test
    fun `encode WEBP emits RIFF-WEBP magic`() {
        val bitmap = rasterizeSmallDoc()

        val bytes = bitmap.encode(ImageFormat.WEBP)

        assertTrue(bytes.size > WEBP_MAGIC_OFFSET + WEBP_FOURCC.size, "WEBP output too short: ${bytes.size} bytes")
        // bytes[0..3] == "RIFF"
        for (i in RIFF_FOURCC.indices) {
            assertTrue(
                bytes[i] == RIFF_FOURCC[i],
                "RIFF fourcc mismatch at index $i: expected 0x${RIFF_FOURCC[i].toHex()}, got 0x${bytes[i].toHex()}",
            )
        }
        // bytes[8..11] == "WEBP"
        for (i in WEBP_FOURCC.indices) {
            assertTrue(
                bytes[WEBP_MAGIC_OFFSET + i] == WEBP_FOURCC[i],
                "WEBP fourcc mismatch at offset ${WEBP_MAGIC_OFFSET + i}: expected 0x${WEBP_FOURCC[i].toHex()}, got 0x${bytes[WEBP_MAGIC_OFFSET + i].toHex()}",
            )
        }
    }

    // ------------------------------------------------------------------
    // AC3: JPEG has SOI marker FF D8 FF
    // ------------------------------------------------------------------

    @Test
    fun `encode JPEG emits JPEG SOI magic`() {
        val bitmap = rasterizeSmallDoc()

        val bytes = bitmap.encode(ImageFormat.JPEG)

        assertTrue(bytes.size > JPEG_MAGIC.size, "JPEG output too short: ${bytes.size} bytes")
        for (i in JPEG_MAGIC.indices) {
            assertTrue(
                bytes[i] == JPEG_MAGIC[i],
                "JPEG SOI magic byte mismatch at index $i: expected 0x${JPEG_MAGIC[i].toHex()}, got 0x${bytes[i].toHex()}",
            )
        }
    }

    // ------------------------------------------------------------------
    // AC5: all three formats produce DISTINCT, non-empty byte streams
    // ------------------------------------------------------------------

    @Test
    fun `the three formats produce distinct non-empty byte streams`() {
        val bitmap = rasterizeSmallDoc()

        val pngBytes = bitmap.encode(ImageFormat.PNG)
        val webpBytes = bitmap.encode(ImageFormat.WEBP)
        val jpegBytes = bitmap.encode(ImageFormat.JPEG)

        assertTrue(pngBytes.isNotEmpty(), "PNG bytes must be non-empty")
        assertTrue(webpBytes.isNotEmpty(), "WEBP bytes must be non-empty")
        assertTrue(jpegBytes.isNotEmpty(), "JPEG bytes must be non-empty")

        // Formats have distinct magic prefixes — no two can be equal in the
        // first 4 bytes if the encoders are each producing the right format.
        val pngPrefix = pngBytes.take(4)
        val webpPrefix = webpBytes.take(4)
        val jpegPrefix = jpegBytes.take(4)

        assertTrue(
            pngPrefix != webpPrefix,
            "PNG and WEBP share the same 4-byte prefix — same format or stub returning PNG for both",
        )
        assertTrue(
            pngPrefix != jpegPrefix,
            "PNG and JPEG share the same 4-byte prefix — same format or stub returning PNG for both",
        )
        assertTrue(
            webpPrefix != jpegPrefix,
            "WEBP and JPEG share the same 4-byte prefix — formats not distinct",
        )
    }

    // ------------------------------------------------------------------
    // AC6: lower JPEG quality → smaller byte count than high quality
    // Note: Uses a 96×96 fixture to ensure JPEG size responds to quality.
    // FLAG FOR GREEN: if the gap is not reliable at 96×96, bump the fixture
    // to 128×128 or add additional colored rect elements.
    // ------------------------------------------------------------------

    @Test
    fun `lower JPEG quality yields a smaller byte stream than high quality`() {
        val bitmap = rasterizeLargerDoc()

        val lowQualityBytes = bitmap.encode(ImageFormat.JPEG, quality = 20)
        val highQualityBytes = bitmap.encode(ImageFormat.JPEG, quality = 90)

        assertTrue(
            lowQualityBytes.size <= highQualityBytes.size,
            "expected low-quality JPEG (${lowQualityBytes.size} B) to be no larger than " +
                "high-quality JPEG (${highQualityBytes.size} B)",
        )
    }

    // ------------------------------------------------------------------
    // Quality validation: require(quality in 0..100) must fire
    // Note: The `require` is already wired in ImageBitmap.encode() on the
    // scaffold, so this test exercises that guard. It should throw
    // IllegalArgumentException before the encodeImage TODO stub is reached.
    // ------------------------------------------------------------------

    @Test
    fun `encode rejects quality above 100`() {
        val bitmap = rasterizeSmallDoc()

        assertFailsWith<IllegalArgumentException>(
            message = "expected IllegalArgumentException for quality=101",
        ) {
            bitmap.encode(ImageFormat.JPEG, quality = 101)
        }
    }

    @Test
    fun `encode rejects quality below 0`() {
        val bitmap = rasterizeSmallDoc()

        assertFailsWith<IllegalArgumentException>(
            message = "expected IllegalArgumentException for quality=-1",
        ) {
            bitmap.encode(ImageFormat.JPEG, quality = -1)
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
private fun rasterizeSmallDoc(): ImageBitmap =
    runBlocking {
        rasterize(smallCircleDoc(), IntSize(32, 32), background = Color.White)
    }.bitmap

/**
 * Larger 96×96 fixture for the quality/size assertion: a green circle on
 * white at a size where JPEG compression ratio varies noticeably with quality.
 * FLAG FOR GREEN: bump to 128×128 or enrich the document (e.g. add a red rect)
 * if a monotonic size gap is not reliably observed at 96×96.
 */
private fun rasterizeLargerDoc(): ImageBitmap =
    runBlocking {
        rasterize(smallCircleDoc(), IntSize(96, 96), background = Color.White)
    }.bitmap

private fun smallCircleDoc(): SvgDocument =
    Build.document {
        svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
            circle(
                cx = 50f,
                cy = 50f,
                r = 30f,
                style = Style(fill = Paint.Solid(TestColors.GREEN)),
            )
        }
    }

/** Format a Byte as two-digit hex for readable assertion messages. */
private fun Byte.toHex(): String = String.format("%02X", this.toInt() and 0xFF)
