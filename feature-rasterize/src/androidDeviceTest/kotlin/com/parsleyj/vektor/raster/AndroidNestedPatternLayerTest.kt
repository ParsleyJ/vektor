package com.parsleyj.vektor.raster

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.geometry.Affine
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue
import android.graphics.Color as AndroidColor

private const val SIDE = 80

class AndroidNestedPatternLayerTest {
    @Test
    fun nestedStripesStayDistinctUnderMask() =
        runTest {
            assertStripes("mask")
        }

    @Test
    fun nestedStripesStayDistinctUnderFilter() =
        runTest {
            assertStripes("filter")
        }

    @Test
    fun nestedStripesStayDistinctWithoutLayer() =
        runTest {
            assertStripes("none")
        }
}

private suspend fun assertStripes(layer: String) {
    val unrotated = false
    val rotated = true
    for (width in listOf(".05", "40")) {
        for (isRotated in listOf(unrotated, rotated)) {
            onBothCanvases(patternSvg(width, layer, isRotated)) { canvas, picture ->
                for (y in 20..31) {
                    val pixel = picture.getPixel(40, y)
                    val red = AndroidColor.red(pixel)
                    val distinct =
                        if (y % 2 == 0) {
                            red < 64
                        } else {
                            red > 191
                        }
                    assertTrue(
                        AndroidColor.alpha(pixel) > 220 && distinct,
                        "$canvas width=$width layer=$layer rotated=$isRotated y=$y pixel=$pixel",
                    )
                }
            }
        }
    }
}

private fun patternSvg(
    width: String,
    layer: String,
    rotated: Boolean,
): String {
    val stripes =
        if (rotated) {
            "<rect width='1' height='1' fill='white'/><rect width='.5' height='1' fill='black'/>"
        } else {
            "<rect width='1' height='1' fill='white'/><rect width='1' height='.5' fill='black'/>"
        }
    val transform =
        if (rotated) {
            "translate($width 0) rotate(90)"
        } else {
            ""
        }
    val rect =
        if (rotated) {
            "width='40' height='$width'"
        } else {
            "width='$width' height='40'"
        }
    val effect =
        when (layer) {
            "mask" -> "mask='url(#m)'"
            "filter" -> "filter='url(#f)'"
            else -> ""
        }
    return """
        <svg viewBox='0 0 80 80'>
          <defs>
            <pattern id='inner' width='1' height='1' patternUnits='userSpaceOnUse'>$stripes</pattern>
            <mask id='m' maskUnits='userSpaceOnUse' x='-100' y='-100' width='300' height='300'>
              <rect x='-100' y='-100' width='300' height='300' fill='white'/>
            </mask>
            <filter id='f' filterUnits='userSpaceOnUse' x='-100' y='-100' width='300' height='300'>
              <feDropShadow dx='0' dy='0' stdDeviation='0' flood-opacity='0'/>
            </filter>
            <pattern id='outer' width='$width' height='40' patternUnits='userSpaceOnUse'>
              <g transform='$transform' $effect><rect $rect fill='url(#inner)'/></g>
            </pattern>
          </defs>
          <g transform='scale(2)'><rect width='40' height='40' fill='url(#outer)'/></g>
        </svg>
        """.trimIndent()
}

private suspend fun onBothCanvases(
    svg: String,
    check: (String, Bitmap) -> Unit,
) {
    val doc = VektorParser.parse(svg).doc
    check(
        "software",
        VektorRasterizer
            .rasterize(doc, PixelSize(SIDE, SIDE))
            .bitmap
            .toComposeBitmap()
            .asAndroidBitmap(),
    )
    val prepared = VektorRasterizer.prepareSvgUnloaded(doc)
    val picture =
        hardwarePicture { canvas ->
            CanvasDrawScope().draw(
                Density(1f),
                LayoutDirection.Ltr,
                Canvas(canvas),
                Size(SIDE.toFloat(), SIDE.toFloat()),
            ) {
                prepared.draw(this, Affine.identity(), testTextMeasurer())
            }
        }
    check("hardware", picture)
}
