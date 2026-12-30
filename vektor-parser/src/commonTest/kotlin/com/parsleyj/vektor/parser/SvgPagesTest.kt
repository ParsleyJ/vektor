package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.page
import com.parsleyj.vektor.core.model.pages
import com.parsleyj.vektor.core.style.Overflow
import com.parsleyj.vektor.core.writeSvg
import com.parsleyj.vektor.set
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
                        """<svg viewBox="0 0 400 300"><svg id="frame" width="100" height="50" viewBox="0 0 20 10"><rect width="30" height="20"/></svg></svg>""",
                    ).doc
            val node = assertIs<SvgG>(doc.getElementById("frame"))
            val frame = node.viewport.let(::assertNotNull)
            val edited = doc.set(node.nodeId, SvgG.Viewport, frame.copy(size = Size(300f, 200f)))
            val written = writeSvg(edited)

            assertTrue(written.issues.isEmpty(), written.issues.toString())
            assertTrue("<svg id=\"frame\"" in written.svg, written.svg)
            assertTrue("width=\"300\"" in written.svg, written.svg)
            assertTrue("height=\"200\"" in written.svg, written.svg)
            assertTrue("viewBox=\"0 0 20 10\"" in written.svg, written.svg)
        }

    @Test
    fun `pages lists data-page nested svgs in document order`() =
        runTest {
            val pages = VektorParser.parse(template).doc.pages
            assertEquals(listOf("cover", "back"), pages.map { it.name })
            assertEquals(listOf(0, 1), pages.map { it.index })
            assertEquals(listOf("p-cover", "p-back"), pages.map { it.id })
            assertEquals(Size(300f, 200f), pages[1].node.viewport?.size, "unclipped page still records its viewport")
        }

    @Test
    fun `ordinary nested svg records its viewport but is not a page`() =
        runTest {
            val doc = VektorParser.parse(template).doc
            val plain = assertIs<SvgG>(doc.root.children[2])
            assertEquals(Size(200f, 100f), plain.viewport?.size)
            assertNull(plain.data["page"])
            assertTrue(doc.pages.none { it.node == plain })
        }

    @Test
    fun `page by index name and id re-roots on the page viewport`() =
        runTest {
            val doc = VektorParser.parse(template).doc
            val byIndex = doc.page(0)
            assertEquals(Rect(0f, 0f, 400f, 300f), byIndex.root.viewBox)
            val pageNode = assertIs<SvgG>(byIndex.root.children[0])
            assertEquals(Affine.identity(), pageNode.transform, "page position is dropped")
            assertEquals("cover", pageNode.data["page"])
            assertEquals(Rect(0f, 0f, 300f, 200f), doc.page("back").root.viewBox)
            assertEquals(Rect(0f, 0f, 300f, 200f), doc.page("p-back").root.viewBox)
        }

    @Test
    fun `page document keeps outside defs reachable but not painted`() =
        runTest {
            val pageDoc = VektorParser.parse(template).doc.page("cover")
            assertIs<SvgDefs>(pageDoc.root.children[1], "rest of the document moves under defs")
            assertNotNull(pageDoc.getElementById("grad"))
            assertEquals(listOf("cover"), pageDoc.pages.map { it.name }, "pages moved under defs are not pages")
        }

    @Test
    fun `unknown page throws naming the available pages`() =
        runTest {
            val doc = VektorParser.parse(template).doc
            val byKey = assertFailsWith<IllegalArgumentException> { doc.page("nope") }
            assertTrue(byKey.message.orEmpty().contains("cover"))
            assertFailsWith<IllegalArgumentException> { doc.page(2) }
            assertFailsWith<IllegalArgumentException> { doc.page(-1) }
        }

    @Test
    fun `document without pages has none`() =
        runTest {
            assertTrue(
                VektorParser
                    .parse("""<svg viewBox="0 0 10 10"><svg width="5" height="5"/></svg>""")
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
                        """<svg viewBox="0 0 10 10">
                        <svg data-page="a" id="b" width="1" height="1"/>
                        <svg data-page="b" width="2" height="2"/>
                    </svg>""",
                    ).doc
            assertEquals(Rect(0f, 0f, 2f, 2f), doc.page("b").root.viewBox)
        }

    @Test
    fun `data-page inside defs or symbol is not a page`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        """<svg viewBox="0 0 10 10">
                        <defs><svg data-page="d" width="1" height="1"/></defs>
                        <symbol id="s"><svg data-page="s" width="1" height="1"/></symbol>
                        <g><svg data-page="real" width="1" height="1"/></g>
                    </svg>""",
                    ).doc
            assertEquals(listOf("real"), doc.pages.map { it.name })
        }

    @Test
    fun `pages survive a write and parse round trip`() =
        runTest {
            val first = VektorParser.parse(template).doc
            val written = writeSvg(first)
            assertTrue(written.issues.isEmpty(), "issues: ${written.issues}")
            val second = VektorParser.parse(written.svg).doc
            assertEquals(first.structure(), second.structure())
            assertEquals(
                first.pages.map { Triple(it.index, it.name, it.id) },
                second.pages.map { Triple(it.index, it.name, it.id) },
            )
            assertEquals(first.pages.map { it.node.viewport }, second.pages.map { it.node.viewport })
        }

    @Test
    fun `edited frame is written as svg without affecting the sibling page`() =
        runTest {
            val doc = VektorParser.parse(twoClippedPages).doc
            val page = assertIs<SvgG>(doc.getElementById("p1"))
            val frame = page.viewport.let(::assertNotNull)
            val edited = doc.set(page.nodeId, SvgG.Viewport, frame.copy(size = Size(5f, 10f)))
            val written = writeSvg(edited)
            assertTrue(written.issues.isEmpty(), "issues: ${written.issues}")
            assertTrue("<svg id=\"p1\"" in written.svg, written.svg)
            val reparsed = VektorParser.parse(written.svg).doc
            assertEquals(Size(5f, 10f), assertIs<SvgG>(reparsed.getElementById("p1")).viewport?.size)
            assertEquals(Size(20f, 20f), assertIs<SvgG>(reparsed.getElementById("p2")).viewport?.size)
        }

    @Test
    fun `overflow edit on a nested svg is written without warning`() =
        runTest {
            val doc = VektorParser.parse(twoClippedPages).doc
            val p2 = assertIs<SvgG>(doc.getElementById("p2"))
            val edited = doc.set(p2.nodeId, Attributes.Style, p2.style.copy(overflow = Overflow.VISIBLE))
            val written = writeSvg(edited)
            assertTrue(written.issues.isEmpty(), "issues: ${written.issues}")
            assertTrue("<svg id=\"p2\"" in written.svg, written.svg)
            val reparsed = VektorParser.parse(written.svg).doc
            assertEquals(Overflow.VISIBLE, assertIs<SvgG>(reparsed.getElementById("p2")).style.overflow)
        }
}
