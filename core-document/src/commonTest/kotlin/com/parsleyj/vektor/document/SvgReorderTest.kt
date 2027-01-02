package com.parsleyj.vektor.document

import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.childNodes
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
        val moved = doc.move(nodeId = a.nodeId, parentId = g.nodeId, index = 1)
        assertSame(expected = a, actual = assertNotNull(actual = moved.findById(id = a.nodeId)))
        val newG = assertIs<SvgG>(value = moved.findById(id = g.nodeId))
        assertEquals(expected = 2, actual = newG.children.size)
        assertSame(expected = inner, actual = newG.children[0])
        assertSame(expected = a, actual = newG.children[1])
        assertEquals(expected = listOf(element = g.nodeId), actual = moved.rootIds())
    }

    @Test
    fun `move index counts after the node leaves its old slot`() {
        val doc = documentOf(a, b, c)
        val moved = doc.move(nodeId = a.nodeId, parentId = doc.root.nodeId, index = 1)
        assertEquals(expected = listOf(b.nodeId, a.nodeId, c.nodeId), actual = moved.rootIds())
    }

    @Test
    fun `move to the end of the same parent uses the post-removal size`() {
        val doc = documentOf(a, b, c)
        val moved = doc.move(nodeId = a.nodeId, parentId = doc.root.nodeId, index = 2)
        assertEquals(expected = listOf(b.nodeId, c.nodeId, a.nodeId), actual = moved.rootIds())
    }

    @Test
    fun `move rejects an index above the new parent size`() {
        val doc = documentOf(a, b, c)
        assertFailsWith<IllegalArgumentException> { doc.move(nodeId = a.nodeId, parentId = doc.root.nodeId, index = 3) }
    }

    @Test
    fun `move rejects a negative index`() {
        val doc = documentOf(a, b)
        assertFailsWith<IllegalArgumentException> {
            doc.move(
                nodeId = a.nodeId,
                parentId = doc.root.nodeId,
                index = -1,
            )
        }
    }

    @Test
    fun `move rejects the root`() {
        val g = Build.g(children = persistentListOf<SvgNode>(a))
        val doc = documentOf(g)
        assertFailsWith<IllegalArgumentException> { doc.move(nodeId = doc.root.nodeId, parentId = g.nodeId, index = 0) }
    }

    @Test
    fun `move rejects a node that is not in the document`() {
        val doc = documentOf(a, b)
        assertFailsWith<IllegalArgumentException> { doc.move(nodeId = c.nodeId, parentId = doc.root.nodeId, index = 0) }
    }

    @Test
    fun `move rejects an unknown target parent`() {
        val doc = documentOf(a, b)
        assertFailsWith<IllegalArgumentException> { doc.move(nodeId = a.nodeId, parentId = c.nodeId, index = 0) }
    }

    @Test
    fun `move rejects a leaf target`() {
        val doc = documentOf(a, b)
        assertFailsWith<IllegalArgumentException> { doc.move(nodeId = a.nodeId, parentId = b.nodeId, index = 0) }
    }

    @Test
    fun `move rejects moving a node into its own subtree`() {
        val inner = Build.g(children = persistentListOf<SvgNode>(b))
        val outer = Build.g(children = persistentListOf<SvgNode>(inner))
        val doc = documentOf(outer)
        assertFailsWith<IllegalArgumentException> {
            doc.move(
                nodeId = outer.nodeId,
                parentId = inner.nodeId,
                index = 0,
            )
        }
        assertFailsWith<IllegalArgumentException> {
            doc.move(
                nodeId = outer.nodeId,
                parentId = outer.nodeId,
                index = 0,
            )
        }
    }

    @Test
    fun `move keeps sibling subtrees reference-equal`() {
        val x = Build.circle(cx = 5f, cy = 0f, r = 1f)
        val other = Build.g(children = persistentListOf<SvgNode>(x))
        val doc = documentOf(a, other)
        val moved = doc.move(nodeId = x.nodeId, parentId = doc.root.nodeId, index = 0)
        assertSame(expected = a, actual = assertNotNull(actual = moved.findById(id = a.nodeId)))
        assertSame(expected = x, actual = assertNotNull(actual = moved.findById(id = x.nodeId)))
        assertEquals(expected = 0, actual = assertIs<SvgG>(value = moved.findById(id = other.nodeId)).children.size)
    }

    @Test
    fun `bringToFront moves the node to the last slot`() {
        val doc = documentOf(a, b, c)
        val front = doc.bringToFront(nodeId = a.nodeId)
        assertEquals(expected = listOf(b.nodeId, c.nodeId, a.nodeId), actual = front.rootIds())
    }

    @Test
    fun `bringToFront twice returns the same instance`() {
        val doc = documentOf(a, b, c)
        val once = doc.bringToFront(nodeId = a.nodeId)
        assertNotSame(illegal = doc, actual = once)
        assertSame(expected = once, actual = once.bringToFront(nodeId = a.nodeId))
    }

    @Test
    fun `sendToBack moves the node to the first slot`() {
        val doc = documentOf(a, b, c)
        assertEquals(
            expected = listOf(c.nodeId, a.nodeId, b.nodeId),
            actual = doc.sendToBack(nodeId = c.nodeId).rootIds(),
        )
    }

    @Test
    fun `sendToBack on the first node returns the same instance`() {
        val doc = documentOf(a, b)
        assertSame(expected = doc, actual = doc.sendToBack(nodeId = a.nodeId))
    }

    @Test
    fun `raise swaps the node one step towards the front`() {
        val doc = documentOf(a, b, c)
        assertEquals(expected = listOf(b.nodeId, a.nodeId, c.nodeId), actual = doc.raise(nodeId = a.nodeId).rootIds())
    }

    @Test
    fun `raise on the last node returns the same instance`() {
        val doc = documentOf(a, b, c)
        assertSame(expected = doc, actual = doc.raise(nodeId = c.nodeId))
    }

    @Test
    fun `lower swaps the node one step towards the back`() {
        val doc = documentOf(a, b, c)
        assertEquals(expected = listOf(a.nodeId, c.nodeId, b.nodeId), actual = doc.lower(nodeId = c.nodeId).rootIds())
    }

    @Test
    fun `lower on the first node returns the same instance`() {
        val doc = documentOf(a, b, c)
        assertSame(expected = doc, actual = doc.lower(nodeId = a.nodeId))
    }

    @Test
    fun `reorder wrappers reject the root`() {
        val doc = documentOf(a)
        assertFailsWith<IllegalArgumentException> { doc.bringToFront(nodeId = doc.root.nodeId) }
        assertFailsWith<IllegalArgumentException> { doc.sendToBack(nodeId = doc.root.nodeId) }
        assertFailsWith<IllegalArgumentException> { doc.raise(nodeId = doc.root.nodeId) }
        assertFailsWith<IllegalArgumentException> { doc.lower(nodeId = doc.root.nodeId) }
    }

    @Test
    fun `childNodes lists the children of a container`() {
        val doc = documentOf(a, b)
        assertEquals(expected = listOf<SvgNode>(a, b), actual = doc.root.childNodes)
    }

    @Test
    fun `childNodes is empty for a leaf`() {
        assertEquals(expected = emptyList(), actual = a.childNodes)
    }

    @Test
    fun `parentOf and indexInParent report the slot after a move`() {
        val doc = documentOf(a, b, c)
        val moved = doc.move(nodeId = a.nodeId, parentId = doc.root.nodeId, index = 2)
        assertEquals(expected = doc.root.nodeId, actual = moved.parentOf(nodeId = a.nodeId)?.nodeId)
        assertEquals(expected = 2, actual = moved.indexInParent(nodeId = a.nodeId))
        assertEquals(expected = 0, actual = moved.indexInParent(nodeId = b.nodeId))
    }

    @Test
    fun `parentOf reports the new container after reparenting`() {
        val g = Build.g(children = persistentListOf<SvgNode>(b))
        val doc = documentOf(a, g)
        val moved = doc.move(nodeId = a.nodeId, parentId = g.nodeId, index = 0)
        assertEquals(expected = g.nodeId, actual = moved.parentOf(nodeId = a.nodeId)?.nodeId)
        assertEquals(expected = 0, actual = moved.indexInParent(nodeId = a.nodeId))
    }

    @Test
    fun `parentOf and indexInParent are null for the root and unknown ids`() {
        val doc = documentOf(a)
        assertNull(actual = doc.parentOf(nodeId = doc.root.nodeId))
        assertNull(actual = doc.indexInParent(nodeId = doc.root.nodeId))
        assertNull(actual = doc.parentOf(nodeId = c.nodeId))
        assertNull(actual = doc.indexInParent(nodeId = c.nodeId))
    }

    @Test
    fun `move between nested parents of different depth keeps every slot consistent`() {
        val inner = Build.g(children = persistentListOf<SvgNode>(a))
        val outer = Build.g(children = persistentListOf<SvgNode>(inner))
        val doc = documentOf(outer, b)
        val moved = doc.move(nodeId = a.nodeId, parentId = outer.nodeId, index = 1)
        assertEquals(expected = outer.nodeId, actual = moved.parentOf(nodeId = a.nodeId)?.nodeId)
        assertEquals(expected = 1, actual = moved.indexInParent(nodeId = a.nodeId))
        assertEquals(expected = 0, actual = moved.indexInParent(nodeId = inner.nodeId))
        val back = moved.move(nodeId = b.nodeId, parentId = inner.nodeId, index = 0)
        assertEquals(expected = listOf(element = outer.nodeId), actual = back.rootIds())
        assertEquals(expected = inner.nodeId, actual = back.parentOf(nodeId = b.nodeId)?.nodeId)
        assertEquals(expected = 0, actual = back.indexInParent(nodeId = b.nodeId))
        assertEquals(expected = 1, actual = back.indexInParent(nodeId = a.nodeId))
    }

    @Test
    fun `reorder wrappers act on a child of a nested parent and leave the outer parent alone`() {
        val inner = Build.g(children = persistentListOf<SvgNode>(a, b, c))
        val outer = Build.g(children = persistentListOf<SvgNode>(inner))
        val doc = documentOf(outer)
        val moved = doc.bringToFront(nodeId = a.nodeId)
        val movedInner = assertIs<SvgG>(value = moved.findById(id = inner.nodeId))
        val movedOuter = assertIs<SvgG>(value = moved.findById(id = outer.nodeId))
        assertEquals(expected = listOf(b.nodeId, c.nodeId, a.nodeId), actual = movedInner.children.map { it.nodeId })
        assertEquals(expected = listOf(element = inner.nodeId), actual = movedOuter.children.map { it.nodeId })
    }

    @Test
    fun `unknown ids are rejected by move and the reorder wrappers`() {
        val doc = documentOf(a)
        assertFailsWith<IllegalArgumentException> { doc.move(nodeId = c.nodeId, parentId = doc.root.nodeId, index = 0) }
        assertFailsWith<IllegalArgumentException> { doc.move(nodeId = a.nodeId, parentId = c.nodeId, index = 0) }
        assertFailsWith<IllegalArgumentException> { doc.bringToFront(nodeId = c.nodeId) }
        assertFailsWith<IllegalArgumentException> { doc.raise(nodeId = c.nodeId) }
    }

    @Test
    fun `getElementById still resolves a node after it moves`() {
        val tagged = Build.circle(cx = 1f, cy = 0f, r = 1f, id = "tagged")
        val g = Build.g(children = persistentListOf<SvgNode>(b))
        val doc = documentOf(tagged, g)
        val moved = doc.move(nodeId = tagged.nodeId, parentId = g.nodeId, index = 0)
        assertSame(expected = tagged, actual = assertNotNull(actual = moved.getElementById(svgId = "tagged")))
        assertEquals(expected = g.nodeId, actual = moved.parentOf(nodeId = tagged.nodeId)?.nodeId)
    }

    private fun documentOf(vararg children: SvgNode): SvgDocument =
        Build.document(root = Build.svg(viewBox = null, children = persistentListOf(*children)))

    private fun SvgDocument.rootIds(): List<Any> = root.children.map { it.nodeId }
}
