package com.parsleyj.vektor.parser

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.anyNode
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.replace
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PatternTemplateInheritanceTest {
    /** @covers SVG11.13.3.11 */
    @Test
    fun authoredElementsBlockTileInheritanceEvenWhenNonePaint() =
        runTest {
            val cases =
                listOf(
                    CONDITIONAL_RECT,
                    "<title>Tile title</title>",
                    "<desc>Tile description</desc>",
                    "<metadata/>",
                    "<style>pattern > g { fill: blue }</style>",
                    "<unknown/>",
                    """<animate attributeName="x" from="0" to="1" dur="1s"/>""",
                )
            val inheritsBase = cases.filter { paints(projectedPattern(parsePatternTile(it).doc).tile) }
            assertEquals(emptyList(), inheritsBase, "These authored elements should block tile inheritance")
            for (children in cases) {
                assertTrue(parsedPattern(parsePatternTile(children).doc).tile.isNotEmpty(), children)
            }
        }

    /** @covers SVG11.13.3.11 */
    @Test
    fun emptyPatternAndTextAndCommentsInheritTheBaseTile() =
        runTest {
            for (children in listOf("", "text", "<!-- just a comment -->", "text<!-- with a comment -->")) {
                val doc = parsePatternTile(children).doc
                assertTrue(parsedPattern(doc).tile.isEmpty(), children)
                val tileRect = assertIs<PathLike>(projectedPattern(doc).tile.single(), children)
                assertEquals(RED, assertIs<ResolvedPaint.Solid>(tileRect.fill).color, children)
                assertEquals(Affine.scale(10f, 12f), tileRect.ctm, children)
            }
        }

    /** @covers SVG11.13.3.11 */
    @Test
    fun conditionalTileKeepsItsOwnChildOrAnEmptyGroupAndInheritsGeometryThroughTheChain() =
        runTest {
            val matching = parsePatternTile(CONDITIONAL_RECT, systemLanguages = listOf("fr"))
            assertIs<SvgRect>(parsedPattern(matching.doc).tile.single())
            val visible = assertIs<PathLike>(projectedPattern(matching.doc).tile.single())
            assertEquals(BLUE, assertIs<ResolvedPaint.Solid>(visible.fill).color)
            assertEquals(Affine.scale(10f, 12f), visible.ctm)

            val excluded = parsePatternTile(CONDITIONAL_RECT)
            assertTrue(excluded.issues.isEmpty(), excluded.issues.toString())
            val issues = mutableListOf<SvgIssue>()
            val empty = projectedPattern(excluded.doc, onIssue = issues::add)
            assertFalse(paints(empty.tile))
            assertTrue(issues.isEmpty(), issues.toString())
            assertEquals(Rect(2f, 3f, 4f, 5f), empty.tileRect)
            assertEquals(Affine.identity(), empty.transform)
            assertEmptyGroup(parsedPattern(excluded.doc))
        }

    @Test
    fun droppedChildrenProduceAnUnstyledAnonymousGroup() =
        runTest {
            for (children in listOf("<unknown/>", "<style>pattern > g { fill: blue }</style>")) {
                assertEmptyGroup(parsedPattern(parsePatternTile(children).doc))
            }
        }

    /** @covers SVG11.13.3.11 */
    @Test
    fun replacingTheTileWithAnEmptyListRestoresInheritance() =
        runTest {
            val doc = parsePatternTile(CONDITIONAL_RECT).doc
            val original = parsedPattern(doc)
            assertEmptyGroup(original)
            val edited = doc.replace(original.nodeId, Build.pattern(id = original.id, href = original.href))
            val inherited = assertIs<PathLike>(projectedPattern(edited).tile.single())
            assertEquals(RED, assertIs<ResolvedPaint.Solid>(inherited.fill).color)
        }
}

private const val CONDITIONAL_RECT = """<rect width="1" height="1" fill="blue" systemLanguage="fr"/>"""
private val RED = Color.Resolved(1f, 0f, 0f, 1f)
private val BLUE = Color.Resolved(0f, 0f, 1f, 1f)

private suspend fun parsePatternTile(
    children: String,
    systemLanguages: List<String> = listOf("en"),
): ParseResult =
    VektorParser.parse(
        """
        <svg viewBox="0 0 20 20">
          <defs>
            <pattern id="base" x="2" y="3" width="4" height="5"
                     patternUnits="userSpaceOnUse" patternContentUnits="objectBoundingBox">
              <rect width="1" height="1" fill="red"/>
            </pattern>
            <pattern id="p" href="#base">$children</pattern>
            <pattern id="alias" href="#p"/>
          </defs>
          <rect x="3" y="4" width="10" height="12" fill="url(#alias)"/>
        </svg>
        """.trimIndent(),
        systemLanguages = systemLanguages,
    )

private fun parsedPattern(doc: SvgDocument): SvgPattern = assertIs<SvgPattern>(doc.getElementById("p"))

private fun assertEmptyGroup(pattern: SvgPattern) {
    val group = assertIs<SvgG>(assertNotNull(pattern.tile.singleOrNull()))
    assertTrue(group.children.isEmpty())
    assertNull(group.id)
    assertNull(group.href)
    assertTrue(group.data.isEmpty())
    assertEquals(Style(), group.style)
}

private fun projectedPattern(
    doc: SvgDocument,
    onIssue: (SvgIssue) -> Unit = {},
): ResolvedPaint.Pattern {
    val root = assertIs<Container>(VektorPipeline.renderTree(doc, onIssue = onIssue).single())
    val shape = assertIs<PathLike>(root.children.single())
    return assertIs<ResolvedPaint.Pattern>(shape.fill)
}

/** Whether [tile] holds more than empty groups. */
private fun paints(tile: List<Renderable>): Boolean =
    tile.anyNode { node ->
        when (node) {
            is PathLike,
            is ImageLike,
            is TextLike,
            -> true

            is Container,
            is SlotMarker,
            -> false
        }
    }
