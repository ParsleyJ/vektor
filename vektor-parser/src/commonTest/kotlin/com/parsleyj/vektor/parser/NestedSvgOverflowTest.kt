package com.parsleyj.vektor.parser

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.model.NestedSvgViewport
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.style.Overflow
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.core.writeSvg
import com.parsleyj.vektor.parser.internal.domain.NodeCascadeUpdate
import com.parsleyj.vektor.parser.internal.domain.applyCascadeUpdates
import com.parsleyj.vektor.document.viewportG
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * `overflow` on a nested `<svg>` counts wherever it is written: the viewport
 * clip follows the cascaded value, and survives writing the document.
 */
class NestedSvgOverflowTest {
    /** @covers SVG11.14.3.04, SVG11.14.3.05 */
    @Test
    fun `every way to write overflow decides the viewport clip`() =
        runTest {
            for (xml in listOf("hidden", "scroll").flatMap(transform = ::allSpellings)) {
                assertTrue(actual = isClipped(doc = parse(body = xml)), message = xml)
            }
            for (xml in listOf("visible", "auto").flatMap(transform = ::allSpellings)) {
                assertFalse(actual = isClipped(doc = parse(body = xml)), message = xml)
            }
        }

    @Test
    fun `the cascade order decides between an attribute and a rule and an inline style`() =
        runTest {
            val rule = { value: String -> "<style>.v{overflow:$value}</style>" }

            assertTrue(
                actual =
                    isClipped(
                        doc =
                            parse(
                                body =
                                    rule("hidden") + nested(attributes = """class="v" overflow="visible""""),
                            ),
                    ),
                message = "rule over attribute",
            )
            assertFalse(
                actual =
                    isClipped(
                        doc =
                            parse(
                                body =
                                    rule("visible") + nested(attributes = """class="v" overflow="hidden""""),
                            ),
                    ),
                message = "rule over attribute",
            )
            assertTrue(
                actual =
                    isClipped(
                        doc =
                            parse(
                                body =
                                    rule("visible") + nested(attributes = """class="v" style="overflow:hidden""""),
                            ),
                    ),
                message = "inline over rule",
            )
            assertFalse(
                actual =
                    isClipped(
                        doc =
                            parse(
                                body =
                                    rule("hidden") + nested(attributes = """class="v" style="overflow:visible""""),
                            ),
                    ),
                message = "inline over rule",
            )
        }

    @Test
    fun `a rule does not clip a nested svg without an authored size`() =
        runTest {
            val doc =
                parse(
                    body = """<style>.v{overflow:hidden}</style><svg id="n" class="v" overflow="visible" viewBox="0 0 9 9"/>""",
                )

            assertFalse(actual = isClipped(doc = doc))
        }

    @Test
    fun `a rule reaches a nested svg inside another one and leaves their content alone`() =
        runTest {
            val doc =
                parse(
                    body =
                        """<style>svg.v{overflow:visible} rect{fill:red}</style>""" +
                            """<svg id="outer" class="v" width="50" height="50">${nested(
                                attributes = """class="v"""",
                            )}</svg>""",
                )
            val attributes =
                parse(
                    body =
                        """<svg id="outer" class="v" overflow="visible" width="50" height="50">""" +
                            nested(
                                attributes = """class="v" overflow="visible"""",
                            ).replace(oldValue = "<rect", newValue = """<rect fill="red"""") +
                            "</svg>",
                )

            assertFalse(actual = isClipped(doc = doc, id = "outer"))
            assertFalse(actual = isClipped(doc = doc))
            assertEquals(expected = writeSvg(doc = attributes).svg, actual = writeSvg(doc = doc).svg)
        }

    @Test
    fun `a rule on many nested svgs indexes the document once`() {
        val few = walksOverRoot(nestedCount = 2)
        val many = walksOverRoot(nestedCount = 40)

        assertTrue(actual = few > 0, message = "indexing the document walks the children of its root")
        assertEquals(
            expected = few,
            actual = many,
            message = "walks over the whole document for 2 and for 40 changed nested svgs",
        )
    }

    @Test
    fun `writing the document keeps the clip`() =
        runTest {
            for (value in listOf("visible", "auto", "hidden", "scroll")) {
                for (xml in allSpellings(value = value) +
                    (nested(attributes = """class="v" overflow="visible"""") + "<style>.v{overflow:$value}</style>")) {
                    val doc = parse(body = xml)
                    val written = writeSvg(doc = doc)
                    val again = VektorParser.parse(xml = written.svg).doc

                    assertEquals(expected = emptyList(), actual = written.issues, message = "issues writing $xml")
                    assertEquals(
                        expected = isClipped(doc = doc),
                        actual = isClipped(doc = again),
                        message = "clip after writing $xml",
                    )
                    assertEquals(
                        expected = written.svg,
                        actual = writeSvg(doc = again).svg,
                        message = "second writing of $xml",
                    )
                }
            }
        }
}

/** The same nested `<svg>` with `overflow` given by attribute, inline style, class, id and element rule. */
private fun allSpellings(value: String): List<String> =
    listOf(
        nested(attributes = """overflow="$value""""),
        nested(attributes = """style="overflow:$value""""),
        "<style>.v{overflow:$value}</style>" + nested(attributes = """class="v""""),
        "<style>#n{overflow:$value}</style>" + nested(attributes = ""),
        "<style>svg svg{overflow:$value}</style>" + nested(attributes = ""),
    )

private fun nested(attributes: String): String =
    """<svg id="n" width="20" height="20" $attributes><rect width="60" height="60"/></svg>"""

private suspend fun parse(body: String): SvgDocument =
    VektorParser.parse(xml = """<svg viewBox="0 0 200 100">$body</svg>""").doc

/**
 * How often applying `overflow:visible` to [nestedCount] nested `<svg>` elements walks over the children of
 * the root: once for each time the whole document is indexed or rewritten.
 */
private fun walksOverRoot(nestedCount: Int): Int {
    var walks = 0
    val nested = List(size = nestedCount) { clippedNestedSvg() }
    val root =
        Build.svg(
            viewBox = null,
            children =
                WalkCountingList(items = nested.toPersistentList<SvgNode>()) {
                    walks++
                },
        )
    val visible =
        nested.map { node ->
            NodeCascadeUpdate.StyleChange(nodeId = node.nodeId, style = Style(overflow = Overflow.VISIBLE))
        }
    val changed = Build.document(root = applyCascadeUpdates(root = root, updates = visible))
    for (node in nested) {
        assertEquals(
            expected = Overflow.VISIBLE,
            actual = assertIs<SvgG>(value = changed.findById(id = node.nodeId)).style.overflow,
        )
    }
    return walks
}

private fun clippedNestedSvg(): SvgG {
    val viewport =
        NestedSvgViewport(
            size = Size(width = 20f, height = 20f),
            viewBox = null,
            preserveAspectRatio = PreserveAspectRatio(),
            sizeAuthored = true,
        )
    return Build.viewportG(
        children = persistentListOf(Build.rect(x = 0f, y = 0f, width = 60f, height = 60f)),
        viewport = viewport,
    )
}

/** [items], also after a child is replaced, calling [onWalk] each time somebody walks over all of them. */
private class WalkCountingList(
    private val items: PersistentList<SvgNode>,
    private val onWalk: () -> Unit,
) : PersistentList<SvgNode> by items {
    override fun iterator(): Iterator<SvgNode> {
        onWalk()
        return items.iterator()
    }

    override fun set(
        index: Int,
        element: SvgNode,
    ): PersistentList<SvgNode> = WalkCountingList(items = items.set(index = index, element = element), onWalk = onWalk)
}

/** Whether the content of the nested `<svg>` with [id] sits behind its viewport clip. */
private fun isClipped(
    doc: SvgDocument,
    id: String = "n",
): Boolean {
    val node = assertIs<SvgG>(value = doc.getElementById(svgId = id))
    val frame = node.viewport ?: return false
    return frame.sizeAuthored && node.style.overflow != Overflow.VISIBLE && node.style.overflow != Overflow.AUTO
}
