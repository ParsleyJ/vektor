package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.append
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.remove
import com.parsleyj.vektor.document.replace
import com.parsleyj.vektor.document.set
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

class SvgDocumentTest {
    private val blackFill = Paint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f))

    @Test
    fun `placeholder produces an empty document`() {
        val doc = SvgDocument.placeholder()
        assertEquals(expected = 0, actual = doc.root.children.size)
        assertNull(actual = doc.root.viewBox)
    }

    @Test
    fun `findById returns the root by its NodeId`() {
        val root = svgRoot()
        val doc = SvgDocument.fromRoot(root = root)
        assertSame(expected = root, actual = doc.findById(id = root.nodeId))
    }

    @Test
    fun `findById walks the index to reach descendants`() {
        val target = detachedCircle(cx = 1f)
        val sibling = detachedCircle(cx = 2f)
        val doc = SvgDocument.fromRoot(root = svgRoot(target, sibling))
        assertSame(expected = target, actual = doc.findById(id = target.nodeId))
        assertSame(expected = sibling, actual = doc.findById(id = sibling.nodeId))
    }

    @Test
    fun `findById returns null for an unknown NodeId`() {
        val doc = SvgDocument.fromRoot(root = svgRoot(detachedCircle()))
        val outsider = NodeId.mint()
        assertNull(actual = doc.findById(id = outsider))
    }

    @Test
    fun `walk visits root then children in document order`() {
        val a = detachedCircle(cx = 1f)
        val b = detachedCircle(cx = 2f)
        val root = svgRoot(a, b)
        val doc = SvgDocument.fromRoot(root = root)
        val visited = mutableListOf<NodeId>()
        doc.walk { visited.add(element = it.nodeId) }
        assertEquals(expected = listOf(root.nodeId, a.nodeId, b.nodeId), actual = visited)
    }

    @Test
    fun `getElementById returns null for unknown ids`() {
        // The positive contract lives in ElementIndexTest; this pins
        // the lenient miss behavior on a document with no ids at all.
        val doc = SvgDocument.fromRoot(root = svgRoot(detachedCircle()))
        assertNull(actual = doc.getElementById(svgId = "anything"))
    }

    @Test
    fun `doc set updates the target attribute`() {
        val target = detachedCircle(cx = 1f, cy = 2f, r = 3f)
        val doc = SvgDocument.fromRoot(root = svgRoot(target))
        val newDoc = doc.set(id = target.nodeId, attr = SvgCircle.R, value = 42f)
        assertEquals(expected = 42f, actual = newDoc.get(id = target.nodeId, attr = SvgCircle.R))
    }

    @Test
    fun `doc set returns a different SvgDocument instance`() {
        val target = detachedCircle()
        val doc = SvgDocument.fromRoot(root = svgRoot(target))
        val newDoc = doc.set(id = target.nodeId, attr = SvgCircle.R, value = 9f)
        assertNotSame(illegal = doc, actual = newDoc)
    }

    @Test
    fun `doc set preserves sibling reference equality - structural sharing`() {
        val target = detachedCircle(cx = 1f, r = 3f)
        val sibling = detachedCircle(cx = 5f, r = 3f)
        val doc = SvgDocument.fromRoot(root = svgRoot(target, sibling))
        val newDoc = doc.set(id = target.nodeId, attr = SvgCircle.R, value = 99f)
        // The mutated target is a fresh instance...
        assertNotSame(illegal = target, actual = newDoc.findById(id = target.nodeId))
        // ...but the sibling is reused by reference.
        assertSame(expected = sibling, actual = newDoc.findById(id = sibling.nodeId))
    }

    @Test
    fun `doc set preserves NodeIds for both target and sibling`() {
        val target = detachedCircle()
        val sibling = detachedCircle()
        val doc = SvgDocument.fromRoot(root = svgRoot(target, sibling))
        val newDoc = doc.set(id = target.nodeId, attr = SvgCircle.Cx, value = 7f)
        assertEquals(expected = target.nodeId, actual = newDoc.findById(id = target.nodeId)?.nodeId)
        assertEquals(expected = sibling.nodeId, actual = newDoc.findById(id = sibling.nodeId)?.nodeId)
    }

    @Test
    fun `doc set rebuilds a target nested two levels deep`() {
        // Regression (found by loadAssets, the first deep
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
        val newDoc = doc.set(id = target.nodeId, attr = SvgCircle.R, value = 42f)
        assertEquals(expected = 42f, actual = newDoc.get(id = target.nodeId, attr = SvgCircle.R))
    }

    @Test
    fun `doc set throws when NodeId is absent`() {
        val doc = SvgDocument.fromRoot(root = svgRoot(detachedCircle()))
        assertFailsWith<IllegalArgumentException> {
            doc.set(id = NodeId.mint(), attr = SvgCircle.R, value = 1f)
        }
    }

    @Test
    fun `doc get reads the requested attribute`() {
        val target = detachedCircle(cx = 11f)
        val doc = SvgDocument.fromRoot(root = svgRoot(target))
        assertEquals(expected = 11f, actual = doc.get(id = target.nodeId, attr = SvgCircle.Cx))
    }

    @Test
    fun `doc append adds a child and indexes it`() {
        val initial = detachedCircle(cx = 1f)
        val rootNode = svgRoot(initial)
        val doc = SvgDocument.fromRoot(root = rootNode)
        val added = detachedCircle(cx = 2f)
        val newDoc = doc.append(parentId = rootNode.nodeId, child = added)
        val newRoot = newDoc.findById(id = rootNode.nodeId) as SvgSvg
        assertEquals(expected = 2, actual = newRoot.children.size)
        assertSame(expected = initial, actual = newRoot.children[0])
        assertSame(expected = added, actual = newRoot.children[1])
        // The appended child is now findable.
        assertSame(expected = added, actual = newDoc.findById(id = added.nodeId))
    }

    @Test
    fun `doc remove drops the targeted node`() {
        val a = detachedCircle(cx = 1f)
        val b = detachedCircle(cx = 2f)
        val rootNode = svgRoot(a, b)
        val doc = SvgDocument.fromRoot(root = rootNode)
        val newDoc = doc.remove(nodeId = a.nodeId)
        val newRoot = newDoc.findById(id = rootNode.nodeId) as SvgSvg
        assertEquals(expected = 1, actual = newRoot.children.size)
        assertSame(expected = b, actual = newRoot.children[0])
        assertNull(actual = newDoc.findById(id = a.nodeId))
    }

    @Test
    fun `doc replace swaps node identity at the target slot`() {
        val original = detachedCircle(cx = 1f)
        val sibling = detachedCircle(cx = 2f)
        val rootNode = svgRoot(original, sibling)
        val doc = SvgDocument.fromRoot(root = rootNode)
        val replacement = detachedCircle(cx = 99f)
        val newDoc = doc.replace(nodeId = original.nodeId, new = replacement)
        val newRoot = newDoc.findById(id = rootNode.nodeId) as SvgSvg
        assertSame(expected = replacement, actual = newRoot.children[0])
        assertSame(expected = sibling, actual = newRoot.children[1])
        assertNull(actual = newDoc.findById(id = original.nodeId))
        assertSame(expected = replacement, actual = newDoc.findById(id = replacement.nodeId))
    }

    @Test
    fun `doc remove fails when removing the root`() {
        val doc = SvgDocument.fromRoot(root = svgRoot(detachedCircle()))
        assertFailsWith<IllegalArgumentException> {
            doc.remove(nodeId = doc.root.nodeId)
        }
    }

    @Test
    fun `doc set on a doc rebuilt by remove preserves remaining indices`() {
        val a = detachedCircle(cx = 1f)
        val b = detachedCircle(cx = 2f)
        val c = detachedCircle(cx = 3f)
        val doc = SvgDocument.fromRoot(root = svgRoot(a, b, c))
        val afterRemove = doc.remove(nodeId = b.nodeId)
        val updated = afterRemove.set(id = c.nodeId, attr = SvgCircle.Cx, value = 30f)
        assertEquals(expected = 30f, actual = updated.get(id = c.nodeId, attr = SvgCircle.Cx))
        assertTrue(actual = updated.findById(id = a.nodeId) is SvgCircle)
    }

    @Test
    fun `rebuildRoot preserves SvgSvg root type and identity-shape through set`() {
        // Pins that the root-narrowing surface (today `as SvgSvg`, after the
        // refactor `rebuildRoot(): SvgSvg`) keeps the same SvgSvg root by
        // identity, and that the targeted attribute is actually written.
        // (`root` is statically SvgSvg, so the NodeId-preservation check is the
        // meaningful regression guard, not a tautological `is SvgSvg`.)
        val target = detachedCircle(cx = 1f, cy = 2f, r = 3f)
        val doc = SvgDocument.fromRoot(root = svgRoot(target))
        val newDoc = doc.set(id = target.nodeId, attr = SvgCircle.R, value = 42f)
        assertEquals(expected = doc.root.nodeId, actual = newDoc.root.nodeId)
        assertEquals(expected = 42f, actual = newDoc.get(id = target.nodeId, attr = SvgCircle.R))
    }

    @Test
    fun `append through a nested g container rebuilds an SvgSvg root`() {
        // Exercises container narrowing on the SvgG arm + the root rebuild
        // through depth 1: append into a `g` and confirm the SvgSvg root is
        // preserved, the group gained a child, and the new node is findable.
        lateinit var group: SvgG
        val doc =
            Build.document {
                svg(viewBox = null) {
                    group =
                        g {
                            circle(cx = 0f, cy = 0f, r = 1f)
                        }
                }
            }
        val added = detachedCircle(cx = 9f) // detached: a fresh node to append via doc.append
        val newDoc = doc.append(parentId = group.nodeId, child = added)
        assertEquals(expected = doc.root.nodeId, actual = newDoc.root.nodeId)
        val newGroup = newDoc.findById(id = group.nodeId).let(block = ::assertNotNull)
        assertTrue(actual = newGroup is SvgG)
        assertEquals(expected = 2, actual = newGroup.children.size)
        assertSame(expected = added, actual = newDoc.findById(id = added.nodeId))
    }

    // --- Characterization tests for the exhaustive-`when` refactor ---
    // These pin the CURRENT behaviour of every call site the refactor touches
    // so the behaviour-preserving rewrite (replacing `as?`/`as` sealed casts
    // with exhaustive `when`s) cannot change it. They are expected to PASS
    // against the current code — their value is as a regression guard for the
    // GREEN refactor.

    @Test
    fun `append into a non-container leaf throws current contract`() {
        // Pins the current `?: throw IllegalArgumentException(...)` behaviour
        // for the parent-not-a-container case — the contract the refactor's
        // container-narrowing `when` must keep for the append entry point.
        val leaf = detachedCircle(cx = 1f)
        val doc = SvgDocument.fromRoot(root = svgRoot(leaf))
        val other = detachedCircle(cx = 2f)
        assertFailsWith<IllegalArgumentException> {
            doc.append(parentId = leaf.nodeId, child = other)
        }
    }

    @Test
    fun `remove through a nested container preserves siblings and rebuilds SvgSvg root`() {
        // Exercises pathFromRoot + container narrowing + root rebuild on the
        // remove path: drop one child of a nested `g`, keep its sibling by
        // reference, and confirm the removed node is no longer findable.
        lateinit var group: SvgG
        lateinit var a: SvgCircle
        lateinit var b: SvgCircle
        val doc =
            Build.document {
                svg(viewBox = null) {
                    group =
                        g {
                            a = circle(cx = 1f, cy = 0f, r = 1f)
                            b = circle(cx = 2f, cy = 0f, r = 1f)
                        }
                }
            }
        val newDoc = doc.remove(nodeId = a.nodeId)
        assertEquals(expected = doc.root.nodeId, actual = newDoc.root.nodeId)
        val newGroup = newDoc.findById(id = group.nodeId).let(block = ::assertNotNull)
        assertTrue(actual = newGroup is SvgG)
        assertEquals(expected = 1, actual = newGroup.children.size)
        assertSame(expected = b, actual = newGroup.children[0])
        assertNull(actual = newDoc.findById(id = a.nodeId))
    }

    @Test
    fun `replace through a nested container swaps identity and rebuilds SvgSvg root`() {
        // Exercises the replace path's container narrowing + root rebuild:
        // swap one child of a nested `g`, keep its sibling by reference, and
        // confirm the old node is gone while the new node sits in its slot.
        lateinit var group: SvgG
        lateinit var original: SvgCircle
        lateinit var sibling: SvgCircle
        val doc =
            Build.document {
                svg(viewBox = null) {
                    group =
                        g {
                            original = circle(cx = 1f, cy = 0f, r = 1f)
                            sibling = circle(cx = 2f, cy = 0f, r = 1f)
                        }
                }
            }
        val replacement = detachedCircle(cx = 99f)
        val newDoc = doc.replace(nodeId = original.nodeId, new = replacement)
        assertEquals(expected = doc.root.nodeId, actual = newDoc.root.nodeId)
        val newGroup = newDoc.findById(id = group.nodeId).let(block = ::assertNotNull)
        assertTrue(actual = newGroup is SvgG)
        assertSame(expected = replacement, actual = newGroup.children[0])
        assertSame(expected = sibling, actual = newGroup.children[1])
        assertNull(actual = newDoc.findById(id = original.nodeId))
    }

    @Test
    fun `findById walks through a non-SvgSvg container subtype`() {
        // Guards that the container-narrowing `when` accepts ALL container
        // subtypes, not just SvgSvg/SvgG: walk through SvgDefs -> SvgClipPath
        // down to a nested leaf and confirm findById still reaches it.
        lateinit var leaf: SvgRect
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs {
                        clipPath(id = "c") {
                            leaf = rect(x = 0f, y = 0f, width = 1f, height = 1f)
                        }
                    }
                }
            }
        assertSame(expected = leaf, actual = doc.findById(id = leaf.nodeId))
    }

    @Test
    fun `set on a target nested under defs+clipPath preserves structural sharing`() {
        // Exercises rebuildPathToRoot's descent `when` across
        // SvgDefs -> SvgClipPath and the leaf->root rebuild returning SvgSvg:
        // the mutated node is a fresh instance while an off-path sibling
        // subtree is reused by reference.
        lateinit var target: SvgCircle
        lateinit var offPathSibling: SvgCircle
        val doc =
            Build.document {
                svg(viewBox = null) {
                    offPathSibling = circle(cx = 7f, cy = 0f, r = 3f)
                    defs {
                        clipPath(id = "c") {
                            target = circle(cx = 0f, cy = 0f, r = 1f)
                        }
                    }
                }
            }
        val newDoc = doc.set(id = target.nodeId, attr = SvgCircle.R, value = 42f)
        assertEquals(expected = 42f, actual = newDoc.get(id = target.nodeId, attr = SvgCircle.R))
        // The mutated node is rebuilt fresh...
        assertNotSame(illegal = target, actual = newDoc.findById(id = target.nodeId))
        // ...while the off-path sibling subtree is reused by reference.
        assertSame(expected = offPathSibling, actual = newDoc.findById(id = offPathSibling.nodeId))
    }

    @Test
    fun `pathFromRoot returns null for an unknown NodeId in a deep tree`() {
        // Pins findById's null-on-miss contract on a deep tree, so the
        // dedup'd pathFromRoot's broken-chain `?: return null` path is hit
        // (the shallow case is covered by `findById returns null ...`).
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs {
                        clipPath(id = "c") {
                            circle(cx = 0f, cy = 0f, r = 1f)
                        }
                    }
                }
            }
        assertNull(actual = doc.findById(id = NodeId.mint()))
    }

    private fun detachedCircle(
        cx: Float = 0f,
        cy: Float = 0f,
        r: Float = 1f,
    ): SvgCircle = SvgCircle(nodeId = NodeId.mint(), cx = cx, cy = cy, r = r, style = Style(fill = blackFill))

    private fun svgRoot(
        vararg children: SvgNode,
        viewBox: Rect? = null,
    ): SvgSvg =
        SvgSvg(
            nodeId = NodeId.mint(),
            viewBox = viewBox,
            children = persistentListOf(*children),
        )
}
