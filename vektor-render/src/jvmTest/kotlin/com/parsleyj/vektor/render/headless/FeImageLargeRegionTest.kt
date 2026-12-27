package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class FeImageLargeRegionTest {
    /** @covers SVG11.15.18.01 */
    @Test
    fun `an element drawn by feImage keeps its place in a region above the bitmap limit`() {
        // At this scale the region is 10,000 pixels wide.
        val svg =
            """<svg viewBox="0 0 200 200"><rect id="r" x="10" y="10" width="5" height="5" fill="#f00"/>
            <filter id="f" filterUnits="userSpaceOnUse" x="0" y="0" width="1000" height="1000"><feImage href="#r"/></filter>
            <g transform="scale(10)"><rect width="1000" height="1000" filter="url(#f)"/></g></svg>"""
        val pixels = RenderTestSupport.rasterizeToPixels(runBlocking { VektorParser.parse(svg) }.doc, IntSize(200, 200))

        assertEquals(Color.Red, pixels[125, 125])
        assertEquals(Color.White, pixels[90, 90])
        assertEquals(Color.White, pixels[160, 160])
    }
}
