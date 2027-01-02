package com.parsleyj.vektor.raster.headless

import com.parsleyj.vektor.raster.rasterizeSvg

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.raster.toRasterPixelMap
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** Pixel evidence for the subregion of `<feBlend>`. */
class FeBlendRenderTest {
    @Test
    fun `feBlend paints only its subregion`() {
        val pixels =
            runBlocking {
                VektorRasterizer.rasterizeSvg(
                    xml =
                        """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
                            <filter id="f" filterUnits="userSpaceOnUse" x="0" y="0" width="200" height="100">
                                <feFlood flood-color="red" result="r"/>
                                <feBlend in="r" in2="SourceGraphic" x="0" y="0" width="30" height="100"/>
                            </filter>
                            <rect width="200" height="100" filter="url(#f)" fill="#00f"/>
                        </svg>""",
                    size = PixelSize(width = 400, height = 200),
                    background = ArgbColor.TRANSPARENT,
                )
            }.bitmap.toRasterPixelMap()
        val painted =
            (0 until pixels.height).sumOf { y ->
                (0 until pixels.width).count { x -> pixels[x, y].alpha > 0f }
            }
        assertEquals(expected = 60 * 200, actual = painted)
    }
}
