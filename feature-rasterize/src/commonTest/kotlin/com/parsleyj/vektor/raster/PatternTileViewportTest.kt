package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** A tile stands in the viewport around its pattern: there 10% is 5 units (10 pixels), not the 20 of the root. */
class PatternTileViewportTest {
    @Test
    fun `a filter in a tile measures the viewport around the pattern`() =
        runTest { assertRegion(inside = """$TILE<rect width="50" height="50" fill="url(#p)"/>""", outside = "") }

    @Test
    fun `also when the shape and the pattern that borrows the tile stand elsewhere`() =
        runTest {
            val borrower = """<pattern id="q" href="#p" patternTransform="translate(100 100) scale(2)"/>"""
            assertRegion(
                inside = TILE,
                outside = """$borrower<rect x="100" y="100" width="100" height="100" fill="url(#q)"/>""",
            )
        }

    private suspend fun assertRegion(
        inside: String,
        outside: String,
    ) {
        awaitSkiaRuntime()
        val svg =
            """
            <svg viewBox="0 0 200 200">
              <svg x="100" y="100" width="100" height="100" viewBox="0 0 50 50">$inside</svg>$outside
            </svg>
            """.trimIndent()
        val pixels =
            VektorRasterizer
                .rasterize(document = VektorParser.parse(xml = svg).doc, size = PixelSize(width = 200, height = 200))
                .bitmap
                .toRasterPixelMap()
        assertEquals(
            expected = 1f,
            actual = pixels[120, 120].green,
            absoluteTolerance = 0.05f,
            message = "inside the filter region, which goes from 110 to 160",
        )
        assertEquals(
            expected = 0f,
            actual = pixels[180, 180].alpha,
            absoluteTolerance = 0.05f,
            message = "outside the filter region",
        )
    }
}

private const val TILE =
    """<filter id="f" filterUnits="userSpaceOnUse" x="10%" y="10%" width="50%" height="50%"><feFlood flood-color="#0f0"/></filter>
       <pattern id="p" patternUnits="userSpaceOnUse" width="50" height="50">
         <rect x="5" y="5" width="40" height="40" fill="#00f" filter="url(#f)"/>
       </pattern>"""
