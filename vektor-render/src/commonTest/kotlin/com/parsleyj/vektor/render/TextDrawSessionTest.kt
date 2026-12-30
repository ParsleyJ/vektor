package com.parsleyj.vektor.render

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
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.MaskType
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.MaskSpec
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.SlotUnderlyingKind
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
                val canvasTree = tree(fixture.value)
                val resolver = CountingResolver()
                drawIntoBitmap { scope -> VektorRasterizer.draw(scope, canvasTree, textMeasurer = measurer, fontResolver = resolver) }
                counts[fixture.key] = resolver.calls
            }
            assertEquals(FROZEN_LOOKUPS, counts)
        }

    @Test
    fun eachLayoutDrawsInkAndDrawsItTheSameWayTwice() =
        runTest {
            awaitSkiaRuntime()
            for (fixture in FIXTURES) {
                val name = fixture.key
                val canvasTree = tree(fixture.value)
                val first =
                    drawIntoBitmap { scope ->
                        VektorRasterizer.draw(scope, canvasTree, textMeasurer = measurer, fontResolver = CountingResolver())
                    }
                val second =
                    drawIntoBitmap { scope ->
                        VektorRasterizer.draw(scope, canvasTree, textMeasurer = measurer, fontResolver = CountingResolver())
                    }
                assertTrue(inkOf(first) > 0, "$name draws ink")
                assertSamePixels(first, second, name)
            }
        }

    @Test
    fun aDrawNestedInASlotPainterKeepsItsOwnMeasurerAndResolver() =
        runTest {
            awaitSkiaRuntime()
            val before = tree(FIXTURES.getValue("horizontal"))
            val nested = tree(FIXTURES.getValue("path"))
            val after = tree(FIXTURES.getValue("vertical"))
            // The contrast the nested pass must keep: with an explicit null measurer it draws no
            // text, so a nested pass that picked up the outer measurer would draw ink.
            assertTrue(
                inkOf(
                    drawIntoBitmap { scope ->
                        VektorRasterizer.draw(scope, nested, textMeasurer = measurer)
                    },
                ) > 0,
                "nested text has ink",
            )
            assertEquals(
                0,
                inkOf(drawIntoBitmap { scope -> VektorRasterizer.draw(scope, nested, textMeasurer = null) }),
                "nested text without a measurer",
            )

            val outerResolver = CountingResolver()
            val nestedResolver = CountingResolver()
            var paints = 0
            val painter =
                SlotPainter { scope, _ ->
                    paints++
                    VektorRasterizer.draw(scope, nested, textMeasurer = null, fontResolver = nestedResolver)
                }
            val combined =
                drawIntoBitmap { scope ->
                    VektorRasterizer.draw(
                        scope,
                        before + marker() + after,
                        textMeasurer = measurer,
                        fontResolver = outerResolver,
                        slotPainter = painter,
                    )
                }

            val outerAlone = CountingResolver()
            val nestedAlone = CountingResolver()
            val sequential =
                drawIntoBitmap { scope ->
                    VektorRasterizer.draw(scope, before, textMeasurer = measurer, fontResolver = outerAlone)
                    VektorRasterizer.draw(scope, nested, textMeasurer = null, fontResolver = nestedAlone)
                    VektorRasterizer.draw(scope, after, textMeasurer = measurer, fontResolver = outerAlone)
                }

            assertEquals(1, paints)
            assertEquals(outerAlone.calls, outerResolver.calls, "outer lookups")
            assertEquals(nestedAlone.calls, nestedResolver.calls, "nested lookups")
            assertSamePixels(sequential, combined, "nested draw")
        }

    @Test
    fun aMeasuredDrawNestedInASlotPainterResolvesThroughItsOwnResolver() =
        runTest {
            awaitSkiaRuntime()
            val before = tree(FIXTURES.getValue("horizontal"))
            val nested = tree(FIXTURES.getValue("path"))
            val after = tree(FIXTURES.getValue("vertical"))

            val outerResolver = CountingResolver()
            val nestedResolver = CountingResolver()
            val painter =
                SlotPainter {
                    scope,
                    _,
                    ->
                    VektorRasterizer.draw(scope, nested, textMeasurer = measurer, fontResolver = nestedResolver)
                }
            val combined =
                drawIntoBitmap { scope ->
                    VektorRasterizer.draw(
                        scope,
                        before + marker() + after,
                        textMeasurer = measurer,
                        fontResolver = outerResolver,
                        slotPainter = painter,
                    )
                }

            val outerAlone = CountingResolver()
            val nestedAlone = CountingResolver()
            val sequential =
                drawIntoBitmap { scope ->
                    VektorRasterizer.draw(scope, before, textMeasurer = measurer, fontResolver = outerAlone)
                    VektorRasterizer.draw(scope, nested, textMeasurer = measurer, fontResolver = nestedAlone)
                    VektorRasterizer.draw(scope, after, textMeasurer = measurer, fontResolver = outerAlone)
                }

            assertEquals(FROZEN_LOOKUPS.getValue("path"), nestedResolver.calls, "nested lookups reach the nested resolver")
            assertEquals(nestedAlone.calls, nestedResolver.calls, "nested lookups match the nested draw alone")
            assertEquals(
                FROZEN_LOOKUPS.getValue("horizontal") + FROZEN_LOOKUPS.getValue("vertical"),
                outerResolver.calls,
                "outer lookups exclude the nested pass",
            )
            assertEquals(outerAlone.calls, outerResolver.calls, "outer lookups match the outer draws alone")
            assertSamePixels(sequential, combined, "measured nested draw")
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
                    children = tree(FIXTURES.getValue("horizontal")).toPersistentList(),
                    bounds = Rect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat()),
                    mask =
                        MaskSpec(
                            content = (tree(WHITE_MASK) + inMask).toPersistentList(),
                            region = Rect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat()),
                            maskType = MaskType.LUMINANCE,
                        ),
                )
            val painted = ArrayList<NodeId>()
            val resolver = CountingResolver()
            val pixels =
                drawIntoBitmap { scope ->
                    VektorRasterizer.draw(
                        scope,
                        listOf(masked),
                        textMeasurer = measurer,
                        fontResolver = resolver,
                        slotPainter = SlotPainter { _, marker -> painted += marker.nodeId },
                    )
                }
            assertEquals(listOf(inMask.nodeId), painted, "the painter ran once, for the marker in the mask")
            assertEquals(FROZEN_LOOKUPS.getValue("horizontal"), resolver.calls, "masked text keeps the pass's resolver")
            assertTrue(inkOf(pixels) > 0, "the masked text draws through a white mask")
        }
}

/** Counts every lookup; serves `Brand` as monospace and misses every other family. */
private class CountingResolver : FontResolver {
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
        "horizontal" to """<text x="4" y="30" font-family="Brand" font-size="20">Hello <tspan font-weight="bold">world</tspan></text>""",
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

private fun marker(): SlotMarker = SlotMarker(NodeId.mint(), Affine.identity(), Rect(0f, 0f, 1f, 1f), null, SlotUnderlyingKind.Runtime)

private suspend fun tree(content: String): List<Renderable> {
    val doc =
        VektorParser
            .parse(
                """<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" """ +
                    """width="$WIDTH" height="$HEIGHT" viewBox="0 0 $WIDTH $HEIGHT">$content</svg>""",
            ).doc
    return VektorRasterizer.prepareSvgUnloaded(doc).canvasTree(Affine.identity())
}

/** Draws [block] onto a white bitmap at density 1 and returns its pixels. */
private fun drawIntoBitmap(block: (DrawScope) -> Unit): PixelMap {
    val bitmap = ImageBitmap(WIDTH, HEIGHT, ImageBitmapConfig.Argb8888)
    val canvas = Canvas(bitmap)
    canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), Paint().apply { color = Color.White })
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(WIDTH.toFloat(), HEIGHT.toFloat())) {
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
            assertEquals(expected[x, y], actual[x, y], "$what: pixel ($x, $y)")
        }
    }
}
