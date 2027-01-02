package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.Severity
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InvalidCoordinateRenderTest {
    @Test
    fun invalidCoordinatesWarnAndLeaveSiblingsVisible() =
        runTest {
            awaitSkiaRuntime()
            for (value in listOf("NaN", "Infinity", "1e999", "1f", "1d", "0x1.8p2")) {
                for (effect in listOf("""opacity=".99"""", """filter="url(#f)"""")) {
                    val parsed =
                        VektorParser.parse(
                            xml = """<svg viewBox="0 0 100 100">
                                <filter id="f"><feOffset dx="0"/></filter>
                                <g $effect>
                                    <rect width="60" height="60" fill="#ffcc00"/>
                                    <rect x="$value" y="80" width="5" height="5"/>
                                </g>
                            </svg>""",
                        )
                    val pixels =
                        VektorRasterizer
                            .rasterize(
                                document = parsed.doc,
                                size = PixelSize(width = 100, height = 100),
                            ).bitmap
                            .toRasterPixelMap()
                    assertTrue(actual = pixels[30, 30].alpha > 0.9f, message = "$value in $effect hid the sibling")
                    val issue = parsed.issues.single()
                    assertEquals(expected = Severity.Warning, actual = issue.severity)
                    assertEquals(expected = """could not parse x="$value"; treating as unset""", actual = issue.message)
                }
            }
        }
}
