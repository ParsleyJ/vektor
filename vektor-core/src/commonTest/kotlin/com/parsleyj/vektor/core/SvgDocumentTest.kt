package com.parsleyj.vektor.core

import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SvgDocumentTest {
    private val blackFill = Paint.Solid(Color.Resolved(0f, 0f, 0f, 1f))

    private fun circle(
        cx: Float = 0f,
        cy: Float = 0f,
        r: Float = 1f,
    ): SvgCircle = SvgCircle(NodeId.mint(), cx, cy, r, Style(fill = blackFill))

    private fun svgRoot(
        vararg children: SvgNode,
        viewBox: Rect? = null,
    ): SvgSvg =
        SvgSvg(
            nodeId = NodeId.mint(),
            viewBox = viewBox,
            children = persistentListOf(*children),
        )

    @Test
    fun `placeholder produces an empty document`() {
        val doc = SvgDocument.placeholder()
        assertEquals(0, doc.root.children.size)
        assertNull(doc.root.viewBox)
    }

    @Test
    fun `findById returns the root by its NodeId`() {
        val root = svgRoot()
        val doc = SvgDocument.wrap(root)
        assertSame(root, doc.findById(root.nodeId))
    }

    @Test
    fun `findById walks the index to reach descendants`() {
        val target = circle(cx = 1f)
        val sibling = circle(cx = 2f)
        val doc = SvgDocument.wrap(svgRoot(target, sibling))
        assertSame(target, doc.findById(target.nodeId))
        assertSame(sibling, doc.findById(sibling.nodeId))
    }

    @Test
    fun `findById returns null for an unknown NodeId`() {
        val doc = SvgDocument.wrap(svgRoot(circle()))
        val outsider = NodeId.mint()
        assertNull(doc.findById(outsider))
    }

    @Test
    fun `walk visits root then children in document order`() {
        val a = circle(cx = 1f)
        val b = circle(cx = 2f)
        val root = svgRoot(a, b)
        val doc = SvgDocument.wrap(root)
        val visited = mutableListOf<NodeId>()
        doc.walk { visited.add(it.nodeId) }
        assertEquals(listOf(root.nodeId, a.nodeId, b.nodeId), visited)
    }

    @Test
    fun `getElementById returns null for unknown ids`() {
        // The positive contract lives in ElementIndexTest; this pins
        // the lenient miss behavior on a document with no ids at all.
        val doc = SvgDocument.wrap(svgRoot(circle()))
        assertNull(doc.getElementById("anything"))
    }

    @Test
    fun `doc set updates the target attribute`() {
        val target = circle(cx = 1f, cy = 2f, r = 3f)
        val doc = SvgDocument.wrap(svgRoot(target))
        val newDoc = doc.set(target.nodeId, SvgCircle.R, 42f)
        assertEquals(42f, newDoc.get(target.nodeId, SvgCircle.R))
    }

    @Test
    fun `doc set returns a different SvgDocument instance`() {
        val target = circle()
        val doc = SvgDocument.wrap(svgRoot(target))
        val newDoc = doc.set(target.nodeId, SvgCircle.R, 9f)
        assertNotSame(doc, newDoc)
    }

    @Test
    fun `doc set preserves sibling reference equality - structural sharing`() {
        val target = circle(cx = 1f, r = 3f)
        val sibling = circle(cx = 5f, r = 3f)
        val doc = SvgDocument.wrap(svgRoot(target, sibling))
        val newDoc = doc.set(target.nodeId, SvgCircle.R, 99f)
        // The mutated target is a fresh instance...
        assertNotSame(target, newDoc.findById(target.nodeId))
        // ...but the sibling is reused by reference.
        assertSame(sibling, newDoc.findById(sibling.nodeId))
    }

    @Test
    fun `doc set preserves NodeIds for both target and sibling`() {
        val target = circle()
        val sibling = circle()
        val doc = SvgDocument.wrap(svgRoot(target, sibling))
        val newDoc = doc.set(target.nodeId, SvgCircle.Cx, 7f)
        assertEquals(target.nodeId, newDoc.findById(target.nodeId)?.nodeId)
        assertEquals(sibling.nodeId, newDoc.findById(sibling.nodeId)?.nodeId)
    }

    @Test
    fun `doc set rebuilds a target nested two levels deep`() {
        // Regression (found by issue 16's loadAssets, the first deep
        // setter): the rebuild loop used the ANCESTOR's child index at
        // each depth instead of the path child's. The bug only bites
        // when the nested parent's own sibling index differs from the
        // target's index inside it — hence the leading sibling.
        lateinit var target: SvgCircle
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 1f, height = 1f)
                    g {
                        target = circle(cx = 0f, cy = 0f, r = 1f)
                    }
                }
            }
        val newDoc = doc.set(target.nodeId, SvgCircle.R, 42f)
        assertEquals(42f, newDoc.get(target.nodeId, SvgCircle.R))
    }

    @Test
    fun `doc set throws when NodeId is absent`() {
        val doc = SvgDocument.wrap(svgRoot(circle()))
        assertFailsWith<IllegalArgumentException> {
            doc.set(NodeId.mint(), SvgCircle.R, 1f)
        }
    }

    @Test
    fun `doc get reads the requested attribute`() {
        val target = circle(cx = 11f)
        val doc = SvgDocument.wrap(svgRoot(target))
        assertEquals(11f, doc.get(target.nodeId, SvgCircle.Cx))
    }

    @Test
    fun `doc append adds a child and indexes it`() {
        val initial = circle(cx = 1f)
        val rootNode = svgRoot(initial)
        val doc = SvgDocument.wrap(rootNode)
        val added = circle(cx = 2f)
        val newDoc = doc.append(rootNode.nodeId, added)
        val newRoot = newDoc.findById(rootNode.nodeId) as SvgSvg
        assertEquals(2, newRoot.children.size)
        assertSame(initial, newRoot.children[0])
        assertSame(added, newRoot.children[1])
        // The appended child is now findable.
        assertSame(added, newDoc.findById(added.nodeId))
    }

    @Test
    fun `doc remove drops the targeted node`() {
        val a = circle(cx = 1f)
        val b = circle(cx = 2f)
        val rootNode = svgRoot(a, b)
        val doc = SvgDocument.wrap(rootNode)
        val newDoc = doc.remove(a.nodeId)
        val newRoot = newDoc.findById(rootNode.nodeId) as SvgSvg
        assertEquals(1, newRoot.children.size)
        assertSame(b, newRoot.children[0])
        assertNull(newDoc.findById(a.nodeId))
    }

    @Test
    fun `doc replace swaps node identity at the target slot`() {
        val original = circle(cx = 1f)
        val sibling = circle(cx = 2f)
        val rootNode = svgRoot(original, sibling)
        val doc = SvgDocument.wrap(rootNode)
        val replacement = circle(cx = 99f)
        val newDoc = doc.replace(original.nodeId, replacement)
        val newRoot = newDoc.findById(rootNode.nodeId) as SvgSvg
        assertSame(replacement, newRoot.children[0])
        assertSame(sibling, newRoot.children[1])
        assertNull(newDoc.findById(original.nodeId))
        assertSame(replacement, newDoc.findById(replacement.nodeId))
    }

    @Test
    fun `doc remove fails when removing the root`() {
        val doc = SvgDocument.wrap(svgRoot(circle()))
        assertFailsWith<IllegalArgumentException> {
            doc.remove(doc.root.nodeId)
        }
    }

    @Test
    fun `doc set on a doc rebuilt by remove preserves remaining indices`() {
        val a = circle(cx = 1f)
        val b = circle(cx = 2f)
        val c = circle(cx = 3f)
        val doc = SvgDocument.wrap(svgRoot(a, b, c))
        val afterRemove = doc.remove(b.nodeId)
        val updated = afterRemove.set(c.nodeId, SvgCircle.Cx, 30f)
        assertEquals(30f, updated.get(c.nodeId, SvgCircle.Cx))
        assertTrue(updated.findById(a.nodeId) is SvgCircle)
    }
}
