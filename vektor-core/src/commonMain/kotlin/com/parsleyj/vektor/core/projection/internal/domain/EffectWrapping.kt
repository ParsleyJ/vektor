package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.internal.domain.PaintProjection
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.scene.projection.ClipChild
import com.parsleyj.vektor.scene.projection.ClipDefinition
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.MaskSpec
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.document.style.BlendMode
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.PaintOrderSlot
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.internal.domain.resolved
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/**
 * The leaf post-effects stage (split from `ProjectGeometry.kt`): given a
 * raw geometry [Renderable], apply everything the element's style layers on
 * TOP of it — `filter`, `mask`, and `marker-*`.
 *
 * A stateless collaborator of `BasicShapesProjectGeometry`. Where
 * [ShapeProjection] / [ImageProjection] / the `<text>` lowering answer "what shape
 * is this element", this object answers "what is wrapped around it": at most one
 * group, see [wrap].
 *
 * Every wrap here re-enters the walk through the [ProjectionScope] seams
 * (mask children, `feImage` fragments, marker bodies), never through the
 * projector directly.
 *
 * **Gotcha:** both functions do nothing in [ProjectionMode.ClipSilhouette] —
 * see [ProjectionScope.lower] for the rule.
 */
internal object EffectWrapping {
    /** Put glyph coverage outside filters and authored masks, with opacity and blend on the outside. */
    internal fun withGlyphClip(
        raw: Renderable?,
        mask: MaskSpec?,
        style: Style,
    ): Renderable? {
        if (raw == null || mask == null) {
            return raw
        }
        return withGlyphClip(group = raw.asGroup(blendMode = style.resolved().mixBlendMode), mask = mask)
    }

    /** Put glyph coverage around a container, preserving its authored mask. */
    internal fun withGlyphClip(
        group: Container,
        mask: MaskSpec?,
    ): Container {
        if (mask == null) {
            return group
        }
        val content = group.copy(ctm = Affine.identity(), opacity = 1f, blendMode = BlendMode.Normal, mask = null)
        val glyph =
            Container(
                nodeId = group.nodeId,
                ctm = Affine.identity(),
                children = persistentListOf(content),
                bounds = group.bounds,
                mask = mask,
            )
        return if (group.mask == null) {
            glyph.copy(ctm = group.ctm, opacity = group.opacity, blendMode = group.blendMode)
        } else {
            Container(
                nodeId = group.nodeId,
                ctm = group.ctm,
                children = persistentListOf(glyph),
                bounds = group.bounds,
                opacity = group.opacity,
                blendMode = group.blendMode,
                mask = group.mask,
            )
        }
    }

    /**
     * Put [raw] into a group that carries everything the element's [style] composites: opacity,
     * clip, blend mode, mask and filter, the same as a `<g>` does. The renderer applies them in
     * the order of SVG's rendering model: filter, opacity, mask, blend, with the clip around them.
     * So alpha-sensitive filter primitives read the element's own alpha, and the clip cuts the
     * filter's result.
     *
     * [effectName] is the element's `vk:effect` name (ADR-0037): its shader step joins the
     * filter graph — on [FilterInputSpec.SourceGraphic] alone, or appended after the filter's
     * last node when the element also has `filter`.
     *
     * An element that is a group already, because of its markers ([withMarkers]), takes the mask
     * and the filter itself. [raw] is returned unchanged when it needs no group:
     *   - with neither a filter, nor a mask, nor an effect, unless it is an image or a text with
     *     a blend mode, which only a group can carry; one that can't be resolved counts as absent;
     *   - in [ProjectionMode.ClipSilhouette] (see [ProjectionScope.lower] for the rule).
     *
     * Returns `null` when [raw] is `null` (degenerate / culled shape) and when the mask is empty:
     * no coverage, so the element draws nothing.
     *
     * Bounding-box units of the mask and the filter measure the geometry of [raw], without its
     * stroke and markers ([objectBoundingBox]).
     */
    internal fun wrap(
        style: Style,
        raw: Renderable?,
        scope: ProjectionScope,
        mode: ProjectionMode,
        effectName: String?,
    ): Renderable? {
        if (raw == null || mode == ProjectionMode.ClipSilhouette) {
            return raw
        }
        val hasEffect = style.filter != null || style.mask != null || effectName != null
        return if (hasEffect || raw.needsGroupToBlend(style = style)) {
            withEffects(style = style, raw = raw, scope = scope, effectName = effectName)
        } else {
            raw
        }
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
        val markers = expandMarkers(style = style, shapePath = shape.path, scope = scope)
        if (markers.isEmpty()) {
            return shape
        }
        val part = shape.copy(ctm = Affine.identity(), opacity = 1f, clip = null, blendMode = BlendMode.Normal)
        val paintOrder = style.resolved().paintOrder
        val below = paintOrder.takeWhile { slot -> slot != PaintOrderSlot.MARKERS }
        val above = paintOrder.drop(n = below.size + 1)
        val children =
            (
                listOfNotNull(element = part.painting(slots = below)) + markers +
                    listOfNotNull(element = part.painting(slots = above))
            ).toPersistentList()
        return Container(
            nodeId = shape.nodeId,
            ctm = shape.ctm,
            children = children,
            bounds = unionMappedBounds(children = children),
            opacity = shape.opacity,
            clip = shape.clip,
            blendMode = shape.blendMode,
        )
    }

    /** The rest of [wrap], for an element with a filter, a mask, an effect or a blend mode it cannot hold. */
    private fun withEffects(
        style: Style,
        raw: Renderable,
        scope: ProjectionScope,
        effectName: String?,
    ): Renderable? {
        val resolved = style.resolved()
        val referenceBounds = raw.objectBoundingBox() ?: raw.localBounds
        val effect =
            FilterProjection.appendShaderStep(
                graph =
                    FilterProjection.project(
                        scope = scope,
                        filter = style.filter,
                        subjectBounds = referenceBounds,
                        currentColor = PaintProjection.projectColorForCurrentColor(resolved = resolved),
                    ),
                effect = effectName,
            )
        val mask =
            when (
                val resolution =
                    MaskProjection.project(
                        scope = scope,
                        mask = style.mask,
                        targetBounds = referenceBounds,
                        fontSize = resolved.fontSize,
                    )
            ) {
                MaskProjection.MaskResolution.None -> null
                MaskProjection.MaskResolution.Hidden -> return null
                is MaskProjection.MaskResolution.Masked -> resolution.spec
            }
        if (effect == null && mask == null && !raw.needsGroupToBlend(style = style)) {
            return raw
        }
        val group = raw.asGroup(blendMode = resolved.mixBlendMode)
        return group.copy(
            bounds = effect?.let { FilterProjection.outsetBounds(bounds = group.bounds, graph = it) } ?: group.bounds,
            mask = mask,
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
        val syntheticNodes =
            MarkerProjection.expandTagged(
                doc = scope.doc,
                shapePath = shapePath,
                resolvedStyle = style.resolved(),
                visited = scope.visited,
                onIssue = scope.onIssue,
                viewportMemo = scope.ctx.viewportLookup,
            )
        // Project each synthetic node with visited + the markerId that produced it,
        // so any self-referencing content inside the marker body is caught by the
        // cycle guard on the next expansion call (recursive markers).
        // Apply the overflow clip directly rather than via a document-lookup
        // clip-path reference, since projection-time synthetic nodes are not
        // registered in the SvgDocument (unlike ExpandUses pre-pass nodes).
        return syntheticNodes.mapNotNull { instance ->
            val renderable =
                scope
                    .inside(viewport = instance.viewport)
                    .lower(
                        node = instance.node,
                        visited = scope.visited + instance.markerId,
                        mode = ProjectionMode.Rendered,
                    )?.withoutMarkerShaders()
            val clipBox = instance.clipBox
            if (clipBox != null && renderable is Container) {
                val clipChild =
                    ClipChild(
                        path =
                            ShapeGeometry.sharpRectPath(
                                x = clipBox.x,
                                y = clipBox.y,
                                w = clipBox.width,
                                h = clipBox.height,
                            ),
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

/** Marker content keeps filters, but does not run app-registered shaders. */
private fun Renderable.withoutMarkerShaders(): Renderable =
    when (this) {
        is Container -> {
            val graph = effect
            val remaining = graph?.nodes?.dropLastWhile { it.op.shaderStepOrNull() != null }
            val filtered =
                if (graph == null || remaining == null || remaining.isEmpty()) {
                    null
                } else {
                    graph.copy(nodes = remaining.toPersistentList())
                }
            copy(children = children.map { it.withoutMarkerShaders() }.toPersistentList(), effect = filtered)
        }

        is PathLike, is ImageLike, is TextLike, is SlotMarker -> {
            this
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

/** Whether only a group can hold the blend mode of [style]: an image and a text hold none themselves. */
private fun Renderable.needsGroupToBlend(style: Style): Boolean =
    when (this) {
        is PathLike,
        is Container,
        -> false

        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> style.resolved().mixBlendMode != BlendMode.Normal
    }

/**
 * This node in a group that has its transform, opacity, clip and blend mode; the group of a shape and
 * its markers is that already. [blendMode] is the element's, for the nodes that don't hold one.
 */
private fun Renderable.asGroup(blendMode: BlendMode): Container =
    when (this) {
        is Container -> {
            this
        }

        is PathLike -> {
            groupOf(content = copy(ctm = Affine.identity(), opacity = 1f, clip = null, blendMode = BlendMode.Normal))
                .copy(ctm = ctm, opacity = opacity, clip = clip, blendMode = this.blendMode)
        }

        is ImageLike -> {
            groupOf(content = copy(ctm = Affine.identity(), opacity = 1f, clip = null))
                .copy(ctm = ctm, opacity = opacity, clip = clip, blendMode = blendMode)
        }

        is TextLike -> {
            groupOf(content = copy(ctm = Affine.identity(), opacity = 1f, clip = null))
                .copy(ctm = ctm, opacity = opacity, clip = clip, blendMode = blendMode)
        }

        // Slots are put into the finished tree: no element projects to one.
        is SlotMarker -> {
            groupOf(content = this)
        }
    }

private fun groupOf(content: Renderable): Container =
    Container(
        nodeId = content.nodeId,
        ctm = Affine.identity(),
        children = persistentListOf(content),
        bounds = content.localBounds,
    )
