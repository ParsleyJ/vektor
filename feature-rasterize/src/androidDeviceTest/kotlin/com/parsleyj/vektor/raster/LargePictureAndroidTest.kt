package com.parsleyj.vektor.raster

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.unit.IntSize
import androidx.test.platform.app.InstrumentationRegistry
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.infra.draw.assembly.BitmapKey
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LargePictureAndroidTest {
    @Test
    fun `sample before turning an oversized JPEG and preserve the upright size`() =
        runTest {
            val jpeg = jpegWithRightTurn(5000, 4000)
            val decoded = DefaultImageDecoder.decode(jpeg).let(::assertNotNull)
            val bitmap = androidBitmap(decoded)
            assertEquals(IntSize(4000, 5000), IntSize(decoded.width, decoded.height))
            assertEquals(IntSize(2000, 2500), IntSize(bitmap.width, bitmap.height))
            assertTrue(Color.red(bitmap.getPixel(100, 100)) > 200)
            assertTrue(Color.blue(bitmap.getPixel(100, 2400)) > 200)

            val doc =
                VektorParser
                    .parse(
                        """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 40 50">
                    <image href="photo.jpg" width="40" height="50"/>
                </svg>""",
                    ).doc
            val issues = mutableListOf<SvgIssue>()
            val drawn =
                VektorRasterizer.rasterize(doc, PixelSize(40, 50), assetResolver = AssetResolver { jpeg }, onIssue = {
                    issues +=
                        it
                })
            assertTrue(
                Color.red(
                    drawn.bitmap
                        .toComposeBitmap()
                        .asAndroidBitmap()
                        .getPixel(10, 10),
                ) > 200,
            )
            assertTrue(
                Color.blue(
                    drawn.bitmap
                        .toComposeBitmap()
                        .asAndroidBitmap()
                        .getPixel(10, 40),
                ) > 200,
            )
            assertTrue(issues.single().message.contains("4000 × 5000 pixels is drawn from a copy of 2000 × 2500"))
        }

    @Test
    fun `ordinary photo stays full size when its EXIF tag turns it`() =
        runTest {
            val decoded = DefaultImageDecoder.decode(jpegWithRightTurn(4080, 3072)).let(::assertNotNull)
            val bitmap = androidBitmap(decoded)
            assertEquals(IntSize(3072, 4080), IntSize(decoded.width, decoded.height))
            assertEquals(IntSize(3072, 4080), IntSize(bitmap.width, bitmap.height))
        }

    @Test
    fun `a long panorama keeps its side length and reports the device canvas limit`() =
        runTest {
            val bytes = stripedPicture(12000, 1000, Bitmap.CompressFormat.PNG)
            val decoded = DefaultImageDecoder.decode(bytes).let(::assertNotNull)
            val bitmap = androidBitmap(decoded)
            assertEquals(12000, bitmap.width)
            val drawn = hardwarePicture { it.drawBitmap(bitmap, null, android.graphics.Rect(0, 0, 200, 200), null) }
            assertEquals(Color.RED, drawn.getPixel(50, 100))
            assertEquals(Color.BLUE, drawn.getPixel(150, 100))
        }
}

private fun androidBitmap(decoded: DecodedImage): Bitmap = assertIs<BitmapKey>(decoded.key).bitmap.asAndroidBitmap()

private fun jpegWithRightTurn(
    width: Int,
    height: Int,
): ByteArray {
    val directory = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
    val file: File = File.createTempFile("orientation", ".jpg", directory)
    try {
        file.writeBytes(stripedPicture(width, height, Bitmap.CompressFormat.JPEG))
        ExifInterface(file.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
        return file.readBytes()
    } finally {
        file.delete()
    }
}

private fun stripedPicture(
    width: Int,
    height: Int,
    format: Bitmap.CompressFormat,
): ByteArray {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    try {
        bitmap.eraseColor(Color.BLUE)
        val paint = Paint().apply { color = Color.RED }
        Canvas(bitmap).drawRect(0f, 0f, width / 2f, height.toFloat(), paint)
        val out = ByteArrayOutputStream()
        assertTrue(bitmap.compress(format, 90, out))
        return out.toByteArray()
    } finally {
        bitmap.recycle()
    }
}
