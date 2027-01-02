package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.PatternUnits
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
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
                val pixels =
                    drawPattern(
                        attributes = """patternUnits="userSpaceOnUse" width="40" height="40" viewBox="$box" """,
                        tile = rect,
                    )
                assertEquals(expected = Color.Red, actual = pixels[10, 20], message = box)
                assertEquals(expected = Color.Transparent, actual = pixels[30, 20], message = box)
                assertEquals(expected = Color.Red, actual = pixels[50, 20], message = box)
            }
        }

    /** @covers SVG11.13.3.12 */
    @Test
    fun meetSliceAndNoneUseTileViewport() =
        runTest {
            val rect = """<rect width="10" height="10" fill="red"/>"""
            val common = """patternUnits="userSpaceOnUse" width="40" height="20" viewBox="0 0 10 10""""
            val meet = drawPattern(attributes = common, tile = rect)
            assertEquals(expected = Color.Transparent, actual = meet[5, 10])
            assertEquals(expected = Color.Red, actual = meet[20, 10])
            val slice = drawPattern(attributes = """$common preserveAspectRatio="xMidYMid slice"""", tile = rect)
            assertEquals(expected = Color.Red, actual = slice[5, 10])
            assertEquals(expected = Color.Red, actual = slice[35, 10])
            val none = drawPattern(attributes = """$common preserveAspectRatio="none"""", tile = rect)
            assertEquals(expected = Color.Red, actual = none[5, 10])
            assertEquals(expected = Color.Red, actual = none[35, 10])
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
                            attributes = """patternUnits="userSpaceOnUse" width="40" height="20" viewBox="0 0 10 10" preserveAspectRatio="$par"""",
                            tile = rect,
                        )
                    val x =
                        when (horizontal) {
                            "Min" -> 5
                            "Mid" -> 15
                            else -> 25
                        }
                    assertEquals(expected = Color.Red, actual = wide[x, 10], message = par)
                    assertEquals(
                        expected = expectedColor(isRed = horizontal == "Min"),
                        actual = wide[5, 10],
                        message = par,
                    )
                    assertEquals(
                        expected = expectedColor(isRed = horizontal == "Max"),
                        actual = wide[35, 10],
                        message = par,
                    )
                    val tall =
                        drawPattern(
                            attributes = """patternUnits="userSpaceOnUse" width="20" height="40" viewBox="0 0 10 10" preserveAspectRatio="$par"""",
                            tile = rect,
                        )
                    val y =
                        when (vertical) {
                            "Min" -> 5
                            "Mid" -> 15
                            else -> 25
                        }
                    assertEquals(expected = Color.Red, actual = tall[10, y], message = par)
                    assertEquals(
                        expected = expectedColor(isRed = vertical == "Min"),
                        actual = tall[10, 5],
                        message = par,
                    )
                    assertEquals(
                        expected = expectedColor(isRed = vertical == "Max"),
                        actual = tall[10, 35],
                        message = par,
                    )
                }
            }
        }

    @Test
    fun sliceClipsAndPatternTransformActsOutsideTheFit() =
        runTest {
            val rect = """<rect width="2" height="10" fill="red"/>"""
            val slice =
                drawPattern(
                    attributes = """patternUnits="userSpaceOnUse" width="20" height="40" viewBox="0 0 10 10" preserveAspectRatio="xMidYMid slice"""",
                    tile = rect,
                )
            assertEquals(expected = Color.Transparent, actual = slice[1, 20])
            val transformed =
                drawPattern(
                    attributes = """patternUnits="userSpaceOnUse" width="20" height="20" viewBox="0 0 10 10" patternTransform="scale(2)"""",
                    tile = """<rect width="5" height="10" fill="red"/>""",
                )
            assertEquals(expected = Color.Red, actual = transformed[10, 20])
            assertEquals(expected = Color.Transparent, actual = transformed[30, 20])
            assertEquals(expected = Color.Red, actual = transformed[50, 20])
        }

    @Test
    fun percentagesUseTheViewportAroundThePattern() =
        runTest {
            val pixels =
                drawPattern(
                    attributes = """patternUnits="userSpaceOnUse" width="40" height="40" viewBox="0 0 10 10"""",
                    tile = """<rect width="50%" height="100%" fill="red"/>""",
                )
            assertEquals(expected = Color.Red, actual = pixels[30, 20])
        }

    @Test
    fun transformOriginInATileMeasuresTheViewportAroundThePattern() =
        runTest {
            val pixels =
                drawPattern(
                    attributes = """patternUnits="userSpaceOnUse" width="40" height="20" viewBox="0 0 40 20"""",
                    tile = """<rect x="5" y="5" width="10" height="10" fill="red" transform="rotate(90)" transform-origin="25% 50%"/>""",
                )
            assertEquals(expected = Color.Red, actual = pixels[30, 10])
            assertEquals(expected = Color.Transparent, actual = pixels[10, 10])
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
                        .rasterize(
                            document = VektorParser.parse(xml = svg).doc,
                            size = PixelSize(width = 80, height = 40),
                            onIssue = issues::add,
                        ).bitmap
                        .toRasterPixelMap()
                assertEquals(expected = Color.Transparent, actual = pixels[30, 30], message = box)
                assertTrue(
                    actual =
                        issues.any {
                            it.severity == Severity.Warning && "viewBox" in it.message
                        },
                    message = "$box: $issues",
                )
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
                                style = Style(fill = Paint.Solid(color = TestColors.RED)),
                            ),
                        ),
                    width = Length(value = 40f, unit = LengthUnit.USER),
                    height = Length(value = 40f, unit = LengthUnit.USER),
                    patternUnits = PatternUnits.USER_SPACE_ON_USE,
                    viewBox = Rect(x = 0f, y = 0f, width = -10f, height = 10f),
                )
            val rect = Build.rect(x = 0f, y = 0f, width = 80f, height = 40f, style = Style(fill = Paint.Ref(id = "p")))
            val document =
                Build.document(
                    root =
                        Build.svg(
                            viewBox = Rect(x = 0f, y = 0f, width = 80f, height = 40f),
                            children = persistentListOf(Build.defs(children = persistentListOf(pattern)), rect),
                        ),
                )
            val pixels =
                VektorRasterizer
                    .rasterize(
                        document = document,
                        size = PixelSize(width = 80, height = 40),
                        onIssue = issues::add,
                    ).bitmap
                    .toRasterPixelMap()
            assertEquals(expected = Color.Transparent, actual = pixels[10, 10])
            assertTrue(
                actual =
                    issues.any {
                        it.severity == Severity.Warning &&
                            it.message == "pattern has zero or negative viewBox size; painting nothing"
                    },
                message = "$issues",
            )
        }

    @Test
    fun aNegativeViewBoxSizeIsUnsetSoContentUnitsApply() =
        runTest {
            val pixels =
                drawPattern(
                    attributes = """width=".5" height="1" patternContentUnits="objectBoundingBox" viewBox="0 0 -10 10"""",
                    tile = """<rect width=".25" height="1" fill="red"/>""",
                )
            assertEquals(expected = Color.Red, actual = pixels[10, 20])
            assertEquals(expected = Color.Transparent, actual = pixels[30, 20])
        }

    @Test
    fun aNegativeViewBoxSizeIsUnsetSoTheInheritedViewBoxApplies() =
        runTest {
            awaitSkiaRuntime()
            val base =
                """<pattern id="base" patternUnits="userSpaceOnUse" width="40" height="20" """ +
                    """viewBox="0 0 10 10" preserveAspectRatio="none"><rect width="5" height="10" fill="red"/></pattern>"""
            val pixels = drawBorrowed(base = base, attributes = """viewBox="0 0 -10 10"""")
            assertEquals(expected = Color.Red, actual = pixels[15, 10])
            assertEquals(expected = Color.Transparent, actual = pixels[25, 10])
        }

    @Test
    fun patternTransformScalesOutsideTheViewBoxFit() =
        runTest {
            val pixels =
                drawPattern(
                    attributes = """patternUnits="userSpaceOnUse" width="40" height="20" viewBox="0 0 10 10" patternTransform="scale(2)"""",
                    tile = """<rect width="10" height="10" fill="red"/>""",
                )
            assertEquals(expected = Color.Transparent, actual = pixels[15, 20])
            assertEquals(expected = Color.Red, actual = pixels[55, 20])
        }

    @Test
    fun rotatedAndUnevenlyScaledPatternWithViewBoxMatchesItsContentTransform() =
        runTest {
            val content = """<rect x="5" y="5" width="5" height="10" fill="red"/>"""
            val fitted =
                drawPattern(
                    attributes =
                        """patternUnits="userSpaceOnUse" width="20" height="20" viewBox="5 5 10 10" """ +
                            """patternTransform="rotate(30) scale(2,1)"""",
                    tile = content,
                )
            val direct =
                drawPattern(
                    attributes = """patternUnits="userSpaceOnUse" width="20" height="20" patternTransform="rotate(30) scale(2,1)"""",
                    tile = """<g transform="translate(-10 -10) scale(2)">$content</g>""",
                )
            assertClose(expected = fitted, actual = direct)
        }

    @Test
    fun boundingBoxTileWithViewBoxAndPatternTransformMatchesItsUserSpaceEquivalent() =
        runTest {
            val content = """<rect width="5" height="10" fill="red"/>"""
            val boundingBox =
                drawPattern(
                    attributes = """width=".5" height=".5" viewBox="0 0 10 10" patternTransform="scale(2)"""",
                    tile = content,
                )
            val userSpace =
                drawPattern(
                    attributes = """patternUnits="userSpaceOnUse" width="40" height="20" viewBox="0 0 10 10" patternTransform="scale(2)"""",
                    tile = content,
                )
            assertClose(expected = userSpace, actual = boundingBox)
        }

    @Test
    fun viewBoxOverridesContentUnitsForBoundingBoxTiles() =
        runTest {
            val pixels =
                drawPattern(
                    attributes = """width=".5" height="1" patternContentUnits="objectBoundingBox" viewBox="0 0 10 10" preserveAspectRatio="none"""",
                    tile = """<rect width="5" height="10" fill="red"/>""",
                )
            assertEquals(expected = Color.Red, actual = pixels[10, 20])
            assertEquals(expected = Color.Transparent, actual = pixels[30, 20])
            assertEquals(expected = Color.Red, actual = pixels[50, 20])
        }

    /** @covers SVG11.13.3.10 */
    @Test
    fun hrefInheritsAndOverridesViewportAttributesSeparately() =
        runTest {
            awaitSkiaRuntime()
            val base =
                """<pattern id="base" patternUnits="userSpaceOnUse" width="40" height="20" """ +
                    """viewBox="0 0 10 10" preserveAspectRatio="none"><rect width="5" height="10" fill="red"/></pattern>"""
            val inherited = drawBorrowed(base = base, attributes = "")
            assertEquals(expected = Color.Red, actual = inherited[15, 10])
            assertEquals(expected = Color.Transparent, actual = inherited[25, 10])
            val overrideBox = drawBorrowed(base = base, attributes = """viewBox="0 0 20 10"""")
            assertEquals(expected = Color.Red, actual = overrideBox[5, 10])
            assertEquals(expected = Color.Transparent, actual = overrideBox[15, 10])
            val overrideRatio = drawBorrowed(base = base, attributes = """preserveAspectRatio="xMidYMid meet"""")
            assertEquals(expected = Color.Transparent, actual = overrideRatio[5, 10])
            assertEquals(expected = Color.Red, actual = overrideRatio[15, 10])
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
    assertEquals(expected = expected.width, actual = actual.width)
    assertEquals(expected = expected.height, actual = actual.height)
    val tolerance = 2f / 255f
    for (y in 0 until expected.height) {
        for (x in 0 until expected.width) {
            val expectedColor = expected[x, y]
            val actualColor = actual[x, y]
            assertEquals(
                expected = expectedColor.red,
                actual = actualColor.red,
                absoluteTolerance = tolerance,
                message = "red at ($x, $y)",
            )
            assertEquals(
                expected = expectedColor.green,
                actual = actualColor.green,
                absoluteTolerance = tolerance,
                message = "green at ($x, $y)",
            )
            assertEquals(
                expected = expectedColor.blue,
                actual = actualColor.blue,
                absoluteTolerance = tolerance,
                message = "blue at ($x, $y)",
            )
            assertEquals(
                expected = expectedColor.alpha,
                actual = actualColor.alpha,
                absoluteTolerance = tolerance,
                message = "alpha at ($x, $y)",
            )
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
    return VektorRasterizer
        .rasterize(
            document = VektorParser.parse(xml = svg).doc,
            size = PixelSize(width = 80, height = 40),
        ).bitmap
        .toRasterPixelMap()
}

private suspend fun drawPattern(
    attributes: String,
    tile: String,
): PixelMap {
    awaitSkiaRuntime()
    val svg = """<svg viewBox="0 0 80 40"><pattern id="p" $attributes>$tile</pattern><rect width="80" height="40" fill="url(#p)"/></svg>"""
    return VektorRasterizer
        .rasterize(
            document = VektorParser.parse(xml = svg).doc,
            size = PixelSize(width = 80, height = 40),
        ).bitmap
        .toRasterPixelMap()
}
