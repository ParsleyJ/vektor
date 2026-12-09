package com.parsleyj.vektor

import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.childNodes
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame

/** Reorder primitive `move`, its convenience wrappers, and typed child access. */
class SvgReorderTest {
    private val a = Build.circle(cx = 1f, cy = 0f, r = 1f)
    private val b = Build.circle(cx = 2f, cy = 0f, r = 1f)
    private val c = Build.circle(cx = 3f, cy = 0f, r = 1f)

    @Test
    fun `move reparents a node into another container and keeps its NodeId`() {
        val inner = Build.circle(cx = 9f, cy = 0f, r = 1f)
        val g = Build.g(children = persistentListOf<SvgNode>(inner))
        val doc = documentOf(a, g)
        val moved = doc.move(a.nodeId, g.nodeId, 1)
        assertSame(a, assertNotNull(moved.findById(a.nodeId)))
        val newG = assertIs<SvgG>(moved.findById(g.nodeId))
        assertEquals(2, newG.children.size)
        assertSame(inner, newG.children[0])
        assertSame(a, newG.children[1])
        assertEquals(listOf(g.nodeId), moved.rootIds())
    }

    @Test
    fun `move index counts after the node leaves its old slot`() {
        val doc = documentOf(a, b, c)
        val moved = doc.move(a.nodeId, doc.root.nodeId, 1)
        assertEquals(listOf(b.nodeId, a.nodeId, c.nodeId), moved.rootIds())
    }

    @Test
    fun `move to the end of the same parent uses the post-removal size`() {
        val doc = documentOf(a, b, c)
        val moved = doc.move(a.nodeId, doc.root.nodeId, 2)
        assertEquals(listOf(b.nodeId, c.nodeId, a.nodeId), moved.rootIds())
    }

    @Test
    fun `move rejects an index above the new parent size`() {
        val doc = documentOf(a, b, c)
        assertFailsWith<IllegalArgumentException> { doc.move(a.nodeId, doc.root.nodeId, 3) }
    }

    @Test
    fun `move rejects a negative index`() {
        val doc = documentOf(a, b)
        assertFailsWith<IllegalArgumentException> { doc.move(a.nodeId, doc.root.nodeId, -1) }
    }

    @Test
    fun `move rejects the root`() {
        val g = Build.g(children = persistentListOf<SvgNode>(a))
        val doc = documentOf(g)
        assertFailsWith<IllegalArgumentException> { doc.move(doc.root.nodeId, g.nodeId, 0) }
    }

    @Test
    fun `move rejects a node that is not in the document`() {
        val doc = documentOf(a, b)
        assertFailsWith<IllegalArgumentException> { doc.move(c.nodeId, doc.root.nodeId, 0) }
    }

    @Test
    fun `move rejects an unknown target parent`() {
        val doc = documentOf(a, b)
        assertFailsWith<IllegalArgumentException> { doc.move(a.nodeId, c.nodeId, 0) }
    }

    @Test
    fun `move rejects a leaf target`() {
        val doc = documentOf(a, b)
        assertFailsWith<IllegalArgumentException> { doc.move(a.nodeId, b.nodeId, 0) }
    }

    @Test
    fun `move rejects moving a node into its own subtree`() {
        val inner = Build.g(children = persistentListOf<SvgNode>(b))
        val outer = Build.g(children = persistentListOf<SvgNode>(inner))
        val doc = documentOf(outer)
        assertFailsWith<IllegalArgumentException> { doc.move(outer.nodeId, inner.nodeId, 0) }
        assertFailsWith<IllegalArgumentException> { doc.move(outer.nodeId, outer.nodeId, 0) }
    }

    @Test
    fun `move keeps sibling subtrees reference-equal`() {
        val x = Build.circle(cx = 5f, cy = 0f, r = 1f)
        val other = Build.g(children = persistentListOf<SvgNode>(x))
        val doc = documentOf(a, other)
        val moved = doc.move(x.nodeId, doc.root.nodeId, 0)
        assertSame(a, assertNotNull(moved.findById(a.nodeId)))
        assertSame(x, assertNotNull(moved.findById(x.nodeId)))
        assertEquals(0, assertIs<SvgG>(moved.findById(other.nodeId)).children.size)
    }

    @Test
    fun `bringToFront moves the node to the last slot`() {
        val doc = documentOf(a, b, c)
        val front = doc.bringToFront(a.nodeId)
        assertEquals(listOf(b.nodeId, c.nodeId, a.nodeId), front.rootIds())
    }

    @Test
    fun `bringToFront twice returns the same instance`() {
        val doc = documentOf(a, b, c)
        val once = doc.bringToFront(a.nodeId)
        assertNotSame(doc, once)
        assertSame(once, once.bringToFront(a.nodeId))
    }

    @Test
    fun `sendToBack moves the node to the first slot`() {
        val doc = documentOf(a, b, c)
        assertEquals(listOf(c.nodeId, a.nodeId, b.nodeId), doc.sendToBack(c.nodeId).rootIds())
    }

    @Test
    fun `sendToBack on the first node returns the same instance`() {
        val doc = documentOf(a, b)
        assertSame(doc, doc.sendToBack(a.nodeId))
    }

    @Test
    fun `raise swaps the node one step towards the front`() {
        val doc = documentOf(a, b, c)
        assertEquals(listOf(b.nodeId, a.nodeId, c.nodeId), doc.raise(a.nodeId).rootIds())
    }

    @Test
    fun `raise on the last node returns the same instance`() {
        val doc = documentOf(a, b, c)
        assertSame(doc, doc.raise(c.nodeId))
    }

    @Test
    fun `lower swaps the node one step towards the back`() {
        val doc = documentOf(a, b, c)
        assertEquals(listOf(a.nodeId, c.nodeId, b.nodeId), doc.lower(c.nodeId).rootIds())
    }

    @Test
    fun `lower on the first node returns the same instance`() {
        val doc = documentOf(a, b, c)
        assertSame(doc, doc.lower(a.nodeId))
    }

    @Test
    fun `reorder wrappers reject the root`() {
        val doc = documentOf(a)
        assertFailsWith<IllegalArgumentException> { doc.bringToFront(doc.root.nodeId) }
        assertFailsWith<IllegalArgumentException> { doc.sendToBack(doc.root.nodeId) }
        assertFailsWith<IllegalArgumentException> { doc.raise(doc.root.nodeId) }
        assertFailsWith<IllegalArgumentException> { doc.lower(doc.root.nodeId) }
    }

    @Test
    fun `childNodes lists the children of a container`() {
        val doc = documentOf(a, b)
        assertEquals(listOf<SvgNode>(a, b), doc.root.childNodes)
    }

    @Test
    fun `childNodes is empty for a leaf`() {
        assertEquals(emptyList(), a.childNodes)
    }

    @Test
    fun `parentOf and indexInParent report the slot after a move`() {
        val doc = documentOf(a, b, c)
        val moved = doc.move(a.nodeId, doc.root.nodeId, 2)
        assertEquals(doc.root.nodeId, moved.parentOf(a.nodeId)?.nodeId)
        assertEquals(2, moved.indexInParent(a.nodeId))
        assertEquals(0, moved.indexInParent(b.nodeId))
    }

    @Test
    fun `parentOf reports the new container after reparenting`() {
        val g = Build.g(children = persistentListOf<SvgNode>(b))
        val doc = documentOf(a, g)
        val moved = doc.move(a.nodeId, g.nodeId, 0)
        assertEquals(g.nodeId, moved.parentOf(a.nodeId)?.nodeId)
        assertEquals(0, moved.indexInParent(a.nodeId))
    }

    @Test
    fun `parentOf and indexInParent are null for the root and unknown ids`() {
        val doc = documentOf(a)
        assertNull(doc.parentOf(doc.root.nodeId))
        assertNull(doc.indexInParent(doc.root.nodeId))
        assertNull(doc.parentOf(c.nodeId))
        assertNull(doc.indexInParent(c.nodeId))
    }

    @Test
    fun `move between nested parents of different depth keeps every slot consistent`() {
        val inner = Build.g(children = persistentListOf<SvgNode>(a))
        val outer = Build.g(children = persistentListOf<SvgNode>(inner))
        val doc = documentOf(outer, b)
        val moved = doc.move(a.nodeId, outer.nodeId, 1)
        assertEquals(outer.nodeId, moved.parentOf(a.nodeId)?.nodeId)
        assertEquals(1, moved.indexInParent(a.nodeId))
        assertEquals(0, moved.indexInParent(inner.nodeId))
        val back = moved.move(b.nodeId, inner.nodeId, 0)
        assertEquals(listOf(outer.nodeId), back.rootIds())
        assertEquals(inner.nodeId, back.parentOf(b.nodeId)?.nodeId)
        assertEquals(0, back.indexInParent(b.nodeId))
        assertEquals(1, back.indexInParent(a.nodeId))
    }

    @Test
    fun `reorder wrappers act on a child of a nested parent and leave the outer parent alone`() {
        val inner = Build.g(children = persistentListOf<SvgNode>(a, b, c))
        val outer = Build.g(children = persistentListOf<SvgNode>(inner))
        val doc = documentOf(outer)
        val moved = doc.bringToFront(a.nodeId)
        val movedInner = assertIs<SvgG>(moved.findById(inner.nodeId))
        val movedOuter = assertIs<SvgG>(moved.findById(outer.nodeId))
        assertEquals(listOf(b.nodeId, c.nodeId, a.nodeId), movedInner.children.map { it.nodeId })
        assertEquals(listOf(inner.nodeId), movedOuter.children.map { it.nodeId })
    }

    @Test
    fun `unknown ids are rejected by move and the reorder wrappers`() {
        val doc = documentOf(a)
        assertFailsWith<IllegalArgumentException> { doc.move(c.nodeId, doc.root.nodeId, 0) }
        assertFailsWith<IllegalArgumentException> { doc.move(a.nodeId, c.nodeId, 0) }
        assertFailsWith<IllegalArgumentException> { doc.bringToFront(c.nodeId) }
        assertFailsWith<IllegalArgumentException> { doc.raise(c.nodeId) }
    }

    @Test
    fun `getElementById still resolves a node after it moves`() {
        val tagged = Build.circle(cx = 1f, cy = 0f, r = 1f, id = "tagged")
        val g = Build.g(children = persistentListOf<SvgNode>(b))
        val doc = documentOf(tagged, g)
        val moved = doc.move(tagged.nodeId, g.nodeId, 0)
        assertSame(tagged, assertNotNull(moved.getElementById("tagged")))
        assertEquals(g.nodeId, moved.parentOf(tagged.nodeId)?.nodeId)
    }

    private fun documentOf(vararg children: SvgNode): SvgDocument =
        Build.document(Build.svg(viewBox = null, children = persistentListOf(*children)))

    private fun SvgDocument.rootIds(): List<Any> = root.children.map { it.nodeId }
}
