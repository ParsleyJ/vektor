package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.document.projection.internal.domain.ctmOf

/**
 * The single recursion back-edge into the projection walk.
 *
 * Every collaborator that must re-enter the walk — clip-path children, mask
 * children, `feImage` fragments, `<marker>` bodies — goes through this seam
 * instead of holding a reference to [BasicShapesProjectGeometry], so the
 * collaborators stay stateless and independently readable.
 *
 * [mode] selects the entry point, and the two entries differ in more than the
 * wraps they apply:
 * - [ProjectionMode.Rendered] routes through the FULL entry — the per-subtree
 *   memo, the viewport-cull gate, and the slot gate.
 * - [ProjectionMode.ClipSilhouette] BYPASSES all three and lowers the node
 *   directly, because a clip child contributes only silhouette geometry and
 *   its result must not be memoized under a key that ignores the clip chain.
 */
internal fun interface NodeLowering {
    /** Project [node] under [ctx] with accumulated [parentCtm] and cycle-guard [visited], in [mode]. */
    public fun lower(
        node: SvgNode,
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
        mode: ProjectionMode,
    ): Renderable?
}

/**
 * Everything a projection collaborator needs about *where in the walk it is*:
 * the per-invocation [ctx], the accumulated [parentCtm], the reference-cycle
 * guard [visited], and — derived from all three — the lowering seams that let
 * a collaborator re-enter the walk without depending on the projector.
 *
 * One instance is built per node by [BasicShapesProjectGeometry]; it is
 * immutable and carries no projection state of its own (the memo lives in
 * `ProjectionCache`, reachable only through [NodeLowering]).
 *
 * **Why this exists:** before this scope the same three values plus a freshly
 * allocated lowering lambda were threaded as four separate parameters into
 * every geometry/effect helper, which is what pushed those helpers past the
 * long-parameter-list gate and made the seams hard to see. Bundling them makes
 * "which state does this helper touch" a one-line answer: `scope`.
 *
 * @property ctx the per-invocation walk context (document, issue sink, cache-key constants).
 * @property parentCtm the accumulated parent CTM, used for the cull basis and
 *   the non-scaling stroke width; never stored on a [Renderable].
 * @property visited the ids on the current reference-resolution chain (clip,
 *   mask, `feImage`, marker), empty on the normal rendering walk.
 */
internal class ProjectionScope(
    internal val ctx: ProjectionContext,
    internal val parentCtm: Affine,
    internal val visited: Set<String>,
    private val lowering: NodeLowering,
    internal val mode: ProjectionMode = ProjectionMode.Rendered,
) {
    /** The document being projected — id lookups for clip, mask, paint servers and filters. */
    internal val doc: SvgDocument get() = ctx.doc

    /** The runtime-issue sink for this walk. */
    internal val onIssue: WalkIssues get() = ctx.onIssue

    /**
     * The size of the nearest viewport around this scope's node, or `null` when
     * the document states none: what the percentages of the node measure, its
     * `transform-origin` for one (SVG2 `transform-box: view-box`).
     */
    internal val viewport: Size? get() = ctx.viewport

    /** This scope for content in [viewport], placed by [placement]. */
    internal fun inside(
        viewport: Size?,
        placement: Affine = Affine.identity(),
    ): ProjectionScope =
        ProjectionScope(
            ctx = ctx.inside(viewport = viewport),
            parentCtm = parentCtm * placement,
            visited = visited,
            lowering = lowering,
            mode = mode,
        )

    /**
     * The single recursion back-edge into the projection walk (target shape):
     * re-enter the walk for [node] with the cycle-guard
     * [visited] set, in [mode], reusing this scope's [ctx]. [node] is placed inside
     * this scope's node: its absolute CTM is [parentCtm] times its own [ctmOf], the
     * matrix it is drawn with.
     * Delegates to the injected [NodeLowering], allocated once per projector.
     *
     * **The Rendered-vs-ClipSilhouette rule (the one canonical statement).**
     * [mode] selects the entry point, and the two entries differ in more than
     * the wraps they apply:
     * - [ProjectionMode.Rendered] routes through the FULL entry — the
     *   per-subtree memo, the viewport-cull gate, and the slot gate. Mask
     *   children and `feImage` fragments and marker bodies use this: they
     *   contribute full pixel coverage, not only silhouette geometry.
     * - [ProjectionMode.ClipSilhouette] BYPASSES all three and lowers the node
     *   directly. Per SVG spec, `filter`/`mask`/`marker`/`opacity` have NO
     *   effect on `<clipPath>` children — they contribute only their silhouette
     *   geometry — and a clip child's result must not be memoized under a key
     *   that ignores the clip chain. Only the child's own clip can add a
     *   compositing wrapper.
     *
     * Every collaborator re-entering the walk ([ClipProjection], [MaskProjection],
     * the `feImage` fragment path in [FilterProjection], and marker expansion in
     * [EffectWrapping]) goes through here rather than holding a reference to
     * [BasicShapesProjectGeometry]; the per-mode contract above is stated once,
     * here, and referenced by the collaborators.
     */
    internal fun lower(
        node: SvgNode,
        visited: Set<String>,
        mode: ProjectionMode,
    ): Renderable? {
        val drawn = node.withoutCopyGroup(viewport = viewport)
        return lowering.lower(
            node = drawn,
            ctx = ctx,
            parentCtm = parentCtm * ctmOf(node = drawn, viewport = viewport),
            visited = visited,
            mode = mode,
        )
    }
}
