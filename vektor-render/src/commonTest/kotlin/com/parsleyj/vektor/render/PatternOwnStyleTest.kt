package com.parsleyj.vektor.render

import com.parsleyj.vektor.PixelSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.writeSvg
import com.parsleyj.vektor.get
import com.parsleyj.vektor.set
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PatternOwnStyleTest {
    @Test
    fun patternChildrenResolveInheritedCurrentColorAgainstTheirOwnColor() =
        runTest {
            assertEquals(Color.Blue, patternPixel("""fill="currentColor" color="red"""", """color="blue""""))
        }

    @Test
    fun patternChildrenInheritCssRule() =
        runTest {
            assertEquals(Color.Red, patternPixel("", "", "<style>#p { fill: red }</style>"))
        }

    @Test
    fun patternChildrenInheritInlineStyle() =
        runTest {
            assertEquals(Color.Red, patternPixel("""style="fill: red"""", ""))
        }

    @Test
    fun patternChildrenInheritFillOpacity() =
        runTest {
            assertEquals(0.5f, patternPixel("""fill-opacity="0.5"""", "").alpha, 0.01f)
        }

    @Test
    fun childFillOverridesPatternFill() =
        runTest {
            assertEquals(Color.Blue, patternPixel("""fill="red"""", """fill="blue""""))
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
            val pixels = VektorRasterizer.rasterizeSvg(svg, PixelSize(50, 50)).bitmap.toRasterPixelMap()
            assertEquals(Color.Red, pixels[25, 25])
        }

    @Test
    fun editingPatternStyleAfterDrawingInvalidatesCache() =
        runTest {
            awaitSkiaRuntime()
            val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 50 50">
                <defs><pattern id="p" width="50" height="50" patternUnits="userSpaceOnUse" fill="red">
                <rect width="50" height="50"/></pattern><pattern id="blue" fill="blue"/></defs>
                <rect width="50" height="50" fill="url(#p)"/></svg>"""
            val original = VektorParser.parse(svg).doc
            assertEquals(Color.Red, documentPixel(original))
            val changed = original.set("p", Attributes.Style, original.get("blue", Attributes.Style))
            assertEquals(Color.Blue, documentPixel(changed))
            assertEquals(Color.Red, documentPixel(original))
        }

    @Test
    fun writerRoundTripPreservesPatternStyle() =
        runTest {
            awaitSkiaRuntime()
            val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 50 50">
                <defs><pattern id="p" width="50" height="50" patternUnits="userSpaceOnUse"
                style="fill: red; fill-opacity: 0.5"><rect width="50" height="50"/></pattern></defs>
                <rect width="50" height="50" fill="url(#p)"/></svg>"""
            val original = VektorParser.parse(svg).doc
            val reparsed = VektorParser.parse(writeSvg(original).svg).doc
            assertEquals(documentPixel(original), documentPixel(reparsed))
            assertEquals(0.5f, documentPixel(reparsed).alpha, 0.01f)
        }

    @Test
    fun writerRoundTripPreservesTranslucentPatternPaintAndChildOverride() =
        runTest {
            awaitSkiaRuntime()
            val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 50 50">
                <defs><pattern id="p" width="50" height="50" patternUnits="userSpaceOnUse" fill="rgba(255,0,0,0.5)">
                <rect width="25" height="50"/><rect x="25" width="25" height="50" fill="blue"/></pattern></defs>
                <rect width="50" height="50" fill="url(#p)"/></svg>"""
            val original = VektorParser.parse(svg).doc
            val reparsed = VektorParser.parse(writeSvg(original).svg).doc
            val before = VektorRasterizer.rasterize(original, PixelSize(50, 50)).bitmap.toRasterPixelMap()
            val after = VektorRasterizer.rasterize(reparsed, PixelSize(50, 50)).bitmap.toRasterPixelMap()
            assertEquals(before[10, 25], after[10, 25])
            assertEquals(before[40, 25], after[40, 25])
            assertEquals(Color.Blue, after[40, 25])
            assertEquals(0.5f, after[10, 25].alpha, 0.01f)
        }
}

private suspend fun documentPixel(document: SvgDocument): Color =
    VektorRasterizer.rasterize(document, PixelSize(50, 50)).bitmap.toRasterPixelMap()[25, 25]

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
    return VektorRasterizer.rasterizeSvg(svg, PixelSize(50, 50)).bitmap.toRasterPixelMap()[25, 25]
}
