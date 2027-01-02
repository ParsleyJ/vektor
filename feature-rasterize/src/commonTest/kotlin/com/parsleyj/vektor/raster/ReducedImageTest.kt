package com.parsleyj.vektor.raster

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
import com.parsleyj.vektor.raster.ImageFormat
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.document.style.ImageRendering
import com.parsleyj.vektor.infra.draw.assembly.BitmapKey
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
                drawPixels(side = REDUCED_SIDE) {
                    scale(scaleX = 0.1f, scaleY = 0.1f, pivot = Offset.Zero) { drawStripedImage(bitmap = bitmap) }
                }
            assertGreyStripeRow(pixels = pixels)
        }

    @Test
    fun `minification uses the canvas transform through a quarter turn`() =
        runTest {
            awaitSkiaRuntime()
            val bitmap = stripedBitmap()
            val pixels =
                drawPixels(side = REDUCED_SIDE) {
                    rotate(degrees = 90f) {
                        scale(scaleX = 0.1f, scaleY = 0.1f, pivot = Offset.Zero) { drawStripedImage(bitmap = bitmap) }
                    }
                }
            for (y in 1 until REDUCED_SIDE - 1) {
                assertEquals(
                    expected = 0.5f,
                    actual = pixels[REDUCED_SIDE / 2, y].red,
                    absoluteTolerance = 0.2f,
                    message = "row $y",
                )
            }
        }

    @Test
    fun `each pattern tile minifies its picture`() =
        runTest {
            awaitSkiaRuntime()
            val bytes = stripedBitmap().encode(format = ImageFormat.PNG)
            val doc =
                VektorParser
                    .parse(
                        xml =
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
                    .rasterize(
                        document = doc,
                        size = PixelSize(width = 60, height = 60),
                        assetResolver = AssetResolver { bytes },
                    ).bitmap
                    .toRasterPixelMap()
            assertGreyStripeRow(pixels = pixels)
            assertGreyStripeRow(pixels = pixels, start = REDUCED_SIDE)
        }

    @Test
    fun `ordinary bilinear sampling is unchanged at sixty percent and full size and double size`() =
        runTest {
            awaitSkiaRuntime()
            val bitmap = stripedBitmap()
            for (factor in listOf(0.6f, 1f, 2f)) {
                val side = (bitmap.width * factor).toInt()
                val expected =
                    drawPixels(side = side) {
                        scale(scaleX = factor, scaleY = factor, pivot = Offset.Zero) {
                            drawImage(image = bitmap, filterQuality = FilterQuality.Low)
                        }
                    }
                val actual =
                    drawPixels(side = side) {
                        scale(
                            scaleX = factor,
                            scaleY = factor,
                            pivot = Offset.Zero,
                        ) { drawStripedImage(bitmap = bitmap) }
                    }
                for (y in 0 until side) {
                    for (x in 0 until side) {
                        assertEquals(
                            expected = expected[x, y],
                            actual = actual[x, y],
                            message = "scale $factor at $x,$y",
                        )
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
                drawPixels(side = REDUCED_SIDE) {
                    scale(scaleX = 0.1f, scaleY = 0.1f, pivot = Offset.Zero) {
                        drawImage(image = bitmap, filterQuality = FilterQuality.None)
                    }
                }
            val actual =
                drawPixels(side = REDUCED_SIDE) {
                    scale(scaleX = 0.1f, scaleY = 0.1f, pivot = Offset.Zero) {
                        drawStripedImage(bitmap = bitmap, rendering = ImageRendering.Pixelated)
                    }
                }
            for (x in 0 until REDUCED_SIDE) {
                assertEquals(
                    expected = expected[x, REDUCED_SIDE / 2],
                    actual = actual[x, REDUCED_SIDE / 2],
                    message = "column $x",
                )
            }
        }
}

internal const val REDUCED_SIDE = 30

/** Vertical stripes of three black pixels and three white pixels. */
internal fun stripedBitmap(): ImageBitmap {
    val side = 300
    val stripe = 3
    val bitmap = ImageBitmap(width = side, height = side)
    val canvas = Canvas(image = bitmap)
    canvas.drawRect(
        left = 0f,
        top = 0f,
        right = side.toFloat(),
        bottom = side.toFloat(),
        paint =
            Paint().apply {
                color =
                    Color.White
            },
    )
    val black = Paint().apply { color = Color.Black }
    for (x in 0 until side step 2 * stripe) {
        canvas.drawRect(
            left = x.toFloat(),
            top = 0f,
            right = (x + stripe).toFloat(),
            bottom = side.toFloat(),
            paint = black,
        )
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
            source = ImageRef.Resolved(key = BitmapKey(bitmap = bitmap), width = bitmap.width, height = bitmap.height),
            dst = Rect(x = 0f, y = 0f, width = bitmap.width.toFloat(), height = bitmap.height.toFloat()),
            imageRendering = rendering,
        )
    drawTree(scope = this, tree = listOf(element = picture), textMeasurer = null)
}

internal fun assertGreyStripeRow(
    pixels: PixelMap,
    start: Int = 0,
) {
    for (x in start + 1 until start + REDUCED_SIDE - 1) {
        val color = pixels[x, REDUCED_SIDE / 2]
        assertEquals(expected = 0.5f, actual = color.red, absoluteTolerance = 0.2f, message = "column $x")
        assertEquals(expected = 1f, actual = color.alpha, message = "column $x alpha")
    }
}

private fun drawPixels(
    side: Int,
    draw: DrawScope.() -> Unit,
): PixelMap {
    val bitmap = ImageBitmap(width = side, height = side)
    CanvasDrawScope().draw(
        density = Density(density = 1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = Canvas(image = bitmap),
        size = Size(width = side.toFloat(), height = side.toFloat()),
        block = draw,
    )
    return bitmap.toPixelMap()
}
