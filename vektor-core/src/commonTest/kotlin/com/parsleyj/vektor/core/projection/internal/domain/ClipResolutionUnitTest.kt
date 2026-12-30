package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.internal.domain.ClipProjection.ClipResolution
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Unit contracts for [ClipProjection.project] (the scope-taking
 * overload), driven directly with a test-built [com.parsleyj.vektor.core.projection.internal.domain.ProjectionScope] whose
 * injected `NodeLowering` stubs the clip-child re-entry — no document walk
 * stood up. This complements the existing `ClipResolutionTest`, which
 * exercises the same logic through the full
 * `BasicShapesProjectGeometry()` stage; here we isolate the degenerate
 * outcomes (None / Hidden) and the `Clipped` child harvest so the
 * collaborator is independently testable per the issue's criterion.
 *
 * Every stub built with [clipSilhouetteLowering] additionally asserts it is
 * only ever invoked in [com.parsleyj.vektor.core.projection.internal.domain.ProjectionMode.ClipSilhouette]
 * — the mode contract stated once on
 * [com.parsleyj.vektor.core.projection.internal.domain.ProjectionScope.lower].
 */
class ClipResolutionUnitTest {
    private val bounds = Rect(0f, 0f, 10f, 10f)

    // ---- None: the lenient corners ---------------------------------------------

    @Test
    fun `a null refId resolves to None`() {
        val doc = docWithClip(id = "c") { circle(cx = 5f, cy = 5f, r = 5f) }
        // No clip-path form means the lowering seam is never consulted, so the
        // default fail-on-invoke stub from projectionTestScope is sufficient.
        val scope = projectionTestScope(doc)
        val r = ClipProjection.project(scope, clipPath = null, targetBounds = bounds)
        assertEquals(ClipResolution.None, r)
    }

    @Test
    fun `a cyclic refId already in visited resolves to None`() {
        val doc = docWithClip(id = "c") { circle(cx = 5f, cy = 5f, r = 5f) }
        val scope = projectionTestScope(doc, visited = setOf("c"))
        val r = ClipProjection.project(scope, clipPath = ClipPathValue.Ref("c"), targetBounds = bounds)
        assertEquals(ClipResolution.None, r, "a reference cycle is leniently ignored, not Hidden")
    }

    @Test
    fun `a missing refId resolves to None`() {
        val doc = docWithClip(id = "c") { circle(cx = 5f, cy = 5f, r = 5f) }
        val scope = projectionTestScope(doc)
        val r = ClipProjection.project(scope, clipPath = ClipPathValue.Ref("absent"), targetBounds = bounds)
        assertEquals(ClipResolution.None, r)
    }

    @Test
    fun `a refId pointing at a non-clipPath element resolves to None`() {
        // The id resolves to a <rect>, not a <clipPath>: lenient-ignored.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "notClip")
                }
            }
        val scope = projectionTestScope(doc)
        val r = ClipProjection.project(scope, clipPath = ClipPathValue.Ref("notClip"), targetBounds = bounds)
        assertEquals(ClipResolution.None, r)
    }

    // ---- Hidden: empty clip region ---------------------------------------------

    @Test
    fun `an empty clipPath resolves to Hidden`() {
        val doc = docWithClip(id = "c") { /* no children */ }
        val scope = projectionTestScope(doc)
        val r = ClipProjection.project(scope, clipPath = ClipPathValue.Ref("c"), targetBounds = bounds)
        assertEquals(ClipResolution.Hidden, r, "an empty clip region renders nothing")
    }

    @Test
    fun `a clipPath whose only child lowers to nothing resolves to Hidden`() {
        val doc = docWithClip(id = "c") { circle(cx = 5f, cy = 5f, r = 5f) }
        val scope = projectionTestScope(doc, lower = clipSilhouetteLowering { _, _ -> null })
        val r = ClipProjection.project(scope, clipPath = ClipPathValue.Ref("c"), targetBounds = bounds)
        assertEquals(ClipResolution.Hidden, r)
    }

    // ---- Clipped: harvested via the injected lowering --------------------------

    @Test
    fun `a clipPath child lowered to a PathLike resolves to Clipped carrying its geometry`() {
        val doc = docWithClip(id = "c") { circle(cx = 5f, cy = 5f, r = 5f) }
        val lowered = stubPathLike(square(2f))
        val scope = projectionTestScope(doc, lower = clipSilhouetteLowering { _, _ -> lowered })
        val r = ClipProjection.project(scope, clipPath = ClipPathValue.Ref("c"), targetBounds = bounds)
        val def =
            when (r) {
                ClipResolution.None -> fail("expected Clipped, got None")
                ClipResolution.Hidden -> fail("expected Clipped, got Hidden")
                is ClipResolution.Masked -> fail("expected Clipped, got Masked")
                is ClipResolution.Clipped -> r.definition
            }
        val child = def.children.single()
        assertEquals(lowered.path, child.path, "the clip geometry is the lowered child's path")
        assertEquals(FillRule.NonZero, child.fillRule, "clip-rule defaults to nonzero")
        // USER_SPACE_ON_USE + identity clipPath transform -> child ctm is the lowered ctm.
        assertEquals(lowered.ctm, child.ctm)
        assertNull(def.intersect, "no clip-path on the <clipPath> element -> no chained intersect")
    }

    @Test
    fun `the child clip-rule cascades into the harvested ClipChild fillRule`() {
        val doc =
            docWithClip(id = "c") {
                circle(cx = 5f, cy = 5f, r = 5f, style = Style(clipRule = FillRule.EvenOdd))
            }
        val scope =
            projectionTestScope(
                doc,
                lower =
                    clipSilhouetteLowering {
                        _,
                        _,
                        ->
                        stubPathLike(square(2f)).copy(fillRule = FillRule.EvenOdd)
                    },
            )
        val r = ClipProjection.project(scope, clipPath = ClipPathValue.Ref("c"), targetBounds = bounds)
        val def =
            when (r) {
                ClipResolution.None -> fail("expected Clipped, got None")
                ClipResolution.Hidden -> fail("expected Clipped, got Hidden")
                is ClipResolution.Masked -> fail("expected Clipped, got Masked")
                is ClipResolution.Clipped -> r.definition
            }
        assertEquals(FillRule.EvenOdd, def.children.single().fillRule)
    }

    @Test
    fun `the lowering is invoked with visited extended by the resolved refId`() {
        val doc = docWithClip(id = "c") { circle(cx = 5f, cy = 5f, r = 5f) }
        val seenVisited = mutableListOf<Set<String>>()
        val scope =
            projectionTestScope(
                doc,
                lower =
                    clipSilhouetteLowering { _, visited ->
                        seenVisited += visited
                        stubPathLike(square(2f))
                    },
            )
        ClipProjection.project(scope, clipPath = ClipPathValue.Ref("c"), targetBounds = bounds)
        assertEquals(1, seenVisited.size, "the single clip child is lowered exactly once")
        assertTrue("c" in seenVisited.single(), "refId is added to visited before lowering children (cycle guard)")
    }
}

private fun docWithClip(
    id: String,
    children: context(com.parsleyj.vektor.build.ContainerScope) () -> Unit,
): SvgDocument =
    Build.document {
        svg(viewBox = null) {
            clipPath(id = id, block = children)
        }
    }

private fun square(side: Float): PathData =
    PathData(
        persistentListOf(
            PathCommand.MoveTo(0f, 0f),
            PathCommand.LineTo(side, 0f),
            PathCommand.LineTo(side, side),
            PathCommand.LineTo(0f, side),
            PathCommand.Close,
        ),
    )

private fun stubPathLike(path: PathData): PathLike =
    PathLike(
        nodeId = NodeId.mint(),
        ctm = Affine.identity(),
        path = path,
        fill = ResolvedPaint.None,
        fillRule = FillRule.NonZero,
        stroke = null,
        bounds = Rect(0f, 0f, 2f, 2f),
    )
