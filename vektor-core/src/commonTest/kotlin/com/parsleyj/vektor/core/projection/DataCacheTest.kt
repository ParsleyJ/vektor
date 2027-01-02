package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.moveTo
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.NestedSvgViewport
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.DefsEpoch
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.core.projection.internal.domain.ProjectionCache
import com.parsleyj.vektor.core.projection.internal.domain.ReadFrame
import com.parsleyj.vektor.core.projection.internal.domain.ReadNode
import com.parsleyj.vektor.core.projection.internal.domain.RootFitToCanvas
import com.parsleyj.vektor.core.projection.internal.domain.computeDefsEpochForDoc
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.testsupport.asContainer
import com.parsleyj.vektor.testsupport.svgDoc
import com.parsleyj.vektor.testsupport.svgDocOf
import com.parsleyj.vektor.document.viewportG
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document
import com.parsleyj.vektor.build.path

/**
 * ADR-0025 §5: a `data-*` edit is part of node equality, so it misses the
 * projection memo along the edited spine. On a definition itself it does not
 * bump the defs epoch, and it never changes the projected render tree.
 */
class DataCacheTest {
    @Test
    fun `definition frames run from nearest viewport to outermost`() {
        val gradient = Build.linearGradient(id = "grad")
        val inner =
            NestedSvgViewport(
                size = Size(width = 30f, height = 20f),
                viewBox = null,
                preserveAspectRatio = PreserveAspectRatio.DEFAULT,
                sizeAuthored = true,
            )
        val outer =
            NestedSvgViewport(
                size = Size(width = 80f, height = 60f),
                viewBox = null,
                preserveAspectRatio = PreserveAspectRatio.DEFAULT,
                sizeAuthored = true,
            )
        val doc =
            svgDocOf(
                Build.viewportG(
                    children =
                        persistentListOf(
                            Build.viewportG(children = persistentListOf(gradient), viewport = inner),
                        ),
                    viewport = outer,
                ),
            )

        val expected =
            DefsEpoch(
                nodes =
                    listOf(
                        element =
                            ReadNode(
                                node = gradient,
                                viewport = inner.size,
                                frames =
                                    listOf(
                                        ReadFrame(viewport = inner, overflow = null),
                                        ReadFrame(viewport = outer, overflow = null),
                                    ),
                            ),
                    ),
            )
        assertEquals(expected = expected, actual = computeDefsEpochForDoc(doc = doc))
    }

    @Test
    fun `a data edit on a gradient leaves the defs epoch unchanged`() {
        val doc = gradientDocument()
        val edited = doc.set(svgId = "grad", attr = Attributes.data(name = "slot"), value = "hero")
        assertEquals(expected = computeDefsEpochForDoc(doc = doc), actual = computeDefsEpochForDoc(doc = edited))
    }

    @Test
    fun `a data edit on the path of a textPath leaves the defs epoch unchanged`() {
        val path = Build.path(id = "line") { moveTo(x = 0f, y = 0f) }
        val text = Build.text(runs = persistentListOf(SvgTextRun.TextPath(href = "line")))
        val doc = svgDocOf(path, text)
        val edited = doc.set(svgId = "line", attr = Attributes.data(name = "slot"), value = "hero")
        assertEquals(expected = computeDefsEpochForDoc(doc = doc), actual = computeDefsEpochForDoc(doc = edited))
    }

    @Test
    fun `a transform edit on a gradient still changes the defs epoch`() {
        val doc = gradientDocument()
        val edited = doc.set(svgId = "grad", attr = Attributes.Transform, value = Affine.translate(tx = 5f, ty = 0f))
        assertNotEquals(illegal = computeDefsEpochForDoc(doc = doc), actual = computeDefsEpochForDoc(doc = edited))
    }

    @Test
    fun `after a data edit on one leaf the misses are at most the spine depth`() {
        val cache = ProjectionCache()
        lateinit var leaf: SvgCircle
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                leaf = circle(cx = 10f, cy = 50f, r = 5f)
                circle(cx = 60f, cy = 50f, r = 5f)
                circle(cx = 80f, cy = 50f, r = 5f)
            }
        projectWith(cache = cache, doc = doc)
        cache.resetMisses()

        projectWith(cache = cache, doc = doc.set(id = leaf.nodeId, attr = Attributes.data(name = "slot"), value = "a"))

        // Spine depth: the root <svg> plus the edited leaf.
        assertTrue(
            actual = cache.misses <= SPINE_DEPTH_WITH_ROOT,
            message = "misses ${cache.misses} exceed spine depth",
        )
    }

    @Test
    fun `unchanged sibling renderables are the same instances after a data edit`() {
        val cache = ProjectionCache()
        lateinit var leaf: SvgCircle
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                leaf = circle(cx = 10f, cy = 50f, r = 5f)
                circle(cx = 60f, cy = 50f, r = 5f)
            }
        val first = asContainer(node = projectWith(cache = cache, doc = doc).single()).children
        val second =
            asContainer(
                node =
                    projectWith(
                        cache = cache,
                        doc = doc.set(id = leaf.nodeId, attr = Attributes.data(name = "slot"), value = "a"),
                    ).single(),
            ).children

        assertEquals(expected = first.size, actual = second.size)
        assertSame(expected = first[1], actual = second[1])
    }

    @Test
    fun `the render tree after a data only edit equals the tree before it`() {
        val cache = ProjectionCache()
        lateinit var leaf: SvgCircle
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                leaf = circle(cx = 10f, cy = 50f, r = 5f)
            }
        val before = projectWith(cache = cache, doc = doc)
        val after =
            projectWith(
                cache = cache,
                doc = doc.set(id = leaf.nodeId, attr = Attributes.data(name = "slot"), value = "a"),
            )
        assertEquals(expected = before, actual = after)
    }
}

private const val SPINE_DEPTH_WITH_ROOT = 2

private fun gradientDocument(): SvgDocument =
    Build.document {
        svg(viewBox = null) {
            linearGradient(id = "grad") {
                stop(offset = 0f, color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f))
                stop(offset = 1f, color = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f))
            }
            rect(x = 0f, y = 0f, width = 10f, height = 10f)
        }
    }

/** Project [doc] through a fresh pipeline that counts memo misses on [cache]. */
private fun projectWith(
    cache: ProjectionCache,
    doc: SvgDocument,
): List<Renderable> =
    VektorPipeline(
        expandUses = InliningExpandUses(),
        cascadeStyle = InheritingCascadeStyle(),
        projectGeometry = BasicShapesProjectGeometry(cache = cache),
        fitToCanvas = RootFitToCanvas(),
    ).renderTree(document = doc)
