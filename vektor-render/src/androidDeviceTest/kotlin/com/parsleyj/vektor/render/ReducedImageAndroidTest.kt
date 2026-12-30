package com.parsleyj.vektor.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.test.Test

class ReducedImageAndroidTest {
    @Test
    fun softwareAndHardwareCanvasesBothSmoothASmallPicture() {
        val source = stripedBitmap()
        val software = ImageBitmap(REDUCED_SIDE, REDUCED_SIDE)
        drawReducedPicture(Canvas(software), source)
        assertGreyStripeRow(software.toPixelMap())

        val hardware = hardwarePicture { canvas -> drawReducedPicture(Canvas(canvas), source) }
        assertGreyStripeRow(hardware.asImageBitmap().toPixelMap())
    }

    private fun drawReducedPicture(
        canvas: Canvas,
        source: ImageBitmap,
    ) {
        CanvasDrawScope().draw(
            Density(1f),
            LayoutDirection.Ltr,
            canvas,
            Size(REDUCED_SIDE.toFloat(), REDUCED_SIDE.toFloat()),
        ) {
            scale(0.1f, 0.1f, pivot = Offset.Zero) { drawStripedImage(source) }
        }
    }
}
