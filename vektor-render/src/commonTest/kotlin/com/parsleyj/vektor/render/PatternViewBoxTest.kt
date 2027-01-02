package com.parsleyj.vektor.render

import com.parsleyj.vektor.PixelSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.Build
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.PatternUnits
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PatternViewBoxTest {
    @Test
    fun viewBoxFitsAndClipsTileContent() =
        runTest {
            for (box in listOf("0 0 2 2", "0 0 100 100", "10 20 100 100")) {
                val rect =
                    when (box) {
                        "0 0 2 2" -> """<rect width="1" height="2" fill="red"/>"""
                        "0 0 100 100" -> """<rect width="50" height="100" fill="red"/>"""
                        else -> """<rect x="10" y="20" width="50" height="100" fill="red"/>"""
                    }
                val pixels = drawPattern("""patternUnits="userSpaceOnUse" width="40" height="40" viewBox="$box" """, rect)
                assertEquals(Color.Red, pixels[10, 20], box)
                assertEquals(Color.Transparent, pixels[30, 20], box)
                assertEquals(Color.Red, pixels[50, 20], box)
            }
        }

    /** @covers SVG11.13.3.12 */
    @Test
    fun meetSliceAndNoneUseTileViewport() =
        runTest {
            val rect = """<rect width="10" height="10" fill="red"/>"""
            val common = """patternUnits="userSpaceOnUse" width="40" height="20" viewBox="0 0 10 10""""
            val meet = drawPattern(common, rect)
            assertEquals(Color.Transparent, meet[5, 10])
            assertEquals(Color.Red, meet[20, 10])
            val slice = drawPattern("""$common preserveAspectRatio="xMidYMid slice"""", rect)
            assertEquals(Color.Red, slice[5, 10])
            assertEquals(Color.Red, slice[35, 10])
            val none = drawPattern("""$common preserveAspectRatio="none"""", rect)
            assertEquals(Color.Red, none[5, 10])
            assertEquals(Color.Red, none[35, 10])
        }

    @Test
    fun allAlignmentsPlaceTheFittedContent() =
        runTest {
            val rect = """<rect width="10" height="10" fill="red"/>"""
            for (horizontal in listOf("Min", "Mid", "Max")) {
                for (vertical in listOf("Min", "Mid", "Max")) {
                    val par = "x${horizontal}Y$vertical meet"
                    val wide =
                        drawPattern(
                            """patternUnits="userSpaceOnUse" width="40" height="20" viewBox="0 0 10 10" preserveAspectRatio="$par"""",
                            rect,
                        )
                    val x =
                        when (horizontal) {
                            "Min" -> 5
                            "Mid" -> 15
                            else -> 25
                        }
                    assertEquals(Color.Red, wide[x, 10], par)
                    assertEquals(expectedColor(horizontal == "Min"), wide[5, 10], par)
                    assertEquals(expectedColor(horizontal == "Max"), wide[35, 10], par)
                    val tall =
                        drawPattern(
                            """patternUnits="userSpaceOnUse" width="20" height="40" viewBox="0 0 10 10" preserveAspectRatio="$par"""",
                            rect,
                        )
                    val y =
                        when (vertical) {
                            "Min" -> 5
                            "Mid" -> 15
                            else -> 25
                        }
                    assertEquals(Color.Red, tall[10, y], par)
                    assertEquals(expectedColor(vertical == "Min"), tall[10, 5], par)
                    assertEquals(expectedColor(vertical == "Max"), tall[10, 35], par)
                }
            }
        }

    @Test
    fun sliceClipsAndPatternTransformActsOutsideTheFit() =
        runTest {
            val rect = """<rect width="2" height="10" fill="red"/>"""
            val slice =
                drawPattern(
                    """patternUnits="userSpaceOnUse" width="20" height="40" viewBox="0 0 10 10" preserveAspectRatio="xMidYMid slice"""",
                    rect,
                )
            assertEquals(Color.Transparent, slice[1, 20])
            val transformed =
                drawPattern(
                    """patternUnits="userSpaceOnUse" width="20" height="20" viewBox="0 0 10 10" patternTransform="scale(2)"""",
                    """<rect width="5" height="10" fill="red"/>""",
                )
            assertEquals(Color.Red, transformed[10, 20])
            assertEquals(Color.Transparent, transformed[30, 20])
            assertEquals(Color.Red, transformed[50, 20])
        }

    @Test
    fun percentagesUseTheViewportAroundThePattern() =
        runTest {
            val pixels =
                drawPattern(
                    """patternUnits="userSpaceOnUse" width="40" height="40" viewBox="0 0 10 10"""",
                    """<rect width="50%" height="100%" fill="red"/>""",
                )
            assertEquals(Color.Red, pixels[30, 20])
        }

    @Test
    fun transformOriginInATileMeasuresTheViewportAroundThePattern() =
        runTest {
            val pixels =
                drawPattern(
                    """patternUnits="userSpaceOnUse" width="40" height="20" viewBox="0 0 40 20"""",
                    """<rect x="5" y="5" width="10" height="10" fill="red" transform="rotate(90)" transform-origin="25% 50%"/>""",
                )
            assertEquals(Color.Red, pixels[30, 10])
            assertEquals(Color.Transparent, pixels[10, 10])
        }

    @Test
    fun zeroSizedViewBoxPaintsNothing() =
        runTest {
            for (box in listOf("0 0 0 10", "0 0 10 0")) {
                awaitSkiaRuntime()
                val issues = mutableListOf<SvgIssue>()
                val svg =
                    """<svg viewBox="0 0 80 40"><pattern id="p" patternUnits="userSpaceOnUse" width="40" height="40" viewBox="$box">""" +
                        """<rect width="10" height="10" fill="red"/></pattern><rect width="80" height="40" fill="url(#p)"/></svg>"""
                val pixels =
                    VektorRasterizer
                        .rasterize(VektorParser.parse(svg).doc, PixelSize(80, 40), onIssue = issues::add)
                        .bitmap.toRasterPixelMap()
                assertEquals(Color.Transparent, pixels[30, 30], box)
                assertTrue(issues.any { it.severity == Severity.Warning && "viewBox" in it.message }, "$box: $issues")
            }
        }

    @Test
    fun aBuiltPatternWithANegativeWidthViewBoxPaintsNothingAndWarns() =
        runTest {
            awaitSkiaRuntime()
            val issues = mutableListOf<SvgIssue>()
            val pattern =
                Build.pattern(
                    id = "p",
                    tile =
                        persistentListOf(
                            Build.rect(
                                x = -10f,
                                y = 0f,
                                width = 10f,
                                height = 10f,
                                style = Style(fill = Paint.Solid(TestColors.RED)),
                            ),
                        ),
                    width = Length(40f, LengthUnit.USER),
                    height = Length(40f, LengthUnit.USER),
                    patternUnits = PatternUnits.USER_SPACE_ON_USE,
                    viewBox = Rect(0f, 0f, -10f, 10f),
                )
            val rect = Build.rect(x = 0f, y = 0f, width = 80f, height = 40f, style = Style(fill = Paint.Ref("p")))
            val document =
                Build.document(
                    Build.svg(
                        viewBox = Rect(0f, 0f, 80f, 40f),
                        children = persistentListOf(Build.defs(children = persistentListOf(pattern)), rect),
                    ),
                )
            val pixels = VektorRasterizer.rasterize(document, PixelSize(80, 40), onIssue = issues::add).bitmap.toRasterPixelMap()
            assertEquals(Color.Transparent, pixels[10, 10])
            assertTrue(
                issues.any {
                    it.severity == Severity.Warning &&
                        it.message == "pattern has zero or negative viewBox size; painting nothing"
                },
                "$issues",
            )
        }

    @Test
    fun aNegativeViewBoxSizeIsUnsetSoContentUnitsApply() =
        runTest {
            val pixels =
                drawPattern(
                    """width=".5" height="1" patternContentUnits="objectBoundingBox" viewBox="0 0 -10 10"""",
                    """<rect width=".25" height="1" fill="red"/>""",
                )
            assertEquals(Color.Red, pixels[10, 20])
            assertEquals(Color.Transparent, pixels[30, 20])
        }

    @Test
    fun aNegativeViewBoxSizeIsUnsetSoTheInheritedViewBoxApplies() =
        runTest {
            awaitSkiaRuntime()
            val base =
                """<pattern id="base" patternUnits="userSpaceOnUse" width="40" height="20" """ +
                    """viewBox="0 0 10 10" preserveAspectRatio="none"><rect width="5" height="10" fill="red"/></pattern>"""
            val pixels = drawBorrowed(base, """viewBox="0 0 -10 10"""")
            assertEquals(Color.Red, pixels[15, 10])
            assertEquals(Color.Transparent, pixels[25, 10])
        }

    @Test
    fun patternTransformScalesOutsideTheViewBoxFit() =
        runTest {
            val pixels =
                drawPattern(
                    """patternUnits="userSpaceOnUse" width="40" height="20" viewBox="0 0 10 10" patternTransform="scale(2)"""",
                    """<rect width="10" height="10" fill="red"/>""",
                )
            assertEquals(Color.Transparent, pixels[15, 20])
            assertEquals(Color.Red, pixels[55, 20])
        }

    @Test
    fun rotatedAndUnevenlyScaledPatternWithViewBoxMatchesItsContentTransform() =
        runTest {
            val content = """<rect x="5" y="5" width="5" height="10" fill="red"/>"""
            val fitted =
                drawPattern(
                    """patternUnits="userSpaceOnUse" width="20" height="20" viewBox="5 5 10 10" """ +
                        """patternTransform="rotate(30) scale(2,1)"""",
                    content,
                )
            val direct =
                drawPattern(
                    """patternUnits="userSpaceOnUse" width="20" height="20" patternTransform="rotate(30) scale(2,1)"""",
                    """<g transform="translate(-10 -10) scale(2)">$content</g>""",
                )
            assertClose(fitted, direct)
        }

    @Test
    fun boundingBoxTileWithViewBoxAndPatternTransformMatchesItsUserSpaceEquivalent() =
        runTest {
            val content = """<rect width="5" height="10" fill="red"/>"""
            val boundingBox =
                drawPattern(
                    """width=".5" height=".5" viewBox="0 0 10 10" patternTransform="scale(2)"""",
                    content,
                )
            val userSpace =
                drawPattern(
                    """patternUnits="userSpaceOnUse" width="40" height="20" viewBox="0 0 10 10" patternTransform="scale(2)"""",
                    content,
                )
            assertClose(userSpace, boundingBox)
        }

    @Test
    fun viewBoxOverridesContentUnitsForBoundingBoxTiles() =
        runTest {
            val pixels =
                drawPattern(
                    """width=".5" height="1" patternContentUnits="objectBoundingBox" viewBox="0 0 10 10" preserveAspectRatio="none"""",
                    """<rect width="5" height="10" fill="red"/>""",
                )
            assertEquals(Color.Red, pixels[10, 20])
            assertEquals(Color.Transparent, pixels[30, 20])
            assertEquals(Color.Red, pixels[50, 20])
        }

    /** @covers SVG11.13.3.10 */
    @Test
    fun hrefInheritsAndOverridesViewportAttributesSeparately() =
        runTest {
            awaitSkiaRuntime()
            val base =
                """<pattern id="base" patternUnits="userSpaceOnUse" width="40" height="20" """ +
                    """viewBox="0 0 10 10" preserveAspectRatio="none"><rect width="5" height="10" fill="red"/></pattern>"""
            val inherited = drawBorrowed(base, "")
            assertEquals(Color.Red, inherited[15, 10])
            assertEquals(Color.Transparent, inherited[25, 10])
            val overrideBox = drawBorrowed(base, """viewBox="0 0 20 10"""")
            assertEquals(Color.Red, overrideBox[5, 10])
            assertEquals(Color.Transparent, overrideBox[15, 10])
            val overrideRatio = drawBorrowed(base, """preserveAspectRatio="xMidYMid meet"""")
            assertEquals(Color.Transparent, overrideRatio[5, 10])
            assertEquals(Color.Red, overrideRatio[15, 10])
        }
}

private fun expectedColor(isRed: Boolean): Color =
    if (isRed) {
        Color.Red
    } else {
        Color.Transparent
    }

private fun assertClose(
    expected: PixelMap,
    actual: PixelMap,
) {
    assertEquals(expected.width, actual.width)
    assertEquals(expected.height, actual.height)
    val tolerance = 2f / 255f
    for (y in 0 until expected.height) {
        for (x in 0 until expected.width) {
            val expectedColor = expected[x, y]
            val actualColor = actual[x, y]
            assertEquals(expectedColor.red, actualColor.red, tolerance, "red at ($x, $y)")
            assertEquals(expectedColor.green, actualColor.green, tolerance, "green at ($x, $y)")
            assertEquals(expectedColor.blue, actualColor.blue, tolerance, "blue at ($x, $y)")
            assertEquals(expectedColor.alpha, actualColor.alpha, tolerance, "alpha at ($x, $y)")
        }
    }
}

private suspend fun drawBorrowed(
    base: String,
    attributes: String,
): PixelMap {
    val svg =
        """<svg viewBox="0 0 80 40">$base<pattern id="p" href="#base" $attributes/>""" +
            """<rect width="80" height="40" fill="url(#p)"/></svg>"""
    return VektorRasterizer.rasterize(VektorParser.parse(svg).doc, PixelSize(80, 40)).bitmap.toRasterPixelMap()
}

private suspend fun drawPattern(
    attributes: String,
    tile: String,
): PixelMap {
    awaitSkiaRuntime()
    val svg = """<svg viewBox="0 0 80 40"><pattern id="p" $attributes>$tile</pattern><rect width="80" height="40" fill="url(#p)"/></svg>"""
    return VektorRasterizer.rasterize(VektorParser.parse(svg).doc, PixelSize(80, 40)).bitmap.toRasterPixelMap()
}
