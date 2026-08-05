package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgLine
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgMarker
import com.parsleyj.vektor.core.model.SvgMask
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgPolygon
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.internal.PaintProjection
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.path.internal.ShapeGeometry
import com.parsleyj.vektor.core.path.pathBounds
import com.parsleyj.vektor.core.projection.internal.ClipProjection
import com.parsleyj.vektor.core.projection.internal.FilterProjection
import com.parsleyj.vektor.core.projection.internal.MarkerProjection
import com.parsleyj.vektor.core.projection.internal.MaskProjection
import com.parsleyj.vektor.core.projection.internal.ShapeProjection
import com.parsleyj.vektor.core.projection.internal.TextFlattening
import com.parsleyj.vektor.core.projection.internal.effectiveStrokeWidth
import com.parsleyj.vektor.core.projection.internal.pivotedCtm
import com.parsleyj.vektor.core.projection.internal.pointsGeometryBound
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.Isolation
import com.parsleyj.vektor.core.style.PaintOrderSlot
import com.parsleyj.vektor.core.style.ResolvedStyle
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.SvgInitialValues
import com.parsleyj.vektor.core.style.TextAnchor
import com.parsleyj.vektor.core.style.Visibility
import com.parsleyj.vektor.core.style.resolved
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Pipeline stage 3: lower the (post-cascade, post-expand) [SvgDocument]
 * into a tree of [Renderable]s ready for the on-screen [SvgRenderer]
 * or the off-screen rasterize path.
 *
 * The [isSlot] predicate routes a matched node into a [SlotMarker]
 * (pruning its subtree) instead of projecting it as a
 * `PathLike`/`Container`/…; the Compose adapter overlays a user
 * composable there.
 *
 * **Stage contract (#264):** input must already be use-expanded
 * ([ExpandUses], stage 1) and cascade-resolved (`CascadeStyle`, stage 2).
 * Violations fail soft but not silently: a raw [SvgUse] reaching this
 * stage reports a Warning [SvgIssue] and renders nothing; an un-cascaded
 * document falls back to SVG *initial* values (via [ResolvedStyle]'s
 * defaulting) instead of inherited ones. The canonical stage order is
 * stated once at [renderTree].
 */
internal fun interface ProjectGeometry {
    operator fun invoke(
        doc: SvgDocument,
        isSlot: (SvgNode) -> Boolean,
        viewport: Rect?,
        onIssue: IssueSink,
    ): List<Renderable>
}

/**
 * The current projection: containers → [Container]; the basic shapes
 * (`circle`, `rect`, `ellipse`, `line`, `polygon`, `polyline`) → one
 * [PathLike] each; the a11y nodes (`title`, `desc`, `metadata`) →
 * nothing. Future shape variants land here as `is …` arms; the
 * exhaustive `when` over [SvgNode] flags any missing case at compile
 * time.
 *
 * This class owns exactly one thing: **the walk**. The memo, the
 * viewport-cull gate, the slot gate, the sealed-node dispatch, and the
 * [ProjectionScope] that carries the walk position to everyone else. It is
 * also the only holder of mutable state in the stage — the injected [cache].
 *
 * Everything else is a stateless collaborator reached through a
 * [ProjectionScope] (ADR-0001 §3): geometry → [ShapeProjection],
 * `<image>`/`<text>` → `ImageProjection`/`TextProjection`, container
 * assembly → `ContainerProjection`, post-effects → `EffectWrapping`, pivot
 * math → `pivotedCtm`, paint → [PaintProjection] (`core.paint.internal`),
 * clip/mask/filter/marker reference resolution → [ClipProjection] /
 * [MaskProjection] / [FilterProjection] / [MarkerProjection], text flattening
 * → [TextFlattening]. The projector↔collaborator recursion back-edges are all
 * broken by injecting [NodeLowering] into the scope rather than letting a
 * collaborator call back into this class.
 *
 * Geometry guards live in the projection, not in the parser: the spec treats
 * negative/zero dimensions as "error, element not rendered", and the
 * mutation API can introduce such values after parsing. Degenerate shapes
 * project to `null` (no [Renderable] emitted).
 *
 * Style resolution: every leaf reads presentation attributes through
 * a [ResolvedStyle] view built once per node, which substitutes the
 * SVG initial value ([SvgInitialValues]) for any unset field — so a
 * leaf's effective fill is solid black when `style.fill` is unset.
 * Once [InheritingCascadeStyle] runs upstream, every leaf's fields are
 * already set and the view's defaulting is a stage-isolation safety
 * net only.
 *
 * Each [Renderable]'s `ctm` carries the *node-local* transform; the
 * renderer composes them onto its own draw-scope stack during draw.
 * Each [Renderable]'s `bounds` is in *node-local* space; container
 * bounds union the mapped child bounds (`child.ctm * child.bounds`).
 *
 * Per-subtree memo (issue #75): a [ProjectionCache] (the injected
 * [cache], a process-lifetime Koin `single`) memoizes
 * `project(node, ∅)` so subtrees reference-equal to a previously-
 * projected version are reused instead of re-walked — O(depth)
 * re-projection on a single-knob `doc.set` instead of O(N). This is the
 * *subtree memo*, the intra-tree level beneath `ToCanvas`'s *canvas memo*.
 * The clip-internal recursion (non-empty `visited`) is NOT memoized.
 */
internal class BasicShapesProjectGeometry(
    private val cache: ProjectionCache = ProjectionCache(),
) : ProjectGeometry {
    /**
     * The recursion back-edge handed to every [ProjectionScope] this projector
     * builds. Allocated once per projector (a Koin `single`), never per node.
     *
     * The two modes are two different entries, not two flavours of one:
     * [ProjectionMode.Rendered] re-enters at [project] (memo + cull gate +
     * slot gate), [ProjectionMode.ClipSilhouette] re-enters at [projectNode],
     * deliberately bypassing all three.
     */
    private val lowering =
        NodeLowering { node, ctx, parentCtm, visited, mode ->
            when (mode) {
                ProjectionMode.Rendered -> project(node, ctx, parentCtm, visited)
                ProjectionMode.ClipSilhouette -> projectNode(node, ctx, parentCtm, visited, mode)
            }
        }

    override fun invoke(
        doc: SvgDocument,
        isSlot: (SvgNode) -> Boolean,
        viewport: Rect?,
        onIssue: IssueSink,
    ): List<Renderable> =
        listOfNotNull(
            project(
                doc.root,
                ProjectionContext(
                    doc = doc,
                    isSlot = isSlot,
                    onIssue = onIssue,
                    defsEpoch = computeDefsEpochForDoc(doc),
                    isSlotToken = isSlot,
                    // Quantise ONCE here so the bucket is the same operand used
                    // BOTH as the cache-key axis AND as the cull intersect rect
                    // null viewport → the stable None sentinel; a
                    // viewport → an outward-rounded Cell (bucket ⊇ viewport,
                    // so the bucket never wrongly culls a node in-viewport).
                    viewportBucket = viewport?.let { ViewportBucket.Cell(quantiseViewport(it)) } ?: ViewportBucket.None,
                ),
                // The accumulated parent CTM for the root is identity; each
                // container multiplies in its child's node-local transform
                // Used ONLY for the cull test — never stored on a
                // Renderable, so the toCanvas/render contract is untouched.
                Affine.identity(),
                emptySet(),
            ),
        )

    /**
     * The recursion entry consulted at EVERY node. [visited] is the set of
     * clipPath ids on the CURRENT clip-reference resolution chain — empty
     * everywhere except inside [ClipProjection]'s child lowering, where it
     * guards against reference cycles.
     *
     * The `visited == ∅` walk routes through the per-subtree memo ([cache],
     * issue #75): an unchanged container subtree short-circuits at its top
     * without descending — the O(depth) win. The clip-internal recursion
     * (non-empty [visited]) bypasses the cache and always recomputes (rare,
     * shallow, and its key would need [visited] in it — out of scope, plan
     * §0.4).
     */
    private fun project(
        node: SvgNode,
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
    ): Renderable? =
        when {
            visited.isNotEmpty() -> {
                projectUncached(node, ctx, parentCtm, visited)
            }

            else -> {
                // The viewport bucket is the 4th key axis: a node
                // culled to null against one bucket recomputes under a different
                // bucket, so scroll-back projects correctly instead of serving a
                // stale culled null. None on the no-cull path keeps the key
                // pre-#78 shaped.
                cache.getOrComputeNullable(
                    ProjectionKey(node, ctx.defsEpoch, ctx.isSlotToken, ctx.viewportBucket),
                ) { projectUncached(node, ctx, parentCtm, emptySet()) }
            }
        }

    /**
     * Today's projection body, lifted out of [project] so the memo can wrap
     * it: route a slot-matched node to a [SlotMarker], everything else to
     * its normal [projectNode] lowering.
     *
     * Issue #78: when a viewport is active, a pre-projection cull gate
     * ([isCulled]) runs FIRST — a node whose mapped bounds fall entirely
     * outside the bucket returns `null` before the expensive projection body.
     * On the no-cull path ([ViewportBucket.None]) the gate is skipped and
     * behaviour is byte-for-byte today's.
     */
    private fun projectUncached(
        node: SvgNode,
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
    ): Renderable? =
        when (val bucket = ctx.viewportBucket) {
            // No viewport supplied: no cull gate, exactly today's behaviour.
            ViewportBucket.None -> {
                projectBody(node, ctx, parentCtm, visited)
            }

            // Viewport active: gate on the bucket before the expensive body.
            is ViewportBucket.Cell -> {
                if (isCulled(node, parentCtm, bucket)) {
                    null
                } else {
                    projectBody(node, ctx, parentCtm, visited)
                }
            }
        }

    /**
     * The un-gated projection body: route a slot-matched node to a
     * [SlotMarker], everything else to its normal [projectNode] lowering.
     * Kept separate from [projectUncached] so the cull gate wraps it without
     * duplicating the slot dispatch.
     */
    private fun projectBody(
        node: SvgNode,
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
    ): Renderable? = if (ctx.isSlot(node)) slotMarker(node, ctx, parentCtm, visited) else projectNode(node, ctx, parentCtm, visited)

    /**
     * The viewport-cull decision (issue #78): `true` when [node]'s
     * mapped bounds fall ENTIRELY outside [bucket] and the node may therefore
     * be skipped before its expensive projection body runs.
     *
     * Maps the node's geometry bound (stroke outset included) by
     * [parentCtm] into bucket space and tests `mapped.intersect(bucket.rect)`;
     * a partial overlap is NOT a cull (the node straddles the edge and stays
     * visible). The intersect operand is the SAME bucket rect that keys the
     * cache entry, so the key ⟺ cull-decision mapping is a function.
     *
     * Containers always return `false` here — they have no cheap pre-projection
     * bound; their children self-cull individually. Empty containers under an
     * active viewport are pruned in [projectNode]'s [SvgContainer] arm instead.
     *
     * Nodes for which no cheap geometry bound is available (text, images with
     * auto-dimensions, definitional/a11y nodes) also return `false` (conserv-
     * ative: prefer to project a node that might be off-screen over incorrectly
     * dropping a visible node).
     */
    private fun isCulled(
        node: SvgNode,
        parentCtm: Affine,
        bucket: ViewportBucket.Cell,
    ): Boolean {
        val localBound = nodeCullBound(node) ?: return false
        val mappedBound = parentCtm.apply(localBound)
        return mappedBound.intersect(bucket.rect) == null
    }

    /**
     * Project [node] as a [SlotMarker]: the Compose adapter replaces
     * the entire subtree with a user composable, so we emit ONE marker
     * (carrying the node-local ctm, the geometry/text bounds, and the
     * source node) and drop the underlying renderable AND its subtree.
     *
     * Bounds and kind are read off the node's NORMAL projection via
     * [projectNode] — which never routes back through the slot gate, so
     * there is no recursion — reusing every shape's existing bounds math
     * instead of duplicating it. A node that would project to nothing
     * (degenerate shape, empty `<text>`, fully-clipped) yields no marker
     * either: there is no box to place a composable in.
     */
    private fun slotMarker(
        node: SvgNode,
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
    ): SlotMarker? {
        val underlying = projectNode(node, ctx, parentCtm, visited) ?: return null
        return SlotMarker(
            nodeId = node.nodeId,
            ctm = underlying.ctm,
            bounds = underlying.localBounds,
            node = node,
            underlyingKind = underlyingKindOf(underlying),
        )
    }

    /**
     * @param mode [ProjectionMode.ClipSilhouette] skips the filter, mask,
     *   and marker wraps for leaf shapes. Pass it when projecting a
     *   `<clipPath>` child: the SVG spec says those have no effect on
     *   clip-path children; they contribute only their silhouette geometry.
     */
    private fun projectNode(
        node: SvgNode,
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
        mode: ProjectionMode = ProjectionMode.Rendered,
    ): Renderable? {
        // display:none prunes this node AND its entire subtree.
        // SvgStylable is a cross-cutting capability interface (not a sealed
        // subtype narrowing), so `is SvgStylable` is the right idiom here —
        // it gates on capability (has a style) rather than dispatching over
        // the sealed SvgNode hierarchy.
        if (node is SvgStylable && node.style.resolved().display == Display.None) return null
        val scope = ProjectionScope(ctx, parentCtm, visited, lowering)
        return when (node) {
            // Definitional nodes: their content is reached only through
            // reference resolution (clip-path, filter, href) and never
            // rendered directly. Must precede the generic SvgContainer arm
            // so the dispatcher never descends into their children.
            // - SvgClipPath: resolved via ClipProjection.resolve (clip-path ref).
            // - SvgDefs: a defs-only bucket; content reached only via href.
            // - SvgSymbol: rendered only when inlined by <use> expansion.
            // - SvgFilter: resolved via FilterProjection.resolve (filter ref);
            //   the referencing element carries the post-effect on its Container.
            is SvgClipPath,
            is SvgMask,
            // <marker> (#185) is definitional like <mask>/<symbol>: its content is
            // reached only via marker-start/mid/end and never rendered directly.
            // MUST precede the generic SvgContainer arm so the dispatcher never
            // descends into the marker's children. (Marker placement is GREEN #185.)
            is SvgMarker,
            is SvgDefs,
            is SvgSymbol,
            is SvgFilter,
            is SvgSolidColor,
            is SvgView,
            -> {
                null
            }

            // An un-expanded <use> here means stage 1 (ExpandUses) did not
            // run — a pipeline-order violation (#264). Fail soft but LOUD:
            // report a Warning and render nothing, instead of the silent
            // empty output that made the stage order tribal knowledge.
            is SvgUse -> {
                ctx.onIssue.report(
                    SvgIssue(
                        Severity.Warning,
                        "un-expanded <use> reached projection (renders nothing); " +
                            "ExpandUses must run before ProjectGeometry — renderTree() does",
                        null,
                    ),
                )
                null
            }

            is SvgContainer -> {
                // Accumulate the CTM down the spine for the cull test only:
                // each child's cull basis is parentCtm composed with the
                // child's node-local transform, in child-to-root order
                // (Affine.times applies the right operand first). The stored
                // Renderable.ctm stays node-local — this product is never stored.
                val projectedChildren = node.children.mapNotNull { project(it, ctx, parentCtm * it.transform, visited) }
                // Prune empty containers under an active viewport: all children
                // culled → the subtree has nothing to render. On the no-cull
                // path (None) the empty container is still emitted, so culling
                // never changes the default path's output shape.
                if (projectedChildren.isEmpty()) {
                    when (ctx.viewportBucket) {
                        ViewportBucket.None -> Unit
                        is ViewportBucket.Cell -> return null
                    }
                }
                // Filter (#70) outsets the container bounds so the blur/shadow
                // halo is not clipped by the parent layer; clip still resolves
                // against the un-outset geometry bounds (childBounds) per spec.
                val childBounds = unionMappedBounds(projectedChildren)
                val resolved = node.style.resolved()
                val effect =
                    FilterProjection.resolve(
                        scope.doc,
                        node.style.filter,
                        scope.onIssue,
                        subjectBounds = childBounds,
                        viewport = scope.rootViewBox,
                        fragments = scope.fragments(),
                    )
                val bounds = if (effect != null) FilterProjection.outsetBounds(childBounds, effect) else childBounds
                val clipDefinition =
                    when (
                        val clip =
                            ClipProjection.resolve(
                                scope.doc,
                                node.style.clipPath,
                                childBounds,
                                scope.visited,
                                scope.clipChildren(),
                                fontSize = resolved.fontSize,
                            )
                    ) {
                        ClipProjection.ClipResolution.Hidden -> return null
                        ClipProjection.ClipResolution.None -> null
                        is ClipProjection.ClipResolution.Clipped -> clip.definition
                    }
                val maskSpec =
                    when (
                        val mask =
                            MaskProjection.resolve(
                                scope.doc,
                                node.style.mask,
                                childBounds,
                                scope.visited,
                                scope.maskChildren(),
                                fontSize = resolved.fontSize,
                            )
                    ) {
                        MaskProjection.MaskResolution.Hidden -> return null
                        MaskProjection.MaskResolution.None -> null
                        is MaskProjection.MaskResolution.Masked -> mask.spec
                    }
                buildContainer(node, projectedChildren, bounds, clipDefinition, effect, maskSpec, scope = scope)
            }

            is SvgCircle -> {
                val pathLike = ShapeProjection.circle(node, scope)
                val shapeRenderable = wrapWithEffects(node.style, pathLike, scope, mode)
                withMarkersExpanded(shapeRenderable, pathLike, node.style, scope, mode)
            }

            is SvgRect -> {
                val pathLike = ShapeProjection.rect(node, scope)
                val shapeRenderable = wrapWithEffects(node.style, pathLike, scope, mode)
                withMarkersExpanded(shapeRenderable, pathLike, node.style, scope, mode)
            }

            is SvgEllipse -> {
                val pathLike = ShapeProjection.ellipse(node, scope)
                val shapeRenderable = wrapWithEffects(node.style, pathLike, scope, mode)
                withMarkersExpanded(shapeRenderable, pathLike, node.style, scope, mode)
            }

            is SvgLine -> {
                val pathLike = ShapeProjection.line(node, scope)
                val shapeRenderable = wrapWithEffects(node.style, pathLike, scope, mode)
                withMarkersExpanded(shapeRenderable, pathLike, node.style, scope, mode)
            }

            is SvgPolygon -> {
                val pathLike = ShapeProjection.pointChain(node, node.points, node.style, closed = true, scope)
                val shapeRenderable = wrapWithEffects(node.style, pathLike, scope, mode)
                withMarkersExpanded(shapeRenderable, pathLike, node.style, scope, mode)
            }

            is SvgPolyline -> {
                val pathLike = ShapeProjection.pointChain(node, node.points, node.style, closed = false, scope)
                val shapeRenderable = wrapWithEffects(node.style, pathLike, scope, mode)
                withMarkersExpanded(shapeRenderable, pathLike, node.style, scope, mode)
            }

            is SvgPath -> {
                val pathLike = ShapeProjection.path(node, scope)
                val shapeRenderable = wrapWithEffects(node.style, pathLike, scope, mode)
                withMarkersExpanded(shapeRenderable, pathLike, node.style, scope, mode)
            }

            is SvgImage -> {
                wrapWithEffects(node.style, projectImage(node, scope), scope, mode)
            }

            is SvgText -> {
                wrapWithEffects(node.style, projectText(node, scope), scope, mode)
            }

            // A11y nodes never render — parse-only, reachable via walk().
            // Paint servers are definitional: reached only through
            // url(#id) resolution in PaintProjection.resolvePaint.
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            is SvgLinearGradient,
            is SvgRadialGradient,
            is SvgPattern,
            -> {
                null
            }
        }
    }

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
    private fun wrapWithEffects(
        style: Style,
        raw: Renderable?,
        scope: ProjectionScope,
        mode: ProjectionMode,
    ): Renderable? = maybeWrapWithMask(style, maybeWrapWithFilter(style, raw, scope, mode), scope, mode)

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
     * A member (not a local fun) per house rules.
     *
     * @param mode in [ProjectionMode.ClipSilhouette], marker expansion is skipped and
     *   [shapeRenderable] is returned unchanged. Per SVG spec, `<clipPath>` children
     *   contribute only their silhouette geometry — markers (like filter and mask) have
     *   no effect. Mirrors the silhouette guard in [maybeWrapWithMask].
     */
    private fun withMarkersExpanded(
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
        val markerRenderables = maybeExpandMarkers(style, pathLike.path, scope)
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
     * Returns the child unchanged when [style.mask] is `null` or
     * [MaskValue.None] ([MaskProjection.MaskResolution.None]).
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
     * **Gotcha:** call this AFTER [maybeWrapWithFilter]. The compositing
     * order is filter (innermost) → mask (outermost). Swapping them
     * causes the mask coverage to be derived from the pre-filter pixels,
     * which deviates from the SVG compositing stack.
     */
    private fun maybeWrapWithMask(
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
        val wrappedChild = child.withCtm(Affine.identity())
        return Container(
            nodeId = child.nodeId,
            ctm = child.ctm,
            children = persistentListOf(wrappedChild),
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
     *   - [style.filter] is null (no filter reference), or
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
    private fun maybeWrapWithFilter(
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
        val wrapperBounds = FilterProjection.outsetBounds(childBounds, effect)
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
            bounds = wrapperBounds,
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
     *
     * A member (not a local fun) per house rules.
     */
    private fun maybeExpandMarkers(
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

    /**
     * Assemble a [Container] for [node] from its projected [children]
     * and union [bounds]. The node's OWN opacity rides as group-
     * compositing alpha (the cascade no longer bakes products; the
     * renderer saveLayers). [effect] is the resolved post-effect, or
     * `null` when none.
     *
     * For [SvgSvg] nodes that carry a `viewport-fill` style property
     * (issue #227, currently root `<svg>` only), the resolved paint and
     * the viewport rect are carried on the returned [Container] so the
     * renderer can paint the background before the children.
     *
     * The `transform-origin` pivot resolves against the root viewBox via [scope].
     */
    private fun buildContainer(
        node: SvgContainer,
        children: List<Renderable>,
        bounds: Rect,
        clip: ClipDefinition?,
        effect: FilterGraphSpec? = null,
        mask: MaskSpec? = null,
        scope: ProjectionScope,
    ): Container {
        val resolved = node.style.resolved()
        val viewportFillPaint: ResolvedPaint?
        val viewportRect: Rect?
        if (node is SvgSvg) {
            val fillPaint = resolved.viewportFill
            val svgViewBox = node.viewBox
            viewportRect = svgViewBox
            viewportFillPaint =
                if (fillPaint != null && svgViewBox != null) {
                    resolveViewportFill(fillPaint, resolved.viewportFillOpacity, scope)
                } else {
                    null
                }
        } else {
            viewportFillPaint = null
            viewportRect = null
        }
        return Container(
            nodeId = node.nodeId,
            ctm = pivotedCtm(node.style, node.transform, scope.rootViewBox),
            children = children.toPersistentList(),
            bounds = bounds,
            opacity = resolved.opacity,
            clip = clip,
            effect = effect,
            blendMode = resolved.mixBlendMode,
            isolated = resolved.isolation == Isolation.ISOLATE,
            viewportFill = viewportFillPaint,
            viewportRect = viewportRect,
            mask = mask,
        )
    }

    /**
     * Project an `<image>` to an [ImageLike]. The destination rect
     * comes from the declared x/y/width/height; `auto` (null)
     * dimensions fall back to the resolved image's intrinsic size.
     * Lenient corners, all reported through the sink:
     * - unresolved source with usable dims → [ImageLike] emitted with
     *   the [ImageRef.Unresolved] source (bounds reserved, renderer
     *   paints nothing);
     * - unresolved source with `auto` dims → nothing (no size to
     *   reserve);
     * - non-positive dims → nothing (spec error semantics, silent
     *   like the shape guards).
     */
    private fun projectImage(
        node: SvgImage,
        scope: ProjectionScope,
    ): ImageLike? {
        val dst = imageDestRect(node, scope.onIssue) ?: return null
        val resolved = node.style.resolved()
        val clipPathDefinition =
            when (
                val clip =
                    ClipProjection.resolve(
                        scope.doc,
                        node.style.clipPath,
                        dst,
                        scope.visited,
                        scope.clipChildren(),
                        fontSize = resolved.fontSize,
                    )
            ) {
                ClipProjection.ClipResolution.Hidden -> return null
                ClipProjection.ClipResolution.None -> null
                is ClipProjection.ClipResolution.Clipped -> clip.definition
            }
        // clip="rect(...)" on <image> only. clip on non-image viewport elements not yet implemented (tracked #183).
        val deprecatedClip = ClipProjection.resolveDeprecatedClip(resolved.clip, dst, resolved.fontSize)
        val clipDefinition =
            when {
                clipPathDefinition != null && deprecatedClip != null -> {
                    appendIntersect(clipPathDefinition, deprecatedClip)
                }

                clipPathDefinition != null -> {
                    clipPathDefinition
                }

                else -> {
                    deprecatedClip
                }
            }
        when (node.href) {
            is ImageRef.Unresolved -> {
                scope.onIssue.report(
                    SvgIssue(Severity.Warning, "image not loaded; reserving bounds and painting nothing", null),
                )
            }

            is ImageRef.Resolved -> {
                Unit
            }
        }
        return ImageLike(
            nodeId = node.nodeId,
            ctm = pivotedCtm(node.style, node.transform, scope.rootViewBox),
            source = node.href,
            dst = dst,
            fit = node.preserveAspectRatio,
            opacity = resolved.opacity,
            clip = clipDefinition,
            visible = resolved.visibility == Visibility.Visible,
            imageRendering = resolved.imageRendering,
        )
    }

    /**
     * Project a `<text>` to a [TextLike]: the tspan tree flattens to
     * ordered [ResolvedTextRun]s (via [TextFlattening.flatten]), each
     * carrying the pen controls of its tspan chain (absolute x/y reset,
     * accumulated dx/dy applied to the chain's FIRST text run) and a
     * fully-folded style (tspan layers replace unset fields over the
     * element's cascaded style). Text with no non-empty content projects
     * to nothing.
     */
    private fun projectText(
        node: SvgText,
        scope: ProjectionScope,
    ): TextLike? {
        val flattened = TextFlattening.flatten(node, scope.doc, scope.onIssue)
        val runs = flattened.runs
        if (runs.isEmpty()) return null
        val resolved = node.style.resolved()
        val anchor = Point(node.x, node.y)
        val estimate = TextFlattening.estimatedBounds(anchor, runs)
        val clipDefinition =
            when (
                val clip =
                    ClipProjection.resolve(
                        scope.doc,
                        node.style.clipPath,
                        estimate,
                        scope.visited,
                        scope.clipChildren(),
                        fontSize = resolved.fontSize,
                    )
            ) {
                ClipProjection.ClipResolution.Hidden -> return null
                ClipProjection.ClipResolution.None -> null
                is ClipProjection.ClipResolution.Clipped -> clip.definition
            }
        return TextLike(
            nodeId = node.nodeId,
            ctm = pivotedCtm(node.style, node.transform, scope.rootViewBox),
            anchor = anchor,
            runs = runs.toPersistentList(),
            textAnchor = resolved.textAnchor,
            writingMode = resolved.writingMode,
            localBounds = estimate,
            opacity = resolved.opacity,
            clip = clipDefinition,
            lengthGroups = flattened.lengthGroups.toPersistentList(),
        )
    }

    /** Union of [children]'s bounds mapped through their own CTMs, in the parent's local space. */
    private fun unionMappedBounds(children: List<Renderable>): Rect =
        children
            .map { it.ctm.apply(it.localBounds) }
            .filterNot { it.isEmpty }
            .reduceOrNull(Rect::union)
            ?: Rect(0f, 0f, 0f, 0f)

    companion object {
        /**
         * The standard Bézier approximation constant for a quarter
         * circle: `4 * (√2 − 1) / 3`. Delegates to [ShapeGeometry.KAPPA]
         * (the owner after the issue #27 split) so the existing
         * `BasicShapesProjectGeometry.KAPPA` test reference keeps compiling.
         */
        const val KAPPA: Float = ShapeGeometry.KAPPA
    }
}

/**
 * Derive the destination rect of an `<image>` from its declared
 * x/y/width/height, filling `auto` (null) dimensions from the resolved
 * image's intrinsic size (SVG2 default sizing).
 *
 * Returns `null` — nothing to render — when the size cannot be established:
 * - `auto` dimensions over a source that has no usable intrinsic size, which
 *   reports a Warning through [onIssue] (the caller has no bounds to reserve), or
 * - a non-positive extent (spec error semantics, silent like the shape guards).
 *
 * A file-level `private fun` (not a local fun) per house rules.
 */
private fun imageDestRect(
    node: SvgImage,
    onIssue: IssueSink,
): Rect? {
    val intrinsic = intrinsicSize(node.href)
    // SVG2 default sizing: a single auto dimension derives from the
    // declared one through the intrinsic ASPECT RATIO; both auto →
    // the intrinsic size itself.
    val width = intrinsic?.let { (iw, ih) -> derivedExtent(node.width, node.height, iw, ih) } ?: node.width
    val height = intrinsic?.let { (iw, ih) -> derivedExtent(node.height, node.width, ih, iw) } ?: node.height
    if (width == null || height == null) {
        onIssue.report(
            SvgIssue(
                Severity.Warning,
                "image is not loaded and has auto dimensions; nothing to render",
                null,
            ),
        )
        return null
    }
    if (width <= 0f || height <= 0f) return null
    return Rect(node.x, node.y, width, height)
}

/**
 * The intrinsic pixel size of [href] as `width to height`, or `null` when the
 * source is unresolved or has no TRUE intrinsic size.
 *
 * Content without a true intrinsic size (an SVG payload whose root has no
 * absolute width/height, issue #184a) must not feed the auto-sizing
 * derivation — resvg renders nothing for an auto-sized `<image>` over such
 * content.
 */
private fun intrinsicSize(href: ImageRef): Pair<Float, Float>? =
    when (href) {
        is ImageRef.Resolved -> if (href.hasIntrinsicSize) href.width.toFloat() to href.height.toFloat() else null
        is ImageRef.Unresolved -> null
    }

/**
 * Resolve one axis of an `<image>`'s destination size against a known
 * intrinsic size: the [declared] length when present, otherwise
 * [otherDeclared] scaled through the intrinsic aspect ratio
 * ([intrinsicSelf] / [intrinsicOther]), otherwise [intrinsicSelf] itself.
 *
 * A zero or negative [intrinsicOther] makes the ratio meaningless, so the
 * intrinsic extent is used unscaled rather than dividing by zero.
 */
private fun derivedExtent(
    declared: Float?,
    otherDeclared: Float?,
    intrinsicSelf: Float,
    intrinsicOther: Float,
): Float =
    declared
        ?: otherDeclared?.let { other -> if (intrinsicOther > 0f) other * intrinsicSelf / intrinsicOther else intrinsicSelf }
        ?: intrinsicSelf

/** Tag a normally-projected renderable as a slot's underlying kind. */
private fun underlyingKindOf(underlying: Renderable): SlotUnderlyingKind =
    when (underlying) {
        is TextLike -> SlotUnderlyingKind.Text

        is PathLike,
        is Container,
        is ImageLike,
        -> SlotUnderlyingKind.Geometry

        // projectNode is the non-slot dispatch; it can never produce one.
        is SlotMarker -> error("projectNode produced a SlotMarker for ${underlying.nodeId}")
    }

/**
 * The coarse grid cell size used by [quantiseViewport] to snap viewports
 * outward into bucket rects. Chosen so a typical document fits in a small
 * handful of buckets (e.g. a 1000-unit-wide viewBox → ≤10 column buckets
 * at cell=100) while still giving fine enough resolution that a large pan
 * (> one cell width) produces a new bucket and recomputes culled nodes.
 * Tunable: override by passing a different value to [quantiseViewport].
 */
private const val VIEWPORT_CELL_SIZE: Float = 100f

/**
 * Quantise a user/viewBox-space [viewport] rect to the coarse, outward-rounded
 * cull bucket that keys the projection cache and operands the cull test
 * (issue #78). The result is a CONSERVATIVE superset of [viewport]:
 * min edges floored, max edges ceiled to [cell]-sized grid, so small pans land
 * in the same bucket (preserving #75's incremental win) and a node visible for
 * the real viewport is never wrongly culled (the bucket can only over-include).
 *
 * Outward rounding: floor x/y (expand left/top), ceil right/bottom (expand
 * right/bottom). Result rect always contains the original viewport.
 *
 * A file-level `private fun` (not a local fun, no closed-over mutable state) per
 * house rules.
 */
private fun quantiseViewport(
    viewport: Rect,
    cell: Float = VIEWPORT_CELL_SIZE,
): Rect {
    val x = floor(viewport.x / cell) * cell
    val y = floor(viewport.y / cell) * cell
    val right = ceil(viewport.right / cell) * cell
    val bottom = ceil(viewport.bottom / cell) * cell
    return Rect(x, y, right - x, bottom - y)
}

/**
 * Compute the local (node-space) cull bound for [node]: the geometry
 * bounding rect outset by stroke-width/2 when the node is stroked.
 * Returns `null` when no conservative bound can be computed cheaply
 * (text, images with auto-dimensions, containers, definitional/a11y
 * nodes) — the caller must NOT cull when `null` is returned.
 *
 * This is the same bound that [ShapeProjection]'s builders compute, so the
 * cull decision is consistent with the eventual [PathLike.bounds]: a node
 * deemed intersecting the viewport here will produce a [PathLike] whose
 * bounds also intersect it.
 *
 * A file-level `private fun` (not a local fun) per house rules.
 */
private fun nodeCullBound(node: SvgNode): Rect? =
    when (node) {
        is SvgCircle -> {
            if (node.r <= 0f) {
                null
            } else {
                outsetBoundForStroke(
                    Rect(node.cx - node.r, node.cy - node.r, 2f * node.r, 2f * node.r),
                    node.style,
                )
            }
        }

        is SvgRect -> {
            if (node.width <= 0f || node.height <= 0f) {
                null
            } else {
                outsetBoundForStroke(Rect(node.x, node.y, node.width, node.height), node.style)
            }
        }

        is SvgEllipse -> {
            val rx = ShapeGeometry.mirroredEllipseRadius(node.rx, fallback = node.ry)
            val ry = ShapeGeometry.mirroredEllipseRadius(node.ry, fallback = node.rx)
            if (rx == null || ry == null || rx <= 0f || ry <= 0f) {
                null
            } else {
                outsetBoundForStroke(
                    Rect(node.cx - rx, node.cy - ry, 2f * rx, 2f * ry),
                    node.style,
                )
            }
        }

        is SvgLine -> {
            outsetBoundForStroke(
                Rect(
                    minOf(node.x1, node.x2),
                    minOf(node.y1, node.y2),
                    abs(node.x2 - node.x1),
                    abs(node.y2 - node.y1),
                ),
                node.style,
            )
        }

        is SvgPolygon -> {
            pointsGeometryBound(node.points)?.let { outsetBoundForStroke(it, node.style) }
        }

        is SvgPolyline -> {
            pointsGeometryBound(node.points)?.let { outsetBoundForStroke(it, node.style) }
        }

        is SvgPath -> {
            pathBounds(node.d)?.let { outsetBoundForStroke(it, node.style) }
        }

        is SvgImage -> {
            // Only cull when both dimensions are declared; auto-sized images
            // have unknown bounds — conservative: don't cull.
            val w = node.width ?: return null
            val h = node.height ?: return null
            Rect(node.x, node.y, w, h)
        }

        // Text: no cheap pre-layout bound — conservative: don't cull.
        is SvgText -> {
            null
        }

        // Containers (and the definitional <filter>): children self-cull
        // individually; a <filter> never renders directly.
        is SvgSvg,
        is SvgG,
        is SvgDefs,
        is SvgSymbol,
        is SvgClipPath,
        is SvgMask,
        is SvgMarker,
        is SvgFilter,
        -> {
            null
        }

        // SvgUse is expanded before projection — projection returns null; skip.
        is SvgUse -> {
            null
        }

        // Definitional nodes: projection emits nothing; cull guard irrelevant.
        is SvgLinearGradient,
        is SvgRadialGradient,
        is SvgPattern,
        is SvgSolidColor,
        is SvgView,
        -> {
            null
        }

        // A11y nodes: projection emits nothing; cull guard irrelevant.
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        -> {
            null
        }
    }

/**
 * Apply stroke-width outset to [bound] if [style] has a visible stroke,
 * replicating the outset logic in [ShapeProjection] so the cull bound is
 * consistent with the final [PathLike.bounds].
 *
 * No stroke ([Paint.None]) → [bound] unchanged.
 * A file-level `private fun` per house rules.
 */
private fun outsetBoundForStroke(
    bound: Rect,
    style: Style,
): Rect {
    val halfWidth = effectiveStrokeWidth(style) / 2f
    return if (halfWidth <= 0f) bound else ShapeGeometry.outset(bound, halfWidth)
}

/**
 * Resolve the `viewport-fill` [Paint] to a [ResolvedPaint] for the root `<svg>`
 * container (issue #227) through the paint owner, [PaintProjection.resolvePaint].
 *
 * `viewport-fill` is a document-level paint with no element style and no element
 * bbox, so the three arguments the style-driven façades ([PaintProjection.resolveFill])
 * would derive are supplied directly here:
 *
 * - `currentColor` = [SvgInitialValues.COLOR] (black). Defensive: the cascade
 *   ([InheritingCascadeStyle.resolveStyle]) rewrites `viewport-fill: currentColor`
 *   to [Paint.Solid] of the element's own cascaded `color` before this function is
 *   called, so the sentinel only survives when the cascade was bypassed (e.g.
 *   [IdentityCascadeStyle]).
 * - `bounds` = a zero-area rect (objectBoundingBox units have no box to map).
 * - `visited` = empty (this is the head of a paint-reference chain).
 *
 * [viewportFillOpacity] rides in as the composed alpha. Returns `null` — no
 * background rect drawn — when the paint resolves to [ResolvedPaint.None]
 * (`none`, an un-substituted context paint, or a server that paints nothing).
 *
 * A file-level `private fun` (not a local fun) per house rules.
 */
private fun resolveViewportFill(
    fill: Paint,
    viewportFillOpacity: Float,
    scope: ProjectionScope,
): ResolvedPaint? {
    val resolved =
        PaintProjection.resolvePaint(
            paint = fill,
            currentColor = SvgInitialValues.COLOR,
            alpha = viewportFillOpacity,
            doc = scope.doc,
            bounds = Rect(0f, 0f, 0f, 0f),
            onIssue = scope.onIssue,
            visited = emptySet(),
        )
    return if (resolved == ResolvedPaint.None) null else resolved
}

/**
 * Append [extra] to the tail of [base]'s `intersect` chain, rebuilding
 * each [ClipDefinition] link via `copy` (the type is immutable).
 *
 * The tail is the innermost [ClipDefinition] whose `intersect` is `null`.
 * Preserves every existing link in the chain so that a `<clipPath>` that
 * itself carries a `clip-path` (its `ownIntersect`) is not overwritten.
 */
private fun appendIntersect(
    base: ClipDefinition,
    extra: ClipDefinition,
): ClipDefinition {
    val existingIntersect = base.intersect
    return if (existingIntersect == null) {
        base.copy(intersect = extra)
    } else {
        base.copy(intersect = appendIntersect(existingIntersect, extra))
    }
}
