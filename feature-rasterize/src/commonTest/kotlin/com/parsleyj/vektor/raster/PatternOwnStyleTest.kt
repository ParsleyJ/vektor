package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.write.writeSvg
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PatternOwnStyleTest {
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

    @Test
    fun editingPatternStyleAfterDrawingInvalidatesCache() =
        runTest {
            awaitSkiaRuntime()
            val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 50 50">
                <defs><pattern id="p" width="50" height="50" patternUnits="userSpaceOnUse" fill="red">
                <rect width="50" height="50"/></pattern><pattern id="blue" fill="blue"/></defs>
                <rect width="50" height="50" fill="url(#p)"/></svg>"""
            val original = VektorParser.parse(xml = svg).doc
            assertEquals(expected = Color.Red, actual = documentPixel(document = original))
            val changed =
                original.set(
                    svgId = "p",
                    attr = Attributes.Style,
                    value = original.get(svgId = "blue", attr = Attributes.Style),
                )
            assertEquals(expected = Color.Blue, actual = documentPixel(document = changed))
            assertEquals(expected = Color.Red, actual = documentPixel(document = original))
        }

    @Test
    fun writerRoundTripPreservesPatternStyle() =
        runTest {
            awaitSkiaRuntime()
            val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 50 50">
                <defs><pattern id="p" width="50" height="50" patternUnits="userSpaceOnUse"
                style="fill: red; fill-opacity: 0.5"><rect width="50" height="50"/></pattern></defs>
                <rect width="50" height="50" fill="url(#p)"/></svg>"""
            val original = VektorParser.parse(xml = svg).doc
            val reparsed = VektorParser.parse(xml = writeSvg(doc = original).svg).doc
            assertEquals(expected = documentPixel(document = original), actual = documentPixel(document = reparsed))
            assertEquals(expected = 0.5f, actual = documentPixel(document = reparsed).alpha, absoluteTolerance = 0.01f)
        }

    @Test
    fun writerRoundTripPreservesTranslucentPatternPaintAndChildOverride() =
        runTest {
            awaitSkiaRuntime()
            val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 50 50">
                <defs><pattern id="p" width="50" height="50" patternUnits="userSpaceOnUse" fill="rgba(255,0,0,0.5)">
                <rect width="25" height="50"/><rect x="25" width="25" height="50" fill="blue"/></pattern></defs>
                <rect width="50" height="50" fill="url(#p)"/></svg>"""
            val original = VektorParser.parse(xml = svg).doc
            val reparsed = VektorParser.parse(xml = writeSvg(doc = original).svg).doc
            val before =
                VektorRasterizer
                    .rasterize(
                        document = original,
                        size = PixelSize(width = 50, height = 50),
                    ).bitmap
                    .toRasterPixelMap()
            val after =
                VektorRasterizer
                    .rasterize(
                        document = reparsed,
                        size = PixelSize(width = 50, height = 50),
                    ).bitmap
                    .toRasterPixelMap()
            assertEquals(expected = before[10, 25], actual = after[10, 25])
            assertEquals(expected = before[40, 25], actual = after[40, 25])
            assertEquals(expected = Color.Blue, actual = after[40, 25])
            assertEquals(expected = 0.5f, actual = after[10, 25].alpha, absoluteTolerance = 0.01f)
        }
}

private suspend fun documentPixel(document: SvgDocument): Color =
    VektorRasterizer
        .rasterize(
            document = document,
            size = PixelSize(width = 50, height = 50),
        ).bitmap
        .toRasterPixelMap()[25, 25]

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
