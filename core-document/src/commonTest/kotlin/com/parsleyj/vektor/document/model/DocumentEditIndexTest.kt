package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.append
import com.parsleyj.vektor.document.bringToFront
import com.parsleyj.vektor.document.model.internal.domain.asContainerOrNull
import com.parsleyj.vektor.document.model.internal.domain.attribute
import com.parsleyj.vektor.document.indexInParent
import com.parsleyj.vektor.document.lower
import com.parsleyj.vektor.document.move
import com.parsleyj.vektor.document.parentOf
import com.parsleyj.vektor.document.raise
import com.parsleyj.vektor.document.remove
import com.parsleyj.vektor.document.replace
import com.parsleyj.vektor.document.sendToBack
import com.parsleyj.vektor.document.set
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
        val edited = tree.doc.move(nodeId = tree.a1.nodeId, parentId = tree.groupA.nodeId, index = 2)
        assertChildren(
            doc = edited,
            parentId = tree.groupA.nodeId,
            expected = listOf(tree.sub, tree.a2, tree.a1, tree.a3),
        )
        assertChildren(doc = edited, parentId = tree.sub.nodeId, expected = listOf(tree.s1, tree.s2))
        assertMatchesFreshIndex(edited = edited)
    }

    @Test
    fun `moving backward within one parent shifts the siblings it passes forward by one`() {
        val tree = EditTree()
        val edited = tree.doc.move(nodeId = tree.a3.nodeId, parentId = tree.groupA.nodeId, index = 0)
        assertChildren(
            doc = edited,
            parentId = tree.groupA.nodeId,
            expected = listOf(tree.a3, tree.a1, tree.sub, tree.a2),
        )
        assertMatchesFreshIndex(edited = edited)
    }

    @Test
    fun `moving a named subtree into a deeper parent shifts the trailing siblings of both parents`() {
        val tree = EditTree()
        val edited = tree.doc.move(nodeId = tree.sub.nodeId, parentId = tree.deep.nodeId, index = 1)
        assertChildren(doc = edited, parentId = tree.groupA.nodeId, expected = listOf(tree.a1, tree.a2, tree.a3))
        assertChildren(
            doc = edited,
            parentId = tree.deep.nodeId,
            expected = listOf(tree.d1, tree.sub, tree.d2, tree.d3),
        )
        assertChildren(doc = edited, parentId = tree.sub.nodeId, expected = listOf(tree.s1, tree.s2))
        assertEquals(expected = tree.s1.nodeId, actual = edited.elementsById["s1"])
        assertEquals(expected = tree.sub.nodeId, actual = edited.elementsById["sub"])
        assertMatchesFreshIndex(edited = edited)
    }

    @Test
    fun `moving a node into a shallower parent shifts the trailing siblings of both parents`() {
        val tree = EditTree()
        val edited = tree.doc.move(nodeId = tree.d2.nodeId, parentId = tree.groupA.nodeId, index = 1)
        assertChildren(doc = edited, parentId = tree.deep.nodeId, expected = listOf(tree.d1, tree.d3))
        assertChildren(
            doc = edited,
            parentId = tree.groupA.nodeId,
            expected = listOf(tree.a1, tree.d2, tree.sub, tree.a2, tree.a3),
        )
        assertEquals(expected = tree.d2.nodeId, actual = edited.elementsById["d2"])
        assertMatchesFreshIndex(edited = edited)
    }

    @Test
    fun `moving a root child two levels down shifts the root and target siblings`() {
        val tree = EditTree()
        val edited = tree.doc.move(nodeId = tree.mid.nodeId, parentId = tree.deep.nodeId, index = 0)
        assertChildren(doc = edited, parentId = tree.doc.root.nodeId, expected = listOf(tree.groupA, tree.groupB))
        assertChildren(
            doc = edited,
            parentId = tree.deep.nodeId,
            expected = listOf(tree.mid, tree.d1, tree.d2, tree.d3),
        )
        assertMatchesFreshIndex(edited = edited)
    }

    @Test
    fun `moving an unnamed node across parents of a warmed document keeps the id index right`() {
        val tree = EditTree()
        tree.doc.getElementById(svgId = "s1")
        val edited = tree.doc.move(nodeId = tree.a3.nodeId, parentId = tree.deep.nodeId, index = 1)
        assertChildren(doc = edited, parentId = tree.groupA.nodeId, expected = listOf(tree.a1, tree.sub, tree.a2))
        assertChildren(doc = edited, parentId = tree.deep.nodeId, expected = listOf(tree.d1, tree.a3, tree.d2, tree.d3))
        assertEquals(expected = tree.d2.nodeId, actual = edited.elementsById["d2"])
        assertMatchesFreshIndex(edited = edited)
    }

    @Test
    fun `moving a named subtree across parents of a warmed document keeps the id index right`() {
        val tree = EditTree()
        tree.doc.getElementById(svgId = "s1")
        val edited = tree.doc.move(nodeId = tree.sub.nodeId, parentId = tree.deep.nodeId, index = 3)
        assertChildren(doc = edited, parentId = tree.groupA.nodeId, expected = listOf(tree.a1, tree.a2, tree.a3))
        assertChildren(
            doc = edited,
            parentId = tree.deep.nodeId,
            expected = listOf(tree.d1, tree.d2, tree.d3, tree.sub),
        )
        assertChildren(doc = edited, parentId = tree.sub.nodeId, expected = listOf(tree.s1, tree.s2))
        assertEquals(expected = tree.s2.nodeId, actual = edited.elementsById["s2"])
        assertMatchesFreshIndex(edited = edited)
    }

    @Test
    fun `replacing a named subtree with the same ids in a warmed document re-points every id`() {
        val tree = EditTree()
        tree.doc.getElementById(svgId = "s1")
        val newS1 = idRect(id = "s1")
        val newS2 = idRect(id = "s2")
        val newSub = group(id = "sub", newS1, newS2)
        val edited = tree.doc.replace(nodeId = tree.sub.nodeId, new = newSub)
        assertChildren(
            doc = edited,
            parentId = tree.groupA.nodeId,
            expected = listOf(tree.a1, newSub, tree.a2, tree.a3),
        )
        assertChildren(doc = edited, parentId = newSub.nodeId, expected = listOf(newS1, newS2))
        assertEquals(expected = newSub.nodeId, actual = edited.elementsById["sub"])
        assertEquals(expected = newS1.nodeId, actual = edited.elementsById["s1"])
        assertEquals(expected = newS2.nodeId, actual = edited.elementsById["s2"])
        assertMatchesFreshIndex(edited = edited)
    }

    @Test
    fun `replacing a node with a named subtree indexes the new subtree and drops the old id`() {
        val tree = EditTree()
        val inner = idRect(id = "inner")
        val replacement = group(id = "outer", inner)
        val edited = tree.doc.replace(nodeId = tree.a1.nodeId, new = replacement)
        assertChildren(
            doc = edited,
            parentId = tree.groupA.nodeId,
            expected = listOf(replacement, tree.sub, tree.a2, tree.a3),
        )
        assertChildren(doc = edited, parentId = replacement.nodeId, expected = listOf(element = inner))
        assertEquals(expected = inner.nodeId, actual = edited.elementsById["inner"])
        assertEquals(expected = null, actual = edited.elementsById["a1"])
        assertMatchesFreshIndex(edited = edited)
    }

    @Test
    fun `wrapping a subtree by replacing it with a group that holds it moves its entries`() {
        val tree = EditTree()
        val wrapper = group(id = "wrapper", tree.sub)
        val wrapped = tree.doc.replace(nodeId = tree.sub.nodeId, new = wrapper)
        assertChildren(
            doc = wrapped,
            parentId = tree.groupA.nodeId,
            expected = listOf(tree.a1, wrapper, tree.a2, tree.a3),
        )
        assertChildren(doc = wrapped, parentId = wrapper.nodeId, expected = listOf(element = tree.sub))
        assertChildren(doc = wrapped, parentId = tree.sub.nodeId, expected = listOf(tree.s1, tree.s2))
        assertMatchesFreshIndex(edited = wrapped)

        val unwrapped = wrapped.replace(nodeId = wrapper.nodeId, new = tree.sub)
        assertChildren(
            doc = unwrapped,
            parentId = tree.groupA.nodeId,
            expected = listOf(tree.a1, tree.sub, tree.a2, tree.a3),
        )
        assertMatchesFreshIndex(edited = unwrapped)
    }

    @Test
    fun `replacing with a node that also stands elsewhere indexes like a fresh document`() {
        val tree = EditTree()
        val replacements =
            mapOf(
                "a later leaf" to tree.d1,
                "a group with a later leaf" to group(id = "w", tree.d1),
                "a group with a later sibling" to group(id = "w", tree.a2),
                "a later group" to tree.deep,
                "a group with a later group" to group(id = "w", tree.deep),
                "a copy of a later group" to tree.deep.copy(id = "copy"),
                "a group with one new node twice" to
                    idRect(id = "n").let { twice -> group(id = "w", twice, group(id = "w2", twice)) },
                "a group with the replaced node twice" to group(id = "w", tree.a1, group(id = "w2", tree.a1)),
            )
        for (replacement in replacements) {
            assertPlacedLikeFresh(
                edited = tree.doc.replace(nodeId = tree.a1.nodeId, new = replacement.value),
                message = replacement.key,
            )
        }
        assertPlacedLikeFresh(
            edited = tree.doc.replace(nodeId = tree.d1.nodeId, new = tree.a1),
            message = "an earlier leaf",
        )
        assertPlacedLikeFresh(
            edited = tree.doc.replace(nodeId = tree.d1.nodeId, new = group(id = "w", tree.sub)),
            message = "a group with an earlier group",
        )
    }

    @Test
    fun `replacing refuses a subtree that would put a node beneath itself`() {
        val tree = EditTree()
        val wrapper = group(id = "w", tree.a1)
        val refused =
            mapOf(
                "the parent" to tree.groupA,
                "a group with the parent" to group(id = "w", tree.groupA),
                "a group with the root" to group(id = "w", tree.doc.root),
                "a group that holds itself" to wrapper.copy(children = persistentListOf(wrapper)),
            )
        for (replacement in refused) {
            assertFailsWith<IllegalArgumentException>(message = replacement.key) {
                tree.doc.replace(nodeId = tree.a1.nodeId, new = replacement.value)
            }
        }
    }

    @Test
    fun `appending refuses a subtree that would put a node beneath itself`() {
        val tree = EditTree()
        val refused = listOf(tree.groupA, group(id = "w", tree.groupA), group(id = "w", tree.doc.root))
        for (child in refused) {
            assertFailsWith<IllegalArgumentException> { tree.doc.append(parentId = tree.groupA.nodeId, child = child) }
        }
    }

    @Test
    fun `replacing refuses a new version of a node that holds the old one`() {
        val tree = EditTree()
        val version = tree.sub.copy(children = persistentListOf(tree.sub))
        assertFailsWith<IllegalArgumentException>(message = "on its own") {
            tree.doc.replace(nodeId = tree.sub.nodeId, new = version)
        }
        assertFailsWith<IllegalArgumentException>(message = "in a group") {
            tree.doc.replace(nodeId = tree.sub.nodeId, new = group(id = "w", version))
        }
    }

    @Test
    fun `moving refuses a node that holds the target in another place`() {
        val target = group(id = "target")
        val replaced = idRect(id = "replaced")
        val moved = group(id = "moved", replaced)
        val doc =
            Build
                .document(root = Build.svg(viewBox = null, children = persistentListOf(moved, target)))
                .replace(nodeId = replaced.nodeId, new = target)
        assertFailsWith<IllegalArgumentException> {
            doc.move(
                nodeId = moved.nodeId,
                parentId = target.nodeId,
                index = 0,
            )
        }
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
                "swap" to
                    doc.replace(nodeId = tree.a1.nodeId, new = tree.d1).replace(nodeId = tree.d1.nodeId, new = tree.a1),
                "into a group, then the old place" to
                    doc
                        .replace(
                            nodeId = tree.d1.nodeId,
                            new = group(id = "w", tree.d1, tree.a1),
                        ).replace(nodeId = tree.a1.nodeId, new = idRect(id = "n")),
                "out of a group that is then replaced" to
                    doc
                        .replace(
                            nodeId = tree.a2.nodeId,
                            new = tree.s2,
                        ).replace(nodeId = tree.sub.nodeId, new = idRect(id = "n")),
                "a group, then its old parent without it" to
                    doc
                        .replace(
                            nodeId = tree.d1.nodeId,
                            new = tree.sub,
                        ).replace(nodeId = tree.groupA.nodeId, new = withoutSub),
                "a parent that gains it, then one that loses it" to
                    doc
                        .replace(
                            nodeId = tree.groupA.nodeId,
                            new = withD1,
                        ).replace(nodeId = tree.deep.nodeId, new = withoutD1),
                "with another edit and a move in between" to
                    doc
                        .replace(nodeId = tree.a1.nodeId, new = tree.d1)
                        .set(id = tree.s1.nodeId, attr = SvgRect.Width, value = 5f)
                        .move(nodeId = tree.mid.nodeId, parentId = tree.groupB.nodeId, index = 0)
                        .replace(nodeId = tree.d1.nodeId, new = tree.a1),
            )
        for (edit in edits) {
            assertPlacedLikeFresh(edited = edit.value, message = edit.key)
            edit.value.walk { node ->
                assertSame(
                    expected = node,
                    actual = edit.value.findById(id = node.nodeId),
                    message = "${edit.key}: ${node.id}",
                )
            }
        }
        val swapped = edits.getValue(key = "swap").set(id = tree.d1.nodeId, attr = SvgRect.Width, value = 7f)
        assertEquals(expected = 7f, actual = assertIs<SvgRect>(value = swapped.findById(id = tree.d1.nodeId)).width)
    }

    @Test
    fun `moving a node past one that also stands elsewhere keeps the entry of the other place`() {
        val tree = TwiceTree()
        val edited = tree.doc.move(nodeId = tree.moved.nodeId, parentId = tree.parent.nodeId, index = 1)
        assertPlacedLikeFresh(edited = edited, message = "past the node")
        assertSame(expected = tree.twice, actual = edited.findById(id = tree.twice.nodeId))
    }

    @Test
    fun `moving a node into a group that also stands beside it puts it into that group`() {
        val tree = TwiceTree()
        val edited = tree.doc.move(nodeId = tree.moved.nodeId, parentId = tree.twice.nodeId, index = 0)
        assertEquals(
            expected = listOf(tree.parent.nodeId, tree.twice.nodeId),
            actual = edited.root.children.map { it.nodeId },
        )
        assertEquals(
            expected = listOf(listOf(element = tree.twice.nodeId), listOf(element = tree.moved.nodeId)),
            actual = edited.root.children.map { child -> child.asContainerOrNull()?.children?.map { it.nodeId } },
        )
        assertPlacedLikeFresh(edited = edited, message = "into the group")
    }

    @Test
    fun `setting an attribute keeps every placement and the id index`() {
        val tree = EditTree()
        val edited = tree.doc.set(id = tree.a2.nodeId, attr = SvgRect.Width, value = 9f)
        val updated = assertIs<SvgRect>(value = edited.findById(id = tree.a2.nodeId))
        assertEquals(expected = 9f, actual = updated.width)
        assertChildren(
            doc = edited,
            parentId = tree.groupA.nodeId,
            expected = listOf(tree.a1, tree.sub, tree.a2, tree.a3),
        )
        assertEquals(expected = tree.a2.nodeId, actual = edited.elementsById["a2"])
        assertMatchesFreshIndex(edited = edited)
    }

    @Test
    fun `setting a new id keeps every placement and resolves the new id`() {
        val tree = EditTree()
        tree.doc.getElementById(svgId = "a1")
        val edited = tree.doc.set(id = tree.a1.nodeId, attr = idAttribute, value = "renamed")
        assertEquals(expected = "renamed", actual = assertIs<SvgRect>(value = edited.findById(id = tree.a1.nodeId)).id)
        assertChildren(
            doc = edited,
            parentId = tree.groupA.nodeId,
            expected = listOf(tree.a1, tree.sub, tree.a2, tree.a3),
        )
        assertEquals(expected = tree.a1.nodeId, actual = edited.elementsById["renamed"])
        assertEquals(expected = null, actual = edited.elementsById["a1"])
        assertMatchesFreshIndex(edited = edited)
    }

    @Test
    fun `appending a named subtree to a deep parent indexes the whole subtree`() {
        val tree = EditTree()
        val leaf = idRect(id = "leaf")
        val added = group(id = "added", leaf)
        val edited = tree.doc.append(parentId = tree.deep.nodeId, child = added)
        assertChildren(doc = edited, parentId = tree.deep.nodeId, expected = listOf(tree.d1, tree.d2, tree.d3, added))
        assertChildren(doc = edited, parentId = added.nodeId, expected = listOf(element = leaf))
        assertEquals(expected = leaf.nodeId, actual = edited.elementsById["leaf"])
        assertMatchesFreshIndex(edited = edited)
    }

    @Test
    fun `removing a named subtree shifts the trailing siblings and drops its entries`() {
        val tree = EditTree()
        val edited = tree.doc.remove(nodeId = tree.sub.nodeId)
        assertChildren(doc = edited, parentId = tree.groupA.nodeId, expected = listOf(tree.a1, tree.a2, tree.a3))
        assertEquals(expected = null, actual = edited.parentOf[tree.s1.nodeId])
        assertEquals(expected = null, actual = edited.elementsById["s1"])
        assertMatchesFreshIndex(edited = edited)
    }

    @Test
    fun `bringToFront moves the node last and shifts the siblings after it back`() {
        val tree = EditTree()
        val edited = tree.doc.bringToFront(nodeId = tree.a1.nodeId)
        assertChildren(
            doc = edited,
            parentId = tree.groupA.nodeId,
            expected = listOf(tree.sub, tree.a2, tree.a3, tree.a1),
        )
        assertMatchesFreshIndex(edited = edited)
    }

    @Test
    fun `sendToBack moves the node first and shifts the siblings before it forward`() {
        val tree = EditTree()
        val edited = tree.doc.sendToBack(nodeId = tree.d3.nodeId)
        assertChildren(doc = edited, parentId = tree.deep.nodeId, expected = listOf(tree.d3, tree.d1, tree.d2))
        assertMatchesFreshIndex(edited = edited)
    }

    @Test
    fun `raise swaps a named subtree with its next sibling`() {
        val tree = EditTree()
        val edited = tree.doc.raise(nodeId = tree.sub.nodeId)
        assertChildren(
            doc = edited,
            parentId = tree.groupA.nodeId,
            expected = listOf(tree.a1, tree.a2, tree.sub, tree.a3),
        )
        assertChildren(doc = edited, parentId = tree.sub.nodeId, expected = listOf(tree.s1, tree.s2))
        assertMatchesFreshIndex(edited = edited)
    }

    @Test
    fun `lower swaps a node with its previous sibling`() {
        val tree = EditTree()
        val edited = tree.doc.lower(nodeId = tree.a2.nodeId)
        assertChildren(
            doc = edited,
            parentId = tree.groupA.nodeId,
            expected = listOf(tree.a1, tree.a2, tree.sub, tree.a3),
        )
        assertMatchesFreshIndex(edited = edited)
    }

    @Test
    fun `setting an attribute through the NodeId overload reuses all three index instances`() {
        val tree = EditTree()
        val edited = tree.doc.set(id = tree.a1.nodeId, attr = SvgRect.Width, value = 7f)
        assertReusesIndices(input = tree.doc, edited = edited)
        val unnamed = tree.doc.set(id = tree.a3.nodeId, attr = SvgRect.Width, value = 7f)
        assertReusesIndices(input = tree.doc, edited = unnamed)
    }

    @Test
    fun `setting an attribute through the id overload reuses all three index instances`() {
        val tree = EditTree()
        val edited = tree.doc.set(svgId = "d1", attr = SvgRect.Width, value = 7f)
        assertEquals(expected = 7f, actual = assertIs<SvgRect>(value = edited.getElementById(svgId = "d1")).width)
        assertReusesIndices(input = tree.doc, edited = edited)
    }

    @Test
    fun `setting the same id value reuses all three index instances`() {
        val tree = EditTree()
        val edited = tree.doc.set(id = tree.a2.nodeId, attr = idAttribute, value = "a2")
        assertReusesIndices(input = tree.doc, edited = edited)
    }

    @Test
    fun `replace leaves the input document unchanged`() {
        val tree = EditTree()
        val before = snapshotOf(doc = tree.doc)
        tree.doc.replace(nodeId = tree.sub.nodeId, new = group(id = "sub", idRect(id = "s1")))
        assertEquals(expected = before, actual = snapshotOf(doc = tree.doc))
    }

    @Test
    fun `moving within one parent leaves the input document unchanged`() {
        val tree = EditTree()
        val before = snapshotOf(doc = tree.doc)
        tree.doc.move(nodeId = tree.a1.nodeId, parentId = tree.groupA.nodeId, index = 3)
        assertEquals(expected = before, actual = snapshotOf(doc = tree.doc))
    }

    @Test
    fun `moving across parents leaves the input document unchanged`() {
        val tree = EditTree()
        val before = snapshotOf(doc = tree.doc)
        tree.doc.move(nodeId = tree.sub.nodeId, parentId = tree.deep.nodeId, index = 0)
        assertEquals(expected = before, actual = snapshotOf(doc = tree.doc))
    }

    @Test
    fun `every reorder leaves the input document unchanged`() {
        val tree = EditTree()
        val before = snapshotOf(doc = tree.doc)
        tree.doc.bringToFront(nodeId = tree.a1.nodeId)
        assertEquals(expected = before, actual = snapshotOf(doc = tree.doc), message = "after bringToFront")
        tree.doc.sendToBack(nodeId = tree.a3.nodeId)
        assertEquals(expected = before, actual = snapshotOf(doc = tree.doc), message = "after sendToBack")
        tree.doc.raise(nodeId = tree.sub.nodeId)
        assertEquals(expected = before, actual = snapshotOf(doc = tree.doc), message = "after raise")
        tree.doc.lower(nodeId = tree.d2.nodeId)
        assertEquals(expected = before, actual = snapshotOf(doc = tree.doc), message = "after lower")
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
    val a1: SvgRect = idRect(id = "a1")
    val s1: SvgRect = idRect(id = "s1")
    val s2: SvgRect = idRect(id = "s2")
    val sub: SvgG = group(id = "sub", s1, s2)
    val a2: SvgRect = idRect(id = "a2")
    val a3: SvgRect = idRect(id = null)
    val groupA: SvgG = group(id = "ga", a1, sub, a2, a3)
    val mid: SvgRect = idRect(id = null)
    val d1: SvgRect = idRect(id = "d1")
    val d2: SvgRect = idRect(id = "d2")
    val d3: SvgRect = idRect(id = null)
    val deep: SvgG = group(id = "deep", d1, d2, d3)
    val groupB: SvgG = group(id = "gb", deep)
    val doc: SvgDocument =
        Build.document(
            root = Build.svg(viewBox = null, children = persistentListOf(groupA, mid, groupB)),
        )
}

/** A document that holds the empty group [twice] beside [moved] and again after their [parent]; the index names the later place. */
private class TwiceTree {
    val moved: SvgRect = idRect(id = "moved")
    val twice: SvgG = group(id = "twice")
    private val replaced: SvgRect = idRect(id = "replaced")
    val parent: SvgG = group(id = "parent", moved, replaced)
    val doc: SvgDocument =
        Build
            .document(root = Build.svg(viewBox = null, children = persistentListOf(parent, twice)))
            .replace(nodeId = replaced.nodeId, new = twice)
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
    val container = assertIs<SvgContainer>(value = nodeInTree(doc = doc, id = parentId))
    assertEquals(expected = expected.map { it.nodeId }, actual = container.children.map { it.nodeId })
    expected.forEachIndexed { index, child ->
        assertEquals(expected = parentId, actual = doc.parentOf[child.nodeId], message = "parent of child $index")
        assertEquals(expected = index, actual = doc.childIndexOf[child.nodeId], message = "index of child $index")
        assertEquals(
            expected = parentId,
            actual = doc.parentOf(nodeId = child.nodeId)?.nodeId,
            message = "public parent of child $index",
        )
        assertEquals(
            expected = index,
            actual = doc.indexInParent(nodeId = child.nodeId),
            message = "public index of child $index",
        )
        assertSame(
            expected = container.children[index],
            actual = doc.findById(id = child.nodeId),
            message = "lookup of child $index",
        )
    }
}

/** The parent and the position of every node in [edited] are those a fresh walk over its root gives. */
private fun assertPlacedLikeFresh(
    edited: SvgDocument,
    message: String,
) {
    val fresh = SvgDocument.fromRoot(root = edited.root)
    assertEquals(expected = fresh.parentOf, actual = edited.parentOf, message = "$message: parentOf")
    assertEquals(expected = fresh.childIndexOf, actual = edited.childIndexOf, message = "$message: childIndexOf")
}

/** All three maps of [edited] equal those of a document freshly indexed from its root. */
private fun assertMatchesFreshIndex(edited: SvgDocument) {
    val fresh = SvgDocument.fromRoot(root = edited.root)
    assertEquals(expected = fresh.parentOf, actual = edited.parentOf, message = "parentOf")
    assertEquals(expected = fresh.childIndexOf, actual = edited.childIndexOf, message = "childIndexOf")
    assertEquals(expected = fresh.elementsById, actual = edited.elementsById, message = "elementsById")
}

private fun assertReusesIndices(
    input: SvgDocument,
    edited: SvgDocument,
) {
    assertSame(expected = input.parentOf, actual = edited.parentOf, message = "parentOf")
    assertSame(expected = input.childIndexOf, actual = edited.childIndexOf, message = "childIndexOf")
    assertSame(expected = input.svgIdLazy, actual = edited.svgIdLazy, message = "svgIdLazy")
}

private fun snapshotOf(doc: SvgDocument): List<NodeRecord> {
    val records = mutableListOf<NodeRecord>()
    doc.walk { node ->
        records +=
            NodeRecord(
                nodeId = node.nodeId,
                parentId = doc.parentOf(nodeId = node.nodeId)?.nodeId,
                index = doc.indexInParent(nodeId = node.nodeId),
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
