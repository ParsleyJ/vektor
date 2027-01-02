package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.PixelSize
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.core.projection.hitTest
import com.parsleyj.vektor.core.writeSvg
import com.parsleyj.vektor.render.internal.outbound.LineMeasurer
import com.parsleyj.vektor.render.internal.outbound.layoutText
import com.parsleyj.vektor.render.internal.outbound.layoutVerticalText
import com.parsleyj.vektor.render.internal.outbound.placeRunsOnPaths
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class UnicodeTextPositioningTest {
    /** @covers SVG11.10.4.02, SVG11.10.5.02 */
    @Test
    fun absoluteListsCountCodePointsButPlaceWholeGraphemes() =
        runTest {
            val positions = (1..9).map { it * 10f }
            val observed =
                GRAPHEMES.map { fixture ->
                    val content = "${fixture.text}BC"
                    val long =
                        text(
                            body = """<text x="${positions.joinToString(separator = " ")}">$content</text>""",
                            roundTrip = true,
                        )
                    val short =
                        text(
                            body = """<text x="${positions.take(
                                n = 2,
                            ).joinToString(separator = " ")}">$content</text>""",
                        )
                    AbsolutePositions(
                        glyphs = long.runs.map { it.content },
                        long = long.runs.map { it.x },
                        short = short.runs.map { it.x },
                    )
                }
            val expected =
                GRAPHEMES.map { fixture ->
                    AbsolutePositions(
                        glyphs = listOf(fixture.text, "B", "C"),
                        long = listOf(10f, positions[fixture.codePoints], positions[fixture.codePoints + 1]),
                        short = listOf(10f, positions.take(n = 2).getOrNull(index = fixture.codePoints), null),
                    )
                }
            assertEquals(expected = expected, actual = observed)
        }

    @Test
    fun writingAndReadingEmojiTextPreservesAllAuthoredListEntries() =
        runTest {
            val doc =
                paintDocument(
                    body = """<text x="10 20 30 40" y="50 60 70 80" dx="1 2 3 4" dy="5 6 7 8" rotate="15 25 35 45">🇮🇹B</text>""",
                )
            val reparsed = VektorParser.parse(xml = writeSvg(doc = doc).svg).doc
            val text = assertIs<SvgText>(value = reparsed.root.children.single())

            assertEquals(expected = "🇮🇹B", actual = assertIs<SvgTextRun.Text>(value = text.runs.single()).content)
            assertEquals(expected = listOf(10f, 20f, 30f, 40f), actual = text.xList)
            assertEquals(expected = listOf(50f, 60f, 70f, 80f), actual = text.yList)
            assertEquals(expected = listOf(1f, 2f, 3f, 4f), actual = text.dxList)
            assertEquals(expected = listOf(5f, 6f, 7f, 8f), actual = text.dyList)
            assertEquals(expected = listOf(15f, 25f, 35f, 45f), actual = text.rotate)
        }

    /** @covers SVG11.10.5.03 */
    @Test
    fun interiorRelativeOffsetsMoveTheNextGraphemeAndTheLastRotationPersists() =
        runTest {
            val observed =
                GRAPHEMES.map { fixture ->
                    val offsets = (1..fixture.codePoints + 1).joinToString(separator = " ")
                    val rotation = (1..fixture.codePoints).joinToString(separator = " ") { (it * 10).toString() }
                    val node =
                        text(body = """<text dx="$offsets" dy="$offsets" rotate="$rotation">${fixture.text}BC</text>""")
                    node.runs.map { RelativePosition(glyph = it.content, dx = it.dx, dy = it.dy, rotate = it.rotate) }
                }
            val expected =
                GRAPHEMES.map { fixture ->
                    val nextOffset = (2..fixture.codePoints + 1).sum().toFloat()
                    val lastRotation = fixture.codePoints * 10f
                    listOf(
                        RelativePosition(glyph = fixture.text, dx = 1f, dy = 1f, rotate = 10f),
                        RelativePosition(glyph = "B", dx = nextOffset, dy = nextOffset, rotate = lastRotation),
                        RelativePosition(glyph = "C", dx = 0f, dy = 0f, rotate = lastRotation),
                    )
                }
            assertEquals(expected = expected, actual = observed)
        }

    @Test
    fun pathLayoutShapesWholeGraphemesWithAndWithoutLists() =
        runTest {
            awaitSkiaRuntime()
            val measurer = LineMeasurer(measurer = testTextMeasurer().let(block = ::assertNotNull))
            val positions = (1..9).map { it * 40f }
            val observed =
                GRAPHEMES.map { fixture ->
                    val path = """<textPath href="#baseline">${fixture.text}B</textPath>"""
                    val unpositioned =
                        placeRunsOnPaths(
                            node = text(body = "<text>$path</text>"),
                            measurer = measurer,
                            fontResolver = null,
                        ).flatten()
                    val positioned =
                        placeRunsOnPaths(
                            node = text(body = """<text x="${positions.joinToString(separator = " ")}">$path</text>"""),
                            measurer = measurer,
                            fontResolver = null,
                        ).flatten()
                    assertEquals(
                        expected = positions[fixture.codePoints],
                        actual =
                            positioned.last().point.x - positioned.last().line.advance / 2f,
                        absoluteTolerance = 0.01f,
                    )
                    listOf(unpositioned, positioned).map { glyphs ->
                        glyphs.map { it.line.layout.layoutInput.text.text }
                    }
                }
            assertEquals(
                expected =
                    GRAPHEMES.map { fixture ->
                        List(size = 2) { listOf(fixture.text, "B") }
                    },
                actual = observed,
            )
        }

    @Test
    fun verticalLayoutShapesWholeGraphemesWithAndWithoutLists() =
        runTest {
            awaitSkiaRuntime()
            val measurer = LineMeasurer(measurer = testTextMeasurer().let(block = ::assertNotNull))
            val positions = (1..9).map { it * 40f }
            val observed =
                GRAPHEMES.map { fixture ->
                    val contents = "${fixture.text}B"
                    val unpositioned = text(body = """<text writing-mode="vertical-rl">$contents</text>""")
                    val positioned =
                        text(
                            body = """<text writing-mode="vertical-rl" y="${positions.joinToString(
                                separator = " ",
                            )}">$contents</text>""",
                        )
                    val layouts =
                        listOf(unpositioned, positioned).map { node ->
                            layoutVerticalText(node = node, measurer = measurer).flatMap { it.glyphs }
                        }
                    assertEquals(expected = positions[fixture.codePoints], actual = layouts.last().last().y)
                    layouts.map { glyphs -> glyphs.map { it.line.layout.layoutInput.text.text } }
                }
            assertEquals(
                expected =
                    GRAPHEMES.map { fixture ->
                        List(size = 2) { listOf(fixture.text, "B") }
                    },
                actual = observed,
            )
        }

    /** @covers SVG11.10.4.06 */
    @Test
    fun textLengthAdjustsTheGapBetweenGraphemesAndKeepsTheWrittenLists() =
        runTest {
            awaitSkiaRuntime()
            val measurer = LineMeasurer(measurer = testTextMeasurer().let(block = ::assertNotNull))
            val node =
                text(
                    body =
                        """<text textLength="250" letter-spacing="3" text-decoration="underline">""" +
                            """<tspan x="10 20" dx="1 2" dy="3 4" rotate="5 6">éB</tspan></text>""",
                    roundTrip = true,
                )
            val runs = layoutText(node = node, measurer = measurer).chunks.single().runs
            assertEquals(expected = listOf("é", "B"), actual = runs.map { it.line.layout.layoutInput.text.text })
            assertEquals(expected = listOf(5f, 6f), actual = runs.map { it.run.rotate })
            assertEquals(expected = listOf(1f, 2f), actual = runs.map { it.run.dx })
            assertEquals(expected = listOf(3f, 4f), actual = runs.map { it.run.dy })
            assertEquals(
                expected = 250f,
                actual = runs.last().penX + runs.last().advance - runs.first().penX,
                absoluteTolerance = 0.01f,
            )
        }

    @Test
    fun positionedClustersMatchExplicitRunsForLetterSpacingDecorationsAndHits() =
        runTest {
            awaitSkiaRuntime()
            val style = """font-size="24" letter-spacing="3" text-decoration="underline overline""""
            val positioned = """<text $style x="20 150 70" y="55">éB</text>"""
            val explicit = """<text $style x="20" y="55"><tspan>é</tspan><tspan x="70">B</tspan></text>"""
            val size = IntSize(width = 160, height = 90)
            val actual =
                VektorRasterizer
                    .rasterize(
                        document = paintDocument(body = positioned),
                        size = PixelSize(width = size.width, height = size.height),
                    ).bitmap
                    .toRasterPixelMap()
            val expected =
                VektorRasterizer
                    .rasterize(
                        document = paintDocument(body = explicit),
                        size = PixelSize(width = size.width, height = size.height),
                    ).bitmap
                    .toRasterPixelMap()
            assertContentEquals(expected = expected.buffer, actual = actual.buffer)

            val actualText = text(body = positioned)
            val expectedText = text(body = explicit)
            assertEquals(expected = expectedText.localBounds, actual = actualText.localBounds)
            assertEquals(
                expected = actualText.nodeId,
                actual = listOf(element = actualText).hitTest(point = Point(x = 75f, y = 50f)),
            )
            assertNull(actual = listOf(element = actualText).hitTest(point = Point(x = 150f, y = 50f)))
        }
}

private data class GraphemeFixture(
    val text: String,
    val codePoints: Int,
)

private data class AbsolutePositions(
    val glyphs: List<String>,
    val long: List<Float?>,
    val short: List<Float?>,
)

private data class RelativePosition(
    val glyph: String,
    val dx: Float,
    val dy: Float,
    val rotate: Float?,
)

private val GRAPHEMES =
    listOf(
        GraphemeFixture(text = "😀", codePoints = 1),
        GraphemeFixture(text = "❤️", codePoints = 2),
        GraphemeFixture(text = "👍🏽", codePoints = 2),
        GraphemeFixture(text = "👨‍👩‍👧", codePoints = 5),
        GraphemeFixture(text = "🏳️‍🌈", codePoints = 4),
        GraphemeFixture(text = "🇮🇹", codePoints = 2),
        GraphemeFixture(text = "1️⃣", codePoints = 3),
        GraphemeFixture(text = "e\u0301", codePoints = 2),
        GraphemeFixture(text = "a\u0301\u0327", codePoints = 3),
        GraphemeFixture(text = "𐐀", codePoints = 1),
    )

private suspend fun paintDocument(body: String) =
    VektorParser.parse(xml = """<svg xmlns="http://www.w3.org/2000/svg" width="160" height="90">$body</svg>""").doc

private suspend fun text(
    body: String,
    roundTrip: Boolean = false,
): TextLike {
    val doc =
        VektorParser
            .parse(
                xml =
                    """<svg xmlns="http://www.w3.org/2000/svg" width="400" height="400">""" +
                        """<defs><path id="baseline" d="M0 50H400"/></defs>$body</svg>""",
            ).doc
    val input =
        if (roundTrip) {
            VektorParser.parse(xml = writeSvg(doc = doc).svg).doc
        } else {
            doc
        }
    val root =
        assertIs<Container>(
            value = VektorRasterizer.prepareSvgUnloaded(document = input).canvasTree(fit = Affine.identity()).single(),
        )
    return root.children.filterIsInstance<TextLike>().single()
}
