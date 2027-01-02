package com.parsleyj.vektor.render

import com.parsleyj.vektor.PixelSize
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.Severity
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
                            """<svg viewBox="0 0 100 100">
                                <filter id="f"><feOffset dx="0"/></filter>
                                <g $effect>
                                    <rect width="60" height="60" fill="#ffcc00"/>
                                    <rect x="$value" y="80" width="5" height="5"/>
                                </g>
                            </svg>""",
                        )
                    val pixels = VektorRasterizer.rasterize(parsed.doc, PixelSize(100, 100)).bitmap.toRasterPixelMap()
                    assertTrue(pixels[30, 30].alpha > 0.9f, "$value in $effect hid the sibling")
                    val issue = parsed.issues.single()
                    assertEquals(Severity.Warning, issue.severity)
                    assertEquals("""could not parse x="$value"; treating as unset""", issue.message)
                }
            }
        }
}
