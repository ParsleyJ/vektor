package com.parsleyj.vektor.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.ImageFormat
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.style.ImageRendering
import com.parsleyj.vektor.encode
import com.parsleyj.vektor.render.internal.outbound.BitmapKey
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ReducedImageTest {
    @Test
    fun `three pixel stripes are grey at a tenth of their size`() =
        runTest {
            awaitSkiaRuntime()
            val bitmap = stripedBitmap()
            val pixels =
                drawPixels(REDUCED_SIDE) {
                    scale(0.1f, 0.1f, pivot = Offset.Zero) { drawStripedImage(bitmap) }
                }
            assertGreyStripeRow(pixels)
        }

    @Test
    fun `minification uses the canvas transform through a quarter turn`() =
        runTest {
            awaitSkiaRuntime()
            val bitmap = stripedBitmap()
            val pixels =
                drawPixels(REDUCED_SIDE) {
                    rotate(90f) {
                        scale(0.1f, 0.1f, pivot = Offset.Zero) { drawStripedImage(bitmap) }
                    }
                }
            for (y in 1 until REDUCED_SIDE - 1) {
                assertEquals(0.5f, pixels[REDUCED_SIDE / 2, y].red, 0.2f, "row $y")
            }
        }

    @Test
    fun `each pattern tile minifies its picture`() =
        runTest {
            awaitSkiaRuntime()
            val bytes = stripedBitmap().encode(ImageFormat.PNG)
            val doc =
                VektorParser
                    .parse(
                        """
                        <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 60 60">
                          <defs>
                            <pattern id="stripes" patternUnits="userSpaceOnUse" width="30" height="30">
                              <image href="stripes.png" width="30" height="30"/>
                            </pattern>
                          </defs>
                          <rect width="60" height="60" fill="url(#stripes)"/>
                        </svg>
                        """.trimIndent(),
                    ).doc
            val pixels =
                VektorRasterizer
                    .rasterize(doc, IntSize(60, 60), assetResolver = AssetResolver { bytes })
                    .bitmap
                    .toPixelMap()
            assertGreyStripeRow(pixels)
            assertGreyStripeRow(pixels, start = REDUCED_SIDE)
        }

    @Test
    fun `ordinary bilinear sampling is unchanged at sixty percent and full size and double size`() =
        runTest {
            awaitSkiaRuntime()
            val bitmap = stripedBitmap()
            for (factor in listOf(0.6f, 1f, 2f)) {
                val side = (bitmap.width * factor).toInt()
                val expected =
                    drawPixels(side) {
                        scale(factor, factor, pivot = Offset.Zero) { drawImage(bitmap, filterQuality = FilterQuality.Low) }
                    }
                val actual =
                    drawPixels(side) {
                        scale(factor, factor, pivot = Offset.Zero) { drawStripedImage(bitmap) }
                    }
                for (y in 0 until side) {
                    for (x in 0 until side) {
                        assertEquals(expected[x, y], actual[x, y], "scale $factor at $x,$y")
                    }
                }
            }
        }

    @Test
    fun `pixelated images keep nearest neighbour sampling when reduced`() =
        runTest {
            awaitSkiaRuntime()
            val bitmap = stripedBitmap()
            val expected =
                drawPixels(REDUCED_SIDE) {
                    scale(0.1f, 0.1f, pivot = Offset.Zero) { drawImage(bitmap, filterQuality = FilterQuality.None) }
                }
            val actual =
                drawPixels(REDUCED_SIDE) {
                    scale(0.1f, 0.1f, pivot = Offset.Zero) { drawStripedImage(bitmap, ImageRendering.Pixelated) }
                }
            for (x in 0 until REDUCED_SIDE) {
                assertEquals(expected[x, REDUCED_SIDE / 2], actual[x, REDUCED_SIDE / 2], "column $x")
            }
        }
}

internal const val REDUCED_SIDE = 30

/** Vertical stripes of three black pixels and three white pixels. */
internal fun stripedBitmap(): ImageBitmap {
    val side = 300
    val stripe = 3
    val bitmap = ImageBitmap(side, side)
    val canvas = Canvas(bitmap)
    canvas.drawRect(0f, 0f, side.toFloat(), side.toFloat(), Paint().apply { color = Color.White })
    val black = Paint().apply { color = Color.Black }
    for (x in 0 until side step 2 * stripe) {
        canvas.drawRect(x.toFloat(), 0f, (x + stripe).toFloat(), side.toFloat(), black)
    }
    return bitmap
}

internal fun DrawScope.drawStripedImage(
    bitmap: ImageBitmap,
    rendering: ImageRendering = ImageRendering.Smooth,
) {
    val picture =
        ImageLike(
            nodeId = NodeId.mint(),
            ctm = Affine.identity(),
            source = ImageRef.Resolved(BitmapKey(bitmap), bitmap.width, bitmap.height),
            dst = Rect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat()),
            imageRendering = rendering,
        )
    VektorRasterizer.draw(this, listOf(picture), textMeasurer = null)
}

internal fun assertGreyStripeRow(
    pixels: PixelMap,
    start: Int = 0,
) {
    for (x in start + 1 until start + REDUCED_SIDE - 1) {
        val color = pixels[x, REDUCED_SIDE / 2]
        assertEquals(0.5f, color.red, 0.2f, "column $x")
        assertEquals(1f, color.alpha, "column $x alpha")
    }
}

private fun drawPixels(
    side: Int,
    draw: DrawScope.() -> Unit,
): PixelMap {
    val bitmap = ImageBitmap(side, side)
    CanvasDrawScope().draw(
        Density(1f),
        LayoutDirection.Ltr,
        Canvas(bitmap),
        Size(side.toFloat(), side.toFloat()),
        block = draw,
    )
    return bitmap.toPixelMap()
}
