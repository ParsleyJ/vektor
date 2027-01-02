package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.VektorParser
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FeImageLargeRegionTest {
    @Test
    fun nestedPatternInFragmentKeepsStripesUnderRotation() {
        val svg =
            """
            <svg viewBox="0 0 40 320"><defs>
              <pattern id="inner" width=".25" height="1" patternUnits="userSpaceOnUse">
                <rect width=".25" height="1" fill="white"/><rect width=".125" height="1" fill="black"/>
              </pattern>
              <rect id="fragment" width="40" height=".0625" fill="url(#inner)"/>
              <filter id="f" filterUnits="userSpaceOnUse" x="0" y="0" width="40" height=".0625"><feImage href="#fragment"/></filter>
              <pattern id="outer" width=".0625" height="40" patternUnits="userSpaceOnUse">
                <g transform="translate(.0625 0) rotate(90)"><rect width="40" height=".0625" filter="url(#f)"/></g>
              </pattern>
            </defs><g transform="scale(1,8)"><rect width="40" height="40" fill="url(#outer)"/></g></svg>
            """
        val pixels =
            RenderTestSupport.rasterizeToPixels(
                doc =
                    runBlocking {
                        VektorParser.parse(xml = svg)
                    }.doc,
                size = IntSize(width = 40, height = 320),
            )
        for (y in 20..31) {
            assertEquals(expected = listOf(Color.Black, Color.White)[y % 2], actual = pixels[20, y], message = "row $y")
        }
    }

    @Test
    fun patternInFragmentKeepsStripesUnderUnevenScale() {
        val svg =
            """
            <svg viewBox="0 0 96 96">
              <defs>
                <pattern id="p" width="2" height=".5" patternUnits="userSpaceOnUse">
                  <rect width="2" height=".5" fill="red"/>
                  <rect y=".25" width="2" height=".25" fill="blue"/>
                </pattern>
                <rect id="fragment" width="96" height="24" fill="url(#p)"/>
                <filter id="f" filterUnits="userSpaceOnUse" x="0" y="0" width="96" height="24">
                  <feImage href="#fragment"/>
                </filter>
              </defs>
              <g transform="scale(1,4)"><rect width="96" height="24" filter="url(#f)"/></g>
            </svg>
            """
        val pixels =
            RenderTestSupport.rasterizeToPixels(
                doc =
                    runBlocking {
                        VektorParser.parse(xml = svg)
                    }.doc,
                size = IntSize(width = 96, height = 96),
            )
        for (row in 0 until 96) {
            assertEquals(
                expected = listOf(Color.Red, Color.Blue)[row % 2],
                actual = pixels[48, row],
                message = "row $row",
            )
        }
    }

    /** @covers SVG11.15.18.01 */
    @Test
    fun `an element drawn by feImage keeps its place in a region above the bitmap limit`() {
        // At this scale the region is 10,000 pixels wide.
        val svg =
            """<svg viewBox="0 0 200 200"><rect id="r" x="10" y="10" width="5" height="5" fill="#f00"/>
            <filter id="f" filterUnits="userSpaceOnUse" x="0" y="0" width="1000" height="1000"><feImage href="#r"/></filter>
            <g transform="scale(10)"><rect width="1000" height="1000" filter="url(#f)"/></g></svg>"""
        val pixels =
            RenderTestSupport.rasterizeToPixels(
                doc =
                    runBlocking {
                        VektorParser.parse(xml = svg)
                    }.doc,
                size = IntSize(width = 200, height = 200),
            )

        assertEquals(expected = Color.Red, actual = pixels[125, 125])
        assertEquals(expected = Color.White, actual = pixels[90, 90])
        assertEquals(expected = Color.White, actual = pixels[160, 160])
    }

    @Test
    fun `an element drawn by feImage is sharp under a turn and under a scale in one direction`() {
        for (transform in listOf(
            "scale(20)",
            "rotate(90) translate(0 -200) scale(20)",
            "scale(1 20)",
            "scale(-20 20) translate(-10 0)",
        )) {
            val size =
                if ("1 20" in transform) {
                    200
                } else {
                    10
                }
            val svg =
                """<svg viewBox="0 0 200 200"><rect id="r" x="${size * 3 / 10f}" y="3.03" width="${size * 4 / 10f}" height="4" fill="#f00"/>
                <filter id="f" filterUnits="userSpaceOnUse" x="0" y="0" width="$size" height="10"><feImage href="#r"/></filter>
                <g transform="$transform"><rect width="$size" height="10" filter="url(#f)"/></g></svg>"""
            val pixels =
                RenderTestSupport.rasterizeToPixels(
                    doc =
                        runBlocking {
                            VektorParser.parse(xml = svg)
                        }.doc,
                    size = IntSize(width = 200, height = 200),
                )
            val blended =
                (0 until 200).count { pixels[100, it].isBlended() } +
                    (0 until 200).count { pixels[it, 100].isBlended() }
            assertEquals(expected = Color.Red, actual = pixels[100, 100], message = transform)
            assertTrue(actual = blended <= 8, message = "$transform: $blended blended pixels on two lines")
        }
    }

    private fun Color.isBlended(): Boolean = this != Color.Red && this != Color.White
}
