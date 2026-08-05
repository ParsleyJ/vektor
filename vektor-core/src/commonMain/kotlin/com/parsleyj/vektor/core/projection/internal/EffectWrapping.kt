package com.parsleyj.vektor.core.projection.internal

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.path.internal.ShapeGeometry
import com.parsleyj.vektor.core.projection.ClipChild
import com.parsleyj.vektor.core.projection.ClipDefinition
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.MaskSpec
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.ProjectionMode
import com.parsleyj.vektor.core.projection.ProjectionScope
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.withCtm
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.PaintOrderSlot
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.resolved
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/**
 * The leaf post-effects stage (#267, split from `ProjectGeometry.kt`): given a
 * raw geometry [Renderable], apply everything the element's style layers on
 * TOP of it — `filter`, `mask`, and `marker-*`.
 *
 * A stateless collaborator of `BasicShapesProjectGeometry`. Where
 * [ShapeProjection] / [ImageProjection] / [TextProjection] answer "what shape
 * is this element", this object answers "what is wrapped around it", and the
 * order it does so in IS the SVG compositing stack — see [wrap].
 *
 * Every wrap here re-enters the walk through the [ProjectionScope] seams
 * (mask children, `feImage` fragments, marker bodies), never through the
 * projector directly.
 *
 * **Gotcha:** all three wraps are no-ops in [ProjectionMode.ClipSilhouette].
 * Per SVG spec, `<clipPath>` children contribute only silhouette geometry, so
 * filter, mask and markers have no effect on them.
 */
internal object EffectWrapping {
    /**
     * Apply the leaf post-effects chain to [raw] in SVG compositing order:
     * filter first (innermost), then mask (outermost). The call sequence is:
     *
     * ```
     * mask( filter( raw ) )
     * ```
     *
     * Both wraps are no-ops in [ProjectionMode.ClipSilhouette] (clip-path
     * children bypass both filter and mask — they contribute only
     * silhouette geometry), or when [raw] is `null` (degenerate / culled
     * shape). Consolidates the repeated nesting across every leaf arm.
     *
     * **Gotcha:** [ProjectionMode.ClipSilhouette] also suppresses the mask wrap,
     * so `<clipPath>` children are never masked. This matches SVG spec §14:
     * only rendered content participates in masking.
     */
    fun wrap(
        style: Style,
        raw: Renderable?,
        scope: ProjectionScope,
        mode: ProjectionMode,
    ): Renderable? = wrapWithMask(style, wrapWithFilter(style, raw, scope, mode), scope, mode)

    /**
     * Append marker [Renderable]s alongside [shapeRenderable], if [style] carries
     * at least one of `marker-start` / `marker-mid` / `marker-end`.
     *
     * When no marker property is set (the common case), returns [shapeRenderable]
     * UNCHANGED — no allocation, byte-identical output.  When markers are present
     * but [pathLike] is `null` (the shape was culled/degenerate), also returns
     * [shapeRenderable] unchanged (there is no geometry to attach markers to).
     *
     * Paint order: per SVG §12.3, markers are drawn in `paint-order` order relative
     * to fill and stroke.  The resolved [PaintOrderSlot.MARKERS] position is read
     * from [style]; when it precedes both [PaintOrderSlot.FILL] and
     * [PaintOrderSlot.STROKE] the markers are placed BEFORE the shape in the
     * [Container]'s child list; otherwise they are placed AFTER (the default
     * `FILL, STROKE, MARKERS` order).
     *
     * The synthetic [Container] uses an identity CTM and carries the shape and
     * marker renderables as children, with [Renderable.localBounds] union as its
     * bounds.  The [shapeRenderable]'s own CTM is preserved (it remains on the
     * shape child).
     *
     * @param mode in [ProjectionMode.ClipSilhouette], marker expansion is skipped and
     *   [shapeRenderable] is returned unchanged. Per SVG spec, `<clipPath>` children
     *   contribute only their silhouette geometry — markers (like filter and mask) have
     *   no effect. Mirrors the silhouette guard in [wrapWithMask].
     */
    fun withMarkers(
        shapeRenderable: Renderable?,
        pathLike: PathLike?,
        style: Style,
        scope: ProjectionScope,
        mode: ProjectionMode,
    ): Renderable? {
        if (mode == ProjectionMode.ClipSilhouette) return shapeRenderable
        val resolved = style.resolved()
        if (resolved.markerStart == null && resolved.markerMid == null && resolved.markerEnd == null) {
            return shapeRenderable
        }
        if (pathLike == null) return shapeRenderable
        val markerRenderables = expandMarkers(style, pathLike.path, scope)
        if (markerRenderables.isEmpty()) return shapeRenderable
        val markersFirst =
            resolved.paintOrder.indexOf(PaintOrderSlot.MARKERS).let { markersIdx ->
                val fillIdx = resolved.paintOrder.indexOf(PaintOrderSlot.FILL)
                val strokeIdx = resolved.paintOrder.indexOf(PaintOrderSlot.STROKE)
                markersIdx < fillIdx && markersIdx < strokeIdx
            }
        val children =
            if (markersFirst) {
                (markerRenderables + listOfNotNull(shapeRenderable)).toPersistentList()
            } else {
                (listOfNotNull(shapeRenderable) + markerRenderables).toPersistentList()
            }
        val bounds =
            children.fold(Rect(0f, 0f, 0f, 0f)) { acc, child -> acc.union(child.localBounds) }
        return Container(
            nodeId = NodeId.mint(),
            ctm = Affine.identity(),
            children = children,
            bounds = bounds,
        )
    }

    /**
     * Wrap [child] in a synthetic single-child [Container] carrying the
     * resolved [MaskSpec] when the element's [style] references a mask
     * that resolves to [MaskProjection.MaskResolution.Masked].
     *
     * Returns the child unchanged when `style.mask` is `null` or `none`
     * ([MaskProjection.MaskResolution.None]).
     *
     * Returns `null` when:
     * - [child] is `null` (degenerate or culled leaf),
     * - [mode] is [ProjectionMode.ClipSilhouette] (caller is projecting a clip-path
     *   child; `<clipPath>` children skip masking per SVG spec §14), or
     * - the mask resolves to [MaskProjection.MaskResolution.Hidden] (empty
     *   `<mask>` → fully-transparent coverage → element renders nothing).
     *
     * The wrapper container inherits [child]'s [Renderable.ctm]; the
     * wrapped child's CTM is reset to identity (it already carries its
     * own transform). Bounds equal [child]'s local bounds — a mask does
     * not geometrically expand the content.
     *
     * [ProjectionScope.visited] is threaded through [MaskProjection.resolve] so
     * a mask that is itself masked (nested reference) still respects the cycle
     * guard.
     *
     * **Gotcha:** call this AFTER [wrapWithFilter]. The compositing
     * order is filter (innermost) → mask (outermost). Swapping them
     * causes the mask coverage to be derived from the pre-filter pixels,
     * which deviates from the SVG compositing stack.
     */
    private fun wrapWithMask(
        style: Style,
        child: Renderable?,
        scope: ProjectionScope,
        mode: ProjectionMode,
    ): Renderable? {
        child ?: return null
        if (mode == ProjectionMode.ClipSilhouette) return child
        val childBounds = child.localBounds
        val maskSpec =
            when (
                val mask =
                    MaskProjection.resolve(
                        scope.doc,
                        style.mask,
                        childBounds,
                        scope.visited,
                        scope.maskChildren(),
                        fontSize = style.resolved().fontSize,
                    )
            ) {
                MaskProjection.MaskResolution.None -> return child
                MaskProjection.MaskResolution.Hidden -> return null
                is MaskProjection.MaskResolution.Masked -> mask.spec
            }
        return Container(
            nodeId = child.nodeId,
            ctm = child.ctm,
            children = persistentListOf(child.withCtm(Affine.identity())),
            bounds = childBounds,
            opacity = 1f,
            clip = null,
            mask = maskSpec,
        )
    }

    /**
     * Wrap [child] in a synthetic 1-child [Container] carrying the resolved
     * effect when the source [style] references a filter that resolves
     * successfully. Returns [child] unchanged when:
     *   - [child] is null (degenerate leaf),
     *   - [mode] is [ProjectionMode.ClipSilhouette] (caller is projecting a clip child),
     *   - `style.filter` is null (no filter reference), or
     *   - the filter reference cannot be resolved (an issue is already
     *     reported inside [FilterProjection.resolve]).
     *
     * The wrapper inherits [child]'s [Renderable.ctm] as the container CTM
     * and uses an identity transform for the child itself (the child already
     * carries its own CTM); bounds are the child's local bounds outset by
     * the effect's spread.
     *
     * **Element opacity hoist (issue #198):** a filtered [PathLike]'s
     * compositing [PathLike.opacity] (carried instead of paint-folded when a
     * filter is referenced — see [ShapeProjection]) moves onto the wrapper's
     * [Container.opacity], mirroring how a filtered `<g>` carries opacity and
     * effect on the same container. The render seam then applies it to the
     * FILTERED result (SVG rendering model: filter, then group opacity), so
     * alpha-sensitive primitives read the element's intrinsic alpha.
     */
    private fun wrapWithFilter(
        style: Style,
        child: Renderable?,
        scope: ProjectionScope,
        mode: ProjectionMode,
    ): Renderable? {
        child ?: return null
        if (mode == ProjectionMode.ClipSilhouette) return child
        val childBounds = child.localBounds
        val effect =
            FilterProjection.resolve(
                scope.doc,
                style.filter,
                scope.onIssue,
                subjectBounds = childBounds,
                viewport = scope.rootViewBox,
                fragments = scope.fragments(),
            ) ?: return child
        val wrappedChild = child.withCtm(Affine.identity())
        val groupOpacity: Float
        val filteredChild: Renderable
        if (wrappedChild is PathLike && wrappedChild.opacity < 1f) {
            groupOpacity = wrappedChild.opacity
            filteredChild = wrappedChild.copy(opacity = 1f)
        } else {
            groupOpacity = 1f
            filteredChild = wrappedChild
        }
        return Container(
            nodeId = child.nodeId,
            ctm = child.ctm,
            children = persistentListOf(filteredChild),
            bounds = FilterProjection.outsetBounds(childBounds, effect),
            opacity = groupOpacity,
            clip = null,
            effect = effect,
        )
    }

    /**
     * Project the `<marker>` symbol instances for one marker-bearing leaf whose
     * geometry is [shapePath] and resolved style is [style] (#185). Returns the
     * synthesised marker [Renderable]s — one per (placement, vertex) pair — ready to
     * be appended after the shape's own renderable so markers paint on top; or the
     * empty list when the leaf carries no marker reference.
     *
     * Gated on [style] carrying at least one of `marker-start` / `marker-mid` /
     * `marker-end`: when all three are unset (the common case) this returns empty
     * WITHOUT touching [MarkerProjection], so un-markered shapes project
     * byte-identically to the pre-#185 path. When a ref is present, synthesis
     * delegates to [MarkerProjection.expandTagged], whose synthesised `<g>` nodes
     * are each re-projected through [ProjectionScope.lowerGuarded] back into
     * [Renderable]s.
     */
    private fun expandMarkers(
        style: Style,
        shapePath: PathData,
        scope: ProjectionScope,
    ): List<Renderable> {
        val resolved = style.resolved()
        if (resolved.markerStart == null && resolved.markerMid == null && resolved.markerEnd == null) {
            return emptyList()
        }
        // Derive the viewport rect for marker length resolution: use the root
        // viewBox when present, fall back to a unit viewport (markers with only
        // USER/PX lengths are unaffected; % lengths would be resolved against zero).
        val viewport = scope.rootViewBox ?: Rect(0f, 0f, 0f, 0f)
        val syntheticNodes =
            MarkerProjection.expandTagged(
                doc = scope.doc,
                shapePath = shapePath,
                resolvedStyle = resolved,
                viewport = viewport,
                visited = scope.visited,
                onIssue = scope.onIssue,
            )
        // Project each synthetic node with visited + the markerId that produced it,
        // so any self-referencing content inside the marker body is caught by the
        // cycle guard on the next expansion call (recursive markers, #185).
        // Apply the overflow clip directly rather than via a document-lookup
        // clip-path reference, since projection-time synthetic nodes are not
        // registered in the SvgDocument (unlike ExpandUses pre-pass nodes).
        return syntheticNodes.mapNotNull { (g, markerId, clipBox) ->
            val renderable = scope.lowerGuarded(g, markerId)
            if (clipBox != null && renderable is Container) {
                val clipChild =
                    ClipChild(
                        path = ShapeGeometry.sharpRectPath(clipBox.x, clipBox.y, clipBox.width, clipBox.height),
                        ctm = Affine.identity(),
                        fillRule = FillRule.NonZero,
                    )
                renderable.copy(clip = ClipDefinition(children = persistentListOf(clipChild)))
            } else {
                renderable
            }
        }
    }
}
