package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PatternOwnStyleSvgTest {
    @Test
    fun patternChildrenResolveInheritedCurrentColorAgainstTheirOwnColor() =
        runTest {
            assertEquals(
                expected = Color.Blue,
                actual =
                    patternPixel(
                        patternStyle = """fill="currentColor" color="red"""",
                        childStyle = """color="blue"""",
                    ),
            )
        }

    @Test
    fun patternChildrenInheritCssRule() =
        runTest {
            assertEquals(
                expected = Color.Red,
                actual = patternPixel(patternStyle = "", childStyle = "", extra = "<style>#p { fill: red }</style>"),
            )
        }

    @Test
    fun patternChildrenInheritInlineStyle() =
        runTest {
            assertEquals(
                expected = Color.Red,
                actual = patternPixel(patternStyle = """style="fill: red"""", childStyle = ""),
            )
        }

    @Test
    fun patternChildrenInheritFillOpacity() =
        runTest {
            assertEquals(
                expected = 0.5f,
                actual = patternPixel(patternStyle = """fill-opacity="0.5"""", childStyle = "").alpha,
                absoluteTolerance = 0.01f,
            )
        }

    @Test
    fun childFillOverridesPatternFill() =
        runTest {
            assertEquals(
                expected = Color.Blue,
                actual = patternPixel(patternStyle = """fill="red"""", childStyle = """fill="blue""""),
            )
        }

    /** @covers SVG11.13.3.11 */
    @Test
    fun borrowedTileInheritsFromSourcePattern() =
        runTest {
            awaitSkiaRuntime()
            val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 50 50">
                <defs><pattern id="base" width="50" height="50" patternUnits="userSpaceOnUse" fill="red">
                <rect width="50" height="50"/></pattern><pattern id="p" href="#base" fill="blue"/></defs>
                <rect width="50" height="50" fill="url(#p)"/></svg>"""
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = svg,
                        size = PixelSize(width = 50, height = 50),
                    ).bitmap
                    .toRasterPixelMap()
            assertEquals(expected = Color.Red, actual = pixels[25, 25])
        }

}

private suspend fun patternPixel(
    patternStyle: String,
    childStyle: String,
    extra: String = "",
): Color {
    awaitSkiaRuntime()
    val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 50 50">
        <defs>$extra<pattern id="p" patternUnits="userSpaceOnUse" width="50" height="50" $patternStyle>
        <rect width="50" height="50" $childStyle/></pattern></defs>
        <rect width="50" height="50" fill="url(#p)"/></svg>"""
    return VektorRasterizer
        .rasterizeSvg(
            xml = svg,
            size = PixelSize(width = 50, height = 50),
        ).bitmap
        .toRasterPixelMap()[25, 25]
}
