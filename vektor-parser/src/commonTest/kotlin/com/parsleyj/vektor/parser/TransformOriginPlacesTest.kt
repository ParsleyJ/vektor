package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Rect
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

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

    private suspend fun assertSameDrawing(
        actual: String,
        expected: String,
    ) {
        assertEquals(document(expected).drawing(), document(actual).drawing())
    }

    private suspend fun document(content: String) = VektorParser.parse("""<svg viewBox="0 0 1000 1000">$content</svg>""").doc
}
