package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.page
import com.parsleyj.vektor.document.model.pages
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.document.style.Overflow
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.write.writeSvg
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Page lookup and re-rooting for nested `<svg data-page>` (ADR-0028). */
class SvgPagesTest {
    private val template =
        """<svg viewBox="0 0 1000 500">
            <defs><linearGradient id="grad"><stop offset="0" stop-color="red"/></linearGradient></defs>
            <svg data-page="cover" id="p-cover" x="0" y="0" width="400" height="300" viewBox="0 0 40 30">
                <rect width="40" height="30" fill="url(#grad)"/>
            </svg>
            <svg x="500" y="0" width="200" height="100"><rect width="10" height="10"/></svg>
            <g data-page="not-a-page"/>
            <svg data-page="back" id="p-back" x="500" y="200" width="300" height="200" overflow="visible">
                <circle r="5"/>
            </svg>
        </svg>"""

    private val twoClippedPages =
        """<svg viewBox="0 0 100 100">
            <svg data-page="p1" id="p1" width="10" height="10"><rect width="50" height="50"/></svg>
            <svg data-page="p2" id="p2" width="20" height="20"><rect width="50" height="50"/></svg>
        </svg>"""

    @Test
    fun `edited viewport writes as nested svg without warnings`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml = """<svg viewBox="0 0 400 300"><svg id="frame" width="100" height="50" viewBox="0 0 20 10"><rect width="30" height="20"/></svg></svg>""",
                    ).doc
            val node = assertIs<SvgG>(value = doc.getElementById(svgId = "frame"))
            val frame = node.viewport.let(block = ::assertNotNull)
            val edited =
                doc.set(
                    id = node.nodeId,
                    attr = SvgG.Viewport,
                    value = frame.copy(size = Size(width = 300f, height = 200f)),
                )
            val written = writeSvg(doc = edited)

            assertTrue(actual = written.issues.isEmpty(), message = written.issues.toString())
            assertTrue(actual = "<svg id=\"frame\"" in written.svg, message = written.svg)
            assertTrue(actual = "width=\"300\"" in written.svg, message = written.svg)
            assertTrue(actual = "height=\"200\"" in written.svg, message = written.svg)
            assertTrue(actual = "viewBox=\"0 0 20 10\"" in written.svg, message = written.svg)
        }

    @Test
    fun `pages lists data-page nested svgs in document order`() =
        runTest {
            val pages = VektorParser.parse(xml = template).doc.pages
            assertEquals(expected = listOf("cover", "back"), actual = pages.map { it.name })
            assertEquals(expected = listOf(0, 1), actual = pages.map { it.index })
            assertEquals(expected = listOf("p-cover", "p-back"), actual = pages.map { it.id })
            assertEquals(
                expected = Size(width = 300f, height = 200f),
                actual = pages[1].node.viewport?.size,
                message = "unclipped page still records its viewport",
            )
        }

    @Test
    fun `ordinary nested svg records its viewport but is not a page`() =
        runTest {
            val doc = VektorParser.parse(xml = template).doc
            val plain = assertIs<SvgG>(value = doc.root.children[2])
            assertEquals(expected = Size(width = 200f, height = 100f), actual = plain.viewport?.size)
            assertNull(actual = plain.data["page"])
            assertTrue(actual = doc.pages.none { it.node == plain })
        }

    @Test
    fun `page by index name and id re-roots on the page viewport`() =
        runTest {
            val doc = VektorParser.parse(xml = template).doc
            val byIndex = doc.page(index = 0)
            assertEquals(expected = Rect(x = 0f, y = 0f, width = 400f, height = 300f), actual = byIndex.root.viewBox)
            val pageNode = assertIs<SvgG>(value = byIndex.root.children[0])
            assertEquals(
                expected = Affine.identity(),
                actual = pageNode.transform,
                message = "page position is dropped",
            )
            assertEquals(expected = "cover", actual = pageNode.data["page"])
            assertEquals(
                expected = Rect(x = 0f, y = 0f, width = 300f, height = 200f),
                actual = doc.page(key = "back").root.viewBox,
            )
            assertEquals(
                expected = Rect(x = 0f, y = 0f, width = 300f, height = 200f),
                actual = doc.page(key = "p-back").root.viewBox,
            )
        }

    @Test
    fun `page document keeps outside defs reachable but not painted`() =
        runTest {
            val pageDoc = VektorParser.parse(xml = template).doc.page(key = "cover")
            assertIs<SvgDefs>(value = pageDoc.root.children[1], message = "rest of the document moves under defs")
            assertNotNull(actual = pageDoc.getElementById(svgId = "grad"))
            assertEquals(
                expected = listOf(element = "cover"),
                actual =
                    pageDoc.pages.map {
                        it.name
                    },
                message = "pages moved under defs are not pages",
            )
        }

    @Test
    fun `unknown page throws naming the available pages`() =
        runTest {
            val doc = VektorParser.parse(xml = template).doc
            val byKey = assertFailsWith<IllegalArgumentException> { doc.page(key = "nope") }
            assertTrue(actual = byKey.message.orEmpty().contains(other = "cover"))
            assertFailsWith<IllegalArgumentException> { doc.page(index = 2) }
            assertFailsWith<IllegalArgumentException> { doc.page(index = -1) }
        }

    @Test
    fun `document without pages has none`() =
        runTest {
            assertTrue(
                actual =
                    VektorParser
                        .parse(xml = """<svg viewBox="0 0 10 10"><svg width="5" height="5"/></svg>""")
                        .doc.pages
                        .isEmpty(),
            )
        }

    @Test
    fun `data-page value wins over another page id`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml = """<svg viewBox="0 0 10 10">
                        <svg data-page="a" id="b" width="1" height="1"/>
                        <svg data-page="b" width="2" height="2"/>
                    </svg>""",
                    ).doc
            assertEquals(
                expected = Rect(x = 0f, y = 0f, width = 2f, height = 2f),
                actual = doc.page(key = "b").root.viewBox,
            )
        }

    @Test
    fun `data-page inside defs or symbol is not a page`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml = """<svg viewBox="0 0 10 10">
                        <defs><svg data-page="d" width="1" height="1"/></defs>
                        <symbol id="s"><svg data-page="s" width="1" height="1"/></symbol>
                        <g><svg data-page="real" width="1" height="1"/></g>
                    </svg>""",
                    ).doc
            assertEquals(expected = listOf(element = "real"), actual = doc.pages.map { it.name })
        }

    @Test
    fun `pages survive a write and parse round trip`() =
        runTest {
            val first = VektorParser.parse(xml = template).doc
            val written = writeSvg(doc = first)
            assertTrue(actual = written.issues.isEmpty(), message = "issues: ${written.issues}")
            val second = VektorParser.parse(xml = written.svg).doc
            assertEquals(expected = first.structure(), actual = second.structure())
            assertEquals(
                expected = first.pages.map { Triple(first = it.index, second = it.name, third = it.id) },
                actual = second.pages.map { Triple(first = it.index, second = it.name, third = it.id) },
            )
            assertEquals(
                expected = first.pages.map { it.node.viewport },
                actual = second.pages.map { it.node.viewport },
            )
        }

    @Test
    fun `edited frame is written as svg without affecting the sibling page`() =
        runTest {
            val doc = VektorParser.parse(xml = twoClippedPages).doc
            val page = assertIs<SvgG>(value = doc.getElementById(svgId = "p1"))
            val frame = page.viewport.let(block = ::assertNotNull)
            val edited =
                doc.set(
                    id = page.nodeId,
                    attr = SvgG.Viewport,
                    value = frame.copy(size = Size(width = 5f, height = 10f)),
                )
            val written = writeSvg(doc = edited)
            assertTrue(actual = written.issues.isEmpty(), message = "issues: ${written.issues}")
            assertTrue(actual = "<svg id=\"p1\"" in written.svg, message = written.svg)
            val reparsed = VektorParser.parse(xml = written.svg).doc
            assertEquals(
                expected = Size(width = 5f, height = 10f),
                actual = assertIs<SvgG>(value = reparsed.getElementById(svgId = "p1")).viewport?.size,
            )
            assertEquals(
                expected = Size(width = 20f, height = 20f),
                actual = assertIs<SvgG>(value = reparsed.getElementById(svgId = "p2")).viewport?.size,
            )
        }

    @Test
    fun `overflow edit on a nested svg is written without warning`() =
        runTest {
            val doc = VektorParser.parse(xml = twoClippedPages).doc
            val p2 = assertIs<SvgG>(value = doc.getElementById(svgId = "p2"))
            val edited =
                doc.set(
                    id = p2.nodeId,
                    attr = Attributes.Style,
                    value = p2.style.copy(overflow = Overflow.VISIBLE),
                )
            val written = writeSvg(doc = edited)
            assertTrue(actual = written.issues.isEmpty(), message = "issues: ${written.issues}")
            assertTrue(actual = "<svg id=\"p2\"" in written.svg, message = written.svg)
            val reparsed = VektorParser.parse(xml = written.svg).doc
            assertEquals(
                expected = Overflow.VISIBLE,
                actual = assertIs<SvgG>(value = reparsed.getElementById(svgId = "p2")).style.overflow,
            )
        }
}
