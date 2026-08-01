package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.resolve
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
import com.parsleyj.vektor.core.model.SvgGraphic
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
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.internal.PaintProjection
import com.parsleyj.vektor.core.paint.resolvePaintFallback
import com.parsleyj.vektor.core.paint.resolvePaintServer
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.path.internal.ShapeGeometry
import com.parsleyj.vektor.core.path.pathBounds
import com.parsleyj.vektor.core.path.pathTightBounds
import com.parsleyj.vektor.core.projection.internal.ClipChildLowering
import com.parsleyj.vektor.core.projection.internal.ClipProjection
import com.parsleyj.vektor.core.projection.internal.FilterProjection
import com.parsleyj.vektor.core.projection.internal.FragmentLowering
import com.parsleyj.vektor.core.projection.internal.MarkerProjection
import com.parsleyj.vektor.core.projection.internal.MaskChildLowering
import com.parsleyj.vektor.core.projection.internal.MaskProjection
import com.parsleyj.vektor.core.projection.internal.TextFlattening
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.Isolation
import com.parsleyj.vektor.core.style.OriginComponent
import com.parsleyj.vektor.core.style.PaintOrderSlot
import com.parsleyj.vektor.core.style.ResolvedStyle
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.SvgInitialValues
import com.parsleyj.vektor.core.style.TextAnchor
import com.parsleyj.vektor.core.style.TransformOrigin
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
 * This class is the projection-stage contract owner; the per-domain
 * work delegates to stateless `internal` collaborators in
 * `com.parsleyj.vektor.core.internal`: paint → [PaintProjection], clip →
 * [ClipProjection], shape geometry → [ShapeGeometry], text flattening →
 * [TextFlattening]. The projector↔clip recursion back-edge is broken by
 * injecting [ClipChildLowering] (see [clipChildLowering]) into [ClipProjection]
 * rather than letting it call back into this class.
 *
 * Geometry guards live here, not in the parser: the spec treats
 * negative/zero dimensions as "error, element not rendered", and the
 * mutation API can introduce such values after parsing — so the
 * projection is the only safe gate. Degenerate shapes project to
 * `null` (no [Renderable] emitted). Lines are *not* degenerate: they
 * have zero fillable area but carry geometry for stroking.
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
                    // (plan §2.4): null viewport → the stable None sentinel; a
                    // viewport → an outward-rounded Cell (bucket ⊇ viewport,
                    // so the bucket never wrongly culls a node in-viewport).
                    viewportBucket = viewport?.let { ViewportBucket.Cell(quantiseViewport(it)) } ?: ViewportBucket.None,
                ),
                // The accumulated parent CTM for the root is identity; each
                // container multiplies in its child's node-local transform
                // (plan §2.2). Used ONLY for the cull test — never stored on a
                // Renderable, so the toCanvas/render contract is untouched.
                Affine.identity(),
                emptySet(),
            ),
        )

    /**
     * Produce the [ClipChildLowering] for [ctx]: lowers a `<clipPath>`
     * child through [projectNode] in [ProjectionMode.ClipSilhouette].
     *
     * Per SVG spec, `filter` (like `fill`/`stroke`/`opacity`) has NO
     * effect on `<clipPath>` children — they contribute only their
     * silhouette geometry. Skipping the filter wrap ensures the projected
     * [PathLike] is not promoted to a [Container] (which [ClipProjection]
     * would then drop as `is Container`, producing a spurious
     * [ClipProjection.ClipResolution.Hidden]).
     *
     * [parentCtm] is forwarded for the viewport-cull basis only; it is
     * never stored on a [Renderable]. A member (not a local fun) per
     * house rules.
     */
    private fun clipChildLowering(
        ctx: ProjectionContext,
        parentCtm: Affine,
    ): ClipChildLowering = ClipChildLowering { n, v -> projectNode(n, ctx, parentCtm, v, mode = ProjectionMode.ClipSilhouette) }

    /**
     * Produce the [MaskChildLowering] for [ctx]: lowers a `<mask>` child
     * through the full `project` path (including the per-subtree memo,
     * in the default [ProjectionMode.Rendered]).
     *
     * Mask children ARE projected with filters — they contribute full
     * pixel coverage, not only silhouette geometry. This is the key
     * distinction from [clipChildLowering], which projects in
     * [ProjectionMode.ClipSilhouette]. [parentCtm] is forwarded for the viewport-cull
     * basis only. A member (not a local fun) per house rules.
     */
    private fun maskChildLowering(
        ctx: ProjectionContext,
        parentCtm: Affine,
    ): MaskChildLowering = MaskChildLowering { n, v -> project(n, ctx, parentCtm, v) }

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
                // The viewport bucket is the 4th key axis (plan §2.4): a node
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
     * The viewport-cull decision (issue #78, plan §2.3): `true` when [node]'s
     * mapped bounds fall ENTIRELY outside [bucket] and the node may therefore
     * be skipped before its expensive projection body runs.
     *
     * Maps the node's geometry bound (stroke outset included — plan §2.5) by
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
                // Accumulate the CTM down the spine for the cull test only
                // (plan §2.2): each child's cull basis is parentCtm composed
                // with the child's node-local transform, in child-to-root order
                // (Affine.times applies the right operand first). The stored
                // Renderable.ctm stays node-local — this product is never stored.
                val projectedChildren = node.children.mapNotNull { project(it, ctx, parentCtm * it.transform, visited) }
                // Prune empty containers under an active viewport (plan §2.3):
                // all children culled → the subtree has nothing to render.
                // On the no-cull path (None) keep today's behaviour of emitting
                // the empty container (no behaviour change on the default path).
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
                val effect =
                    FilterProjection.resolve(
                        ctx.doc,
                        node.style.filter,
                        ctx.onIssue,
                        subjectBounds = childBounds,
                        viewport = ctx.doc.root.viewBox,
                        fragments = filterFragmentLowering(ctx, parentCtm, visited),
                    )
                val bounds = if (effect != null) FilterProjection.outsetBounds(childBounds, effect) else childBounds
                val clipDefinition =
                    when (
                        val clip =
                            ClipProjection.resolve(
                                ctx.doc,
                                node.style.clipPath,
                                childBounds,
                                visited,
                                clipChildLowering(ctx, parentCtm),
                                fontSize = node.style.resolved().fontSize,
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
                                ctx.doc,
                                node.style.mask,
                                childBounds,
                                visited,
                                maskChildLowering(ctx, parentCtm),
                                fontSize = node.style.resolved().fontSize,
                            )
                    ) {
                        MaskProjection.MaskResolution.Hidden -> return null
                        MaskProjection.MaskResolution.None -> null
                        is MaskProjection.MaskResolution.Masked -> mask.spec
                    }
                buildContainer(node, projectedChildren, bounds, clipDefinition, effect, maskSpec, ctx = ctx)
            }

            is SvgCircle -> {
                val pathLike = projectCircle(node, ctx, parentCtm, visited)
                val shapeRenderable = wrapWithEffects(node.style, ctx, pathLike, parentCtm, visited, mode)
                withMarkersExpanded(shapeRenderable, pathLike, node.style, ctx, parentCtm, visited, mode)
            }

            is SvgRect -> {
                val pathLike = projectRect(node, ctx, parentCtm, visited)
                val shapeRenderable = wrapWithEffects(node.style, ctx, pathLike, parentCtm, visited, mode)
                withMarkersExpanded(shapeRenderable, pathLike, node.style, ctx, parentCtm, visited, mode)
            }

            is SvgEllipse -> {
                val pathLike = projectEllipse(node, ctx, parentCtm, visited)
                val shapeRenderable = wrapWithEffects(node.style, ctx, pathLike, parentCtm, visited, mode)
                withMarkersExpanded(shapeRenderable, pathLike, node.style, ctx, parentCtm, visited, mode)
            }

            is SvgLine -> {
                val pathLike = projectLine(node, ctx, parentCtm, visited)
                val shapeRenderable = wrapWithEffects(node.style, ctx, pathLike, parentCtm, visited, mode)
                withMarkersExpanded(shapeRenderable, pathLike, node.style, ctx, parentCtm, visited, mode)
            }

            is SvgPolygon -> {
                val pathLike = projectPointChain(node, node.points, node.style, closed = true, ctx, parentCtm, visited)
                val shapeRenderable = wrapWithEffects(node.style, ctx, pathLike, parentCtm, visited, mode)
                withMarkersExpanded(shapeRenderable, pathLike, node.style, ctx, parentCtm, visited, mode)
            }

            is SvgPolyline -> {
                val pathLike = projectPointChain(node, node.points, node.style, closed = false, ctx, parentCtm, visited)
                val shapeRenderable = wrapWithEffects(node.style, ctx, pathLike, parentCtm, visited, mode)
                withMarkersExpanded(shapeRenderable, pathLike, node.style, ctx, parentCtm, visited, mode)
            }

            is SvgPath -> {
                val pathLike = projectPath(node, ctx, parentCtm, visited)
                val shapeRenderable = wrapWithEffects(node.style, ctx, pathLike, parentCtm, visited, mode)
                withMarkersExpanded(shapeRenderable, pathLike, node.style, ctx, parentCtm, visited, mode)
            }

            is SvgImage -> {
                wrapWithEffects(node.style, ctx, projectImage(node, ctx, parentCtm, visited), parentCtm, visited, mode)
            }

            is SvgText -> {
                wrapWithEffects(node.style, ctx, projectText(node, ctx, parentCtm, visited), parentCtm, visited, mode)
            }

            // A11y nodes never render — parse-only, reachable via walk().
            // Paint servers are definitional: reached only through
            // url(#id) resolution in resolvePaintServer.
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
        ctx: ProjectionContext,
        raw: Renderable?,
        parentCtm: Affine,
        visited: Set<String>,
        mode: ProjectionMode,
    ): Renderable? =
        maybeWrapWithMask(
            style,
            ctx,
            maybeWrapWithFilter(style, ctx, raw, mode, parentCtm, visited),
            parentCtm,
            visited,
            mode,
        )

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
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
        mode: ProjectionMode = ProjectionMode.Rendered,
    ): Renderable? {
        if (mode == ProjectionMode.ClipSilhouette) return shapeRenderable
        val resolved = style.resolved()
        if (resolved.markerStart == null && resolved.markerMid == null && resolved.markerEnd == null) {
            return shapeRenderable
        }
        if (pathLike == null) return shapeRenderable
        val markerRenderables = maybeExpandMarkers(style, ctx, pathLike.path, parentCtm, visited)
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
     * [visited] is threaded through [MaskProjection.resolve] so a mask
     * that is itself masked (nested reference) still respects the cycle
     * guard.
     *
     * **Gotcha:** call this AFTER [maybeWrapWithFilter]. The compositing
     * order is filter (innermost) → mask (outermost). Swapping them
     * causes the mask coverage to be derived from the pre-filter pixels,
     * which deviates from the SVG compositing stack.
     */
    private fun maybeWrapWithMask(
        style: Style,
        ctx: ProjectionContext,
        child: Renderable?,
        parentCtm: Affine,
        visited: Set<String>,
        mode: ProjectionMode = ProjectionMode.Rendered,
    ): Renderable? {
        child ?: return null
        if (mode == ProjectionMode.ClipSilhouette) return child
        val childBounds = child.localBounds
        val maskSpec =
            when (
                val mask =
                    MaskProjection.resolve(
                        ctx.doc,
                        style.mask,
                        childBounds,
                        visited,
                        maskChildLowering(ctx, parentCtm),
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
     * Wrap [child] in a synthetic 1-child [Container] carrying [effect]
     * when the source [style] references a filter that resolves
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
     * filter is referenced — see [pathLike]) moves onto the wrapper's
     * [Container.opacity], mirroring how a filtered `<g>` carries opacity and
     * effect on the same container. The render seam then applies it to the
     * FILTERED result (SVG rendering model: filter, then group opacity), so
     * alpha-sensitive primitives read the element's intrinsic alpha.
     */
    private fun maybeWrapWithFilter(
        style: Style,
        ctx: ProjectionContext,
        child: Renderable?,
        mode: ProjectionMode = ProjectionMode.Rendered,
        parentCtm: Affine = Affine.identity(),
        visited: Set<String> = emptySet(),
    ): Renderable? {
        child ?: return null
        if (mode == ProjectionMode.ClipSilhouette) return child
        val childBounds = child.localBounds
        val effect =
            FilterProjection.resolve(
                ctx.doc,
                style.filter,
                ctx.onIssue,
                subjectBounds = childBounds,
                viewport = ctx.doc.root.viewBox,
                fragments = filterFragmentLowering(ctx, parentCtm, visited),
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
     * Build the `feImage` fragment lowering (issue #214) for one filter
     * resolution: looks the target id up in the document, guards recursion
     * through the shared [visited] set (a repeated id — self-recursive or
     * mutually-recursive feImage chains — returns `null`, disabling the
     * primitive), and projects the referenced element in its own user space.
     */
    private fun filterFragmentLowering(
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
    ): FragmentLowering =
        FragmentLowering { id ->
            if (id in visited) {
                ctx.onIssue.report(
                    SvgIssue(Severity.Warning, "feImage href '#$id' is recursive; primitive disabled", null),
                )
                null
            } else {
                val target = ctx.doc.elementsById[id]
                if (target == null) {
                    null
                } else {
                    project(target, ctx, parentCtm, visited + id)
                        ?.let { persistentListOf(it) }
                }
            }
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
     * delegates to [MarkerProjection.expand], whose synthesised `<g>` nodes are
     * each re-projected through [project] back into [Renderable]s.
     *
     * A member (not a local fun) per house rules; threads [parentCtm]/[visited]
     * forward exactly as the sibling lowering helpers do.
     */
    private fun maybeExpandMarkers(
        style: Style,
        ctx: ProjectionContext,
        shapePath: PathData,
        parentCtm: Affine,
        visited: Set<String>,
    ): List<Renderable> {
        val resolved = style.resolved()
        if (resolved.markerStart == null && resolved.markerMid == null && resolved.markerEnd == null) {
            return emptyList()
        }
        // Derive the viewport rect for marker length resolution: use the root
        // viewBox when present, fall back to a unit viewport (markers with only
        // USER/PX lengths are unaffected; % lengths would be resolved against zero).
        val viewport = ctx.doc.root.viewBox ?: Rect(0f, 0f, 0f, 0f)
        val syntheticNodes =
            MarkerProjection.expandTagged(
                doc = ctx.doc,
                shapePath = shapePath,
                resolvedStyle = resolved,
                viewport = viewport,
                visited = visited,
                onIssue = ctx.onIssue,
            )
        // Project each synthetic node with visited + the markerId that produced it,
        // so any self-referencing content inside the marker body is caught by the
        // cycle guard on the next expansion call (recursive markers, #185).
        // Apply the overflow clip directly rather than via a document-lookup
        // clip-path reference, since projection-time synthetic nodes are not
        // registered in the SvgDocument (unlike ExpandUses pre-pass nodes).
        return syntheticNodes.mapNotNull { (g, markerId, clipBox) ->
            val renderable = project(g, ctx, parentCtm, visited + markerId)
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
     * The `transform-origin` pivot resolves against the root viewBox via [ctx].
     */
    private fun buildContainer(
        node: SvgContainer,
        children: List<Renderable>,
        bounds: Rect,
        clip: ClipDefinition?,
        effect: FilterGraphSpec? = null,
        mask: MaskSpec? = null,
        ctx: ProjectionContext,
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
                    resolveViewportFill(fillPaint, resolved.viewportFillOpacity, ctx)
                } else {
                    null
                }
        } else {
            viewportFillPaint = null
            viewportRect = null
        }
        return Container(
            nodeId = node.nodeId,
            ctm = pivotedCtm(node.style, node.transform, ctx),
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

    private fun projectCircle(
        node: SvgCircle,
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
    ): PathLike? {
        if (node.r <= 0f) return null
        return pathLike(
            node = node,
            style = node.style,
            path = ShapeGeometry.ellipsePath(node.cx, node.cy, node.r, node.r),
            bounds = Rect(node.cx - node.r, node.cy - node.r, 2f * node.r, 2f * node.r),
            ctx = ctx,
            parentCtm = parentCtm,
            visited = visited,
        )
    }

    private fun projectRect(
        node: SvgRect,
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
    ): PathLike? {
        if (node.width <= 0f || node.height <= 0f) return null
        // Corner radii: negative values are invalid → treated as auto;
        // auto mirrors the other radius; both auto → sharp. Effective
        // radii clamp to half the rect's extent (SVG2 geometry rules).
        val rxIn = node.rx?.takeIf { it >= 0f }
        val ryIn = node.ry?.takeIf { it >= 0f }
        val rx = minOf(rxIn ?: ryIn ?: 0f, node.width / 2f)
        val ry = minOf(ryIn ?: rxIn ?: 0f, node.height / 2f)
        val path =
            if (rx <= 0f || ry <= 0f) {
                ShapeGeometry.sharpRectPath(node.x, node.y, node.width, node.height)
            } else {
                ShapeGeometry.roundedRectPath(node.x, node.y, node.width, node.height, rx, ry)
            }
        return pathLike(
            node = node,
            style = node.style,
            path = path,
            bounds = Rect(node.x, node.y, node.width, node.height),
            ctx = ctx,
            parentCtm = parentCtm,
            visited = visited,
        )
    }

    /**
     * SVG2 §10.4 negative-radius auto-mirroring: a negative radius is
     * invalid; when one is negative and the other is positive, the
     * negative takes the other's value (producing a circle). When both
     * are negative, or when either effective radius is zero, nothing
     * is rendered.
     */
    private fun projectEllipse(
        node: SvgEllipse,
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
    ): PathLike? {
        val rx = ShapeGeometry.mirroredEllipseRadius(node.rx, fallback = node.ry) ?: return null
        val ry = ShapeGeometry.mirroredEllipseRadius(node.ry, fallback = node.rx) ?: return null
        if (rx <= 0f || ry <= 0f) return null
        return pathLike(
            node = node,
            style = node.style,
            path = ShapeGeometry.ellipsePath(node.cx, node.cy, rx, ry),
            bounds = Rect(node.cx - rx, node.cy - ry, 2f * rx, 2f * ry),
            ctx = ctx,
            parentCtm = parentCtm,
            visited = visited,
        )
    }

    /**
     * Project a `<path>`: [SvgPath.d] passes through by REFERENCE (the
     * renderer's translation cache keys on it); bounds come from
     * [pathTightBounds] (tight extrema — see its contract). A path with no
     * geometry projects to nothing.
     */
    private fun projectPath(
        node: SvgPath,
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
    ): PathLike? {
        val bounds = pathTightBounds(node.d) ?: return null
        return pathLike(
            node = node,
            style = node.style,
            path = node.d,
            bounds = bounds,
            ctx = ctx,
            parentCtm = parentCtm,
            visited = visited,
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
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
    ): ImageLike? {
        // Content without a TRUE intrinsic size (an SVG payload whose root
        // has no absolute width/height, issue #184a) must not feed the
        // auto-sizing derivation — resvg renders nothing for an auto-sized
        // <image> over such content.
        val intrinsic: Pair<Float, Float>? =
            when (val ref = node.href) {
                is ImageRef.Resolved -> if (ref.hasIntrinsicSize) ref.width.toFloat() to ref.height.toFloat() else null
                is ImageRef.Unresolved -> null
            }
        // SVG2 default sizing: a single auto dimension derives from the
        // declared one through the intrinsic ASPECT RATIO; both auto →
        // the intrinsic size itself.
        val width =
            node.width ?: intrinsic?.let { (iw, ih) ->
                node.height?.let { h -> if (ih > 0f) h * iw / ih else iw } ?: iw
            }
        val height =
            node.height ?: intrinsic?.let { (iw, ih) ->
                node.width?.let { w -> if (iw > 0f) w * ih / iw else ih } ?: ih
            }
        if (width == null || height == null) {
            ctx.onIssue.report(
                SvgIssue(
                    Severity.Warning,
                    "image is not loaded and has auto dimensions; nothing to render",
                    null,
                ),
            )
            return null
        }
        if (width <= 0f || height <= 0f) return null
        val dst = Rect(node.x, node.y, width, height)
        val imageFontSize = node.style.resolved().fontSize
        val clipPathDefinition =
            when (
                val clip =
                    ClipProjection.resolve(
                        ctx.doc,
                        node.style.clipPath,
                        dst,
                        visited,
                        clipChildLowering(ctx, parentCtm),
                        fontSize = imageFontSize,
                    )
            ) {
                ClipProjection.ClipResolution.Hidden -> return null
                ClipProjection.ClipResolution.None -> null
                is ClipProjection.ClipResolution.Clipped -> clip.definition
            }
        // clip="rect(...)" on <image> only. clip on non-image viewport elements not yet implemented (tracked #183).
        val deprecatedClip = ClipProjection.resolveDeprecatedClip(node.style.resolved().clip, dst, imageFontSize)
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
                ctx.onIssue.report(
                    SvgIssue(Severity.Warning, "image not loaded; reserving bounds and painting nothing", null),
                )
            }

            is ImageRef.Resolved -> {
                Unit
            }
        }
        val resolved = node.style.resolved()
        return ImageLike(
            nodeId = node.nodeId,
            ctm = pivotedCtm(node.style, node.transform, ctx),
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
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
    ): TextLike? {
        val flattened = TextFlattening.flatten(node, ctx.doc, ctx.onIssue)
        val runs = flattened.runs
        if (runs.isEmpty()) return null
        val anchor = Point(node.x, node.y)
        val textAnchor = node.style.resolved().textAnchor
        val estimate = TextFlattening.estimatedBounds(anchor, runs)
        val provisional = buildTextLike(node, anchor, flattened, textAnchor, estimate, null, ctx)
        val clip =
            ClipProjection.resolve(
                ctx.doc,
                node.style.clipPath,
                estimate,
                visited,
                clipChildLowering(ctx, parentCtm),
                fontSize = node.style.resolved().fontSize,
            )
        return when (clip) {
            ClipProjection.ClipResolution.Hidden -> null
            ClipProjection.ClipResolution.None -> provisional
            is ClipProjection.ClipResolution.Clipped -> buildTextLike(node, anchor, flattened, textAnchor, estimate, clip.definition, ctx)
        }
    }

    /**
     * Assemble a [TextLike] for [node] from the flattened [runs] and its once-computed [localBounds] estimate.
     * The `transform-origin` pivot resolves against the root viewBox via [ctx].
     */
    private fun buildTextLike(
        node: SvgText,
        anchor: Point,
        flattened: TextFlattening.FlattenedText,
        textAnchor: TextAnchor,
        localBounds: Rect,
        clip: ClipDefinition?,
        ctx: ProjectionContext,
    ): TextLike =
        TextLike(
            nodeId = node.nodeId,
            ctm = pivotedCtm(node.style, node.transform, ctx),
            anchor = anchor,
            runs = flattened.runs.toPersistentList(),
            textAnchor = textAnchor,
            writingMode = node.style.resolved().writingMode,
            localBounds = localBounds,
            opacity = node.style.resolved().opacity,
            clip = clip,
            lengthGroups = flattened.lengthGroups.toPersistentList(),
        )

    private fun projectLine(
        node: SvgLine,
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
    ): PathLike? =
        pathLike(
            node = node,
            style = node.style,
            path =
                PathData(
                    persistentListOf(
                        PathCommand.MoveTo(node.x1, node.y1),
                        PathCommand.LineTo(node.x2, node.y2),
                    ),
                ),
            bounds =
                Rect(
                    minOf(node.x1, node.x2),
                    minOf(node.y1, node.y2),
                    abs(node.x2 - node.x1),
                    abs(node.y2 - node.y1),
                ),
            ctx = ctx,
            parentCtm = parentCtm,
            visited = visited,
        )

    private fun projectPointChain(
        node: SvgNode,
        points: List<Point>,
        style: Style,
        closed: Boolean,
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
    ): PathLike? {
        if (points.size < 2) return null
        val commands =
            buildList {
                add(PathCommand.MoveTo(points[0].x, points[0].y))
                for (i in 1 until points.size) add(PathCommand.LineTo(points[i].x, points[i].y))
                if (closed) add(PathCommand.Close)
            }
        // pointsGeometryBound is non-null here: points.size ≥ 2 ensures the list is non-empty.
        val bounds = checkNotNull(pointsGeometryBound(points)) { "pointsGeometryBound returned null for non-empty list" }
        return pathLike(
            node = node,
            style = style,
            path = PathData(commands.toPersistentList()),
            bounds = bounds,
            ctx = ctx,
            parentCtm = parentCtm,
            visited = visited,
        )
    }

    /**
     * Assembles a [PathLike] for [node] from the pre-computed [path] and
     * geometry-only [bounds] (no stroke outset yet).
     *
     * Delegates fill/stroke resolution to [PaintProjection.resolveFill] and
     * [PaintProjection.resolveStroke] (whose alphas exclude element `opacity`),
     * then applies the hybrid element-opacity rule:
     * - at most one of fill/stroke paints → element opacity folds into
     *   that paint's alpha exactly; [PathLike.opacity] stays `1` (no
     *   layer cost for the common case);
     * - both paint and `opacity < 1` → paint alphas stay unmultiplied
     *   and [PathLike.opacity] carries the compositing alpha for the
     *   renderer's `saveLayer` (the stroke must cover the fill edge,
     *   not blend against it);
     * - a `filter` reference forces the carry regardless of paint count
     *   (issue #198): element opacity is GROUP alpha and multiplies the
     *   FILTERED result, so it must not contaminate the paint alphas the
     *   filter reads as SourceGraphic — [maybeWrapWithFilter] then hoists
     *   [PathLike.opacity] onto the effect wrapper for the render seam.
     *
     * When a stroke is present, [bounds] is outset (via
     * [ShapeGeometry.outset]) by `stroke.width / 2` so the returned
     * [PathLike.bounds] already accounts for stroke width.
     */
    private fun pathLike(
        node: SvgNode,
        style: Style,
        path: PathData,
        bounds: Rect,
        ctx: ProjectionContext,
        parentCtm: Affine,
        visited: Set<String>,
    ): PathLike? {
        // Clip resolves against the GEOMETRY bounds (pre-stroke-outset):
        // the object bounding box per spec excludes stroke width.
        // Pass the element's effective stroke width so StrokeBox can outset
        // the reference box by half-stroke (MSK-2 #168).
        val clipDefinition =
            when (
                val clip =
                    ClipProjection.resolve(
                        ctx.doc,
                        style.clipPath,
                        bounds,
                        visited,
                        clipChildLowering(ctx, parentCtm),
                        strokeWidth = strokeWidthForClip(style),
                        fontSize = style.resolved().fontSize,
                    )
            ) {
                ClipProjection.ClipResolution.Hidden -> return null
                ClipProjection.ClipResolution.None -> null
                is ClipProjection.ClipResolution.Clipped -> clip.definition
            }
        val resolved = style.resolved()
        val elementOpacity = resolved.opacity
        val fill = PaintProjection.resolveFill(style, ctx.doc, bounds, ctx.onIssue, visited)
        val stroke = PaintProjection.resolveStroke(style, ctx.doc, bounds, ctx.onIssue, visited, parentCtm)
        val fillPaints =
            when (fill) {
                ResolvedPaint.None -> false

                is ResolvedPaint.Solid,
                is ResolvedPaint.Linear,
                is ResolvedPaint.Radial,
                is ResolvedPaint.Pattern,
                -> true
            }
        val composite = elementOpacity < 1f && (style.filter != null || (fillPaints && stroke != null))
        return PathLike(
            nodeId = node.nodeId,
            ctm = pivotedCtm(style, node.transform, ctx),
            path = path,
            fill = if (composite) fill else PaintProjection.scaleAlpha(fill, elementOpacity),
            fillRule = resolved.fillRule,
            stroke = if (composite) stroke else stroke?.let { PaintProjection.scaleAlpha(it, elementOpacity) },
            bounds =
                if (stroke != null) {
                    ShapeGeometry.strokeBounds(path, bounds, stroke.width, stroke.lineJoin, stroke.miterLimit)
                } else {
                    bounds
                },
            opacity = if (composite) elementOpacity else 1f,
            clip = clipDefinition,
            visible = resolved.visibility == Visibility.Visible,
            paintOrder = resolved.paintOrder,
            blendMode = resolved.mixBlendMode,
        )
    }

    /**
     * Resolve one [OriginComponent] axis to a concrete user-space coordinate
     * against the SVG viewport viewBox.
     *
     * - [OriginComponent.Percent]: `viewBoxMin + fraction * viewBoxExtent`
     * - [OriginComponent.Len]: `viewBoxMin + length.resolve(ctx)` where `ctx`
     *   uses [viewBoxExtent] as the viewport reference length (percentage-lengths
     *   inside a [Len] also resolve relative to the viewBox; physical units
     *   are unaffected) and [fontSize] as the font-relative reference, so
     *   `em`/`ex` pivot lengths resolve against the element's cascaded
     *   font-size (issue #234).
     */
    private fun resolveAxis(
        component: OriginComponent,
        viewBoxMin: Float,
        viewBoxExtent: Float,
        fontSize: Float,
    ): Float =
        when (component) {
            is OriginComponent.Percent -> {
                viewBoxMin + component.fraction * viewBoxExtent
            }

            is OriginComponent.Len -> {
                val lengthCtx = LengthContext(viewportRefLength = viewBoxExtent, fontSize = fontSize)
                viewBoxMin + component.length.resolve(lengthCtx)
            }
        }

    /**
     * Returns the effective CTM for a node, wrapping [nodeTransform] about the
     * pivot declared in [style.transformOrigin].
     *
     * **Behaviour:**
     * - `style.transformOrigin == null` (initial value): returns [nodeTransform]
     *   unchanged — no allocation, no viewBox lookup.
     * - Non-null origin + viewBox present: returns `T(ox,oy) · nodeTransform · T(−ox,−oy)`
     *   where `(ox,oy)` is the pivot resolved against the root `<svg>` viewBox via
     *   [resolveAxis].
     * - Non-null origin but no viewBox on the root `<svg>`: falls back to
     *   [nodeTransform] unchanged (reference box unavailable).
     *
     * **Gotcha — null fast-path is load-bearing for regression safety.** The
     * fast-path on `null` guarantees that every element without a `transform-origin`
     * produces a CTM byte-identical to the pre-STR-5 output, even though
     * `pivotedCtm` is now called at every leaf and container site. Do not remove or
     * weaken this guard.
     *
     * **Gotcha — viewBox, not element bbox.** The pivot resolves against the root
     * viewBox (SVG2 `transform-box: view-box` default), not the element's own
     * bounding box. An element bbox model was implemented first and proven wrong
     * by resvg fixtures; see ADR-0006 Decision 2.
     *
     * The translation components are constructed directly (not via three matrix
     * multiplications) to preserve numerical accuracy when pivot coordinates are
     * large relative to the residual transform terms.
     */
    private fun pivotedCtm(
        style: Style,
        nodeTransform: Affine,
        ctx: ProjectionContext,
    ): Affine {
        val origin: TransformOrigin = style.transformOrigin ?: return nodeTransform
        // SVG2 view-box reference: pivot resolves against the root <svg> viewBox.
        // If no viewBox is declared the reference box is unavailable; fall back
        // to no-op rather than crashing (all in-scope fixtures declare viewBox).
        val viewBox: Rect = ctx.doc.root.viewBox ?: return nodeTransform
        val fontSize = style.resolved().fontSize
        val ox = resolveAxis(origin.x, viewBox.x, viewBox.width, fontSize)
        val oy = resolveAxis(origin.y, viewBox.y, viewBox.height, fontSize)
        val m = nodeTransform
        // Direct construction of T(ox,oy) * m * T(-ox,-oy).
        // e and f use a numerically stable ordering to avoid catastrophic
        // cancellation when ox or oy are large relative to the residual terms.
        return Affine(
            a = m.a,
            b = m.b,
            c = m.c,
            d = m.d,
            e = m.e + ((-oy * m.c + ox) + (-ox * m.a)),
            f = m.f + ((-ox * m.b + oy) + (-oy * m.d)),
        )
    }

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
 * (issue #78, plan §2.4). The result is a CONSERVATIVE superset of [viewport]:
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
 * This is the same bound that [BasicShapesProjectGeometry]'s `projectX`
 * builders compute, so the cull decision is consistent with the
 * eventual [PathLike.bounds]: a node deemed intersecting the viewport
 * here will produce a [PathLike] whose bounds also intersect it.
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
        // individually (plan §2.3); a <filter> never renders directly.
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
 * replicating the outset logic in [BasicShapesProjectGeometry.pathLike]
 * so the cull bound is consistent with the final [PathLike.bounds].
 *
 * No stroke ([Paint.None]) → [bound] unchanged.
 * A file-level `private fun` per house rules.
 */
private fun outsetBoundForStroke(
    bound: Rect,
    style: Style,
): Rect {
    val stroke = style.stroke ?: SvgInitialValues.STROKE
    return when (stroke) {
        // Un-substituted context paints resolve to no paint (issue #186).
        Paint.None,
        Paint.ContextFill,
        Paint.ContextStroke,
        -> {
            bound
        }

        is Paint.Solid,
        Paint.CurrentColor,
        is Paint.Ref,
        -> {
            val halfWidth = (style.strokeWidth ?: SvgInitialValues.STROKE_WIDTH) / 2f
            if (halfWidth <= 0f) bound else ShapeGeometry.outset(bound, halfWidth)
        }
    }
}

/**
 * The effective stroke width of [style] for clip-path reference-box resolution.
 * Returns the stroke-width when the element has a visible stroke (Solid,
 * CurrentColor, or Ref); returns 0f when stroke is None so StrokeBox does not
 * outset the reference box for un-stroked elements.
 *
 * Mirrors the stroke-presence check in [outsetBoundForStroke].
 * A file-level `private fun` per house rules.
 */
private fun strokeWidthForClip(style: Style): Float {
    val stroke = style.stroke ?: SvgInitialValues.STROKE
    return when (stroke) {
        // Un-substituted context paints resolve to no paint (issue #186).
        Paint.None,
        Paint.ContextFill,
        Paint.ContextStroke,
        -> 0f

        is Paint.Solid,
        Paint.CurrentColor,
        is Paint.Ref,
        -> style.strokeWidth ?: SvgInitialValues.STROKE_WIDTH
    }
}

/**
 * Compute the axis-aligned bounding rect of a [Point] list (for polygon /
 * polyline cull bounds). Returns `null` when [points] is empty.
 *
 * A file-level `private fun` per house rules; no closure over mutable vars.
 */
private fun pointsGeometryBound(points: List<Point>): Rect? {
    if (points.isEmpty()) return null
    var minX = points[0].x
    var minY = points[0].y
    var maxX = minX
    var maxY = minY
    for (p in points) {
        if (p.x < minX) minX = p.x
        if (p.x > maxX) maxX = p.x
        if (p.y < minY) minY = p.y
        if (p.y > maxY) maxY = p.y
    }
    return Rect(minX, minY, maxX - minX, maxY - minY)
}

/**
 * Derive a document-wide definition epoch — a coarse integer that changes
 * whenever any `<clipPath>`, `<linearGradient>`, or `<radialGradient>`
 * definition in [doc] changes. Used as the [ProjectionKey.defsEpoch] axis.
 *
 * Walks the document once, hashing every definition node encountered via
 * [combineDefHashes]. A mutated definition produces a new node value with
 * a different hash → different epoch → cache miss on any referencing subtree,
 * even when that subtree's own value is stable.
 *
 * Over-invalidation (epoch bumps when an unrelated definition changes) is
 * safe: it produces unnecessary recomputation, never stale results.
 *
 * Called once per [BasicShapesProjectGeometry.invoke], not per node.
 */
private fun computeDefsEpochForDoc(doc: SvgDocument): Int {
    val acc = DefsEpochAccumulator()
    doc.walk { node -> acc.visit(node) }
    return acc.result()
}

/**
 * Accumulates a polynomial hash of definition nodes encountered during a
 * [SvgDocument.walk], producing a combined epoch integer via [result].
 *
 * Feed every node via [visit]; call [result] once when the walk is done.
 * Not reusable across walks.
 */
private class DefsEpochAccumulator {
    private var combined: Int = 0

    /**
     * Fold [node] into the epoch if it is a definition node (`<clipPath>`,
     * `<linearGradient>`, `<radialGradient>`); silently ignore all others.
     * The exhaustive `when` ensures a new definition type forces a compile-time
     * decision about whether it should affect the epoch.
     */
    fun visit(node: SvgNode) {
        when (node) {
            // Definition nodes: a mutation to any of these must bump the epoch so
            // referencing subtrees re-project with the updated definition.
            // - clip-path / mask: coverage geometry changed.
            // - gradient / pattern / solidColor: paint-server values changed.
            // - filter: primitive parameters changed (stdDeviation, flood colour, …).
            // - marker (#185): children, viewport, or orient changed.
            // When a new definition type is added, it belongs here so the epoch
            // stays consistent with the cache correctness contract.
            is SvgClipPath,
            is SvgMask,
            is SvgLinearGradient,
            is SvgRadialGradient,
            is SvgPattern,
            is SvgFilter,
            is SvgSolidColor,
            is SvgMarker,
            -> combined = combineDefHashes(combined, node.hashCode())

            // Non-definition nodes: their identity does not affect the epoch.
            // <view> (#224) is definitional but NOT a paint/clip/filter definition:
            // it only affects rendering when the document is entered by view-id (a
            // separate path), so it does not participate in this paint-cache epoch.
            is SvgSvg,
            is SvgG,
            is SvgDefs,
            is SvgSymbol,
            is SvgGraphic,
            is SvgUse,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> Unit
        }
    }

    /** Return the combined epoch for all visited definition nodes. */
    fun result(): Int = combined
}

/**
 * Resolve the `viewport-fill` [Paint] to a [ResolvedPaint] for the root `<svg>`
 * container (issue #227). Folds [viewportFillOpacity] into the color
 * channel or gradient alpha, mirroring the fill-paint resolution in [pathLike].
 *
 * - [Paint.None]: returns `null` (no background drawn).
 * - [Paint.Solid]: returns `ResolvedPaint.Solid(color × opacity)`.
 * - [Paint.CurrentColor]: defensive fallback — [InheritingCascadeStyle.resolveStyle]
 *   rewrites `viewport-fill: currentColor` to [Paint.Solid] of the element's own
 *   cascaded `color` before this function is called, so this arm is only reached
 *   when the cascade was bypassed (e.g. [IdentityCascadeStyle]). Falls back to
 *   [SvgInitialValues.COLOR] (black) in that case.
 * - [Paint.Ref]: delegates to [resolvePaintServer] with an empty cycle-guard set
 *   and a zero-area reference bounds (viewport-fill has no element bbox).
 *
 * Returns `null` when the paint resolves to [ResolvedPaint.None] (no rect drawn).
 *
 * A file-level `private fun` (not a local fun) per house rules.
 */
private fun resolveViewportFill(
    fill: Paint,
    viewportFillOpacity: Float,
    ctx: ProjectionContext,
): ResolvedPaint? {
    val resolved: ResolvedPaint =
        when (fill) {
            Paint.None -> {
                return null
            }

            is Paint.Solid -> {
                val base: Color.Resolved =
                    when (val c = fill.color) {
                        is Color.Resolved -> c
                        Color.CurrentColor -> SvgInitialValues.COLOR
                    }
                ResolvedPaint.Solid(base.copy(a = base.a * viewportFillOpacity))
            }

            Paint.CurrentColor -> {
                val base = SvgInitialValues.COLOR
                ResolvedPaint.Solid(base.copy(a = base.a * viewportFillOpacity))
            }

            is Paint.Ref -> {
                val server =
                    resolvePaintServer(
                        doc = ctx.doc,
                        refId = fill.id,
                        bounds = Rect(0f, 0f, 0f, 0f),
                        alpha = viewportFillOpacity,
                        currentColor = SvgInitialValues.COLOR,
                        onIssue = ctx.onIssue,
                        visited = emptySet(),
                    )
                // SVG <paint> fallback when the server paints nothing (issue #127).
                if (server == ResolvedPaint.None && fill.fallback != null) {
                    resolvePaintFallback(fill.fallback, viewportFillOpacity, SvgInitialValues.COLOR)
                } else {
                    server
                }
            }

            // Context paints are meaningless on viewport-fill (no referencing
            // shadow-tree context): no paint (issue #186).
            Paint.ContextFill,
            Paint.ContextStroke,
            -> {
                return null
            }
        }
    return if (resolved == ResolvedPaint.None) null else resolved
}

/** Multiplier for [combineDefHashes]' polynomial rolling hash. */
private const val DEFS_HASH_PRIME: Int = 31

/**
 * Fold [hash] into the running epoch [acc] via a polynomial rolling step.
 * Sensitive to both the set and the document-order of definition nodes,
 * so distinct definition sets do not accidentally produce the same epoch.
 */
private fun combineDefHashes(
    acc: Int,
    hash: Int,
): Int = DEFS_HASH_PRIME * acc + hash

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
