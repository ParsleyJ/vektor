package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.core.projection.internal.domain.ClipProjection.ClipResolution
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import com.parsleyj.vektor.build.document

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
    private val bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f)

    // ---- None: the lenient corners ---------------------------------------------

    @Test
    fun `a null refId resolves to None`() {
        val doc = docWithClip(id = "c") { circle(cx = 5f, cy = 5f, r = 5f) }
        // No clip-path form means the lowering seam is never consulted, so the
        // default fail-on-invoke stub from projectionTestScope is sufficient.
        val scope = projectionTestScope(doc = doc)
        val r = ClipProjection.project(scope = scope, clipPath = null, targetBounds = bounds)
        assertEquals(expected = ClipResolution.None, actual = r)
    }

    @Test
    fun `a cyclic refId already in visited resolves to None`() {
        val doc = docWithClip(id = "c") { circle(cx = 5f, cy = 5f, r = 5f) }
        val scope = projectionTestScope(doc = doc, visited = setOf(element = "c"))
        val r = ClipProjection.project(scope = scope, clipPath = ClipPathValue.Ref(id = "c"), targetBounds = bounds)
        assertEquals(
            expected = ClipResolution.None,
            actual = r,
            message = "a reference cycle is leniently ignored, not Hidden",
        )
    }

    @Test
    fun `a missing refId resolves to None`() {
        val doc = docWithClip(id = "c") { circle(cx = 5f, cy = 5f, r = 5f) }
        val scope = projectionTestScope(doc = doc)
        val r =
            ClipProjection.project(
                scope = scope,
                clipPath = ClipPathValue.Ref(id = "absent"),
                targetBounds = bounds,
            )
        assertEquals(expected = ClipResolution.None, actual = r)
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
        val scope = projectionTestScope(doc = doc)
        val r =
            ClipProjection.project(
                scope = scope,
                clipPath = ClipPathValue.Ref(id = "notClip"),
                targetBounds = bounds,
            )
        assertEquals(expected = ClipResolution.None, actual = r)
    }

    // ---- Hidden: empty clip region ---------------------------------------------

    @Test
    fun `an empty clipPath resolves to Hidden`() {
        val doc = docWithClip(id = "c") { /* no children */ }
        val scope = projectionTestScope(doc = doc)
        val r = ClipProjection.project(scope = scope, clipPath = ClipPathValue.Ref(id = "c"), targetBounds = bounds)
        assertEquals(expected = ClipResolution.Hidden, actual = r, message = "an empty clip region renders nothing")
    }

    @Test
    fun `a clipPath whose only child lowers to nothing resolves to Hidden`() {
        val doc = docWithClip(id = "c") { circle(cx = 5f, cy = 5f, r = 5f) }
        val scope = projectionTestScope(doc = doc, lower = clipSilhouetteLowering { _, _ -> null })
        val r = ClipProjection.project(scope = scope, clipPath = ClipPathValue.Ref(id = "c"), targetBounds = bounds)
        assertEquals(expected = ClipResolution.Hidden, actual = r)
    }

    // ---- Clipped: harvested via the injected lowering --------------------------

    @Test
    fun `a clipPath child lowered to a PathLike resolves to Clipped carrying its geometry`() {
        val doc = docWithClip(id = "c") { circle(cx = 5f, cy = 5f, r = 5f) }
        val lowered = stubPathLike(path = square(side = 2f))
        val scope = projectionTestScope(doc = doc, lower = clipSilhouetteLowering { _, _ -> lowered })
        val r = ClipProjection.project(scope = scope, clipPath = ClipPathValue.Ref(id = "c"), targetBounds = bounds)
        val def =
            when (r) {
                ClipResolution.None -> fail(message = "expected Clipped, got None")
                ClipResolution.Hidden -> fail(message = "expected Clipped, got Hidden")
                is ClipResolution.Masked -> fail(message = "expected Clipped, got Masked")
                is ClipResolution.Clipped -> r.definition
            }
        val child = def.children.single()
        assertEquals(
            expected = lowered.path,
            actual = child.path,
            message = "the clip geometry is the lowered child's path",
        )
        assertEquals(expected = FillRule.NonZero, actual = child.fillRule, message = "clip-rule defaults to nonzero")
        // USER_SPACE_ON_USE + identity clipPath transform -> child ctm is the lowered ctm.
        assertEquals(expected = lowered.ctm, actual = child.ctm)
        assertNull(actual = def.intersect, message = "no clip-path on the <clipPath> element -> no chained intersect")
    }

    @Test
    fun `the child clip-rule cascades into the harvested ClipChild fillRule`() {
        val doc =
            docWithClip(id = "c") {
                circle(cx = 5f, cy = 5f, r = 5f, style = Style(clipRule = FillRule.EvenOdd))
            }
        val scope =
            projectionTestScope(
                doc = doc,
                lower =
                    clipSilhouetteLowering {
                        _,
                        _,
                        ->
                        stubPathLike(path = square(side = 2f)).copy(fillRule = FillRule.EvenOdd)
                    },
            )
        val r = ClipProjection.project(scope = scope, clipPath = ClipPathValue.Ref(id = "c"), targetBounds = bounds)
        val def =
            when (r) {
                ClipResolution.None -> fail(message = "expected Clipped, got None")
                ClipResolution.Hidden -> fail(message = "expected Clipped, got Hidden")
                is ClipResolution.Masked -> fail(message = "expected Clipped, got Masked")
                is ClipResolution.Clipped -> r.definition
            }
        assertEquals(expected = FillRule.EvenOdd, actual = def.children.single().fillRule)
    }

    @Test
    fun `the lowering is invoked with visited extended by the resolved refId`() {
        val doc = docWithClip(id = "c") { circle(cx = 5f, cy = 5f, r = 5f) }
        val seenVisited = mutableListOf<Set<String>>()
        val scope =
            projectionTestScope(
                doc = doc,
                lower =
                    clipSilhouetteLowering { _, visited ->
                        seenVisited += visited
                        stubPathLike(path = square(side = 2f))
                    },
            )
        ClipProjection.project(scope = scope, clipPath = ClipPathValue.Ref(id = "c"), targetBounds = bounds)
        assertEquals(expected = 1, actual = seenVisited.size, message = "the single clip child is lowered exactly once")
        assertTrue(
            actual = "c" in seenVisited.single(),
            message = "refId is added to visited before lowering children (cycle guard)",
        )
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
        commands =
            persistentListOf(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.LineTo(x = side, y = 0f),
                PathCommand.LineTo(x = side, y = side),
                PathCommand.LineTo(x = 0f, y = side),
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
        bounds = Rect(x = 0f, y = 0f, width = 2f, height = 2f),
    )
