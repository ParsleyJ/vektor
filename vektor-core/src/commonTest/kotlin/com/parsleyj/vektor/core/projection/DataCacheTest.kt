package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.moveTo
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.NestedSvgViewport
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.DefsEpoch
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.core.projection.internal.domain.ProjectionCache
import com.parsleyj.vektor.core.projection.internal.domain.ReadFrame
import com.parsleyj.vektor.core.projection.internal.domain.ReadNode
import com.parsleyj.vektor.core.projection.internal.domain.RootFitToCanvas
import com.parsleyj.vektor.core.projection.internal.domain.computeDefsEpochForDoc
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.set
import com.parsleyj.vektor.testsupport.asContainer
import com.parsleyj.vektor.testsupport.svgDoc
import com.parsleyj.vektor.testsupport.svgDocOf
import com.parsleyj.vektor.viewportG
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * ADR-0025 §5: a `data-*` edit is part of node equality, so it misses the
 * projection memo along the edited spine. On a definition itself it does not
 * bump the defs epoch, and it never changes the projected render tree.
 */
class DataCacheTest {
    @Test
    fun `definition frames run from nearest viewport to outermost`() {
        val gradient = Build.linearGradient(id = "grad")
        val inner = NestedSvgViewport(Size(30f, 20f), null, PreserveAspectRatio.DEFAULT, sizeAuthored = true)
        val outer = NestedSvgViewport(Size(80f, 60f), null, PreserveAspectRatio.DEFAULT, sizeAuthored = true)
        val doc = svgDocOf(Build.viewportG(persistentListOf(Build.viewportG(persistentListOf(gradient), inner)), outer))

        val expected = DefsEpoch(listOf(ReadNode(gradient, inner.size, listOf(ReadFrame(inner, null), ReadFrame(outer, null)))))
        assertEquals(expected, computeDefsEpochForDoc(doc))
    }

    @Test
    fun `a data edit on a gradient leaves the defs epoch unchanged`() {
        val doc = gradientDocument()
        val edited = doc.set("grad", Attributes.data("slot"), "hero")
        assertEquals(computeDefsEpochForDoc(doc), computeDefsEpochForDoc(edited))
    }

    @Test
    fun `a data edit on the path of a textPath leaves the defs epoch unchanged`() {
        val path = Build.path(id = "line") { moveTo(0f, 0f) }
        val text = Build.text(runs = persistentListOf(SvgTextRun.TextPath(href = "line")))
        val doc = svgDocOf(path, text)
        val edited = doc.set("line", Attributes.data("slot"), "hero")
        assertEquals(computeDefsEpochForDoc(doc), computeDefsEpochForDoc(edited))
    }

    @Test
    fun `a transform edit on a gradient still changes the defs epoch`() {
        val doc = gradientDocument()
        val edited = doc.set("grad", Attributes.Transform, Affine.translate(5f, 0f))
        assertNotEquals(computeDefsEpochForDoc(doc), computeDefsEpochForDoc(edited))
    }

    @Test
    fun `after a data edit on one leaf the misses are at most the spine depth`() {
        val cache = ProjectionCache()
        lateinit var leaf: SvgCircle
        val doc =
            svgDoc(viewBox = Rect(0f, 0f, 100f, 100f)) {
                leaf = circle(cx = 10f, cy = 50f, r = 5f)
                circle(cx = 60f, cy = 50f, r = 5f)
                circle(cx = 80f, cy = 50f, r = 5f)
            }
        projectWith(cache, doc)
        cache.resetMisses()

        projectWith(cache, doc.set(leaf.nodeId, Attributes.data("slot"), "a"))

        // Spine depth: the root <svg> plus the edited leaf.
        assertTrue(cache.misses <= SPINE_DEPTH_WITH_ROOT, "misses ${cache.misses} exceed spine depth")
    }

    @Test
    fun `unchanged sibling renderables are the same instances after a data edit`() {
        val cache = ProjectionCache()
        lateinit var leaf: SvgCircle
        val doc =
            svgDoc(viewBox = Rect(0f, 0f, 100f, 100f)) {
                leaf = circle(cx = 10f, cy = 50f, r = 5f)
                circle(cx = 60f, cy = 50f, r = 5f)
            }
        val first = asContainer(projectWith(cache, doc).single()).children
        val second =
            asContainer(projectWith(cache, doc.set(leaf.nodeId, Attributes.data("slot"), "a")).single()).children

        assertEquals(first.size, second.size)
        assertSame(first[1], second[1])
    }

    @Test
    fun `the render tree after a data only edit equals the tree before it`() {
        val cache = ProjectionCache()
        lateinit var leaf: SvgCircle
        val doc =
            svgDoc(viewBox = Rect(0f, 0f, 100f, 100f)) {
                leaf = circle(cx = 10f, cy = 50f, r = 5f)
            }
        val before = projectWith(cache, doc)
        val after = projectWith(cache, doc.set(leaf.nodeId, Attributes.data("slot"), "a"))
        assertEquals(before, after)
    }
}

private const val SPINE_DEPTH_WITH_ROOT = 2

private fun gradientDocument(): SvgDocument =
    Build.document {
        svg(viewBox = null) {
            linearGradient(id = "grad") {
                stop(0f, Color.Resolved(1f, 0f, 0f, 1f))
                stop(1f, Color.Resolved(0f, 0f, 1f, 1f))
            }
            rect(x = 0f, y = 0f, width = 10f, height = 10f)
        }
    }

/** Project [doc] through a fresh pipeline that counts memo misses on [cache]. */
private fun projectWith(
    cache: ProjectionCache,
    doc: SvgDocument,
): List<Renderable> =
    VektorPipeline(InliningExpandUses(), InheritingCascadeStyle(), BasicShapesProjectGeometry(cache), RootFitToCanvas()).renderTree(doc)
