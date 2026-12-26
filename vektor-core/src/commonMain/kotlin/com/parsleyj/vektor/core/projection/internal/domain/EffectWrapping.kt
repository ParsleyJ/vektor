package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.internal.domain.PaintProjection
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.core.projection.ClipChild
import com.parsleyj.vektor.core.projection.ClipDefinition
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.MaskSpec
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.withCtm
import com.parsleyj.vektor.core.style.BlendMode
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.PaintOrderSlot
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.internal.domain.resolved
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/**
 * The leaf post-effects stage (split from `ProjectGeometry.kt`): given a
 * raw geometry [Renderable], apply everything the element's style layers on
 * TOP of it — `filter`, `mask`, and `marker-*`.
 *
 * A stateless collaborator of `BasicShapesProjectGeometry`. Where
 * [ShapeProjection] / [ImageProjection] / the `<text>` lowering answer "what shape
 * is this element", this object answers "what is wrapped around it", and the
 * order it does so in IS the SVG compositing stack — see [wrap].
 *
 * Every wrap here re-enters the walk through the [ProjectionScope] seams
 * (mask children, `feImage` fragments, marker bodies), never through the
 * projector directly.
 *
 * **Gotcha:** all three wraps are no-ops in [ProjectionMode.ClipSilhouette] —
 * see [ProjectionScope.lower] for the rule.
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
     * Both wraps are no-ops in [ProjectionMode.ClipSilhouette] (see
     * [ProjectionScope.lower] for the rule), or when [raw] is `null`
     * (degenerate / culled shape). Consolidates the repeated nesting across
     * every leaf arm.
     *
     * [referenceBounds] is the box that bounding-box units of the mask and the
     * filter resolve against. It differs from the box of [raw] when [raw] holds
     * markers: they are drawn with the element but are not part of its geometry.
     */
    internal fun wrap(
        style: Style,
        raw: Renderable?,
        scope: ProjectionScope,
        mode: ProjectionMode,
        referenceBounds: Rect? = raw?.localBounds,
    ): Renderable? {
        if (raw == null || referenceBounds == null || mode == ProjectionMode.ClipSilhouette) {
            return raw
        }
        return wrapWithMask(style, wrapWithFilter(style, raw, scope, referenceBounds), scope, referenceBounds)
    }

    /**
     * Put [shape] and its markers into one group that stands for the element:
     * the group carries the shape's node id, CTM, clip, opacity and blend mode,
     * so each of them covers fill, stroke and markers together, once.
     *
     * The children follow `paint-order`: the slots before `markers` in one part,
     * the markers, then the slots after `markers` in a second part. Each part is
     * [shape] itself, under the same node id, reduced to its own paints; a part
     * without slots is left out.
     *
     * Returns [shape] unchanged when it is `null` (degenerate shape), when it is
     * hidden, when no marker is set or placed, and in
     * [ProjectionMode.ClipSilhouette] — see [ProjectionScope.lower] for the rule.
     */
    internal fun withMarkers(
        shape: PathLike?,
        style: Style,
        scope: ProjectionScope,
        mode: ProjectionMode,
    ): Renderable? {
        if (shape == null || !shape.visible || mode == ProjectionMode.ClipSilhouette || !style.hasMarkers) {
            return shape
        }
        val markers = expandMarkers(style, shape.path, scope)
        if (markers.isEmpty()) {
            return shape
        }
        val part = shape.copy(ctm = Affine.identity(), opacity = 1f, clip = null, blendMode = BlendMode.Normal)
        val paintOrder = style.resolved().paintOrder
        val below = paintOrder.takeWhile { slot -> slot != PaintOrderSlot.MARKERS }
        val above = paintOrder.drop(below.size + 1)
        val children = (listOfNotNull(part.painting(below)) + markers + listOfNotNull(part.painting(above))).toPersistentList()
        return Container(
            nodeId = shape.nodeId,
            ctm = shape.ctm,
            children = children,
            bounds = unionMappedBounds(children),
            opacity = shape.opacity,
            clip = shape.clip,
            blendMode = shape.blendMode,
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
     * Returns `null` when the mask resolves to
     * [MaskProjection.MaskResolution.Hidden] (empty `<mask>` →
     * fully-transparent coverage → element renders nothing).
     *
     * The wrapper container inherits [child]'s [Renderable.ctm]; the
     * wrapped child's CTM is reset to identity (it already carries its
     * own transform). Bounds equal [child]'s local bounds — a mask does
     * not geometrically expand the content.
     *
     * [ProjectionScope.visited] is threaded through [MaskProjection.project] so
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
        child: Renderable,
        scope: ProjectionScope,
        referenceBounds: Rect,
    ): Renderable? {
        val maskSpec =
            when (
                val mask =
                    MaskProjection.project(
                        scope,
                        style.mask,
                        referenceBounds,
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
            bounds = child.localBounds,
            opacity = 1f,
            clip = null,
            mask = maskSpec,
        )
    }

    /**
     * Wrap [child] in a synthetic 1-child [Container] carrying the resolved
     * effect when the source [style] references a filter that resolves
     * successfully. Returns [child] unchanged when:
     *   - `style.filter` is null (no filter reference), or
     *   - the filter reference cannot be resolved (an issue is already
     *     reported inside [FilterProjection.project]).
     *
     * The wrapper inherits [child]'s [Renderable.ctm] as the container CTM
     * and uses an identity transform for the child itself (the child already
     * carries its own CTM); bounds are the child's local bounds outset by
     * the effect's spread.
     *
     * **Element opacity hoist:** the compositing opacity of a filtered
     * [PathLike], or of the group it forms with its markers, is carried instead
     * of paint-folded (see [ShapeProjection]) and moves onto the wrapper's
     * [Container.opacity], mirroring how a filtered `<g>` carries opacity and
     * effect on the same container. The render seam then applies it to the
     * FILTERED result (SVG rendering model: filter, then group opacity), so
     * alpha-sensitive primitives read the element's intrinsic alpha.
     */
    private fun wrapWithFilter(
        style: Style,
        child: Renderable,
        scope: ProjectionScope,
        referenceBounds: Rect,
    ): Renderable {
        val effect =
            FilterProjection.project(
                scope,
                style.filter,
                subjectBounds = referenceBounds,
                currentColor = PaintProjection.projectColorForCurrentColor(style.resolved()),
            ) ?: return child
        return Container(
            nodeId = child.nodeId,
            ctm = child.ctm,
            children = persistentListOf(withoutHoistedOpacity(child).withCtm(Affine.identity())),
            bounds = FilterProjection.outsetBounds(child.localBounds, effect),
            opacity = hoistedOpacity(child),
            clip = null,
            effect = effect,
        )
    }

    /**
     * Project the `<marker>` symbol instances for one shape with the geometry
     * [shapePath] and the style [style]: one [Renderable] per (placement, vertex)
     * pair, in the shape's own coordinate system.
     *
     * Synthesis delegates to [MarkerProjection.expandTagged], whose synthesised
     * `<g>` nodes are each re-projected through [ProjectionScope.lower] back into
     * [Renderable]s.
     */
    private fun expandMarkers(
        style: Style,
        shapePath: PathData,
        scope: ProjectionScope,
    ): List<Renderable> {
        // Derive the viewport rect for marker length resolution: use the root
        // viewBox when present, fall back to a unit viewport (markers with only
        // USER/PX lengths are unaffected; % lengths would be resolved against zero).
        val viewport = scope.rootViewBox ?: Rect(0f, 0f, 0f, 0f)
        val syntheticNodes =
            MarkerProjection.expandTagged(
                doc = scope.doc,
                shapePath = shapePath,
                resolvedStyle = style.resolved(),
                viewport = viewport,
                visited = scope.visited,
                onIssue = scope.onIssue,
            )
        // Project each synthetic node with visited + the markerId that produced it,
        // so any self-referencing content inside the marker body is caught by the
        // cycle guard on the next expansion call (recursive markers).
        // Apply the overflow clip directly rather than via a document-lookup
        // clip-path reference, since projection-time synthetic nodes are not
        // registered in the SvgDocument (unlike ExpandUses pre-pass nodes).
        return syntheticNodes.mapNotNull { instance ->
            val renderable =
                scope.lower(instance.node, scope.visited + instance.markerId, ProjectionMode.Rendered)
            val clipBox = instance.clipBox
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

/** This shape reduced to the paints of [slots], or `null` when there are none. */
private fun PathLike.painting(slots: List<PaintOrderSlot>): PathLike? =
    if (slots.isEmpty()) {
        null
    } else {
        copy(
            fill =
                if (PaintOrderSlot.FILL in slots) {
                    fill
                } else {
                    ResolvedPaint.None
                },
            stroke =
                if (PaintOrderSlot.STROKE in slots) {
                    stroke
                } else {
                    null
                },
        )
    }

/**
 * The compositing opacity a filtered node hands to its effect wrapper: the one
 * of a shape, with or without its markers. Images and text keep theirs.
 */
private fun hoistedOpacity(node: Renderable): Float =
    when (node) {
        is PathLike -> node.opacity

        is Container -> node.opacity

        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> 1f
    }

/** [node] without the opacity that [hoistedOpacity] took from it. */
private fun withoutHoistedOpacity(node: Renderable): Renderable =
    when (node) {
        is PathLike -> node.copy(opacity = 1f)

        is Container -> node.copy(opacity = 1f)

        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> node
    }
