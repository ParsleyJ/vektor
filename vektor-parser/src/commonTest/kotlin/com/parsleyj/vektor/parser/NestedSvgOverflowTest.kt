package com.parsleyj.vektor.parser

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.model.NestedSvgViewport
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.style.Overflow
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.writeSvg
import com.parsleyj.vektor.parser.internal.domain.NodeCascadeUpdate
import com.parsleyj.vektor.parser.internal.domain.applyCascadeUpdates
import com.parsleyj.vektor.parser.internal.domain.clippedToViewport
import com.parsleyj.vektor.viewportG
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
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
            for (xml in listOf("hidden", "scroll").flatMap(::allSpellings)) {
                assertTrue(isClipped(parse(xml)), xml)
            }
            for (xml in listOf("visible", "auto").flatMap(::allSpellings)) {
                assertFalse(isClipped(parse(xml)), xml)
            }
        }

    @Test
    fun `the cascade order decides between an attribute and a rule and an inline style`() =
        runTest {
            val rule = { value: String -> "<style>.v{overflow:$value}</style>" }

            assertTrue(isClipped(parse(rule("hidden") + nested("""class="v" overflow="visible""""))), "rule over attribute")
            assertFalse(isClipped(parse(rule("visible") + nested("""class="v" overflow="hidden""""))), "rule over attribute")
            assertTrue(isClipped(parse(rule("visible") + nested("""class="v" style="overflow:hidden""""))), "inline over rule")
            assertFalse(isClipped(parse(rule("hidden") + nested("""class="v" style="overflow:visible""""))), "inline over rule")
        }

    @Test
    fun `a rule does not clip a nested svg without an authored size`() =
        runTest {
            val doc = parse("""<style>.v{overflow:hidden}</style><svg id="n" class="v" overflow="visible" viewBox="0 0 9 9"/>""")

            assertFalse(isClipped(doc))
        }

    @Test
    fun `a rule reaches a nested svg inside another one and leaves their content alone`() =
        runTest {
            val doc =
                parse(
                    """<style>svg.v{overflow:visible} rect{fill:red}</style>""" +
                        """<svg id="outer" class="v" width="50" height="50">${nested("""class="v"""")}</svg>""",
                )
            val attributes =
                parse(
                    """<svg id="outer" class="v" overflow="visible" width="50" height="50">""" +
                        nested("""class="v" overflow="visible"""").replace("<rect", """<rect fill="red"""") + "</svg>",
                )

            assertFalse(isClipped(doc, "outer"))
            assertFalse(isClipped(doc))
            assertEquals(writeSvg(attributes).svg, writeSvg(doc).svg)
        }

    @Test
    fun `a rule on many nested svgs indexes the document once`() {
        val few = walksOverRoot(nestedCount = 2)
        val many = walksOverRoot(nestedCount = 40)

        assertTrue(few > 0, "indexing the document walks the children of its root")
        assertEquals(few, many, "walks over the whole document for 2 and for 40 changed nested svgs")
    }

    @Test
    fun `writing the document keeps the clip`() =
        runTest {
            for (value in listOf("visible", "auto", "hidden", "scroll")) {
                for (xml in allSpellings(value) + (nested("""class="v" overflow="visible"""") + "<style>.v{overflow:$value}</style>")) {
                    val doc = parse(xml)
                    val written = writeSvg(doc)
                    val again = VektorParser.parse(written.svg).doc

                    assertEquals(emptyList(), written.issues, "issues writing $xml")
                    assertEquals(isClipped(doc), isClipped(again), "clip after writing $xml")
                    assertEquals(written.svg, writeSvg(again).svg, "second writing of $xml")
                }
            }
        }
}

/** The same nested `<svg>` with `overflow` given by attribute, inline style, class, id and element rule. */
private fun allSpellings(value: String): List<String> =
    listOf(
        nested("""overflow="$value""""),
        nested("""style="overflow:$value""""),
        "<style>.v{overflow:$value}</style>" + nested("""class="v""""),
        "<style>#n{overflow:$value}</style>" + nested(""),
        "<style>svg svg{overflow:$value}</style>" + nested(""),
    )

private fun nested(attributes: String): String = """<svg id="n" width="20" height="20" $attributes><rect width="60" height="60"/></svg>"""

private suspend fun parse(body: String): SvgDocument = VektorParser.parse("""<svg viewBox="0 0 200 100">$body</svg>""").doc

/**
 * How often applying `overflow:visible` to [nestedCount] nested `<svg>` elements walks over the children of
 * the root: once for each time the whole document is indexed or rewritten.
 */
private fun walksOverRoot(nestedCount: Int): Int {
    var walks = 0
    val nested = List(nestedCount) { clippedNestedSvg() }
    val root = Build.svg(viewBox = null, children = WalkCountingList(nested.toPersistentList<SvgNode>()) { walks++ })
    val visible = nested.map { node -> NodeCascadeUpdate.StyleChange(node.nodeId, Style(overflow = Overflow.VISIBLE)) }
    val changed = Build.document(applyCascadeUpdates(root, visible))
    for (node in nested) {
        assertNull(assertIs<SvgG>(assertIs<SvgG>(changed.findById(node.nodeId)).children.single()).style.clipPath)
    }
    return walks
}

private fun clippedNestedSvg(): SvgG {
    val viewport = NestedSvgViewport(Size(20f, 20f), viewBox = null, PreserveAspectRatio(), sizeAuthored = true)
    val content = Build.g(persistentListOf(Build.rect(0f, 0f, 60f, 60f)))
    return Build.viewportG(persistentListOf(clippedToViewport(content, viewport, overflow = null)), viewport)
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
    ): PersistentList<SvgNode> = WalkCountingList(items.set(index, element), onWalk)
}

/** Whether the content of the nested `<svg>` with [id] sits behind its viewport clip. */
private fun isClipped(
    doc: SvgDocument,
    id: String = "n",
): Boolean {
    val content = assertIs<SvgG>(assertIs<SvgG>(doc.getElementById(id)).children.single())
    return content.style.clipPath != null
}
