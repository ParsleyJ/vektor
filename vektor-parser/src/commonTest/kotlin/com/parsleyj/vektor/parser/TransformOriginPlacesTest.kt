package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.hitTest
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

private const val SHAPE = """<rect width="4" height="4" transform="scale(2)" transform-origin="10 5"/>"""

/** The origin of an element is a point in the coordinates around that element, wherever its shape is used. */
class TransformOriginPlacesTest {
    @Test
    fun `a copy of a shape keeps the origin of the copy and the one of the shape`() =
        runTest {
            val copy = """href="#shape" x="3" transform="scale(4)" transform-origin="40 60""""
            assertSameDrawing(
                """<defs>${SHAPE.replace("<rect", "<rect id=\"shape\"")}</defs><use $copy/>""",
                """<g transform="matrix(4 0 0 4 -108 -180)">$SHAPE</g>""",
            )
        }

    @Test
    fun `a copy of a copy keeps every origin`() =
        runTest {
            assertSameDrawing(
                """<defs>${SHAPE.replace("<rect", "<rect id=\"shape\"")}
                    <use id="copy" href="#shape" transform="scale(2)" transform-origin="20 10"/></defs>
                    <use href="#copy" transform="scale(4)" transform-origin="40 60"/>""",
                """<g transform="matrix(4 0 0 4 -120 -180)"><g transform="matrix(2 0 0 2 -20 -10)">$SHAPE</g></g>""",
            )
        }

    @Test
    fun `mask content in bounding box units keeps its origin`() =
        runTest {
            val shape = """<rect width=".25" height=".25" transform="scale(2)" transform-origin=".5 .5"/>"""
            val masked = """<rect width="64" height="32" mask="url(#mask)"/>"""
            assertSameDrawing(
                """<mask id="mask" maskContentUnits="objectBoundingBox">$shape</mask>$masked""",
                """<mask id="mask" maskContentUnits="objectBoundingBox"><g>$shape</g></mask>$masked""",
            )
        }

    @Test
    fun `text on a path follows the origin of the path`() =
        runTest {
            val text = """<text><textPath href="#line">a</textPath></text>"""
            assertSameDrawing(
                """<defs><path id="line" d="M0 0H50" transform="scale(2)" transform-origin="10 5"/></defs>$text""",
                """<defs><path id="line" d="M0 0H50" transform="matrix(2 0 0 2 -10 -5)"/></defs>$text""",
            )
        }

    @Test
    fun `a shape that its origin moves into the visible part is drawn`() =
        runTest {
            val moved = document("""<rect width="4" height="4" transform="scale(-1)" transform-origin="450 450"/>""")
            val visible = VektorPipeline.renderTree(moved, viewport = Rect(890f, 890f, 20f, 20f))
            assertEquals(1, visible.size)
        }

    @Test
    fun `a transform of the root counts for the visible part`() =
        runTest {
            val placements =
                mapOf(
                    """transform="translate(-400 0)"""" to Rect(410f, 12f, 10f, 10f),
                    """transform="scale(-1)" transform-origin="450 450"""" to Rect(880f, 880f, 10f, 10f),
                    """transform="scale(.001)" transform-origin="0 0"""" to Rect(500f, 500f, 10f, 10f),
                )
            for (placement in placements) {
                val shape = placement.value
                val svg =
                    """<svg viewBox="0 0 1000 1000" ${placement.key}>
                        <rect x="${shape.x}" y="${shape.y}" width="10" height="10"/><rect x="9999999" width="10" height="10"/></svg>"""
                val doc = VektorParser.parse(svg).doc
                val visible = VektorPipeline.renderTree(doc, viewport = Rect(0f, 0f, 30f, 30f))
                val drawn = assertIs<Container>(visible.single(), placement.key).children
                assertEquals(listOf(shape), drawn.map { assertIs<PathLike>(it).localBounds }, placement.key)
            }
        }

    @Test
    fun `a copy with an origin is one shape and a hit finds the use`() =
        runTest {
            val doc = document("""<defs>${SHAPE.replace("<rect", "<rect id=\"shape\"")}</defs><use id="use" href="#shape"/>""")
            val tree = VektorPipeline.renderTree(doc)
            assertIs<PathLike>(assertIs<Container>(tree.single()).children.single())
            assertEquals(doc.getElementById("use")?.nodeId, tree.hitTest(Point(-9f, -4f)))
        }

    private suspend fun assertSameDrawing(
        actual: String,
        expected: String,
    ) {
        assertEquals(document(expected).drawing(), document(actual).drawing())
    }

    private suspend fun document(content: String) = VektorParser.parse("""<svg viewBox="0 0 1000 1000">$content</svg>""").doc
}
