package com.parsleyj.vektor.raster

import com.parsleyj.vektor.infra.draw.assembly.decodeImageBytes

import com.parsleyj.vektor.infra.draw.assembly.BitmapKey

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import com.parsleyj.vektor.feature.rasterize.outbound.render.MAX_QUALITY
import com.parsleyj.vektor.feature.rasterize.outbound.render.RasterFormat
import com.parsleyj.vektor.feature.rasterize.outbound.render.encodeImage
import com.parsleyj.vektor.raster.ImageFormat
import com.parsleyj.vektor.raster.awaitSkiaRuntime
import com.parsleyj.vektor.infra.draw.assembly.ImageTurn
import com.parsleyj.vektor.infra.draw.assembly.imageTurnFor
import com.parsleyj.vektor.raster.toRasterPixelMap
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
            val stored = decode(bytes = jpeg())
            val upright = ImageTurn(isMirrored = false, clockwiseDegrees = 0)
            val expected = (1..8).map { turned(rows = stored, turn = imageTurnFor(orientation = it) ?: upright) }
            assertEquals(expected = 8, actual = expected.distinct().size)
            assertEquals(
                expected = expected,
                actual =
                    (1..8).map {
                        decode(bytes = jpeg(tiff = orientationTiff(orientation = it.toByte())))
                    },
            )
        }

    @Test
    fun `a mark without a valid orientation leaves the stored picture`() =
        runTest {
            awaitSkiaRuntime()
            val stored = decode(bytes = jpeg())
            val brokenMarks =
                mapOf(
                    "orientation 0" to orientationTiff(orientation = 0),
                    "orientation 9" to orientationTiff(orientation = 9),
                    "empty" to byteArrayOf(),
                    "unknown byte order" to ByteArray(size = 26) { 7 },
                    "cut off in the entry" to orientationTiff(orientation = 6).copyOf(newSize = 14),
                    // Valid marks but for the thumbnail, whose Compression tag holds two values.
                    "broken thumbnail" to
                        orientationTiff(orientation = 1, nextDirectory = 26) +
                        byteArrayOf(0, 1, 1, 3, 0, 3, 0, 0, 0, 2, 0, 6, 0, 6, 0, 0, 0, 0),
                )
            for (mark in brokenMarks) {
                assertEquals(expected = stored, actual = decode(bytes = jpeg(tiff = mark.value)), message = mark.key)
            }
        }
}

/** The ARGB rows of the picture that [bytes] decode to. */
private fun decode(bytes: ByteArray): List<List<Int>> {
    val image = decodeImageBytes(bytes = bytes).let(block = ::assertNotNull)
    val pixels = assertIs<BitmapKey>(value = image.key).bitmap.toRasterPixelMap()
    return List(size = pixels.height) { y -> List(size = pixels.width) { x -> pixels[x, y].toArgb() } }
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
    repeat(times = turn.clockwiseDegrees / QUARTER_TURN) {
        val before = result
        result = before.first().indices.map { x -> before.reversed().map { it[x] } }
    }
    return result
}

/** A JPEG with four differently coloured quarters and, when [tiff] is given, an EXIF segment around it. */
private fun jpeg(tiff: ByteArray? = null): ByteArray {
    val image = ImageBitmap(width = WIDTH, height = HEIGHT)
    val canvas = Canvas(image = image)
    listOf(Color.Red, Color.Green, Color.Blue, Color.White).forEachIndexed { index, color ->
        val left = (index % 2) * WIDTH / 2f
        val top = (index / 2) * HEIGHT / 2f
        canvas.drawRect(
            rect = Rect(left = left, top = top, right = left + WIDTH / 2f, bottom = top + HEIGHT / 2f),
            paint =
                Paint().apply {
                    this.color =
                        color
                },
        )
    }
    val plain = encodeImage(bitmap = image, format = RasterFormat.JPEG, quality = MAX_QUALITY)
    if (tiff == null) {
        return plain
    }
    val payload = "Exif".encodeToByteArray() + byteArrayOf(0, 0) + tiff
    val segment = byteArrayOf(0xff.toByte(), 0xe1.toByte(), 0, (payload.size + 2).toByte()) + payload
    return plain.copyOf(newSize = SOI_LENGTH) + segment +
        plain.copyOfRange(fromIndex = SOI_LENGTH, toIndex = plain.size)
}

/** A big-endian TIFF header and a directory with one entry: Orientation (0x0112), one SHORT. */
private fun orientationTiff(
    orientation: Byte,
    nextDirectory: Byte = 0,
): ByteArray =
    byteArrayOf(77, 77, 0, 42, 0, 0, 0, 8, 0, 1, 1, 18, 0, 3, 0, 0, 0, 1, 0, orientation, 0, 0, 0, 0, 0, nextDirectory)
