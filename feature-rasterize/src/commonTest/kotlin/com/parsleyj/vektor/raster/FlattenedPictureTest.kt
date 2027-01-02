package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ImageFormat
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val PICTURE_SIDE = 256
private const val BAR = 16

/** Pictures that are reduced much more along one side than along the other. */
class FlattenedPictureTest {
    /** The bars are 8 pixels wide. A copy that is small enough for the height would have none left. */
    @Test
    fun `a picture that is flattened keeps its bars`() =
        runTest {
            for (height in listOf(8, 24, 48)) {
                assertBars(
                    pixels =
                        draw(
                            content = """<image href="bars.png" width="128" height="$height" preserveAspectRatio="none"/>""",
                            height = height,
                        ),
                    height = height,
                )
            }
        }

    @Test
    fun `a flattened picture of a filter keeps its bars`() =
        runTest {
            val filter =
                """<filter id="f" filterUnits="userSpaceOnUse" x="0" y="0" width="128" height="8">
                <feImage href="bars.png" preserveAspectRatio="none"/></filter><rect width="128" height="8" filter="url(#f)"/>"""
            assertBars(pixels = draw(content = filter, height = 8), height = 8)
        }

    private fun assertBars(
        pixels: PixelMap,
        height: Int,
    ) {
        for (bar in 0 until PICTURE_SIDE / BAR) {
            assertEquals(
                expected = (bar + 1) % 2f,
                actual = pixels[bar * BAR / 2 + BAR / 4, height / 2].red,
                absoluteTolerance = .1f,
                message = "bar $bar at height $height",
            )
        }
    }

    private suspend fun draw(
        content: String,
        height: Int,
    ): PixelMap {
        awaitSkiaRuntime()
        val bytes = bars().encode(format = ImageFormat.PNG)
        val doc = VektorParser.parse(xml = """<svg viewBox="0 0 128 $height">$content</svg>""").doc
        return VektorRasterizer
            .rasterize(
                document = doc,
                size = PixelSize(width = 128, height = height),
                assetResolver = AssetResolver { bytes },
            ).bitmap
            .toRasterPixelMap()
    }

    /** White and black bars, a white one first. */
    private fun bars(): ImageBitmap {
        val bitmap = ImageBitmap(width = PICTURE_SIDE, height = PICTURE_SIDE)
        val canvas = Canvas(image = bitmap)
        for (bar in 0 until PICTURE_SIDE / BAR) {
            val left = (bar * BAR).toFloat()
            val paint = Paint().apply { color = listOf(Color.White, Color.Black)[bar % 2] }
            canvas.drawRect(left = left, top = 0f, right = left + BAR, bottom = PICTURE_SIDE.toFloat(), paint = paint)
        }
        return bitmap
    }
}
