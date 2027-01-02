package com.parsleyj.vektor.raster

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.infra.draw.assembly.FontLookup
import com.parsleyj.vektor.infra.draw.assembly.SlotPainter
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.MaskType
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.MaskSpec
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.SlotUnderlyingKind
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Text through one default-renderer draw pass, in each layout the renderer has: the font
 * lookups per draw (frozen from the renderer before the per-pass session), ink, repeatability,
 * draws nested in a slot painter (one with an explicit null measurer, one measured, which must
 * resolve through its own resolver), each leaving the outer pass untouched, and a slot marker
 * inside mask content.
 */
class TextDrawSessionTest {
    @Test
    fun eachLayoutAsksTheFontResolverTheFrozenNumberOfTimesPerDraw() =
        runTest {
            awaitSkiaRuntime()
            val counts = LinkedHashMap<String, Int>()
            for (fixture in FIXTURES) {
                val canvasTree = tree(content = fixture.value)
                val resolver = CountingResolver()
                drawIntoBitmap { scope ->
                    drawTree(scope = scope, tree = canvasTree, textMeasurer = measurer, fontResolver = resolver)
                }
                counts[fixture.key] = resolver.calls
            }
            assertEquals(expected = FROZEN_LOOKUPS, actual = counts)
        }

    @Test
    fun eachLayoutDrawsInkAndDrawsItTheSameWayTwice() =
        runTest {
            awaitSkiaRuntime()
            for (fixture in FIXTURES) {
                val name = fixture.key
                val canvasTree = tree(content = fixture.value)
                val first =
                    drawIntoBitmap { scope ->
                        drawTree(
                            scope = scope,
                            tree = canvasTree,
                            textMeasurer = measurer,
                            fontResolver = CountingResolver(),
                        )
                    }
                val second =
                    drawIntoBitmap { scope ->
                        drawTree(
                            scope = scope,
                            tree = canvasTree,
                            textMeasurer = measurer,
                            fontResolver = CountingResolver(),
                        )
                    }
                assertTrue(actual = inkOf(pixels = first) > 0, message = "$name draws ink")
                assertSamePixels(expected = first, actual = second, what = name)
            }
        }

    @Test
    fun aDrawNestedInASlotPainterKeepsItsOwnMeasurerAndResolver() =
        runTest {
            awaitSkiaRuntime()
            val before = tree(content = FIXTURES.getValue(key = "horizontal"))
            val nested = tree(content = FIXTURES.getValue(key = "path"))
            val after = tree(content = FIXTURES.getValue(key = "vertical"))
            // The contrast the nested pass must keep: with an explicit null measurer it draws no
            // text, so a nested pass that picked up the outer measurer would draw ink.
            assertTrue(
                actual =
                    inkOf(
                        pixels =
                            drawIntoBitmap { scope ->
                                drawTree(scope = scope, tree = nested, textMeasurer = measurer)
                            },
                    ) > 0,
                message = "nested text has ink",
            )
            assertEquals(
                expected = 0,
                actual =
                    inkOf(
                        pixels =
                            drawIntoBitmap { scope ->
                                drawTree(scope = scope, tree = nested, textMeasurer = null)
                            },
                    ),
                message = "nested text without a measurer",
            )

            val outerResolver = CountingResolver()
            val nestedResolver = CountingResolver()
            var paints = 0
            val painter =
                SlotPainter { scope, _ ->
                    paints++
                    drawTree(scope = scope, tree = nested, textMeasurer = null, fontResolver = nestedResolver)
                }
            val combined =
                drawIntoBitmap { scope ->
                    drawTree(
                        scope = scope,
                        tree = before + marker() + after,
                        textMeasurer = measurer,
                        fontResolver = outerResolver,
                        slotPainter = painter,
                    )
                }

            val outerAlone = CountingResolver()
            val nestedAlone = CountingResolver()
            val sequential =
                drawIntoBitmap { scope ->
                    drawTree(scope = scope, tree = before, textMeasurer = measurer, fontResolver = outerAlone)
                    drawTree(scope = scope, tree = nested, textMeasurer = null, fontResolver = nestedAlone)
                    drawTree(scope = scope, tree = after, textMeasurer = measurer, fontResolver = outerAlone)
                }

            assertEquals(expected = 1, actual = paints)
            assertEquals(expected = outerAlone.calls, actual = outerResolver.calls, message = "outer lookups")
            assertEquals(expected = nestedAlone.calls, actual = nestedResolver.calls, message = "nested lookups")
            assertSamePixels(expected = sequential, actual = combined, what = "nested draw")
        }

    @Test
    fun aMeasuredDrawNestedInASlotPainterResolvesThroughItsOwnResolver() =
        runTest {
            awaitSkiaRuntime()
            val before = tree(content = FIXTURES.getValue(key = "horizontal"))
            val nested = tree(content = FIXTURES.getValue(key = "path"))
            val after = tree(content = FIXTURES.getValue(key = "vertical"))

            val outerResolver = CountingResolver()
            val nestedResolver = CountingResolver()
            val painter =
                SlotPainter {
                    scope,
                    _,
                    ->
                    drawTree(scope = scope, tree = nested, textMeasurer = measurer, fontResolver = nestedResolver)
                }
            val combined =
                drawIntoBitmap { scope ->
                    drawTree(
                        scope = scope,
                        tree = before + marker() + after,
                        textMeasurer = measurer,
                        fontResolver = outerResolver,
                        slotPainter = painter,
                    )
                }

            val outerAlone = CountingResolver()
            val nestedAlone = CountingResolver()
            val sequential =
                drawIntoBitmap { scope ->
                    drawTree(scope = scope, tree = before, textMeasurer = measurer, fontResolver = outerAlone)
                    drawTree(scope = scope, tree = nested, textMeasurer = measurer, fontResolver = nestedAlone)
                    drawTree(scope = scope, tree = after, textMeasurer = measurer, fontResolver = outerAlone)
                }

            assertEquals(
                expected = FROZEN_LOOKUPS.getValue(key = "path"),
                actual = nestedResolver.calls,
                message = "nested lookups reach the nested resolver",
            )
            assertEquals(
                expected = nestedAlone.calls,
                actual = nestedResolver.calls,
                message = "nested lookups match the nested draw alone",
            )
            assertEquals(
                expected = FROZEN_LOOKUPS.getValue(key = "horizontal") + FROZEN_LOOKUPS.getValue(key = "vertical"),
                actual = outerResolver.calls,
                message = "outer lookups exclude the nested pass",
            )
            assertEquals(
                expected = outerAlone.calls,
                actual = outerResolver.calls,
                message = "outer lookups match the outer draws alone",
            )
            assertSamePixels(expected = sequential, actual = combined, what = "measured nested draw")
        }

    @Test
    fun aSlotMarkerInsideMaskContentReachesThePainter() =
        runTest {
            awaitSkiaRuntime()
            val inMask = marker()
            val masked =
                Container(
                    nodeId = NodeId.mint(),
                    ctm = Affine.identity(),
                    children = tree(content = FIXTURES.getValue(key = "horizontal")).toPersistentList(),
                    bounds = Rect(x = 0f, y = 0f, width = WIDTH.toFloat(), height = HEIGHT.toFloat()),
                    mask =
                        MaskSpec(
                            content = (tree(content = WHITE_MASK) + inMask).toPersistentList(),
                            region = Rect(x = 0f, y = 0f, width = WIDTH.toFloat(), height = HEIGHT.toFloat()),
                            maskType = MaskType.LUMINANCE,
                        ),
                )
            val painted = ArrayList<NodeId>()
            val resolver = CountingResolver()
            val pixels =
                drawIntoBitmap { scope ->
                    drawTree(
                        scope = scope,
                        tree = listOf(element = masked),
                        textMeasurer = measurer,
                        fontResolver = resolver,
                        slotPainter = SlotPainter { _, marker -> painted += marker.nodeId },
                    )
                }
            assertEquals(
                expected = listOf(element = inMask.nodeId),
                actual = painted,
                message = "the painter ran once, for the marker in the mask",
            )
            assertEquals(
                expected = FROZEN_LOOKUPS.getValue(key = "horizontal"),
                actual = resolver.calls,
                message = "masked text keeps the pass's resolver",
            )
            assertTrue(actual = inkOf(pixels = pixels) > 0, message = "the masked text draws through a white mask")
        }
}

/** Counts every lookup; serves `Brand` as monospace and misses every other family. */
private class CountingResolver : FontLookup {
    var calls: Int = 0

    override fun resolve(
        family: String,
        weight: FontWeight,
        style: FontStyle,
    ): FontFamily? {
        calls++
        return if (family == "Brand") {
            FontFamily.Monospace
        } else {
            null
        }
    }
}

/** The measurer for every draw that does not pass an explicit `null`; see [testTextMeasurer]. */
private val measurer: TextMeasurer? by lazy { testTextMeasurer() }

private const val WIDTH = 160
private const val HEIGHT = 80
private const val WHITE_MASK = """<rect width="160" height="80" fill="#ffffff"/>"""

private val FIXTURES: Map<String, String> =
    linkedMapOf(
        "horizontal" to
            """<text x="4" y="30" font-family="Brand" font-size="20">Hello <tspan font-weight="bold">world</tspan></text>""",
        "vertical" to """<text x="140" y="4" writing-mode="tb" font-family="Brand" font-size="12">Vertical</text>""",
        "path" to
            """<defs><path id="curve" d="M4 76 Q80 30 156 76"/></defs>""" +
            """<text font-family="Brand" font-size="12"><textPath xlink:href="#curve">Along the curve</textPath></text>""",
        "rtl" to """<text x="150" y="60" direction="rtl" font-family="Brand" font-size="16">שלום abc</text>""",
        "missing-font" to """<text x="4" y="60" font-family="NoSuchFace, Other" font-size="16">Fallback</text>""",
    )

// Measured on the renderer that threaded measurer, resolver, translator and painter as
// separate arguments, before the per-pass session.
private val FROZEN_LOOKUPS: Map<String, Int> =
    mapOf(
        "horizontal" to 2,
        "vertical" to 8,
        "path" to 2,
        "rtl" to 1,
        "missing-font" to 2,
    )

private fun marker(): SlotMarker =
    SlotMarker(
        nodeId = NodeId.mint(),
        ctm = Affine.identity(),
        bounds = Rect(x = 0f, y = 0f, width = 1f, height = 1f),
        node = null,
        underlyingKind = SlotUnderlyingKind.Runtime,
    )

private suspend fun tree(content: String): List<Renderable> {
    val doc =
        VektorParser
            .parse(
                xml =
                    """<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" """ +
                        """width="$WIDTH" height="$HEIGHT" viewBox="0 0 $WIDTH $HEIGHT">$content</svg>""",
            ).doc
    return VektorRasterizer.prepareSvgUnloaded(document = doc).canvasTree(fit = Affine.identity())
}

/** Draws [block] onto a white bitmap at density 1 and returns its pixels. */
private fun drawIntoBitmap(block: (DrawScope) -> Unit): PixelMap {
    val bitmap = ImageBitmap(width = WIDTH, height = HEIGHT, config = ImageBitmapConfig.Argb8888)
    val canvas = Canvas(image = bitmap)
    canvas.drawRect(
        left = 0f,
        top = 0f,
        right = WIDTH.toFloat(),
        bottom = HEIGHT.toFloat(),
        paint =
            Paint().apply {
                color =
                    Color.White
            },
    )
    CanvasDrawScope().draw(
        density = Density(density = 1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = canvas,
        size = Size(width = WIDTH.toFloat(), height = HEIGHT.toFloat()),
    ) {
        block(this)
    }
    return bitmap.toPixelMap()
}

/** The number of pixels that are not white. */
private fun inkOf(pixels: PixelMap): Int {
    var ink = 0
    for (y in 0 until HEIGHT) {
        for (x in 0 until WIDTH) {
            if (pixels[x, y] != Color.White) {
                ink++
            }
        }
    }
    return ink
}

private fun assertSamePixels(
    expected: PixelMap,
    actual: PixelMap,
    what: String,
) {
    for (y in 0 until HEIGHT) {
        for (x in 0 until WIDTH) {
            assertEquals(expected = expected[x, y], actual = actual[x, y], message = "$what: pixel ($x, $y)")
        }
    }
}
