package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.append
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.attribute
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.get
import com.parsleyj.vektor.remove
import com.parsleyj.vektor.replace
import com.parsleyj.vektor.set
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SvgDocumentTest {
    private val blackFill = Paint.Solid(Color.Resolved(0f, 0f, 0f, 1f))

    private fun detachedCircle(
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
        val doc = SvgDocument.fromRoot(root)
        assertSame(root, doc.findById(root.nodeId))
    }

    @Test
    fun `findById walks the index to reach descendants`() {
        val target = detachedCircle(cx = 1f)
        val sibling = detachedCircle(cx = 2f)
        val doc = SvgDocument.fromRoot(svgRoot(target, sibling))
        assertSame(target, doc.findById(target.nodeId))
        assertSame(sibling, doc.findById(sibling.nodeId))
    }

    @Test
    fun `findById returns null for an unknown NodeId`() {
        val doc = SvgDocument.fromRoot(svgRoot(detachedCircle()))
        val outsider = NodeId.mint()
        assertNull(doc.findById(outsider))
    }

    @Test
    fun `walk visits root then children in document order`() {
        val a = detachedCircle(cx = 1f)
        val b = detachedCircle(cx = 2f)
        val root = svgRoot(a, b)
        val doc = SvgDocument.fromRoot(root)
        val visited = mutableListOf<NodeId>()
        doc.walk { visited.add(it.nodeId) }
        assertEquals(listOf(root.nodeId, a.nodeId, b.nodeId), visited)
    }

    @Test
    fun `getElementById returns null for unknown ids`() {
        // The positive contract lives in ElementIndexTest; this pins
        // the lenient miss behavior on a document with no ids at all.
        val doc = SvgDocument.fromRoot(svgRoot(detachedCircle()))
        assertNull(doc.getElementById("anything"))
    }

    @Test
    fun `doc set updates the target attribute`() {
        val target = detachedCircle(cx = 1f, cy = 2f, r = 3f)
        val doc = SvgDocument.fromRoot(svgRoot(target))
        val newDoc = doc.set(target.nodeId, SvgCircle.R, 42f)
        assertEquals(42f, newDoc.get(target.nodeId, SvgCircle.R))
    }

    @Test
    fun `doc set returns a different SvgDocument instance`() {
        val target = detachedCircle()
        val doc = SvgDocument.fromRoot(svgRoot(target))
        val newDoc = doc.set(target.nodeId, SvgCircle.R, 9f)
        assertNotSame(doc, newDoc)
    }

    @Test
    fun `doc set preserves sibling reference equality - structural sharing`() {
        val target = detachedCircle(cx = 1f, r = 3f)
        val sibling = detachedCircle(cx = 5f, r = 3f)
        val doc = SvgDocument.fromRoot(svgRoot(target, sibling))
        val newDoc = doc.set(target.nodeId, SvgCircle.R, 99f)
        // The mutated target is a fresh instance...
        assertNotSame(target, newDoc.findById(target.nodeId))
        // ...but the sibling is reused by reference.
        assertSame(sibling, newDoc.findById(sibling.nodeId))
    }

    @Test
    fun `doc set preserves NodeIds for both target and sibling`() {
        val target = detachedCircle()
        val sibling = detachedCircle()
        val doc = SvgDocument.fromRoot(svgRoot(target, sibling))
        val newDoc = doc.set(target.nodeId, SvgCircle.Cx, 7f)
        assertEquals(target.nodeId, newDoc.findById(target.nodeId)?.nodeId)
        assertEquals(sibling.nodeId, newDoc.findById(sibling.nodeId)?.nodeId)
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
        val newDoc = doc.set(target.nodeId, SvgCircle.R, 42f)
        assertEquals(42f, newDoc.get(target.nodeId, SvgCircle.R))
    }

    @Test
    fun `doc set throws when NodeId is absent`() {
        val doc = SvgDocument.fromRoot(svgRoot(detachedCircle()))
        assertFailsWith<IllegalArgumentException> {
            doc.set(NodeId.mint(), SvgCircle.R, 1f)
        }
    }

    @Test
    fun `doc get reads the requested attribute`() {
        val target = detachedCircle(cx = 11f)
        val doc = SvgDocument.fromRoot(svgRoot(target))
        assertEquals(11f, doc.get(target.nodeId, SvgCircle.Cx))
    }

    @Test
    fun `doc append adds a child and indexes it`() {
        val initial = detachedCircle(cx = 1f)
        val rootNode = svgRoot(initial)
        val doc = SvgDocument.fromRoot(rootNode)
        val added = detachedCircle(cx = 2f)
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
        val a = detachedCircle(cx = 1f)
        val b = detachedCircle(cx = 2f)
        val rootNode = svgRoot(a, b)
        val doc = SvgDocument.fromRoot(rootNode)
        val newDoc = doc.remove(a.nodeId)
        val newRoot = newDoc.findById(rootNode.nodeId) as SvgSvg
        assertEquals(1, newRoot.children.size)
        assertSame(b, newRoot.children[0])
        assertNull(newDoc.findById(a.nodeId))
    }

    @Test
    fun `doc replace swaps node identity at the target slot`() {
        val original = detachedCircle(cx = 1f)
        val sibling = detachedCircle(cx = 2f)
        val rootNode = svgRoot(original, sibling)
        val doc = SvgDocument.fromRoot(rootNode)
        val replacement = detachedCircle(cx = 99f)
        val newDoc = doc.replace(original.nodeId, replacement)
        val newRoot = newDoc.findById(rootNode.nodeId) as SvgSvg
        assertSame(replacement, newRoot.children[0])
        assertSame(sibling, newRoot.children[1])
        assertNull(newDoc.findById(original.nodeId))
        assertSame(replacement, newDoc.findById(replacement.nodeId))
    }

    @Test
    fun `doc remove fails when removing the root`() {
        val doc = SvgDocument.fromRoot(svgRoot(detachedCircle()))
        assertFailsWith<IllegalArgumentException> {
            doc.remove(doc.root.nodeId)
        }
    }

    @Test
    fun `doc set on a doc rebuilt by remove preserves remaining indices`() {
        val a = detachedCircle(cx = 1f)
        val b = detachedCircle(cx = 2f)
        val c = detachedCircle(cx = 3f)
        val doc = SvgDocument.fromRoot(svgRoot(a, b, c))
        val afterRemove = doc.remove(b.nodeId)
        val updated = afterRemove.set(c.nodeId, SvgCircle.Cx, 30f)
        assertEquals(30f, updated.get(c.nodeId, SvgCircle.Cx))
        assertTrue(updated.findById(a.nodeId) is SvgCircle)
    }

    // --- Characterization tests for issue #23 (exhaustive-`when` refactor) ---
    // These pin the CURRENT behaviour of every call site the refactor touches
    // so the behaviour-preserving rewrite (replacing `as?`/`as` sealed casts
    // with exhaustive `when`s) cannot change it. They are expected to PASS
    // against the current code — their value is as a regression guard for the
    // GREEN refactor.

    @Test
    fun `rebuildRoot preserves SvgSvg root type and identity-shape through set`() {
        // Pins that the root-narrowing surface (today `as SvgSvg`, after the
        // refactor `rebuildRoot(): SvgSvg`) keeps the same SvgSvg root by
        // identity, and that the targeted attribute is actually written.
        // (`root` is statically SvgSvg, so the NodeId-preservation check is the
        // meaningful regression guard, not a tautological `is SvgSvg`.)
        val target = detachedCircle(cx = 1f, cy = 2f, r = 3f)
        val doc = SvgDocument.fromRoot(svgRoot(target))
        val newDoc = doc.set(target.nodeId, SvgCircle.R, 42f)
        assertEquals(doc.root.nodeId, newDoc.root.nodeId)
        assertEquals(42f, newDoc.get(target.nodeId, SvgCircle.R))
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
        val newDoc = doc.append(group.nodeId, added)
        assertEquals(doc.root.nodeId, newDoc.root.nodeId)
        val newGroup = newDoc.findById(group.nodeId).let(::assertNotNull)
        assertTrue(newGroup is SvgG)
        assertEquals(2, newGroup.children.size)
        assertSame(added, newDoc.findById(added.nodeId))
    }

    @Test
    fun `append into a non-container leaf throws current contract`() {
        // Pins the current `?: throw IllegalArgumentException(...)` behaviour
        // for the parent-not-a-container case — the contract the refactor's
        // container-narrowing `when` must keep for the append entry point.
        val leaf = detachedCircle(cx = 1f)
        val doc = SvgDocument.fromRoot(svgRoot(leaf))
        val other = detachedCircle(cx = 2f)
        assertFailsWith<IllegalArgumentException> {
            doc.append(leaf.nodeId, other)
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
        val newDoc = doc.remove(a.nodeId)
        assertEquals(doc.root.nodeId, newDoc.root.nodeId)
        val newGroup = newDoc.findById(group.nodeId).let(::assertNotNull)
        assertTrue(newGroup is SvgG)
        assertEquals(1, newGroup.children.size)
        assertSame(b, newGroup.children[0])
        assertNull(newDoc.findById(a.nodeId))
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
        val newDoc = doc.replace(original.nodeId, replacement)
        assertEquals(doc.root.nodeId, newDoc.root.nodeId)
        val newGroup = newDoc.findById(group.nodeId).let(::assertNotNull)
        assertTrue(newGroup is SvgG)
        assertSame(replacement, newGroup.children[0])
        assertSame(sibling, newGroup.children[1])
        assertNull(newDoc.findById(original.nodeId))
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
        assertSame(leaf, doc.findById(leaf.nodeId))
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
        val newDoc = doc.set(target.nodeId, SvgCircle.R, 42f)
        assertEquals(42f, newDoc.get(target.nodeId, SvgCircle.R))
        // The mutated node is rebuilt fresh...
        assertNotSame(target, newDoc.findById(target.nodeId))
        // ...while the off-path sibling subtree is reused by reference.
        assertSame(offPathSibling, newDoc.findById(offPathSibling.nodeId))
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
        assertNull(doc.findById(NodeId.mint()))
    }
}
