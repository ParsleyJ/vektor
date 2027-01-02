package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ImageFormat
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

class ReducedFilterImageTest {
    /** @covers SVG11.15.18.01 */
    @Test
    fun `feImage minifies through the filter placement and root viewbox`() =
        runTest {
            val bytes = stripedBitmap().encode(format = ImageFormat.PNG)
            val doc =
                VektorParser
                    .parse(
                        xml =
                            """
                            <svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink"
                                 viewBox="0 0 150 150">
                              <defs>
                                <filter id="picture" filterUnits="userSpaceOnUse" x="0" y="0" width="150" height="150">
                                  <feImage xlink:href="stripes.png" x="0" y="0" width="150" height="150"/>
                                </filter>
                              </defs>
                              <rect width="150" height="150" filter="url(#picture)"/>
                            </svg>
                            """.trimIndent(),
                    ).doc
            val bitmap =
                VektorRasterizer
                    .rasterize(
                        document = doc,
                        size =
                            PixelSize(
                                width = REDUCED_SIDE,
                                height = REDUCED_SIDE,
                            ),
                        assetResolver =
                            AssetResolver {
                                bytes
                            },
                    ).bitmap
            assertGreyStripeRow(pixels = bitmap.toPixelMap())
        }
}
