package com.parsleyj.vektor.core.projection.internal

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.projection.NodeLowering
import com.parsleyj.vektor.core.projection.ProjectionContext
import com.parsleyj.vektor.core.projection.ProjectionMode
import com.parsleyj.vektor.core.projection.ProjectionScope
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.ViewportCulling
import com.parsleyj.vektor.core.projection.computeDefsEpochForDoc
import kotlin.test.fail

/**
 * Build a [ProjectionScope] for a direct-collaborator unit test (target shape,
 * arch-review-2), without standing up the full `BasicShapesProjectGeometry`
 * walk.
 *
 * Assembles a [ProjectionContext] with the same per-walk constants the real
 * projector computes ([computeDefsEpochForDoc], [ViewportCulling.bucketFor]) so
 * a scope-taking resolver ([ClipProjection] / [MaskProjection] /
 * [FilterProjection]) or a re-entering collaborator ([ShapeProjection] /
 * [ContainerProjection] / [EffectWrapping]) sees the same environment it would
 * in production.
 *
 * [lower] defaults to a fail-on-invoke [NodeLowering]: a test that expects its
 * collaborator NOT to re-enter the walk gets a loud failure if it does. A test
 * that DOES exercise re-entry passes its own stub (observing the `node`,
 * `visited`, and `mode` arguments, and returning a canned [Renderable]).
 *
 * @param doc the document the scope resolves ids against.
 * @param visited the cycle-guard set on the current reference chain (empty on
 *   the normal walk).
 * @param parentCtm the accumulated parent CTM (identity for a root-level test).
 * @param onIssue the runtime-issue sink (defaults to [NoopIssueSink]).
 * @param lower the recursion back-edge (defaults to a fail-on-invoke stub).
 */
internal fun projectionTestScope(
    doc: SvgDocument,
    visited: Set<String> = emptySet(),
    parentCtm: Affine = Affine.identity(),
    onIssue: IssueSink = NoopIssueSink,
    lower: NodeLowering = NodeLowering { _, _, _, _, _ -> fail("ProjectionScope.lower must not be invoked in this test") },
): ProjectionScope {
    val isSlot: (SvgNode) -> Boolean = { false }
    val ctx =
        ProjectionContext(
            doc = doc,
            isSlot = isSlot,
            onIssue = onIssue,
            defsEpoch = computeDefsEpochForDoc(doc),
            isSlotToken = isSlot,
            viewportBucket = ViewportCulling.bucketFor(null),
        )
    return ProjectionScope(ctx, parentCtm, visited, lower)
}

/**
 * Build a [NodeLowering] that only accepts [ProjectionMode.ClipSilhouette]
 * invocations, delegating to [action] with just the `(node, visited)` pair —
 * the shape of the deleted `ClipChildLowering` fun interface this seam
 * replaces. A `<clipPath>` child re-enters the walk ONLY in silhouette mode
 * (see [ProjectionScope.lower]'s KDoc for the rule), so a call in
 * [ProjectionMode.Rendered] fails the test loudly rather than silently
 * exercising the wrong branch.
 *
 * Shared by every collaborator test that stubs clip-child lowering
 * ([ClipResolutionUnitTest], [ClipShapeProjectionTest]).
 */
internal fun clipSilhouetteLowering(action: (node: SvgNode, visited: Set<String>) -> Renderable?): NodeLowering =
    NodeLowering { node, _, _, visited, mode ->
        when (mode) {
            ProjectionMode.ClipSilhouette -> action(node, visited)
            ProjectionMode.Rendered -> fail("a clip-path child must be lowered in ClipSilhouette mode, not Rendered")
        }
    }

/**
 * Build a [NodeLowering] that only accepts [ProjectionMode.Rendered]
 * invocations, delegating to [action] with just the `(node, visited)` pair —
 * the shape of the deleted `MaskChildLowering` fun interface this seam
 * replaces. Mask children, `feImage` fragments, and marker bodies all
 * re-enter the walk through the FULL entry (see [ProjectionScope.lower]'s
 * KDoc for the rule), so a call in [ProjectionMode.ClipSilhouette] fails the
 * test loudly rather than silently exercising the wrong branch.
 *
 * Shared by every collaborator test that stubs a full-walk child lowering
 * ([MaskResolutionUnitTest], [EffectWrappingTest]).
 */
internal fun renderedLowering(action: (node: SvgNode, visited: Set<String>) -> Renderable?): NodeLowering =
    NodeLowering { node, _, _, visited, mode ->
        when (mode) {
            ProjectionMode.Rendered -> action(node, visited)
            ProjectionMode.ClipSilhouette -> fail("this collaborator must be lowered in Rendered mode, not ClipSilhouette")
        }
    }
