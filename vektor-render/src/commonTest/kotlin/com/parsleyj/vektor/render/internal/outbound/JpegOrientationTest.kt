package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.render.toRasterPixelMap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import com.parsleyj.vektor.ImageFormat
import com.parsleyj.vektor.render.awaitSkiaRuntime
import com.parsleyj.vektor.render.internal.domain.ImageTurn
import com.parsleyj.vektor.render.internal.domain.imageTurnFor
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

private const val WIDTH = 32
private const val HEIGHT = 16
private const val QUARTER_TURN = 90
private const val SOI_LENGTH = 2

/**
 * A JPEG's EXIF orientation mark turns the picture on every platform. The Skia codec turns it by
 * itself, so on Skiko targets this checks [imageTurnFor]; Android turns it with that table.
 */
class JpegOrientationTest {
    @Test
    fun `each of the eight orientations turns the stored picture`() =
        runTest {
            awaitSkiaRuntime()
            val stored = decode(jpeg())
            val upright = ImageTurn(isMirrored = false, clockwiseDegrees = 0)
            val expected = (1..8).map { turned(stored, imageTurnFor(it) ?: upright) }
            assertEquals(8, expected.distinct().size)
            assertEquals(expected, (1..8).map { decode(jpeg(orientationTiff(it.toByte()))) })
        }

    @Test
    fun `a mark without a valid orientation leaves the stored picture`() =
        runTest {
            awaitSkiaRuntime()
            val stored = decode(jpeg())
            val brokenMarks =
                mapOf(
                    "orientation 0" to orientationTiff(0),
                    "orientation 9" to orientationTiff(9),
                    "empty" to byteArrayOf(),
                    "unknown byte order" to ByteArray(26) { 7 },
                    "cut off in the entry" to orientationTiff(6).copyOf(14),
                    // Valid marks but for the thumbnail, whose Compression tag holds two values.
                    "broken thumbnail" to
                        orientationTiff(1, nextDirectory = 26) +
                        byteArrayOf(0, 1, 1, 3, 0, 3, 0, 0, 0, 2, 0, 6, 0, 6, 0, 0, 0, 0),
                )
            for (mark in brokenMarks) {
                assertEquals(stored, decode(jpeg(mark.value)), mark.key)
            }
        }
}

/** The ARGB rows of the picture that [bytes] decode to. */
private fun decode(bytes: ByteArray): List<List<Int>> {
    val image = decodeImageBytes(bytes).let(::assertNotNull)
    val pixels = assertIs<BitmapKey>(image.key).bitmap.toRasterPixelMap()
    return List(pixels.height) { y -> List(pixels.width) { x -> pixels[x, y].toArgb() } }
}

private fun turned(
    rows: List<List<Int>>,
    turn: ImageTurn,
): List<List<Int>> {
    var result =
        if (turn.isMirrored) {
            rows.map { it.reversed() }
        } else {
            rows
        }
    repeat(turn.clockwiseDegrees / QUARTER_TURN) {
        val before = result
        result = before.first().indices.map { x -> before.reversed().map { it[x] } }
    }
    return result
}

/** A JPEG with four differently coloured quarters and, when [tiff] is given, an EXIF segment around it. */
private fun jpeg(tiff: ByteArray? = null): ByteArray {
    val image = ImageBitmap(WIDTH, HEIGHT)
    val canvas = Canvas(image)
    listOf(Color.Red, Color.Green, Color.Blue, Color.White).forEachIndexed { index, color ->
        val left = (index % 2) * WIDTH / 2f
        val top = (index / 2) * HEIGHT / 2f
        canvas.drawRect(Rect(left, top, left + WIDTH / 2f, top + HEIGHT / 2f), Paint().apply { this.color = color })
    }
    val plain = encodeImage(image, ImageFormat.JPEG, MAX_QUALITY)
    if (tiff == null) {
        return plain
    }
    val payload = "Exif".encodeToByteArray() + byteArrayOf(0, 0) + tiff
    val segment = byteArrayOf(0xff.toByte(), 0xe1.toByte(), 0, (payload.size + 2).toByte()) + payload
    return plain.copyOf(SOI_LENGTH) + segment + plain.copyOfRange(SOI_LENGTH, plain.size)
}

/** A big-endian TIFF header and a directory with one entry: Orientation (0x0112), one SHORT. */
private fun orientationTiff(
    orientation: Byte,
    nextDirectory: Byte = 0,
): ByteArray = byteArrayOf(77, 77, 0, 42, 0, 0, 0, 8, 0, 1, 1, 18, 0, 3, 0, 0, 0, 1, 0, orientation, 0, 0, 0, 0, 0, nextDirectory)
