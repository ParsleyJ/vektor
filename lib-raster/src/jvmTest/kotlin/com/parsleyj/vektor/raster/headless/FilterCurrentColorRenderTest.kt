package com.parsleyj.vektor.raster.headless

import com.parsleyj.vektor.raster.rasterizeSvg

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.raster.toRasterPixelMap
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** `currentColor` in a filter is the `color` of the element it stands on, or the one that element inherits. */
class FilterCurrentColorRenderTest {
    /** @covers SVG11.12.2.01 */
    @Test
    fun `currentColor in a filter draws like the colour it stands for`() {
        val flood = """<feFlood flood-color="@"/>"""
        val shadow = """<feDropShadow dx="8" dy="8" stdDeviation="0" flood-color="@"/>"""
        val diffuse = """<feDiffuseLighting lighting-color="@"><feDistantLight azimuth="45" elevation="60"/></feDiffuseLighting>"""
        val specular = """<feSpecularLighting lighting-color="@"><feDistantLight azimuth="45" elevation="60"/></feSpecularLighting>"""
        val rect = """<rect x="16" y="16" width="24" height="24" fill="#00f" filter="url(#f)"/>"""
        val cases = mutableMapOf<String, String>()
        for (primitive in listOf(flood, shadow, diffuse, specular)) {
            val own = primitive.replaceFirst(oldValue = " ", newValue = """ color="red" """)
            cases["own $own"] = """<g color="lime"><filter id="f" color="blue">$own</filter></g>$rect"""
            cases["filter $primitive"] = """<g color="lime"><filter id="f" color="red">$primitive</filter></g>$rect"""
            cases["around $primitive"] =
                """<g color="red"><filter id="f">$primitive</filter></g><g color="lime">$rect</g>"""
            cases["rule $primitive"] =
                """<style>g{color:red}</style><g color="lime"><filter id="f">$primitive</filter></g>$rect"""
        }
        val function = """x="16" y="16" width="24" height="24" fill="#00f" style="filter:drop-shadow(8px 8px 0 @)""""
        cases["function own"] = """<rect color="red" $function/>"""
        cases["function inherited"] = """<g color="red"><rect $function/></g>"""
        cases["function rule for two"] =
            """<style>rect{filter:drop-shadow(8px 8px 0 @)}</style>""" +
            """<rect color="lime" width="20" height="20"/><rect color="red" x="32" width="20" height="20"/>"""
        cases["function use"] = """<defs><rect id="r" $function/></defs><use href="#r" color="red"/>"""
        val wrong =
            cases.filter { case ->
                val expected =
                    if (case.key == "function rule for two") {
                        """<rect color="lime" width="20" height="20" style="filter:drop-shadow(8px 8px 0 lime)"/>""" +
                            """<rect x="32" width="20" height="20" style="filter:drop-shadow(8px 8px 0 red)"/>"""
                    } else {
                        case.value.replace(oldValue = "@", newValue = "red")
                    }
                pixelsOf(body = case.value.replace(oldValue = "@", newValue = "currentColor")) !=
                    pixelsOf(body = expected)
            }
        assertEquals(expected = emptyList(), actual = wrong.keys.toList())
    }

    @Test
    fun `a flood fills with the current colour`() {
        assertEquals(
            expected = Color.Red,
            actual = filtered(primitive = """<feFlood flood-color="currentColor"/>""")[28, 28],
        )
    }

    @Test
    fun `a drop shadow has the current colour`() {
        val shadow =
            filtered(primitive = """<feDropShadow dx="8" dy="8" stdDeviation="0" flood-color="currentColor"/>""")
        assertEquals(expected = Color.Blue, actual = shadow[28, 28])
        assertEquals(expected = Color.Red, actual = shadow[41, 41])
    }

    @Test
    fun `a diffuse light has the current colour`() {
        val lit =
            filtered(
                primitive = """<feDiffuseLighting lighting-color="currentColor">$LIGHT_FROM_ABOVE</feDiffuseLighting>""",
            )
        assertEquals(expected = Color.Red, actual = lit[28, 28])
    }

    @Test
    fun `a specular light has the current colour`() {
        val lit =
            filtered(
                primitive = """<feSpecularLighting lighting-color="currentColor">$LIGHT_FROM_ABOVE</feSpecularLighting>""",
            )
        assertEquals(expected = Color.Red, actual = lit[28, 28])
    }
}

/** A light that falls straight on a flat surface, which then has the full colour of the light. */
private const val LIGHT_FROM_ABOVE = """<feDistantLight elevation="90"/>"""

/** A blue square from 16 to 40, drawn through a filter with [primitive]; `color` is red around the filter and lime around the square. */
private fun filtered(primitive: String): PixelMap =
    draw(
        body =
            """<g color="red"><filter id="f" color-interpolation-filters="sRGB">$primitive</filter></g>""" +
                """<g color="lime"><rect x="16" y="16" width="24" height="24" fill="#00f" filter="url(#f)"/></g>""",
    )

private fun pixelsOf(body: String): List<Int> = draw(body = body).buffer.toList()

private fun draw(body: String): PixelMap =
    runBlocking {
        VektorRasterizer.rasterizeSvg(
            xml = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">$body</svg>""",
            size = PixelSize(width = 64, height = 64),
            background = ArgbColor.WHITE,
        )
    }.bitmap.toRasterPixelMap()
