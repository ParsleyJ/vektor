package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.append
import com.parsleyj.vektor.bringToFront
import com.parsleyj.vektor.core.model.internal.domain.asContainerOrNull
import com.parsleyj.vektor.core.model.internal.domain.attribute
import com.parsleyj.vektor.indexInParent
import com.parsleyj.vektor.lower
import com.parsleyj.vektor.move
import com.parsleyj.vektor.parentOf
import com.parsleyj.vektor.raise
import com.parsleyj.vektor.remove
import com.parsleyj.vektor.replace
import com.parsleyj.vektor.sendToBack
import com.parsleyj.vektor.set
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertSame

/**
 * The parent, child-index and SVG-id maps that edits keep up to date, checked against the tree the edit
 * produced and against a fresh index of that tree; the maps an unchanged-id `set` reuses; and the input
 * document left untouched by replace, move and reorder.
 *
 * Every index case first checks the expected child order, parent and index values on their own, since a
 * wrong edit with self-consistent maps would still match the fresh index.
 */
class DocumentEditIndexTest {
    private val idAttribute: Attribute<SvgRect, String?> =
        attribute(
            get = { node -> node.id },
            set = { node, value -> node.copy(id = value) },
        )

    @Test
    fun `moving forward within one parent shifts the siblings it passes back by one`() {
        val tree = EditTree()
        val edited = tree.doc.move(tree.a1.nodeId, tree.groupA.nodeId, 2)
        assertChildren(edited, tree.groupA.nodeId, listOf(tree.sub, tree.a2, tree.a1, tree.a3))
        assertChildren(edited, tree.sub.nodeId, listOf(tree.s1, tree.s2))
        assertMatchesFreshIndex(edited)
    }

    @Test
    fun `moving backward within one parent shifts the siblings it passes forward by one`() {
        val tree = EditTree()
        val edited = tree.doc.move(tree.a3.nodeId, tree.groupA.nodeId, 0)
        assertChildren(edited, tree.groupA.nodeId, listOf(tree.a3, tree.a1, tree.sub, tree.a2))
        assertMatchesFreshIndex(edited)
    }

    @Test
    fun `moving a named subtree into a deeper parent shifts the trailing siblings of both parents`() {
        val tree = EditTree()
        val edited = tree.doc.move(tree.sub.nodeId, tree.deep.nodeId, 1)
        assertChildren(edited, tree.groupA.nodeId, listOf(tree.a1, tree.a2, tree.a3))
        assertChildren(edited, tree.deep.nodeId, listOf(tree.d1, tree.sub, tree.d2, tree.d3))
        assertChildren(edited, tree.sub.nodeId, listOf(tree.s1, tree.s2))
        assertEquals(tree.s1.nodeId, edited.elementsById["s1"])
        assertEquals(tree.sub.nodeId, edited.elementsById["sub"])
        assertMatchesFreshIndex(edited)
    }

    @Test
    fun `moving a node into a shallower parent shifts the trailing siblings of both parents`() {
        val tree = EditTree()
        val edited = tree.doc.move(tree.d2.nodeId, tree.groupA.nodeId, 1)
        assertChildren(edited, tree.deep.nodeId, listOf(tree.d1, tree.d3))
        assertChildren(edited, tree.groupA.nodeId, listOf(tree.a1, tree.d2, tree.sub, tree.a2, tree.a3))
        assertEquals(tree.d2.nodeId, edited.elementsById["d2"])
        assertMatchesFreshIndex(edited)
    }

    @Test
    fun `moving a root child two levels down shifts the root and target siblings`() {
        val tree = EditTree()
        val edited = tree.doc.move(tree.mid.nodeId, tree.deep.nodeId, 0)
        assertChildren(edited, tree.doc.root.nodeId, listOf(tree.groupA, tree.groupB))
        assertChildren(edited, tree.deep.nodeId, listOf(tree.mid, tree.d1, tree.d2, tree.d3))
        assertMatchesFreshIndex(edited)
    }

    @Test
    fun `moving an unnamed node across parents of a warmed document keeps the id index right`() {
        val tree = EditTree()
        tree.doc.getElementById("s1")
        val edited = tree.doc.move(tree.a3.nodeId, tree.deep.nodeId, 1)
        assertChildren(edited, tree.groupA.nodeId, listOf(tree.a1, tree.sub, tree.a2))
        assertChildren(edited, tree.deep.nodeId, listOf(tree.d1, tree.a3, tree.d2, tree.d3))
        assertEquals(tree.d2.nodeId, edited.elementsById["d2"])
        assertMatchesFreshIndex(edited)
    }

    @Test
    fun `moving a named subtree across parents of a warmed document keeps the id index right`() {
        val tree = EditTree()
        tree.doc.getElementById("s1")
        val edited = tree.doc.move(tree.sub.nodeId, tree.deep.nodeId, 3)
        assertChildren(edited, tree.groupA.nodeId, listOf(tree.a1, tree.a2, tree.a3))
        assertChildren(edited, tree.deep.nodeId, listOf(tree.d1, tree.d2, tree.d3, tree.sub))
        assertChildren(edited, tree.sub.nodeId, listOf(tree.s1, tree.s2))
        assertEquals(tree.s2.nodeId, edited.elementsById["s2"])
        assertMatchesFreshIndex(edited)
    }

    @Test
    fun `replacing a named subtree with the same ids in a warmed document re-points every id`() {
        val tree = EditTree()
        tree.doc.getElementById("s1")
        val newS1 = idRect("s1")
        val newS2 = idRect("s2")
        val newSub = group("sub", newS1, newS2)
        val edited = tree.doc.replace(tree.sub.nodeId, newSub)
        assertChildren(edited, tree.groupA.nodeId, listOf(tree.a1, newSub, tree.a2, tree.a3))
        assertChildren(edited, newSub.nodeId, listOf(newS1, newS2))
        assertEquals(newSub.nodeId, edited.elementsById["sub"])
        assertEquals(newS1.nodeId, edited.elementsById["s1"])
        assertEquals(newS2.nodeId, edited.elementsById["s2"])
        assertMatchesFreshIndex(edited)
    }

    @Test
    fun `replacing a node with a named subtree indexes the new subtree and drops the old id`() {
        val tree = EditTree()
        val inner = idRect("inner")
        val replacement = group("outer", inner)
        val edited = tree.doc.replace(tree.a1.nodeId, replacement)
        assertChildren(edited, tree.groupA.nodeId, listOf(replacement, tree.sub, tree.a2, tree.a3))
        assertChildren(edited, replacement.nodeId, listOf(inner))
        assertEquals(inner.nodeId, edited.elementsById["inner"])
        assertEquals(null, edited.elementsById["a1"])
        assertMatchesFreshIndex(edited)
    }

    @Test
    fun `wrapping a subtree by replacing it with a group that holds it moves its entries`() {
        val tree = EditTree()
        val wrapper = group("wrapper", tree.sub)
        val wrapped = tree.doc.replace(tree.sub.nodeId, wrapper)
        assertChildren(wrapped, tree.groupA.nodeId, listOf(tree.a1, wrapper, tree.a2, tree.a3))
        assertChildren(wrapped, wrapper.nodeId, listOf(tree.sub))
        assertChildren(wrapped, tree.sub.nodeId, listOf(tree.s1, tree.s2))
        assertMatchesFreshIndex(wrapped)

        val unwrapped = wrapped.replace(wrapper.nodeId, tree.sub)
        assertChildren(unwrapped, tree.groupA.nodeId, listOf(tree.a1, tree.sub, tree.a2, tree.a3))
        assertMatchesFreshIndex(unwrapped)
    }

    @Test
    fun `replacing with a node that also stands elsewhere indexes like a fresh document`() {
        val tree = EditTree()
        val replacements =
            mapOf(
                "a later leaf" to tree.d1,
                "a group with a later leaf" to group("w", tree.d1),
                "a group with a later sibling" to group("w", tree.a2),
                "a later group" to tree.deep,
                "a group with a later group" to group("w", tree.deep),
                "a copy of a later group" to tree.deep.copy(id = "copy"),
                "a group with one new node twice" to idRect("n").let { twice -> group("w", twice, group("w2", twice)) },
                "a group with the replaced node twice" to group("w", tree.a1, group("w2", tree.a1)),
            )
        for (replacement in replacements) {
            assertPlacedLikeFresh(tree.doc.replace(tree.a1.nodeId, replacement.value), replacement.key)
        }
        assertPlacedLikeFresh(tree.doc.replace(tree.d1.nodeId, tree.a1), "an earlier leaf")
        assertPlacedLikeFresh(tree.doc.replace(tree.d1.nodeId, group("w", tree.sub)), "a group with an earlier group")
    }

    @Test
    fun `replacing refuses a subtree that would put a node beneath itself`() {
        val tree = EditTree()
        val wrapper = group("w", tree.a1)
        val refused =
            mapOf(
                "the parent" to tree.groupA,
                "a group with the parent" to group("w", tree.groupA),
                "a group with the root" to group("w", tree.doc.root),
                "a group that holds itself" to wrapper.copy(children = persistentListOf(wrapper)),
            )
        for (replacement in refused) {
            assertFailsWith<IllegalArgumentException>(replacement.key) { tree.doc.replace(tree.a1.nodeId, replacement.value) }
        }
    }

    @Test
    fun `appending refuses a subtree that would put a node beneath itself`() {
        val tree = EditTree()
        val refused = listOf(tree.groupA, group("w", tree.groupA), group("w", tree.doc.root))
        for (child in refused) {
            assertFailsWith<IllegalArgumentException> { tree.doc.append(tree.groupA.nodeId, child) }
        }
    }

    @Test
    fun `replacing refuses a new version of a node that holds the old one`() {
        val tree = EditTree()
        val version = tree.sub.copy(children = persistentListOf(tree.sub))
        assertFailsWith<IllegalArgumentException>("on its own") { tree.doc.replace(tree.sub.nodeId, version) }
        assertFailsWith<IllegalArgumentException>("in a group") { tree.doc.replace(tree.sub.nodeId, group("w", version)) }
    }

    @Test
    fun `moving refuses a node that holds the target in another place`() {
        val target = group("target")
        val replaced = idRect("replaced")
        val moved = group("moved", replaced)
        val doc =
            Build
                .document(Build.svg(viewBox = null, children = persistentListOf(moved, target)))
                .replace(replaced.nodeId, target)
        assertFailsWith<IllegalArgumentException> { doc.move(moved.nodeId, target.nodeId, 0) }
    }

    @Test
    fun `an edit in steps that hold a node twice in between finds every node afterwards`() {
        val tree = EditTree()
        val withoutSub = tree.groupA.copy(children = persistentListOf(tree.a1, tree.a2, tree.a3))
        val withD1 = tree.groupA.copy(children = persistentListOf(tree.a1, tree.sub, tree.a2, tree.a3, tree.d1))
        val withoutD1 = tree.deep.copy(children = persistentListOf(tree.d2, tree.d3))
        val doc = tree.doc
        val edits =
            mapOf(
                "swap" to doc.replace(tree.a1.nodeId, tree.d1).replace(tree.d1.nodeId, tree.a1),
                "into a group, then the old place" to
                    doc.replace(tree.d1.nodeId, group("w", tree.d1, tree.a1)).replace(tree.a1.nodeId, idRect("n")),
                "out of a group that is then replaced" to
                    doc.replace(tree.a2.nodeId, tree.s2).replace(tree.sub.nodeId, idRect("n")),
                "a group, then its old parent without it" to
                    doc.replace(tree.d1.nodeId, tree.sub).replace(tree.groupA.nodeId, withoutSub),
                "a parent that gains it, then one that loses it" to
                    doc.replace(tree.groupA.nodeId, withD1).replace(tree.deep.nodeId, withoutD1),
                "with another edit and a move in between" to
                    doc
                        .replace(tree.a1.nodeId, tree.d1)
                        .set(tree.s1.nodeId, SvgRect.Width, 5f)
                        .move(tree.mid.nodeId, tree.groupB.nodeId, 0)
                        .replace(tree.d1.nodeId, tree.a1),
            )
        for (edit in edits) {
            assertPlacedLikeFresh(edit.value, edit.key)
            edit.value.walk { node ->
                assertSame(node, edit.value.findById(node.nodeId), "${edit.key}: ${node.id}")
            }
        }
        val swapped = edits.getValue("swap").set(tree.d1.nodeId, SvgRect.Width, 7f)
        assertEquals(7f, assertIs<SvgRect>(swapped.findById(tree.d1.nodeId)).width)
    }

    @Test
    fun `moving a node past one that also stands elsewhere keeps the entry of the other place`() {
        val tree = TwiceTree()
        val edited = tree.doc.move(tree.moved.nodeId, tree.parent.nodeId, 1)
        assertPlacedLikeFresh(edited, "past the node")
        assertSame(tree.twice, edited.findById(tree.twice.nodeId))
    }

    @Test
    fun `moving a node into a group that also stands beside it puts it into that group`() {
        val tree = TwiceTree()
        val edited = tree.doc.move(tree.moved.nodeId, tree.twice.nodeId, 0)
        assertEquals(listOf(tree.parent.nodeId, tree.twice.nodeId), edited.root.children.map { it.nodeId })
        assertEquals(
            listOf(listOf(tree.twice.nodeId), listOf(tree.moved.nodeId)),
            edited.root.children.map { child -> child.asContainerOrNull()?.children?.map { it.nodeId } },
        )
        assertPlacedLikeFresh(edited, "into the group")
    }

    @Test
    fun `setting an attribute keeps every placement and the id index`() {
        val tree = EditTree()
        val edited = tree.doc.set(tree.a2.nodeId, SvgRect.Width, 9f)
        val updated = assertIs<SvgRect>(edited.findById(tree.a2.nodeId))
        assertEquals(9f, updated.width)
        assertChildren(edited, tree.groupA.nodeId, listOf(tree.a1, tree.sub, tree.a2, tree.a3))
        assertEquals(tree.a2.nodeId, edited.elementsById["a2"])
        assertMatchesFreshIndex(edited)
    }

    @Test
    fun `setting a new id keeps every placement and resolves the new id`() {
        val tree = EditTree()
        tree.doc.getElementById("a1")
        val edited = tree.doc.set(tree.a1.nodeId, idAttribute, "renamed")
        assertEquals("renamed", assertIs<SvgRect>(edited.findById(tree.a1.nodeId)).id)
        assertChildren(edited, tree.groupA.nodeId, listOf(tree.a1, tree.sub, tree.a2, tree.a3))
        assertEquals(tree.a1.nodeId, edited.elementsById["renamed"])
        assertEquals(null, edited.elementsById["a1"])
        assertMatchesFreshIndex(edited)
    }

    @Test
    fun `appending a named subtree to a deep parent indexes the whole subtree`() {
        val tree = EditTree()
        val leaf = idRect("leaf")
        val added = group("added", leaf)
        val edited = tree.doc.append(tree.deep.nodeId, added)
        assertChildren(edited, tree.deep.nodeId, listOf(tree.d1, tree.d2, tree.d3, added))
        assertChildren(edited, added.nodeId, listOf(leaf))
        assertEquals(leaf.nodeId, edited.elementsById["leaf"])
        assertMatchesFreshIndex(edited)
    }

    @Test
    fun `removing a named subtree shifts the trailing siblings and drops its entries`() {
        val tree = EditTree()
        val edited = tree.doc.remove(tree.sub.nodeId)
        assertChildren(edited, tree.groupA.nodeId, listOf(tree.a1, tree.a2, tree.a3))
        assertEquals(null, edited.parentOf[tree.s1.nodeId])
        assertEquals(null, edited.elementsById["s1"])
        assertMatchesFreshIndex(edited)
    }

    @Test
    fun `bringToFront moves the node last and shifts the siblings after it back`() {
        val tree = EditTree()
        val edited = tree.doc.bringToFront(tree.a1.nodeId)
        assertChildren(edited, tree.groupA.nodeId, listOf(tree.sub, tree.a2, tree.a3, tree.a1))
        assertMatchesFreshIndex(edited)
    }

    @Test
    fun `sendToBack moves the node first and shifts the siblings before it forward`() {
        val tree = EditTree()
        val edited = tree.doc.sendToBack(tree.d3.nodeId)
        assertChildren(edited, tree.deep.nodeId, listOf(tree.d3, tree.d1, tree.d2))
        assertMatchesFreshIndex(edited)
    }

    @Test
    fun `raise swaps a named subtree with its next sibling`() {
        val tree = EditTree()
        val edited = tree.doc.raise(tree.sub.nodeId)
        assertChildren(edited, tree.groupA.nodeId, listOf(tree.a1, tree.a2, tree.sub, tree.a3))
        assertChildren(edited, tree.sub.nodeId, listOf(tree.s1, tree.s2))
        assertMatchesFreshIndex(edited)
    }

    @Test
    fun `lower swaps a node with its previous sibling`() {
        val tree = EditTree()
        val edited = tree.doc.lower(tree.a2.nodeId)
        assertChildren(edited, tree.groupA.nodeId, listOf(tree.a1, tree.a2, tree.sub, tree.a3))
        assertMatchesFreshIndex(edited)
    }

    @Test
    fun `setting an attribute through the NodeId overload reuses all three index instances`() {
        val tree = EditTree()
        val edited = tree.doc.set(tree.a1.nodeId, SvgRect.Width, 7f)
        assertReusesIndices(tree.doc, edited)
        val unnamed = tree.doc.set(tree.a3.nodeId, SvgRect.Width, 7f)
        assertReusesIndices(tree.doc, unnamed)
    }

    @Test
    fun `setting an attribute through the id overload reuses all three index instances`() {
        val tree = EditTree()
        val edited = tree.doc.set("d1", SvgRect.Width, 7f)
        assertEquals(7f, assertIs<SvgRect>(edited.getElementById("d1")).width)
        assertReusesIndices(tree.doc, edited)
    }

    @Test
    fun `setting the same id value reuses all three index instances`() {
        val tree = EditTree()
        val edited = tree.doc.set(tree.a2.nodeId, idAttribute, "a2")
        assertReusesIndices(tree.doc, edited)
    }

    @Test
    fun `replace leaves the input document unchanged`() {
        val tree = EditTree()
        val before = snapshotOf(tree.doc)
        tree.doc.replace(tree.sub.nodeId, group("sub", idRect("s1")))
        assertEquals(before, snapshotOf(tree.doc))
    }

    @Test
    fun `moving within one parent leaves the input document unchanged`() {
        val tree = EditTree()
        val before = snapshotOf(tree.doc)
        tree.doc.move(tree.a1.nodeId, tree.groupA.nodeId, 3)
        assertEquals(before, snapshotOf(tree.doc))
    }

    @Test
    fun `moving across parents leaves the input document unchanged`() {
        val tree = EditTree()
        val before = snapshotOf(tree.doc)
        tree.doc.move(tree.sub.nodeId, tree.deep.nodeId, 0)
        assertEquals(before, snapshotOf(tree.doc))
    }

    @Test
    fun `every reorder leaves the input document unchanged`() {
        val tree = EditTree()
        val before = snapshotOf(tree.doc)
        tree.doc.bringToFront(tree.a1.nodeId)
        assertEquals(before, snapshotOf(tree.doc), "after bringToFront")
        tree.doc.sendToBack(tree.a3.nodeId)
        assertEquals(before, snapshotOf(tree.doc), "after sendToBack")
        tree.doc.raise(tree.sub.nodeId)
        assertEquals(before, snapshotOf(tree.doc), "after raise")
        tree.doc.lower(tree.d2.nodeId)
        assertEquals(before, snapshotOf(tree.doc), "after lower")
    }
}

/**
 * A three-level document whose parents all have trailing siblings:
 *
 * ```
 * svg
 * ├─ groupA "ga": a1 "a1", sub "sub" (s1 "s1", s2 "s2"), a2 "a2", a3
 * ├─ mid
 * └─ groupB "gb": deep "deep" (d1 "d1", d2 "d2", d3)
 * ```
 */
private class EditTree {
    val a1: SvgRect = idRect("a1")
    val s1: SvgRect = idRect("s1")
    val s2: SvgRect = idRect("s2")
    val sub: SvgG = group("sub", s1, s2)
    val a2: SvgRect = idRect("a2")
    val a3: SvgRect = idRect(null)
    val groupA: SvgG = group("ga", a1, sub, a2, a3)
    val mid: SvgRect = idRect(null)
    val d1: SvgRect = idRect("d1")
    val d2: SvgRect = idRect("d2")
    val d3: SvgRect = idRect(null)
    val deep: SvgG = group("deep", d1, d2, d3)
    val groupB: SvgG = group("gb", deep)
    val doc: SvgDocument = Build.document(Build.svg(viewBox = null, children = persistentListOf(groupA, mid, groupB)))
}

/** A document that holds the empty group [twice] beside [moved] and again after their [parent]; the index names the later place. */
private class TwiceTree {
    val moved: SvgRect = idRect("moved")
    val twice: SvgG = group("twice")
    private val replaced: SvgRect = idRect("replaced")
    val parent: SvgG = group("parent", moved, replaced)
    val doc: SvgDocument =
        Build
            .document(Build.svg(viewBox = null, children = persistentListOf(parent, twice)))
            .replace(replaced.nodeId, twice)
}

/** One node of a document as its public reads see it. */
private data class NodeRecord(
    val nodeId: NodeId,
    val parentId: NodeId?,
    val index: Int?,
    val childIds: List<NodeId>,
)

private fun idRect(id: String?): SvgRect = Build.rect(x = 0f, y = 0f, width = 1f, height = 1f, id = id)

private fun group(
    id: String,
    vararg children: SvgNode,
): SvgG = Build.g(children = persistentListOf(*children), id = id)

/** The node with [id] found by walking the tree, independent of the index maps. */
private fun nodeInTree(
    doc: SvgDocument,
    id: NodeId,
): SvgNode {
    val found = mutableListOf<SvgNode>()
    doc.walk { node ->
        if (node.nodeId == id) {
            found += node
        }
    }
    return found.single()
}

/** The container [parentId] holds exactly [expected] in order, and the maps place each child there. */
private fun assertChildren(
    doc: SvgDocument,
    parentId: NodeId,
    expected: List<SvgNode>,
) {
    val container = assertIs<SvgContainer>(nodeInTree(doc, parentId))
    assertEquals(expected.map { it.nodeId }, container.children.map { it.nodeId })
    expected.forEachIndexed { index, child ->
        assertEquals(parentId, doc.parentOf[child.nodeId], "parent of child $index")
        assertEquals(index, doc.childIndexOf[child.nodeId], "index of child $index")
        assertEquals(parentId, doc.parentOf(child.nodeId)?.nodeId, "public parent of child $index")
        assertEquals(index, doc.indexInParent(child.nodeId), "public index of child $index")
        assertSame(container.children[index], doc.findById(child.nodeId), "lookup of child $index")
    }
}

/** The parent and the position of every node in [edited] are those a fresh walk over its root gives. */
private fun assertPlacedLikeFresh(
    edited: SvgDocument,
    message: String,
) {
    val fresh = SvgDocument.fromRoot(edited.root)
    assertEquals(fresh.parentOf, edited.parentOf, "$message: parentOf")
    assertEquals(fresh.childIndexOf, edited.childIndexOf, "$message: childIndexOf")
}

/** All three maps of [edited] equal those of a document freshly indexed from its root. */
private fun assertMatchesFreshIndex(edited: SvgDocument) {
    val fresh = SvgDocument.fromRoot(edited.root)
    assertEquals(fresh.parentOf, edited.parentOf, "parentOf")
    assertEquals(fresh.childIndexOf, edited.childIndexOf, "childIndexOf")
    assertEquals(fresh.elementsById, edited.elementsById, "elementsById")
}

private fun assertReusesIndices(
    input: SvgDocument,
    edited: SvgDocument,
) {
    assertSame(input.parentOf, edited.parentOf, "parentOf")
    assertSame(input.childIndexOf, edited.childIndexOf, "childIndexOf")
    assertSame(input.svgIdLazy, edited.svgIdLazy, "svgIdLazy")
}

private fun snapshotOf(doc: SvgDocument): List<NodeRecord> {
    val records = mutableListOf<NodeRecord>()
    doc.walk { node ->
        records +=
            NodeRecord(
                nodeId = node.nodeId,
                parentId = doc.parentOf(node.nodeId)?.nodeId,
                index = doc.indexInParent(node.nodeId),
                childIds =
                    node
                        .asContainerOrNull()
                        ?.children
                        ?.map { it.nodeId }
                        .orEmpty(),
            )
    }
    return records
}
