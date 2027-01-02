package com.parsleyj.vektor.raster

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import kotlinx.coroutines.test.runTest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.round
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PatternTransformTest {
    @Test
    fun cancellingRotationsPreserveFractionalPatternPlacement() =
        runTest {
            awaitSkiaRuntime()
            val content = """<rect width="20" height="20" fill="red"/><rect width="10" height="20" fill="blue"/>"""
            val turned =
                """
                <pattern id="p" width="20" height="20" patternUnits="userSpaceOnUse" patternTransform="rotate(30)">$content</pattern>
                """
            val translated =
                """
                <pattern id="p" width="20" height="20" patternUnits="userSpaceOnUse" patternTransform="translate(.1,.1)">$content</pattern>
                """
            val host = """<rect x="-500" y="-500" width="1000" height="1000" fill="url(#p)"/>"""
            val expected = render(definitions = translated, host = host, size = 500, viewBox = 200)
            val actual =
                render(
                    definitions = turned,
                    host = """<g transform="translate(.1,.1) rotate(-30)">$host</g>""",
                    size = 500,
                    viewBox = 200,
                )
            val different = expected.indices.count { expected[it] != actual[it] }
            assertTrue(actual = different < 1000, message = "$different pixels differ")
        }

    @Test
    fun longThinRepeatingTileKeepsItsStripeOnWholePixels() =
        runTest {
            awaitSkiaRuntime()
            val tile =
                """
                <pattern id="p" width="10000" height="4" patternUnits="userSpaceOnUse">
                  <rect width="10000" height="4" fill="red"/>
                  <rect y="1" width="10000" height="1" fill="blue"/>
                </pattern>
                """
            val pixels = render(definitions = tile, host = """<rect width="96" height="16" fill="url(#p)"/>""")
            for (row in 0 until 16) {
                assertEquals(
                    expected = listOf(RED, BLUE, RED, RED)[row % 4],
                    actual = pixels[row * 96 + 48],
                    message = "row $row",
                )
            }
        }

    @Test
    fun rotatedOuterTilePreservesNestedStripesUnderUnevenScale() =
        runTest {
            awaitSkiaRuntime()
            val patterns =
                """
                <pattern id="inner" width=".05" height=".05" patternUnits="userSpaceOnUse">
                  <rect width=".05" height=".05" fill="red"/>
                  <rect x=".025" width=".025" height=".05" fill="blue"/>
                </pattern>
                <pattern id="p" width="2" height="2" patternUnits="userSpaceOnUse" patternTransform="rotate(45)">
                  <rect width="2" height="2" fill="url(#inner)"/>
                </pattern>
                """
            val pixels =
                render(
                    definitions = patterns,
                    host = """<g transform="scale(1,100)"><rect x="-100" width="200" height="1" fill="url(#p)"/></g>""",
                )
            val vivid =
                (0 until 96).count { row ->
                    val pixel = pixels[row * 96 + 48]
                    val red = pixel shr 16 and 255
                    val blue = pixel and 255
                    kotlin.math.abs(n = red - blue) > 160
                }
            assertTrue(actual = vivid >= 20, message = "only $vivid high-contrast pixels")
        }

    @Test
    fun rotatingCanvasSmoothsPatternStripeEdges() =
        runTest {
            awaitSkiaRuntime()
            val tile =
                """
                <pattern id="p" width="4" height="4" patternUnits="userSpaceOnUse">
                  <rect width="4" height="4" fill="red"/>
                  <rect y="2" width="4" height="2" fill="blue"/>
                </pattern>
                """
            val pixels =
                render(
                    definitions = tile,
                    host = """<g transform="rotate(30)"><rect x="-100" y="-100" width="300" height="300" fill="url(#p)"/></g>""",
                )
            assertTrue(actual = pixels.count { it != RED && it != BLUE && it ushr 24 == 255 } > 100)
        }

    @Test
    fun cappedStretchedTileDrawsStripesAtDeviceResolution() =
        runTest {
            awaitSkiaRuntime()
            val tile =
                """
                <pattern id="p" width="500" height="100" patternUnits="userSpaceOnUse">
                  <rect width="500" height="100" fill="red"/>
                  <rect x=".025" width=".025" height="100" fill="blue"/>
                </pattern>
                """
            val pixels =
                render(
                    definitions = tile,
                    host = """<g transform="scale(40,8)"><rect width="2.4" height="12" fill="url(#p)"/></g>""",
                )
            assertEquals(expected = RED, actual = pixels[48 * 96], message = "first column")
            assertEquals(expected = BLUE, actual = pixels[48 * 96 + 1], message = "second column")
        }

    @Test
    fun nestedPatternInSubpixelTileKeepsStripeDetail() =
        runTest {
            awaitSkiaRuntime()
            val patterns =
                """
                <pattern id="inner" width="4" height="2" patternUnits="userSpaceOnUse">
                  <rect width="4" height="2" fill="red"/>
                  <rect y="1" width="4" height="1" fill="blue"/>
                </pattern>
                <pattern id="p" width=".05" height="40" patternUnits="userSpaceOnUse">
                  <rect width=".05" height="40" fill="url(#inner)"/>
                </pattern>
                """
            val pixels = render(definitions = patterns)
            for (row in 0 until 96) {
                assertEquals(
                    expected = listOf(RED, BLUE)[row % 2],
                    actual = pixels[row * 96 + 48],
                    message = "row $row",
                )
            }
        }

    @Test
    fun stretchedThreeQuarterUnitStripesKeepDevicePixelEdges() =
        runTest {
            awaitSkiaRuntime()
            val tile =
                """
                <pattern id="p" width="2" height="1.5" patternUnits="userSpaceOnUse">
                  <rect width="2" height="1.5" fill="red"/>
                  <rect y=".75" width="2" height=".75" fill="blue"/>
                </pattern>
                """
            val pixels =
                render(
                    definitions = tile,
                    host = """<g transform="scale(1,4)"><rect width="96" height="24" fill="url(#p)"/></g>""",
                )
            for (row in 0 until 96) {
                assertEquals(
                    expected = listOf(RED, BLUE)[row % 6 / 3],
                    actual = pixels[row * 96 + 48],
                    message = "row $row",
                )
            }
        }

    @Test
    fun unevenScalesAndQuarterTurnKeepStripesSharp() =
        runTest {
            awaitSkiaRuntime()
            val vertical =
                """
                <pattern id="p" width=".5" height="2" patternUnits="userSpaceOnUse">
                  <rect width=".5" height="2" fill="red"/>
                  <rect x=".25" width=".25" height="2" fill="blue"/>
                </pattern>
                """
            val stretchedX =
                render(
                    definitions = vertical,
                    host = """<g transform="scale(4,1)"><rect width="24" height="96" fill="url(#p)"/></g>""",
                )
            for (column in 0 until 96) {
                assertEquals(
                    expected = listOf(RED, BLUE)[column % 2],
                    actual = stretchedX[48 * 96 + column],
                    message = "column $column",
                )
            }
            val rotated =
                """
                <pattern id="p" width="2" height=".5" patternUnits="userSpaceOnUse">
                  <rect width="2" height=".5" fill="red"/>
                  <rect y=".25" width="2" height=".25" fill="blue"/>
                </pattern>
                """
            val turned =
                render(
                    definitions = rotated,
                    host = """<g transform="matrix(0 1 -1 0 96 0) scale(1,4)"><rect width="96" height="24" fill="url(#p)"/></g>""",
                )
            for (column in 0 until 96) {
                assertEquals(
                    expected = listOf(BLUE, RED)[column % 2],
                    actual = turned[48 * 96 + column],
                    message = "turned column $column",
                )
            }
            val thirds =
                """
                <pattern id="p" width="2" height="4" patternUnits="userSpaceOnUse">
                  <rect width="2" height="4" fill="red"/>
                  <rect x="1" width="1" height="4" fill="blue"/>
                </pattern>
                """
            val mixed =
                render(
                    definitions = thirds,
                    host = """<g transform="scale(3,.5)"><rect width="32" height="192" fill="url(#p)"/></g>""",
                )
            for (column in 0 until 96) {
                assertEquals(
                    expected = listOf(RED, BLUE)[column % 6 / 3],
                    actual = mixed[48 * 96 + column],
                    message = "mixed column $column",
                )
            }
        }

    @Test
    fun unevenAncestorScaleKeepsStripeEdgesSharp() =
        runTest {
            awaitSkiaRuntime()
            val tile =
                """
                <pattern id="p" width="2" height=".5" patternUnits="userSpaceOnUse">
                  <rect width="2" height=".5" fill="red"/>
                  <rect y=".25" width="2" height=".25" fill="blue"/>
                </pattern>
                """
            val pixels =
                render(
                    definitions = tile,
                    host = """<g transform="scale(1,4)"><rect width="96" height="24" fill="url(#p)"/></g>""",
                )
            for (row in 0 until 96) {
                assertEquals(
                    expected = listOf(RED, BLUE)[row % 2],
                    actual = pixels[row * 96 + 48],
                    message = "row $row",
                )
            }
        }

    @Test
    fun callerUnevenScaleDoesNotBlurTheShortAxis() =
        runTest {
            awaitSkiaRuntime()
            val svg =
                """
                <svg viewBox="0 0 96 24">
                  <pattern id="p" width="2" height="2" patternUnits="userSpaceOnUse">
                    <rect width="2" height="2" fill="red"/>
                    <rect x="1" width="1" height="2" fill="blue"/>
                  </pattern>
                  <rect width="96" height="24" fill="url(#p)"/>
                </svg>
                """
            val tree =
                VektorRasterizer
                    .prepareSvgUnloaded(
                        document = VektorParser.parse(xml = svg).doc,
                    ).canvasTree(fit = Affine.identity())
            val bitmap = ImageBitmap(width = 96, height = 96)
            CanvasDrawScope().draw(
                density = Density(density = 1f),
                layoutDirection = LayoutDirection.Ltr,
                canvas = Canvas(image = bitmap),
                size = Size(width = 96f, height = 96f),
            ) {
                scale(scaleX = 1f, scaleY = 4f, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                    drawTree(scope = this, tree = tree, textMeasurer = null)
                }
            }
            val pixels = IntArray(size = 96 * 96)
            bitmap.readPixels(buffer = pixels)
            for (column in 0 until 96) {
                assertEquals(
                    expected = listOf(RED, BLUE)[column % 2],
                    actual = pixels[48 * 96 + column],
                    message = "column $column",
                )
            }
        }

    @Test
    fun stretchedArbitraryRotationKeepsSubpixelStripesVisible() =
        runTest {
            awaitSkiaRuntime()
            val host = """<g transform="rotate(30) scale(1,4)"><rect x="-200" y="-200" width="400" height="400" fill="url(#p)"/></g>"""
            val tile =
                """
                <pattern id="p" width="2" height=".5" patternUnits="userSpaceOnUse">
                  <rect width="2" height=".5" fill="red"/>
                  <rect y=".25" width="2" height=".25" fill="blue"/>
                </pattern>
                """
            val pixels = render(definitions = tile, host = host)
            val vivid = pixels.count { pixel -> abs(n = (pixel shr 16 and 255) - (pixel and 255)) > 128 }
            assertTrue(actual = vivid > 2000, message = "only $vivid high-contrast pixels")
        }

    /** @covers SVG11.13.3.02, SVG11.13.3.03 */
    @Test
    fun transformsMoveTheWholeTileInBothUnitSystems() =
        runTest {
            awaitSkiaRuntime()
            checkTransform(transform = "scale(2)", width = 48, height = 48)
            checkTransform(transform = "scale(.5)", width = 12, height = 12)
            checkTransform(transform = "scale(2,.5)", width = 48, height = 12)
            checkTransform(transform = "scale(-1,1)", width = 24, height = 24, placement = "scale(-1,1)")
            val rotation = Affine.rotate(radians = radians(degrees = 30f))
            checkColours(transform = "rotate(30)", matrix = rotation)
            checkColours(transform = "rotate(30) scale(2)", matrix = rotation * Affine.scale(sx = 2f, sy = 2f))
            checkColours(transform = "skewX(20)", matrix = Affine.skewX(radians = radians(degrees = 20f)))
        }

    @Test
    fun fractionalContentUsesTheNonSquareHostOnce() =
        runTest {
            awaitSkiaRuntime()
            val host = """<rect width="64" height="48" fill="url(#p)"/>"""
            val expected = render(definitions = pattern(width = 32, height = 6), host = host)
            val actual =
                """
                <pattern id="p" patternUnits="objectBoundingBox" width=".25" height=".25"
                         patternContentUnits="objectBoundingBox" patternTransform="scale(2,.5)">
                  ${quadrants(width = .25f, height = .25f)}
                </pattern>
                """
            assertPixels(
                expected = expected,
                actual = render(definitions = actual, host = host),
                label = "fractional content",
            )
        }

    @Test
    fun patternTransformMovesABoundingBoxTileInUserSpace() =
        runTest {
            awaitSkiaRuntime()
            for (transform in USER_SPACE_TRANSFORMS) {
                checkTiles(transform = transform, tileAttributes = BOX_TILE)
            }
        }

    /** The same tile, given in user space units. */
    @Test
    fun patternTransformMovesAUserSpaceTile() =
        runTest {
            awaitSkiaRuntime()
            for (transform in USER_SPACE_TRANSFORMS) {
                checkTiles(
                    transform = transform,
                    tileAttributes = """patternUnits="userSpaceOnUse" x="24" y="42" width="12" height="18"""",
                )
            }
        }

    @Test
    fun patternTransformMovesNestedBoundingBoxTilesInUserSpace() =
        runTest {
            awaitSkiaRuntime()
            // The inner box is the 8x12 rectangle at 2,4, so its tile is 2x6 at 4,10.
            val inner = """<pattern id="inner" $BOX_TILE patternTransform="rotate(90)">${quadrants(
                width = 2f,
                height = 6f,
            )}</pattern>"""
            val outer =
                """
                <pattern id="p" $BOX_TILE patternTransform="translate(6,3) scale(2)">
                  <rect x="2" y="4" width="8" height="12" fill="url(#inner)"/>
                </pattern>
                """
            val innerTiles =
                tiles(
                    tile = Rect(x = 4f, y = 10f, width = 2f, height = 6f),
                    content = quadrants(width = 2f, height = 6f),
                    repeats =
                        -4..6,
                )
            val content = """<g clip-path="url(#innerBox)"><g transform="$EXACT_QUARTER_TURN">$innerTiles</g></g>"""
            val innerBox = """<clipPath id="innerBox"><rect x="2" y="4" width="8" height="12"/></clipPath>"""
            assertPixels(
                expected =
                    render(
                        definitions = BOX_CLIP + innerBox,
                        host =
                            tilesInBox(
                                transform = "translate(6,3) scale(2)",
                                content = content,
                                repeats =
                                    -2..0,
                            ),
                        size = 192,
                    ),
                actual = render(definitions = inner + outer, host = BOX, size = 192),
                label = "nested",
            )
        }

    /** The box of a stroke's pattern is the shape's own, without the stroke. */
    @Test
    fun patternTransformMovesABoundingBoxTileOnAStroke() =
        runTest {
            awaitSkiaRuntime()
            val strokeArea = """<clipPath id="box"><path d="M6 18h60v48h-60zM18 30v24h36v-24z"/></clipPath>"""
            val tile =
                """<pattern id="p" $BOX_TILE patternTransform="translate(6,3) scale(2)">${quadrants(
                    width = 12f,
                    height = 18f,
                )}</pattern>"""
            val stroked = """<rect x="12" y="24" width="48" height="36" fill="none" stroke="url(#p)" stroke-width="12"/>"""
            assertPixels(
                expected =
                    render(
                        definitions = strokeArea,
                        host =
                            tilesInBox(
                                transform = "translate(6,3) scale(2)",
                                content = quadrants(width = 12f, height = 18f),
                            ),
                        size = 192,
                    ),
                actual = render(definitions = tile, host = stroked, size = 192),
                label = "stroke",
            )
        }

    @Test
    fun unitsAndPatternTransformComeFromDifferentReferencedPatterns() =
        runTest {
            awaitSkiaRuntime()
            val patterns =
                """
                <pattern id="p" $BOX_TILE href="#units">${quadrants(width = .25f, height = .5f)}</pattern>
                <pattern id="units" patternUnits="objectBoundingBox" patternContentUnits="objectBoundingBox" href="#transform"/>
                <pattern id="transform" patternUnits="userSpaceOnUse" patternContentUnits="userSpaceOnUse"
                  patternTransform="translate(6,3) scale(2)"/>
                """
            assertPixels(
                expected =
                    render(
                        definitions = BOX_CLIP,
                        host =
                            tilesInBox(
                                transform = "translate(6,3) scale(2)",
                                content = quadrants(width = 12f, height = 18f),
                            ),
                        size = 192,
                    ),
                actual = render(definitions = patterns, host = BOX, size = 192),
                label = "inherited",
            )
        }

    @Test
    fun scalingAPatternWithViewBoxMatchesScalingItsGeometry() =
        runTest {
            awaitSkiaRuntime()
            val content = quadrants(width = 20f, height = 20f)
            val expected =
                """<pattern id="p" width="48" height="48" patternUnits="userSpaceOnUse" """ +
                    """viewBox="0 0 20 20">$content</pattern>"""
            val actual =
                """<pattern id="p" width="24" height="24" patternUnits="userSpaceOnUse" """ +
                    """viewBox="0 0 20 20" patternTransform="scale(2)">$content</pattern>"""
            assertPixels(
                expected = render(definitions = expected),
                actual = render(definitions = actual),
                label = "viewBox",
            )
        }

    /** @covers SVG11.13.3.11 */
    @Test
    fun childlessPatternInheritsTransformDimensionsAndChildren() =
        runTest {
            awaitSkiaRuntime()
            val base = pattern(width = 24, height = 24, attributes = """patternTransform="scale(2,.5)"""", id = "base")
            val expected = render(definitions = pattern(width = 48, height = 12))
            assertPixels(
                expected = expected,
                actual = render(definitions = """$base<pattern id="p" href="#base"/>"""),
                label = "one reference",
            )
            val chain = """<pattern id="p" xlink:href="#middle"/><pattern id="middle" xlink:href="#base"/>"""
            assertPixels(expected = expected, actual = render(definitions = base + chain), label = "two references")
        }

    @Test
    fun nestedPatternScalesInsideTheOuterTile() =
        runTest {
            awaitSkiaRuntime()
            // The slanted edges show the resolution of the inner tile.
            val inner =
                """
                <pattern id="inner" width="8" height="8" patternUnits="userSpaceOnUse" patternTransform="scale(2)">
                  ${quadrants(width = 8f, height = 8f)}<path d="M1 1L7 3L4 7z"/>
                </pattern>
                """
            val outer =
                """
                <pattern id="p" patternUnits="userSpaceOnUse" width="32" height="32" patternTransform="scale(2)">
                  <rect width="32" height="32" fill="url(#inner)"/>
                </pattern>
                """
            val expected =
                """
                <pattern id="p" width="32" height="32" patternUnits="userSpaceOnUse">
                  ${quadrants(width = 32f, height = 32f)}<path d="M4 4L28 12L16 28z"/>
                </pattern>
                """
            assertPixels(
                expected = render(definitions = expected, size = 288),
                actual =
                    render(
                        definitions =
                            inner + outer,
                        size = 288,
                    ),
                label = "nested",
            )
        }

    @Test
    fun groupZoomAndRasterSizeScaleTheContentsWithTheTile() =
        runTest {
            awaitSkiaRuntime()
            val actual = pattern(width = 24, height = 24, attributes = """patternTransform="scale(.5)"""")
            val zoomed = """<g transform="scale(3)">$HOST</g>"""
            assertPixels(
                expected = render(definitions = pattern(width = 36, height = 36)),
                actual = render(definitions = actual, host = zoomed),
                label = "zoom",
            )
            assertPixels(
                expected = render(definitions = pattern(width = 12, height = 12), size = 288),
                actual = render(definitions = actual, size = 288),
                label = "raster size",
            )
            assertPixels(
                expected = render(definitions = pattern(width = 36, height = 36), size = 288),
                actual = render(definitions = actual, host = zoomed, size = 288),
                label = "zoom and raster size",
            )
        }

    @Test
    fun degenerateTransformsAndSizesPaintNothing() =
        runTest {
            awaitSkiaRuntime()
            val nothing = render(definitions = "", host = BLANK_HOST)
            assertContentEquals(
                expected = nothing,
                actual =
                    render(
                        definitions = pattern(width = 24, height = 24, attributes = """patternTransform="scale(0)""""),
                    ),
                message = "scale(0)",
            )
            assertContentEquals(
                expected = nothing,
                actual =
                    render(
                        definitions =
                            pattern(
                                width = 24,
                                height = 24,
                                attributes = """patternTransform="scale(1,0)"""",
                            ),
                    ),
                message = "scale(1,0)",
            )
            assertContentEquals(
                expected = nothing,
                actual = render(definitions = pattern(width = 0, height = 24)),
                message = "width 0",
            )
            assertContentEquals(
                expected = nothing,
                actual = render(definitions = pattern(width = 24, height = 0)),
                message = "height 0",
            )
            assertContentEquals(
                expected = nothing,
                actual = render(definitions = boxPattern(attributes = """patternTransform="scale(0)"""")),
                message = "box scale(0)",
            )
            assertContentEquals(
                expected = render(definitions = "", host = line(x1 = 8, y1 = 48, x2 = 88, y2 = 48, paint = "none")),
                actual =
                    render(
                        definitions = boxPattern(),
                        host = line(x1 = 8, y1 = 48, x2 = 88, y2 = 48, paint = "url(#p)"),
                    ),
                message = "zero-height box",
            )
            assertContentEquals(
                expected = render(definitions = "", host = line(x1 = 48, y1 = 8, x2 = 48, y2 = 88, paint = "none")),
                actual =
                    render(
                        definitions = boxPattern(),
                        host = line(x1 = 48, y1 = 8, x2 = 48, y2 = 88, paint = "url(#p)"),
                    ),
                message = "zero-width box",
            )
        }

    @Test
    fun wholePixelTilesDrawExactlyLikePlainShapes() =
        runTest {
            awaitSkiaRuntime()
            checkPlainShapes(tile = 24, x = 0, y = 0, size = 96)
            checkPlainShapes(tile = 24, x = 5, y = 7, size = 288)
            // In Float, 54 * (416 / 96) is slightly more than 234.
            checkPlainShapes(tile = 54, x = 0, y = 0, size = 416)
        }

    @Test
    fun linesInBoundingBoxTilesOnWholePixelsKeepTheirWidth() =
        runTest {
            awaitSkiaRuntime()
            checkGrid(attributes = """x="0.020833333333333332" y="0.020833333333333332" width="0.125" height="0.125"""")
        }

    @Test
    fun linesInTilesTurnedOntoWholePixelsKeepTheirWidth() =
        runTest {
            awaitSkiaRuntime()
            val tile = """x="1" y="1" width="6" height="6" patternUnits="userSpaceOnUse""""
            for (turn in listOf("rotate(90)", "rotate(180)", "rotate(270)", "scale(-1,1)", "rotate(90) scale(1,-1)")) {
                checkGrid(attributes = """$tile patternTransform="$turn"""", turn = turn)
            }
        }

    @Test
    fun coloursBlendOnlyNextToTheirEdges() =
        runTest {
            awaitSkiaRuntime()
            checkStripes(height = 24f, y = 0f)
            checkStripes(height = 24f, y = .5f)
            checkStripes(height = 24.5f, y = 0f)
            checkStripes(height = 24.5f, y = .3f)
            // Twice the size limit: one bitmap row covers two device pixels.
            checkStripes(height = 16384f, y = -8150f)
        }

    @Test
    fun aGapInTheTileStaysEmptyAndLeavesNoDarkFringe() =
        runTest {
            awaitSkiaRuntime()
            checkStripes(height = 24f, y = .5f, lowerPixel = 0)
            checkStripes(height = 24.5f, y = .3f, lowerPixel = 0)
        }

    @Test
    fun linesOnTheSeamsOfAFractionalTileKeepTheirThickness() =
        runTest {
            awaitSkiaRuntime()
            // Half of each 2.5 pixel line lies in the tile above the seam, half in the tile below.
            val tile =
                """
                <pattern id="p" width="12" height="12.5" patternUnits="userSpaceOnUse">
                  <rect width="12" height="1.25"/><rect y="11.25" width="12" height="1.25"/>
                </pattern>
                """
            val pixels = render(definitions = tile)
            for (seam in 1..7) {
                val centre = seam * 12.5
                val rows = (centre - 4).toInt()..(centre + 4).toInt()
                val coverage = rows.map { row -> (pixels[row * 96 + 48] ushr 24) / 255.0 }
                assertEquals(
                    expected = 2.5,
                    actual = coverage.sum(),
                    absoluteTolerance = .1,
                    message = "thickness at seam $seam",
                )
                val weighted = rows.zip(other = coverage).sumOf { it.first.plus(other = .5) * it.second }
                assertEquals(
                    expected = centre,
                    actual = weighted / coverage.sum(),
                    absoluteTolerance = .1,
                    message = "centre at seam $seam",
                )
            }
        }
}

private const val HOST = """<rect width="96" height="96" fill="url(#p)"/>"""

/** A box that is neither square nor at the origin. */
private const val BOX = """<rect x="12" y="24" width="48" height="36" fill="url(#p)"/>"""
private const val BOX_CLIP = """<clipPath id="box"><rect x="12" y="24" width="48" height="36"/></clipPath>"""

/** In [BOX] this is a 12x18 tile at 24,42. */
private const val BOX_TILE = """x=".25" y=".5" width=".25" height=".5""""
private val USER_SPACE_TRANSFORMS =
    listOf("translate(6,3)", "scale(2)", "scale(2,.5)", "rotate(90)", "translate(6,3) rotate(90) scale(2,.5)")

/** `rotate(90)` without the Float noise of its cosine, which would smooth the edges of the plain shapes. */
private const val EXACT_QUARTER_TURN = "matrix(0 1 -1 0 0 0)"
private const val BLANK_HOST = """<rect width="96" height="96" fill="none"/>"""
private const val RED = 0xFFFF0000.toInt()
private const val BLUE = 0xFF0000FF.toInt()
private const val RGB = 0xFFFFFF
private val QUADRANTS = listOf(listOf(RED, BLUE), listOf(0xFF00FF00.toInt(), 0xFFFFFF00.toInt()))

private fun boxPattern(attributes: String = ""): String =
    """<pattern id="p" width=".25" height=".25" patternUnits="objectBoundingBox" $attributes>${quadrants(
        width = 24f,
        height = 24f,
    )}</pattern>"""

private fun line(
    x1: Int,
    y1: Int,
    x2: Int,
    y2: Int,
    paint: String,
): String = """<line x1="$x1" y1="$y1" x2="$x2" y2="$y2" stroke="$paint" stroke-width="16"/>"""

/** Compares a 12x18 tile at 24,42 in [BOX] with plain shapes, in both content units. */
private suspend fun checkTiles(
    transform: String,
    tileAttributes: String,
) {
    val content = quadrants(width = 12f, height = 18f)
    val exactTransform = transform.replace(oldValue = "rotate(90)", newValue = EXACT_QUARTER_TURN)
    val expected =
        render(definitions = BOX_CLIP, host = tilesInBox(transform = exactTransform, content = content), size = 192)
    val contents = mapOf("userSpaceOnUse" to content, "objectBoundingBox" to quadrants(width = .25f, height = .5f))
    for (units in contents.keys) {
        val tile =
            """
            <pattern id="p" $tileAttributes patternContentUnits="$units" patternTransform="$transform">${contents[units]}</pattern>
            """
        assertPixels(
            expected = expected,
            actual = render(definitions = tile, host = BOX, size = 192),
            label = "$transform, content in $units",
        )
    }
}

private fun tilesInBox(
    transform: String,
    content: String,
    repeats: IntRange = -9..9,
): String =
    """<g clip-path="url(#box)"><g transform="$transform">${tiles(
        tile = Rect(x = 24f, y = 42f, width = 12f, height = 18f),
        content = content,
        repeats = repeats,
    )}</g></g>"""

private fun tiles(
    tile: Rect,
    content: String,
    repeats: IntRange,
): String =
    repeats.joinToString(separator = "") { row ->
        repeats.joinToString(separator = "") { column ->
            """<g transform="translate(${tile.x + column * tile.width} ${tile.y + row * tile.height})">$content</g>"""
        }
    }

private suspend fun checkPlainShapes(
    tile: Int,
    x: Int,
    y: Int,
    size: Int,
) {
    val steps = -1..96 / tile
    val shapes =
        steps.joinToString(separator = "") { row ->
            steps.joinToString(separator = "") { column ->
                val content = quadrants(width = tile.toFloat(), height = tile.toFloat())
                """<g transform="translate(${x + column * tile} ${y + row * tile})">$content</g>"""
            }
        }
    val actual =
        render(definitions = pattern(width = tile, height = tile, attributes = """x="$x" y="$y""""), size = size)
    assertPixels(
        expected = render(definitions = "", host = shapes, size = size),
        actual = actual,
        label = "tile $tile at $x,$y, size $size",
    )
}

/** Compares a tile with a line on two of its sides against the same lines drawn as shapes. */
private suspend fun checkGrid(
    attributes: String,
    turn: String = "",
) {
    val tile = """<pattern id="p" $attributes><rect width="6" height="1"/><rect width="1" height="6"/></pattern>"""
    val lines =
        (-60..60 step 6).joinToString(separator = "") {
            """<rect x="${it + 1}" y="-60" width="1" height="120"/><rect x="-60" y="${it + 1}" width="120" height="1"/>"""
        }
    val expected = render(definitions = "", host = """<g transform="$turn">$lines</g>""", size = 240, viewBox = 48)
    val actual =
        render(definitions = tile, host = """<rect width="48" height="48" fill="url(#p)"/>""", size = 240, viewBox = 48)
    assertTrue(actual = expected.toSet().size == 2, message = "$turn: the lines are not on whole pixels")
    assertEquals(
        expected = 0,
        actual =
            expected.indices.count {
                expected[it] != actual[it]
            },
        message = "$turn: different pixels",
    )
}

/**
 * Fills the canvas with a tile whose upper half is red and whose lower half is
 * [lowerPixel], blue or empty. A pixel whose centre is at least one pixel from
 * every colour edge must have its pure colour. Next to an edge the two may mix,
 * without a see-through seam between two colours or a dark fringe beside a gap.
 */
private suspend fun checkStripes(
    height: Float,
    y: Float,
    lowerPixel: Int = BLUE,
) {
    val stripe = height / 2
    val content =
        when (lowerPixel) {
            BLUE -> """<rect width="12" height="$height" fill="red"/><rect y="$stripe" width="12" height="$stripe" fill="blue"/>"""
            else -> """<rect width="12" height="$stripe" fill="red"/>"""
        }
    val pixels =
        render(
            definitions = """<pattern id="p" y="$y" width="12" height="$height" patternUnits="userSpaceOnUse">$content</pattern>""",
        )
    for (row in 0 until 96) {
        val label = "height $height, y $y, row $row"
        val pixel = pixels[row * 96 + 48]
        val position = (row + .5f - y) / stripe
        if (distanceToWhole(value = position) * stripe >= 1f) {
            val pure = listOf(RED, lowerPixel)[floor(x = position).toInt().mod(other = 2)]
            assertEquals(expected = pure, actual = pixel, message = label)
        } else if (lowerPixel == BLUE) {
            assertEquals(expected = 255, actual = pixel ushr 24, message = "$label: alpha")
            assertEquals(
                expected = 255.0,
                actual = ((pixel shr 16 and 255) + (pixel and 255)).toDouble(),
                absoluteTolerance = 1.0,
                message = "$label: red + blue",
            )
        } else {
            // The bitmap keeps the colour times the alpha, in bytes, which can cost the red one step or so.
            val alpha = pixel ushr 24
            val redLost = alpha - (pixel shr 16 and 255) * alpha / 255.0
            assertTrue(actual = redLost < 1.5 && pixel and 0xFFFF == 0, message = "$label: dark fringe")
        }
    }
}

private suspend fun checkTransform(
    transform: String,
    width: Int,
    height: Int,
    placement: String = "",
) {
    // Bake scale into the reference geometry. Rotate, skew or reflect an
    // oversized painted shape around the origin so it still covers the canvas.
    val host =
        if (placement.isEmpty()) {
            HOST
        } else {
            """<g transform="$placement"><rect x="-192" y="-192" width="384" height="384" fill="url(#p)"/></g>"""
        }
    val expected = render(definitions = pattern(width = width, height = height), host = host)
    val user = pattern(width = 24, height = 24, attributes = """patternTransform="$transform"""")
    val box =
        """
        <pattern id="p" width=".25" height=".25" patternUnits="objectBoundingBox" patternTransform="$transform">
          ${quadrants(width = 24f, height = 24f)}
        </pattern>
        """
    assertPixels(expected = expected, actual = render(definitions = user), label = "userSpaceOnUse $transform")
    assertPixels(expected = expected, actual = render(definitions = box), label = "objectBoundingBox $transform")
}

/** Checks [transform], given as text and as [matrix], on user space tiles and on bounding-box tiles. */
private suspend fun checkColours(
    transform: String,
    matrix: Affine,
) {
    val attributes = """patternTransform="$transform""""
    val canvas = Rect(x = 0f, y = 0f, width = 96f, height = 96f)
    val tile = Rect(x = 0f, y = 0f, width = 24f, height = 24f)
    checkColours(
        pixels = render(definitions = pattern(width = 24, height = 24, attributes = attributes)),
        host = canvas,
        tile = tile,
        matrix = matrix,
        label = "$transform in user space",
    )
    checkColours(
        pixels = render(definitions = boxPattern(attributes = attributes)),
        host = canvas,
        tile = tile,
        matrix = matrix,
        label = "$transform in a square box",
    )
    val boxTile = """<pattern id="p" $BOX_TILE $attributes>${quadrants(width = 12f, height = 18f)}</pattern>"""
    checkColours(
        pixels = render(definitions = boxTile, host = BOX),
        host = Rect(x = 12f, y = 24f, width = 48f, height = 36f),
        tile = Rect(x = 24f, y = 42f, width = 12f, height = 18f),
        matrix = matrix,
        label = "$transform in an oblong box",
    )
}

/**
 * Takes each pixel centre in [host] back through [matrix] into the [tile]. At one
 * bitmap pixel or more from every colour edge it must have its pure colour.
 */
private fun checkColours(
    pixels: IntArray,
    host: Rect,
    tile: Rect,
    matrix: Affine,
    label: String,
) {
    val toTile = matrix.inverse()
    val halfWidth = tile.width / 2
    val halfHeight = tile.height / 2
    val marginX = 1 / (halfWidth * hypot(x = matrix.a, y = matrix.b))
    val marginY = 1 / (halfHeight * hypot(x = matrix.c, y = matrix.d))
    var checked = 0
    for (y in host.y.toInt() until (host.y + host.height).toInt()) {
        for (x in host.x.toInt() until (host.x + host.width).toInt()) {
            val point = toTile.apply(p = Point(x = x + .5f, y = y + .5f))
            val column = (point.x - tile.x) / halfWidth
            val row = (point.y - tile.y) / halfHeight
            if (distanceToWhole(value = column) >= marginX && distanceToWhole(value = row) >= marginY) {
                val colour = QUADRANTS[floor(x = row).toInt().mod(other = 2)][floor(x = column).toInt().mod(other = 2)]
                assertEquals(expected = colour, actual = pixels[y * 96 + x], message = "$label: pixel $x,$y")
                checked++
            }
        }
    }
    assertTrue(actual = checked > host.width * host.height / 3, message = "$label: only $checked pixels checked")
}

private fun distanceToWhole(value: Float): Float = abs(x = value - round(x = value))

private fun radians(degrees: Float): Float = (degrees * PI / 180).toFloat()

private fun assertPixels(
    expected: IntArray,
    actual: IntArray,
    label: String,
) {
    // All four colours reach the tile edges. With pixel-aligned quadrant
    // boundaries in the bitmap even the edge AA tolerance is zero pixels.
    assertTrue(actual = expected.toSet().size >= 4, message = "$label: missing reference colours")
    assertEquals(expected = expected.size, actual = actual.size, message = label)
    assertEquals(
        expected = 0,
        actual =
            expected.indices.count {
                expected[it] != actual[it]
            },
        message = "$label: different pixels",
    )
}

private fun pattern(
    width: Int,
    height: Int,
    attributes: String = "",
    id: String = "p",
): String =
    """
    <pattern id="$id" width="$width" height="$height" patternUnits="userSpaceOnUse" $attributes>
      ${quadrants(width = width.toFloat(), height = height.toFloat())}
    </pattern>
    """

private fun quadrants(
    width: Float,
    height: Float,
): String =
    """
    <rect width="$width" height="$height" fill="red"/>
    <rect x="${width / 2}" width="${width / 2}" height="${height / 2}" fill="blue"/>
    <rect y="${height / 2}" width="${width / 2}" height="${height / 2}" fill="lime"/>
    <rect x="${width / 2}" y="${height / 2}" width="${width / 2}" height="${height / 2}" fill="yellow"/>
    """

private suspend fun render(
    definitions: String,
    host: String = HOST,
    size: Int = 96,
    viewBox: Int = 96,
): IntArray {
    val svg =
        """
        <svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 $viewBox $viewBox">
          <defs>$definitions</defs>
          $host
        </svg>
        """
    val bitmap =
        VektorRasterizer
            .rasterize(
                document = VektorParser.parse(xml = svg).doc,
                size = PixelSize(width = size, height = size),
            ).bitmap
    return IntArray(size = bitmap.width * bitmap.height).also { bitmap.readPixels(buffer = it) }
}
