package com.parsleyj.vektor.render

import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.render.internal.outbound.LineMeasurer
import com.parsleyj.vektor.render.internal.outbound.TextChunk
import com.parsleyj.vektor.render.internal.outbound.TextLayout
import com.parsleyj.vektor.render.internal.outbound.VerticalPlacedGlyph
import com.parsleyj.vektor.render.internal.outbound.layoutText
import com.parsleyj.vektor.render.internal.outbound.layoutVerticalText
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

private const val TOLERANCE = 0.01f

/** Which letters `text-anchor` and `textLength` move together. */
class TextLineStartTest {
    @Test
    fun aYAloneBeginsALineOfItsOwn() =
        runTest {
            val layout =
                layout(body = """<text x="200" y="20" text-anchor="middle">abcd<tspan y="40">efgh</tspan>ij</text>""")
            assertEquals(expected = 2, actual = layout.chunks.size)
            val first = layout.chunks[0]
            val second = layout.chunks[1]
            assertEquals(expected = 200f, actual = first.runs.first().penX, absoluteTolerance = TOLERANCE)
            assertEquals(
                expected = 200f + first.width(),
                actual = second.runs.first().penX,
                absoluteTolerance = TOLERANCE,
            )
            assertEquals(
                expected = listOf(-first.width() / 2f, -second.width() / 2f),
                actual =
                    layout.chunks.map {
                        it.anchorShift
                    },
            )
        }

    @Test
    fun eachYOfAListBeginsALine() =
        runTest {
            val layout = layout(body = """<text x="200" y="20 20 40" text-anchor="end">abcd</text>""")
            assertEquals(
                expected = listOf("a", "b", "cd"),
                actual =
                    layout.chunks.map { chunk ->
                        chunk.runs.joinToString(separator = "") { it.run.content }
                    },
            )
        }

    @Test
    fun aRelativeMoveBeginsNone() =
        runTest {
            assertEquals(
                expected = 1,
                actual =
                    layout(
                        body = """<text x="200" y="20" text-anchor="end">abcd<tspan dy="20">efgh</tspan></text>""",
                    ).chunks.size,
            )
        }

    @Test
    fun anXAloneBeginsAVerticalLineOfItsOwn() =
        runTest {
            val node =
                text(
                    body = """<text x="20" y="200" writing-mode="vertical-rl" text-anchor="middle">ab<tspan x="60">cd</tspan></text>""",
                )
            assertEquals(
                expected = listOf("ab", "cd"),
                actual =
                    layoutVerticalText(node = node, measurer = measurer()).map { chunk ->
                        chunk.glyphs.joinToString(separator = "") { it.text() }
                    },
            )
        }

    /** @covers SVG11.10.5.05 */
    @Test
    fun aTextLengthInTheMiddleOfATextStretchesItsOwnLetters() =
        runTest {
            for (adjust in listOf("spacing", "spacingAndGlyphs")) {
                val stretched =
                    layout(
                        body = """<text x="10">ab<tspan textLength="100" lengthAdjust="$adjust">cd</tspan>ef</text>""",
                    )
                val plain = layout(body = """<text x="10">ab<tspan>cd</tspan>ef</text>""")
                assertEquals(
                    expected = plain.startOf(letter = 'c'),
                    actual = stretched.startOf(letter = 'c'),
                    absoluteTolerance = 1f,
                    message = "$adjust: the start",
                )
                assertEquals(
                    expected = stretched.startOf(letter = 'c') + 100f,
                    actual = stretched.startOf(letter = 'e'),
                    absoluteTolerance = TOLERANCE,
                    message = "$adjust: what follows",
                )
            }
        }
}

private fun TextChunk.width(): Float = runs.last().penX + runs.last().advance - runs.first().penX

private fun VerticalPlacedGlyph.text(): String = line.layout.layoutInput.text.text

private fun TextLayout.startOf(letter: Char): Float =
    chunks
        .flatMap { it.runs }
        .first { it.run.content.startsWith(char = letter) }
        .penX

private suspend fun measurer(): LineMeasurer {
    awaitSkiaRuntime()
    return LineMeasurer(measurer = testTextMeasurer().let(block = ::assertNotNull))
}

private suspend fun layout(body: String): TextLayout = layoutText(node = text(body = body), measurer = measurer())

private suspend fun text(body: String): TextLike {
    val doc =
        VektorParser
            .parse(
                xml = """<svg xmlns="http://www.w3.org/2000/svg" width="400" height="400">$body</svg>""",
            ).doc
    val root =
        assertIs<Container>(
            value = VektorRasterizer.prepareSvgUnloaded(document = doc).canvasTree(fit = Affine.identity()).single(),
        )
    return root.children.filterIsInstance<TextLike>().single()
}
