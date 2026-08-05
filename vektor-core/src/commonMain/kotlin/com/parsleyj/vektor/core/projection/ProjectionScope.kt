package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.projection.internal.ClipChildLowering
import com.parsleyj.vektor.core.projection.internal.FragmentLowering
import com.parsleyj.vektor.core.projection.internal.MaskChildLowering
import kotlinx.collections.immutable.persistentListOf

/**
 * The single recursion back-edge into the projection walk (#267).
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
    fun lower(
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
 * **Why this exists:** before #267 the same three values plus a freshly
 * allocated lowering lambda were threaded as four separate parameters into
 * every geometry/effect helper, which is what pushed those helpers past the
 * long-parameter-list gate and made the seams hard to see. Bundling them makes
 * "which state does this helper touch" a one-line answer: `scope`.
 *
 * **Gotcha:** the lowering accessors ([clipChildren], [maskChildren],
 * [fragments]) each allocate on call, exactly as the per-node factory members
 * they replaced did. Call them where the collaborator needs them, not eagerly.
 *
 * @property ctx the per-invocation walk context (document, issue sink, cache-key constants).
 * @property parentCtm the accumulated parent CTM, used for the cull basis and
 *   for mapping stroke paint servers; never stored on a [Renderable].
 * @property visited the ids on the current reference-resolution chain (clip,
 *   mask, `feImage`, marker), empty on the normal rendering walk.
 */
internal class ProjectionScope(
    val ctx: ProjectionContext,
    val parentCtm: Affine,
    val visited: Set<String>,
    private val lowering: NodeLowering,
) {
    /** The document being projected — id lookups for clip, mask, paint servers and filters. */
    val doc: SvgDocument get() = ctx.doc

    /** The runtime-issue sink for this walk. */
    val onIssue: IssueSink get() = ctx.onIssue

    /**
     * The root `<svg>` viewBox, or `null` when the document declares none.
     * The reference box for `transform-origin` pivots and marker length
     * resolution (SVG2 `transform-box: view-box`).
     */
    val rootViewBox: Rect? get() = ctx.doc.root.viewBox

    /**
     * The `<clipPath>`-child lowering for this scope: projects a clip child in
     * [ProjectionMode.ClipSilhouette].
     *
     * Per SVG spec, `filter` (like `fill`/`stroke`/`opacity`) has NO effect on
     * `<clipPath>` children — they contribute only their silhouette geometry.
     * Skipping the effect wraps also ensures the projected `PathLike` is not
     * promoted to a `Container` (which `ClipProjection` would then drop as
     * `is Container`, producing a spurious `ClipResolution.Hidden`).
     */
    fun clipChildren(): ClipChildLowering =
        ClipChildLowering { node, chain -> lowering.lower(node, ctx, parentCtm, chain, ProjectionMode.ClipSilhouette) }

    /**
     * The `<mask>`-child lowering for this scope: projects a mask child through
     * the full walk (memo, cull gate and slot gate included) in
     * [ProjectionMode.Rendered].
     *
     * Mask children ARE projected with filters — they contribute full pixel
     * coverage, not only silhouette geometry. This is the key distinction from
     * [clipChildren].
     */
    fun maskChildren(): MaskChildLowering =
        MaskChildLowering { node, chain -> lowering.lower(node, ctx, parentCtm, chain, ProjectionMode.Rendered) }

    /**
     * The `feImage` fragment lowering for this scope (issue #214): looks the
     * target id up in the document, guards recursion through [visited] (a
     * repeated id — self-recursive or mutually-recursive `feImage` chains —
     * returns `null`, disabling the primitive), and projects the referenced
     * element in its own user space.
     */
    fun fragments(): FragmentLowering =
        FragmentLowering { id ->
            if (id in visited) {
                onIssue.report(
                    SvgIssue(Severity.Warning, "feImage href '#$id' is recursive; primitive disabled", null),
                )
                null
            } else {
                doc.elementsById[id]
                    ?.let { target -> lowerGuarded(target, id) }
                    ?.let { persistentListOf(it) }
            }
        }

    /**
     * Project [node] through the full walk with [guardId] added to the
     * reference-cycle guard.
     *
     * Used where a projection-time synthetic subtree is re-entered (marker
     * bodies, `feImage` fragments): any self-reference inside that subtree is
     * caught by the guard on the next expansion instead of recursing forever.
     */
    fun lowerGuarded(
        node: SvgNode,
        guardId: String,
    ): Renderable? = lowering.lower(node, ctx, parentCtm, visited + guardId, ProjectionMode.Rendered)
}
