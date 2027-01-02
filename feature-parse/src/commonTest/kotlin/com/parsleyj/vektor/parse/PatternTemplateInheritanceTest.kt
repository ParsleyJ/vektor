package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.replace
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.anyNode
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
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
            val inheritsBase =
                cases.filter {
                    paints(
                        tile = projectedPattern(doc = parsePatternTile(children = it).doc).tile,
                    )
                }
            assertEquals(
                expected = emptyList(),
                actual = inheritsBase,
                message = "These authored elements should block tile inheritance",
            )
            for (children in cases) {
                assertTrue(
                    actual = parsedPattern(doc = parsePatternTile(children = children).doc).tile.isNotEmpty(),
                    message = children,
                )
            }
        }

    /** @covers SVG11.13.3.11 */
    @Test
    fun emptyPatternAndTextAndCommentsInheritTheBaseTile() =
        runTest {
            for (children in listOf("", "text", "<!-- just a comment -->", "text<!-- with a comment -->")) {
                val doc = parsePatternTile(children = children).doc
                assertTrue(actual = parsedPattern(doc = doc).tile.isEmpty(), message = children)
                val tileRect = assertIs<PathLike>(value = projectedPattern(doc = doc).tile.single(), message = children)
                assertEquals(
                    expected = RED,
                    actual = assertIs<ResolvedPaint.Solid>(value = tileRect.fill).color,
                    message = children,
                )
                assertEquals(expected = Affine.scale(sx = 10f, sy = 12f), actual = tileRect.ctm, message = children)
            }
        }

    /** @covers SVG11.13.3.11 */
    @Test
    fun conditionalTileKeepsItsOwnChildOrAnEmptyGroupAndInheritsGeometryThroughTheChain() =
        runTest {
            val matching = parsePatternTile(children = CONDITIONAL_RECT, systemLanguages = listOf(element = "fr"))
            assertIs<SvgRect>(value = parsedPattern(doc = matching.doc).tile.single())
            val visible = assertIs<PathLike>(value = projectedPattern(doc = matching.doc).tile.single())
            assertEquals(expected = BLUE, actual = assertIs<ResolvedPaint.Solid>(value = visible.fill).color)
            assertEquals(expected = Affine.scale(sx = 10f, sy = 12f), actual = visible.ctm)

            val excluded = parsePatternTile(children = CONDITIONAL_RECT)
            assertTrue(actual = excluded.issues.isEmpty(), message = excluded.issues.toString())
            val issues = mutableListOf<SvgIssue>()
            val empty = projectedPattern(doc = excluded.doc, onIssue = issues::add)
            assertFalse(actual = paints(tile = empty.tile))
            assertTrue(actual = issues.isEmpty(), message = issues.toString())
            assertEquals(expected = Rect(x = 2f, y = 3f, width = 4f, height = 5f), actual = empty.tileRect)
            assertEquals(expected = Affine.identity(), actual = empty.transform)
            assertEmptyGroup(pattern = parsedPattern(doc = excluded.doc))
        }

    @Test
    fun droppedChildrenProduceAnUnstyledAnonymousGroup() =
        runTest {
            for (children in listOf("<unknown/>", "<style>pattern > g { fill: blue }</style>")) {
                assertEmptyGroup(pattern = parsedPattern(doc = parsePatternTile(children = children).doc))
            }
        }

    /** @covers SVG11.13.3.11 */
    @Test
    fun replacingTheTileWithAnEmptyListRestoresInheritance() =
        runTest {
            val doc = parsePatternTile(children = CONDITIONAL_RECT).doc
            val original = parsedPattern(doc = doc)
            assertEmptyGroup(pattern = original)
            val edited =
                doc.replace(
                    nodeId = original.nodeId,
                    new = Build.pattern(id = original.id, href = original.href),
                )
            val inherited = assertIs<PathLike>(value = projectedPattern(doc = edited).tile.single())
            assertEquals(expected = RED, actual = assertIs<ResolvedPaint.Solid>(value = inherited.fill).color)
        }
}

private const val CONDITIONAL_RECT = """<rect width="1" height="1" fill="blue" systemLanguage="fr"/>"""
private val RED = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)
private val BLUE = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f)

private suspend fun parsePatternTile(
    children: String,
    systemLanguages: List<String> = listOf(element = "en"),
): ParseResult =
    VektorParser.parse(
        xml =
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

private fun parsedPattern(doc: SvgDocument): SvgPattern = assertIs<SvgPattern>(value = doc.getElementById(svgId = "p"))

private fun assertEmptyGroup(pattern: SvgPattern) {
    val group = assertIs<SvgG>(value = assertNotNull(actual = pattern.tile.singleOrNull()))
    assertTrue(actual = group.children.isEmpty())
    assertNull(actual = group.id)
    assertNull(actual = group.href)
    assertTrue(actual = group.data.isEmpty())
    assertEquals(expected = Style(), actual = group.style)
}

private fun projectedPattern(
    doc: SvgDocument,
    onIssue: (SvgIssue) -> Unit = {},
): ResolvedPaint.Pattern {
    val root =
        assertIs<Container>(value = ProjectAssembly.pipeline().renderTree(document = doc, onIssue = onIssue).single())
    val shape = assertIs<PathLike>(value = root.children.single())
    return assertIs<ResolvedPaint.Pattern>(value = shape.fill)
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
